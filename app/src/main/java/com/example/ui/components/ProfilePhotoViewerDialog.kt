package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import java.io.File

@Composable
fun ProfileAvatarBadge(
    deviceName: String,
    localPhotoPath: String? = null,
    photoBytes: ByteArray? = null,
    size: Dp = 64.dp,
    borderColor: Color = ElectricCyan,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fileModel = remember(localPhotoPath) {
        localPhotoPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val decodedBitmap = remember(photoBytes) {
        photoBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val initial = deviceName.trim().firstOrNull()?.uppercaseChar()?.toString()

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(ElectricCyan.copy(alpha = 0.85f), EmeraldSurge.copy(alpha = 0.85f))
                )
            )
            .border(2.dp, borderColor, CircleShape)
            .let { base ->
                if (onClick != null) base.clickable(onClick = onClick) else base
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            fileModel != null -> {
                AsyncImage(
                    model = fileModel,
                    contentDescription = deviceName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            decodedBitmap != null -> {
                Image(
                    bitmap = decodedBitmap,
                    contentDescription = deviceName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            initial != null -> {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF04131D)
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = deviceName,
                    tint = Color(0xFF04131D),
                    modifier = Modifier.size(size * 0.52f)
                )
            }
        }
    }
}

@Composable
fun ProfilePhotoViewerDialog(
    deviceName: String,
    localPhotoPath: String?,
    photoBytes: ByteArray? = null,
    allowDownload: Boolean,
    isOwnProfile: Boolean,
    onToggleAllowDownload: ((Boolean) -> Unit)? = null,
    onChangePhoto: (() -> Unit)? = null,
    onDownloadPhoto: () -> Unit,
    onDismiss: () -> Unit
) {
    val hasPhoto = remember(localPhotoPath, photoBytes) {
        (localPhotoPath != null && File(localPhotoPath).exists()) ||
            (photoBytes != null && photoBytes.isNotEmpty())
    }

    Dialog(onDismissRequest = onDismiss) {
        ProvideOverlayLocalization {
            BackHandler(onBack = onDismiss)
            Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_viewer_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = deviceName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("profile_viewer_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.dialog_cancel)
                        )
                    }
                }

                ProfileAvatarBadge(
                    deviceName = deviceName,
                    localPhotoPath = localPhotoPath,
                    photoBytes = photoBytes,
                    size = 216.dp,
                    borderColor = ElectricCyan
                )

                if (hasPhoto) {
                    if (allowDownload) {
                        Button(
                            onClick = onDownloadPhoto,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldSurge,
                                contentColor = Color(0xFF031910)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_download_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.profile_download_btn),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = CoralAlert.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = CoralAlert,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.profile_download_blocked),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoralAlert,
                                    textAlign = TextAlign.Start
                                )
                            }
                        }
                    }
                }

                if (isOwnProfile) {
                    if (onChangePhoto != null) {
                        OutlinedButton(
                            onClick = onChangePhoto,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_viewer_change_photo")
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (hasPhoto) {
                                    stringResource(R.string.profile_change_photo)
                                } else {
                                    stringResource(R.string.profile_choose_photo)
                                }
                            )
                        }
                    }

                    if (onToggleAllowDownload != null) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.profile_allow_download),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = allowDownload,
                                    onCheckedChange = onToggleAllowDownload,
                                    modifier = Modifier.testTag("profile_viewer_allow_download_switch")
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
