package com.example

import com.example.data.AppLanguageHelper
import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import com.example.model.SimpleShareQrPayload
import com.example.model.TransferBatchFileItem
import com.example.model.TransferItemStatus
import com.example.model.TransferProgressState
import com.example.model.WireBatchManifest
import com.example.model.WireHandshake
import com.example.model.WireManifestItem
import com.example.model.WireSliceHeader
import com.example.transfer.QrConnectionHelper
import com.example.transfer.TransferProtocol
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ExampleUnitTest {

    @Test
    fun `handshake manifest and slice header serialization round trip`() {
        val handshake = WireHandshake(
            deviceName = "Pixel 9",
            role = "SENDER",
            protocolVersion = 2,
            sessionId = "sess-123",
            laneIndex = 2
        )
        val encodedHandshake = TransferProtocol.json.encodeToString(handshake)
        val decodedHandshake = TransferProtocol.json.decodeFromString<WireHandshake>(encodedHandshake)
        assertEquals(handshake, decodedHandshake)

        val manifest = WireBatchManifest(
            batchId = "batch-1",
            senderName = "Pixel 9",
            totalBytes = 104857600L,
            items = listOf(
                WireManifestItem(
                    id = "item-1",
                    name = "movie.mp4",
                    mimeType = "video/mp4",
                    sizeBytes = 104857600L,
                    category = FileCategory.VIDEO,
                    chunkCount = 25
                )
            )
        )
        val encodedManifest = TransferProtocol.json.encodeToString(manifest)
        val decodedManifest = TransferProtocol.json.decodeFromString<WireBatchManifest>(encodedManifest)
        assertEquals(manifest, decodedManifest)

        val slice = WireSliceHeader(
            fileId = "item-1",
            fileName = "movie.mp4",
            mimeType = "video/mp4",
            category = FileCategory.VIDEO,
            totalFileSize = 104857600L,
            offset = 4194304L,
            sliceLength = 4194304L,
            sliceIndex = 1,
            totalSlices = 25
        )
        val encodedSlice = TransferProtocol.json.encodeToString(slice)
        val decodedSlice = TransferProtocol.json.decodeFromString<WireSliceHeader>(encodedSlice)
        assertEquals(slice, decodedSlice)
    }

    @Test
    fun `eta and duration formatting produce readable Persian labels`() {
        assertEquals("چند لحظه", FileStorageHelper.formatEta(0))
        assertEquals("45 ثانیه", FileStorageHelper.formatEta(45))
        assertEquals("2 دقیقه و 5 ثانیه", FileStorageHelper.formatEta(125))
        assertEquals("0 ثانیه", FileStorageHelper.formatDuration(0))
        assertEquals("3 دقیقه و 20 ثانیه", FileStorageHelper.formatDuration(200))
        assertEquals("1 ساعت و 1 دقیقه و 5 ثانیه", FileStorageHelper.formatDuration(3665))
    }

    @Test
    fun `progress state holds unlimited batch file statuses`() {
        val items = (1..15).map { idx ->
            TransferBatchFileItem(
                id = "id-$idx",
                name = "file_$idx.mp4",
                sizeBytes = idx * 1024L,
                category = FileCategory.VIDEO,
                status = when {
                    idx < 5 -> TransferItemStatus.DONE
                    idx == 5 -> TransferItemStatus.IN_PROGRESS
                    else -> TransferItemStatus.WAITING
                }
            )
        }
        val state = TransferProgressState(
            isSending = false,
            totalFiles = 15,
            batchFiles = items
        )
        assertEquals(15, state.batchFiles.size)
        assertEquals(TransferItemStatus.DONE, state.batchFiles[0].status)
        assertEquals(TransferItemStatus.IN_PROGRESS, state.batchFiles[4].status)
        assertEquals(TransferItemStatus.WAITING, state.batchFiles[14].status)
    }

    @Test
    fun `qr connection payload encode and decode round trip plus ip fallback`() {
        val original = SimpleShareQrPayload(
            deviceName = "Xiaomi 11T Pro",
            lanIp = "192.168.1.24",
            lanPort = 8989,
            p2pIp = "192.168.49.1",
            p2pPort = 8988,
            p2pSsid = "DIRECT-xy-SimpleShare",
            p2pPass = "pass1234",
            p2pMac = "aa:bb:cc:dd:ee:ff"
        )
        val encoded = QrConnectionHelper.encodePayload(original)
        val decoded = QrConnectionHelper.decodePayload(encoded)
        assertEquals(original, decoded)

        val ipOnly = QrConnectionHelper.decodePayload("192.168.43.1:8990")
        assertNotNull(ipOnly)
        assertEquals("192.168.43.1", ipOnly?.lanIp)
        assertEquals(8990, ipOnly?.lanPort)

        assertNull(QrConnectionHelper.decodePayload("https://example.com"))
        assertNull(QrConnectionHelper.decodePayload("999.168.1.1"))
    }

    @Test
    fun `apk categorization and package metadata serialization work`() {
        assertEquals(
            FileCategory.APP,
            FileStorageHelper.categorize("application/vnd.android.package-archive", "App.apk")
        )
        assertEquals(
            FileCategory.APP,
            FileStorageHelper.categorize("application/octet-stream", "WhatsApp_v2.APK")
        )

        val item = WireManifestItem(
            id = "apk-1",
            name = "Telegram.apk",
            mimeType = "application/vnd.android.package-archive",
            sizeBytes = 42_000_000L,
            category = FileCategory.APP,
            chunkCount = 10,
            apkPackageName = "org.telegram.messenger"
        )
        val encodedItem = TransferProtocol.json.encodeToString(item)
        val decodedItem = TransferProtocol.json.decodeFromString<WireManifestItem>(encodedItem)
        assertEquals(item, decodedItem)

        val slice = WireSliceHeader(
            fileId = "apk-1",
            fileName = "Telegram.apk",
            mimeType = "application/vnd.android.package-archive",
            category = FileCategory.APP,
            apkPackageName = "org.telegram.messenger",
            totalFileSize = 42_000_000L,
            offset = 0L,
            sliceLength = 4_194_304L,
            sliceIndex = 0,
            totalSlices = 10
        )
        val encodedSlice = TransferProtocol.json.encodeToString(slice)
        val decodedSlice = TransferProtocol.json.decodeFromString<WireSliceHeader>(encodedSlice)
        assertEquals(slice, decodedSlice)
    }

    @Test
    fun `received files map to all five SHAREit category subfolders`() {
        assertEquals(5, FileStorageHelper.ALL_SUBFOLDERS.size)
        assertEquals("اپلیکیشن", FileStorageHelper.subfolderForCategory(FileCategory.APP))
        assertEquals("موزیک", FileStorageHelper.subfolderForCategory(FileCategory.AUDIO))
        assertEquals("عکس", FileStorageHelper.subfolderForCategory(FileCategory.IMAGE))
        assertEquals("ویدیوها", FileStorageHelper.subfolderForCategory(FileCategory.VIDEO))
        assertEquals("فایل‌ها", FileStorageHelper.subfolderForCategory(FileCategory.DOCUMENT))
        assertEquals("فایل‌ها", FileStorageHelper.subfolderForCategory(FileCategory.ARCHIVE))
        assertEquals("فایل‌ها", FileStorageHelper.subfolderForCategory(FileCategory.OTHER))
    }

    @Test
    fun `supported languages cover RTL LTR and locale lookup`() {
        assertTrue(AppLanguageHelper.supportedLanguages.size >= 40)
        listOf("fa", "ar", "ar-SA", "ar-EG", "ur", "ps", "ku", "he").forEach { tag ->
            assertTrue("Expected RTL for $tag", AppLanguageHelper.isRtl(tag))
        }
        listOf("en", "en-GB", "ru", "zh-CN", "zh-TW", "ko", "ja", "tr", "fr", "de", "es").forEach { tag ->
            assertFalse("Expected LTR for $tag", AppLanguageHelper.isRtl(tag))
        }

        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguageHelper.resolveLocale("zh-CN"))
        assertEquals(Locale.TRADITIONAL_CHINESE, AppLanguageHelper.resolveLocale("zh-TW"))
        assertEquals("ru", AppLanguageHelper.resolveLocale("ru").language)
        assertEquals("fa", AppLanguageHelper.findLanguage("unknown-xyz").tag)
        assertEquals("ja", AppLanguageHelper.findLanguage("ja").tag)
    }

    @Test
    fun `external bridge qr decoding handles ShareMe wifi and web share urls`() {
        val wifiQr = QrConnectionHelper.decodeExternalQr("WIFI:T:WPA;S:AndroidShare_8514;P:99887766;;")
        assertTrue(wifiQr is com.example.model.ExternalQrParseResult.WifiCredentials)
        val creds = wifiQr as com.example.model.ExternalQrParseResult.WifiCredentials
        assertEquals("AndroidShare_8514", creds.ssid)
        assertEquals("99887766", creds.password)

        val webQr = QrConnectionHelper.decodeExternalQr("http://192.168.49.1:8991")
        assertTrue(webQr is com.example.model.ExternalQrParseResult.WebUrl)
        assertEquals("http://192.168.49.1:8991", (webQr as com.example.model.ExternalQrParseResult.WebUrl).url)

        val nfcPayload = com.example.model.NfcExchangePayload(
            kind = "TEXT",
            text = "سلام دنیا"
        )
        val encoded = TransferProtocol.json.encodeToString(nfcPayload)
        val decoded = TransferProtocol.json.decodeFromString<com.example.model.NfcExchangePayload>(encoded)
        assertEquals(nfcPayload, decoded)
    }

    @Test
    fun `button appearance config serialization and section reordering work`() {
        val defaultCfg = com.example.model.ButtonAppearanceConfig()
        assertEquals(5, defaultCfg.sectionOrder.size)
        assertEquals(com.example.model.HomeSectionId.PRIMARY_TRANSFER, defaultCfg.sectionOrder.first())

        val moved = defaultCfg.moveSection(com.example.model.HomeSectionId.NFC_TRANSFER, -1)
            .copy(
                size = com.example.model.ButtonSizeOption.LARGE,
                shape = com.example.model.ButtonShapeOption.CIRCLE,
                colorPreset = com.example.model.ButtonColorPreset.EMERALD
            )
        assertEquals(com.example.model.HomeSectionId.NFC_TRANSFER, moved.sectionOrder[2])
        assertEquals(com.example.model.HomeSectionId.BRIDGE_SHAREME, moved.sectionOrder[3])

        val encoded = TransferProtocol.json.encodeToString(moved)
        val decoded = TransferProtocol.json.decodeFromString<com.example.model.ButtonAppearanceConfig>(encoded)
        assertEquals(moved, decoded)
    }

    @Test
    fun `wire handshake preserves backward compatibility and profile download permission`() {
        val legacyJson = """{"deviceName":"LegacyPhone","role":"SENDER","protocolVersion":2,"sessionId":"s1","laneIndex":0}"""
        val decodedLegacy = TransferProtocol.json.decodeFromString<WireHandshake>(legacyJson)
        assertEquals("LegacyPhone", decodedLegacy.deviceName)
        assertTrue(decodedLegacy.allowProfileDownload)
        assertNull(decodedLegacy.profilePhotoBase64)

        val restricted = WireHandshake(
            deviceName = "MyPhone",
            role = "RECEIVER",
            allowProfileDownload = false,
            profilePhotoBase64 = "abc123=="
        )
        val encoded = TransferProtocol.json.encodeToString(restricted)
        val decoded = TransferProtocol.json.decodeFromString<WireHandshake>(encoded)
        assertFalse(decoded.allowProfileDownload)
        assertEquals("abc123==", decoded.profilePhotoBase64)
    }
}
