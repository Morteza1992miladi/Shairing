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
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.HttpURLConnection
import java.net.InetSocketAddress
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
        if (normalized.startsWith("ftp://", ignoreCase = true)) {
            return@withContext uploadFilesToFtp(context, normalized, files, onFileProgress)
        }
        val uploadEndpoint = resolveUploadEndpoint(normalized)
        var uploaded = 0

        for (item in files) {
            val ok = uploadSingleFileMultipart(context, uploadEndpoint, item) ||
                uploadSingleFileMultipart(context, normalized, item)
            if (ok) {
                uploaded++
                onFileProgress(uploaded, files.size)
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
        if (entry.url.startsWith("ftp://", ignoreCase = true)) {
            return@withContext downloadFtpFile(context, entry, storageConfig, peerLabel)
        }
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

    suspend fun probeBridgeEndpoint(
        host: String,
        preferredPort: Int? = null
    ): String? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null

        val candidatePorts = buildList {
            if (preferredPort != null && preferredPort in 1..65535 && preferredPort != 8181 && preferredPort != 55283) {
                add(preferredPort)
            }
            addAll(listOf(8991, 8080, 2999, 8888, 3333, 2121))
        }.distinct()

        for (port in candidatePorts) {
            if (port == 2121) {
                if (isFtpBannerReachable(cleanHost, port)) {
                    return@withContext "ftp://$cleanHost:$port"
                }
            } else {
                if (isHttpServiceReachable(cleanHost, port)) {
                    return@withContext "http://$cleanHost:$port"
                }
                if (preferredPort != null && port == preferredPort && isFtpBannerReachable(cleanHost, port)) {
                    return@withContext "ftp://$cleanHost:$port"
                }
            }
        }
        null
    }

    suspend fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int = 850): Boolean = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || port !in 1..65535) return@withContext false
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(cleanHost, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    private fun isHttpServiceReachable(host: String, port: Int): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 800)
                s.soTimeout = 1100
                val writer = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.US_ASCII), true)
                writer.print("GET / HTTP/1.0\r\nHost: $host:$port\r\nConnection: close\r\n\r\n")
                writer.flush()
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val firstLine = reader.readLine().orEmpty()
                firstLine.startsWith("HTTP/", ignoreCase = true) ||
                    firstLine.contains("<html", ignoreCase = true) ||
                    firstLine.startsWith("{") ||
                    firstLine.startsWith("[")
            }
        }.getOrDefault(false)
    }

    private fun isFtpBannerReachable(host: String, port: Int): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 800)
                s.soTimeout = 1100
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val firstLine = reader.readLine().orEmpty()
                firstLine.startsWith("220")
            }
        }.getOrDefault(false)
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

    // --- Passive-mode FTP Client (supports ShareMe / ShareIt PC FTP servers on port 2121) ---

    private data class FtpTarget(
        val host: String,
        val port: Int,
        val user: String,
        val pass: String,
        val path: String
    )

    private fun parseFtpTarget(ftpUrl: String): FtpTarget? {
        val uri = runCatching { Uri.parse(ftpUrl) }.getOrNull() ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port > 0) uri.port else 2121
        val userInfo = uri.userInfo
        val user = userInfo?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: "anonymous"
        val pass = if (userInfo != null && userInfo.contains(':')) {
            userInfo.substringAfter(':')
        } else {
            "anonymous@"
        }
        val path = uri.encodedPath?.trim('/')?.let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }.orEmpty()
        return FtpTarget(host = host, port = port, user = user, pass = pass, path = path)
    }

    private fun listFtpFiles(ftpUrl: String): List<RemoteBridgeFileEntry> {
        val target = parseFtpTarget(ftpUrl) ?: return emptyList()
        return runCatching {
            Socket().use { ctrl ->
                ctrl.connect(InetSocketAddress(target.host, target.port), 4500)
                ctrl.soTimeout = 6000
                val reader = BufferedReader(InputStreamReader(ctrl.getInputStream(), Charsets.UTF_8))
                val writer = PrintWriter(OutputStreamWriter(ctrl.getOutputStream(), Charsets.UTF_8), true)
                if (!loginFtp(reader, writer, target)) return emptyList()

                if (target.path.isNotBlank()) {
                    sendFtpCommand(reader, writer, "CWD /${target.path}")
                }
                val basePathPrefix = if (target.path.isNotBlank()) "${target.path}/" else ""

                val listLines = executeFtpDataList(ctrl, reader, writer, target.host, "LIST")
                    .ifEmpty { executeFtpDataList(ctrl, reader, writer, target.host, "NLST") }

                runCatching { sendFtpCommand(reader, writer, "QUIT") }

                listLines.mapNotNull { line ->
                    parseFtpListLine(line)?.let { (name, size) ->
                        val relPath = "$basePathPrefix$name"
                        RemoteBridgeFileEntry(
                            name = name,
                            url = "ftp://${target.host}:${target.port}/${Uri.encode(relPath, "/")}",
                            sizeBytes = size
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun executeFtpDataList(
        ctrl: Socket,
        reader: BufferedReader,
        writer: PrintWriter,
        fallbackHost: String,
        command: String
    ): List<String> {
        val dataEndpoint = enterFtpPasv(reader, writer, fallbackHost) ?: return emptyList()
        return runCatching {
            Socket().use { dataSocket ->
                dataSocket.connect(InetSocketAddress(dataEndpoint.first, dataEndpoint.second), 4500)
                dataSocket.soTimeout = 6000
                writer.print("$command\r\n")
                writer.flush()
                val resp = readFtpReply(reader)
                if (!resp.startsWith("1")) return emptyList()
                val lines = BufferedReader(InputStreamReader(dataSocket.getInputStream(), Charsets.UTF_8))
                    .readLines()
                readFtpReply(reader)
                lines
            }
        }.getOrDefault(emptyList())
    }

    private fun downloadFtpFile(
        context: Context,
        entry: RemoteBridgeFileEntry,
        storageConfig: StorageFolderConfig,
        peerLabel: String
    ): TransferHistoryRecord? {
        val target = parseFtpTarget(entry.url) ?: return null
        val remoteName = target.path.ifBlank { entry.name }
        val fileName = entry.name.substringAfterLast('/').ifBlank { "file_${System.currentTimeMillis()}" }
        val mime = "application/octet-stream"
        val category = FileStorageHelper.categorize(mime, fileName)

        return runCatching {
            Socket().use { ctrl ->
                ctrl.connect(InetSocketAddress(target.host, target.port), 5000)
                ctrl.soTimeout = 20000
                val reader = BufferedReader(InputStreamReader(ctrl.getInputStream(), Charsets.UTF_8))
                val writer = PrintWriter(OutputStreamWriter(ctrl.getOutputStream(), Charsets.UTF_8), true)
                if (!loginFtp(reader, writer, target)) return null

                val dataEndpoint = enterFtpPasv(reader, writer, target.host) ?: return null
                val dest = FileStorageHelper.createIncomingDestination(
                    context = context,
                    rawFileName = fileName,
                    mimeType = mime,
                    category = category,
                    storageConfig = storageConfig
                )
                var totalWritten = 0L
                try {
                    Socket().use { dataSocket ->
                        dataSocket.connect(InetSocketAddress(dataEndpoint.first, dataEndpoint.second), 5000)
                        dataSocket.soTimeout = 25000
                        writer.print("RETR $remoteName\r\n")
                        writer.flush()
                        val pre = readFtpReply(reader)
                        if (!pre.startsWith("1")) {
                            dest.discardFile()
                            return null
                        }
                        BufferedInputStream(dataSocket.getInputStream(), 64 * 1024).use { input ->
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
                    }
                    readFtpReply(reader)
                    runCatching { sendFtpCommand(reader, writer, "QUIT") }
                    if (totalWritten <= 0L) {
                        dest.discardFile()
                        return null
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
                    null
                }
            }
        }.getOrNull()
    }

    private fun uploadFilesToFtp(
        context: Context,
        ftpUrl: String,
        files: List<SelectedFileItem>,
        onFileProgress: (uploadedCount: Int, totalCount: Int) -> Unit
    ): Int {
        val target = parseFtpTarget(ftpUrl) ?: return 0
        var uploaded = 0
        runCatching {
            Socket().use { ctrl ->
                ctrl.connect(InetSocketAddress(target.host, target.port), 5000)
                ctrl.soTimeout = 20000
                val reader = BufferedReader(InputStreamReader(ctrl.getInputStream(), Charsets.UTF_8))
                val writer = PrintWriter(OutputStreamWriter(ctrl.getOutputStream(), Charsets.UTF_8), true)
                if (!loginFtp(reader, writer, target)) return 0
                if (target.path.isNotBlank()) {
                    sendFtpCommand(reader, writer, "CWD /${target.path}")
                }

                for (item in files) {
                    val stream = FileStorageHelper.openInputStream(context, item.uri) ?: continue
                    val dataEndpoint = enterFtpPasv(reader, writer, target.host) ?: run {
                        runCatching { stream.close() }
                        break
                    }
                    val safeName = item.name.replace("/", "_").ifBlank { "file_${System.currentTimeMillis()}" }
                    val sent = runCatching {
                        Socket().use { dataSocket ->
                            dataSocket.connect(InetSocketAddress(dataEndpoint.first, dataEndpoint.second), 5000)
                            dataSocket.soTimeout = 25000
                            writer.print("STOR $safeName\r\n")
                            writer.flush()
                            val pre = readFtpReply(reader)
                            if (!pre.startsWith("1")) {
                                stream.close()
                                return@runCatching false
                            }
                            BufferedOutputStream(dataSocket.getOutputStream(), 64 * 1024).use { out ->
                                stream.use { input ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        val r = input.read(buf)
                                        if (r <= 0) break
                                        out.write(buf, 0, r)
                                    }
                                    out.flush()
                                }
                            }
                        }
                        val done = readFtpReply(reader)
                        done.startsWith("2")
                    }.getOrDefault(false)

                    if (sent) {
                        uploaded++
                        onFileProgress(uploaded, files.size)
                    }
                }
                runCatching { sendFtpCommand(reader, writer, "QUIT") }
            }
        }
        return uploaded
    }

    private fun loginFtp(reader: BufferedReader, writer: PrintWriter, target: FtpTarget): Boolean {
        val banner = readFtpReply(reader)
        if (!banner.startsWith("220")) return false
        sendFtpCommand(reader, writer, "OPTS UTF8 ON")
        val userResp = sendFtpCommand(reader, writer, "USER ${target.user}")
        if (userResp.startsWith("331")) {
            val passResp = sendFtpCommand(reader, writer, "PASS ${target.pass}")
            if (!passResp.startsWith("230")) return false
        } else if (!userResp.startsWith("230")) {
            return false
        }
        sendFtpCommand(reader, writer, "TYPE I")
        return true
    }

    private fun enterFtpPasv(reader: BufferedReader, writer: PrintWriter, fallbackHost: String): Pair<String, Int>? {
        val resp = sendFtpCommand(reader, writer, "PASV")
        if (!resp.startsWith("227")) return null
        val match = Regex("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").find(resp) ?: return null
        val ip = "${match.groupValues[1]}.${match.groupValues[2]}.${match.groupValues[3]}.${match.groupValues[4]}"
        val p1 = match.groupValues[5].toIntOrNull() ?: return null
        val p2 = match.groupValues[6].toIntOrNull() ?: return null
        val dataPort = (p1 shl 8) or p2
        val targetHost = if (ip == "0.0.0.0" || (ip == "127.0.0.1" && fallbackHost != "127.0.0.1")) {
            fallbackHost
        } else {
            ip
        }
        return targetHost to dataPort
    }

    private fun sendFtpCommand(reader: BufferedReader, writer: PrintWriter, cmd: String): String {
        writer.print("$cmd\r\n")
        writer.flush()
        return readFtpReply(reader)
    }

    private fun readFtpReply(reader: BufferedReader): String {
        val first = reader.readLine() ?: return ""
        if (first.length >= 4 && first[3] == '-') {
            val codePrefix = first.substring(0, 3) + " "
            var line: String? = first
            var lastLine = first
            while (line != null) {
                if (line.startsWith(codePrefix)) {
                    lastLine = line
                    break
                }
                line = reader.readLine()
                if (line != null) lastLine = line
            }
            return lastLine
        }
        return first
    }

    internal fun parseFtpListLine(rawLine: String): Pair<String, Long>? {
        val line = rawLine.trimEnd()
        if (line.isBlank() || line.startsWith("total ", ignoreCase = true)) return null
        // Unix ls -l style: "-rw-r--r-- 1 user group 12345 Dec 14 10:20 file name.mp4"
        val unixRegex = Regex("^([-dlcbps])([rwxstST-]{9})\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+\\S+\\s+\\S+\\s+\\S+\\s+(.+)$")
        unixRegex.matchEntire(line)?.let { m ->
            val typeChar = m.groupValues[1]
            if (typeChar == "d") return null
            val size = m.groupValues[3].toLongOrNull() ?: 0L
            val name = m.groupValues[4].trim()
            if (name.isBlank() || name == "." || name == "..") return null
            return name to size
        }
        // DOS dir style: "12-14-26  10:20AM       12345 file name.mp4"
        val dosRegex = Regex("^\\d{2}-\\d{2}-\\d{2,4}\\s+\\S+\\s+(<DIR>|\\d+)\\s+(.+)$", RegexOption.IGNORE_CASE)
        dosRegex.matchEntire(line)?.let { m ->
            val sizeOrDir = m.groupValues[1]
            if (sizeOrDir.equals("<DIR>", ignoreCase = true)) return null
            val size = sizeOrDir.toLongOrNull() ?: 0L
            val name = m.groupValues[2].trim()
            if (name.isBlank() || name == "." || name == "..") return null
            return name to size
        }
        // NLST fallback
        val bare = line.trim()
        if (bare == "." || bare == ".." || bare.endsWith("/")) return null
        return bare to 0L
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
