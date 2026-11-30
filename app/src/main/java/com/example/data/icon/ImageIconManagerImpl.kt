package com.example.data.icon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.domain.icon.ImageIconManager
import com.example.domain.icon.ProcessedIconResult
import com.example.domain.model.AiIconPreviewResult
import com.example.domain.model.ApkMetadata
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.SelectedIconInfo
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Memory-efficient offline Image/Icon Engine:
 * - Reads selected Photo Picker / content:// URIs strictly via ContentResolver streams/descriptors.
 * - Copies source bytes into an app-private temporary file without relying on uri.path.
 * - Reads image bounds with BitmapFactory.Options.inJustDecodeBounds = true.
 * - Normalizes EXIF orientation and downsamples preview copy (<= 1024px) to avoid OOM on large photos.
 * - Performs offline on-device AI subject detection & smart composition.
 * - Generates high-resolution 512x512 PNG output icons on background CPU/IO threads.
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
            try {
                if (uriString.isBlank()) {
                    throw UriAccessFailureException("Selected image URI is blank.")
                }

                val uri = Uri.parse(uriString)
                val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                val displayName = runCatching {
                    storageManager.queryDocumentSummary(uriString).getOrNull()?.displayName
                }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "selected_image"

                val workspaceDir = storageManager.getApkWorkspaceDir()
                workspaceDir.listFiles { _, name ->
                    (name.startsWith("editor_source_preview") || name.startsWith("ai_preview_")) &&
                        name.endsWith(".png")
                }?.forEach { it.delete() }
                val tempSourceFile = File(workspaceDir, TEMP_SELECTED_IMAGE_FILENAME)
                val editorPreviewFile = File(
                    workspaceDir,
                    "editor_source_preview_${System.currentTimeMillis()}.png"
                )

                // Copy Photo Picker content:// stream into an app-private temporary file
                copyUriToTempFile(uri, tempSourceFile)

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                // Note: BitmapFactory.decodeFile with inJustDecodeBounds = true always returns null by API contract.
                BitmapFactory.decodeFile(tempSourceFile.absolutePath, bounds)

                val decodedPreviewResult = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    decodeAndNormalizeBitmapFromFile(
                        sourceFile = tempSourceFile,
                        rawWidth = bounds.outWidth,
                        rawHeight = bounds.outHeight,
                        maxDim = EDITOR_MAX_DIMENSION_PX
                    )
                } else {
                    decodeWithImageDecoderFallback(tempSourceFile, mimeType, EDITOR_MAX_DIMENSION_PX)
                }

                val previewBitmap = decodedPreviewResult.bitmap
                val effectiveWidth = decodedPreviewResult.effectiveWidth
                val effectiveHeight = decodedPreviewResult.effectiveHeight
                val detectedMime = mimeType ?: bounds.outMimeType

                try {
                    FileOutputStream(editorPreviewFile).use { out ->
                        if (!previewBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)) {
                            throw IOException("Failed to write normalized editor preview PNG.")
                        }
                        out.flush()
                    }
                } finally {
                    if (!previewBitmap.isRecycled) {
                        previewBitmap.recycle()
                    }
                }

                Result.success(
                    SelectedIconInfo(
                        uriString = uriString,
                        displayName = displayName,
                        widthPx = effectiveWidth,
                        heightPx = effectiveHeight,
                        mimeType = detectedMime,
                        editorPreviewPath = editorPreviewFile.absolutePath,
                        processedIconPath = null,
                        processedSizePx = 0,
                        editOptions = PhotoEditOptions()
                    )
                )
            } catch (t: Throwable) {
                val category = classifyFailureReason(t)
                logInternalDiagnostic("Image load failed [$category] for uri=$uriString: ${t.message}", t)
                Result.failure(IllegalStateException(USER_ERROR_UNABLE_TO_OPEN_IMAGE, t))
            }
        }

    override suspend fun computeAiOptimizedOptions(
        selectedIcon: SelectedIconInfo,
        apkMetadata: ApkMetadata?,
        variantIndex: Int
    ): Result<PhotoEditOptions> =
        taskRunner.runCpuTask {
            runCatching {
                val sourceBitmap = loadWorkingSourceBitmap(selectedIcon)
                try {
                    val subject = LocalAiSubjectAnalyzer.analyzeBitmap(sourceBitmap)
                    LocalAiSubjectAnalyzer.computeCompositionStrategy(
                        imageWidth = sourceBitmap.width,
                        imageHeight = sourceBitmap.height,
                        subject = subject,
                        apkMetadata = apkMetadata,
                        variantIndex = variantIndex
                    )
                } finally {
                    if (!sourceBitmap.isRecycled) {
                        sourceBitmap.recycle()
                    }
                }
            }
        }

    override suspend fun generateAutoAiIcon(
        selectedIcon: SelectedIconInfo,
        apkMetadata: ApkMetadata?,
        variantIndex: Int
    ): Result<AiIconPreviewResult> =
        taskRunner.runCpuTask {
            runCatching {
                val workspaceDir = storageManager.getApkWorkspaceDir()
                val sourceBitmap = loadWorkingSourceBitmap(selectedIcon)
                var renderedPreview: Bitmap? = null

                try {
                    val subject = LocalAiSubjectAnalyzer.analyzeBitmap(sourceBitmap)
                    val options = LocalAiSubjectAnalyzer.computeCompositionStrategy(
                        imageWidth = sourceBitmap.width,
                        imageHeight = sourceBitmap.height,
                        subject = subject,
                        apkMetadata = apkMetadata,
                        variantIndex = variantIndex
                    )
                    renderedPreview = renderComposedBitmap(
                        sourceBitmap = sourceBitmap,
                        options = options,
                        targetSize = FINAL_ICON_SIZE_PX
                    )

                    val previewFile = File(
                        workspaceDir,
                        "ai_preview_${System.currentTimeMillis()}.png"
                    )
                    taskRunner.runIoTask {
                        workspaceDir.listFiles { _, name ->
                            name.startsWith("ai_preview_") && name.endsWith(".png")
                        }?.forEach { it.delete() }

                        FileOutputStream(previewFile).use { out ->
                            renderedPreview.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.flush()
                        }
                    }

                    AiIconPreviewResult(
                        sourceIcon = selectedIcon,
                        generatedPreviewPath = previewFile.absolutePath,
                        appliedOptions = options,
                        subjectAnalysis = subject,
                        strategyIndex = variantIndex,
                        strategySummary = options.aiStrategySummary
                            ?: "Subject focused • Icon safe area • Clean backdrop"
                    )
                } finally {
                    if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
                    renderedPreview?.takeIf { !it.isRecycled }?.recycle()
                }
            }
        }

    override suspend fun renderAndSaveFinalIcon(
        selectedIcon: SelectedIconInfo,
        options: PhotoEditOptions
    ): Result<ProcessedIconResult> =
        taskRunner.runCpuTask {
            runCatching {
                val targetSize = options.resizeTargetPx.coerceIn(192, FINAL_ICON_SIZE_PX)
                val workspaceDir = storageManager.getApkWorkspaceDir()
                val sourceBitmap = loadWorkingSourceBitmap(selectedIcon)
                var outputBitmap: Bitmap? = null
                val processedFile = File(workspaceDir, PROCESSED_ICON_FILENAME)

                try {
                    outputBitmap = renderComposedBitmap(
                        sourceBitmap = sourceBitmap,
                        options = options,
                        targetSize = targetSize
                    )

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
                    if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
                    outputBitmap?.takeIf { !it.isRecycled }?.recycle()
                }
            }
        }

    private fun loadWorkingSourceBitmap(selectedIcon: SelectedIconInfo): Bitmap {
        val workspaceDir = storageManager.getApkWorkspaceDir()
        val editorPreviewFile = selectedIcon.editorPreviewPath?.let { File(it) }
            ?.takeIf { it.exists() && it.length() > 0L }
        val tempSourceFile = File(workspaceDir, TEMP_SELECTED_IMAGE_FILENAME)
            .takeIf { it.exists() && it.length() > 0L }

        return when {
            editorPreviewFile != null -> {
                BitmapFactory.decodeFile(
                    editorPreviewFile.absolutePath,
                    BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            }
            tempSourceFile != null -> {
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempSourceFile.absolutePath, b)
                if (b.outWidth > 0 && b.outHeight > 0) {
                    decodeAndNormalizeBitmapFromFile(
                        sourceFile = tempSourceFile,
                        rawWidth = b.outWidth,
                        rawHeight = b.outHeight,
                        maxDim = EDITOR_MAX_DIMENSION_PX
                    ).bitmap
                } else {
                    decodeWithImageDecoderFallback(
                        tempSourceFile,
                        selectedIcon.mimeType,
                        EDITOR_MAX_DIMENSION_PX
                    ).bitmap
                }
            }
            else -> {
                decodeFromUriBounded(Uri.parse(selectedIcon.uriString), EDITOR_MAX_DIMENSION_PX)
            }
        } ?: throw BitmapDecodeFailureException("Source image preview is unavailable.")
    }

    private fun renderComposedBitmap(
        sourceBitmap: Bitmap,
        options: PhotoEditOptions,
        targetSize: Int
    ): Bitmap {
        var workingSource: Bitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
        var blurredBgBitmap: Bitmap? = null

        try {
            if (options.backgroundOption == IconBackgroundOption.TRANSPARENT) {
                val keyed = removeUniformBorderBackground(workingSource)
                if (keyed !== workingSource) {
                    workingSource.recycle()
                    workingSource = keyed
                }
            }

            if (options.sharpness > 0.02f) {
                val sharpened = applySharpnessFilter(workingSource, options.sharpness)
                if (sharpened !== workingSource) {
                    workingSource.recycle()
                    workingSource = sharpened
                }
            }

            val outputBitmap = Bitmap.createBitmap(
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
                    val customColor = parseColorSafe(options.customBackgroundHex, Color.parseColor("#1D5CE5"))
                    canvas.drawColor(customColor)
                }
                IconBackgroundOption.GRADIENT -> {
                    val startColor = parseColorSafe(options.gradientStartHex, Color.parseColor("#1D5CE5"))
                    val endColor = parseColorSafe(options.gradientEndHex, Color.parseColor("#0D7A6F"))
                    val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f,
                            0f,
                            targetSize.toFloat(),
                            targetSize.toFloat(),
                            startColor,
                            endColor,
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(0f, 0f, targetSize.toFloat(), targetSize.toFloat(), gradientPaint)
                }
                IconBackgroundOption.BLUR, IconBackgroundOption.SIMPLIFIED -> {
                    blurredBgBitmap = createBackdropBitmap(
                        source = sourceBitmap,
                        targetSizePx = targetSize,
                        blurIntensity = options.blurIntensity,
                        simplified = options.backgroundOption == IconBackgroundOption.SIMPLIFIED
                    )
                    canvas.drawBitmap(blurredBgBitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
                IconBackgroundOption.ORIGINAL,
                IconBackgroundOption.TRANSPARENT -> {
                    // Keep transparent or original image pixels
                }
            }

            // 3. Draw image with exact same center-fill + zoom + pan + rotate + safe-area + ColorMatrix math as editor preview
            val safePad = effectiveSafeAreaPadding(options)
            if (safePad > 0.001f && options.backgroundOption != IconBackgroundOption.ORIGINAL &&
                options.backgroundOption != IconBackgroundOption.TRANSPARENT
            ) {
                val insetPx = targetSize * safePad
                val cardRadius = targetSize * 0.14f
                canvas.save()
                val innerRect = RectF(insetPx, insetPx, targetSize - insetPx, targetSize - insetPx)
                val innerClip = Path().apply {
                    if (options.shapeOption == IconShapeOption.CIRCLE) {
                        addOval(innerRect, Path.Direction.CW)
                    } else {
                        addRoundRect(innerRect, cardRadius, cardRadius, Path.Direction.CW)
                    }
                }
                canvas.clipPath(innerClip)
            }

            val matrix = buildTransformMatrix(
                srcWidth = workingSource.width.toFloat(),
                srcHeight = workingSource.height.toFloat(),
                canvasSize = targetSize.toFloat(),
                options = options
            )
            val paint = Paint(
                Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
            ).apply {
                colorFilter = ColorMatrixColorFilter(buildAdjustmentColorMatrix(options))
            }
            canvas.drawBitmap(workingSource, matrix, paint)

            if (safePad > 0.001f && options.backgroundOption != IconBackgroundOption.ORIGINAL &&
                options.backgroundOption != IconBackgroundOption.TRANSPARENT
            ) {
                canvas.restore()
            }

            return outputBitmap
        } finally {
            if (!workingSource.isRecycled) workingSource.recycle()
            blurredBgBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    private data class DecodedPreviewResult(
        val bitmap: Bitmap,
        val effectiveWidth: Int,
        val effectiveHeight: Int
    )

    private fun copyUriToTempFile(uri: Uri, targetFile: File) {
        val resolver = context.contentResolver
        val stream = try {
            resolver.openInputStream(uri) ?: run {
                val pfd = resolver.openFileDescriptor(uri, "r")
                    ?: throw UriAccessFailureException("Unable to open input stream or file descriptor for URI.")
                ParcelFileDescriptor.AutoCloseInputStream(pfd)
            }
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: UriAccessFailureException) {
            throw e
        } catch (e: Throwable) {
            throw UriAccessFailureException("Unexpected error opening URI: ${e.message}", e)
        }

        val tempStaging = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            var totalBytes = 0L
            stream.use { input ->
                FileOutputStream(tempStaging).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        totalBytes += read
                    }
                    output.flush()
                }
            }
            if (totalBytes <= 0L) {
                throw UriAccessFailureException("Selected image stream contained 0 bytes.")
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempStaging.renameTo(targetFile)) {
                tempStaging.copyTo(targetFile, overwrite = true)
                tempStaging.delete()
            }
        } catch (t: Throwable) {
            tempStaging.delete()
            throw t
        }
    }

    private fun decodeAndNormalizeBitmapFromFile(
        sourceFile: File,
        rawWidth: Int,
        rawHeight: Int,
        maxDim: Int
    ): DecodedPreviewResult {
        val exifDegrees = readExifRotationDegreesFromFile(sourceFile)
        val effectiveWidth = if (exifDegrees == 90 || exifDegrees == 270) rawHeight else rawWidth
        val effectiveHeight = if (exifDegrees == 90 || exifDegrees == 270) rawWidth else rawHeight

        val sampleSize = calculateInSampleSize(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            reqWidth = maxDim,
            reqHeight = maxDim
        )
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts)
            ?: throw BitmapDecodeFailureException("BitmapFactory.decodeFile returned null.")

        var orientedBitmap: Bitmap? = null
        return try {
            orientedBitmap = applyExifRotationIfNeeded(decoded, exifDegrees)
            if (orientedBitmap !== decoded) {
                decoded.recycle()
            }
            val bounded = downscaleIfLargerThan(orientedBitmap, maxDim)
            if (bounded !== orientedBitmap) {
                orientedBitmap.recycle()
                orientedBitmap = bounded
            }
            DecodedPreviewResult(
                bitmap = orientedBitmap,
                effectiveWidth = effectiveWidth,
                effectiveHeight = effectiveHeight
            )
        } catch (t: Throwable) {
            if (orientedBitmap != null && !orientedBitmap.isRecycled) {
                orientedBitmap.recycle()
            } else if (!decoded.isRecycled) {
                decoded.recycle()
            }
            throw t
        }
    }

    private fun decodeWithImageDecoderFallback(
        sourceFile: File,
        mimeType: String?,
        maxDim: Int
    ): DecodedPreviewResult {
        if (mimeType != null && !mimeType.startsWith("image/", ignoreCase = true)) {
            throw UnsupportedImageFormatException("Unsupported MIME type: $mimeType")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var sourceWidth = 0
            var sourceHeight = 0
            val bitmap = try {
                val source = ImageDecoder.createSource(sourceFile)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    sourceWidth = info.size.width
                    sourceHeight = info.size.height
                    val longest = max(sourceWidth, sourceHeight)
                    if (longest > maxDim && longest > 0) {
                        val scale = maxDim.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (sourceWidth * scale).roundToInt().coerceAtLeast(1),
                            (sourceHeight * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = true
                }
            } catch (e: ImageDecoder.DecodeException) {
                throw BitmapDecodeFailureException("ImageDecoder failed: ${e.message}", e)
            } catch (e: IOException) {
                throw BitmapDecodeFailureException("ImageDecoder IO error: ${e.message}", e)
            }
            return DecodedPreviewResult(
                bitmap = bitmap,
                effectiveWidth = sourceWidth.coerceAtLeast(bitmap.width),
                effectiveHeight = sourceHeight.coerceAtLeast(bitmap.height)
            )
        }
        throw UnsupportedImageFormatException("Selected file is not a supported image format.")
    }

    private fun decodeFromUriBounded(uri: Uri, maxDim: Int): Bitmap? {
        val workspaceDir = storageManager.getApkWorkspaceDir()
        val tempFile = File(workspaceDir, TEMP_SELECTED_IMAGE_FILENAME)
        copyUriToTempFile(uri, tempFile)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return decodeWithImageDecoderFallback(tempFile, null, maxDim).bitmap
        }
        return decodeAndNormalizeBitmapFromFile(
            sourceFile = tempFile,
            rawWidth = bounds.outWidth,
            rawHeight = bounds.outHeight,
            maxDim = maxDim
        ).bitmap
    }

    private fun readExifRotationDegreesFromFile(file: File): Int {
        return runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }

    private fun logInternalDiagnostic(message: String, throwable: Throwable) {
        runCatching {
            Log.e(TAG, message, throwable)
        }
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
            IconShapeOption.ROUNDED_SQUARE,
            IconShapeOption.ADAPTIVE_SAFE -> Path().apply {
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

    /**
     * Lightweight 3x3 unsharp-mask convolution kernel for local sharpness adjustment.
     */
    private fun applySharpnessFilter(source: Bitmap, amount: Float): Bitmap {
        val clamped = amount.coerceIn(0f, 1f)
        if (clamped <= 0.02f || source.width < 3 || source.height < 3) return source

        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        val strength = clamped * 0.85f
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = src[idx]
                val a = Color.alpha(c)
                if (a == 0) continue

                val up = src[idx - w]
                val down = src[idx + w]
                val left = src[idx - 1]
                val right = src[idx + 1]

                val blurR = (Color.red(up) + Color.red(down) + Color.red(left) + Color.red(right)) * 0.25f
                val blurG = (Color.green(up) + Color.green(down) + Color.green(left) + Color.green(right)) * 0.25f
                val blurB = (Color.blue(up) + Color.blue(down) + Color.blue(left) + Color.blue(right)) * 0.25f

                val outR = (Color.red(c) + (Color.red(c) - blurR) * strength).roundToInt().coerceIn(0, 255)
                val outG = (Color.green(c) + (Color.green(c) - blurG) * strength).roundToInt().coerceIn(0, 255)
                val outB = (Color.blue(c) + (Color.blue(c) - blurB) * strength).roundToInt().coerceIn(0, 255)
                dst[idx] = Color.argb(a, outR, outG, outB)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    internal class UriAccessFailureException(
        message: String,
        cause: Throwable? = null
    ) : IOException(message, cause)

    internal class UnsupportedImageFormatException(
        message: String,
        cause: Throwable? = null
    ) : IllegalArgumentException(message, cause)

    internal class BitmapDecodeFailureException(
        message: String,
        cause: Throwable? = null
    ) : IllegalStateException(message, cause)

    companion object {
        private const val TAG = "ImageIconManager"
        const val USER_ERROR_UNABLE_TO_OPEN_IMAGE = "Unable to open selected image."
        const val EDITOR_MAX_DIMENSION_PX = 1024
        const val FINAL_ICON_SIZE_PX = 512
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 4.0f

        private const val STREAM_BUFFER_SIZE = 65_536
        private const val TEMP_SELECTED_IMAGE_FILENAME = "selected_image_source.tmp"
        private const val PROCESSED_ICON_FILENAME = "processed_icon_512.png"

        fun classifyFailureReason(throwable: Throwable): String {
            return when (throwable) {
                is FileNotFoundException -> "FileNotFoundException"
                is SecurityException -> "SecurityException"
                is UriAccessFailureException -> "URI access failure"
                is UnsupportedImageFormatException -> "Unsupported image format"
                is BitmapDecodeFailureException -> "Bitmap decode failure"
                is IOException -> "IOException"
                else -> throwable::class.java.simpleName
            }
        }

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

        fun effectiveSafeAreaPadding(options: PhotoEditOptions): Float {
            return when {
                options.safeAreaPaddingFraction > 0.001f -> options.safeAreaPaddingFraction.coerceIn(0f, 0.24f)
                options.shapeOption == IconShapeOption.ADAPTIVE_SAFE -> 0.14f
                else -> 0f
            }
        }

        fun parseColorSafe(hex: String, fallback: Int): Int {
            return runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
        }

        fun buildAdjustmentColorMatrix(options: PhotoEditOptions): ColorMatrix {
            val saturationMatrix = ColorMatrix().apply {
                setSaturation(options.saturation.coerceIn(0f, 2f))
            }
            val contrast = options.contrast.coerceIn(0.5f, 1.8f)
            val brightnessShift = options.brightness.coerceIn(-0.5f, 0.5f) * 255f
            val translate = (-0.5f * contrast + 0.5f) * 255f + brightnessShift
            val contrastBrightnessMatrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            saturationMatrix.postConcat(contrastBrightnessMatrix)
            return saturationMatrix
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
            val safePad = if (options.backgroundOption == IconBackgroundOption.ORIGINAL ||
                options.backgroundOption == IconBackgroundOption.TRANSPARENT
            ) {
                0f
            } else {
                effectiveSafeAreaPadding(options)
            }
            val safeScale = (1f - 2f * safePad).coerceIn(0.50f, 1.0f)
            val totalScale = baseScale * clampZoom(options.zoomFactor) * safeScale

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

        /**
         * Creates a soft blurred or simplified pastel backdrop bitmap from the user's photo
         * without requiring RenderScript (compatible cleanly down to API 24).
         */
        fun createBackdropBitmap(
            source: Bitmap,
            targetSizePx: Int,
            blurIntensity: Float,
            simplified: Boolean
        ): Bitmap {
            val workSize = if (simplified) 48 else 72
            val tiny = Bitmap.createBitmap(workSize, workSize, Bitmap.Config.ARGB_8888)
            val tinyCanvas = Canvas(tiny)
            val scale = max(
                workSize.toFloat() / max(source.width, 1).toFloat(),
                workSize.toFloat() / max(source.height, 1).toFloat()
            )
            val drawMatrix = Matrix().apply {
                postTranslate(-source.width / 2f, -source.height / 2f)
                postScale(scale, scale)
                postTranslate(workSize / 2f, workSize / 2f)
            }
            tinyCanvas.drawColor(Color.parseColor("#E9EEF6"))
            tinyCanvas.drawBitmap(source, drawMatrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

            val radius = if (simplified) {
                9
            } else {
                (3 + (blurIntensity.coerceIn(0f, 1f) * 8f)).roundToInt().coerceIn(2, 12)
            }
            val blurredTiny = fastBoxBlur(tiny, radius)
            if (blurredTiny !== tiny && !tiny.isRecycled) tiny.recycle()

            val finalBg = Bitmap.createScaledBitmap(blurredTiny, targetSizePx, targetSizePx, true)
            if (!blurredTiny.isRecycled) blurredTiny.recycle()

            // Subtle wash overlay so foreground subject stays crisp & readable over blurred/simplified backdrop
            val washCanvas = Canvas(finalBg)
            val overlayAlpha = if (simplified) 82 else (30 + (blurIntensity.coerceIn(0f, 1f) * 32f)).roundToInt()
            washCanvas.drawColor(Color.argb(overlayAlpha, 245, 248, 252))
            return finalBg
        }

        private fun fastBoxBlur(source: Bitmap, radius: Int): Bitmap {
            val w = source.width
            val h = source.height
            if (w <= 2 || h <= 2 || radius <= 0) return source

            val src = IntArray(w * h)
            val temp = IntArray(w * h)
            val dst = IntArray(w * h)
            source.getPixels(src, 0, w, 0, 0, w, h)

            val div = radius * 2 + 1

            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    for (k in -radius..radius) {
                        val sx = (x + k).coerceIn(0, w - 1)
                        val c = src[row + sx]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                    }
                    temp[row + x] = (0xFF shl 24) or
                        ((rSum / div) shl 16) or
                        ((gSum / div) shl 8) or
                        (bSum / div)
                }
            }

            // Vertical pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    for (k in -radius..radius) {
                        val sy = (y + k).coerceIn(0, h - 1)
                        val c = temp[sy * w + x]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                    }
                    dst[row + x] = (0xFF shl 24) or
                        ((rSum / div) shl 16) or
                        ((gSum / div) shl 8) or
                        (bSum / div)
                }
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(dst, 0, w, 0, 0, w, h)
            return out
        }
    }
}
