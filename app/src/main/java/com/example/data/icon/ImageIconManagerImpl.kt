package com.example.data.icon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import com.example.domain.icon.ImageIconManager
import com.example.domain.icon.ProcessedIconResult
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.SelectedIconInfo
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Memory-efficient offline Image/Icon Engine:
 * - Reads image bounds with BitmapFactory.Options.inJustDecodeBounds = true.
 * - Normalizes EXIF orientation from InputStream (API 24+).
 * - Decodes downsampled working copy (<= 1024px) to avoid multiple full-resolution bitmaps in RAM.
 * - Generates high-resolution 512x512 PNG output icon on background CPU/IO threads.
 * - Leaves original gallery/device photo completely untouched.
 */
class ImageIconManagerImpl(
    private val context: Context,
    private val storageManager: StorageManager,
    private val taskRunner: ApkProcessingTaskRunner
) : ImageIconManager {

    override val isProcessingEngineAvailable: Boolean = true

    override suspend fun inspectSelectedImage(uriString: String): Result<SelectedIconInfo> =
        taskRunner.runIoTask {
            runCatching {
                val summary = storageManager.queryDocumentSummary(uriString).getOrThrow()
                val uri = Uri.parse(uriString)
                val mimeType = context.contentResolver.getType(uri)

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                } ?: throw IllegalStateException("Unable to open selected image.")

                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalArgumentException("Selected file is not a supported image.")
                }

                val exifDegrees = readExifRotationDegrees(uri)
                val effectiveWidth = if (exifDegrees == 90 || exifDegrees == 270) {
                    bounds.outHeight
                } else {
                    bounds.outWidth
                }
                val effectiveHeight = if (exifDegrees == 90 || exifDegrees == 270) {
                    bounds.outWidth
                } else {
                    bounds.outHeight
                }

                // Decode single downsampled working copy (max 1024px) for smooth editor preview & processing
                val sampleSize = calculateInSampleSize(
                    rawWidth = bounds.outWidth,
                    rawHeight = bounds.outHeight,
                    reqWidth = EDITOR_MAX_DIMENSION_PX,
                    reqHeight = EDITOR_MAX_DIMENSION_PX
                )

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }

                var decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: throw IllegalStateException("Failed to decode selected image.")

                var orientedBitmap: Bitmap? = null
                val workspaceDir = storageManager.getApkWorkspaceDir()
                val editorPreviewFile = File(workspaceDir, EDITOR_SOURCE_FILENAME)

                try {
                    orientedBitmap = applyExifRotationIfNeeded(decoded, exifDegrees)
                    if (orientedBitmap !== decoded) {
                        decoded.recycle()
                    }
                    // Ensure working copy stays <= 1024px on longest side
                    val bounded = downscaleIfLargerThan(orientedBitmap, EDITOR_MAX_DIMENSION_PX)
                    if (bounded !== orientedBitmap) {
                        orientedBitmap.recycle()
                        orientedBitmap = bounded
                    }

                    FileOutputStream(editorPreviewFile).use { out ->
                        orientedBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                        out.flush()
                    }
                } finally {
                    orientedBitmap?.recycle()
                }

                SelectedIconInfo(
                    uriString = uriString,
                    displayName = summary.displayName,
                    widthPx = effectiveWidth,
                    heightPx = effectiveHeight,
                    mimeType = mimeType ?: bounds.outMimeType,
                    editorPreviewPath = editorPreviewFile.absolutePath,
                    processedIconPath = null,
                    processedSizePx = 0,
                    editOptions = PhotoEditOptions()
                )
            }
        }

    override suspend fun renderAndSaveFinalIcon(
        selectedIcon: SelectedIconInfo,
        options: PhotoEditOptions
    ): Result<ProcessedIconResult> =
        taskRunner.runCpuTask {
            runCatching {
                val targetSize = options.resizeTargetPx.coerceIn(192, FINAL_ICON_SIZE_PX)
                val sourceFile = selectedIcon.editorPreviewPath?.let { File(it) }
                    ?.takeIf { it.exists() && it.length() > 0L }

                val sourceBitmap = if (sourceFile != null) {
                    BitmapFactory.decodeFile(
                        sourceFile.absolutePath,
                        BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                    )
                } else {
                    decodeFromUriBounded(Uri.parse(selectedIcon.uriString), EDITOR_MAX_DIMENSION_PX)
                } ?: throw IllegalStateException("Source image preview is unavailable.")

                var workingSource: Bitmap = sourceBitmap
                var outputBitmap: Bitmap? = null
                val workspaceDir = storageManager.getApkWorkspaceDir()
                val processedFile = File(workspaceDir, PROCESSED_ICON_FILENAME)

                try {
                    if (options.backgroundOption == IconBackgroundOption.TRANSPARENT) {
                        val keyed = removeUniformBorderBackground(workingSource)
                        if (keyed !== workingSource) {
                            workingSource.recycle()
                            workingSource = keyed
                        }
                    }

                    outputBitmap = Bitmap.createBitmap(
                        targetSize,
                        targetSize,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(outputBitmap)

                    // 1. Apply Icon Shape clipping
                    val clipPath = buildShapeClipPath(options.shapeOption, targetSize.toFloat())
                    if (clipPath != null) {
                        canvas.clipPath(clipPath)
                    }

                    // 2. Draw Background fill
                    when (options.backgroundOption) {
                        IconBackgroundOption.WHITE -> canvas.drawColor(Color.WHITE)
                        IconBackgroundOption.CUSTOM -> {
                            val customColor = runCatching {
                                Color.parseColor(options.customBackgroundHex)
                            }.getOrElse { Color.parseColor("#1D5CE5") }
                            canvas.drawColor(customColor)
                        }
                        IconBackgroundOption.ORIGINAL,
                        IconBackgroundOption.TRANSPARENT -> {
                            // Keep transparent or original image pixels
                        }
                    }

                    // 3. Draw image with exact same center-fill + zoom + pan + rotate math as editor preview
                    val matrix = buildTransformMatrix(
                        srcWidth = workingSource.width.toFloat(),
                        srcHeight = workingSource.height.toFloat(),
                        canvasSize = targetSize.toFloat(),
                        options = options
                    )
                    val paint = Paint(
                        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
                    )
                    canvas.drawBitmap(workingSource, matrix, paint)

                    taskRunner.runIoTask {
                        FileOutputStream(processedFile).use { out ->
                            outputBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.flush()
                        }
                    }

                    ProcessedIconResult(
                        processedIconPath = processedFile.absolutePath,
                        sizePx = targetSize,
                        appliedOptions = options
                    )
                } finally {
                    workingSource.recycle()
                    outputBitmap?.recycle()
                }
            }
        }

    private fun decodeFromUriBounded(uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim, maxDim)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null
        val exifDegrees = readExifRotationDegrees(uri)
        val rotated = applyExifRotationIfNeeded(decoded, exifDegrees)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun readExifRotationDegrees(uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
    }

    private fun applyExifRotationIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun downscaleIfLargerThan(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun buildShapeClipPath(shapeOption: IconShapeOption, size: Float): Path? {
        val rect = RectF(0f, 0f, size, size)
        return when (shapeOption) {
            IconShapeOption.CIRCLE -> Path().apply {
                addOval(rect, Path.Direction.CW)
            }
            IconShapeOption.ROUNDED_SQUARE -> Path().apply {
                val radius = size * 0.22f
                addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            IconShapeOption.SQUARE -> Path().apply {
                addRect(rect, Path.Direction.CW)
            }
            IconShapeOption.ORIGINAL -> null
        }
    }

    /**
     * Local edge-connected background removal:
     * If the image already contains transparent pixels, returns a copy untouched.
     * Otherwise samples border pixels and flood-fills contiguous uniform background colors
     * from the edges with soft alpha feathering.
     */
    private fun removeUniformBorderBackground(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 2 || h <= 2) return source

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // If image already has meaningful transparency (e.g., PNG sticker), preserve it
        var alreadyTransparent = false
        for (i in pixels.indices step 7) {
            if (Color.alpha(pixels[i]) < 245) {
                alreadyTransparent = true
                break
            }
        }
        if (alreadyTransparent) return source

        // Sample the four corners to determine representative border background color
        val cornerSamples = listOf(
            pixels[0],
            pixels[w - 1],
            pixels[(h - 1) * w],
            pixels[(h - 1) * w + (w - 1)]
        )
        val avgR = cornerSamples.map { Color.red(it) }.average()
        val avgG = cornerSamples.map { Color.green(it) }.average()
        val avgB = cornerSamples.map { Color.blue(it) }.average()

        val visited = BooleanArray(w * h)
        val queue = ArrayDeque<Int>(w * 2 + h * 2)

        fun tryEnqueue(idx: Int) {
            if (!visited[idx]) {
                visited[idx] = true
                queue.add(idx)
            }
        }

        for (x in 0 until w) {
            tryEnqueue(x)
            tryEnqueue((h - 1) * w + x)
        }
        for (y in 0 until h) {
            tryEnqueue(y * w)
            tryEnqueue(y * w + (w - 1))
        }

        val hardThresholdSq = 38.0 * 38.0
        val softThresholdSq = 56.0 * 56.0

        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val c = pixels[idx]
            val dr = Color.red(c) - avgR
            val dg = Color.green(c) - avgG
            val db = Color.blue(c) - avgB
            val distSq = dr * dr + dg * dg + db * db

            if (distSq <= softThresholdSq) {
                if (distSq <= hardThresholdSq) {
                    pixels[idx] = Color.TRANSPARENT
                } else {
                    val t = ((distSq - hardThresholdSq) / (softThresholdSq - hardThresholdSq))
                        .coerceIn(0.0, 1.0)
                    val alpha = (t * 255.0).roundToInt().coerceIn(0, 255)
                    pixels[idx] = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))
                }

                val x = idx % w
                val y = idx / w
                if (x > 0) tryEnqueue(idx - 1)
                if (x < w - 1) tryEnqueue(idx + 1)
                if (y > 0) tryEnqueue(idx - w)
                if (y < h - 1) tryEnqueue(idx + w)
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        return result
    }

    companion object {
        const val EDITOR_MAX_DIMENSION_PX = 1024
        const val FINAL_ICON_SIZE_PX = 512
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 4.0f

        private const val EDITOR_SOURCE_FILENAME = "editor_source_preview.png"
        private const val PROCESSED_ICON_FILENAME = "processed_icon_512.png"

        fun calculateInSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            var inSampleSize = 1
            if (rawHeight > reqHeight || rawWidth > reqWidth) {
                val halfHeight = rawHeight / 2
                val halfWidth = rawWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight &&
                    (halfWidth / inSampleSize) >= reqWidth
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }

        fun clampZoom(zoom: Float): Float = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

        fun clampNormalizedOffset(offset: Float): Float = offset.coerceIn(-0.85f, 0.85f)

        fun normalizeRotation(degrees: Int): Int {
            val mod = degrees % 360
            return if (mod < 0) mod + 360 else mod
        }

        fun buildTransformMatrix(
            srcWidth: Float,
            srcHeight: Float,
            canvasSize: Float,
            options: PhotoEditOptions
        ): Matrix {
            val safeW = max(srcWidth, 1f)
            val safeH = max(srcHeight, 1f)
            val isQuarterTurn = abs(normalizeRotation(options.rotationDegrees)) % 180 == 90
            val effectiveW = if (isQuarterTurn) safeH else safeW
            val effectiveH = if (isQuarterTurn) safeW else safeH

            val baseScale = if (options.shapeOption == IconShapeOption.ORIGINAL) {
                min(canvasSize / effectiveW, canvasSize / effectiveH)
            } else {
                max(canvasSize / effectiveW, canvasSize / effectiveH)
            }
            val totalScale = baseScale * clampZoom(options.zoomFactor)

            return Matrix().apply {
                postTranslate(-safeW / 2f, -safeH / 2f)
                postRotate(options.rotationDegrees.toFloat())
                postScale(totalScale, totalScale)
                postTranslate(
                    canvasSize / 2f + clampNormalizedOffset(options.offsetXFraction) * canvasSize,
                    canvasSize / 2f + clampNormalizedOffset(options.offsetYFraction) * canvasSize
                )
            }
        }
    }
}
