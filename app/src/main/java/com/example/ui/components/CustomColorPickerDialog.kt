package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.MonoCodeStyle
import java.util.Locale
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

private val ExtendedPresetHexColors = listOf(
    "#1D5CE5", // Cobalt Blue
    "#0D7A6F", // Calm Teal
    "#128A5B", // Emerald
    "#334155", // Slate
    "#111827", // Obsidian
    "#FFFFFF", // Crisp White
    "#0284C7", // Sky Blue
    "#6D28D9", // Deep Violet
    "#DB2777", // Berry Rose
    "#DC2626", // Coral Red
    "#D97706", // Warm Amber
    "#65A30D"  // Fresh Lime
)

private val HueSpectrumColors = listOf(
    Color(0xFFFF0000),
    Color(0xFFFFFF00),
    Color(0xFF00FF00),
    Color(0xFF00FFFF),
    Color(0xFF0000FF),
    Color(0xFFFF00FF),
    Color(0xFFFF0000)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomColorPickerDialog(
    initialHex: String,
    onDismiss: () -> Unit,
    onColorSelected: (String) -> Unit
) {
    val startHex = normalizeHexColor(initialHex) ?: "#1D5CE5"
    val startInt = remember(startHex) { AndroidColor.parseColor(startHex) }
    val initialHsv = remember(startInt) {
        FloatArray(3).also { AndroidColor.colorToHSV(startInt, it) }
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember { mutableStateOf(startHex) }

    val parsedValidHex = normalizeHexColor(hexInput)
    val activeColorInt = parsedValidHex?.let { AndroidColor.parseColor(it) }
        ?: AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness))
    val activeHex = parsedValidHex ?: formatColorIntToHex(activeColorInt)
    val isHexError = hexInput.isNotBlank() && parsedValidHex == null

    fun updateFromHsv(nextHue: Float, nextSat: Float, nextVal: Float) {
        hue = nextHue.coerceIn(0f, 360f)
        saturation = nextSat.coerceIn(0f, 1f)
        brightness = nextVal.coerceIn(0f, 1f)
        val colorInt = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness))
        hexInput = formatColorIntToHex(colorInt)
    }

    fun selectHexPreset(hex: String) {
        val normalized = normalizeHexColor(hex) ?: return
        val colorInt = AndroidColor.parseColor(normalized)
        val hsv = FloatArray(3).also { AndroidColor.colorToHSV(colorInt, it) }
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
        hexInput = normalized
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.icon_editor_custom_color_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Solid Color Preview Banner
                val previewContentColor = if (isLightColor(activeColorInt)) {
                    Color(0xFF111827)
                } else {
                    Color.White
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("custom_color_preview_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(activeColorInt),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeHex,
                            style = MonoCodeStyle,
                            color = previewContentColor
                        )
                        Text(
                            text = "RGB(${AndroidColor.red(activeColorInt)}, ${AndroidColor.green(activeColorInt)}, ${AndroidColor.blue(activeColorInt)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = previewContentColor.copy(alpha = 0.85f)
                        )
                    }
                }

                // Preset Solid Swatches Grid
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExtendedPresetHexColors.forEach { presetHex ->
                        val isSelected = activeHex.equals(presetHex, ignoreCase = true)
                        val colorInt = AndroidColor.parseColor(presetHex)
                        val checkTint = if (isLightColor(colorInt)) Color(0xFF111827) else Color.White
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { selectHexPreset(presetHex) }
                                .testTag("color_dialog_swatch_$presetHex"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Selected $presetHex",
                                        tint = checkTint,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Hue Slider + Spectrum Strip
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.icon_editor_custom_color_hue),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${hue.roundToInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Brush.horizontalGradient(HueSpectrumColors))
                    )
                    Slider(
                        value = hue,
                        onValueChange = { updateFromHsv(it, saturation, brightness) },
                        valueRange = 0f..360f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_color_hue_slider")
                    )
                }

                // Saturation Slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.icon_editor_custom_color_saturation),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${(saturation * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = saturation,
                        onValueChange = { updateFromHsv(hue, it, brightness) },
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_color_saturation_slider")
                    )
                }

                // Brightness Slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.icon_editor_custom_color_brightness),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${(brightness * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = brightness,
                        onValueChange = { updateFromHsv(hue, saturation, it) },
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_color_brightness_slider")
                    )
                }

                // Direct Hex Code Input
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val filtered = raw.trim().uppercase(Locale.US).take(7)
                        hexInput = filtered
                        normalizeHexColor(filtered)?.let { validHex ->
                            val colorInt = AndroidColor.parseColor(validHex)
                            val hsv = FloatArray(3).also { AndroidColor.colorToHSV(colorInt, it) }
                            hue = hsv[0]
                            saturation = hsv[1]
                            brightness = hsv[2]
                        }
                    },
                    label = { Text(stringResource(R.string.icon_editor_custom_color_hex_label)) },
                    singleLine = true,
                    isError = isHexError,
                    supportingText = if (isHexError) {
                        { Text(stringResource(R.string.icon_editor_custom_color_hex_error)) }
                    } else null,
                    textStyle = MonoCodeStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_color_hex_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    parsedValidHex?.let(onColorSelected)
                },
                enabled = parsedValidHex != null,
                modifier = Modifier.testTag("custom_color_apply_button")
            ) {
                Text(stringResource(R.string.icon_editor_custom_color_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("custom_color_cancel_button")
            ) {
                Text(stringResource(R.string.signing_cancel_button))
            }
        }
    )
}

internal fun normalizeHexColor(input: String): String? {
    val trimmed = input.trim().uppercase(Locale.US)
    val withoutHash = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
    if (withoutHash.length != 6) return null
    if (!withoutHash.all { it in '0'..'9' || it in 'A'..'F' }) return null
    return "#$withoutHash"
}

internal fun formatColorIntToHex(colorInt: Int): String {
    val r = (colorInt ushr 16) and 0xFF
    val g = (colorInt ushr 8) and 0xFF
    val b = colorInt and 0xFF
    return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
}

internal fun isLightColor(colorInt: Int): Boolean {
    val r = (colorInt ushr 16) and 0xFF
    val g = (colorInt ushr 8) and 0xFF
    val b = colorInt and 0xFF
    val perceivedLuminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    return perceivedLuminance > 0.65
}
