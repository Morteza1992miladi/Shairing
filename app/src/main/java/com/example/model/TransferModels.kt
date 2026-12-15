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
    APP,
    OTHER
}

data class SelectedFileItem(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory,
    val apkPackageName: String = ""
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

enum class TransferItemStatus {
    WAITING,
    IN_PROGRESS,
    DONE
}

data class TransferBatchFileItem(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val category: FileCategory,
    val status: TransferItemStatus = TransferItemStatus.WAITING,
    val uri: Uri? = null
)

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
    val elapsedSeconds: Long = 0L,
    val startTimeMillis: Long = 0L,
    val completedCount: Int = 0,
    val activeLanes: Int = 1,
    val batchFiles: List<TransferBatchFileItem> = emptyList()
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
    val speedBytesPerSec: Double = 0.0,
    val durationSeconds: Long = 0L,
    val apkPackageName: String = ""
)

@Serializable
data class WireHandshake(
    val deviceName: String,
    val role: String, // "SENDER" or "RECEIVER"
    val protocolVersion: Int = 2,
    val sessionId: String = "",
    val laneIndex: Int = 0, // 0 = control+primary, 1..3 = parallel worker lanes
    val allowProfileDownload: Boolean = true,
    val profilePhotoBase64: String? = null
)

data class PeerProfileInfo(
    val deviceName: String,
    val allowDownload: Boolean = true,
    val photoBase64: String? = null
)

@Serializable
enum class ButtonSizeOption {
    SMALL,
    MEDIUM,
    LARGE
}

@Serializable
enum class ButtonShapeOption {
    ROUNDED_SQUARE,
    SOFT_RECTANGLE,
    OVAL,
    CIRCLE,
    CUT_CORNER
}

@Serializable
enum class ButtonColorPreset {
    DEFAULT,
    CYAN,
    EMERALD,
    VIOLET,
    CORAL,
    AMBER,
    ROYAL_BLUE,
    ROSE
}

@Serializable
enum class HomeSectionId {
    PRIMARY_TRANSFER,
    BRIDGE_SHAREIT,
    BRIDGE_SHAREME,
    NFC_TRANSFER,
    QUICK_PICK
}

@Serializable
data class ButtonAppearanceConfig(
    val size: ButtonSizeOption = ButtonSizeOption.MEDIUM,
    val shape: ButtonShapeOption = ButtonShapeOption.ROUNDED_SQUARE,
    val colorPreset: ButtonColorPreset = ButtonColorPreset.DEFAULT,
    val sectionOrder: List<HomeSectionId> = defaultSectionOrder()
) {
    fun normalized(): ButtonAppearanceConfig {
        val defaults = defaultSectionOrder()
        val seen = sectionOrder.distinct()
        val completeOrder = seen + defaults.filterNot { it in seen }
        return copy(sectionOrder = completeOrder)
    }

    fun moveSection(id: HomeSectionId, delta: Int): ButtonAppearanceConfig {
        val current = normalized().sectionOrder.toMutableList()
        val idx = current.indexOf(id)
        if (idx < 0) return this
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return this
        val item = current.removeAt(idx)
        current.add(target, item)
        return copy(sectionOrder = current)
    }

    companion object {
        fun defaultSectionOrder(): List<HomeSectionId> = listOf(
            HomeSectionId.PRIMARY_TRANSFER,
            HomeSectionId.BRIDGE_SHAREIT,
            HomeSectionId.BRIDGE_SHAREME,
            HomeSectionId.NFC_TRANSFER,
            HomeSectionId.QUICK_PICK
        )
    }
}

@Serializable
data class WireManifestItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val category: FileCategory,
    val chunkCount: Int = 1,
    val apkPackageName: String = "",
    val chunkFramed: Boolean = false
)

@Serializable
data class WireBatchManifest(
    val batchId: String,
    val senderName: String,
    val totalBytes: Long,
    val items: List<WireManifestItem>
)

@Serializable
data class WireSliceHeader(
    val fileId: String,
    val fileName: String,
    val mimeType: String,
    val category: FileCategory,
    val totalFileSize: Long,
    val offset: Long,
    val sliceLength: Long,
    val sliceIndex: Int,
    val totalSlices: Int,
    val apkPackageName: String = ""
)

@Serializable
data class SimpleShareQrPayload(
    val app: String = "SimpleShare",
    val version: Int = 1,
    val deviceName: String,
    val lanIp: String? = null,
    val lanPort: Int = 8989,
    val p2pIp: String? = null,
    val p2pPort: Int = 8988,
    val p2pSsid: String? = null,
    val p2pPass: String? = null,
    val p2pMac: String? = null
)

enum class ExternalBridgeTarget(
    val packageName: String,
    val displayName: String
) {
    SHAREIT("com.lenovo.anyshare.gps", "SHAREit"),
    SHAREME("com.xiaomi.midrop", "ShareMe")
}

data class BridgeSessionRequest(
    val target: ExternalBridgeTarget,
    val isSending: Boolean,
    val initialQrText: String? = null
)

@Serializable
data class NfcExchangePayload(
    val app: String = "SimpleShare",
    val kind: String = "PAIR", // "PAIR" or "TEXT"
    val text: String = "",
    val pair: SimpleShareQrPayload? = null
)

sealed interface ExternalQrParseResult {
    data class SimpleSharePair(val payload: SimpleShareQrPayload) : ExternalQrParseResult
    data class WifiCredentials(
        val ssid: String,
        val password: String = "",
        val security: String = "WPA",
        val url: String? = null,
        val hostIp: String? = null,
        val port: Int? = null,
        val peerName: String? = null,
        val detectedTarget: ExternalBridgeTarget? = null
    ) : ExternalQrParseResult
    data class WebUrl(
        val url: String,
        val peerName: String? = null,
        val detectedTarget: ExternalBridgeTarget? = null
    ) : ExternalQrParseResult
    data object Unsupported : ExternalQrParseResult
}
