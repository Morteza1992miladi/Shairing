package com.example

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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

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
}
