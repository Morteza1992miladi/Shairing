package com.example.model

import android.net.Uri
import kotlinx.serialization.Serializable

@Serializable
enum class FileCategory {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    OTHER
}

data class SelectedFileItem(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory
)

enum class PeerChannel {
    WIFI_DIRECT,
    LOCAL_NETWORK
}

data class DiscoveredPeer(
    val id: String,
    val name: String,
    val address: String,
    val port: Int,
    val channel: PeerChannel,
    val statusLabel: String = "",
    val isConnecting: Boolean = false
)

enum class TransferRole {
    SENDER,
    RECEIVER
}

enum class ConnectionPhase {
    IDLE,
    ADVERTISING,
    DISCOVERING,
    CONNECTING,
    CONNECTED,
    TRANSFERRING,
    COMPLETED,
    ERROR
}

data class TransferProgressState(
    val isSending: Boolean = true,
    val peerName: String = "",
    val currentFileName: String = "",
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val currentFileBytes: Long = 0L,
    val currentFileSize: Long = 0L,
    val speedBytesPerSec: Double = 0.0,
    val etaSeconds: Long = 0L,
    val completedCount: Int = 0
) {
    val overallProgress: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val currentFileProgress: Float
        get() = if (currentFileSize > 0L) (currentFileBytes.toFloat() / currentFileSize.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class TransferHistoryRecord(
    val id: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory,
    val peerName: String,
    val isIncoming: Boolean,
    val savedUriString: String,
    val timestampMillis: Long,
    val speedBytesPerSec: Double = 0.0
)

@Serializable
data class WireHandshake(
    val deviceName: String,
    val role: String, // "SENDER" or "RECEIVER"
    val protocolVersion: Int = 1
)

@Serializable
data class WireManifestItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val category: FileCategory
)

@Serializable
data class WireBatchManifest(
    val batchId: String,
    val senderName: String,
    val totalBytes: Long,
    val items: List<WireManifestItem>
)
