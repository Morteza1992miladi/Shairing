package com.example

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.data.StorageFolderConfig
import com.example.model.FileCategory
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import com.example.model.TransferProgressState
import com.example.transfer.BridgeHttpClient
import com.example.transfer.LocalHttpBridgeServer
import com.example.transfer.TransferCoordinator
import com.example.transfer.TransferProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SimpleShare", appName)
    }

    @Test
    fun `categorize files accurately by mime and extension`() {
        assertEquals(FileCategory.VIDEO, FileStorageHelper.categorize("video/mp4", "movie.mp4"))
        assertEquals(FileCategory.IMAGE, FileStorageHelper.categorize("image/jpeg", "photo.jpg"))
        assertEquals(FileCategory.ARCHIVE, FileStorageHelper.categorize("application/octet-stream", "backup.zip"))
        assertEquals(FileCategory.DOCUMENT, FileStorageHelper.categorize("application/pdf", "invoice.pdf"))
    }

    @Test
    fun `format bytes and speed cleanly`() {
        assertEquals("1.5 MB", FileStorageHelper.formatBytes(1_572_864L))
        assertEquals("45.0 MB/s", FileStorageHelper.formatSpeed(45.0 * 1024 * 1024))
    }

    @Test
    fun `manifest resolves MainActivity for system share send and send_multiple`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val singleImageIntent = Intent(Intent.ACTION_SEND).apply { type = "image/jpeg" }
        val singleVideoIntent = Intent(Intent.ACTION_SEND).apply { type = "video/mp4" }
        val multipleAnyIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply { type = "*/*" }

        assertTrue(pm.queryIntentActivities(singleImageIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
        assertTrue(pm.queryIntentActivities(singleVideoIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
        assertTrue(pm.queryIntentActivities(multipleAnyIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
    }

    @Test
    fun `extractSharedUris handles single, multiple, and clipData deduplication`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uri1 = Uri.parse("content://media/external/images/media/101")
        val uri2 = Uri.parse("content://media/external/video/media/202")

        val singleIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri1)
            clipData = ClipData.newRawUri("photo", uri1)
        }
        assertEquals(listOf(uri1), FileStorageHelper.extractSharedUris(context, singleIntent))

        val multiIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2))
        }
        assertEquals(listOf(uri1, uri2), FileStorageHelper.extractSharedUris(context, multiIntent))
    }

    @Test
    fun `coordinator enqueueFiles supports adding, deduplicating, and removing items`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coordinator = TransferCoordinator(context, AppPreferencesRepository(context))
        try {
            val item1 = SelectedFileItem(
                id = "1",
                uri = Uri.parse("content://test/1"),
                name = "clip1.mp4",
                sizeBytes = 1024L,
                mimeType = "video/mp4",
                category = FileCategory.VIDEO
            )
            val item2 = SelectedFileItem(
                id = "2",
                uri = Uri.parse("content://test/2"),
                name = "photo.jpg",
                sizeBytes = 512L,
                mimeType = "image/jpeg",
                category = FileCategory.IMAGE
            )

            val extraItems = (3..12).map { idx ->
                SelectedFileItem(
                    id = idx.toString(),
                    uri = Uri.parse("content://test/$idx"),
                    name = "file_$idx.pdf",
                    sizeBytes = idx * 256L,
                    mimeType = "application/pdf",
                    category = FileCategory.DOCUMENT
                )
            }

            coordinator.enqueueFiles(listOf(item1))
            coordinator.enqueueFiles(listOf(item1, item2))
            coordinator.enqueueFiles(extraItems)
            assertEquals(12, coordinator.queuedFiles.value.size)

            coordinator.removeQueuedFile("1")
            assertEquals(11, coordinator.queuedFiles.value.size)

            coordinator.clearQueuedFiles()
            assertTrue(coordinator.queuedFiles.value.isEmpty())
        } finally {
            coordinator.release()
        }
    }

    @Test
    fun `FileStorageHelper creates non-null writable normal and seekable destinations`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cfg = StorageFolderConfig(folderName = "TestFolder")

        val normalDest = FileStorageHelper.createIncomingDestination(
            context = context,
            rawFileName = "sample.txt",
            mimeType = "text/plain",
            category = FileCategory.DOCUMENT,
            storageConfig = cfg
        )
        normalDest.outputStream.use { it.write("hello-simple-share".toByteArray()) }
        normalDest.finalizeFile()
        assertNotNull(normalDest.uri)

        val seekableDest = FileStorageHelper.createIncomingSeekableDestination(
            context = context,
            rawFileName = "big_video.mp4",
            mimeType = "video/mp4",
            category = FileCategory.VIDEO,
            storageConfig = cfg
        )
        assertNotNull(seekableDest)
        seekableDest!!.fileChannel.write(java.nio.ByteBuffer.wrap("chunk-0".toByteArray()), 0L)
        seekableDest.finalizeFile()
    }

    @Test
    fun `loopback parallel transfer handles unknown zero size photo and multi-lane 9MB sliced video`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcDir = File(context.cacheDir, "loopback_src").apply { mkdirs() }

        val photoBytes = ByteArray(140 * 1024) { (it % 251).toByte() }
        val photoFile = File(srcDir, "picker_photo.jpg").apply { writeBytes(photoBytes) }

        val noteBytes = "سلام تست انتقال پایدار".toByteArray(Charsets.UTF_8)
        val noteFile = File(srcDir, "note.txt").apply { writeBytes(noteBytes) }

        val bigVideoBytes = ByteArray(9 * 1024 * 1024) { ((it * 7) % 253).toByte() }
        val bigVideoFile = File(srcDir, "big_clip.mp4").apply { writeBytes(bigVideoBytes) }

        // Intentional sizeBytes = 0L on photo to verify chunkFramed prevents desync/cancellation
        val batch1 = listOf(
            SelectedFileItem(
                id = "f-photo",
                uri = Uri.fromFile(photoFile),
                name = "picker_photo.jpg",
                sizeBytes = 0L,
                mimeType = "image/jpeg",
                category = FileCategory.IMAGE
            ),
            SelectedFileItem(
                id = "f-note",
                uri = Uri.fromFile(noteFile),
                name = "note.txt",
                sizeBytes = noteBytes.size.toLong(),
                mimeType = "text/plain",
                category = FileCategory.DOCUMENT
            ),
            SelectedFileItem(
                id = "f-video",
                uri = Uri.fromFile(bigVideoFile),
                name = "big_clip.mp4",
                sizeBytes = bigVideoBytes.size.toLong(),
                mimeType = "video/mp4",
                category = FileCategory.VIDEO
            )
        )

        ServerSocket(0).use { server ->
            val port = server.localPort
            val acceptControl = async(Dispatchers.IO) { server.accept() }
            val senderControl = Socket().apply { connect(InetSocketAddress("127.0.0.1", port), 3000) }
            val receiverControl = acceptControl.await()

            val acceptWorker = async(Dispatchers.IO) { server.accept() }
            val senderWorker = Socket().apply { connect(InetSocketAddress("127.0.0.1", port), 3000) }
            val receiverWorker = acceptWorker.await()

            val receivedRecords = CopyOnWriteArrayList<TransferHistoryRecord>()
            var batch1Completed = CompletableDeferred<TransferProgressState>()
            val recvCancel = AtomicBoolean(false)
            val sendCancel = AtomicBoolean(false)

            val receiverCoordinator = TransferProtocol.ReceiveSessionCoordinator(
                context = context,
                peerName = "SenderPhone",
                cancelFlag = recvCancel,
                activeLaneCounter = { 2 },
                storageConfigProvider = { StorageFolderConfig(folderName = "LoopbackTest") },
                onBatchStarted = {},
                onProgress = {},
                onFileReceived = { rec -> receivedRecords.add(rec) },
                onBatchCompleted = { state -> batch1Completed.complete(state) }
            )

            val recvControlJob = launch(Dispatchers.IO) {
                receiverCoordinator.runSocketReceiveLoop(receiverControl, isControlLane = true)
            }
            val recvWorkerJob = launch(Dispatchers.IO) {
                receiverCoordinator.runSocketReceiveLoop(receiverWorker, isControlLane = false)
            }

            try {
                withTimeout(25_000) {
                    val sentRecords = CopyOnWriteArrayList<TransferHistoryRecord>()
                    TransferProtocol.sendBatchParallel(
                        context = context,
                        controlSocket = senderControl,
                        allLanes = listOf(senderControl, senderWorker),
                        senderName = "SenderPhone",
                        peerName = "ReceiverPhone",
                        files = batch1,
                        cancelFlag = sendCancel,
                        onProgress = {},
                        onFileSent = { sentRecords.add(it) }
                    )
                    val completed1 = batch1Completed.await()
                    assertEquals(3, completed1.completedCount)
                    assertEquals(3, receivedRecords.size)
                    assertEquals(3, sentRecords.size)

                    val recvPhoto = receivedRecords.first { it.fileName == "picker_photo.jpg" }
                    val recvNote = receivedRecords.first { it.fileName == "note.txt" }
                    val recvVideo = receivedRecords.first { it.fileName == "big_clip.mp4" }

                    assertEquals(photoBytes.size.toLong(), recvPhoto.sizeBytes)
                    assertEquals(noteBytes.size.toLong(), recvNote.sizeBytes)
                    assertEquals(bigVideoBytes.size.toLong(), recvVideo.sizeBytes)

                    val savedPhotoBytes = FileStorageHelper.openInputStream(context, Uri.parse(recvPhoto.savedUriString))!!.use { it.readBytes() }
                    assertArrayEquals(photoBytes, savedPhotoBytes)
                    val savedVideoBytes = FileStorageHelper.openInputStream(context, Uri.parse(recvVideo.savedUriString))!!.use { it.readBytes() }
                    assertArrayEquals(bigVideoBytes, savedVideoBytes)

                    // Verify second batch works on the exact same connected sockets!
                    batch1Completed = CompletableDeferred()
                    val emptyFile = File(srcDir, "zero.bin").apply { writeBytes(ByteArray(0)) }
                    TransferProtocol.sendBatchParallel(
                        context = context,
                        controlSocket = senderControl,
                        allLanes = listOf(senderControl, senderWorker),
                        senderName = "SenderPhone",
                        peerName = "ReceiverPhone",
                        files = listOf(
                            SelectedFileItem(
                                id = "f-zero",
                                uri = Uri.fromFile(emptyFile),
                                name = "zero.bin",
                                sizeBytes = 0L,
                                mimeType = "application/octet-stream",
                                category = FileCategory.OTHER
                            )
                        ),
                        cancelFlag = sendCancel,
                        onProgress = {},
                        onFileSent = {}
                    )
                    val completed2 = batch1Completed.await()
                    assertEquals(1, completed2.completedCount)
                    assertEquals(4, receivedRecords.size)
                }
            } finally {
                recvControlJob.cancel()
                recvWorkerJob.cancel()
                runCatching { senderControl.close() }
                runCatching { senderWorker.close() }
                runCatching { receiverControl.close() }
                runCatching { receiverWorker.close() }
            }
        }
    }

    @Test
    fun `http bridge server and client round-trip upload and download accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcDir = File(context.cacheDir, "bridge_src").apply { mkdirs() }
        val payloadBytes = ByteArray(256 * 1024) { ((it * 13) % 251).toByte() }
        val testFile = File(srcDir, "bridge_sample.bin").apply { writeBytes(payloadBytes) }
        val item = SelectedFileItem(
            id = "b-1",
            uri = Uri.fromFile(testFile),
            name = "bridge_sample.bin",
            sizeBytes = payloadBytes.size.toLong(),
            mimeType = "application/octet-stream",
            category = FileCategory.OTHER
        )

        val uploadedRecords = CopyOnWriteArrayList<TransferHistoryRecord>()
        val server = LocalHttpBridgeServer(
            context = context,
            storageConfigProvider = { StorageFolderConfig(folderName = "BridgeTest") },
            onFilesReceived = { recs -> uploadedRecords.addAll(recs) }
        )

        try {
            val port = server.start(
                sendingMode = true,
                files = listOf(item),
                label = "TestBridgePeer"
            )
            assertNotNull(port)
            val baseUrl = "http://127.0.0.1:$port"

            // 1. Download flow
            val entries = BridgeHttpClient.probeAndListRemoteFiles(baseUrl)
            assertEquals(1, entries.size)
            val dlRecord = BridgeHttpClient.downloadRemoteFile(
                context = context,
                entry = entries.first(),
                storageConfig = StorageFolderConfig(folderName = "BridgeTest"),
                peerLabel = "TestBridgePeer"
            )
            assertNotNull(dlRecord)
            assertEquals(payloadBytes.size.toLong(), dlRecord!!.sizeBytes)
            val dlBytes = FileStorageHelper.openInputStream(context, Uri.parse(dlRecord.savedUriString))!!.use { it.readBytes() }
            assertArrayEquals(payloadBytes, dlBytes)

            // 2. Upload flow (fixed Content-Length & buffered multipart parser)
            val uploadedCount = BridgeHttpClient.uploadFilesToRemoteHttp(context, baseUrl, listOf(item))
            assertEquals(1, uploadedCount)
            assertEquals(1, uploadedRecords.size)
            assertEquals(payloadBytes.size.toLong(), uploadedRecords.first().sizeBytes)
            val upBytes = FileStorageHelper.openInputStream(context, Uri.parse(uploadedRecords.first().savedUriString))!!.use { it.readBytes() }
            assertArrayEquals(payloadBytes, upBytes)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `ftp bridge client lists downloads and uploads via passive ftp and ignores raw sockets`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcDir = File(context.cacheDir, "ftp_src").apply { mkdirs() }
        val uploadPayload = "FTP_UPLOAD_TEST_12345".toByteArray(Charsets.UTF_8)
        val uploadFile = File(srcDir, "up_note.txt").apply { writeBytes(uploadPayload) }
        val downloadPayload = "FTP_DOWNLOAD_DATA_67890".toByteArray(Charsets.UTF_8)

        val uploadItem = SelectedFileItem(
            id = "ftp-1",
            uri = Uri.fromFile(uploadFile),
            name = "up_note.txt",
            sizeBytes = uploadPayload.size.toLong(),
            mimeType = "text/plain",
            category = FileCategory.DOCUMENT
        )

        // 1. Raw proprietary TCP port (neither HTTP nor FTP) should NOT be treated as HTTP bridge
        ServerSocket(0).use { rawServer ->
            val rawJob = launch(Dispatchers.IO) {
                runCatching {
                    rawServer.accept().use { s ->
                        s.getInputStream().read()
                    }
                }
            }
            val probedRaw = BridgeHttpClient.probeBridgeEndpoint("127.0.0.1", rawServer.localPort)
            org.junit.Assert.assertNotEquals("http://127.0.0.1:${rawServer.localPort}", probedRaw)
            assertTrue(BridgeHttpClient.isTcpPortOpen("127.0.0.1", rawServer.localPort))
            rawJob.cancel()
        }

        // 2. Embedded mini passive FTP server for list/download/upload verification
        var capturedUploadBytes: ByteArray? = null
        ServerSocket(0).use { ctrlServer ->
            val ftpPort = ctrlServer.localPort
            val serverJob = launch(Dispatchers.IO) {
                while (!ctrlServer.isClosed) {
                    val client = runCatching { ctrlServer.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        client.use { c ->
                            val reader = c.getInputStream().bufferedReader(Charsets.UTF_8)
                            val writer = java.io.PrintWriter(java.io.OutputStreamWriter(c.getOutputStream(), Charsets.UTF_8), true)
                            writer.print("220 MiniFTP Ready\r\n")
                            writer.flush()
                            var dataServer: ServerSocket? = null
                            try {
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    val cmd = line.uppercase()
                                    when {
                                        cmd.startsWith("OPTS") -> writer.print("200 OK\r\n")
                                        cmd.startsWith("USER") -> writer.print("331 Password ok\r\n")
                                        cmd.startsWith("PASS") -> writer.print("230 Logged in\r\n")
                                        cmd.startsWith("TYPE") -> writer.print("200 Type I\r\n")
                                        cmd.startsWith("CWD") -> writer.print("250 Directory changed\r\n")
                                        cmd.startsWith("PASV") -> {
                                            dataServer?.close()
                                            val ds = ServerSocket(0)
                                            dataServer = ds
                                            val dp = ds.localPort
                                            writer.print("227 Entering Passive Mode (127,0,0,1,${dp shr 8},${dp and 0xFF})\r\n")
                                        }
                                        cmd.startsWith("LIST") -> {
                                            val ds = dataServer
                                            if (ds != null) {
                                                writer.print("150 Opening data connection\r\n")
                                                writer.flush()
                                                ds.accept().use { d ->
                                                    d.getOutputStream().write("-rw-r--r-- 1 user group ${downloadPayload.size} Dec 14 10:00 remote_hello.txt\r\n".toByteArray(Charsets.UTF_8))
                                                    d.getOutputStream().flush()
                                                }
                                                ds.close()
                                                dataServer = null
                                                writer.print("226 Transfer complete\r\n")
                                            }
                                        }
                                        cmd.startsWith("RETR") -> {
                                            val ds = dataServer
                                            if (ds != null) {
                                                writer.print("150 Opening binary data connection\r\n")
                                                writer.flush()
                                                ds.accept().use { d ->
                                                    d.getOutputStream().write(downloadPayload)
                                                    d.getOutputStream().flush()
                                                }
                                                ds.close()
                                                dataServer = null
                                                writer.print("226 Transfer complete\r\n")
                                            }
                                        }
                                        cmd.startsWith("STOR") -> {
                                            val ds = dataServer
                                            if (ds != null) {
                                                writer.print("150 Ready to receive\r\n")
                                                writer.flush()
                                                ds.accept().use { d ->
                                                    capturedUploadBytes = d.getInputStream().readBytes()
                                                }
                                                ds.close()
                                                dataServer = null
                                                writer.print("226 Transfer complete\r\n")
                                            }
                                        }
                                        cmd.startsWith("QUIT") -> {
                                            writer.print("221 Goodbye\r\n")
                                            writer.flush()
                                            break
                                        }
                                        else -> writer.print("200 OK\r\n")
                                    }
                                    writer.flush()
                                }
                            } finally {
                                runCatching { dataServer?.close() }
                            }
                        }
                    }
                }
            }

            try {
                val ftpUrl = "ftp://127.0.0.1:$ftpPort"
                assertEquals(ftpUrl, BridgeHttpClient.probeBridgeEndpoint("127.0.0.1", ftpPort))
                val entries = BridgeHttpClient.probeAndListRemoteFiles(ftpUrl)
                assertEquals(1, entries.size)
                assertEquals("remote_hello.txt", entries[0].name)

                val dlRecord = BridgeHttpClient.downloadRemoteFile(
                    context = context,
                    entry = entries[0],
                    storageConfig = StorageFolderConfig(folderName = "FtpTest"),
                    peerLabel = "ShareMe"
                )
                assertNotNull(dlRecord)
                val savedBytes = FileStorageHelper.openInputStream(context, Uri.parse(dlRecord!!.savedUriString))!!.use { it.readBytes() }
                assertArrayEquals(downloadPayload, savedBytes)

                val upCount = BridgeHttpClient.uploadFilesToRemoteHttp(context, ftpUrl, listOf(uploadItem))
                assertEquals(1, upCount)
                assertArrayEquals(uploadPayload, capturedUploadBytes)
            } finally {
                serverJob.cancel()
            }
        }
    }

    @Test
    fun `MainActivity opens and navigating to Radar activates discovery ready state`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_radar").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("role_sender_tab").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scan_qr_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_receiver_tab").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("receiver_qr_card").performScrollTo().assertIsDisplayed()
    }
}

