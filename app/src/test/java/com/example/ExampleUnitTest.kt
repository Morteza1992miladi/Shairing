package com.example

import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import com.example.model.WireBatchManifest
import com.example.model.WireHandshake
import com.example.model.WireManifestItem
import com.example.model.WireSliceHeader
import com.example.transfer.TransferProtocol
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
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
}
