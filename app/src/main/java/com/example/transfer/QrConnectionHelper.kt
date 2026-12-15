package com.example.transfer

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.ExternalBridgeTarget
import com.example.model.ExternalQrParseResult
import com.example.model.SimpleShareQrPayload
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLDecoder

object QrConnectionHelper {

    private val IPV4_WITH_OPTIONAL_PORT = Regex("^(\\d{1,3}(?:\\.\\d{1,3}){3})(?::(\\d{2,5}))?$")
    private val IPV4_ONLY = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")
    private val PROPRIETARY_BRIDGE_PORTS = setOf(8181, 55283)

    private data class JsonExtractedBridgeInfo(
        var ssid: String? = null,
        var password: String? = null,
        var url: String? = null,
        var hostIp: String? = null,
        var port: Int? = null,
        var peerName: String? = null,
        var hasShareMeSchema: Boolean = false
    )

    fun encodePayload(payload: SimpleShareQrPayload): String {
        return TransferProtocol.json.encodeToString(payload)
    }

    fun decodePayload(rawText: String): SimpleShareQrPayload? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("{")) {
            val parsed = runCatching {
                TransferProtocol.json.decodeFromString<SimpleShareQrPayload>(trimmed)
            }.getOrNull() ?: return null

            if (!parsed.app.equals("SimpleShare", ignoreCase = true)) return null
            val hasEndpoint = !parsed.lanIp.isNullOrBlank() ||
                !parsed.p2pIp.isNullOrBlank() ||
                (!parsed.p2pSsid.isNullOrBlank() && !parsed.p2pPass.isNullOrBlank()) ||
                (!parsed.p2pMac.isNullOrBlank() && parsed.p2pMac != "02:00:00:00:00:00")
            return if (hasEndpoint) parsed else null
        }

        val ipMatch = IPV4_WITH_OPTIONAL_PORT.matchEntire(trimmed)
        if (ipMatch != null) {
            val ip = ipMatch.groupValues[1]
            val port = ipMatch.groupValues.getOrNull(2)?.toIntOrNull() ?: TransferProtocol.PORT_LAN
            if (isValidIpv4(ip)) {
                return SimpleShareQrPayload(
                    deviceName = ip,
                    lanIp = ip,
                    lanPort = port
                )
            }
        }

        return null
    }

    fun decodeExternalQr(rawText: String, depth: Int = 0): ExternalQrParseResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || depth > 2) return ExternalQrParseResult.Unsupported

        decodePayload(trimmed)?.let {
            return ExternalQrParseResult.SimpleSharePair(it)
        }

        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            val fields = parseWifiQrFields(trimmed.substring(5))
            val ssid = fields["S"].orEmpty().trim()
            if (ssid.isNotEmpty()) {
                return ExternalQrParseResult.WifiCredentials(
                    ssid = ssid,
                    password = fields["P"].orEmpty(),
                    security = fields["T"].orEmpty().ifBlank { "WPA" },
                    detectedTarget = detectBridgeTarget(ssid, trimmed)
                )
            }
        }

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("ftp://", ignoreCase = true)
        ) {
            return ExternalQrParseResult.WebUrl(
                url = trimmed,
                detectedTarget = detectBridgeTarget(trimmed)
            )
        }

        if (trimmed.startsWith("shareit://", ignoreCase = true) ||
            trimmed.startsWith("midrop://", ignoreCase = true) ||
            trimmed.startsWith("shareme://", ignoreCase = true) ||
            trimmed.startsWith("mishare://", ignoreCase = true)
        ) {
            val query = trimmed.substringAfter('?', "")
            val params = parseQueryParams(query)
            val urlParam = params["url"] ?: params["weburl"]
            val ssid = params["ss"] ?: params["ssid"] ?: params["wifiname"] ?: params["apssid"] ?: params["s"]
            val pwd = params["pd"] ?: params["pwd"] ?: params["password"] ?: params["pass"] ?: params["p"] ?: ""
            val ip = (params["ip"] ?: params["host"])?.takeIf { isValidIpv4(it) }
            val port = (params["pt"] ?: params["port"])?.toIntOrNull()
            val peerName = (params["nm"] ?: params["name"] ?: params["devicename"])?.takeIf { it.isNotBlank() }
            val derivedUrl = deriveHttpOrFtpUrl(explicitUrl = urlParam, ip = ip, port = port)
            val detected = detectBridgeTarget(
                trimmed,
                ssid,
                peerName,
                port?.let { ":$it" }
            )
            if (!ssid.isNullOrBlank()) {
                return ExternalQrParseResult.WifiCredentials(
                    ssid = ssid,
                    password = pwd,
                    url = derivedUrl,
                    hostIp = ip,
                    port = port,
                    peerName = peerName,
                    detectedTarget = detected
                )
            }
            if (!derivedUrl.isNullOrBlank()) {
                return ExternalQrParseResult.WebUrl(
                    url = derivedUrl,
                    peerName = peerName,
                    detectedTarget = detected
                )
            }
        }

        if (trimmed.startsWith("{")) {
            parseJsonBridgePayload(trimmed)?.let { return it }
        }

        // Xiaomi ShareMe (and some custom QR payloads) encode the entire JSON payload in Base64 (e.g. "eyJubSI6...")
        decodeBase64Utf8(trimmed)?.let { decoded ->
            val cleanDecoded = decoded.trim()
            if (cleanDecoded.isNotEmpty() && cleanDecoded != trimmed) {
                decodePayload(cleanDecoded)?.let {
                    return ExternalQrParseResult.SimpleSharePair(it)
                }
                if (cleanDecoded.startsWith("{")) {
                    parseJsonBridgePayload(cleanDecoded)?.let { return it }
                } else if (cleanDecoded.startsWith("WIFI:", ignoreCase = true) ||
                    cleanDecoded.startsWith("http://", ignoreCase = true) ||
                    cleanDecoded.startsWith("https://", ignoreCase = true) ||
                    cleanDecoded.startsWith("ftp://", ignoreCase = true) ||
                    cleanDecoded.startsWith("shareit://", ignoreCase = true) ||
                    cleanDecoded.startsWith("midrop://", ignoreCase = true) ||
                    cleanDecoded.startsWith("shareme://", ignoreCase = true) ||
                    cleanDecoded.startsWith("mishare://", ignoreCase = true)
                ) {
                    val nested = decodeExternalQr(cleanDecoded, depth + 1)
                    if (nested !is ExternalQrParseResult.Unsupported) return nested
                }
            }
        }

        return ExternalQrParseResult.Unsupported
    }

    private fun parseJsonBridgePayload(jsonText: String): ExternalQrParseResult? {
        val rootObj = runCatching {
            TransferProtocol.json.parseToJsonElement(jsonText) as? JsonObject
        }.getOrNull() ?: return null

        val info = JsonExtractedBridgeInfo()
        if (rootObj.containsKey("ap") && (rootObj.containsKey("bt") || rootObj.containsKey("vs") || rootObj.containsKey("ic"))) {
            info.hasShareMeSchema = true
        }
        collectJsonFields(rootObj, info, depth = 0)

        val derivedUrl = deriveHttpOrFtpUrl(
            explicitUrl = info.url,
            ip = info.hostIp,
            port = info.port
        )
        val detected = when {
            info.hasShareMeSchema -> ExternalBridgeTarget.SHAREME
            else -> detectBridgeTarget(
                jsonText,
                info.ssid,
                info.peerName,
                info.url,
                info.port?.let { ":$it" }
            )
        }

        val ssid = info.ssid?.trim()?.takeIf { it.isNotEmpty() }
        if (ssid != null) {
            return ExternalQrParseResult.WifiCredentials(
                ssid = ssid,
                password = info.password.orEmpty(),
                url = derivedUrl,
                hostIp = info.hostIp,
                port = info.port,
                peerName = info.peerName,
                detectedTarget = detected
            )
        }
        if (!derivedUrl.isNullOrBlank()) {
            return ExternalQrParseResult.WebUrl(
                url = derivedUrl,
                peerName = info.peerName,
                detectedTarget = detected
            )
        }
        return null
    }

    private fun collectJsonFields(element: JsonElement, out: JsonExtractedBridgeInfo, depth: Int) {
        if (depth > 3) return
        when (element) {
            is JsonObject -> {
                for ((rawKey, value) in element) {
                    val key = rawKey.trim().lowercase()
                    when (value) {
                        is JsonPrimitive -> {
                            val str = value.contentOrNull?.trim().orEmpty()
                            if (str.isNotEmpty()) {
                                when (key) {
                                    "ss", "ssid", "wifiname", "networkname", "apname", "apssid", "wifi_ssid" ->
                                        if (out.ssid == null) out.ssid = str
                                    "pd", "pwd", "pass", "password", "passphrase", "appwd", "wifi_pwd" ->
                                        if (out.password == null) out.password = str
                                    "url", "weburl", "httpurl", "ftpurl" ->
                                        if (out.url == null && isSupportedWebScheme(str)) out.url = str
                                    "ip", "host", "ipaddress", "serverip", "apip" ->
                                        if (out.hostIp == null && isValidIpv4(str)) out.hostIp = str
                                    "pt", "port", "httpport", "ftpport", "serverport" ->
                                        if (out.port == null) out.port = value.intOrNull ?: str.toIntOrNull()
                                    "nm", "name", "devicename", "nickname", "aphostname" ->
                                        if (out.peerName == null) out.peerName = str
                                }
                                // ShareMe nests Base64-encoded JSON inside "ap" and "bt"
                                if (key in setOf("ap", "wifi", "wlan", "info", "data") ||
                                    (str.startsWith("eyJ") && str.length >= 12)
                                ) {
                                    decodeBase64Utf8(str)?.trim()?.let { decoded ->
                                        if (decoded.startsWith("{")) {
                                            runCatching { TransferProtocol.json.parseToJsonElement(decoded) }
                                                .getOrNull()
                                                ?.let { nested ->
                                                    if (key == "ap") out.hasShareMeSchema = true
                                                    collectJsonFields(nested, out, depth + 1)
                                                }
                                        }
                                    }
                                }
                            }
                        }
                        is JsonObject, is JsonArray -> {
                            collectJsonFields(value, out, depth + 1)
                        }
                    }
                }
            }
            is JsonArray -> {
                for (child in element) {
                    collectJsonFields(child, out, depth + 1)
                }
            }
            is JsonPrimitive -> Unit
        }
    }

    private fun deriveHttpOrFtpUrl(explicitUrl: String?, ip: String?, port: Int?): String? {
        val cleanUrl = explicitUrl?.trim()?.takeIf { isSupportedWebScheme(it) }
        if (cleanUrl != null) return cleanUrl
        val cleanIp = ip?.trim()?.takeIf { isValidIpv4(it) } ?: return null
        return when {
            port == 2121 -> "ftp://$cleanIp:2121"
            port != null && port in 1..65535 && port !in PROPRIETARY_BRIDGE_PORTS -> "http://$cleanIp:$port"
            else -> null
        }
    }

    private fun isSupportedWebScheme(url: String): Boolean {
        return url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("ftp://", ignoreCase = true)
    }

    private fun isValidIpv4(ip: String): Boolean {
        if (!IPV4_ONLY.matches(ip)) return false
        return ip.split('.').all { it.toIntOrNull() in 0..255 }
    }

    internal fun detectBridgeTarget(vararg hints: String?): ExternalBridgeTarget? {
        val combined = hints.filterNotNull().joinToString(" ").lowercase()
        if (combined.isBlank()) return null
        if (combined.contains("androidshare") ||
            combined.contains("midrop") ||
            combined.contains("shareme") ||
            combined.contains("mishare") ||
            combined.contains("xiaomi") ||
            combined.contains(":2121") ||
            combined.contains(":8181")
        ) {
            return ExternalBridgeTarget.SHAREME
        }
        if (combined.contains("shareit") ||
            combined.contains("anyshare") ||
            combined.contains(":2999") ||
            combined.contains(":55283")
        ) {
            return ExternalBridgeTarget.SHAREIT
        }
        return null
    }

    private fun parseWifiQrFields(body: String): Map<String, String> {
        val fields = LinkedHashMap<String, String>()
        val token = StringBuilder()
        var escaped = false
        for (ch in body) {
            if (escaped) {
                token.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == ';') {
                val part = token.toString()
                token.setLength(0)
                val idx = part.indexOf(':')
                if (idx > 0) {
                    fields[part.substring(0, idx).trim().uppercase()] = part.substring(idx + 1)
                }
            } else {
                token.append(ch)
            }
        }
        if (token.isNotEmpty()) {
            val part = token.toString()
            val idx = part.indexOf(':')
            if (idx > 0) {
                fields[part.substring(0, idx).trim().uppercase()] = part.substring(idx + 1)
            }
        }
        return fields
    }

    private fun decodeBase64Utf8(raw: String): String? {
        val clean = raw.filterNot { it.isWhitespace() }
        if (clean.length < 8) return null
        val normalized = clean.replace('-', '+').replace('_', '/')
        val bytes = decodeBase64BytesPure(normalized) ?: return null
        if (bytes.isEmpty()) return null
        val text = bytes.toString(Charsets.UTF_8)
        // Ensure it looks like readable text/JSON rather than random binary bytes
        val printableCount = text.count { !it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }
        return if (printableCount == text.length) text else null
    }

    private fun decodeBase64BytesPure(input: String): ByteArray? {
        val unpadded = input.trimEnd('=')
        if (unpadded.isEmpty() || unpadded.length % 4 == 1) return null
        val out = ByteArray((unpadded.length * 3) / 4)
        var outIdx = 0
        var buffer = 0
        var bitsCollected = 0
        for (ch in unpadded) {
            val val6 = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> return null
            }
            buffer = (buffer shl 6) or val6
            bitsCollected += 6
            if (bitsCollected >= 8) {
                bitsCollected -= 8
                out[outIdx++] = ((buffer shr bitsCollected) and 0xFF).toByte()
            }
        }
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else {
                val k = pair.substring(0, eq).trim().lowercase()
                val v = runCatching {
                    URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                }.getOrDefault(pair.substring(eq + 1))
                k to v
            }
        }.toMap()
    }

    fun generateQrBitmap(content: String, sizePx: Int = 560): Bitmap? {
        if (content.isBlank() || sizePx <= 0) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1
            )
            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }
}
