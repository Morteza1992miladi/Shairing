package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.R
import com.example.data.FileStorageHelper
import com.example.model.DiscoveredPeer
import com.example.model.ExternalBridgeTarget
import com.example.model.ExternalQrParseResult
import com.example.model.PeerChannel
import com.example.model.SelectedFileItem
import com.example.transfer.BridgeInteroperabilityManager
import com.example.transfer.BridgeRadioState
import com.example.transfer.QrConnectionHelper
import com.example.transfer.RemoteBridgeFileEntry
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun BridgeTransferDialog(
    target: ExternalBridgeTarget,
    isSending: Boolean,
    radioState: BridgeRadioState,
    localIpAddress: String?,
    httpPort: Int?,
    receivedCount: Int,
    queuedFiles: List<SelectedFileItem>,
    discoveredPeers: List<DiscoveredPeer>,
    bluetoothPeers: List<String>,
    remoteUrl: String?,
    remoteFiles: List<RemoteBridgeFileEntry>,
    syncStatus: String?,
    isSyncing: Boolean,
    backgroundPhotoPath: String?,
    initialQrText: String? = null,
    onStartSession: (Boolean, String, String?) -> Unit,
    onStopSession: () -> Unit,
    onRefreshRadios: () -> Unit,
    onRefreshPeers: () -> Unit,
    onConnectPeer: (DiscoveredPeer) -> Unit,
    onConnectManualEndpoint: (String) -> Unit,
    onProbeHotspot: () -> Unit,
    onSendViaRemoteHttp: () -> Unit,
    onDownloadRemoteFile: (RemoteBridgeFileEntry) -> Unit,
    onDownloadAllRemoteFiles: () -> Unit,
    onAddUris: (List<Uri>) -> Unit,
    onAddSelectedFiles: (List<SelectedFileItem>) -> Unit,
    onScanExternalQr: (String) -> ExternalQrParseResult,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showAppsDialog by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var manualEndpointText by remember { mutableStateOf("192.168.43.1") }

    DisposableEffect(target, isSending, initialQrText) {
        onStartSession(isSending, target.displayName, initialQrText)
        onDispose {
            onStopSession()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshRadios()
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshRadios()
    }

    val bluetoothEnableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshRadios()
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

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    fun triggerTurnOnRadios() {
        if (!radioState.hasBluetoothPermission || !radioState.hasLocationPermission) {
            permissionsLauncher.launch(BridgeInteroperabilityManager.requiredBridgePermissions())
            return
        }
        if (!radioState.isBluetoothEnabled) {
            runCatching {
                bluetoothEnableLauncher.launch(BridgeInteroperabilityManager.buildEnableBluetoothIntent())
            }
            return
        }
        if (!radioState.isWifiEnabled) {
            BridgeInteroperabilityManager.openWifiPanel(context)
            return
        }
        if (!radioState.isLocationEnabled) {
            BridgeInteroperabilityManager.openLocationSettings(context)
        }
    }

    val titleRes = when {
        target == ExternalBridgeTarget.SHAREIT && isSending -> R.string.bridge_title_send_shareit
        target == ExternalBridgeTarget.SHAREIT && !isSending -> R.string.bridge_title_receive_shareit
        target == ExternalBridgeTarget.SHAREME && isSending -> R.string.bridge_title_send_shareme
        else -> R.string.bridge_title_receive_shareme
    }

    val bridgeUrl = remember(localIpAddress, httpPort) {
        val ip = localIpAddress?.takeIf { it.isNotBlank() } ?: "192.168.43.1"
        httpPort?.let { "http://$ip:$it" }
    }

    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(bridgeUrl) {
        qrBitmap = if (!bridgeUrl.isNullOrBlank()) {
            withContext(Dispatchers.Default) {
                QrConnectionHelper.generateQrBitmap(bridgeUrl, 480)
            }
        } else {
            null
        }
    }

    val appInstalled = if (target == ExternalBridgeTarget.SHAREIT) {
        radioState.shareItInstalled
    } else {
        radioState.shareMeInstalled
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ProvideOverlayLocalization {
            BackHandler(onBack = onDismiss)
            ThemedFullScreenBackdrop(backgroundPhotoPath = backgroundPhotoPath) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .navigationBarsPadding()
                ) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("bridge_dialog_close")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.dialog_cancel)
                            )
                        }
                        Text(
                            text = stringResource(titleRes),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onRefreshPeers,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("bridge_refresh_peers")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.radar_scan_again),
                                tint = ElectricCyan
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Standalone Interoperability Banner (no external app required)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = ElectricCyan.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.bridge_standalone_badge, target.displayName),
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }

                        // Isolated Bluetooth + Wi-Fi + Location Readiness Card
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(
                                1.dp,
                                if (radioState.allRadiosReady) EmeraldSurge.copy(alpha = 0.5f) else AmberWarm.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.bridge_radios_header, target.displayName),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RadioChip(
                                        label = stringResource(R.string.bridge_radio_wifi),
                                        isOn = radioState.isWifiEnabled,
                                        icon = Icons.Rounded.Wifi,
                                        onClick = { BridgeInteroperabilityManager.openWifiPanel(context) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    RadioChip(
                                        label = stringResource(R.string.bridge_radio_bluetooth),
                                        isOn = radioState.isBluetoothEnabled,
                                        icon = Icons.Rounded.Bluetooth,
                                        onClick = {
                                            if (!radioState.hasBluetoothPermission) {
                                                permissionsLauncher.launch(BridgeInteroperabilityManager.requiredBridgePermissions())
                                            } else if (!radioState.isBluetoothEnabled) {
                                                runCatching {
                                                    bluetoothEnableLauncher.launch(BridgeInteroperabilityManager.buildEnableBluetoothIntent())
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    RadioChip(
                                        label = stringResource(R.string.bridge_radio_location),
                                        isOn = radioState.isLocationEnabled,
                                        icon = Icons.Rounded.LocationOn,
                                        onClick = { BridgeInteroperabilityManager.openLocationSettings(context) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (!radioState.hasBluetoothPermission || !radioState.hasLocationPermission) {
                                    Button(
                                        onClick = {
                                            permissionsLauncher.launch(BridgeInteroperabilityManager.requiredBridgePermissions())
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("bridge_grant_permissions_btn")
                                    ) {
                                        Text(stringResource(R.string.bridge_grant_bt_loc_perm), textAlign = TextAlign.Center)
                                    }
                                } else if (!radioState.allRadiosReady) {
                                    Button(
                                        onClick = { triggerTurnOnRadios() },
                                        colors = ButtonDefaults.buttonColors(containerColor = AmberWarm),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("bridge_turn_on_radios_btn")
                                    ) {
                                        Text(stringResource(R.string.bridge_turn_on_all), textAlign = TextAlign.Center)
                                    }
                                }

                                Text(
                                    text = stringResource(R.string.bridge_normal_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Standalone Sync & Connection Card (QR scan + Hotspot auto-probe + Manual IP/URL)
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.bridge_connect_panel_title, target.displayName),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                Button(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.CAMERA
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) showQrScanner = true
                                        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("bridge_scan_qr_btn")
                                ) {
                                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.bridge_scan_external_qr), textAlign = TextAlign.Center)
                                }

                                OutlinedButton(
                                    onClick = onProbeHotspot,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("bridge_probe_hotspot_btn")
                                ) {
                                    Icon(Icons.Rounded.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.bridge_probe_hotspot_btn), textAlign = TextAlign.Center)
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = manualEndpointText,
                                        onValueChange = { manualEndpointText = it },
                                        placeholder = { Text(stringResource(R.string.bridge_manual_endpoint_hint)) },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("bridge_manual_endpoint_input")
                                    )
                                    Button(
                                        onClick = { onConnectManualEndpoint(manualEndpointText) },
                                        enabled = manualEndpointText.isNotBlank() && !isSyncing,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("bridge_manual_endpoint_connect")
                                    ) {
                                        Icon(Icons.Rounded.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.dialog_ip_connect))
                                    }
                                }

                                if (isSyncing) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }

                                if (!syncStatus.isNullOrBlank()) {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = syncStatus,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }

                                if (!remoteUrl.isNullOrBlank()) {
                                    LtrMetricText(
                                        text = stringResource(R.string.bridge_web_url_label, remoteUrl),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Nearby Discovered Devices (Wi-Fi Direct / LAN / Bonded Bluetooth)
                        if (discoveredPeers.isNotEmpty() || bluetoothPeers.isNotEmpty()) {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, EmeraldSurge.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.bridge_nearby_devices_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    discoveredPeers.forEach { peer ->
                                        val isP2p = peer.channel == PeerChannel.WIFI_DIRECT
                                        Surface(
                                            shape = MaterialTheme.shapes.medium,
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(MaterialTheme.shapes.medium)
                                                .clickable { onConnectPeer(peer) }
                                                .testTag("bridge_peer_${peer.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isP2p) Icons.Rounded.Wifi else Icons.Rounded.Smartphone,
                                                    contentDescription = null,
                                                    tint = ElectricCyan
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = peer.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = if (isP2p) stringResource(R.string.radar_channel_p2p) else stringResource(R.string.radar_channel_lan),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ElectricCyan
                                                    )
                                                }
                                                Text(
                                                    text = stringResource(R.string.dialog_ip_connect),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = EmeraldSurge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }

                                    if (bluetoothPeers.isNotEmpty() && isSending && queuedFiles.isNotEmpty()) {
                                        Text(
                                            text = stringResource(
                                                R.string.bridge_bt_paired_list,
                                                bluetoothPeers.take(4).joinToString(" • ")
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (isSending) {
                            // Send Mode: Pickers + Direct HTTP Push + Bluetooth + Optional external app + WebShare QR
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (queuedFiles.isEmpty()) {
                                            stringResource(R.string.bridge_pick_files_first)
                                        } else {
                                            stringResource(R.string.home_queue_title, queuedFiles.size)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                mediaPickerLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.home_pick_media), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                mediaPickerLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.home_pick_videos), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { documentPickerLauncher.launch(arrayOf("*/*")) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.home_pick_any), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { showAppsDialog = true },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.home_pick_apps), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    if (queuedFiles.isNotEmpty()) {
                                        if (!remoteUrl.isNullOrBlank()) {
                                            Button(
                                                onClick = onSendViaRemoteHttp,
                                                enabled = !isSyncing,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("bridge_direct_sync_send_btn")
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.bridge_direct_sync_send, target.displayName))
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                BridgeInteroperabilityManager.sendFilesViaBluetooth(
                                                    context = context,
                                                    files = queuedFiles,
                                                    chooserTitle = context.getString(R.string.bridge_bluetooth_send)
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("bridge_bluetooth_send_btn")
                                        ) {
                                            Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.bridge_bluetooth_send))
                                        }

                                        if (appInstalled) {
                                            OutlinedButton(
                                                onClick = {
                                                    BridgeInteroperabilityManager.sendFilesToExternalApp(
                                                        context = context,
                                                        target = target,
                                                        files = queuedFiles
                                                    )
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("bridge_direct_app_send_btn")
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.bridge_direct_app_send, target.displayName))
                                            }
                                        }
                                    }
                                }
                            }

                            if (queuedFiles.isNotEmpty() && bridgeUrl != null && qrBitmap != null) {
                                BridgeQrCard(
                                    hint = stringResource(R.string.bridge_qr_send_hint),
                                    url = bridgeUrl,
                                    qrBitmap = qrBitmap!!,
                                    onCopyUrl = {
                                        BridgeInteroperabilityManager.copyToClipboard(context, "SimpleShare", bridgeUrl)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.bridge_link_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        } else {
                            // Receive Mode: Live Received Count + Discovered Remote Files + Receiver QR Portal
                            if (receivedCount > 0) {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = EmeraldSurge.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, EmeraldSurge.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSurge)
                                        Text(
                                            text = stringResource(R.string.bridge_received_count, receivedCount),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = EmeraldSurge
                                        )
                                    }
                                }
                            }

                            if (remoteFiles.isNotEmpty()) {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, EmeraldSurge.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = stringResource(R.string.bridge_remote_files_found, remoteFiles.size),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Button(
                                                onClick = onDownloadAllRemoteFiles,
                                                enabled = !isSyncing,
                                                modifier = Modifier.heightIn(min = 40.dp)
                                            ) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.bridge_download_all))
                                            }
                                        }

                                        remoteFiles.forEach { file ->
                                            Surface(
                                                shape = MaterialTheme.shapes.medium,
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = file.name,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (file.sizeBytes > 0L) {
                                                            LtrMetricText(
                                                                text = FileStorageHelper.formatBytes(file.sizeBytes),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                    OutlinedButton(
                                                        onClick = { onDownloadRemoteFile(file) },
                                                        enabled = !isSyncing,
                                                        modifier = Modifier.heightIn(min = 40.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (!remoteUrl.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { BridgeInteroperabilityManager.openWebUrl(context, remoteUrl) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.bridge_open_web_portal))
                                }
                            }

                            if (bridgeUrl != null && qrBitmap != null) {
                                BridgeQrCard(
                                    hint = stringResource(R.string.bridge_qr_receive_hint, target.displayName),
                                    url = bridgeUrl,
                                    qrBitmap = qrBitmap!!,
                                    onCopyUrl = {
                                        BridgeInteroperabilityManager.copyToClipboard(context, "SimpleShare", bridgeUrl)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.bridge_link_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }

                            if (appInstalled) {
                                OutlinedButton(
                                    onClick = {
                                        BridgeInteroperabilityManager.openExternalBridgeApp(context, target)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.bridge_open_external_app, target.displayName))
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showAppsDialog) {
        InstalledAppsDialog(
            onConfirmApps = { selectedApps ->
                showAppsDialog = false
                onAddSelectedFiles(selectedApps)
            },
            onOpenApkFileManager = {
                documentPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
            },
            onDismiss = { showAppsDialog = false },
            backgroundPhotoPath = backgroundPhotoPath
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            discoveredPeersCount = discoveredPeers.size,
            allowExternalQr = true,
            onQrScanned = { rawText ->
                showQrScanner = false
                val result = onScanExternalQr(rawText)
                if (result is ExternalQrParseResult.SimpleSharePair) {
                    onDismiss()
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }
}

@Composable
private fun RadioChip(
    label: String,
    isOn: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (isOn) EmeraldSurge else AmberWarm
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = CircleShape,
                color = tint.copy(alpha = 0.2f)
            ) {
                Text(
                    text = stringResource(if (isOn) R.string.bridge_status_on else R.string.bridge_status_off),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BridgeQrCard(
    hint: String,
    url: String,
    qrBitmap: Bitmap,
    onCopyUrl: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = url,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(200.dp)
                        .padding(10.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LtrMetricText(
                    text = url,
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = onCopyUrl,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.nfc_copy_text),
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
