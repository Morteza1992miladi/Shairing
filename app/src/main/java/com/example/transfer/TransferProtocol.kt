package com.example.transfer

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.FileStorageHelper
import com.example.data.SeekableIncomingDestination
import com.example.data.StorageFolderConfig
import com.example.model.SelectedFileItem
import com.example.model.TransferBatchFileItem
import com.example.model.TransferHistoryRecord
import com.example.model.TransferItemStatus
import com.example.model.TransferProgressState
import com.example.model.WireBatchManifest
import com.example.model.WireHandshake
import com.example.model.WireManifestItem
import com.example.model.WireSliceHeader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FileInputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object TransferProtocol {
    const val MAGIC: Int = 0x53485442 // "SHTB"
    const val PORT_WIFI_DIRECT: Int = 8988
    const val PORT_LAN: Int = 8989

    const val MAX_PARALLEL_LANES: Int = 4
    const val IO_BUFFER_SIZE: Int = 1024 * 1024 // 1 MB double-buffered block
    const val SOCKET_BUFFER_SIZE: Int = 4 * 1024 * 1024 // 4 MB TCP window hint
    const val SLICE_THRESHOLD_BYTES: Long = 8L * 1024L * 1024L // Split files >= 8 MB across lanes
    const val SLICE_SIZE_BYTES: Long = 4L * 1024L * 1024L // 4 MB parallel slice size

    const val PACKET_MANIFEST: Byte = 2
    const val PACKET_FILE_HEADER: Byte = 3
    const val PACKET_BATCH_COMPLETE: Byte = 4
    const val PACKET_CANCEL: Byte = 5
    const val PACKET_GOODBYE: Byte = 6
    const val PACKET_FILE_SLICE: Byte = 7

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun configureServerSocket(serverSocket: ServerSocket) {
        runCatching {
            serverSocket.reuseAddress = true
            serverSocket.receiveBufferSize = SOCKET_BUFFER_SIZE
        }
    }

    fun configureHighSpeedSocket(socket: Socket) {
        runCatching {
            socket.tcpNoDelay = true
            socket.sendBufferSize = SOCKET_BUFFER_SIZE
            socket.receiveBufferSize = SOCKET_BUFFER_SIZE
            socket.trafficClass = 0x08 // IPTOS_THROUGHPUT
            socket.keepAlive = true
            socket.setPerformancePreferences(0, 1, 2)
        }
    }

    fun writeHandshake(out: DataOutputStream, handshake: WireHandshake) {
        out.writeInt(MAGIC)
        val payload = json.encodeToString(handshake).toByteArray(Charsets.UTF_8)
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    fun readHandshake(input: DataInputStream, context: Context? = null): WireHandshake {
        val lctx = context?.let { AppLanguageHelper.createLocalizedContext(it) }
        val magic = input.readInt()
        if (magic != MAGIC) {
            throw IllegalStateException(lctx?.getString(R.string.err_invalid_protocol) ?: "Invalid protocol")
        }
        val len = input.readInt()
        if (len <= 0 || len > 64 * 1024) {
            throw IllegalStateException(lctx?.getString(R.string.err_invalid_handshake) ?: "Invalid handshake size")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return json.decodeFromString(bytes.toString(Charsets.UTF_8))
    }

    private sealed interface SendWorkItem {
        data class WholeFile(val item: SelectedFileItem, val index: Int) : SendWorkItem
        data class FileSlice(
            val item: SelectedFileItem,
            val index: Int,
            val offset: Long,
            val sliceLength: Long,
            val sliceIndex: Int,
            val totalSlices: Int,
            val sharedChannel: FileChannel,
            val remainingSlices: AtomicInteger,
            val pfd: ParcelFileDescriptor,
            val fis: FileInputStream,
            val fileStartNanos: Long
        ) : SendWorkItem
    }

    suspend fun sendBatchParallel(
        context: Context,
        controlSocket: Socket,
        allLanes: List<Socket>,
        senderName: String,
        peerName: String,
        files: List<SelectedFileItem>,
        cancelFlag: AtomicBoolean,
        onProgress: (TransferProgressState) -> Unit,
        onFileSent: suspend (TransferHistoryRecord) -> Unit
    ) = withContext(Dispatchers.IO) {
        val lctx = AppLanguageHelper.createLocalizedContext(context)
        val activeLanes = allLanes.filter { !it.isClosed && it.isConnected }.ifEmpty { listOf(controlSocket) }
        val laneCount = activeLanes.size
        val controlOut = DataOutputStream(BufferedOutputStream(controlSocket.getOutputStream(), 64 * 1024))
        val controlMutex = Mutex()

        val totalBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val workItems = mutableListOf<SendWorkItem>()
        val manifestItems = mutableListOf<WireManifestItem>()
        val openChannelsToClose = mutableListOf<Pair<FileInputStream, ParcelFileDescriptor>>()

        for ((index, item) in files.withIndex()) {
            var usedSlicing = false
            if (laneCount > 1 && item.sizeBytes >= SLICE_THRESHOLD_BYTES) {
                val pfd = FileStorageHelper.openReadOnlyParcelFileDescriptor(context, item.uri)
                if (pfd != null) {
                    val fis = FileInputStream(pfd.fileDescriptor)
                    val channel = fis.channel
                    val actualSize = runCatching { channel.size() }.getOrDefault(-1L)
                    if (actualSize >= SLICE_THRESHOLD_BYTES) {
                        val totalSlices = ((actualSize + SLICE_SIZE_BYTES - 1L) / SLICE_SIZE_BYTES).toInt()
                        val remaining = AtomicInteger(totalSlices)
                        val startNanos = System.nanoTime()
                        openChannelsToClose += (fis to pfd)
                        manifestItems += WireManifestItem(
                            id = item.id,
                            name = item.name,
                            mimeType = item.mimeType,
                            sizeBytes = actualSize,
                            category = item.category,
                            chunkCount = totalSlices,
                            apkPackageName = item.apkPackageName
                        )
                        var offset = 0L
                        var sliceIdx = 0
                        while (offset < actualSize) {
                            val len = minOf(SLICE_SIZE_BYTES, actualSize - offset)
                            workItems += SendWorkItem.FileSlice(
                                item = item,
                                index = index,
                                offset = offset,
                                sliceLength = len,
                                sliceIndex = sliceIdx,
                                totalSlices = totalSlices,
                                sharedChannel = channel,
                                remainingSlices = remaining,
                                pfd = pfd,
                                fis = fis,
                                fileStartNanos = startNanos
                            )
                            offset += len
                            sliceIdx++
                        }
                        usedSlicing = true
                    } else {
                        runCatching { fis.close() }
                        runCatching { pfd.close() }
                    }
                }
            }

            if (!usedSlicing) {
                manifestItems += WireManifestItem(
                    id = item.id,
                    name = item.name,
                    mimeType = item.mimeType,
                    sizeBytes = item.sizeBytes,
                    category = item.category,
                    chunkCount = 1,
                    apkPackageName = item.apkPackageName,
                    chunkFramed = true
                )
                workItems += SendWorkItem.WholeFile(item = item, index = index)
            }
        }

        try {
            val manifest = WireBatchManifest(
                batchId = UUID.randomUUID().toString(),
                senderName = senderName,
                totalBytes = totalBytes,
                items = manifestItems
            )
            controlMutex.withLock {
                writePacket(controlOut, PACKET_MANIFEST, json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            }

            val workChannel = Channel<SendWorkItem>(Channel.UNLIMITED)
            workItems.forEach { workChannel.trySend(it) }
            workChannel.close()

            val totalTransferred = AtomicLong(0L)
            val completedFilesCount = AtomicInteger(0)
            val batchStartTimeMs = System.currentTimeMillis()
            val batchStartNanos = System.nanoTime()
            val lastTickNanos = AtomicLong(batchStartNanos)
            val lastTickBytes = AtomicLong(0L)
            val speedLock = Any()
            var smoothedSpeed = 0.0
            val itemStatuses = ConcurrentHashMap<String, TransferItemStatus>().apply {
                files.forEach { put(it.id, TransferItemStatus.WAITING) }
            }

            fun snapshotBatchFiles(): List<TransferBatchFileItem> = files.map { f ->
                TransferBatchFileItem(
                    id = f.id,
                    name = f.name,
                    sizeBytes = f.sizeBytes,
                    category = f.category,
                    status = itemStatuses[f.id] ?: TransferItemStatus.WAITING,
                    uri = f.uri
                )
            }

            onProgress(
                TransferProgressState(
                    isSending = true,
                    peerName = peerName,
                    currentFileName = files.firstOrNull()?.name.orEmpty(),
                    currentFileIndex = 1,
                    totalFiles = files.size,
                    bytesTransferred = 0L,
                    totalBytes = totalBytes,
                    currentFileBytes = 0L,
                    currentFileSize = files.firstOrNull()?.sizeBytes ?: 0L,
                    speedBytesPerSec = 0.0,
                    etaSeconds = 0L,
                    elapsedSeconds = 0L,
                    startTimeMillis = batchStartTimeMs,
                    completedCount = 0,
                    activeLanes = laneCount,
                    batchFiles = snapshotBatchFiles()
                )
            )

            fun reportProgress(currentName: String, currentIdx: Int, fileBytes: Long, fileSize: Long) {
                val now = System.nanoTime()
                val prevTick = lastTickNanos.get()
                val elapsedSec = (now - prevTick) / 1_000_000_000.0
                if (elapsedSec >= 0.16 && lastTickNanos.compareAndSet(prevTick, now)) {
                    val transferredNow = totalTransferred.get()
                    val prevBytes = lastTickBytes.getAndSet(transferredNow)
                    val deltaBytes = (transferredNow - prevBytes).coerceAtLeast(0L)
                    val instantSpeed = deltaBytes / elapsedSec
                    val currentSpeed = synchronized(speedLock) {
                        smoothedSpeed = if (smoothedSpeed <= 0.0) instantSpeed else (smoothedSpeed * 0.55 + instantSpeed * 0.45)
                        smoothedSpeed
                    }
                    val remainingBytes = (totalBytes - transferredNow).coerceAtLeast(0L)
                    val etaSec = if (currentSpeed > 1024.0) (remainingBytes / currentSpeed).toLong() else 0L
                    val totalElapsedSeconds = ((now - batchStartNanos) / 1_000_000_000L).coerceAtLeast(0L)

                    onProgress(
                        TransferProgressState(
                            isSending = true,
                            peerName = peerName,
                            currentFileName = currentName,
                            currentFileIndex = currentIdx + 1,
                            totalFiles = files.size,
                            bytesTransferred = transferredNow,
                            totalBytes = totalBytes.coerceAtLeast(transferredNow),
                            currentFileBytes = fileBytes,
                            currentFileSize = fileSize.coerceAtLeast(fileBytes),
                            speedBytesPerSec = currentSpeed,
                            etaSeconds = etaSec,
                            elapsedSeconds = totalElapsedSeconds,
                            startTimeMillis = batchStartTimeMs,
                            completedCount = completedFilesCount.get(),
                            activeLanes = laneCount,
                            batchFiles = snapshotBatchFiles()
                        )
                    )
                }
            }

            coroutineScope {
                val laneJobs = activeLanes.mapIndexed { idx, socket ->
                    launch(Dispatchers.IO) {
                        val out = if (socket === controlSocket) {
                            controlOut
                        } else {
                            DataOutputStream(BufferedOutputStream(socket.getOutputStream(), IO_BUFFER_SIZE))
                        }

                        // Pre-allocate pooled 1 MB buffers for double-buffered Disk->Network pipeline
                        val bufferPool = Channel<ByteArray>(4)
                        repeat(4) { bufferPool.trySend(ByteArray(IO_BUFFER_SIZE)) }

                        for (work in workChannel) {
                            if (cancelFlag.get() || !isActive) {
                                throw TransferCancelledException(lctx.getString(R.string.err_transfer_cancelled))
                            }

                            when (work) {
                                is SendWorkItem.WholeFile -> {
                                    val item = work.item
                                    itemStatuses[item.id] = TransferItemStatus.IN_PROGRESS
                                    val headerBytes = json.encodeToString(manifestItems[work.index]).toByteArray(Charsets.UTF_8)
                                    val fileStartNanos = System.nanoTime()

                                    val inputStream = FileStorageHelper.openInputStream(context, item.uri)
                                        ?: throw IllegalStateException(lctx.getString(R.string.err_read_file, item.name))

                                    val dataQueue = Channel<Pair<ByteArray, Int>>(3)
                                    val fileTransferred = AtomicLong(0L)

                                    val readerJob = launch(Dispatchers.IO) {
                                        try {
                                            inputStream.use { stream ->
                                                val bufferedIn = BufferedInputStream(stream, IO_BUFFER_SIZE)
                                                while (isActive && !cancelFlag.get()) {
                                                    val buf = bufferPool.receive()
                                                    val read = bufferedIn.read(buf)
                                                    if (read <= 0) {
                                                        bufferPool.trySend(buf)
                                                        break
                                                    }
                                                    dataQueue.send(buf to read)
                                                }
                                            }
                                            dataQueue.close()
                                        } catch (t: Throwable) {
                                            dataQueue.close(t)
                                        }
                                    }

                                    try {
                                        if (socket === controlSocket) {
                                            controlMutex.withLock {
                                                writePacket(out, PACKET_FILE_HEADER, headerBytes)
                                                for ((buf, len) in dataQueue) {
                                                    if (cancelFlag.get() || !isActive) {
                                                        bufferPool.trySend(buf)
                                                        throw TransferCancelledException(lctx.getString(R.string.err_transfer_cancelled))
                                                    }
                                                    out.writeInt(len)
                                                    out.write(buf, 0, len)
                                                    bufferPool.trySend(buf)
                                                    val fBytes = fileTransferred.addAndGet(len.toLong())
                                                    totalTransferred.addAndGet(len.toLong())
                                                    reportProgress(item.name, work.index, fBytes, item.sizeBytes.coerceAtLeast(fBytes))
                                                }
                                                out.writeInt(0) // End-of-file sentinel for chunkFramed stream
                                                out.flush()
                                            }
                                        } else {
                                            writePacket(out, PACKET_FILE_HEADER, headerBytes)
                                            for ((buf, len) in dataQueue) {
                                                if (cancelFlag.get() || !isActive) {
                                                    bufferPool.trySend(buf)
                                                    throw TransferCancelledException(lctx.getString(R.string.err_transfer_cancelled))
                                                }
                                                out.writeInt(len)
                                                out.write(buf, 0, len)
                                                bufferPool.trySend(buf)
                                                val fBytes = fileTransferred.addAndGet(len.toLong())
                                                totalTransferred.addAndGet(len.toLong())
                                                reportProgress(item.name, work.index, fBytes, item.sizeBytes.coerceAtLeast(fBytes))
                                            }
                                            out.writeInt(0) // End-of-file sentinel for chunkFramed stream
                                            out.flush()
                                        }
                                        readerJob.join()
                                    } finally {
                                        readerJob.cancel()
                                    }

                                    val fileDurationSec = ((System.nanoTime() - fileStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                                    val sentBytes = fileTransferred.get()
                                    itemStatuses[item.id] = TransferItemStatus.DONE
                                    completedFilesCount.incrementAndGet()
                                    onFileSent(
                                        TransferHistoryRecord(
                                            id = item.id,
                                            fileName = item.name,
                                            sizeBytes = sentBytes,
                                            mimeType = item.mimeType,
                                            category = item.category,
                                            peerName = peerName,
                                            isIncoming = false,
                                            savedUriString = item.uri.toString(),
                                            timestampMillis = System.currentTimeMillis(),
                                            speedBytesPerSec = sentBytes / fileDurationSec,
                                            durationSeconds = fileDurationSec.toLong(),
                                            apkPackageName = item.apkPackageName
                                        )
                                    )
                                }

                                is SendWorkItem.FileSlice -> {
                                    val item = work.item
                                    if (itemStatuses[item.id] == TransferItemStatus.WAITING) {
                                        itemStatuses[item.id] = TransferItemStatus.IN_PROGRESS
                                    }
                                    val sliceHeader = WireSliceHeader(
                                        fileId = item.id,
                                        fileName = item.name,
                                        mimeType = item.mimeType,
                                        category = item.category,
                                        totalFileSize = item.sizeBytes,
                                        offset = work.offset,
                                        sliceLength = work.sliceLength,
                                        sliceIndex = work.sliceIndex,
                                        totalSlices = work.totalSlices,
                                        apkPackageName = item.apkPackageName
                                    )
                                    val headerBytes = json.encodeToString(sliceHeader).toByteArray(Charsets.UTF_8)

                                    fun streamSliceToOut() {
                                        writePacket(out, PACKET_FILE_SLICE, headerBytes)
                                        val buf = ByteArray(IO_BUFFER_SIZE)
                                        val bb = ByteBuffer.wrap(buf)
                                        var pos = work.offset
                                        var remaining = work.sliceLength
                                        while (remaining > 0L) {
                                            if (cancelFlag.get() || !isActive) {
                                                throw TransferCancelledException(lctx.getString(R.string.err_transfer_cancelled))
                                            }
                                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                            bb.clear()
                                            bb.limit(toRead)
                                            val read = work.sharedChannel.read(bb, pos)
                                            if (read <= 0) break
                                            out.write(buf, 0, read)
                                            pos += read
                                            remaining -= read
                                            totalTransferred.addAndGet(read.toLong())
                                            reportProgress(item.name, work.index, pos, item.sizeBytes)
                                        }
                                        out.flush()
                                    }

                                    if (socket === controlSocket) {
                                        controlMutex.withLock { streamSliceToOut() }
                                    } else {
                                        streamSliceToOut()
                                    }

                                    if (work.remainingSlices.decrementAndGet() == 0) {
                                        runCatching { work.fis.close() }
                                        runCatching { work.pfd.close() }
                                        itemStatuses[item.id] = TransferItemStatus.DONE
                                        val fileDurationSec = ((System.nanoTime() - work.fileStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                                        completedFilesCount.incrementAndGet()
                                        onFileSent(
                                                TransferHistoryRecord(
                                                id = item.id,
                                                fileName = item.name,
                                                sizeBytes = item.sizeBytes,
                                                mimeType = item.mimeType,
                                                category = item.category,
                                                peerName = peerName,
                                                isIncoming = false,
                                                savedUriString = item.uri.toString(),
                                                timestampMillis = System.currentTimeMillis(),
                                                speedBytesPerSec = item.sizeBytes / fileDurationSec,
                                                durationSeconds = fileDurationSec.toLong(),
                                                apkPackageName = item.apkPackageName
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                laneJobs.joinAll()
            }

            if (cancelFlag.get()) {
                controlMutex.withLock {
                    controlOut.writeByte(PACKET_CANCEL.toInt())
                    controlOut.flush()
                }
                throw TransferCancelledException(lctx.getString(R.string.err_transfer_cancelled))
            }

            controlMutex.withLock {
                controlOut.writeByte(PACKET_BATCH_COMPLETE.toInt())
                controlOut.flush()
            }

            val totalElapsedSec = ((System.nanoTime() - batchStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
            val totalElapsedWholeSec = ((System.nanoTime() - batchStartNanos) / 1_000_000_000L).coerceAtLeast(0L)
            val finalBytes = totalTransferred.get()
            onProgress(
                TransferProgressState(
                    isSending = true,
                    peerName = peerName,
                    currentFileName = files.lastOrNull()?.name.orEmpty(),
                    currentFileIndex = files.size,
                    totalFiles = files.size,
                    bytesTransferred = finalBytes,
                    totalBytes = finalBytes,
                    currentFileBytes = files.lastOrNull()?.sizeBytes ?: 0L,
                    currentFileSize = files.lastOrNull()?.sizeBytes ?: 0L,
                    speedBytesPerSec = finalBytes / totalElapsedSec,
                    etaSeconds = 0L,
                    elapsedSeconds = totalElapsedWholeSec,
                    startTimeMillis = batchStartTimeMs,
                    completedCount = files.size,
                    activeLanes = laneCount,
                    batchFiles = snapshotBatchFiles()
                )
            )
        } catch (t: Throwable) {
            if (cancelFlag.get()) {
                runCatching {
                    controlMutex.withLock {
                        controlOut.writeByte(PACKET_CANCEL.toInt())
                        controlOut.flush()
                    }
                }
            }
            throw t
        } finally {
            openChannelsToClose.forEach { (fis, pfd) ->
                runCatching { fis.close() }
                runCatching { pfd.close() }
            }
        }
    }

    class ReceiveSessionCoordinator(
        private val context: Context,
        private val peerName: String,
        private val cancelFlag: AtomicBoolean,
        private val activeLaneCounter: () -> Int,
        private val storageConfigProvider: suspend () -> StorageFolderConfig = { StorageFolderConfig() },
        private val onBatchStarted: (TransferProgressState) -> Unit,
        private val onProgress: (TransferProgressState) -> Unit,
        private val onFileReceived: suspend (TransferHistoryRecord) -> Unit,
        private val onBatchCompleted: (TransferProgressState) -> Unit
    ) {
        private fun lctx(): Context = AppLanguageHelper.createLocalizedContext(context)

        @Volatile
        private var currentStorageConfig: StorageFolderConfig = StorageFolderConfig()
        private class ActiveSlicedFile(
            val destination: SeekableIncomingDestination,
            val remainingSlices: AtomicInteger,
            val startNanos: Long
        )

        private val activeSlicedFiles = ConcurrentHashMap<String, ActiveSlicedFile>()
        private val slicedFileCreateLock = Any()

        @Volatile
        private var currentManifest: WireBatchManifest? = null

        @Volatile
        private var batchCompletionSignal: CompletableDeferred<Unit>? = null

        private val remainingItemsInBatch = AtomicInteger(0)
        private val completedFilesCount = AtomicInteger(0)
        private val totalReceived = AtomicLong(0L)
        private val batchStartTimeMs = AtomicLong(System.currentTimeMillis())
        private val batchStartNanos = AtomicLong(System.nanoTime())
        private val lastTickNanos = AtomicLong(System.nanoTime())
        private val lastTickBytes = AtomicLong(0L)
        private val speedLock = Any()
        private var smoothedSpeed = 0.0
        private val itemStatuses = ConcurrentHashMap<String, TransferItemStatus>()
        private val receivedUris = ConcurrentHashMap<String, Uri>()

        private fun snapshotBatchFiles(): List<TransferBatchFileItem> {
            return currentManifest?.items?.map { item ->
                TransferBatchFileItem(
                    id = item.id,
                    name = item.name,
                    sizeBytes = item.sizeBytes,
                    category = item.category,
                    status = itemStatuses[item.id] ?: TransferItemStatus.WAITING,
                    uri = receivedUris[item.id]
                )
            }.orEmpty()
        }

        private fun reportProgress(fileName: String, fileBytes: Long, fileSize: Long) {
            val manifest = currentManifest ?: return
            val now = System.nanoTime()
            val prevTick = lastTickNanos.get()
            val elapsedSec = (now - prevTick) / 1_000_000_000.0
            if (elapsedSec >= 0.16 && lastTickNanos.compareAndSet(prevTick, now)) {
                val receivedNow = totalReceived.get()
                val prevBytes = lastTickBytes.getAndSet(receivedNow)
                val deltaBytes = (receivedNow - prevBytes).coerceAtLeast(0L)
                val instantSpeed = deltaBytes / elapsedSec
                val currentSpeed = synchronized(speedLock) {
                    smoothedSpeed = if (smoothedSpeed <= 0.0) instantSpeed else (smoothedSpeed * 0.55 + instantSpeed * 0.45)
                    smoothedSpeed
                }
                val bytesLeft = (manifest.totalBytes - receivedNow).coerceAtLeast(0L)
                val etaSec = if (currentSpeed > 1024.0) (bytesLeft / currentSpeed).toLong() else 0L
                val doneCount = completedFilesCount.get()
                val totalElapsedWholeSec = ((now - batchStartNanos.get()) / 1_000_000_000L).coerceAtLeast(0L)

                onProgress(
                    TransferProgressState(
                        isSending = false,
                        peerName = peerName,
                        currentFileName = fileName,
                        currentFileIndex = (doneCount + 1).coerceAtMost(manifest.items.size),
                        totalFiles = manifest.items.size,
                        bytesTransferred = receivedNow,
                        totalBytes = manifest.totalBytes.coerceAtLeast(receivedNow),
                        currentFileBytes = fileBytes,
                        currentFileSize = fileSize,
                        speedBytesPerSec = currentSpeed,
                        etaSeconds = etaSec,
                        elapsedSeconds = totalElapsedWholeSec,
                        startTimeMillis = batchStartTimeMs.get(),
                        completedCount = doneCount,
                        activeLanes = activeLaneCounter(),
                        batchFiles = snapshotBatchFiles()
                    )
                )
            }
        }

        private fun markOneFileFinished() {
            completedFilesCount.incrementAndGet()
            if (remainingItemsInBatch.decrementAndGet() <= 0) {
                batchCompletionSignal?.complete(Unit)
            }
        }

        fun failBatch(cause: Throwable) {
            batchCompletionSignal?.completeExceptionally(cause)
        }

        suspend fun runSocketReceiveLoop(socket: Socket, isControlLane: Boolean) = withContext(Dispatchers.IO) {
            val input = DataInputStream(BufferedInputStream(socket.getInputStream(), IO_BUFFER_SIZE))
            val bufferPool = Channel<ByteArray>(4)
            repeat(4) { bufferPool.trySend(ByteArray(IO_BUFFER_SIZE)) }

            while (currentCoroutineContext().isActive && !socket.isClosed) {
                val packetType = try {
                    input.readByte()
                } catch (_: EOFException) {
                    break
                } catch (e: java.net.SocketException) {
                    if (socket.isClosed || !currentCoroutineContext().isActive) break else throw e
                }

                when (packetType) {
                    PACKET_MANIFEST -> {
                        val payload = readPayload(input, context)
                        val manifest = json.decodeFromString<WireBatchManifest>(payload.toString(Charsets.UTF_8))
                        currentStorageConfig = runCatching { storageConfigProvider() }.getOrDefault(StorageFolderConfig())
                        currentManifest = manifest
                        itemStatuses.clear()
                        receivedUris.clear()
                        manifest.items.forEach { itemStatuses[it.id] = TransferItemStatus.WAITING }
                        remainingItemsInBatch.set(manifest.items.size)
                        completedFilesCount.set(0)
                        totalReceived.set(0L)
                        lastTickBytes.set(0L)
                        val nowMs = System.currentTimeMillis()
                        val now = System.nanoTime()
                        batchStartTimeMs.set(nowMs)
                        batchStartNanos.set(now)
                        lastTickNanos.set(now)
                        synchronized(speedLock) { smoothedSpeed = 0.0 }
                        batchCompletionSignal = CompletableDeferred()

                        onBatchStarted(
                            TransferProgressState(
                                isSending = false,
                                peerName = peerName,
                                currentFileName = manifest.items.firstOrNull()?.name.orEmpty(),
                                currentFileIndex = 1,
                                totalFiles = manifest.items.size,
                                bytesTransferred = 0L,
                                totalBytes = manifest.totalBytes,
                                currentFileBytes = 0L,
                                currentFileSize = manifest.items.firstOrNull()?.sizeBytes ?: 0L,
                                speedBytesPerSec = 0.0,
                                etaSeconds = 0L,
                                elapsedSeconds = 0L,
                                startTimeMillis = nowMs,
                                completedCount = 0,
                                activeLanes = activeLaneCounter(),
                                batchFiles = snapshotBatchFiles()
                            )
                        )
                    }

                    PACKET_FILE_HEADER -> {
                        val payload = readPayload(input, context)
                        val item = json.decodeFromString<WireManifestItem>(payload.toString(Charsets.UTF_8))
                        itemStatuses[item.id] = TransferItemStatus.IN_PROGRESS
                        val storageCfg = runCatching { storageConfigProvider() }.getOrDefault(currentStorageConfig)
                        val destination = FileStorageHelper.createIncomingDestination(
                            context = context,
                            rawFileName = item.name,
                            mimeType = item.mimeType,
                            category = item.category,
                            storageConfig = storageCfg
                        )

                        var fileReceived = 0L
                        val fileStartNanos = System.nanoTime()
                        var completedCleanly = false

                        val writeQueue = Channel<Pair<ByteArray, Int>>(3)
                        val writerError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
                        coroutineScope {
                            val writerJob = launch(Dispatchers.IO) {
                                try {
                                    destination.outputStream.buffered(IO_BUFFER_SIZE).use { fileOut ->
                                        for ((buf, len) in writeQueue) {
                                            fileOut.write(buf, 0, len)
                                            bufferPool.trySend(buf)
                                        }
                                        fileOut.flush()
                                    }
                                } catch (t: Throwable) {
                                    writerError.set(t)
                                    writeQueue.close(t)
                                }
                            }

                            try {
                                if (item.chunkFramed) {
                                    while (true) {
                                        if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                                            throw TransferCancelledException(lctx().getString(R.string.err_transfer_cancelled))
                                        }
                                        val chunkLen = input.readInt()
                                        if (chunkLen == 0) break
                                        if (chunkLen < 0 || chunkLen > 16 * 1024 * 1024) {
                                            throw IllegalStateException(lctx().getString(R.string.err_invalid_packet))
                                        }
                                        var chunkRemaining = chunkLen
                                        while (chunkRemaining > 0) {
                                            if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                                                throw TransferCancelledException(lctx().getString(R.string.err_transfer_cancelled))
                                            }
                                            val buf = bufferPool.receive()
                                            val toRead = minOf(buf.size, chunkRemaining)
                                            try {
                                                input.readFully(buf, 0, toRead)
                                            } catch (t: Throwable) {
                                                bufferPool.trySend(buf)
                                                throw t
                                            }
                                            writeQueue.send(buf to toRead)
                                            chunkRemaining -= toRead
                                            fileReceived += toRead
                                            totalReceived.addAndGet(toRead.toLong())
                                            reportProgress(item.name, fileReceived, item.sizeBytes.coerceAtLeast(fileReceived))
                                        }
                                    }
                                } else {
                                    var remaining = item.sizeBytes
                                    while (remaining > 0L) {
                                        if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                                            throw TransferCancelledException(lctx().getString(R.string.err_transfer_cancelled))
                                        }
                                        val buf = bufferPool.receive()
                                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                        val read = input.read(buf, 0, toRead)
                                        if (read < 0) {
                                            bufferPool.trySend(buf)
                                            throw EOFException(lctx().getString(R.string.err_eof_file))
                                        }
                                        writeQueue.send(buf to read)
                                        remaining -= read
                                        fileReceived += read
                                        totalReceived.addAndGet(read.toLong())
                                        reportProgress(item.name, fileReceived, item.sizeBytes)
                                    }
                                }
                                writeQueue.close()
                                writerJob.join()
                                writerError.get()?.let { throw it }
                                destination.finalizeFile()
                                completedCleanly = true
                            } finally {
                                writeQueue.close()
                                if (!completedCleanly) {
                                    writerJob.cancel()
                                    destination.discardFile()
                                }
                            }
                        }

                        val fileDurationSec = ((System.nanoTime() - fileStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                        onFileReceived(
                            TransferHistoryRecord(
                                id = item.id,
                                fileName = item.name,
                                sizeBytes = fileReceived,
                                mimeType = item.mimeType,
                                category = item.category,
                                peerName = peerName,
                                isIncoming = true,
                                savedUriString = destination.uri.toString(),
                                timestampMillis = System.currentTimeMillis(),
                                speedBytesPerSec = fileReceived / fileDurationSec,
                                durationSeconds = fileDurationSec.toLong(),
                                apkPackageName = item.apkPackageName
                            )
                        )
                        receivedUris[item.id] = destination.uri
                        itemStatuses[item.id] = TransferItemStatus.DONE
                        markOneFileFinished()
                    }

                    PACKET_FILE_SLICE -> {
                        val payload = readPayload(input, context)
                        val slice = json.decodeFromString<WireSliceHeader>(payload.toString(Charsets.UTF_8))
                        if (itemStatuses[slice.fileId] == null || itemStatuses[slice.fileId] == TransferItemStatus.WAITING) {
                            itemStatuses[slice.fileId] = TransferItemStatus.IN_PROGRESS
                        }

                        val storageCfg = runCatching { storageConfigProvider() }.getOrDefault(currentStorageConfig)
                        val activeFile = activeSlicedFiles[slice.fileId] ?: synchronized(slicedFileCreateLock) {
                            activeSlicedFiles.getOrPut(slice.fileId) {
                                val dest = FileStorageHelper.createIncomingSeekableDestination(
                                    context = context,
                                    rawFileName = slice.fileName,
                                    mimeType = slice.mimeType,
                                    category = slice.category,
                                    storageConfig = storageCfg
                                ) ?: throw IllegalStateException(lctx().getString(R.string.err_create_received_file))
                                ActiveSlicedFile(
                                    destination = dest,
                                    remainingSlices = AtomicInteger(slice.totalSlices),
                                    startNanos = System.nanoTime()
                                )
                            }
                        }

                        var pos = slice.offset
                        var remaining = slice.sliceLength
                        val buf = ByteArray(IO_BUFFER_SIZE)
                        while (remaining > 0L) {
                            if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                                discardAllActiveSlices()
                                throw TransferCancelledException(lctx().getString(R.string.err_transfer_cancelled))
                            }
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val read = input.read(buf, 0, toRead)
                            if (read < 0) {
                                discardAllActiveSlices()
                                throw EOFException(lctx().getString(R.string.err_eof_slice))
                            }
                            val bb = ByteBuffer.wrap(buf, 0, read)
                            var writtenTotal = 0
                            while (bb.hasRemaining()) {
                                writtenTotal += activeFile.destination.fileChannel.write(bb, pos + writtenTotal)
                            }
                            pos += read
                            remaining -= read
                            totalReceived.addAndGet(read.toLong())
                            reportProgress(slice.fileName, pos, slice.totalFileSize)
                        }

                        if (activeFile.remainingSlices.decrementAndGet() == 0) {
                            activeSlicedFiles.remove(slice.fileId)
                            activeFile.destination.finalizeFile()
                            val fileDurationSec = ((System.nanoTime() - activeFile.startNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                            onFileReceived(
                                TransferHistoryRecord(
                                    id = slice.fileId,
                                    fileName = slice.fileName,
                                    sizeBytes = slice.totalFileSize,
                                    mimeType = slice.mimeType,
                                    category = slice.category,
                                    peerName = peerName,
                                    isIncoming = true,
                                    savedUriString = activeFile.destination.uri.toString(),
                                    timestampMillis = System.currentTimeMillis(),
                                    speedBytesPerSec = slice.totalFileSize / fileDurationSec,
                                    durationSeconds = fileDurationSec.toLong(),
                                    apkPackageName = slice.apkPackageName
                                )
                            )
                            receivedUris[slice.fileId] = activeFile.destination.uri
                            itemStatuses[slice.fileId] = TransferItemStatus.DONE
                            markOneFileFinished()
                        }
                    }

                    PACKET_BATCH_COMPLETE -> {
                        if (isControlLane) {
                            if (remainingItemsInBatch.get() > 0) {
                                batchCompletionSignal?.await()
                            }
                            val manifest = currentManifest
                            val totalFiles = manifest?.items?.size ?: completedFilesCount.get()
                            val totalElapsedSec = ((System.nanoTime() - batchStartNanos.get()) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val totalElapsedWholeSec = ((System.nanoTime() - batchStartNanos.get()) / 1_000_000_000L).coerceAtLeast(0L)
                            val finalBytes = totalReceived.get()
                            onBatchCompleted(
                                TransferProgressState(
                                    isSending = false,
                                    peerName = peerName,
                                    currentFileName = manifest?.items?.lastOrNull()?.name.orEmpty(),
                                    currentFileIndex = totalFiles,
                                    totalFiles = totalFiles,
                                    bytesTransferred = finalBytes,
                                    totalBytes = finalBytes,
                                    currentFileBytes = manifest?.items?.lastOrNull()?.sizeBytes ?: 0L,
                                    currentFileSize = manifest?.items?.lastOrNull()?.sizeBytes ?: 0L,
                                    speedBytesPerSec = finalBytes / totalElapsedSec,
                                    etaSeconds = 0L,
                                    elapsedSeconds = totalElapsedWholeSec,
                                    startTimeMillis = batchStartTimeMs.get(),
                                    completedCount = totalFiles,
                                    activeLanes = activeLaneCounter(),
                                    batchFiles = snapshotBatchFiles()
                                )
                            )
                        }
                    }

                    PACKET_CANCEL -> {
                        discardAllActiveSlices()
                        val cancelEx = TransferCancelledException(lctx().getString(R.string.err_transfer_cancelled))
                        batchCompletionSignal?.completeExceptionally(cancelEx)
                        throw cancelEx
                    }

                    PACKET_GOODBYE -> break
                }
            }
        }

        fun discardAllActiveSlices() {
            activeSlicedFiles.values.forEach { runCatching { it.destination.discardFile() } }
            activeSlicedFiles.clear()
        }
    }

    private fun writePacket(out: DataOutputStream, type: Byte, payload: ByteArray) {
        out.writeByte(type.toInt())
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    private fun readPayload(input: DataInputStream, context: Context? = null): ByteArray {
        val len = input.readInt()
        if (len < 0 || len > 16 * 1024 * 1024) {
            val lctx = context?.let { AppLanguageHelper.createLocalizedContext(it) }
            throw IllegalStateException(lctx?.getString(R.string.err_invalid_packet) ?: "Invalid packet size")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return bytes
    }
}

class TransferCancelledException(message: String = "Transfer cancelled") : Exception(message)
