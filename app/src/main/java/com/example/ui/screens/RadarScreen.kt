package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.FileStorageHelper
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import com.example.model.PeerProfileInfo
import com.example.model.SelectedFileItem
import com.example.model.SimpleShareQrPayload
import com.example.model.TransferBatchFileItem
import com.example.model.TransferItemStatus
import com.example.model.TransferProgressState
import com.example.model.TransferRole
import com.example.transfer.QrConnectionHelper
import com.example.ui.components.AnimatedSonarRadar
import com.example.ui.components.InstalledAppsDialog
import com.example.ui.components.LtrMetricText
import com.example.ui.components.MediaFileThumbnail
import com.example.ui.components.ProfileAvatarBadge
import com.example.ui.components.ProfilePhotoViewerDialog
import com.example.ui.components.ProvideOverlayLocalization
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.SendSourceBottomSheet
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RadarScreen(
    role: TransferRole,
    phase: ConnectionPhase,
    hasWifiPermission: Boolean,
    discoveredPeers: List<DiscoveredPeer>,
    queuedFiles: List<SelectedFileItem>,
    connectedPeerName: String?,
    connectedPeerProfile: PeerProfileInfo?,
    progress: TransferProgressState,
    localIpAddress: String?,
    receiverQrPayload: SimpleShareQrPayload,
    statusError: String?,
    is5GhzSupported: Boolean,
    activeLanesCount: Int,
    onPermissionResult: () -> Unit,
    onSwitchRole: (TransferRole) -> Unit,
    onRefreshDiscovery: () -> Unit,
    onConnectPeer: (DiscoveredPeer) -> Unit,
    onConnectManualIp: (String) -> Unit,
    onConnectQrCode: (String) -> Unit,
    onAddUris: (List<Uri>) -> Unit,
    onAddAndSendUris: (List<Uri>) -> Unit,
    onAddSelectedFiles: (List<SelectedFileItem>) -> Unit,
    onAddAndSendSelectedFiles: (List<SelectedFileItem>) -> Unit,
    onRemoveQueuedFile: (String) -> Unit,
    onClearQueue: () -> Unit,
    onSendQueuedNow: () -> Unit,
    onCancelTransfer: () -> Unit,
    onResetCompleted: () -> Unit,
    onDisconnect: () -> Unit,
    onDownloadPeerProfilePhoto: (String, ByteArray) -> Unit,
    onGoToHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showManualIpDialog by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showSendSourceSheet by remember { mutableStateOf(false) }
    var sheetAutoSend by remember { mutableStateOf(false) }
    var showAppsDialog by remember { mutableStateOf(false) }
    var appsDialogAutoSend by remember { mutableStateOf(false) }
    var showPeerProfileDialog by remember { mutableStateOf(false) }

    LaunchedEffect(phase) {
        if (phase == ConnectionPhase.IDLE) {
            onRefreshDiscovery()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.radar_camera_permission_needed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val wifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onPermissionResult()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    val addAndSendMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddAndSendUris(uris)
    }

    val addAndSendFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddAndSendUris(uris)
    }

    val requiredWifiPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.NEARBY_WIFI_DEVICES
    } else {
        Manifest.permission.ACCESS_FINE_LOCATION
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Role Selector (Sender vs Receiver)
        item {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                SegmentedButton(
                    selected = role == TransferRole.SENDER,
                    onClick = { onSwitchRole(TransferRole.SENDER) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("role_sender_tab")
                ) {
                    Text(stringResource(R.string.radar_mode_send))
                }
                SegmentedButton(
                    selected = role == TransferRole.RECEIVER,
                    onClick = { onSwitchRole(TransferRole.RECEIVER) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("role_receiver_tab")
                ) {
                    Text(stringResource(R.string.radar_mode_receive))
                }
            }
        }

        // Runtime Wi-Fi Direct Permission Card (when missing)
        if (!hasWifiPermission) {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.radar_permission_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = stringResource(R.string.radar_permission_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                        )
                        Button(
                            onClick = {
                                wifiPermissionLauncher.launch(requiredWifiPermission)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.testTag("grant_wifi_permission_button")
                        ) {
                            Text(stringResource(R.string.radar_permission_grant))
                        }
                    }
                }
            }
        }

        // Error Banner
        if (!statusError.isNullOrBlank()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = CoralAlert.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = CoralAlert)
                        Text(
                            text = statusError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Main Animated Phase Content
        item {
            AnimatedContent(
                targetState = phase,
                label = "transfer_phase"
            ) { currentPhase ->
                when (currentPhase) {
                    ConnectionPhase.TRANSFERRING -> {
                        LiveTransferCard(
                            progress = progress,
                            onCancel = onCancelTransfer
                        )
                    }

                    ConnectionPhase.COMPLETED -> {
                        TransferCompletedCard(
                            progress = progress,
                            queuedFiles = queuedFiles,
                            onSendQueuedNow = onSendQueuedNow,
                            onSendMoreFiles = {
                                sheetAutoSend = true
                                showSendSourceSheet = true
                            },
                            onDone = onResetCompleted,
                            onOpenHistory = onGoToHistory
                        )
                    }

                    ConnectionPhase.CONNECTED -> {
                        ConnectedReadyCard(
                            peerName = connectedPeerName ?: stringResource(R.string.default_peer_name),
                            peerProfile = connectedPeerProfile,
                            queuedFiles = queuedFiles,
                            activeLanesCount = activeLanesCount,
                            onViewPeerProfile = { showPeerProfileDialog = true },
                            onPickFiles = {
                                sheetAutoSend = false
                                showSendSourceSheet = true
                            },
                            onSendNow = onSendQueuedNow,
                            onDisconnect = onDisconnect
                        )
                    }

                    ConnectionPhase.CONNECTING -> {
                        ConnectingCard(onCancel = onDisconnect)
                    }

                    else -> {
                        RadarDiscoveryPanel(
                            role = role,
                            localIpAddress = localIpAddress,
                            receiverQrPayload = receiverQrPayload,
                            queuedFiles = queuedFiles,
                            is5GhzSupported = is5GhzSupported,
                            onRefresh = onRefreshDiscovery,
                            onOpenManualIp = { showManualIpDialog = true },
                            onOpenQrScanner = {
                                val hasCam = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasCam) {
                                    showQrScanner = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Dynamic Unlimited Queue & File Picker during active transfer (for both Sender & Receiver)
        if (phase == ConnectionPhase.TRANSFERRING) {
            item {
                ActiveTransferQueueCard(
                    isSending = progress.isSending,
                    queuedCount = queuedFiles.size,
                    onPickMedia = {
                        addAndSendMediaLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    onPickFiles = { addAndSendFileLauncher.launch(arrayOf("*/*")) },
                    onPickApps = {
                        appsDialogAutoSend = true
                        showAppsDialog = true
                    }
                )
            }

            if (queuedFiles.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.transfer_next_queue_title, queuedFiles.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = onClearQueue) {
                            Text(stringResource(R.string.home_queue_clear), color = CoralAlert)
                        }
                    }
                }

                items(queuedFiles, key = { "next_${it.id}" }) { file ->
                    QueuedFileItemRow(
                        file = file,
                        onRemove = { onRemoveQueuedFile(file.id) }
                    )
                }
            }

            if (progress.batchFiles.isNotEmpty()) {
                item {
                    val doneCount = progress.batchFiles.count { it.status == TransferItemStatus.DONE }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (progress.isSending) {
                                stringResource(R.string.transfer_batch_sending_list, progress.batchFiles.size)
                            } else {
                                stringResource(R.string.transfer_batch_receiving_list, progress.batchFiles.size)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        LtrMetricText(
                            text = "$doneCount / ${progress.batchFiles.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                items(progress.batchFiles, key = { "batch_${it.id}" }) { batchItem ->
                    BatchFileStatusRow(item = batchItem)
                }
            }
        }

        // Full Queued Files List when connected & ready to send
        if (phase == ConnectionPhase.CONNECTED && queuedFiles.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_queue_title, queuedFiles.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = onClearQueue) {
                        Text(stringResource(R.string.home_queue_clear), color = CoralAlert)
                    }
                }
            }

            items(queuedFiles, key = { "connected_${it.id}" }) { file ->
                QueuedFileItemRow(
                    file = file,
                    onRemove = { onRemoveQueuedFile(file.id) }
                )
            }
        }

        // Discovered Peers List (visible in Sender mode before connection)
        if (role == TransferRole.SENDER &&
            phase != ConnectionPhase.TRANSFERRING &&
            phase != ConnectionPhase.CONNECTED &&
            phase != ConnectionPhase.COMPLETED
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (discoveredPeers.isNotEmpty()) {
                            stringResource(R.string.radar_peers_found, discoveredPeers.size)
                        } else {
                            stringResource(R.string.radar_scanning)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = onRefreshDiscovery,
                        modifier = Modifier.testTag("radar_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.radar_scan_again))
                    }
                }
            }

            if (discoveredPeers.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.radar_no_peers),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(discoveredPeers, key = { it.id }) { peer ->
                    PeerCard(
                        peer = peer,
                        onClick = { onConnectPeer(peer) }
                    )
                }
            }
        }
    }

    if (showManualIpDialog) {
        ManualIpConnectDialog(
            onDismiss = { showManualIpDialog = false },
            onConnect = { ip ->
                showManualIpDialog = false
                onConnectManualIp(ip)
            }
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            discoveredPeersCount = discoveredPeers.size,
            allowExternalQr = true,
            onQrScanned = { rawText ->
                showQrScanner = false
                onConnectQrCode(rawText)
            },
            onDismiss = { showQrScanner = false }
        )
    }

    if (showSendSourceSheet) {
        SendSourceBottomSheet(
            queuedCount = if (sheetAutoSend) 0 else queuedFiles.size,
            onContinueQueue = if (!sheetAutoSend && queuedFiles.isNotEmpty()) onSendQueuedNow else null,
            onPickGallery = {
                val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                if (sheetAutoSend) addAndSendMediaLauncher.launch(req) else mediaPickerLauncher.launch(req)
            },
            onPickVideos = {
                val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                if (sheetAutoSend) addAndSendMediaLauncher.launch(req) else mediaPickerLauncher.launch(req)
            },
            onPickFileManager = {
                if (sheetAutoSend) addAndSendFileLauncher.launch(arrayOf("*/*"))
                else filePickerLauncher.launch(arrayOf("*/*"))
            },
            onPickApps = {
                appsDialogAutoSend = sheetAutoSend
                showAppsDialog = true
            },
            onPickDocuments = {
                val mimes = arrayOf("application/pdf", "text/*", "application/msword", "application/vnd.*")
                if (sheetAutoSend) addAndSendFileLauncher.launch(mimes) else filePickerLauncher.launch(mimes)
            },
            onDismiss = { showSendSourceSheet = false }
        )
    }

    if (showAppsDialog) {
        InstalledAppsDialog(
            onConfirmApps = { selectedApps ->
                showAppsDialog = false
                if (appsDialogAutoSend) {
                    onAddAndSendSelectedFiles(selectedApps)
                } else {
                    onAddSelectedFiles(selectedApps)
                }
            },
            onOpenApkFileManager = {
                val mimes = arrayOf("application/vnd.android.package-archive", "*/*")
                if (appsDialogAutoSend) addAndSendFileLauncher.launch(mimes)
                else filePickerLauncher.launch(mimes)
            },
            onDismiss = { showAppsDialog = false }
        )
    }

    if (showPeerProfileDialog && connectedPeerProfile != null) {
        val peerBytes = remember(connectedPeerProfile.photoBase64) {
            FileStorageHelper.decodeBase64Bytes(connectedPeerProfile.photoBase64)
        }
        ProfilePhotoViewerDialog(
            deviceName = connectedPeerProfile.deviceName,
            localPhotoPath = null,
            photoBytes = peerBytes,
            allowDownload = connectedPeerProfile.allowDownload,
            isOwnProfile = false,
            onDownloadPhoto = {
                if (peerBytes != null && connectedPeerProfile.allowDownload) {
                    onDownloadPeerProfilePhoto(connectedPeerProfile.deviceName, peerBytes)
                }
            },
            onDismiss = { showPeerProfileDialog = false }
        )
    }
}

@Composable
private fun RadarDiscoveryPanel(
    role: TransferRole,
    localIpAddress: String?,
    receiverQrPayload: SimpleShareQrPayload,
    queuedFiles: List<SelectedFileItem>,
    is5GhzSupported: Boolean,
    onRefresh: () -> Unit,
    onOpenManualIp: () -> Unit,
    onOpenQrScanner: () -> Unit
) {
    val accent = if (role == TransferRole.SENDER) ElectricCyan else EmeraldSurge
    val secondary = if (role == TransferRole.SENDER) EmeraldSurge else ElectricCyan

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (is5GhzSupported) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.transfer_band_5ghz),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent
                        )
                    }
                }
            }
            AnimatedSonarRadar(
                isScanning = true,
                accentColor = accent,
                secondaryColor = secondary,
                modifier = Modifier.size(if (role == TransferRole.RECEIVER) 118.dp else 172.dp)
            )

            Text(
                text = if (role == TransferRole.SENDER) {
                    stringResource(R.string.radar_scanning)
                } else {
                    stringResource(R.string.radar_waiting_sender)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (role == TransferRole.RECEIVER) {
                ReceiverQrCard(
                    payload = receiverQrPayload,
                    localIpAddress = localIpAddress
                )
            } else {
                Button(
                    onClick = onOpenQrScanner,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("scan_qr_button")
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.radar_scan_qr_btn))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("radar_panel_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.radar_scan_again), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenManualIp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("manual_ip_button")
                    ) {
                        Icon(Icons.Rounded.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.radar_connect_ip_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (queuedFiles.isNotEmpty()) {
                    val totalSizeText = FileStorageHelper.formatBytes(queuedFiles.sumOf { it.sizeBytes })
                    val detailLine = if (queuedFiles.size == 1) {
                        "${queuedFiles.first().name} • $totalSizeText"
                    } else {
                        stringResource(
                            R.string.queued_extra_files,
                            queuedFiles.first().name,
                            queuedFiles.size - 1,
                            totalSizeText
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("radar_queued_summary")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.home_queue_title, queuedFiles.size),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiverQrCard(
    payload: SimpleShareQrPayload,
    localIpAddress: String?
) {
    val hasEndpoint = !payload.lanIp.isNullOrBlank() ||
        !payload.p2pIp.isNullOrBlank() ||
        (!payload.p2pSsid.isNullOrBlank() && !payload.p2pPass.isNullOrBlank()) ||
        (!payload.p2pMac.isNullOrBlank() && payload.p2pMac != "02:00:00:00:00:00")

    val qrContent = remember(payload) {
        if (hasEndpoint) QrConnectionHelper.encodePayload(payload) else ""
    }
    var qrBitmap by remember(qrContent) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(qrContent) {
        qrBitmap = if (qrContent.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                QrConnectionHelper.generateQrBitmap(qrContent, 560)
            }
        } else {
            null
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, EmeraldSurge.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("receiver_qr_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.radar_qr_title),
                style = MaterialTheme.typography.labelLarge,
                color = EmeraldSurge,
                fontWeight = FontWeight.Bold
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 4.dp,
                modifier = Modifier.size(196.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = qrBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.radar_qr_title),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("receiver_qr_image")
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = EmeraldSurge,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = stringResource(R.string.radar_qr_waiting_ready),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF334155),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            Text(
                text = payload.deviceName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )

            if (!payload.p2pSsid.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.WifiTethering,
                        contentDescription = null,
                        tint = EmeraldSurge,
                        modifier = Modifier.size(16.dp)
                    )
                    LtrMetricText(
                        text = payload.p2pSsid,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.WifiTethering,
                        contentDescription = null,
                        tint = EmeraldSurge,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.radar_wifi_direct_ready),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            if (!localIpAddress.isNullOrBlank()) {
                LtrMetricText(
                    text = "IP: $localIpAddress",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = stringResource(R.string.radar_qr_receiver_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PeerCard(
    peer: DiscoveredPeer,
    onClick: () -> Unit
) {
    val isP2p = peer.channel == PeerChannel.WIFI_DIRECT
    val badgeColor = if (isP2p) ElectricCyan else EmeraldSurge

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag("peer_card_${peer.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(badgeColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isP2p) Icons.Rounded.Wifi else Icons.Rounded.Smartphone,
                    contentDescription = null,
                    tint = badgeColor
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peer.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isP2p) stringResource(R.string.radar_channel_p2p) else stringResource(R.string.radar_channel_lan),
                    style = MaterialTheme.typography.bodySmall,
                    color = badgeColor
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = stringResource(R.string.dialog_ip_connect),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ConnectingCard(onCancel: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            Text(
                text = stringResource(R.string.radar_connecting),
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.dialog_cancel), color = CoralAlert)
            }
        }
    }
}

@Composable
private fun ConnectedReadyCard(
    peerName: String,
    peerProfile: PeerProfileInfo?,
    queuedFiles: List<SelectedFileItem>,
    activeLanesCount: Int,
    onViewPeerProfile: () -> Unit,
    onPickFiles: () -> Unit,
    onSendNow: () -> Unit,
    onDisconnect: () -> Unit
) {
    val peerAvatarBytes = remember(peerProfile?.photoBase64) {
        FileStorageHelper.decodeBase64Bytes(peerProfile?.photoBase64)
    }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, EmeraldSurge.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (peerProfile != null) {
                ProfileAvatarBadge(
                    deviceName = peerName,
                    photoBytes = peerAvatarBytes,
                    size = 64.dp,
                    borderColor = EmeraldSurge,
                    onClick = onViewPeerProfile,
                    modifier = Modifier.testTag("connected_peer_avatar")
                )
            }

            Surface(
                shape = CircleShape,
                color = EmeraldSurge.copy(alpha = 0.16f),
                modifier = if (peerProfile != null) Modifier.clickable(onClick = onViewPeerProfile) else Modifier
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(EmeraldSurge)
                    )
                    Text(
                        text = stringResource(R.string.radar_connected_to, peerName),
                        style = MaterialTheme.typography.titleSmall,
                        color = EmeraldSurge
                    )
                }
            }

            if (activeLanesCount > 1) {
                Surface(
                    shape = CircleShape,
                    color = ElectricCyan.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.transfer_turbo_badge, activeLanesCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }
            }

            if (queuedFiles.isNotEmpty()) {
                val totalBytes = queuedFiles.sumOf { it.sizeBytes }
                LtrMetricText(
                    text = "${stringResource(R.string.files_count_summary, queuedFiles.size)}  •  ${FileStorageHelper.formatBytes(totalBytes)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Button(
                    onClick = onSendNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("connected_send_now_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.radar_send_now, queuedFiles.size))
                }
                OutlinedButton(
                    onClick = onPickFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("connected_add_more_files_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.transfer_send_more_btn))
                }
            } else {
                Text(
                    text = stringResource(R.string.radar_pick_files_first),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onPickFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("connected_pick_files_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_pick_any))
                }
            }

            OutlinedButton(
                onClick = onDisconnect,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = CoralAlert)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.radar_disconnect), color = CoralAlert)
            }
        }
    }
}

@Composable
private fun LiveTransferCard(
    progress: TransferProgressState,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val accent = if (progress.isSending) ElectricCyan else EmeraldSurge
    var liveElapsedSeconds by remember(progress.startTimeMillis) {
        mutableLongStateOf(progress.elapsedSeconds)
    }
    LaunchedEffect(progress.startTimeMillis, progress.elapsedSeconds) {
        if (progress.startTimeMillis > 0L) {
            while (true) {
                val computed = ((System.currentTimeMillis() - progress.startTimeMillis) / 1000L).coerceAtLeast(0L)
                liveElapsedSeconds = maxOf(computed, progress.elapsedSeconds)
                kotlinx.coroutines.delay(500L)
            }
        } else {
            liveElapsedSeconds = progress.elapsedSeconds
        }
    }

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (progress.isSending) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Download,
                        contentDescription = null,
                        tint = accent
                    )
                    Column {
                        Text(
                            text = if (progress.isSending) {
                                stringResource(R.string.transfer_sending)
                            } else {
                                stringResource(R.string.transfer_receiving)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = accent
                        )
                        if (progress.activeLanes > 1) {
                            Text(
                                text = stringResource(R.string.transfer_turbo_badge, progress.activeLanes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(
                        R.string.transfer_files_progress,
                        progress.currentFileIndex.coerceAtLeast(1),
                        progress.totalFiles.coerceAtLeast(1)
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Speedometer & Dual-Time Hero Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                accent.copy(alpha = 0.14f),
                                MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Speed,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.transfer_speed_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            LtrMetricText(
                                text = FileStorageHelper.formatSpeed(progress.speedBytesPerSec),
                                style = MaterialTheme.typography.displaySmall,
                                color = accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("transfer_elapsed_box")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.transfer_elapsed_label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = FileStorageHelper.formatDuration(liveElapsedSeconds, context),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("transfer_remaining_box")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.transfer_remaining_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FileStorageHelper.formatEta(progress.etaSeconds, context),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val activeBatchItem = progress.batchFiles.firstOrNull { it.status == TransferItemStatus.IN_PROGRESS }
                    ?: progress.batchFiles.firstOrNull { it.name == progress.currentFileName }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeBatchItem != null) {
                        MediaFileThumbnail(
                            uri = activeBatchItem.uri,
                            category = activeBatchItem.category,
                            contentDescription = progress.currentFileName,
                            size = 42.dp,
                            cornerRadius = 10.dp
                        )
                    }
                    Text(
                        text = progress.currentFileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                LinearProgressIndicator(
                    progress = { progress.overallProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LtrMetricText(
                        text = "${FileStorageHelper.formatBytes(progress.bytesTransferred)} / ${FileStorageHelper.formatBytes(progress.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LtrMetricText(
                        text = "${(progress.overallProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("cancel_transfer_button"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralAlert)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.transfer_cancel_btn))
            }
        }
    }
}

@Composable
private fun ActiveTransferQueueCard(
    isSending: Boolean,
    queuedCount: Int,
    onPickMedia: () -> Unit,
    onPickFiles: () -> Unit,
    onPickApps: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_transfer_queue_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.transfer_add_more_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isSending) {
                            stringResource(R.string.transfer_add_more_subtitle)
                        } else {
                            stringResource(R.string.transfer_add_while_receiving_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (queuedCount > 0) {
                    Surface(
                        shape = CircleShape,
                        color = ElectricCyan.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "$queuedCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricCyan,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onPickMedia,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("transfer_add_media_button")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_pick_media), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onPickFiles,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("transfer_add_files_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_pick_any), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            OutlinedButton(
                onClick = onPickApps,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("transfer_add_apps_button")
            ) {
                Icon(Icons.Rounded.Apps, contentDescription = null, tint = EmeraldSurge, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.home_pick_apps), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun QueuedFileItemRow(
    file: SelectedFileItem,
    onRemove: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MediaFileThumbnail(
                uri = file.uri,
                category = file.category,
                contentDescription = file.name,
                size = 46.dp,
                cornerRadius = 12.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                LtrMetricText(
                    text = FileStorageHelper.formatBytes(file.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.home_queue_clear),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun BatchFileStatusRow(item: TransferBatchFileItem) {
    val (statusText, statusColor) = when (item.status) {
        TransferItemStatus.DONE -> stringResource(R.string.transfer_status_done) to EmeraldSurge
        TransferItemStatus.IN_PROGRESS -> stringResource(R.string.transfer_status_active) to ElectricCyan
        TransferItemStatus.WAITING -> stringResource(R.string.transfer_status_waiting) to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (item.status == TransferItemStatus.IN_PROGRESS) {
                ElectricCyan.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MediaFileThumbnail(
                uri = item.uri,
                category = item.category,
                contentDescription = item.name,
                size = 46.dp,
                cornerRadius = 12.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                LtrMetricText(
                    text = FileStorageHelper.formatBytes(item.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.14f)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun TransferCompletedCard(
    progress: TransferProgressState,
    queuedFiles: List<SelectedFileItem>,
    onSendQueuedNow: () -> Unit,
    onSendMoreFiles: () -> Unit,
    onDone: () -> Unit,
    onOpenHistory: () -> Unit
) {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, EmeraldSurge.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(EmeraldSurge.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = EmeraldSurge,
                    modifier = Modifier.size(38.dp)
                )
            }
            Text(
                text = stringResource(R.string.transfer_completed),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            LtrMetricText(
                text = "${stringResource(R.string.files_count_summary, progress.totalFiles)}  •  ${FileStorageHelper.formatBytes(progress.totalBytes)}  •  ${FileStorageHelper.formatSpeed(progress.speedBytesPerSec)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Surface(
                shape = CircleShape,
                color = EmeraldSurge.copy(alpha = 0.14f),
                modifier = Modifier.testTag("transfer_completed_duration")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = EmeraldSurge,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(
                            R.string.transfer_duration_total,
                            FileStorageHelper.formatDuration(progress.elapsedSeconds, context)
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldSurge
                    )
                }
            }
            if (queuedFiles.isNotEmpty()) {
                Button(
                    onClick = onSendQueuedNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("completed_send_queued_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.radar_send_now, queuedFiles.size))
                }
            }
            Button(
                onClick = onSendMoreFiles,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("transfer_send_more_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.transfer_send_more_btn))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.nav_history))
                }
                OutlinedButton(
                    onClick = onDone,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("transfer_done_button")
                ) {
                    Text(stringResource(R.string.transfer_done_btn))
                }
            }
        }
    }
}

@Composable
private fun ManualIpConnectDialog(
    onDismiss: () -> Unit,
    onConnect: (String) -> Unit
) {
    var ipText by remember { mutableStateOf("192.168.") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            ProvideOverlayLocalization {
                BackHandler(onBack = onDismiss)
                Text(stringResource(R.string.dialog_ip_title))
            }
        },
        text = {
            ProvideOverlayLocalization {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_ip_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = ipText,
                        onValueChange = { ipText = it },
                        placeholder = { Text(stringResource(R.string.dialog_ip_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_ip_input")
                    )
                }
            }
        },
        confirmButton = {
            ProvideOverlayLocalization {
                Button(
                    onClick = { onConnect(ipText) },
                    enabled = ipText.isNotBlank(),
                    modifier = Modifier.testTag("manual_ip_confirm_button")
                ) {
                    Text(stringResource(R.string.dialog_ip_connect))
                }
            }
        },
        dismissButton = {
            ProvideOverlayLocalization {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        }
    )
}
