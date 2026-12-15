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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.FileStorageHelper
import com.example.model.ButtonAppearanceConfig
import com.example.model.ButtonColorPreset
import com.example.model.ButtonShapeOption
import com.example.model.ButtonSizeOption
import com.example.model.ExternalBridgeTarget
import com.example.model.HomeSectionId
import com.example.model.SelectedFileItem
import com.example.model.TransferHistoryRecord
import com.example.ui.components.ButtonCustomizationDialog
import com.example.ui.components.InstalledAppsDialog
import com.example.ui.components.LtrMetricText
import com.example.ui.components.MediaFileThumbnail
import com.example.ui.components.ProfileAvatarBadge
import com.example.ui.components.ProfilePhotoViewerDialog
import com.example.ui.components.SendSourceBottomSheet
import com.example.ui.components.toComposeShape
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.UltravioletAccent
import java.io.File

@Composable
fun HomeScreen(
    deviceNickname: String,
    profilePhotoPath: String?,
    allowProfileDownload: Boolean,
    backgroundPhotoPath: String?,
    buttonAppearance: ButtonAppearanceConfig,
    queuedFiles: List<SelectedFileItem>,
    recentHistory: List<TransferHistoryRecord>,
    onPickProfilePhoto: (Uri) -> Unit,
    onSetAllowProfileDownload: (Boolean) -> Unit,
    onDownloadOwnProfilePhoto: () -> Unit,
    onPickBackgroundPhoto: (Uri) -> Unit,
    onClearBackgroundPhoto: () -> Unit,
    onUpdateButtonAppearance: (ButtonAppearanceConfig) -> Unit,
    onResetButtonAppearance: () -> Unit,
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
    var showProfileViewer by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }

    val normalizedAppearance = remember(buttonAppearance) { buttonAppearance.normalized() }
    val bgFile = remember(backgroundPhotoPath) {
        backgroundPhotoPath?.let { File(it) }?.takeIf { it.exists() }
    }

    // Zero-permission Android Photo Picker (Images & Videos)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    // Zero-permission Photo Picker for Profile Photo
    val profilePhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickProfilePhoto(uri)
    }

    // Zero-permission Photo Picker for Custom Background
    val backgroundPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickBackgroundPhoto(uri)
    }

    // Zero-permission Storage Access Framework (Documents, Archives, APKs, Any File)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddUris(uris)
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (bgFile != null) {
            AsyncImage(
                model = bgFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.56f))
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Header Card with enlarged Profile Avatar & clean device name (no prefix)
            item(key = "hero_banner") {
                HeroTransferBanner(
                    deviceNickname = deviceNickname,
                    profilePhotoPath = profilePhotoPath,
                    onClickProfile = { showProfileViewer = true },
                    onOpenCustomize = { showCustomizeDialog = true }
                )
            }

            // Dynamic Ordered Action Sections
            normalizedAppearance.sectionOrder.forEach { sectionId ->
                when (sectionId) {
                    HomeSectionId.PRIMARY_TRANSFER -> {
                        item(key = sectionId.name) {
                            val sendColors = resolvePrimaryGradient(
                                preset = normalizedAppearance.colorPreset,
                                isSend = true
                            )
                            val receiveColors = resolvePrimaryGradient(
                                preset = normalizedAppearance.colorPreset,
                                isSend = false
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                PrimaryActionTile(
                                    title = stringResource(R.string.home_send_title),
                                    subtitle = stringResource(R.string.home_send_subtitle),
                                    icon = Icons.Rounded.Upload,
                                    gradientColors = sendColors,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { showSendSourceSheet = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_send_button")
                                )

                                PrimaryActionTile(
                                    title = stringResource(R.string.home_receive_title),
                                    subtitle = stringResource(R.string.home_receive_subtitle),
                                    icon = Icons.Rounded.Download,
                                    gradientColors = receiveColors,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = onGoToReceiveRadar,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_receive_button")
                                )
                            }
                        }
                    }

                    HomeSectionId.BRIDGE_SHAREIT -> {
                        item(key = sectionId.name) {
                            val accents = resolveBridgeAccentPair(
                                preset = normalizedAppearance.colorPreset,
                                defaultFirst = Color(0xFF2196F3),
                                defaultSecond = Color(0xFF00BFA5)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_send_shareit),
                                    icon = Icons.Rounded.Upload,
                                    accent = accents.first,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenBridge(ExternalBridgeTarget.SHAREIT, true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_send_shareit_button")
                                )
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_receive_shareit),
                                    icon = Icons.Rounded.Download,
                                    accent = accents.second,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenBridge(ExternalBridgeTarget.SHAREIT, false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_receive_shareit_button")
                                )
                            }
                        }
                    }

                    HomeSectionId.BRIDGE_SHAREME -> {
                        item(key = sectionId.name) {
                            val accents = resolveBridgeAccentPair(
                                preset = normalizedAppearance.colorPreset,
                                defaultFirst = AmberWarm,
                                defaultSecond = EmeraldSurge
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_send_shareme),
                                    icon = Icons.Rounded.SwapHoriz,
                                    accent = accents.first,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenBridge(ExternalBridgeTarget.SHAREME, true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_send_shareme_button")
                                )
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_receive_shareme),
                                    icon = Icons.Rounded.Download,
                                    accent = accents.second,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenBridge(ExternalBridgeTarget.SHAREME, false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_receive_shareme_button")
                                )
                            }
                        }
                    }

                    HomeSectionId.NFC_TRANSFER -> {
                        item(key = sectionId.name) {
                            val accents = resolveBridgeAccentPair(
                                preset = normalizedAppearance.colorPreset,
                                defaultFirst = UltravioletAccent,
                                defaultSecond = ElectricCyan
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_send_nfc),
                                    icon = Icons.Rounded.Nfc,
                                    accent = accents.first,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenNfc(true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_send_nfc_button")
                                )
                                CompactDualBridgeTile(
                                    title = stringResource(R.string.home_receive_nfc),
                                    icon = Icons.Rounded.Nfc,
                                    accent = accents.second,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { onOpenNfc(false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag("home_receive_nfc_button")
                                )
                            }
                        }
                    }

                    HomeSectionId.QUICK_PICK -> {
                        // Apps, Gallery & Videos only (Documents & File Manager removed from Home Quick-Pick)
                        item(key = sectionId.name) {
                            val accents = resolveBridgeAccentPair(
                                preset = normalizedAppearance.colorPreset,
                                defaultFirst = ElectricCyan,
                                defaultSecond = CoralAlert
                            )
                            val appsAccent = if (normalizedAppearance.colorPreset == ButtonColorPreset.DEFAULT) {
                                EmeraldSurge
                            } else {
                                accents.first
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.home_quick_pick_header),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )

                                QuickPickChip(
                                    label = stringResource(R.string.home_pick_apps),
                                    icon = Icons.Rounded.Apps,
                                    accent = appsAccent,
                                    sizeOption = normalizedAppearance.size,
                                    shapeOption = normalizedAppearance.shape,
                                    onClick = { showAppsDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pick_apps_button")
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    QuickPickChip(
                                        label = stringResource(R.string.home_pick_media),
                                        icon = Icons.Rounded.PhotoLibrary,
                                        accent = accents.first,
                                        sizeOption = normalizedAppearance.size,
                                        shapeOption = normalizedAppearance.shape,
                                        onClick = {
                                            mediaPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .testTag("pick_media_button")
                                    )
                                    QuickPickChip(
                                        label = stringResource(R.string.home_pick_videos),
                                        icon = Icons.Rounded.Movie,
                                        accent = accents.second,
                                        sizeOption = normalizedAppearance.size,
                                        shapeOption = normalizedAppearance.shape,
                                        onClick = {
                                            mediaPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .testTag("pick_videos_button")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Selected Files Queue
            item(key = "queued_files") {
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

            // Recent Transfers Preview Header
            item(key = "recent_header") {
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
                item(key = "recent_empty") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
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
            onPickVideos = {
                mediaPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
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
            onDismiss = { showAppsDialog = false },
            backgroundPhotoPath = backgroundPhotoPath
        )
    }

    if (showProfileViewer) {
        ProfilePhotoViewerDialog(
            deviceName = deviceNickname,
            localPhotoPath = profilePhotoPath,
            allowDownload = allowProfileDownload,
            isOwnProfile = true,
            onToggleAllowDownload = onSetAllowProfileDownload,
            onChangePhoto = {
                profilePhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDownloadPhoto = onDownloadOwnProfilePhoto,
            onDismiss = { showProfileViewer = false }
        )
    }

    if (showCustomizeDialog) {
        ButtonCustomizationDialog(
            config = normalizedAppearance,
            hasBackgroundPhoto = bgFile != null,
            onUpdateConfig = onUpdateButtonAppearance,
            onPickBackgroundPhoto = {
                backgroundPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onClearBackgroundPhoto = onClearBackgroundPhoto,
            onResetConfig = onResetButtonAppearance,
            onDismiss = { showCustomizeDialog = false },
            backgroundPhotoPath = backgroundPhotoPath
        )
    }
}

private fun resolvePrimaryGradient(
    preset: ButtonColorPreset,
    isSend: Boolean
): List<Color> {
    return when (preset) {
        ButtonColorPreset.DEFAULT -> if (isSend) {
            listOf(Color(0xFF0091B5), Color(0xFF00D2EB))
        } else {
            listOf(Color(0xFF009458), Color(0xFF00D67D))
        }
        ButtonColorPreset.CYAN -> if (isSend) {
            listOf(Color(0xFF00779E), Color(0xFF00C9E4))
        } else {
            listOf(Color(0xFF00607A), Color(0xFF19B5C9))
        }
        ButtonColorPreset.EMERALD -> if (isSend) {
            listOf(Color(0xFF058A52), Color(0xFF10D580))
        } else {
            listOf(Color(0xFF0D7A5F), Color(0xFF2DD4BF))
        }
        ButtonColorPreset.VIOLET -> if (isSend) {
            listOf(Color(0xFF6D28D9), Color(0xFFA78BFA))
        } else {
            listOf(Color(0xFF4F46E5), Color(0xFF818CF8))
        }
        ButtonColorPreset.CORAL -> if (isSend) {
            listOf(Color(0xFFC2410C), Color(0xFFFB7185))
        } else {
            listOf(Color(0xFFB91C1C), Color(0xFFF97316))
        }
        ButtonColorPreset.AMBER -> if (isSend) {
            listOf(Color(0xFFB45309), Color(0xFFFBBF24))
        } else {
            listOf(Color(0xFFD97706), Color(0xFFF59E0B))
        }
        ButtonColorPreset.ROYAL_BLUE -> if (isSend) {
            listOf(Color(0xFF1D4ED8), Color(0xFF60A5FA))
        } else {
            listOf(Color(0xFF1E40AF), Color(0xFF38BDF8))
        }
        ButtonColorPreset.ROSE -> if (isSend) {
            listOf(Color(0xFFBE185D), Color(0xFFF472B6))
        } else {
            listOf(Color(0xFF9D174D), Color(0xFFE879F9))
        }
    }
}

private fun resolveBridgeAccentPair(
    preset: ButtonColorPreset,
    defaultFirst: Color,
    defaultSecond: Color
): Pair<Color, Color> {
    return when (preset) {
        ButtonColorPreset.DEFAULT -> defaultFirst to defaultSecond
        ButtonColorPreset.CYAN -> Color(0xFF00B8D9) to Color(0xFF38BDF8)
        ButtonColorPreset.EMERALD -> Color(0xFF00C474) to Color(0xFF14B8A6)
        ButtonColorPreset.VIOLET -> Color(0xFF8B5CF6) to Color(0xFF6366F1)
        ButtonColorPreset.CORAL -> Color(0xFFF97316) to Color(0xFFEF4444)
        ButtonColorPreset.AMBER -> Color(0xFFF59E0B) to Color(0xFFEAB308)
        ButtonColorPreset.ROYAL_BLUE -> Color(0xFF3B82F6) to Color(0xFF0EA5E9)
        ButtonColorPreset.ROSE -> Color(0xFFEC4899) to Color(0xFFD946EF)
    }
}

@Composable
private fun HeroTransferBanner(
    deviceNickname: String,
    profilePhotoPath: String?,
    onClickProfile: () -> Unit,
    onOpenCustomize: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp)
            .wrapContentHeight(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1330))
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_banner),
                contentDescription = stringResource(R.string.app_tagline),
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xE0070D1F),
                                Color(0xA6070D1F),
                                Color(0x66070D1F)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ProfileAvatarBadge(
                        deviceName = deviceNickname,
                        localPhotoPath = profilePhotoPath,
                        size = 72.dp,
                        borderColor = ElectricCyan,
                        onClick = onClickProfile,
                        modifier = Modifier.testTag("home_profile_avatar")
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = deviceNickname,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_device_name_text")
                        )
                        Text(
                            text = stringResource(R.string.profile_tap_to_view),
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan,
                            modifier = Modifier.clickable(onClick = onClickProfile)
                        )
                    }

                    IconButton(
                        onClick = onOpenCustomize,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .testTag("home_customize_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.customize_title),
                            tint = Color.White
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE2E8F0)
                    )
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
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
    sizeOption: ButtonSizeOption,
    shapeOption: ButtonShapeOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isCircle = shapeOption == ButtonShapeOption.CIRCLE
    val tileShape: Shape = shapeOption.toComposeShape(isCompact = false)
    val minHeight: Dp = when (sizeOption) {
        ButtonSizeOption.SMALL -> 108.dp
        ButtonSizeOption.MEDIUM -> 128.dp
        ButtonSizeOption.LARGE -> 152.dp
    }
    val innerPadding: Dp = when (sizeOption) {
        ButtonSizeOption.SMALL -> 12.dp
        ButtonSizeOption.MEDIUM -> 15.dp
        ButtonSizeOption.LARGE -> 18.dp
    }
    val iconBoxSize: Dp = when (sizeOption) {
        ButtonSizeOption.SMALL -> 34.dp
        ButtonSizeOption.MEDIUM -> 40.dp
        ButtonSizeOption.LARGE -> 46.dp
    }

    Surface(
        shape = tileShape,
        shadowElevation = 6.dp,
        modifier = modifier
            .then(
                if (isCircle) {
                    Modifier.aspectRatio(1f, matchHeightConstraintsFirst = false)
                } else {
                    Modifier.heightIn(min = minHeight)
                }
            )
            .clip(tileShape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(gradientColors))
                .padding(horizontal = innerPadding, vertical = innerPadding)
        ) {
            if (isCircle) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(iconBoxSize)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(iconBoxSize * 0.56f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(iconBoxSize)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(iconBoxSize * 0.56f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = title,
                            style = when (sizeOption) {
                                ButtonSizeOption.SMALL -> MaterialTheme.typography.titleMedium
                                ButtonSizeOption.MEDIUM -> MaterialTheme.typography.titleLarge
                                ButtonSizeOption.LARGE -> MaterialTheme.typography.headlineSmall
                            },
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.92f),
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
    sizeOption: ButtonSizeOption,
    shapeOption: ButtonShapeOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tileShape = shapeOption.toComposeShape(isCompact = true)
    val minHeight = when (sizeOption) {
        ButtonSizeOption.SMALL -> 52.dp
        ButtonSizeOption.MEDIUM -> 60.dp
        ButtonSizeOption.LARGE -> 70.dp
    }
    val verticalPad = when (sizeOption) {
        ButtonSizeOption.SMALL -> 8.dp
        ButtonSizeOption.MEDIUM -> 10.dp
        ButtonSizeOption.LARGE -> 13.dp
    }
    val iconBox = when (sizeOption) {
        ButtonSizeOption.SMALL -> 28.dp
        ButtonSizeOption.MEDIUM -> 32.dp
        ButtonSizeOption.LARGE -> 38.dp
    }

    Surface(
        shape = tileShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.52f)),
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(tileShape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 11.dp, vertical = verticalPad),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(iconBox)
                        .clip(
                            if (shapeOption == ButtonShapeOption.CIRCLE) CircleShape
                            else RoundedCornerShape(8.dp)
                        )
                        .background(accent.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(iconBox * 0.58f)
                    )
                }
                Text(
                    text = title,
                    style = when (sizeOption) {
                        ButtonSizeOption.SMALL -> MaterialTheme.typography.labelMedium
                        ButtonSizeOption.MEDIUM -> MaterialTheme.typography.labelLarge
                        ButtonSizeOption.LARGE -> MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickPickChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    sizeOption: ButtonSizeOption,
    shapeOption: ButtonShapeOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chipShape = shapeOption.toComposeShape(isCompact = true)
    val minHeight = when (sizeOption) {
        ButtonSizeOption.SMALL -> 50.dp
        ButtonSizeOption.MEDIUM -> 58.dp
        ButtonSizeOption.LARGE -> 68.dp
    }
    val verticalPad = when (sizeOption) {
        ButtonSizeOption.SMALL -> 10.dp
        ButtonSizeOption.MEDIUM -> 12.dp
        ButtonSizeOption.LARGE -> 15.dp
    }
    val iconSize = when (sizeOption) {
        ButtonSizeOption.SMALL -> 30.dp
        ButtonSizeOption.MEDIUM -> 34.dp
        ButtonSizeOption.LARGE -> 40.dp
    }

    Surface(
        shape = chipShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = minHeight)
            .clip(chipShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = verticalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .clip(
                        if (shapeOption == ButtonShapeOption.CIRCLE) CircleShape
                        else RoundedCornerShape(10.dp)
                    )
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(iconSize * 0.54f)
                )
            }
            Text(
                text = label,
                style = when (sizeOption) {
                    ButtonSizeOption.SMALL -> MaterialTheme.typography.labelMedium
                    ButtonSizeOption.MEDIUM -> MaterialTheme.typography.labelLarge
                    ButtonSizeOption.LARGE -> MaterialTheme.typography.titleSmall
                },
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f)),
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
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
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
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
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
