package com.example.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.R
import com.example.model.NfcExchangePayload
import com.example.model.SelectedFileItem
import com.example.model.SimpleShareQrPayload
import com.example.transfer.NfcHardwareStatus
import com.example.transfer.NfcTransferManager
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.UltravioletAccent

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun NfcTransferDialog(
    isSending: Boolean,
    nfcStatus: NfcHardwareStatus,
    queuedFiles: List<SelectedFileItem>,
    receivedText: String?,
    feedbackMessage: String?,
    onRefreshStatus: () -> Unit,
    onPrepareSender: () -> Unit,
    onPrepareReceiver: () -> Unit,
    onDeactivate: () -> Unit,
    onBuildOutgoingPayload: (String) -> NfcExchangePayload,
    onExchanged: (SimpleShareQrPayload?, NfcExchangePayload) -> Unit,
    onIncomingPayload: (NfcExchangePayload) -> Unit,
    onWriteError: () -> Unit,
    onAddUris: (List<Uri>) -> Unit,
    onAddSelectedFiles: (List<SelectedFileItem>) -> Unit,
    onDismiss: () -> Unit,
    backgroundPhotoPath: String? = null
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var textNoteInput by remember { mutableStateOf("") }
    var showAppsDialog by remember { mutableStateOf(false) }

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

    fun activateNfcMode() {
        onRefreshStatus()
        if (isSending) {
            onPrepareSender()
            if (activity != null && nfcStatus.isSupported && nfcStatus.isEnabled) {
                NfcTransferManager.enableSenderReaderMode(
                    activity = activity,
                    outgoingPayload = { onBuildOutgoingPayload(textNoteInput) },
                    onExchanged = { remotePair, sentPayload ->
                        activity.runOnUiThread {
                            onExchanged(remotePair, sentPayload)
                        }
                    },
                    onError = {
                        activity.runOnUiThread { onWriteError() }
                    }
                )
            }
        } else {
            onPrepareReceiver()
            if (activity != null && nfcStatus.isSupported && nfcStatus.isEnabled) {
                NfcTransferManager.enableReceiverTagReaderMode(activity) { payload ->
                    activity.runOnUiThread { onIncomingPayload(payload) }
                }
            }
        }
    }

    DisposableEffect(isSending, nfcStatus.isEnabled) {
        activateNfcMode()
        onDispose {
            activity?.let { NfcTransferManager.disableReaderMode(it) }
            onDeactivate()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshStatus()
        activateNfcMode()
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
                            .testTag("nfc_dialog_close")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.dialog_cancel)
                        )
                    }
                    Text(
                        text = stringResource(if (isSending) R.string.nfc_title_send else R.string.nfc_title_receive),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // NFC Hardware / Enable Status Card
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            when {
                                !nfcStatus.isSupported -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                nfcStatus.isEnabled -> EmeraldSurge.copy(alpha = 0.5f)
                                else -> AmberWarm.copy(alpha = 0.6f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(
                                        (if (nfcStatus.isEnabled) ElectricCyan else AmberWarm).copy(alpha = 0.16f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (!nfcStatus.isSupported || !nfcStatus.isEnabled) {
                                        Icons.Rounded.WarningAmber
                                    } else {
                                        Icons.Rounded.Nfc
                                    },
                                    contentDescription = null,
                                    tint = if (nfcStatus.isEnabled) ElectricCyan else AmberWarm,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            Text(
                                text = when {
                                    !nfcStatus.isSupported -> stringResource(R.string.nfc_not_supported)
                                    nfcStatus.isEnabled -> stringResource(R.string.nfc_ready_status)
                                    else -> stringResource(R.string.nfc_disabled_warning)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )

                            if (nfcStatus.isSupported && !nfcStatus.isEnabled) {
                                Button(
                                    onClick = { NfcTransferManager.openNfcSettings(context) },
                                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarm),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("nfc_turn_on_button")
                                ) {
                                    Icon(Icons.Rounded.Nfc, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.nfc_turn_on_btn))
                                }
                            } else if (nfcStatus.isEnabled) {
                                Text(
                                    text = stringResource(
                                        if (isSending) R.string.nfc_tap_to_send_hint else R.string.nfc_tap_to_receive_hint
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    if (!feedbackMessage.isNullOrBlank()) {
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
                                    text = feedbackMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldSurge
                                )
                            }
                        }
                    }

                    if (isSending) {
                        // Text/Note + Media/Videos/Files/Apps for NFC Send
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, UltravioletAccent.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedTextField(
                                    value = textNoteInput,
                                    onValueChange = { textNoteInput = it },
                                    label = { Text(stringResource(R.string.nfc_send_text_label)) },
                                    placeholder = { Text(stringResource(R.string.nfc_send_text_hint)) },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("nfc_text_input")
                                )

                                Text(
                                    text = if (queuedFiles.isNotEmpty()) {
                                        stringResource(R.string.nfc_files_ready_summary, queuedFiles.size)
                                    } else {
                                        stringResource(R.string.nfc_pick_files_btn)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (queuedFiles.isNotEmpty()) ElectricCyan else MaterialTheme.colorScheme.onSurface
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
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.home_pick_media), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = { documentPickerLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.home_pick_any), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = { showAppsDialog = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.home_pick_apps), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    } else if (!receivedText.isNullOrBlank()) {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, EmeraldSurge.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.nfc_received_text_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = receivedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("NFC", receivedText))
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.nfc_text_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.nfc_copy_text))
                                }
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
}
