package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.model.ButtonAppearanceConfig
import com.example.model.ButtonColorPreset
import com.example.model.ButtonShapeOption
import com.example.model.ButtonSizeOption
import com.example.model.HomeSectionId
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSurge
import com.example.ui.theme.UltravioletAccent

fun ButtonShapeOption.toComposeShape(isCompact: Boolean = false): Shape {
    return when (this) {
        ButtonShapeOption.ROUNDED_SQUARE -> RoundedCornerShape(if (isCompact) 14.dp else 20.dp)
        ButtonShapeOption.SOFT_RECTANGLE -> RoundedCornerShape(if (isCompact) 6.dp else 10.dp)
        ButtonShapeOption.OVAL -> RoundedCornerShape(50)
        ButtonShapeOption.CIRCLE -> CircleShape
        ButtonShapeOption.CUT_CORNER -> CutCornerShape(if (isCompact) 12.dp else 18.dp)
    }
}

fun ButtonColorPreset.swatchColor(): Color {
    return when (this) {
        ButtonColorPreset.DEFAULT -> ElectricCyan
        ButtonColorPreset.CYAN -> Color(0xFF00B8D9)
        ButtonColorPreset.EMERALD -> EmeraldSurge
        ButtonColorPreset.VIOLET -> UltravioletAccent
        ButtonColorPreset.CORAL -> CoralAlert
        ButtonColorPreset.AMBER -> AmberWarm
        ButtonColorPreset.ROYAL_BLUE -> Color(0xFF2563EB)
        ButtonColorPreset.ROSE -> Color(0xFFEC4899)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonCustomizationDialog(
    config: ButtonAppearanceConfig,
    hasBackgroundPhoto: Boolean,
    onUpdateConfig: (ButtonAppearanceConfig) -> Unit,
    onPickBackgroundPhoto: () -> Unit,
    onClearBackgroundPhoto: () -> Unit,
    onResetConfig: () -> Unit,
    onDismiss: () -> Unit,
    backgroundPhotoPath: String? = null
) {
    val normalized = config.normalized()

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
                            .testTag("customize_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.dialog_cancel)
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = ElectricCyan
                    )
                    Text(
                        text = stringResource(R.string.customize_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Size Option
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.customize_size_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val sizeItems = listOf(
                                ButtonSizeOption.SMALL to stringResource(R.string.customize_size_small),
                                ButtonSizeOption.MEDIUM to stringResource(R.string.customize_size_medium),
                                ButtonSizeOption.LARGE to stringResource(R.string.customize_size_large)
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                sizeItems.forEachIndexed { idx, (opt, label) ->
                                    SegmentedButton(
                                        selected = normalized.size == opt,
                                        onClick = { onUpdateConfig(normalized.copy(size = opt)) },
                                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = sizeItems.size),
                                        modifier = Modifier.testTag("customize_size_${opt.name.lowercase()}")
                                    ) {
                                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // Shape Option (Circle, Oval, Rounded Square, Soft Rectangle, Cut Corner)
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.customize_shape_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val shapeOptions = listOf(
                                ButtonShapeOption.ROUNDED_SQUARE to stringResource(R.string.customize_shape_rounded_square),
                                ButtonShapeOption.SOFT_RECTANGLE to stringResource(R.string.customize_shape_soft_rectangle),
                                ButtonShapeOption.OVAL to stringResource(R.string.customize_shape_oval),
                                ButtonShapeOption.CIRCLE to stringResource(R.string.customize_shape_circle),
                                ButtonShapeOption.CUT_CORNER to stringResource(R.string.customize_shape_cut_corner)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                shapeOptions.forEach { (shapeOpt, label) ->
                                    val selected = normalized.shape == shapeOpt
                                    Surface(
                                        shape = shapeOpt.toComposeShape(isCompact = true),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) {
                                                ElectricCyan
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                            }
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(shapeOpt.toComposeShape(isCompact = true))
                                            .clickable { onUpdateConfig(normalized.copy(shape = shapeOpt)) }
                                            .testTag("customize_shape_${shapeOpt.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(if (shapeOpt == ButtonShapeOption.OVAL) 26.dp else 18.dp, 18.dp)
                                                    .clip(shapeOpt.toComposeShape(isCompact = true))
                                                    .background(if (selected) ElectricCyan else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                                            )
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Color Theme Presets
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.customize_color_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val colorOptions = listOf(
                                ButtonColorPreset.DEFAULT to stringResource(R.string.customize_color_default),
                                ButtonColorPreset.CYAN to stringResource(R.string.customize_color_cyan),
                                ButtonColorPreset.EMERALD to stringResource(R.string.customize_color_emerald),
                                ButtonColorPreset.VIOLET to stringResource(R.string.customize_color_violet),
                                ButtonColorPreset.CORAL to stringResource(R.string.customize_color_coral),
                                ButtonColorPreset.AMBER to stringResource(R.string.customize_color_amber),
                                ButtonColorPreset.ROYAL_BLUE to stringResource(R.string.customize_color_royal),
                                ButtonColorPreset.ROSE to stringResource(R.string.customize_color_rose)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                colorOptions.forEach { (preset, label) ->
                                    val selected = normalized.colorPreset == preset
                                    val swatch = preset.swatchColor()
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) swatch.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) swatch else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(CircleShape)
                                            .clickable { onUpdateConfig(normalized.copy(colorPreset = preset)) }
                                            .testTag("customize_color_${preset.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch)
                                                    .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Background Image Quick Action
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.appearance_bg_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onPickBackgroundPhoto,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("customize_pick_bg_button")
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.appearance_bg_choose),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (hasBackgroundPhoto) {
                                    OutlinedButton(
                                        onClick = onClearBackgroundPhoto,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralAlert),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("customize_clear_bg_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.appearance_bg_clear))
                                    }
                                }
                            }
                        }
                    }

                    // Move / Reorder Home Sections
                    item {
                        Text(
                            text = stringResource(R.string.customize_order_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    itemsIndexed(normalized.sectionOrder, key = { _, id -> id.name }) { index, sectionId ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${index + 1}.",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ElectricCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = sectionTitle(sectionId),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = { onUpdateConfig(normalized.moveSection(sectionId, -1)) },
                                    enabled = index > 0,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("move_up_${sectionId.name.lowercase()}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = stringResource(R.string.customize_move_up)
                                    )
                                }
                                IconButton(
                                    onClick = { onUpdateConfig(normalized.moveSection(sectionId, +1)) },
                                    enabled = index < normalized.sectionOrder.lastIndex,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("move_down_${sectionId.name.lowercase()}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = stringResource(R.string.customize_move_down)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = onResetConfig,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("customize_reset_button")
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.customize_reset_btn))
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun sectionTitle(sectionId: HomeSectionId): String {
    return when (sectionId) {
        HomeSectionId.PRIMARY_TRANSFER -> stringResource(R.string.customize_section_primary)
        HomeSectionId.BRIDGE_SHAREIT -> stringResource(R.string.customize_section_shareit)
        HomeSectionId.BRIDGE_SHAREME -> stringResource(R.string.customize_section_shareme)
        HomeSectionId.NFC_TRANSFER -> stringResource(R.string.customize_section_nfc)
        HomeSectionId.QUICK_PICK -> stringResource(R.string.customize_section_quickpick)
    }
}
