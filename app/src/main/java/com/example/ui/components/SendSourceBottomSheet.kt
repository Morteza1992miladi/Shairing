package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.UltravioletAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendSourceBottomSheet(
    queuedCount: Int,
    onContinueQueue: (() -> Unit)?,
    onPickGallery: () -> Unit,
    onPickFileManager: () -> Unit,
    onPickApps: () -> Unit,
    onPickDocuments: () -> Unit,
    onDismiss: () -> Unit,
    onPickVideos: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        ProvideOverlayLocalization {
            BackHandler(onBack = onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .displayCutoutPadding()
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.send_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.send_sheet_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (queuedCount > 0 && onContinueQueue != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onContinueQueue()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("sheet_continue_queue_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.send_sheet_resume_queue, queuedCount))
                    }
                }

                SendSourceOptionRow(
                    title = stringResource(R.string.home_pick_media),
                    subtitle = stringResource(R.string.send_sheet_gallery_desc),
                    icon = Icons.Rounded.PhotoLibrary,
                    accent = ElectricCyan,
                    testTag = "sheet_pick_gallery_button",
                    onClick = {
                        onDismiss()
                        onPickGallery()
                    }
                )

                if (onPickVideos != null) {
                    SendSourceOptionRow(
                        title = stringResource(R.string.home_pick_videos),
                        subtitle = stringResource(R.string.send_sheet_videos_desc),
                        icon = Icons.Rounded.Movie,
                        accent = CoralAlert,
                        testTag = "sheet_pick_videos_button",
                        onClick = {
                            onDismiss()
                            onPickVideos()
                        }
                    )
                }

                SendSourceOptionRow(
                    title = stringResource(R.string.home_pick_any),
                    subtitle = stringResource(R.string.send_sheet_file_manager_desc),
                    icon = Icons.Rounded.FolderOpen,
                    accent = UltravioletAccent,
                    testTag = "sheet_pick_file_manager_button",
                    onClick = {
                        onDismiss()
                        onPickFileManager()
                    }
                )

                SendSourceOptionRow(
                    title = stringResource(R.string.home_pick_apps),
                    subtitle = stringResource(R.string.send_sheet_apps_desc),
                    icon = Icons.Rounded.Apps,
                    accent = EmeraldSurge,
                    testTag = "sheet_pick_apps_button",
                    onClick = {
                        onDismiss()
                        onPickApps()
                    }
                )

                SendSourceOptionRow(
                    title = stringResource(R.string.home_pick_documents),
                    subtitle = stringResource(R.string.home_send_subtitle),
                    icon = Icons.Rounded.Description,
                    accent = AmberWarm,
                    testTag = "sheet_pick_documents_button",
                    onClick = {
                        onDismiss()
                        onPickDocuments()
                    }
                )
            }
        }
    }
}

@Composable
private fun SendSourceOptionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
