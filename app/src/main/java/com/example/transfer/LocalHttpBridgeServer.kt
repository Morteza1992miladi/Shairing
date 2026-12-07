package com.example.transfer

import android.content.Context
import android.net.Uri
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.FileStorageHelper
import com.example.data.StorageFolderConfig
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

class LocalHttpBridgeServer(
    private val context: Context,
    private val storageConfigProvider: suspend () -> StorageFolderConfig,
    private val onFilesReceived: suspend (List<TransferHistoryRecord>) -> Unit
) {
    companion object {
        const val DEFAULT_PORT = 8991
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _activePort = MutableStateFlow<Int?>(null)
    val activePort: StateFlow<Int?> = _activePort.asStateFlow()

    private val _receivedCount = MutableStateFlow(0)
    val receivedCount: StateFlow<Int> = _receivedCount.asStateFlow()

    @Volatile
    private var sharedFiles: List<SelectedFileItem> = emptyList()

    @Volatile
    private var isSendingMode: Boolean = true

    @Volatile
    private var peerLabel: String = "SHAREit / ShareMe"

    fun start(
        sendingMode: Boolean,
        files: List<SelectedFileItem>,
        label: String
    ): Int? {
        isSendingMode = sendingMode
        sharedFiles = files
        peerLabel = label
        if (acceptJob?.isActive == true && serverSocket?.isClosed == false) {
            return _activePort.value
        }

        stop()
        _receivedCount.value = 0

        val socket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(DEFAULT_PORT))
            }
        }.getOrElse {
            runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0))
                }
            }.getOrNull()
        } ?: return null

        serverSocket = socket
        val boundPort = socket.localPort
        _activePort.value = boundPort

        acceptJob = scope.launch {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleClient(client)
                }
            }
        }
        return boundPort
    }

    fun updateSharedFiles(files: List<SelectedFileItem>) {
        sharedFiles = files
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _activePort.value = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching {
                val input = BufferedInputStream(client.getInputStream(), 64 * 1024)
                val requestLine = readLineCrlf(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val path = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")

                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLineCrlf(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }

                when {
                    method == "GET" && (path == "/" || path == "/index.html") -> {
                        val html = if (isSendingMode) buildDownloadPortalHtml() else buildUploadPortalHtml()
                        writeHttpResponse(client, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
                    }

                    method == "GET" && path == "/api/files" -> {
                        val json = buildFilesJson()
                        writeHttpResponse(client, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                    }

                    method == "GET" && path.startsWith("/download/") -> {
                        val idx = path.removePrefix("/download/").toIntOrNull()
                        val item = idx?.let { sharedFiles.getOrNull(it) }
                        if (item == null) {
                            writeHttpResponse(client, 404, "text/plain; charset=utf-8", "File not found".toByteArray())
                        } else {
                            streamFileDownload(client, item)
                        }
                    }

                    method == "POST" && path == "/upload" -> {
                        val contentType = headers["content-type"].orEmpty()
                        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                        val isChunked = headers["transfer-encoding"]
                            ?.contains("chunked", ignoreCase = true) == true
                        val bodyStream: InputStream = if (isChunked) {
                            ChunkedInputStream(input)
                        } else {
                            input
                        }
                        val pushbackBody = PushbackInputStream(bodyStream, 128 * 1024)
                        val count = handleUploadRequest(
                            input = pushbackBody,
                            contentType = contentType,
                            contentLength = contentLength,
                            isChunked = isChunked,
                            query = query
                        )
                        if (count > 0) {
                            _receivedCount.value += count
                            val lctx = AppLanguageHelper.createLocalizedContext(context)
                            val dir = if (AppLanguageHelper.isRtl(AppLanguageHelper.currentLanguageTag)) "rtl" else "ltr"
                            val okMsg = escapeHtml(lctx.getString(R.string.portal_upload_success, count))
                            val moreLabel = escapeHtml(lctx.getString(R.string.portal_send_more))
                            val okHtml = "<!doctype html><html dir='$dir'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;text-align:center;padding:40px;background:#0a1330;color:#fff'><h2>✅ $okMsg</h2><a href='/' style='display:inline-block;margin-top:16px;padding:12px 24px;border-radius:12px;background:#00e5ff;color:#002029;text-decoration:none;font-weight:bold'>$moreLabel</a></body></html>"
                            writeHttpResponse(client, 200, "text/html; charset=utf-8", okHtml.toByteArray(Charsets.UTF_8))
                        } else {
                            writeHttpResponse(client, 400, "text/plain; charset=utf-8", "No files uploaded".toByteArray())
                        }
                    }

                    else -> {
                        writeHttpResponse(client, 404, "text/plain; charset=utf-8", "Not found".toByteArray())
                    }
                }
            }
        }
    }

    private fun streamFileDownload(client: Socket, item: SelectedFileItem) {
        val resolver = context.contentResolver
        val fileStream = if (item.uri.scheme.equals("file", ignoreCase = true)) {
            item.uri.path?.let { runCatching { File(it).inputStream() }.getOrNull() }
        } else {
            runCatching { resolver.openInputStream(item.uri) }.getOrNull()
        }
        if (fileStream == null) {
            writeHttpResponse(client, 404, "text/plain", "Unreadable".toByteArray())
            return
        }

        val encodedName = URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(item.mimeType.ifBlank { "application/octet-stream" }).append("\r\n")
            if (item.sizeBytes > 0) {
                append("Content-Length: ").append(item.sizeBytes).append("\r\n")
            }
            append("Content-Disposition: attachment; filename*=UTF-8''").append(encodedName).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = client.getOutputStream()
        out.write(header.toByteArray(Charsets.US_ASCII))
        fileStream.use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
        }
        out.flush()
    }

    private suspend fun handleUploadRequest(
        input: PushbackInputStream,
        contentType: String,
        contentLength: Long,
        isChunked: Boolean,
        query: String
    ): Int {
        val boundaryMatch = Regex("boundary=([^;]+)", RegexOption.IGNORE_CASE).find(contentType)
        if (boundaryMatch == null) {
            // Raw body fallback
            val fileName = query.split('&')
                .firstOrNull { it.startsWith("name=") }
                ?.substringAfter("name=")
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
                ?: "received_${System.currentTimeMillis()}"
            if (!isChunked && contentLength <= 0L) return 0
            val cfg = storageConfigProvider()
            val cat = FileStorageHelper.categorize("*/*", fileName)
            val dest = FileStorageHelper.createIncomingDestination(context, fileName, "*/*", cat, cfg)
            var remaining = if (isChunked) Long.MAX_VALUE else contentLength
            var writtenTotal = 0L
            val buf = ByteArray(64 * 1024)
            try {
                dest.outputStream.use { out ->
                    while (remaining > 0L) {
                        val toRead = if (isChunked) buf.size else minOf(buf.size.toLong(), remaining).toInt()
                        val r = input.read(buf, 0, toRead)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        writtenTotal += r
                        if (!isChunked) remaining -= r
                    }
                    out.flush()
                }
                if (writtenTotal <= 0L) {
                    dest.discardFile()
                    return 0
                }
                dest.finalizeFile()
                onFilesReceived(
                    listOf(
                        TransferHistoryRecord(
                            id = UUID.randomUUID().toString(),
                            fileName = fileName,
                            sizeBytes = writtenTotal,
                            mimeType = "application/octet-stream",
                            category = cat,
                            peerName = peerLabel,
                            isIncoming = true,
                            savedUriString = dest.uri.toString(),
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                )
                return 1
            } catch (_: Exception) {
                dest.discardFile()
                return 0
            }
        }

        val boundary = boundaryMatch.groupValues[1].trim().trim('"')
        val boundaryBytes = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val storageCfg = storageConfigProvider()
        val records = ArrayList<TransferHistoryRecord>()

        // Skip preamble until first boundary
        skipUntilBoundary(input, boundaryBytes) ?: return 0

        while (true) {
            val partHeaders = HashMap<String, String>()
            while (true) {
                val hLine = readLineCrlf(input) ?: return records.size
                if (hLine.isEmpty()) break
                val colon = hLine.indexOf(':')
                if (colon > 0) {
                    partHeaders[hLine.substring(0, colon).trim().lowercase()] =
                        hLine.substring(colon + 1).trim()
                }
            }

            val disp = partHeaders["content-disposition"].orEmpty()
            val fileName = parseDispositionFilename(disp)
            val partMime = partHeaders["content-type"].orEmpty().ifBlank { "application/octet-stream" }

            if (fileName == null) {
                val (_, isEnd) = copyPartUntilBoundary(input, boundaryBytes, null)
                if (isEnd) break
                continue
            }

            val category = FileStorageHelper.categorize(partMime, fileName)
            val dest = FileStorageHelper.createIncomingDestination(
                context = context,
                rawFileName = fileName,
                mimeType = partMime,
                category = category,
                storageConfig = storageCfg
            )

            var written = 0L
            var isEnd = false
            try {
                dest.outputStream.use { out ->
                    val res = copyPartUntilBoundary(input, boundaryBytes, out)
                    written = res.first
                    isEnd = res.second
                    out.flush()
                }
                if (written > 0L) {
                    dest.finalizeFile()
                    records.add(
                        TransferHistoryRecord(
                            id = UUID.randomUUID().toString(),
                            fileName = fileName,
                            sizeBytes = written,
                            mimeType = partMime,
                            category = category,
                            peerName = peerLabel,
                            isIncoming = true,
                            savedUriString = dest.uri.toString(),
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                } else {
                    dest.discardFile()
                }
            } catch (_: Exception) {
                dest.discardFile()
                break
            }

            if (isEnd) break
        }

        if (records.isNotEmpty()) {
            onFilesReceived(records)
        }
        return records.size
    }

    private fun parseDispositionFilename(disposition: String): String? {
        val extMatch = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(disposition)
        if (extMatch != null) {
            val decoded = runCatching { URLDecoder.decode(extMatch.groupValues[1].trim(), "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        return Regex("filename=\"([^\"]*)\"").find(disposition)?.groupValues?.get(1)
            ?.takeIf { it.isNotBlank() }
    }

    private fun skipUntilBoundary(input: InputStream, boundary: ByteArray): Boolean? {
        while (true) {
            val line = readLineCrlf(input) ?: return null
            if (line.toByteArray(Charsets.ISO_8859_1).contentEquals(boundary)) return true
        }
    }

    private fun copyPartUntilBoundary(
        input: PushbackInputStream,
        boundary: ByteArray,
        out: java.io.OutputStream?
    ): Pair<Long, Boolean> {
        val marker = "\r\n".toByteArray(Charsets.ISO_8859_1) + boundary
        val buf = ByteArray(64 * 1024 + marker.size)
        var validLen = 0
        var written = 0L

        while (true) {
            val read = input.read(buf, validLen, buf.size - validLen)
            if (read <= 0) {
                if (out != null && validLen > 0) {
                    out.write(buf, 0, validLen)
                    written += validLen
                }
                return written to true
            }
            validLen += read

            val matchIdx = indexOfMarker(buf, validLen, marker)
            if (matchIdx >= 0) {
                if (out != null && matchIdx > 0) {
                    out.write(buf, 0, matchIdx)
                    written += matchIdx
                }
                val afterMarker = matchIdx + marker.size
                val tailLen = validLen - afterMarker
                if (tailLen > 0) {
                    input.unread(buf, afterMarker, tailLen)
                }
                val c1 = input.read()
                val c2 = input.read()
                val isEnd = (c1 == '-'.code && c2 == '-'.code)
                if (!(c1 == '\r'.code && c2 == '\n'.code)) {
                    readLineCrlf(input)
                }
                return written to isEnd
            }

            val safeLen = validLen - (marker.size - 1)
            if (safeLen > 0) {
                if (out != null) {
                    out.write(buf, 0, safeLen)
                    written += safeLen
                }
                val keep = validLen - safeLen
                System.arraycopy(buf, safeLen, buf, 0, keep)
                validLen = keep
            }
        }
    }

    private fun indexOfMarker(haystack: ByteArray, length: Int, needle: ByteArray): Int {
        if (length < needle.size) return -1
        val limit = length - needle.size
        val first = needle[0]
        var i = 0
        while (i <= limit) {
            if (haystack[i] == first) {
                var matched = true
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return i
            }
            i++
        }
        return -1
    }

    private fun readLineCrlf(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (bytes.size() == 0) null else bytes.toString(Charsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                val arr = bytes.toByteArray()
                val len = if (arr.isNotEmpty() && arr.last() == '\r'.code.toByte()) arr.size - 1 else arr.size
                return String(arr, 0, len, Charsets.UTF_8)
            }
            bytes.write(b)
            prev = b
        }
    }

    private fun writeHttpResponse(client: Socket, code: Int, contentType: String, body: ByteArray) {
        val status = if (code == 200) "200 OK" else if (code == 404) "404 Not Found" else "400 Bad Request"
        val header = "HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        val out = client.getOutputStream()
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    internal fun buildFilesJson(): String {
        val entries = sharedFiles.mapIndexed { idx, file ->
            val safeName = file.name.replace("\\", "\\\\").replace("\"", "\\\"")
            """{"index":$idx,"name":"$safeName","size":${file.sizeBytes}}"""
        }
        return "[${entries.joinToString(",")}]"
    }

    internal fun buildDownloadPortalHtml(): String {
        val lctx = AppLanguageHelper.createLocalizedContext(context)
        val dir = if (AppLanguageHelper.isRtl(AppLanguageHelper.currentLanguageTag)) "rtl" else "ltr"
        val downloadLabel = escapeHtml(lctx.getString(R.string.portal_download_btn))
        val headerText = escapeHtml(lctx.getString(R.string.portal_send_header, peerLabel))
        val rows = sharedFiles.mapIndexed { idx, file ->
            val size = FileStorageHelper.formatBytes(file.sizeBytes)
            "<div class='card'><div><b>${escapeHtml(file.name)}</b><br><small>$size</small></div><a class='btn' href='/download/$idx'>$downloadLabel</a></div>"
        }.joinToString("")
        return """
            <!doctype html><html dir="$dir"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$headerText</title>
            <style>body{font-family:sans-serif;background:#0a1330;color:#fff;margin:0;padding:20px}
            .card{background:#121e44;border-radius:14px;padding:14px;margin-bottom:12px;display:flex;justify-content:space-between;align-items:center;gap:12px}
            .btn{background:#00e5ff;color:#002029;padding:10px 16px;border-radius:10px;text-decoration:none;font-weight:bold;white-space:nowrap}</style>
            </head><body><h2>$headerText</h2>$rows</body></html>
        """.trimIndent()
    }

    internal fun buildUploadPortalHtml(): String {
        val lctx = AppLanguageHelper.createLocalizedContext(context)
        val dir = if (AppLanguageHelper.isRtl(AppLanguageHelper.currentLanguageTag)) "rtl" else "ltr"
        val headerText = escapeHtml(lctx.getString(R.string.portal_receive_header, peerLabel))
        val sendBtnText = escapeHtml(lctx.getString(R.string.portal_send_btn))
        return """
            <!doctype html><html dir="$dir"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$headerText</title>
            <style>body{font-family:sans-serif;background:#0a1330;color:#fff;margin:0;padding:20px;text-align:center}
            form{background:#121e44;border-radius:16px;padding:24px;max-width:440px;margin:20px auto}
            input[type=file]{margin:16px 0;color:#fff;width:100%}
            button{background:#00d67d;color:#002110;border:none;padding:14px 24px;border-radius:12px;font-weight:bold;font-size:16px;width:100%}</style>
            </head><body><h2>$headerText</h2>
            <form method="POST" action="/upload" enctype="multipart/form-data">
            <input type="file" name="files" multiple required><br>
            <button type="submit">$sendBtnText</button></form></body></html>
        """.trimIndent()
    }

    private fun escapeHtml(input: String): String {
        return input.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }

    private class ChunkedInputStream(private val raw: InputStream) : InputStream() {
        private var chunkRemaining = 0
        private var eof = false

        override fun read(): Int {
            val single = ByteArray(1)
            val n = read(single, 0, 1)
            return if (n <= 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (eof || len == 0) return if (eof) -1 else 0
            while (chunkRemaining == 0) {
                val sizeLine = readLineAscii(raw) ?: run {
                    eof = true
                    return -1
                }
                val hex = sizeLine.substringBefore(';').trim()
                if (hex.isEmpty()) continue
                val size = hex.toIntOrNull(16) ?: run {
                    eof = true
                    return -1
                }
                if (size == 0) {
                    while (true) {
                        val trailer = readLineAscii(raw) ?: break
                        if (trailer.isEmpty()) break
                    }
                    eof = true
                    return -1
                }
                chunkRemaining = size
            }
            val toRead = minOf(len, chunkRemaining)
            val n = raw.read(b, off, toRead)
            if (n <= 0) {
                eof = true
                return -1
            }
            chunkRemaining -= n
            if (chunkRemaining == 0) {
                val c1 = raw.read()
                if (c1 == '\r'.code) {
                    raw.read()
                }
            }
            return n
        }

        private fun readLineAscii(input: InputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val ch = input.read()
                if (ch == -1) return if (sb.isEmpty()) null else sb.toString()
                if (ch == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                    return sb.toString()
                }
                sb.append(ch.toChar())
            }
        }
    }
}
