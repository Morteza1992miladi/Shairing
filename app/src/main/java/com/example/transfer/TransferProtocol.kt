package com.example.transfer

import android.content.Context
import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import com.example.model.TransferProgressState
import com.example.model.WireBatchManifest
import com.example.model.WireHandshake
import com.example.model.WireManifestItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object TransferProtocol {
    const val MAGIC: Int = 0x53485442 // "SHTB"
    const val PORT_WIFI_DIRECT: Int = 8988
    const val PORT_LAN: Int = 8989
    const val BUFFER_SIZE: Int = 256 * 1024 // 256 KB high-throughput buffer
    const val SOCKET_BUFFER_SIZE: Int = 1024 * 1024 // 1 MB TCP window

    const val PACKET_MANIFEST: Byte = 2
    const val PACKET_FILE_HEADER: Byte = 3
    const val PACKET_BATCH_COMPLETE: Byte = 4
    const val PACKET_CANCEL: Byte = 5
    const val PACKET_GOODBYE: Byte = 6

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun configureHighSpeedSocket(socket: Socket) {
        runCatching {
            socket.tcpNoDelay = true
            socket.sendBufferSize = SOCKET_BUFFER_SIZE
            socket.receiveBufferSize = SOCKET_BUFFER_SIZE
            socket.keepAlive = true
        }
    }

    fun writeHandshake(out: DataOutputStream, handshake: WireHandshake) {
        out.writeInt(MAGIC)
        val payload = json.encodeToString(handshake).toByteArray(Charsets.UTF_8)
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    fun readHandshake(input: DataInputStream): WireHandshake {
        val magic = input.readInt()
        if (magic != MAGIC) {
            throw IllegalStateException("پروتکل نامعتبر است")
        }
        val len = input.readInt()
        if (len <= 0 || len > 64 * 1024) {
            throw IllegalStateException("اندازه پیام handshake نامعتبر است")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return json.decodeFromString(bytes.toString(Charsets.UTF_8))
    }

    suspend fun sendBatch(
        context: Context,
        socket: Socket,
        senderName: String,
        peerName: String,
        files: List<SelectedFileItem>,
        cancelFlag: AtomicBoolean,
        onProgress: (TransferProgressState) -> Unit,
        onFileSent: suspend (TransferHistoryRecord) -> Unit
    ) = withContext(Dispatchers.IO) {
        val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val totalBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val manifestItems = files.map {
            WireManifestItem(
                id = it.id,
                name = it.name,
                mimeType = it.mimeType,
                sizeBytes = it.sizeBytes,
                category = it.category
            )
        }
        val manifest = WireBatchManifest(
            batchId = UUID.randomUUID().toString(),
            senderName = senderName,
            totalBytes = totalBytes,
            items = manifestItems
        )
        writePacket(out, PACKET_MANIFEST, json.encodeToString(manifest).toByteArray(Charsets.UTF_8))

        val buffer = ByteArray(BUFFER_SIZE)
        var totalTransferred = 0L
        val batchStartNanos = System.nanoTime()
        var lastTickNanos = batchStartNanos
        var bytesSinceLastTick = 0L
        var smoothedSpeed = 0.0

        for ((index, item) in files.withIndex()) {
            if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                runCatching {
                    out.writeByte(PACKET_CANCEL.toInt())
                    out.flush()
                }
                throw TransferCancelledException()
            }

            val headerBytes = json.encodeToString(manifestItems[index]).toByteArray(Charsets.UTF_8)
            writePacket(out, PACKET_FILE_HEADER, headerBytes)

            val inputStream = context.contentResolver.openInputStream(item.uri)
                ?: throw IllegalStateException("امکان خواندن فایل ${item.name} وجود ندارد")

            var fileTransferred = 0L
            val fileStartNanos = System.nanoTime()

            inputStream.use { stream ->
                val bufferedIn = BufferedInputStream(stream, BUFFER_SIZE)
                while (true) {
                    if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                        runCatching {
                            out.writeByte(PACKET_CANCEL.toInt())
                            out.flush()
                        }
                        throw TransferCancelledException()
                    }
                    val read = bufferedIn.read(buffer)
                    if (read <= 0) break

                    out.write(buffer, 0, read)
                    fileTransferred += read
                    totalTransferred += read
                    bytesSinceLastTick += read

                    val now = System.nanoTime()
                    val elapsedTickSec = (now - lastTickNanos) / 1_000_000_000.0
                    if (elapsedTickSec >= 0.18) {
                        val instantSpeed = bytesSinceLastTick / elapsedTickSec
                        smoothedSpeed = if (smoothedSpeed <= 0.0) instantSpeed else (smoothedSpeed * 0.6 + instantSpeed * 0.4)
                        val remainingBytes = (totalBytes - totalTransferred).coerceAtLeast(0L)
                        val etaSec = if (smoothedSpeed > 1024.0) (remainingBytes / smoothedSpeed).toLong() else 0L

                        onProgress(
                            TransferProgressState(
                                isSending = true,
                                peerName = peerName,
                                currentFileName = item.name,
                                currentFileIndex = index + 1,
                                totalFiles = files.size,
                                bytesTransferred = totalTransferred,
                                totalBytes = totalBytes.coerceAtLeast(totalTransferred),
                                currentFileBytes = fileTransferred,
                                currentFileSize = item.sizeBytes.coerceAtLeast(fileTransferred),
                                speedBytesPerSec = smoothedSpeed,
                                etaSeconds = etaSec,
                                completedCount = index
                            )
                        )
                        lastTickNanos = now
                        bytesSinceLastTick = 0L
                    }
                }
            }
            out.flush()

            val fileDurationSec = ((System.nanoTime() - fileStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
            val fileSpeed = fileTransferred / fileDurationSec

            onFileSent(
                TransferHistoryRecord(
                    id = item.id,
                    fileName = item.name,
                    sizeBytes = fileTransferred,
                    mimeType = item.mimeType,
                    category = item.category,
                    peerName = peerName,
                    isIncoming = false,
                    savedUriString = item.uri.toString(),
                    timestampMillis = System.currentTimeMillis(),
                    speedBytesPerSec = fileSpeed
                )
            )
        }

        out.writeByte(PACKET_BATCH_COMPLETE.toInt())
        out.flush()

        val totalElapsedSec = ((System.nanoTime() - batchStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
        onProgress(
            TransferProgressState(
                isSending = true,
                peerName = peerName,
                currentFileName = files.lastOrNull()?.name.orEmpty(),
                currentFileIndex = files.size,
                totalFiles = files.size,
                bytesTransferred = totalTransferred,
                totalBytes = totalTransferred,
                currentFileBytes = files.lastOrNull()?.sizeBytes ?: 0L,
                currentFileSize = files.lastOrNull()?.sizeBytes ?: 0L,
                speedBytesPerSec = totalTransferred / totalElapsedSec,
                etaSeconds = 0L,
                completedCount = files.size
            )
        )
    }

    suspend fun receiveSessionLoop(
        context: Context,
        socket: Socket,
        peerName: String,
        cancelFlag: AtomicBoolean,
        onBatchStarted: (TransferProgressState) -> Unit,
        onProgress: (TransferProgressState) -> Unit,
        onFileReceived: suspend (TransferHistoryRecord) -> Unit,
        onBatchCompleted: (TransferProgressState) -> Unit
    ) = withContext(Dispatchers.IO) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val buffer = ByteArray(BUFFER_SIZE)

        var currentManifest: WireBatchManifest? = null
        var currentFileIndex = 0
        var totalReceived = 0L
        var batchStartNanos = System.nanoTime()
        var lastTickNanos = batchStartNanos
        var bytesSinceLastTick = 0L
        var smoothedSpeed = 0.0

        while (currentCoroutineContext().isActive && !socket.isClosed) {
            val packetType = try {
                input.readByte()
            } catch (_: EOFException) {
                break
            }

            when (packetType) {
                PACKET_MANIFEST -> {
                    val payload = readPayload(input)
                    val manifest = json.decodeFromString<WireBatchManifest>(payload.toString(Charsets.UTF_8))
                    currentManifest = manifest
                    currentFileIndex = 0
                    totalReceived = 0L
                    batchStartNanos = System.nanoTime()
                    lastTickNanos = batchStartNanos
                    bytesSinceLastTick = 0L
                    smoothedSpeed = 0.0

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
                            completedCount = 0
                        )
                    )
                }

                PACKET_FILE_HEADER -> {
                    val payload = readPayload(input)
                    val item = json.decodeFromString<WireManifestItem>(payload.toString(Charsets.UTF_8))
                    currentFileIndex++
                    val manifestTotalFiles = currentManifest?.items?.size ?: currentFileIndex
                    val manifestTotalBytes = currentManifest?.totalBytes ?: item.sizeBytes

                    val destination = FileStorageHelper.createIncomingDestination(
                        context = context,
                        rawFileName = item.name,
                        mimeType = item.mimeType,
                        category = item.category
                    )

                    var remaining = item.sizeBytes
                    var fileReceived = 0L
                    val fileStartNanos = System.nanoTime()
                    var completedCleanly = false

                    try {
                        destination.outputStream.buffered(BUFFER_SIZE).use { fileOut ->
                            while (remaining > 0L) {
                                if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                                    throw TransferCancelledException()
                                }
                                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val read = input.read(buffer, 0, toRead)
                                if (read < 0) throw EOFException("اتصال پیش از پایان فایل قطع شد")

                                fileOut.write(buffer, 0, read)
                                remaining -= read
                                fileReceived += read
                                totalReceived += read
                                bytesSinceLastTick += read

                                val now = System.nanoTime()
                                val elapsedTickSec = (now - lastTickNanos) / 1_000_000_000.0
                                if (elapsedTickSec >= 0.18) {
                                    val instantSpeed = bytesSinceLastTick / elapsedTickSec
                                    smoothedSpeed = if (smoothedSpeed <= 0.0) instantSpeed else (smoothedSpeed * 0.6 + instantSpeed * 0.4)
                                    val bytesLeft = (manifestTotalBytes - totalReceived).coerceAtLeast(0L)
                                    val etaSec = if (smoothedSpeed > 1024.0) (bytesLeft / smoothedSpeed).toLong() else 0L

                                    onProgress(
                                        TransferProgressState(
                                            isSending = false,
                                            peerName = peerName,
                                            currentFileName = item.name,
                                            currentFileIndex = currentFileIndex,
                                            totalFiles = manifestTotalFiles,
                                            bytesTransferred = totalReceived,
                                            totalBytes = manifestTotalBytes.coerceAtLeast(totalReceived),
                                            currentFileBytes = fileReceived,
                                            currentFileSize = item.sizeBytes,
                                            speedBytesPerSec = smoothedSpeed,
                                            etaSeconds = etaSec,
                                            completedCount = currentFileIndex - 1
                                        )
                                    )
                                    lastTickNanos = now
                                    bytesSinceLastTick = 0L
                                }
                            }
                            fileOut.flush()
                        }
                        destination.finalizeFile()
                        completedCleanly = true
                    } finally {
                        if (!completedCleanly) {
                            destination.discardFile()
                        }
                    }

                    val fileDurationSec = ((System.nanoTime() - fileStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                    onFileReceived(
                        TransferHistoryRecord(
                            id = item.id,
                            fileName = item.name,
                            sizeBytes = fileReceived,
                            mimeType = item.mimeType,
                            category = FileCategory.valueOf(item.category.name),
                            peerName = peerName,
                            isIncoming = true,
                            savedUriString = destination.uri.toString(),
                            timestampMillis = System.currentTimeMillis(),
                            speedBytesPerSec = fileReceived / fileDurationSec
                        )
                    )
                }

                PACKET_BATCH_COMPLETE -> {
                    val manifestTotalFiles = currentManifest?.items?.size ?: currentFileIndex
                    val totalElapsedSec = ((System.nanoTime() - batchStartNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                    onBatchCompleted(
                        TransferProgressState(
                            isSending = false,
                            peerName = peerName,
                            currentFileName = currentManifest?.items?.lastOrNull()?.name.orEmpty(),
                            currentFileIndex = manifestTotalFiles,
                            totalFiles = manifestTotalFiles,
                            bytesTransferred = totalReceived,
                            totalBytes = totalReceived,
                            currentFileBytes = currentManifest?.items?.lastOrNull()?.sizeBytes ?: 0L,
                            currentFileSize = currentManifest?.items?.lastOrNull()?.sizeBytes ?: 0L,
                            speedBytesPerSec = totalReceived / totalElapsedSec,
                            etaSeconds = 0L,
                            completedCount = manifestTotalFiles
                        )
                    )
                }

                PACKET_CANCEL -> {
                    throw TransferCancelledException()
                }

                PACKET_GOODBYE -> break
            }
        }
    }

    private fun writePacket(out: DataOutputStream, type: Byte, payload: ByteArray) {
        out.writeByte(type.toInt())
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    private fun readPayload(input: DataInputStream): ByteArray {
        val len = input.readInt()
        if (len < 0 || len > 16 * 1024 * 1024) {
            throw IllegalStateException("اندازه بسته داده نامعتبر است")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return bytes
    }
}

class TransferCancelledException : Exception("انتقال توسط کاربر لغو شد")
