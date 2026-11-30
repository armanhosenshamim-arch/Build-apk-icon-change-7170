package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.icon.ImageIconManagerImpl
import com.example.domain.model.ApkMetadata
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.SelectedIconInfo
import com.example.ui.components.CurrentApkIconBox
import com.example.ui.components.CustomColorPickerDialog
import com.example.ui.theme.MonoCodeStyle
import java.io.File
import java.util.Locale

private val CustomBackgroundSwatches = listOf(
    "#1D5CE5", // Cobalt Blue
    "#0D7A6F", // Calm Teal
    "#334155", // Slate
    "#128A5B", // Emerald
    "#D97706", // Warm Amber
    "#DC2626"  // Coral Red
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconEditorScreen(
    apk: ApkMetadata?,
    draftIcon: SelectedIconInfo?,
    editOptions: PhotoEditOptions,
    isSavingIcon: Boolean,
    errorMessage: String?,
    onGestureTransform: (zoomDelta: Float, dxFraction: Float, dyFraction: Float) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onResetRotation: () -> Unit,
    onBackgroundSelected: (IconBackgroundOption) -> Unit,
    onCustomColorSelected: (String) -> Unit,
    onShapeSelected: (IconShapeOption) -> Unit,
    onResetAll: () -> Unit,
    onUseThisIconClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = !isSavingIcon, onBack = onBackClick)
    var showCustomColorPicker by remember { mutableStateOf(false) }

    val previewBitmap = remember(draftIcon?.editorPreviewPath) {
        draftIcon?.editorPreviewPath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            } else null
        }
    }

    DisposableEffect(previewBitmap) {
        onDispose {
            // Let GC release single bounded preview when leaving editor
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                previewBitmap.recycle()
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.icon_editor_screen_title),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = { if (!isSavingIcon) onBackClick() },
                    modifier = Modifier.testTag("icon_editor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.error_back)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.icon_editor_heading),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                if (errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Interactive Crop / Position / Zoom / Shape Live Canvas Card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("icon_editor_canvas_card"),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        InteractiveIconCropViewport(
                            bitmap = previewBitmap,
                            editOptions = editOptions,
                            onGestureTransform = onGestureTransform,
                            modifier = Modifier.size(232.dp)
                        )

                        Text(
                            text = stringResource(R.string.icon_editor_crop_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Controls Card: Zoom, Rotate, Background, Icon Shape
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Zoom Slider
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.icon_editor_zoom),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = String.format(Locale.US, "%.2fx", editOptions.zoomFactor),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = editOptions.zoomFactor,
                                onValueChange = onZoomChanged,
                                valueRange = ImageIconManagerImpl.MIN_ZOOM..ImageIconManagerImpl.MAX_ZOOM,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("icon_editor_zoom_slider")
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Rotate Controls
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

                        // Background Options
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.icon_editor_background_header),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val bgOptions = listOf(
                                    IconBackgroundOption.ORIGINAL to stringResource(R.string.bg_original),
                                    IconBackgroundOption.TRANSPARENT to stringResource(R.string.bg_transparent),
                                    IconBackgroundOption.WHITE to stringResource(R.string.bg_white),
                                    IconBackgroundOption.CUSTOM to stringResource(R.string.bg_custom)
                                )
                                bgOptions.forEach { (option, label) ->
                                    FilterChip(
                                        selected = editOptions.backgroundOption == option,
                                        onClick = { onBackgroundSelected(option) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("editor_bg_${option.name.lowercase()}")
                                    )
                                }
                            }

                            if (editOptions.backgroundOption == IconBackgroundOption.TRANSPARENT) {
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

                            if (editOptions.backgroundOption == IconBackgroundOption.CUSTOM) {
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
                                        CustomBackgroundSwatches.forEach { hex ->
                                            val isSelected = editOptions.customBackgroundHex.equals(hex, ignoreCase = true)
                                            val swatchColor = Color(android.graphics.Color.parseColor(hex))
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CircleShape)
                                                    .clickable { onCustomColorSelected(hex) }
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
                                                            contentDescription = "Selected color $hex",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    val activeCustomColor = runCatching {
                                        Color(android.graphics.Color.parseColor(editOptions.customBackgroundHex))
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
                                                    .clickable { showCustomColorPicker = true }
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
                                                    text = editOptions.customBackgroundHex.uppercase(Locale.US),
                                                    style = MonoCodeStyle,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = { showCustomColorPicker = true },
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
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Icon Shape Options
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.icon_editor_shape_header),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val shapeOptions = listOf(
                                    IconShapeOption.ORIGINAL to stringResource(R.string.shape_original),
                                    IconShapeOption.CIRCLE to stringResource(R.string.shape_circle),
                                    IconShapeOption.ROUNDED_SQUARE to stringResource(R.string.shape_rounded_square),
                                    IconShapeOption.SQUARE to stringResource(R.string.shape_square)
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
                    }
                }

                // Live Preview + Before / After + Simulated Launcher Tile
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_live_preview_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.icon_editor_live_preview_header),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = stringResource(R.string.icon_editor_before_after),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CurrentApkIconBox(apk = apk, sizeDp = 72)
                                Text(
                                    text = stringResource(R.string.icon_editor_current_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(bottom = 18.dp)
                                    .size(20.dp)
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StaticRenderedIconMiniPreview(
                                    bitmap = previewBitmap,
                                    editOptions = editOptions,
                                    sizeDp = 72
                                )
                                Text(
                                    text = stringResource(R.string.icon_editor_new_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text(
                            text = stringResource(R.string.icon_editor_launcher_preview),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StaticRenderedIconMiniPreview(
                                    bitmap = previewBitmap,
                                    editOptions = editOptions,
                                    sizeDp = 56
                                )
                                Text(
                                    text = apk?.appName ?: apk?.fileName?.removeSuffix(".apk") ?: "App Name",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Small Copyright Notice
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.icon_editor_copyright_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Bottom Action Buttons: RESET & USE THIS ICON
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetAll,
                        enabled = !isSavingIcon,
                        modifier = Modifier
                            .weight(0.38f)
                            .height(52.dp)
                            .testTag("icon_editor_reset_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.icon_editor_reset),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Button(
                        onClick = onUseThisIconClick,
                        enabled = !isSavingIcon && previewBitmap != null,
                        modifier = Modifier
                            .weight(0.62f)
                            .height(52.dp)
                            .testTag("icon_editor_use_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isSavingIcon) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.icon_editor_saving),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.icon_editor_use_this_icon),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showCustomColorPicker) {
        CustomColorPickerDialog(
            initialHex = editOptions.customBackgroundHex,
            onDismiss = { showCustomColorPicker = false },
            onColorSelected = { selectedHex ->
                onCustomColorSelected(selectedHex)
                showCustomColorPicker = false
            }
        )
    }
}

@Composable
private fun InteractiveIconCropViewport(
    bitmap: Bitmap?,
    editOptions: PhotoEditOptions,
    onGestureTransform: (zoomDelta: Float, dxFraction: Float, dyFraction: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var viewportWidthPx by remember { mutableStateOf(600f) }

    val clipShape = when (editOptions.shapeOption) {
        IconShapeOption.CIRCLE -> CircleShape
        IconShapeOption.ROUNDED_SQUARE -> RoundedCornerShape(50.dp)
        IconShapeOption.SQUARE -> RectangleShape
        IconShapeOption.ORIGINAL -> RoundedCornerShape(18.dp)
    }

    val drawPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }

    Box(
        modifier = modifier
            .onSizeChanged { size ->
                if (size.width > 0) viewportWidthPx = size.width.toFloat()
            }
            .clip(clipShape)
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), clipShape)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val safeSize = viewportWidthPx.coerceAtLeast(1f)
                    onGestureTransform(zoom, pan.x / safeSize, pan.y / safeSize)
                }
            }
            .testTag("icon_editor_crop_viewport")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Draw background
            when (editOptions.backgroundOption) {
                IconBackgroundOption.WHITE -> drawRect(Color.White)
                IconBackgroundOption.CUSTOM -> {
                    val c = runCatching {
                        Color(android.graphics.Color.parseColor(editOptions.customBackgroundHex))
                    }.getOrElse { Color(0xFF1D5CE5) }
                    drawRect(c)
                }
                IconBackgroundOption.TRANSPARENT -> {
                    // Subtle checkerboard to denote transparency
                    val cell = 14.dp.toPx()
                    val cols = (size.width / cell).toInt() + 1
                    val rows = (size.height / cell).toInt() + 1
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            val isLight = (r + c) % 2 == 0
                            drawRect(
                                color = if (isLight) Color(0xFFF3F4F6) else Color(0xFFE2E6EE),
                                topLeft = Offset(c * cell, r * cell),
                                size = Size(cell, cell)
                            )
                        }
                    }
                }
                IconBackgroundOption.ORIGINAL -> drawRect(Color(0xFFEDF0F5))
            }

            if (bitmap != null && !bitmap.isRecycled) {
                val matrix = ImageIconManagerImpl.buildTransformMatrix(
                    srcWidth = bitmap.width.toFloat(),
                    srcHeight = bitmap.height.toFloat(),
                    canvasSize = size.width,
                    options = editOptions
                )
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bitmap, matrix, drawPaint)
                }
            }

            // Subtle centered crop guide lines
            val guideColor = Color.White.copy(alpha = 0.35f)
            val thirdW = size.width / 3f
            val thirdH = size.height / 3f
            drawLine(guideColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = 1f)
            drawLine(guideColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = 1f)
            drawLine(guideColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = 1f)
            drawLine(guideColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = 1f)
        }
    }
}

@Composable
private fun StaticRenderedIconMiniPreview(
    bitmap: Bitmap?,
    editOptions: PhotoEditOptions,
    sizeDp: Int
) {
    val clipShape = when (editOptions.shapeOption) {
        IconShapeOption.CIRCLE -> CircleShape
        IconShapeOption.ROUNDED_SQUARE -> RoundedCornerShape((sizeDp * 0.22f).dp)
        IconShapeOption.SQUARE -> RectangleShape
        IconShapeOption.ORIGINAL -> RoundedCornerShape(14.dp)
    }
    val drawPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(clipShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, clipShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            when (editOptions.backgroundOption) {
                IconBackgroundOption.WHITE -> drawRect(Color.White)
                IconBackgroundOption.CUSTOM -> {
                    val c = runCatching {
                        Color(android.graphics.Color.parseColor(editOptions.customBackgroundHex))
                    }.getOrElse { Color(0xFF1D5CE5) }
                    drawRect(c)
                }
                IconBackgroundOption.TRANSPARENT -> drawRect(Color.Transparent)
                IconBackgroundOption.ORIGINAL -> drawRect(Color(0xFFEDF0F5))
            }

            if (bitmap != null && !bitmap.isRecycled) {
                val matrix = ImageIconManagerImpl.buildTransformMatrix(
                    srcWidth = bitmap.width.toFloat(),
                    srcHeight = bitmap.height.toFloat(),
                    canvasSize = size.width,
                    options = editOptions
                )
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bitmap, matrix, drawPaint)
                }
            }
        }
    }
}
