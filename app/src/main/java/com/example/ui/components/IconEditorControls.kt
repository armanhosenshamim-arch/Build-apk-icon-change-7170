package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.icon.ImageIconManagerImpl
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.ui.theme.MonoCodeStyle
import java.util.Locale
import kotlin.math.roundToInt

private val SolidColorSwatches = listOf(
    "#FFFFFF", // Pure White
    "#1D5CE5", // Cobalt Blue
    "#0D7A6F", // Calm Teal
    "#334155", // Slate
    "#128A5B", // Emerald
    "#D97706", // Warm Amber
    "#DC2626"  // Coral Red
)

private val GradientPresets = listOf(
    "#1D5CE5" to "#0D7A6F",
    "#2563EB" to "#7C3AED",
    "#0F766E" to "#16A34A",
    "#EA580C" to "#DB2777",
    "#1E293B" to "#475569"
)

@Composable
fun AiOptimizeBannerCard(
    isRunningAiOptimization: Boolean,
    enabled: Boolean,
    onAiOptimizeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.icon_editor_ai_optimize),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.icon_editor_ai_optimize_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onAiOptimizeClick,
                enabled = enabled && !isRunningAiOptimization,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("editor_ai_optimize_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isRunningAiOptimization) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = stringResource(R.string.icon_editor_ai_optimize),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun IconEditorControlsPanel(
    editOptions: PhotoEditOptions,
    onZoomChanged: (Float) -> Unit,
    onPositionChanged: (Float, Float) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onResetRotation: () -> Unit,
    onBackgroundSelected: (IconBackgroundOption) -> Unit,
    onCustomColorSelected: (String) -> Unit,
    onOpenSolidColorPicker: () -> Unit,
    onGradientColorsChanged: (String, String) -> Unit,
    onOpenGradientStartPicker: () -> Unit,
    onOpenGradientEndPicker: () -> Unit,
    onBlurIntensityChanged: (Float) -> Unit,
    onShapeSelected: (IconShapeOption) -> Unit,
    onAdjustmentsChanged: (brightness: Float?, contrast: Float?, saturation: Float?, sharpness: Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // SECTION 1: IMAGE (Zoom, Position X/Y, Rotate)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.icon_editor_section_image),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(
                        onClick = { onPositionChanged(0f, 0f) },
                        modifier = Modifier.testTag("icon_editor_center_button")
                    ) {
                        Text(
                            text = stringResource(R.string.icon_editor_center_position),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_zoom),
                    valueText = String.format(Locale.US, "%.2fx", editOptions.zoomFactor),
                    value = editOptions.zoomFactor,
                    valueRange = ImageIconManagerImpl.MIN_ZOOM..ImageIconManagerImpl.MAX_ZOOM,
                    onValueChange = onZoomChanged,
                    testTag = "icon_editor_zoom_slider"
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_position_x),
                    valueText = "${(editOptions.offsetXFraction * 100f).roundToInt()}%",
                    value = editOptions.offsetXFraction,
                    valueRange = -0.65f..0.65f,
                    onValueChange = { onPositionChanged(it, editOptions.offsetYFraction) },
                    testTag = "icon_editor_offset_x_slider"
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_position_y),
                    valueText = "${(editOptions.offsetYFraction * 100f).roundToInt()}%",
                    value = editOptions.offsetYFraction,
                    valueRange = -0.65f..0.65f,
                    onValueChange = { onPositionChanged(editOptions.offsetXFraction, it) },
                    testTag = "icon_editor_offset_y_slider"
                )

                // Rotate Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.icon_editor_rotate),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${editOptions.rotationDegrees}°",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRotateLeft,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("icon_editor_rotate_left"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.RotateLeft,
                            contentDescription = stringResource(R.string.icon_editor_rotate_left),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.icon_editor_rotate_left))
                    }

                    OutlinedButton(
                        onClick = onRotateRight,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("icon_editor_rotate_right"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.RotateRight,
                            contentDescription = stringResource(R.string.icon_editor_rotate_right),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.icon_editor_rotate_right))
                    }

                    OutlinedButton(
                        onClick = onResetRotation,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("icon_editor_rotate_reset"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.icon_editor_rotate_reset))
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // SECTION 2: BACKGROUND
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.icon_editor_background_header),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isSolidSelected = editOptions.backgroundOption == IconBackgroundOption.CUSTOM ||
                        editOptions.backgroundOption == IconBackgroundOption.WHITE
                    FilterChip(
                        selected = editOptions.backgroundOption == IconBackgroundOption.ORIGINAL,
                        onClick = { onBackgroundSelected(IconBackgroundOption.ORIGINAL) },
                        label = { Text(stringResource(R.string.bg_original)) },
                        modifier = Modifier.testTag("editor_bg_original")
                    )
                    FilterChip(
                        selected = isSolidSelected,
                        onClick = {
                            if (editOptions.backgroundOption == IconBackgroundOption.WHITE) {
                                onCustomColorSelected("#FFFFFF")
                            } else {
                                onBackgroundSelected(IconBackgroundOption.CUSTOM)
                            }
                        },
                        label = { Text(stringResource(R.string.bg_solid)) },
                        modifier = Modifier.testTag("editor_bg_custom")
                    )
                    FilterChip(
                        selected = editOptions.backgroundOption == IconBackgroundOption.GRADIENT,
                        onClick = { onBackgroundSelected(IconBackgroundOption.GRADIENT) },
                        label = { Text(stringResource(R.string.bg_gradient)) },
                        modifier = Modifier.testTag("editor_bg_gradient")
                    )
                    FilterChip(
                        selected = editOptions.backgroundOption == IconBackgroundOption.BLUR,
                        onClick = { onBackgroundSelected(IconBackgroundOption.BLUR) },
                        label = { Text(stringResource(R.string.bg_blur)) },
                        modifier = Modifier.testTag("editor_bg_blur")
                    )
                    FilterChip(
                        selected = editOptions.backgroundOption == IconBackgroundOption.SIMPLIFIED,
                        onClick = { onBackgroundSelected(IconBackgroundOption.SIMPLIFIED) },
                        label = { Text(stringResource(R.string.bg_simplified)) },
                        modifier = Modifier.testTag("editor_bg_simplified")
                    )
                    FilterChip(
                        selected = editOptions.backgroundOption == IconBackgroundOption.TRANSPARENT,
                        onClick = { onBackgroundSelected(IconBackgroundOption.TRANSPARENT) },
                        label = { Text(stringResource(R.string.bg_transparent)) },
                        modifier = Modifier.testTag("editor_bg_transparent")
                    )
                }

                when (editOptions.backgroundOption) {
                    IconBackgroundOption.TRANSPARENT -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.icon_editor_transparent_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    IconBackgroundOption.CUSTOM, IconBackgroundOption.WHITE -> {
                        val effectiveHex = if (editOptions.backgroundOption == IconBackgroundOption.WHITE) {
                            "#FFFFFF"
                        } else {
                            editOptions.customBackgroundHex
                        }
                        SolidBackgroundSelector(
                            selectedHex = effectiveHex,
                            onSwatchClick = onCustomColorSelected,
                            onOpenColorPicker = onOpenSolidColorPicker
                        )
                    }

                    IconBackgroundOption.GRADIENT -> {
                        GradientBackgroundSelector(
                            startHex = editOptions.gradientStartHex,
                            endHex = editOptions.gradientEndHex,
                            onPresetClick = onGradientColorsChanged,
                            onPickStart = onOpenGradientStartPicker,
                            onPickEnd = onOpenGradientEndPicker
                        )
                    }

                    IconBackgroundOption.BLUR -> {
                        LabeledEditorSlider(
                            label = stringResource(R.string.icon_editor_blur_intensity),
                            valueText = "${(editOptions.blurIntensity * 100f).roundToInt()}%",
                            value = editOptions.blurIntensity,
                            valueRange = 0.1f..1.0f,
                            onValueChange = onBlurIntensityChanged,
                            testTag = "icon_editor_blur_slider"
                        )
                    }

                    IconBackgroundOption.ORIGINAL,
                    IconBackgroundOption.SIMPLIFIED -> Unit
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // SECTION 3: SHAPE
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.icon_editor_shape_header),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val shapeOptions = listOf(
                        IconShapeOption.ORIGINAL to stringResource(R.string.shape_original),
                        IconShapeOption.ROUNDED_SQUARE to stringResource(R.string.shape_rounded),
                        IconShapeOption.CIRCLE to stringResource(R.string.shape_circle),
                        IconShapeOption.SQUARE to stringResource(R.string.shape_square),
                        IconShapeOption.ADAPTIVE_SAFE to stringResource(R.string.shape_adaptive)
                    )
                    shapeOptions.forEach { (option, label) ->
                        FilterChip(
                            selected = editOptions.shapeOption == option,
                            onClick = { onShapeSelected(option) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("editor_shape_${option.name.lowercase()}")
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // SECTION 4: ADJUSTMENTS (Brightness, Contrast, Saturation, Sharpness)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.icon_editor_section_adjustments),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_brightness),
                    valueText = "${if (editOptions.brightness >= 0f) "+" else ""}${(editOptions.brightness * 100f).roundToInt()}",
                    value = editOptions.brightness,
                    valueRange = -0.35f..0.35f,
                    onValueChange = { onAdjustmentsChanged(it, null, null, null) },
                    testTag = "icon_editor_brightness_slider"
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_contrast),
                    valueText = String.format(Locale.US, "%.2fx", editOptions.contrast),
                    value = editOptions.contrast,
                    valueRange = 0.6f..1.6f,
                    onValueChange = { onAdjustmentsChanged(null, it, null, null) },
                    testTag = "icon_editor_contrast_slider"
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_saturation),
                    valueText = String.format(Locale.US, "%.2fx", editOptions.saturation),
                    value = editOptions.saturation,
                    valueRange = 0f..1.8f,
                    onValueChange = { onAdjustmentsChanged(null, null, it, null) },
                    testTag = "icon_editor_saturation_slider"
                )

                LabeledEditorSlider(
                    label = stringResource(R.string.icon_editor_sharpness),
                    valueText = "${(editOptions.sharpness * 100f).roundToInt()}%",
                    value = editOptions.sharpness,
                    valueRange = 0f..1.0f,
                    onValueChange = { onAdjustmentsChanged(null, null, null, it) },
                    testTag = "icon_editor_sharpness_slider"
                )
            }
        }
    }
}

@Composable
private fun LabeledEditorSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}

@Composable
private fun SolidBackgroundSelector(
    selectedHex: String,
    onSwatchClick: (String) -> Unit,
    onOpenColorPicker: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SolidColorSwatches.forEach { hex ->
                val isSelected = selectedHex.equals(hex, ignoreCase = true)
                val colorInt = android.graphics.Color.parseColor(hex)
                val swatchColor = Color(colorInt)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSwatchClick(hex) }
                        .testTag("custom_color_$hex"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected color $hex",
                                tint = if (isLightColor(colorInt)) Color.Black else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        val activeCustomColor = runCatching {
            Color(android.graphics.Color.parseColor(selectedHex))
        }.getOrElse { Color(0xFF1D5CE5) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .clickable(onClick = onOpenColorPicker)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(activeCustomColor)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    Text(
                        text = selectedHex.uppercase(Locale.US),
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenColorPicker,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("icon_editor_pick_custom_color_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ColorLens,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.icon_editor_custom_color_button),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GradientBackgroundSelector(
    startHex: String,
    endHex: String,
    onPresetClick: (String, String) -> Unit,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GradientPresets.forEachIndexed { idx, (sHex, eHex) ->
                val isSelected = startHex.equals(sHex, ignoreCase = true) &&
                    endHex.equals(eHex, ignoreCase = true)
                val sColor = Color(android.graphics.Color.parseColor(sHex))
                val eColor = Color(android.graphics.Color.parseColor(eHex))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onPresetClick(sHex, eHex) }
                        .testTag("gradient_preset_$idx"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(sColor, eColor)))
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected gradient",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onPickStart,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("gradient_start_color_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(
                            Color(ImageIconManagerImpl.parseColorSafe(startHex, android.graphics.Color.BLUE))
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.icon_editor_gradient_start),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }

            OutlinedButton(
                onClick = onPickEnd,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("gradient_end_color_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(
                            Color(ImageIconManagerImpl.parseColorSafe(endHex, android.graphics.Color.CYAN))
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.icon_editor_gradient_end),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}
