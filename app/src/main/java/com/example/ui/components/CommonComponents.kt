package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.FileCategory
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.UltravioletAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private object ThumbnailCache {
    private const val MAX_MEMORY_KB = 12 * 1024 // 12 MB cap

    private val cache = object : LruCache<String, Bitmap>(MAX_MEMORY_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    fun get(key: String): Bitmap? = synchronized(cache) { cache.get(key) }

    fun put(key: String, bitmap: Bitmap) {
        synchronized(cache) {
            if (cache.get(key) == null) {
                cache.put(key, bitmap)
            }
        }
    }
}

private fun loadNativeMediaThumbnail(
    context: Context,
    uri: Uri,
    category: FileCategory
): Bitmap? {
    val cacheKey = "${category.name}:$uri"
    ThumbnailCache.get(cacheKey)?.let { return it }

    val loaded: Bitmap? = when (category) {
        FileCategory.VIDEO -> loadVideoThumbnail(context, uri)
        FileCategory.IMAGE -> loadImageFallbackThumbnail(context, uri)
        FileCategory.APP -> loadApkIconThumbnail(context, uri)
        else -> null
    }

    if (loaded != null) {
        ThumbnailCache.put(cacheKey, loaded)
    }
    return loaded
}

private fun loadApkIconThumbnail(context: Context, uri: Uri): Bitmap? {
    if (!uri.scheme.equals("file", ignoreCase = true)) return null
    val path = uri.path ?: return null
    return runCatching {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageArchiveInfo(path, 0) ?: return@runCatching null
        val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
        appInfo.sourceDir = path
        appInfo.publicSourceDir = path
        val drawable = appInfo.loadIcon(pm)
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bmp
    }.getOrNull()
}

private fun loadVideoThumbnail(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val osThumb = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(256, 256), null)
        }.getOrNull()
        if (osThumb != null) return osThumb
    }

    val retriever = MediaMetadataRetriever()
    return try {
        val dataSourceReady = runCatching {
            retriever.setDataSource(context, uri)
            true
        }.getOrDefault(false) || runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                retriever.setDataSource(pfd.fileDescriptor)
                true
            } ?: false
        }.getOrDefault(false)

        if (!dataSourceReady) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                -1L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                256,
                256
            ) ?: retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } else {
            retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun loadImageFallbackThumbnail(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val osThumb = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(256, 256), null)
        }.getOrNull()
        if (osThumb != null) return osThumb
    }

    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sample = 1
        while (maxSide / sample > 512) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }.getOrNull()
}

fun categoryStyle(category: FileCategory): Pair<ImageVector, Color> {
    return when (category) {
        FileCategory.IMAGE -> Icons.Rounded.Image to ElectricCyan
        FileCategory.VIDEO -> Icons.Rounded.Movie to CoralAlert
        FileCategory.AUDIO -> Icons.Rounded.AudioFile to UltravioletAccent
        FileCategory.DOCUMENT -> Icons.Rounded.Description to EmeraldSurge
        FileCategory.ARCHIVE -> Icons.Rounded.Archive to AmberWarm
        FileCategory.APP -> Icons.Rounded.Android to EmeraldSurge
        FileCategory.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile to Color(0xFF60A5FA)
    }
}

@Composable
fun CategoryIconBadge(
    category: FileCategory,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val (icon, tint) = categoryStyle(category)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

@Composable
fun MediaFileThumbnail(
    uri: Uri?,
    category: FileCategory,
    contentDescription: String?,
    size: Dp = 44.dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier.size(size)
) {
    val context = LocalContext.current
    val (fallbackIcon, fallbackTint) = categoryStyle(category)
    val isMediaPreviewSupported = uri != null && (category == FileCategory.IMAGE || category == FileCategory.VIDEO)

    var nativeBitmap by remember(uri, category) {
        mutableStateOf(
            if (uri != null && (category == FileCategory.VIDEO || category == FileCategory.APP)) {
                ThumbnailCache.get("${category.name}:$uri")
            } else {
                null
            }
        )
    }
    var coilFailed by remember(uri, category) { mutableStateOf(false) }

    LaunchedEffect(uri, category, coilFailed) {
        if (uri == null) return@LaunchedEffect
        val shouldLoadNatively =
            category == FileCategory.VIDEO ||
                category == FileCategory.APP ||
                (category == FileCategory.IMAGE && coilFailed)
        if (shouldLoadNatively && nativeBitmap == null) {
            nativeBitmap = withContext(Dispatchers.IO) {
                loadNativeMediaThumbnail(context, uri, category)
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(fallbackTint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        // Always keep the category badge underneath so the thumbnail slot is never blank
        Icon(
            imageVector = fallbackIcon,
            contentDescription = if (isMediaPreviewSupported) null else contentDescription,
            tint = fallbackTint,
            modifier = Modifier.size((size * 0.54f).coerceAtMost(34.dp))
        )

        if (uri != null && category == FileCategory.IMAGE && !coilFailed) {
            AsyncImage(
                model = uri,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { coilFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        }

        val bmp = nativeBitmap
        if (bmp != null && (category == FileCategory.VIDEO || category == FileCategory.APP || (category == FileCategory.IMAGE && coilFailed))) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = if (category == FileCategory.APP) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (category == FileCategory.VIDEO && bmp != null) {
            Box(
                modifier = Modifier
                    .size((size * 0.46f).coerceIn(20.dp, 28.dp))
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size((size * 0.30f).coerceIn(14.dp, 18.dp))
                )
            }
        }
    }
}

@Composable
fun LtrMetricText(
    text: String,
    style: TextStyle,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = text,
            style = style.copy(
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = fontWeight ?: style.fontWeight
            ),
            color = color,
            modifier = modifier
        )
    }
}

@Composable
fun AnimatedSonarRadar(
    isScanning: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val pulse1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse1"
    )
    val pulse2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, delayMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse2"
    )
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = minOf(size.width, size.height) / 2f - 6.dp.toPx()

            // Static guide rings
            listOf(0.32f, 0.58f, 0.84f, 1.0f).forEach { factor ->
                drawCircle(
                    color = accentColor.copy(alpha = 0.14f),
                    radius = maxRadius * factor,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            if (isScanning) {
                // Expanding pulse waves
                listOf(pulse1, pulse2).forEach { p ->
                    val r = maxRadius * (0.2f + 0.8f * p)
                    drawCircle(
                        color = accentColor.copy(alpha = (1f - p) * 0.45f),
                        radius = r,
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                // Rotating radar sweep arc
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to accentColor.copy(alpha = 0.38f),
                        center = center
                    ),
                    startAngle = sweepAngle,
                    sweepAngle = 75f,
                    useCenter = true,
                    topLeft = Offset(center.x - maxRadius, center.y - maxRadius),
                    size = androidx.compose.ui.geometry.Size(maxRadius * 2, maxRadius * 2)
                )

                // Leading sweep beam
                val rad = Math.toRadians((sweepAngle + 75f).toDouble())
                val beamEnd = Offset(
                    x = center.x + (maxRadius * cos(rad)).toFloat(),
                    y = center.y + (maxRadius * sin(rad)).toFloat()
                )
                drawLine(
                    color = secondaryColor.copy(alpha = 0.8f),
                    start = center,
                    end = beamEnd,
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Center device core badge
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.linearGradient(
                        listOf(accentColor, secondaryColor)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Smartphone,
                contentDescription = null,
                tint = Color(0xFF03141E),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}
