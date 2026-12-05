package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import com.example.model.FileCategory
import com.example.model.SelectedFileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val apkPath: String,
    val sizeBytes: Long,
    val iconBitmap: Bitmap?
)

object InstalledAppsHelper {

    suspend fun loadLaunchableApps(context: Context): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val seenPackages = HashSet<String>()
        val results = ArrayList<InstalledAppItem>(resolveInfos.size)

        for (info in resolveInfos) {
            val appInfo = info.activityInfo?.applicationInfo ?: continue
            val pkg = appInfo.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue

            val sourcePath = appInfo.publicSourceDir ?: appInfo.sourceDir ?: continue
            val apkFile = File(sourcePath)
            if (!apkFile.exists() || !apkFile.canRead()) continue

            val sizeBytes = apkFile.length()
            if (sizeBytes <= 0L) continue

            val label = runCatching { appInfo.loadLabel(pm)?.toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            val version = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)?.versionName
            }.getOrNull().orEmpty()

            val iconBmp = runCatching {
                drawableToBitmap(appInfo.loadIcon(pm), 96)
            }.getOrNull()

            results.add(
                InstalledAppItem(
                    packageName = pkg,
                    appName = label,
                    versionName = version,
                    apkPath = sourcePath,
                    sizeBytes = sizeBytes,
                    iconBitmap = iconBmp
                )
            )
        }

        results.sortedBy { it.appName.lowercase() }
    }

    fun toSelectedFileItem(app: InstalledAppItem): SelectedFileItem {
        val cleanName = app.appName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { app.packageName }
        val verSuffix = app.versionName
            .replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
            .takeIf { it.isNotBlank() }
            ?.let { "_v$it" }
            .orEmpty()
        return SelectedFileItem(
            id = UUID.randomUUID().toString(),
            uri = Uri.fromFile(File(app.apkPath)),
            name = "$cleanName$verSuffix.apk",
            sizeBytes = app.sizeBytes,
            mimeType = "application/vnd.android.package-archive",
            category = FileCategory.APP,
            apkPackageName = app.packageName
        )
    }

    private fun drawableToBitmap(drawable: Drawable, targetSizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            return if (src.width > targetSizePx || src.height > targetSizePx) {
                Bitmap.createScaledBitmap(src, targetSizePx, targetSizePx, true)
            } else {
                src
            }
        }
        val bitmap = Bitmap.createBitmap(targetSizePx, targetSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
