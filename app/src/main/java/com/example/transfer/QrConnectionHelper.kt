package com.example.transfer

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.SimpleShareQrPayload
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.serialization.encodeToString

object QrConnectionHelper {

    private val IPV4_WITH_OPTIONAL_PORT = Regex("^(\\d{1,3}(?:\\.\\d{1,3}){3})(?::(\\d{2,5}))?$")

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
            val octetsValid = ip.split('.').all { it.toIntOrNull() in 0..255 }
            if (octetsValid) {
                return SimpleShareQrPayload(
                    deviceName = ip,
                    lanIp = ip,
                    lanPort = port
                )
            }
        }

        return null
    }

    fun decodeExternalQr(rawText: String): com.example.model.ExternalQrParseResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return com.example.model.ExternalQrParseResult.Unsupported

        decodePayload(trimmed)?.let {
            return com.example.model.ExternalQrParseResult.SimpleSharePair(it)
        }

        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            val body = trimmed.substring(5)
            val fields = body.split(';').mapNotNull { part ->
                val idx = part.indexOf(':')
                if (idx > 0) part.substring(0, idx).uppercase() to part.substring(idx + 1) else null
            }.toMap()
            val ssid = fields["S"].orEmpty().trim()
            if (ssid.isNotEmpty()) {
                return com.example.model.ExternalQrParseResult.WifiCredentials(
                    ssid = ssid,
                    password = fields["P"].orEmpty(),
                    security = fields["T"].orEmpty().ifBlank { "WPA" }
                )
            }
        }

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("ftp://", ignoreCase = true)
        ) {
            return com.example.model.ExternalQrParseResult.WebUrl(trimmed)
        }

        if (trimmed.startsWith("shareit://", ignoreCase = true) ||
            trimmed.startsWith("midrop://", ignoreCase = true) ||
            trimmed.startsWith("shareme://", ignoreCase = true)
        ) {
            val query = trimmed.substringAfter('?', "")
            val params = parseQueryParams(query)
            val urlParam = params["url"] ?: params["weburl"]
            val ssid = params["ssid"] ?: params["wifiname"] ?: params["s"]
            val pwd = params["pwd"] ?: params["password"] ?: params["pass"] ?: params["p"] ?: ""
            val ip = params["ip"] ?: params["host"]
            val port = params["port"]?.toIntOrNull()
            val derivedUrl = urlParam ?: ip?.takeIf { it.isNotBlank() }?.let { "http://$it:${port ?: 2999}" }
            if (!ssid.isNullOrBlank()) {
                return com.example.model.ExternalQrParseResult.WifiCredentials(
                    ssid = ssid,
                    password = pwd,
                    url = derivedUrl,
                    hostIp = ip,
                    port = port
                )
            }
            if (!derivedUrl.isNullOrBlank()) {
                return com.example.model.ExternalQrParseResult.WebUrl(derivedUrl)
            }
        }

        if (trimmed.startsWith("{")) {
            val ssidMatch = Regex("\"(?:ssid|wifiName|networkName|apName)\"\\s*:\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val pwdMatch = Regex("\"(?:pwd|pass|password|passphrase|apPwd)\"\\s*:\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val urlMatch = Regex("\"(?:url|webUrl)\"\\s*:\\s*\"((?:https?|ftp)://[^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val ipMatch = Regex("\"(?:ip|host|ipAddress)\"\\s*:\\s*\"(\\d{1,3}(?:\\.\\d{1,3}){3})\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val portMatch = Regex("\"(?:port|httpPort)\"\\s*:\\s*(\\d{2,5})", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val derivedUrl = urlMatch?.groupValues?.get(1)
                ?: ipMatch?.groupValues?.get(1)?.let { ip ->
                    val port = portMatch?.groupValues?.get(1)?.toIntOrNull() ?: 2999
                    "http://$ip:$port"
                }

            if (ssidMatch != null) {
                return com.example.model.ExternalQrParseResult.WifiCredentials(
                    ssid = ssidMatch.groupValues[1],
                    password = pwdMatch?.groupValues?.get(1).orEmpty(),
                    url = derivedUrl,
                    hostIp = ipMatch?.groupValues?.get(1),
                    port = portMatch?.groupValues?.get(1)?.toIntOrNull()
                )
            }
            if (derivedUrl != null) {
                return com.example.model.ExternalQrParseResult.WebUrl(derivedUrl)
            }
        }

        return com.example.model.ExternalQrParseResult.Unsupported
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else {
                val k = pair.substring(0, eq).trim().lowercase()
                val v = runCatching {
                    java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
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
