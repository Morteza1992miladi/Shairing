package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.transfer.QrConnectionHelper
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalGetImage::class)
@Composable
fun QrScannerDialog(
    discoveredPeersCount: Int,
    onQrScanned: (String) -> Unit,
    onDismiss: () -> Unit,
    allowExternalQr: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var torchEnabled by remember { mutableStateOf(false) }
    var invalidQrWarning by remember { mutableStateOf(false) }

    val handledScan = remember { AtomicBoolean(false) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    LaunchedEffect(invalidQrWarning) {
        if (invalidQrWarning) {
            delay(2200L)
            invalidQrWarning = false
        }
    }

    val cameraController = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    DisposableEffect(lifecycleOwner, cameraController) {
        runCatching {
            cameraController.bindToLifecycle(lifecycleOwner)
        }
        cameraController.setImageAnalysisAnalyzer(analysisExecutor) { imageProxy ->
            val mediaImage = imageProxy.image
            if (mediaImage == null || handledScan.get()) {
                imageProxy.close()
                return@setImageAnalysisAnalyzer
            }

            val inputImage = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )

            barcodeScanner.process(inputImage)
                .addOnSuccessListener { barcodes ->
                    if (handledScan.get()) return@addOnSuccessListener
                    val firstRaw = barcodes.firstNotNullOfOrNull { it.rawValue?.trim() }
                    if (!firstRaw.isNullOrEmpty()) {
                        val validQr = if (allowExternalQr) {
                            QrConnectionHelper.decodeExternalQr(firstRaw) !is com.example.model.ExternalQrParseResult.Unsupported
                        } else {
                            QrConnectionHelper.decodePayload(firstRaw) != null
                        }
                        if (validQr) {
                            if (handledScan.compareAndSet(false, true)) {
                                ContextCompat.getMainExecutor(context).execute {
                                    onQrScanned(firstRaw)
                                }
                            }
                        } else {
                            ContextCompat.getMainExecutor(context).execute {
                                invalidQrWarning = true
                            }
                        }
                    }
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        }

        onDispose {
            runCatching { cameraController.clearImageAnalysisAnalyzer() }
            runCatching { cameraController.unbind() }
            runCatching { barcodeScanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "qr_scan_line")
    val scanLineFraction by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scan_line_y"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ProvideOverlayLocalization {
            BackHandler(onBack = onDismiss)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .displayCutoutPadding()
            ) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        controller = cameraController
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Scrim with centered transparent square reticle + animated scan beam
            Canvas(modifier = Modifier.fillMaxSize()) {
                val frameSide = minOf(size.width, size.height) * 0.64f
                val left = (size.width - frameSide) / 2f
                val top = (size.height - frameSide) / 2f - 32.dp.toPx()
                val corner = 20.dp.toPx()

                val scrimPath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    addRoundRect(
                        RoundRect(
                            left = left,
                            top = top,
                            right = left + frameSide,
                            bottom = top + frameSide,
                            cornerRadius = CornerRadius(corner, corner)
                        )
                    )
                }
                drawPath(path = scrimPath, color = Color.Black.copy(alpha = 0.62f))

                // Soft frame border
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = Offset(left, top),
                    size = Size(frameSide, frameSide),
                    cornerRadius = CornerRadius(corner, corner),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                )

                // Corner accent brackets
                val bracketLen = 28.dp.toPx()
                val strokeWidth = 4.dp.toPx()
                val right = left + frameSide
                val bottom = top + frameSide
                listOf(
                    Offset(left, top + bracketLen) to Offset(left, top),
                    Offset(left, top) to Offset(left + bracketLen, top),
                    Offset(right - bracketLen, top) to Offset(right, top),
                    Offset(right, top) to Offset(right, top + bracketLen),
                    Offset(left, bottom - bracketLen) to Offset(left, bottom),
                    Offset(left, bottom) to Offset(left + bracketLen, bottom),
                    Offset(right - bracketLen, bottom) to Offset(right, bottom),
                    Offset(right, bottom) to Offset(right, bottom - bracketLen)
                ).forEach { (start, end) ->
                    drawLine(
                        color = ElectricCyan,
                        start = start,
                        end = end,
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }

                // Animated horizontal scan laser line
                val beamY = top + frameSide * scanLineFraction
                drawLine(
                    color = ElectricCyan,
                    start = Offset(left + 14.dp.toPx(), beamY),
                    end = Offset(right - 14.dp.toPx(), beamY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .testTag("qr_scanner_close_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.dialog_cancel),
                        tint = Color.White
                    )
                }

                Text(
                    text = stringResource(R.string.radar_qr_scanner_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )

                IconButton(
                    onClick = {
                        torchEnabled = !torchEnabled
                        cameraController.enableTorch(torchEnabled)
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .testTag("qr_scanner_torch_button")
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = null,
                        tint = if (torchEnabled) ElectricCyan else Color.White
                    )
                }
            }

            // Bottom helper & peer shortcut sheet
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (invalidQrWarning) {
                    Surface(
                        shape = CircleShape,
                        color = CoralAlert.copy(alpha = 0.9f)
                    ) {
                        Text(
                            text = stringResource(R.string.radar_qr_invalid),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.radar_qr_scanner_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xE611192B),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(enabled = discoveredPeersCount > 0, onClick = onDismiss)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiFind,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = if (discoveredPeersCount > 0) {
                                stringResource(R.string.radar_qr_nearby_found, discoveredPeersCount)
                            } else {
                                stringResource(R.string.radar_scanning)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
        }
    }
}
