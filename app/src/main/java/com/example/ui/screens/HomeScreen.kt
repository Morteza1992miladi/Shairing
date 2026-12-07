package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.FileStorageHelper
import com.example.model.ExternalBridgeTarget
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import com.example.ui.components.InstalledAppsDialog
import com.example.ui.components.LtrMetricText
import com.example.ui.components.MediaFileThumbnail
import com.example.ui.components.SendSourceBottomSheet
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.UltravioletAccent

@Composable
fun HomeScreen(
    deviceNickname: String,
    queuedFiles: List<SelectedFileItem>,
    recentHistory: List<TransferHistoryRecord>,
    onAddUris: (List<Uri>) -> Unit,
    onAddSelectedFiles: (List<SelectedFileItem>) -> Unit,
    onRemoveQueuedFile: (String) -> Unit,
    onClearQueue: () -> Unit,
    onGoToSendRadar: () -> Unit,
    onGoToReceiveRadar: () -> Unit,
    onOpenBridge: (ExternalBridgeTarget, Boolean) -> Unit,
    onOpenNfc: (Boolean) -> Unit,
    onGoToHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSendSourceSheet by remember { mutableStateOf(false) }
    var showAppsDialog by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker (Images & Videos)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    // Zero-permission Storage Access Framework (Documents, Archives, APKs, Any File)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Header Card with generated artwork
        item {
            HeroTransferBanner(deviceNickname = deviceNickname)
        }

        // Giant Dual Send / Receive Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PrimaryActionTile(
                    title = stringResource(R.string.home_send_title),
                    subtitle = stringResource(R.string.home_send_subtitle),
                    icon = Icons.Rounded.Upload,
                    gradientColors = listOf(Color(0xFF0091B5), Color(0xFF00D2EB)),
                    onClick = { showSendSourceSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_send_button")
                )

                PrimaryActionTile(
                    title = stringResource(R.string.home_receive_title),
                    subtitle = stringResource(R.string.home_receive_subtitle),
                    icon = Icons.Rounded.Download,
                    gradientColors = listOf(Color(0xFF009458), Color(0xFF00D67D)),
                    onClick = onGoToReceiveRadar,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_receive_button")
                )
            }
        }

        // Compact Bridge & NFC Rows under Send / Receive
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Row 1: SHAREit (Send / Receive)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_send_shareit),
                        icon = Icons.Rounded.Upload,
                        accent = Color(0xFF2196F3),
                        onClick = { onOpenBridge(ExternalBridgeTarget.SHAREIT, true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_send_shareit_button")
                    )
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_receive_shareit),
                        icon = Icons.Rounded.Download,
                        accent = Color(0xFF00BFA5),
                        onClick = { onOpenBridge(ExternalBridgeTarget.SHAREIT, false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_receive_shareit_button")
                    )
                }

                // Row 2: ShareMe (Send / Receive)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_send_shareme),
                        icon = Icons.Rounded.SwapHoriz,
                        accent = AmberWarm,
                        onClick = { onOpenBridge(ExternalBridgeTarget.SHAREME, true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_send_shareme_button")
                    )
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_receive_shareme),
                        icon = Icons.Rounded.Download,
                        accent = EmeraldSurge,
                        onClick = { onOpenBridge(ExternalBridgeTarget.SHAREME, false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_receive_shareme_button")
                    )
                }

                // Row 3: NFC (Send / Receive)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_send_nfc),
                        icon = Icons.Rounded.Nfc,
                        accent = UltravioletAccent,
                        onClick = { onOpenNfc(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_send_nfc_button")
                    )
                    CompactDualBridgeTile(
                        title = stringResource(R.string.home_receive_nfc),
                        icon = Icons.Rounded.Nfc,
                        accent = ElectricCyan,
                        onClick = { onOpenNfc(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_receive_nfc_button")
                    )
                }
            }
        }

        // Quick-Pick Category Shortcuts
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.home_quick_pick_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                QuickPickChip(
                    label = stringResource(R.string.home_pick_apps),
                    icon = Icons.Rounded.Apps,
                    accent = EmeraldSurge,
                    onClick = { showAppsDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_apps_button")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickPickChip(
                        label = stringResource(R.string.home_pick_media),
                        icon = Icons.Rounded.PhotoLibrary,
                        accent = ElectricCyan,
                        onClick = {
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_media_button")
                    )
                    QuickPickChip(
                        label = stringResource(R.string.home_pick_videos),
                        icon = Icons.Rounded.Movie,
                        accent = CoralAlert,
                        onClick = {
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_videos_button")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickPickChip(
                        label = stringResource(R.string.home_pick_documents),
                        icon = Icons.Rounded.Description,
                        accent = EmeraldSurge,
                        onClick = {
                            documentPickerLauncher.launch(
                                arrayOf("application/pdf", "text/*", "application/msword", "application/vnd.*")
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_docs_button")
                    )
                    QuickPickChip(
                        label = stringResource(R.string.home_pick_any),
                        icon = Icons.Rounded.FolderOpen,
                        accent = UltravioletAccent,
                        onClick = {
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_any_button")
                    )
                }
            }
        }

        // Selected Files Queue
        item {
            AnimatedVisibility(
                visible = queuedFiles.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                QueuedFilesCard(
                    queuedFiles = queuedFiles,
                    onAddMore = { showSendSourceSheet = true },
                    onRemove = onRemoveQueuedFile,
                    onClear = onClearQueue,
                    onSendNow = onGoToSendRadar
                )
            }
        }

        // Recent Transfers Preview
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.home_recent_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (recentHistory.isNotEmpty()) {
                    TextButton(
                        onClick = onGoToHistory,
                        modifier = Modifier.testTag("see_all_history_button")
                    ) {
                        Text(stringResource(R.string.home_recent_see_all))
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (recentHistory.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = stringResource(R.string.home_empty_recent),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(recentHistory.take(4), key = { it.id + it.timestampMillis }) { record ->
                RecentTransferRow(record = record)
            }
        }
    }

    if (showSendSourceSheet) {
        SendSourceBottomSheet(
            queuedCount = queuedFiles.size,
            onContinueQueue = if (queuedFiles.isNotEmpty()) onGoToSendRadar else null,
            onPickGallery = {
                mediaPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            },
            onPickFileManager = {
                documentPickerLauncher.launch(arrayOf("*/*"))
            },
            onPickApps = { showAppsDialog = true },
            onPickDocuments = {
                documentPickerLauncher.launch(
                    arrayOf("application/pdf", "text/*", "application/msword", "application/vnd.*")
                )
            },
            onDismiss = { showSendSourceSheet = false }
        )
    }

    if (showAppsDialog) {
        InstalledAppsDialog(
            onConfirmApps = { selectedApps ->
                showAppsDialog = false
                onAddSelectedFiles(selectedApps)
                onGoToSendRadar()
            },
            onOpenApkFileManager = {
                documentPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
            },
            onDismiss = { showAppsDialog = false }
        )
    }
}

@Composable
private fun HeroTransferBanner(deviceNickname: String) {
    Card(
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .height(158.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1330))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_banner),
                contentDescription = stringResource(R.string.app_tagline),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xD9070D1F),
                                Color(0x99070D1F),
                                Color(0x4D070D1F)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF00E5FF).copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, Color(0xFF00E5FF).copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Smartphone,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.home_device_badge, deviceNickname),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD6E4FF)
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        shadowElevation = 6.dp,
        modifier = modifier
            .height(126.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(gradientColors))
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactDualBridgeTile(
    title: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = modifier
            .height(54.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickPickChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QueuedFilesCard(
    queuedFiles: List<SelectedFileItem>,
    onAddMore: () -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onSendNow: () -> Unit
) {
    val totalSize = queuedFiles.sumOf { it.sizeBytes }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.home_queue_title, queuedFiles.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    LtrMetricText(
                        text = FileStorageHelper.formatBytes(totalSize),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onAddMore,
                        modifier = Modifier.testTag("home_queue_add_more_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.home_add_more_btn))
                    }
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("clear_queue_button")
                    ) {
                        Text(
                            text = stringResource(R.string.home_queue_clear),
                            color = CoralAlert
                        )
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(queuedFiles, key = { it.id }) { file ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(126.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                MediaFileThumbnail(
                                    uri = file.uri,
                                    category = file.category,
                                    contentDescription = file.name,
                                    size = 56.dp,
                                    cornerRadius = 10.dp,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { onRemove(file.id) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(28.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.labelSmall,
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
                    }
                }
            }

            Button(
                onClick = onSendNow,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("queue_send_cta_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.home_queue_send_cta),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun RecentTransferRow(record: TransferHistoryRecord) {
    val context = LocalContext.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MediaFileThumbnail(
                uri = record.savedUriString.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() },
                category = record.category,
                contentDescription = record.fileName,
                size = 44.dp,
                cornerRadius = 12.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (record.isIncoming) {
                            stringResource(R.string.history_from_peer, record.peerName)
                        } else {
                            stringResource(R.string.history_to_peer, record.peerName)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LtrMetricText(
                        text = "• ${FileStorageHelper.formatBytes(record.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = FileStorageHelper.formatRelativeTime(record.timestampMillis, context),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
