package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.example.ui.components.AiOptimizeBannerCard
import com.example.ui.components.CurrentApkIconBox
import com.example.ui.components.CustomColorPickerDialog
import com.example.ui.components.IconEditorControlsPanel
import java.io.File

private enum class ActiveColorPickerTarget {
    SOLID,
    GRADIENT_START,
    GRADIENT_END
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconEditorScreen(
    apk: ApkMetadata?,
    draftIcon: SelectedIconInfo?,
    editOptions: PhotoEditOptions,
    isRunningAiOptimization: Boolean,
    isSavingIcon: Boolean,
    errorMessage: String?,
    onAiOptimizeClick: () -> Unit,
    onGestureTransform: (zoomDelta: Float, dxFraction: Float, dyFraction: Float) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onPositionChanged: (Float, Float) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onResetRotation: () -> Unit,
    onBackgroundSelected: (IconBackgroundOption) -> Unit,
    onCustomColorSelected: (String) -> Unit,
    onGradientColorsChanged: (String, String) -> Unit,
    onBlurIntensityChanged: (Float) -> Unit,
    onShapeSelected: (IconShapeOption) -> Unit,
    onAdjustmentsChanged: (brightness: Float?, contrast: Float?, saturation: Float?, sharpness: Float?) -> Unit,
    onResetAll: () -> Unit,
    onUseThisIconClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val busy = isSavingIcon || isRunningAiOptimization
    BackHandler(enabled = !busy, onBack = onBackClick)
    var colorPickerTarget by remember { mutableStateOf<ActiveColorPickerTarget?>(null) }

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

    val blurBackdropBitmap = remember(
        previewBitmap,
        editOptions.backgroundOption,
        editOptions.blurIntensity
    ) {
        val needsBlurBackdrop = editOptions.backgroundOption == IconBackgroundOption.BLUR ||
            editOptions.backgroundOption == IconBackgroundOption.SIMPLIFIED
        if (needsBlurBackdrop && previewBitmap != null && !previewBitmap.isRecycled) {
            ImageIconManagerImpl.createBackdropBitmap(
                source = previewBitmap,
                targetSizePx = 256,
                blurIntensity = editOptions.blurIntensity,
                simplified = editOptions.backgroundOption == IconBackgroundOption.SIMPLIFIED
            )
        } else {
            null
        }
    }

    DisposableEffect(previewBitmap) {
        onDispose {
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                previewBitmap.recycle()
            }
        }
    }

    DisposableEffect(blurBackdropBitmap) {
        onDispose {
            if (blurBackdropBitmap != null && !blurBackdropBitmap.isRecycled) {
                blurBackdropBitmap.recycle()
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
                    onClick = { if (!busy) onBackClick() },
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
                            backdropBitmap = blurBackdropBitmap,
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

                // Optional AI Optimize trigger right inside Manual Mode
                AiOptimizeBannerCard(
                    isRunningAiOptimization = isRunningAiOptimization,
                    enabled = !isSavingIcon && previewBitmap != null,
                    onAiOptimizeClick = onAiOptimizeClick
                )

                // Complete Manual Controls: IMAGE, BACKGROUND, SHAPE, ADJUSTMENTS
                IconEditorControlsPanel(
                    editOptions = editOptions,
                    onZoomChanged = onZoomChanged,
                    onPositionChanged = onPositionChanged,
                    onRotateLeft = onRotateLeft,
                    onRotateRight = onRotateRight,
                    onResetRotation = onResetRotation,
                    onBackgroundSelected = onBackgroundSelected,
                    onCustomColorSelected = onCustomColorSelected,
                    onOpenSolidColorPicker = { colorPickerTarget = ActiveColorPickerTarget.SOLID },
                    onGradientColorsChanged = onGradientColorsChanged,
                    onOpenGradientStartPicker = { colorPickerTarget = ActiveColorPickerTarget.GRADIENT_START },
                    onOpenGradientEndPicker = { colorPickerTarget = ActiveColorPickerTarget.GRADIENT_END },
                    onBlurIntensityChanged = onBlurIntensityChanged,
                    onShapeSelected = onShapeSelected,
                    onAdjustmentsChanged = onAdjustmentsChanged
                )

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
                                    backdropBitmap = blurBackdropBitmap,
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
                                    backdropBitmap = blurBackdropBitmap,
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
                        enabled = !busy,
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
                        enabled = !busy && previewBitmap != null,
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

    val activePicker = colorPickerTarget
    if (activePicker != null) {
        val initialHex = when (activePicker) {
            ActiveColorPickerTarget.SOLID -> editOptions.customBackgroundHex
            ActiveColorPickerTarget.GRADIENT_START -> editOptions.gradientStartHex
            ActiveColorPickerTarget.GRADIENT_END -> editOptions.gradientEndHex
        }
        CustomColorPickerDialog(
            initialHex = initialHex,
            onDismiss = { colorPickerTarget = null },
            onColorSelected = { selectedHex ->
                when (activePicker) {
                    ActiveColorPickerTarget.SOLID -> onCustomColorSelected(selectedHex)
                    ActiveColorPickerTarget.GRADIENT_START ->
                        onGradientColorsChanged(selectedHex, editOptions.gradientEndHex)
                    ActiveColorPickerTarget.GRADIENT_END ->
                        onGradientColorsChanged(editOptions.gradientStartHex, selectedHex)
                }
                colorPickerTarget = null
            }
        )
    }
}

@Composable
private fun InteractiveIconCropViewport(
    bitmap: Bitmap?,
    backdropBitmap: Bitmap?,
    editOptions: PhotoEditOptions,
    onGestureTransform: (zoomDelta: Float, dxFraction: Float, dyFraction: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var viewportWidthPx by remember { mutableStateOf(600f) }

    val clipShape = when (editOptions.shapeOption) {
        IconShapeOption.CIRCLE -> CircleShape
        IconShapeOption.ROUNDED_SQUARE,
        IconShapeOption.ADAPTIVE_SAFE -> RoundedCornerShape(50.dp)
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
            drawIconCanvasLayers(
                bitmap = bitmap,
                backdropBitmap = backdropBitmap,
                editOptions = editOptions,
                drawPaint = drawPaint,
                drawTransparentCheckerboard = true
            )

            // Subtle centered crop guide lines
            val guideColor = Color.White.copy(alpha = 0.35f)
            val thirdW = size.width / 3f
            val thirdH = size.height / 3f
            drawLine(guideColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = 1f)
            drawLine(guideColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = 1f)
            drawLine(guideColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = 1f)
            drawLine(guideColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = 1f)

            if (editOptions.shapeOption == IconShapeOption.ADAPTIVE_SAFE) {
                val safeDiameter = size.width * (66f / 108f)
                val inset = (size.width - safeDiameter) / 2f
                drawCircle(
                    color = Color.White.copy(alpha = 0.65f),
                    radius = safeDiameter / 2f,
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawRect(
                    color = Color.Transparent,
                    topLeft = Offset(inset, inset),
                    size = Size(safeDiameter, safeDiameter)
                )
            }
        }
    }
}

@Composable
private fun StaticRenderedIconMiniPreview(
    bitmap: Bitmap?,
    backdropBitmap: Bitmap?,
    editOptions: PhotoEditOptions,
    sizeDp: Int
) {
    val clipShape = when (editOptions.shapeOption) {
        IconShapeOption.CIRCLE -> CircleShape
        IconShapeOption.ROUNDED_SQUARE,
        IconShapeOption.ADAPTIVE_SAFE -> RoundedCornerShape((sizeDp * 0.22f).dp)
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
            drawIconCanvasLayers(
                bitmap = bitmap,
                backdropBitmap = backdropBitmap,
                editOptions = editOptions,
                drawPaint = drawPaint,
                drawTransparentCheckerboard = false
            )
        }
    }
}

private fun DrawScope.drawIconCanvasLayers(
    bitmap: Bitmap?,
    backdropBitmap: Bitmap?,
    editOptions: PhotoEditOptions,
    drawPaint: Paint,
    drawTransparentCheckerboard: Boolean
) {
    when (editOptions.backgroundOption) {
        IconBackgroundOption.WHITE -> drawRect(Color.White)
        IconBackgroundOption.CUSTOM -> {
            val c = Color(
                ImageIconManagerImpl.parseColorSafe(editOptions.customBackgroundHex, 0xFF1D5CE5.toInt())
            )
            drawRect(c)
        }
        IconBackgroundOption.GRADIENT -> {
            val start = Color(
                ImageIconManagerImpl.parseColorSafe(editOptions.gradientStartHex, 0xFF1D5CE5.toInt())
            )
            val end = Color(
                ImageIconManagerImpl.parseColorSafe(editOptions.gradientEndHex, 0xFF0D7A6F.toInt())
            )
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(start, end),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            )
        }
        IconBackgroundOption.BLUR, IconBackgroundOption.SIMPLIFIED -> {
            if (backdropBitmap != null && !backdropBitmap.isRecycled) {
                drawIntoCanvas { canvas ->
                    val dest = android.graphics.Rect(0, 0, size.width.toInt(), size.height.toInt())
                    canvas.nativeCanvas.drawBitmap(backdropBitmap, null, dest, null)
                }
            } else {
                drawRect(Color(0xFFE5EAF2))
            }
        }
        IconBackgroundOption.TRANSPARENT -> {
            if (drawTransparentCheckerboard) {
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
            } else {
                drawRect(Color.Transparent)
            }
        }
        IconBackgroundOption.ORIGINAL -> drawRect(Color(0xFFEDF0F5))
    }

    if (bitmap != null && !bitmap.isRecycled) {
        val safePad = ImageIconManagerImpl.effectiveSafeAreaPadding(editOptions)
        val shouldClipInnerCard = safePad > 0.001f &&
            editOptions.backgroundOption != IconBackgroundOption.ORIGINAL &&
            editOptions.backgroundOption != IconBackgroundOption.TRANSPARENT

        val matrix = ImageIconManagerImpl.buildTransformMatrix(
            srcWidth = bitmap.width.toFloat(),
            srcHeight = bitmap.height.toFloat(),
            canvasSize = size.width,
            options = editOptions
        )
        drawPaint.colorFilter = ColorMatrixColorFilter(
            ImageIconManagerImpl.buildAdjustmentColorMatrix(editOptions)
        )
        drawIntoCanvas { canvas ->
            if (shouldClipInnerCard) {
                canvas.nativeCanvas.save()
                val inset = size.width * safePad
                val rect = RectF(inset, inset, size.width - inset, size.height - inset)
                val path = Path().apply {
                    if (editOptions.shapeOption == IconShapeOption.CIRCLE) {
                        addOval(rect, Path.Direction.CW)
                    } else {
                        val r = size.width * 0.14f
                        addRoundRect(rect, r, r, Path.Direction.CW)
                    }
                }
                canvas.nativeCanvas.clipPath(path)
            }
            canvas.nativeCanvas.drawBitmap(bitmap, matrix, drawPaint)
            if (shouldClipInnerCard) {
                canvas.nativeCanvas.restore()
            }
        }
    }
}
