package com.example.transfer

import android.content.Context
import android.net.Uri
import com.example.data.FileStorageHelper
import com.example.data.StorageFolderConfig
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

data class RemoteBridgeFileEntry(
    val name: String,
    val url: String,
    val sizeBytes: Long = 0L
)

object BridgeHttpClient {

    suspend fun probeAndListRemoteFiles(baseUrl: String): List<RemoteBridgeFileEntry> = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(baseUrl)
        if (normalized.startsWith("ftp://", ignoreCase = true)) {
            return@withContext listFtpFiles(normalized)
        }
        // Try JSON endpoint first (SimpleShare -> SimpleShare bridge), then parse HTML directory/download links
        val jsonEntries = tryFetchJsonList(normalized)
        if (jsonEntries.isNotEmpty()) return@withContext jsonEntries

        val html = fetchText(normalized, timeoutMs = 4500) ?: return@withContext emptyList()
        parseHtmlFileLinks(normalized, html)
    }

    suspend fun uploadFilesToRemoteHttp(
        context: Context,
        targetUrl: String,
        files: List<SelectedFileItem>,
        onFileProgress: (uploadedCount: Int, totalCount: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext 0
        val normalized = normalizeUrl(targetUrl)
        val uploadEndpoint = resolveUploadEndpoint(normalized)
        var uploaded = 0

        for ((index, item) in files.withIndex()) {
            val ok = uploadSingleFileMultipart(context, uploadEndpoint, item)
                || uploadSingleFileMultipart(context, normalized, item)
            if (ok) {
                uploaded++
                onFileProgress(uploaded, files.size)
            } else if (index == 0) {
                // If first upload fails on both /upload and root, still continue trying remaining endpoints
                continue
            }
        }
        uploaded
    }

    suspend fun downloadRemoteFile(
        context: Context,
        entry: RemoteBridgeFileEntry,
        storageConfig: StorageFolderConfig,
        peerLabel: String
    ): TransferHistoryRecord? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(entry.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 30000
                instanceFollowRedirects = true
            }
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }

            val mime = conn.contentType?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            val dispositionName = conn.getHeaderField("Content-Disposition")
                ?.let { Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            val fileName = (dispositionName ?: entry.name).ifBlank { "file_${System.currentTimeMillis()}" }
            val category = FileStorageHelper.categorize(mime, fileName)
            val dest = FileStorageHelper.createIncomingDestination(
                context = context,
                rawFileName = fileName,
                mimeType = mime,
                category = category,
                storageConfig = storageConfig
            )

            var totalWritten = 0L
            try {
                BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                    dest.outputStream.use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            totalWritten += r
                        }
                        out.flush()
                    }
                }
                conn.disconnect()
                if (totalWritten <= 0L) {
                    dest.discardFile()
                    return@runCatching null
                }
                dest.finalizeFile()
                TransferHistoryRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    sizeBytes = totalWritten,
                    mimeType = mime,
                    category = category,
                    peerName = peerLabel,
                    isIncoming = true,
                    savedUriString = dest.uri.toString(),
                    timestampMillis = System.currentTimeMillis()
                )
            } catch (_: Exception) {
                dest.discardFile()
                conn.disconnect()
                null
            }
        }.getOrNull()
    }

    suspend fun probeBridgeEndpoint(host: String): String? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null
        val candidatePorts = listOf(8991, 8080, 2999, 8888, 2121)
        for (port in candidatePorts) {
            val reachable = runCatching {
                Socket().use { s ->
                    s.connect(java.net.InetSocketAddress(cleanHost, port), 750)
                    true
                }
            }.getOrDefault(false)
            if (reachable) {
                return@withContext if (port == 2121) {
                    "ftp://$cleanHost:$port"
                } else {
                    "http://$cleanHost:$port"
                }
            }
        }
        null
    }

    private fun uploadSingleFileMultipart(
        context: Context,
        endpointUrl: String,
        item: SelectedFileItem
    ): Boolean {
        return runCatching {
            val stream = FileStorageHelper.openInputStream(context, item.uri) ?: return false

            val exactSize = resolveExactByteLength(context, item)
            val boundary = "SimpleShareBoundary${System.currentTimeMillis()}"
            val safeName = item.name.replace("\"", "_")
            val mime = item.mimeType.ifBlank { "application/octet-stream" }
            val headerBytes = (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"files\"; filename=\"$safeName\"\r\n" +
                    "Content-Type: $mime\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
            val footerBytes = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

            val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                useCaches = false
                connectTimeout = 6000
                readTimeout = 30000
                if (exactSize >= 0L) {
                    setFixedLengthStreamingMode(headerBytes.size.toLong() + exactSize + footerBytes.size.toLong())
                } else {
                    setChunkedStreamingMode(64 * 1024)
                }
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { out ->
                out.write(headerBytes)
                stream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                    }
                }
                out.write(footerBytes)
                out.flush()
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..302
        }.getOrDefault(false)
    }

    private fun resolveExactByteLength(context: Context, item: SelectedFileItem): Long {
        if (item.uri.scheme.equals("file", ignoreCase = true)) {
            val file = item.uri.path?.let { File(it) }
            if (file != null && file.exists()) return file.length()
        }
        val afdLen = runCatching {
            context.contentResolver.openAssetFileDescriptor(item.uri, "r")?.use { it.length }
        }.getOrNull()
        if (afdLen != null && afdLen >= 0L) return afdLen
        val pfdLen = runCatching {
            context.contentResolver.openFileDescriptor(item.uri, "r")?.use { it.statSize }
        }.getOrNull()
        if (pfdLen != null && pfdLen >= 0L) return pfdLen
        return -1L
    }

    private fun tryFetchJsonList(baseUrl: String): List<RemoteBridgeFileEntry> {
        val root = baseUrl.trimEnd('/')
        val apiText = fetchText("$root/api/files", timeoutMs = 2500) ?: return emptyList()
        if (!apiText.trimStart().startsWith("[")) return emptyList()
        val matches = Regex("\"index\"\\s*:\\s*(\\d+)[^}]*?\"name\"\\s*:\\s*\"([^\"]+)\"[^}]*?\"size\"\\s*:\\s*(\\d+)")
            .findAll(apiText)
        return matches.map { m ->
            val idx = m.groupValues[1]
            val name = m.groupValues[2]
            val size = m.groupValues[3].toLongOrNull() ?: 0L
            RemoteBridgeFileEntry(
                name = name,
                url = "$root/download/$idx",
                sizeBytes = size
            )
        }.toList()
    }

    internal fun parseHtmlFileLinks(baseUrl: String, html: String): List<RemoteBridgeFileEntry> {
        val base = runCatching { URL(baseUrl) }.getOrNull() ?: return emptyList()
        val hrefRegex = Regex("<a\\s+[^>]*href=[\"']([^\"'#]+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val results = mutableListOf<RemoteBridgeFileEntry>()
        val seenUrls = HashSet<String>()
        for (match in hrefRegex.findAll(html)) {
            val rawHref = match.groupValues[1].trim()
            if (rawHref.isEmpty() || rawHref == "/" || rawHref.startsWith("javascript:", ignoreCase = true)) continue
            val resolved = runCatching { URL(base, rawHref).toString() }.getOrNull() ?: continue
            if (!seenUrls.add(resolved)) continue

            val innerText = match.groupValues[2].replace(Regex("<[^>]+>"), " ").trim()
            val decodedSegment = runCatching {
                URLDecoder.decode(URL(resolved).path.substringAfterLast('/'), "UTF-8")
            }.getOrNull().orEmpty()
            val label = when {
                innerText.isNotBlank() && !innerText.equals("Download", ignoreCase = true) && !innerText.equals("دانلود", ignoreCase = true) -> innerText
                decodedSegment.isNotBlank() && decodedSegment.contains('.') -> decodedSegment
                else -> decodedSegment.ifBlank { resolved }
            }
            if (rawHref.contains("/download/") || decodedSegment.contains('.')) {
                results.add(RemoteBridgeFileEntry(name = label, url = resolved))
            }
        }
        return results
    }

    private fun listFtpFiles(ftpUrl: String): List<RemoteBridgeFileEntry> {
        return runCatching {
            val uri = Uri.parse(ftpUrl)
            val host = uri.host ?: return emptyList()
            val port = if (uri.port > 0) uri.port else 21
            val conn = URL("ftp://$host:$port/").openConnection()
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            BufferedReader(InputStreamReader(conn.getInputStream())).use { reader ->
                reader.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.startsWith("total ", ignoreCase = true) }
                    .mapNotNull { line ->
                        val name = line.substringAfterLast(' ').trim()
                        if (name.isBlank() || name == "." || name == "..") null
                        else RemoteBridgeFileEntry(name = name, url = "ftp://$host:$port/${Uri.encode(name)}")
                    }.toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchText(url: String, timeoutMs: Int): String? {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
            }
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            conn.disconnect()
            text
        }.getOrNull()
    }

    internal fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("ftp://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun resolveUploadEndpoint(normalizedUrl: String): String {
        val trimmed = normalizedUrl.trimEnd('/')
        return if (trimmed.endsWith("/upload", ignoreCase = true)) trimmed else "$trimmed/upload"
    }
}
