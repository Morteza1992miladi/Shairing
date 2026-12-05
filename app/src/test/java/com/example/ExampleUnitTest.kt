package com.example

import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import com.example.model.WireBatchManifest
import com.example.model.WireHandshake
import com.example.model.WireManifestItem
import com.example.transfer.TransferProtocol
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `handshake and manifest serialization round trip`() {
        val handshake = WireHandshake(deviceName = "Pixel 9", role = "SENDER", protocolVersion = 1)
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
                    category = FileCategory.VIDEO
                )
            )
        )
        val encodedManifest = TransferProtocol.json.encodeToString(manifest)
        val decodedManifest = TransferProtocol.json.decodeFromString<WireBatchManifest>(encodedManifest)
        assertEquals(manifest, decodedManifest)
    }

    @Test
    fun `eta formatting produces readable Persian labels`() {
        assertEquals("چند لحظه", FileStorageHelper.formatEta(0))
        assertEquals("45 ثانیه", FileStorageHelper.formatEta(45))
        assertEquals("2 دقیقه و 5 ثانیه", FileStorageHelper.formatEta(125))
    }
}
