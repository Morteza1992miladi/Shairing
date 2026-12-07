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
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return com.example.model.ExternalQrParseResult.WebUrl(trimmed)
        }

        if (trimmed.startsWith("{")) {
            val ssidMatch = Regex("\"(?:ssid|wifiName|networkName)\"\\s*:\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            val pwdMatch = Regex("\"(?:pwd|pass|password|passphrase)\"\\s*:\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            if (ssidMatch != null) {
                return com.example.model.ExternalQrParseResult.WifiCredentials(
                    ssid = ssidMatch.groupValues[1],
                    password = pwdMatch?.groupValues?.get(1).orEmpty()
                )
            }
            val urlMatch = Regex("\"(?:url|webUrl)\"\\s*:\\s*\"(https?://[^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(trimmed)
            if (urlMatch != null) {
                return com.example.model.ExternalQrParseResult.WebUrl(urlMatch.groupValues[1])
            }
        }

        return com.example.model.ExternalQrParseResult.Unsupported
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
