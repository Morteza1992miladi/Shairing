package com.example.ui.components

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.example.data.AppLanguageHelper
import java.io.File

/**
 * Ensures every Dialog and ModalBottomSheet inherits the active app language,
 * RTL/LTR layout direction, edge-to-edge cutout handling, and matching dark/light
 * system bar contrast on its Android Window.
 */
@Composable
fun ProvideOverlayLocalization(
    content: @Composable () -> Unit
) {
    val activeTag = AppLanguageHelper.currentLanguageTag
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, activeTag) {
        AppLanguageHelper.createLocalizedContext(baseContext, activeTag)
    }
    val layoutDirection = remember(activeTag) {
        AppLanguageHelper.layoutDirectionFor(activeTag)
    }
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val androidDir = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            if (view.layoutDirection != androidDir) {
                view.layoutDirection = androidDir
            }
            val dialogWindow: Window? = (view.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                configureOverlayWindow(
                    window = dialogWindow,
                    view = view,
                    androidLayoutDirection = androidDir,
                    isDarkTheme = isDarkTheme
                )
            }
        }
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        LocalLayoutDirection provides layoutDirection
    ) {
        content()
    }
}

@Suppress("DEPRECATION")
private fun configureOverlayWindow(
    window: Window,
    view: View,
    androidLayoutDirection: Int,
    isDarkTheme: Boolean
) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = Color.Transparent.toArgb()
    window.navigationBarColor = Color.Transparent.toArgb()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val lp = window.attributes
        if (lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
    }
    if (window.decorView.layoutDirection != androidLayoutDirection) {
        window.decorView.layoutDirection = androidLayoutDirection
    }
    val controller = WindowCompat.getInsetsController(window, view)
    controller.isAppearanceLightStatusBars = !isDarkTheme
    controller.isAppearanceLightNavigationBars = !isDarkTheme
}

@Composable
fun ThemedFullScreenBackdrop(
    backgroundPhotoPath: String?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bgFile = remember(backgroundPhotoPath) {
        backgroundPhotoPath?.let { File(it) }?.takeIf { it.exists() }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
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
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.68f))
            )
        }
        content()
    }
}

fun syncActivityWindowLocalization(
    activity: Activity?,
    isRtl: Boolean,
    isDarkTheme: Boolean
) {
    val window = activity?.window ?: return
    val decor = window.decorView
    val androidDir = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    if (decor.layoutDirection != androidDir) {
        decor.layoutDirection = androidDir
    }
    val controller = WindowCompat.getInsetsController(window, decor)
    controller.isAppearanceLightStatusBars = !isDarkTheme
    controller.isAppearanceLightNavigationBars = !isDarkTheme
}
