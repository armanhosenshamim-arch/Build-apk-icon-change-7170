package com.example.data.icon

import android.graphics.Bitmap
import android.graphics.Color
import android.media.FaceDetector
import com.example.domain.model.AiSubjectRegion
import com.example.domain.model.ApkMetadata
import com.example.domain.model.DetectedSubjectType
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconCreationMode
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 100% offline, on-device Subject Analyzer & Smart Icon Composer.
 * Combines Android SDK FaceDetector with deterministic computer-vision saliency,
 * edge-energy, transparency, and color-harmony analysis to center important subjects,
 * preserve adaptive safe areas, and generate clean launcher icon compositions.
 */
object LocalAiSubjectAnalyzer {

    private const val ANALYSIS_MAX_DIM = 160
    private const val FACE_DETECTOR_MAX_DIM = 320

    fun analyzeBitmap(bitmap: Bitmap): AiSubjectRegion {
        val faceHit = detectPrimaryFace(bitmap)
        val scaled = scaleForAnalysis(bitmap, ANALYSIS_MAX_DIM)
        val shouldRecycleScaled = scaled !== bitmap

        return try {
            val w = scaled.width.coerceAtLeast(1)
            val h = scaled.height.coerceAtLeast(1)
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            analyzePixelGrid(
                pixels = pixels,
                width = w,
                height = h,
                detectedFaceCenterX = faceHit?.first,
                detectedFaceCenterY = faceHit?.second,
                detectedFaceSpan = faceHit?.third
            )
        } finally {
            if (shouldRecycleScaled && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Runs Android's built-in local FaceDetector on an even-width RGB_565 downscaled bitmap.
     * Returns (centerXFraction, centerYFraction, eyeSpanFraction) if a confident face is found.
     */
    @Suppress("DEPRECATION")
    private fun detectPrimaryFace(source: Bitmap): Triple<Float, Float, Float>? {
        return runCatching {
            val maxSide = max(source.width, source.height).coerceAtLeast(1)
            val scale = min(1f, FACE_DETECTOR_MAX_DIM.toFloat() / maxSide.toFloat())
            var targetW = (source.width * scale).roundToInt().coerceAtLeast(16)
            if (targetW % 2 != 0) targetW += 1 // FaceDetector requires even bitmap width
            val targetH = (source.height * scale).roundToInt().coerceAtLeast(16)

            val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            val rgb565 = scaled.copy(Bitmap.Config.RGB_565, false)
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
            if (rgb565 == null) return@runCatching null

            try {
                val faces = arrayOfNulls<FaceDetector.Face>(3)
                val detector = FaceDetector(rgb565.width, rgb565.height, faces.size)
                val count = detector.findFaces(rgb565, faces)
                if (count <= 0) return@runCatching null

                val bestFace = faces.take(count)
                    .filterNotNull()
                    .maxByOrNull { it.confidence() * it.eyesDistance() }
                    ?: return@runCatching null

                if (bestFace.confidence() < 0.35f) return@runCatching null

                val midpoint = android.graphics.PointF()
                bestFace.getMidPoint(midpoint)
                val cx = (midpoint.x / rgb565.width.toFloat()).coerceIn(0.08f, 0.92f)
                // Shift slightly downward from eye line so chin & shoulders stay balanced with forehead
                val eyeSpanNorm = (bestFace.eyesDistance() / min(rgb565.width, rgb565.height).toFloat())
                    .coerceIn(0.06f, 0.75f)
                val cy = (midpoint.y / rgb565.height.toFloat() + eyeSpanNorm * 0.14f).coerceIn(0.10f, 0.90f)
                Triple(cx, cy, eyeSpanNorm)
            } finally {
                if (!rgb565.isRecycled) rgb565.recycle()
            }
        }.getOrNull()
    }

    /**
     * Pure-Kotlin pixel grid analyzer (unit-testable on JVM without Android graphics).
     */
    fun analyzePixelGrid(
        pixels: IntArray,
        width: Int,
        height: Int,
        detectedFaceCenterX: Float? = null,
        detectedFaceCenterY: Float? = null,
        detectedFaceSpan: Float? = null
    ): AiSubjectRegion {
        if (width <= 2 || height <= 2 || pixels.size < width * height) {
            return defaultFallbackRegion()
        }

        // 1. Inspect edges for transparency & backdrop variance
        val borderSamples = ArrayList<Int>(width * 2 + height * 2)
        var transparentBorderCount = 0
        var transparentTotalCount = 0

        for (x in 0 until width) {
            borderSamples.add(pixels[x])
            borderSamples.add(pixels[(height - 1) * width + x])
        }
        for (y in 1 until height - 1) {
            borderSamples.add(pixels[y * width])
            borderSamples.add(pixels[y * width + (width - 1)])
        }

        for (c in borderSamples) {
            if (((c ushr 24) and 0xFF) < 220) {
                transparentBorderCount++
            }
        }
        for (i in pixels.indices step 3) {
            if (((pixels[i] ushr 24) and 0xFF) < 220) {
                transparentTotalCount++
            }
        }

        val hasTransparentEdge = transparentBorderCount > borderSamples.size * 0.25f ||
            transparentTotalCount > (pixels.size / 3) * 0.12f

        var borderR = 0.0
        var borderG = 0.0
        var borderB = 0.0
        var opaqueBorderCount = 0
        for (c in borderSamples) {
            val a = (c ushr 24) and 0xFF
            if (a >= 128) {
                borderR += (c ushr 16) and 0xFF
                borderG += (c ushr 8) and 0xFF
                borderB += c and 0xFF
                opaqueBorderCount++
            }
        }
        val bgR = if (opaqueBorderCount > 0) borderR / opaqueBorderCount else 240.0
        val bgG = if (opaqueBorderCount > 0) borderG / opaqueBorderCount else 242.0
        val bgB = if (opaqueBorderCount > 0) borderB / opaqueBorderCount else 246.0

        var borderVarianceSum = 0.0
        if (opaqueBorderCount > 0) {
            for (c in borderSamples) {
                val a = (c ushr 24) and 0xFF
                if (a >= 128) {
                    val dr = ((c ushr 16) and 0xFF) - bgR
                    val dg = ((c ushr 8) and 0xFF) - bgG
                    val db = (c and 0xFF) - bgB
                    borderVarianceSum += sqrt(dr * dr + dg * dg + db * db)
                }
            }
        }
        val avgBorderDelta = if (opaqueBorderCount > 0) borderVarianceSum / opaqueBorderCount else 0.0
        val backgroundComplexity = (avgBorderDelta / 75.0).toFloat().coerceIn(0f, 1f)

        // 2. Compute per-pixel foreground saliency (edge gradient + contrast from border + alpha)
        val saliency = FloatArray(width * height)
        var totalWeight = 0.0
        var weightedX = 0.0
        var weightedY = 0.0

        // Track hue/color histogram buckets inside foreground for harmonious palette extraction
        val colorAccumCount = IntArray(8)
        val colorAccumR = LongArray(8)
        val colorAccumG = LongArray(8)
        val colorAccumB = LongArray(8)

        for (y in 1 until height - 1) {
            val rowOffset = y * width
            for (x in 1 until width - 1) {
                val idx = rowOffset + x
                val c = pixels[idx]
                val a = (c ushr 24) and 0xFF
                if (a < 32) {
                    saliency[idx] = 0f
                    continue
                }

                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF

                val cRight = pixels[idx + 1]
                val cDown = pixels[idx + width]
                val grad = (
                    abs(r - ((cRight ushr 16) and 0xFF)) +
                        abs(g - ((cRight ushr 8) and 0xFF)) +
                        abs(b - (cRight and 0xFF)) +
                        abs(r - ((cDown ushr 16) and 0xFF)) +
                        abs(g - ((cDown ushr 8) and 0xFF)) +
                        abs(b - (cDown and 0xFF))
                    ) / 6f

                val bgDist = if (hasTransparentEdge) {
                    (a / 255f) * 90f
                } else {
                    sqrt(
                        (r - bgR) * (r - bgR) +
                            (g - bgG) * (g - bgG) +
                            (b - bgB) * (b - bgB)
                    ).toFloat()
                }

                // Mild center-prior (subtle bias so identical borders don't pull weight to corners)
                val nx = x.toFloat() / width.toFloat()
                val ny = y.toFloat() / height.toFloat()
                val distFromCenter = sqrt((nx - 0.5f) * (nx - 0.5f) + (ny - 0.5f) * (ny - 0.5f))
                val centerBias = (1.0f - distFromCenter * 0.45f).coerceAtLeast(0.55f)

                val rawSaliency = (grad * 1.15f + bgDist * 0.85f) * centerBias
                val thresholded = if (rawSaliency > 16f) rawSaliency - 12f else 0f
                saliency[idx] = thresholded

                if (thresholded > 0f) {
                    totalWeight += thresholded
                    weightedX += thresholded * nx
                    weightedY += thresholded * ny

                    // Quantize foreground hue/luminance bucket into 8 bins
                    val bucket = ((if (r > 128) 4 else 0) or (if (g > 128) 2 else 0) or (if (b > 128) 1 else 0))
                    colorAccumCount[bucket]++
                    colorAccumR[bucket] += r.toLong()
                    colorAccumG[bucket] += g.toLong()
                    colorAccumB[bucket] += b.toLong()
                }
            }
        }

        // 3. Determine bounding box of top saliency pixels
        val (centerX, centerY, spanW, spanH, saliencyConfidence) = if (totalWeight > 50.0) {
            val cx = (weightedX / totalWeight).toFloat().coerceIn(0.12f, 0.88f)
            val cy = (weightedY / totalWeight).toFloat().coerceIn(0.12f, 0.88f)

            val avgSal = (totalWeight / (width * height)).toFloat()
            val cutoff = max(8f, avgSal * 0.75f)
            var minX = width
            var maxX = 0
            var minY = height
            var maxY = 0
            var hits = 0
            for (y in 1 until height - 1) {
                val rowOffset = y * width
                for (x in 1 until width - 1) {
                    if (saliency[rowOffset + x] >= cutoff) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                        hits++
                    }
                }
            }
            val bw = if (hits > 4) ((maxX - minX + 1).toFloat() / width.toFloat()).coerceIn(0.18f, 0.96f) else 0.58f
            val bh = if (hits > 4) ((maxY - minY + 1).toFloat() / height.toFloat()).coerceIn(0.18f, 0.96f) else 0.58f
            val conf = (hits.toFloat() / (width * height * 0.25f)).coerceIn(0.35f, 0.92f)
            SaliencyTuple(cx, cy, bw, bh, conf)
        } else {
            SaliencyTuple(0.5f, 0.5f, 0.65f, 0.65f, 0.25f)
        }

        // 4. Fuse FaceDetector result if available (higher priority on human faces)
        val finalCenterX: Float
        val finalCenterY: Float
        val finalWidthFraction: Float
        val finalHeightFraction: Float
        val finalConfidence: Float
        val subjectType: DetectedSubjectType

        if (detectedFaceCenterX != null && detectedFaceCenterY != null) {
            finalCenterX = detectedFaceCenterX
            finalCenterY = detectedFaceCenterY
            val eyeSpan = (detectedFaceSpan ?: 0.22f)
            finalWidthFraction = (eyeSpan * 2.7f).coerceIn(0.28f, 0.85f)
            finalHeightFraction = (eyeSpan * 3.1f).coerceIn(0.30f, 0.88f)
            finalConfidence = 0.95f
            subjectType = DetectedSubjectType.FACE_OR_PERSON
        } else {
            finalCenterX = centerX
            finalCenterY = centerY
            finalWidthFraction = spanW
            finalHeightFraction = spanH
            finalConfidence = saliencyConfidence
            subjectType = when {
                hasTransparentEdge || backgroundComplexity < 0.16f -> DetectedSubjectType.LOGO_OR_EMBLEM
                max(spanW, spanH) < 0.72f && saliencyConfidence >= 0.45f -> DetectedSubjectType.OBJECT_OR_PRODUCT
                else -> DetectedSubjectType.GENERAL_SCENE
            }
        }

        val (primaryHex, secondaryHex) = pickHarmoniousPaletteHex(
            colorAccumCount = colorAccumCount,
            colorAccumR = colorAccumR,
            colorAccumG = colorAccumG,
            colorAccumB = colorAccumB,
            fallbackR = bgR.roundToInt(),
            fallbackG = bgG.roundToInt(),
            fallbackB = bgB.roundToInt()
        )

        return AiSubjectRegion(
            centerXFraction = finalCenterX,
            centerYFraction = finalCenterY,
            widthFraction = finalWidthFraction,
            heightFraction = finalHeightFraction,
            confidence = finalConfidence,
            subjectType = subjectType,
            hasTransparentEdge = hasTransparentEdge,
            backgroundComplexity = backgroundComplexity,
            dominantPrimaryHex = primaryHex,
            dominantSecondaryHex = secondaryHex
        )
    }

    /**
     * Pure-Kotlin composition strategist: computes smart crop, zoom, offset,
     * icon-safe framing, and background treatment based on subject & APK structure.
     * Calling with variantIndex = 0, 1, 2, 3 gives distinct valid compositions for "TRY AGAIN".
     */
    fun computeCompositionStrategy(
        imageWidth: Int,
        imageHeight: Int,
        subject: AiSubjectRegion,
        apkMetadata: ApkMetadata?,
        variantIndex: Int = 0
    ): PhotoEditOptions {
        val safeW = max(imageWidth, 1).toFloat()
        val safeH = max(imageHeight, 1).toFloat()
        val isAdaptiveApk = apkMetadata?.isAdaptiveIcon == true
        val normalizedVariant = ((variantIndex % 4) + 4) % 4

        val subjectLargestSpan = max(subject.widthFraction, subject.heightFraction).coerceIn(0.22f, 0.95f)
        val isLogoOrTransparent = subject.hasTransparentEdge || subject.subjectType == DetectedSubjectType.LOGO_OR_EMBLEM

        // Choose shape & safe-zone framing based on APK metadata and variant
        val shapeOption = when (normalizedVariant) {
            0 -> if (isAdaptiveApk) IconShapeOption.ADAPTIVE_SAFE else IconShapeOption.ROUNDED_SQUARE
            1 -> IconShapeOption.ROUNDED_SQUARE
            2 -> IconShapeOption.ADAPTIVE_SAFE
            else -> IconShapeOption.CIRCLE
        }

        // Choose background treatment suited to subject & background complexity
        val backgroundOption = when (normalizedVariant) {
            0 -> when {
                subject.hasTransparentEdge -> IconBackgroundOption.GRADIENT
                subject.subjectType == DetectedSubjectType.LOGO_OR_EMBLEM -> IconBackgroundOption.CUSTOM
                subject.backgroundComplexity >= 0.42f -> IconBackgroundOption.BLUR
                else -> IconBackgroundOption.ORIGINAL
            }
            1 -> when {
                isLogoOrTransparent -> IconBackgroundOption.CUSTOM
                else -> IconBackgroundOption.GRADIENT
            }
            2 -> when {
                subject.hasTransparentEdge -> IconBackgroundOption.WHITE
                subject.backgroundComplexity >= 0.30f -> IconBackgroundOption.SIMPLIFIED
                else -> IconBackgroundOption.BLUR
            }
            else -> when {
                subject.hasTransparentEdge -> IconBackgroundOption.TRANSPARENT
                else -> IconBackgroundOption.ORIGINAL
            }
        }

        // Safe area inset keeps vital subject clear of launcher corner/circle masks
        val safeAreaPadding = when {
            shapeOption == IconShapeOption.ADAPTIVE_SAFE -> 0.14f
            backgroundOption == IconBackgroundOption.GRADIENT ||
                backgroundOption == IconBackgroundOption.CUSTOM ||
                backgroundOption == IconBackgroundOption.WHITE ||
                backgroundOption == IconBackgroundOption.BLUR ||
                backgroundOption == IconBackgroundOption.SIMPLIFIED -> {
                if (isLogoOrTransparent) 0.12f else 0.06f
            }
            else -> 0f
        }

        // Desired zoom focuses tightly enough on small/off-center subjects without clipping heads or edges
        val baseDesiredZoom = when {
            subject.confidence < 0.32f -> 1.05f
            subject.subjectType == DetectedSubjectType.FACE_OR_PERSON -> {
                val targetFill = if (normalizedVariant == 1) 0.78f else 0.68f
                (targetFill / subjectLargestSpan).coerceIn(1.05f, 1.85f)
            }
            subject.subjectType == DetectedSubjectType.LOGO_OR_EMBLEM -> {
                val targetFill = if (normalizedVariant == 1) 0.84f else 0.74f
                (targetFill / subjectLargestSpan).coerceIn(0.95f, 1.55f)
            }
            else -> {
                val targetFill = if (normalizedVariant == 1) 0.80f else 0.70f
                (targetFill / subjectLargestSpan).coerceIn(1.05f, 1.75f)
            }
        }
        val variantZoomBoost = when (normalizedVariant) {
            1 -> 1.08f
            2 -> 0.96f
            3 -> 1.04f
            else -> 1.0f
        }
        val finalZoom = ImageIconManagerImpl.clampZoom(baseDesiredZoom * variantZoomBoost)

        // Compute normalized offsets to bring detected subject center into icon center
        val innerScaleFactor = (1f - safeAreaPadding * 2f).coerceIn(0.55f, 1.0f)
        val baseScale = max(1f / safeW, 1f / safeH)
        val effectiveScaledW = safeW * baseScale * finalZoom * innerScaleFactor
        val effectiveScaledH = safeH * baseScale * finalZoom * innerScaleFactor

        var offsetX = -((subject.centerXFraction - 0.5f) * effectiveScaledW)
        var offsetY = -((subject.centerYFraction - 0.5f) * effectiveScaledH)

        if (backgroundOption == IconBackgroundOption.ORIGINAL) {
            // Keep source bitmap covering the entire frame when no synthetic background fills gaps
            val maxSlackX = max(0f, (effectiveScaledW - 1f) / 2f)
            val maxSlackY = max(0f, (effectiveScaledH - 1f) / 2f)
            offsetX = offsetX.coerceIn(-maxSlackX, maxSlackX)
            offsetY = offsetY.coerceIn(-maxSlackY, maxSlackY)
        } else {
            offsetX = offsetX.coerceIn(-0.55f, 0.55f)
            offsetY = offsetY.coerceIn(-0.55f, 0.55f)
        }

        // Subtle automatic image polish (non-destructive)
        val contrastPolish = when (normalizedVariant) {
            1 -> 1.10f
            2 -> 1.06f
            else -> 1.05f
        }
        val saturationPolish = when (normalizedVariant) {
            1 -> 1.08f
            2 -> 1.04f
            else -> 1.06f
        }
        val sharpnessPolish = if (subject.subjectType == DetectedSubjectType.LOGO_OR_EMBLEM) 0.18f else 0.12f

        val subjectLabel = when (subject.subjectType) {
            DetectedSubjectType.FACE_OR_PERSON -> "Portrait subject framed"
            DetectedSubjectType.LOGO_OR_EMBLEM -> "Emblem centered"
            DetectedSubjectType.OBJECT_OR_PRODUCT -> "Primary subject focused"
            DetectedSubjectType.GENERAL_SCENE -> "Balanced focal crop"
        }
        val bgLabel = when (backgroundOption) {
            IconBackgroundOption.BLUR -> "soft blur backdrop"
            IconBackgroundOption.GRADIENT -> "harmonious gradient"
            IconBackgroundOption.CUSTOM -> "clean solid backdrop"
            IconBackgroundOption.WHITE -> "crisp white canvas"
            IconBackgroundOption.SIMPLIFIED -> "simplified soft backdrop"
            IconBackgroundOption.TRANSPARENT -> "transparent cutout"
            IconBackgroundOption.ORIGINAL -> "natural photo frame"
        }
        val safeLabel = if (shapeOption == IconShapeOption.ADAPTIVE_SAFE) "adaptive safe zone" else "icon-safe framing"
        val strategySummary = "$subjectLabel • $safeLabel • $bgLabel"

        return PhotoEditOptions(
            cropEnabled = true,
            resizeTargetPx = ImageIconManagerImpl.FINAL_ICON_SIZE_PX,
            rotationDegrees = 0,
            zoomFactor = finalZoom,
            offsetXFraction = offsetX,
            offsetYFraction = offsetY,
            backgroundOption = backgroundOption,
            customBackgroundHex = subject.dominantPrimaryHex,
            gradientStartHex = subject.dominantPrimaryHex,
            gradientEndHex = subject.dominantSecondaryHex,
            blurIntensity = 0.62f,
            brightness = 0.02f,
            contrast = contrastPolish,
            saturation = saturationPolish,
            sharpness = sharpnessPolish,
            safeAreaPaddingFraction = safeAreaPadding,
            shapeOption = shapeOption,
            creationMode = IconCreationMode.AUTOMATIC_AI,
            aiStrategySummary = strategySummary
        )
    }

    private fun pickHarmoniousPaletteHex(
        colorAccumCount: IntArray,
        colorAccumR: LongArray,
        colorAccumG: LongArray,
        colorAccumB: LongArray,
        fallbackR: Int,
        fallbackG: Int,
        fallbackB: Int
    ): Pair<String, String> {
        val rankedBuckets = colorAccumCount.indices
            .filter { colorAccumCount[it] > 0 }
            .sortedByDescending { colorAccumCount[it] }

        if (rankedBuckets.isEmpty()) {
            val baseHsv = FloatArray(3)
            RGBToHSVCompat(fallbackR, fallbackG, fallbackB, baseHsv)
            val pHex = "#1D5CE5"
            val sHex = "#0D7A6F"
            return pHex to sHex
        }

        val top = rankedBuckets.first()
        val avgR = (colorAccumR[top] / colorAccumCount[top]).toInt().coerceIn(0, 255)
        val avgG = (colorAccumG[top] / colorAccumCount[top]).toInt().coerceIn(0, 255)
        val avgB = (colorAccumB[top] / colorAccumCount[top]).toInt().coerceIn(0, 255)

        val hsv = FloatArray(3)
        RGBToHSVCompat(avgR, avgG, avgB, hsv)
        // Produce refined, launcher-friendly muted-vibrant tones rather than harsh neon or mud
        val primaryHsv = floatArrayOf(
            hsv[0],
            hsv[1].coerceIn(0.32f, 0.72f),
            hsv[2].coerceIn(0.34f, 0.78f)
        )
        val secondaryHsv = floatArrayOf(
            (hsv[0] + 38f) % 360f,
            (primaryHsv[1] * 0.9f).coerceIn(0.28f, 0.70f),
            (primaryHsv[2] * 0.82f).coerceIn(0.24f, 0.68f)
        )

        val primaryColor = hsvToRgbInt(primaryHsv[0], primaryHsv[1], primaryHsv[2])
        val secondaryColor = hsvToRgbInt(secondaryHsv[0], secondaryHsv[1], secondaryHsv[2])
        return formatRgbHex(primaryColor) to formatRgbHex(secondaryColor)
    }

    private fun scaleForAnalysis(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun defaultFallbackRegion(): AiSubjectRegion {
        return AiSubjectRegion(
            centerXFraction = 0.5f,
            centerYFraction = 0.5f,
            widthFraction = 0.65f,
            heightFraction = 0.65f,
            confidence = 0.3f,
            subjectType = DetectedSubjectType.GENERAL_SCENE,
            hasTransparentEdge = false,
            backgroundComplexity = 0.4f,
            dominantPrimaryHex = "#1D5CE5",
            dominantSecondaryHex = "#0D7A6F"
        )
    }

    /** Pure-Kotlin RGB -> HSV so unit tests run cleanly without Android Color framework mocks. */
    private fun RGBToHSVCompat(r: Int, g: Int, b: Int, outHsv: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC

        val hue = when {
            delta < 1e-5f -> 210f
            maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
            maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (maxC <= 1e-5f) 0f else delta / maxC
        outHsv[0] = hue
        outHsv[1] = sat
        outHsv[2] = maxC
    }

    private fun hsvToRgbInt(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (rp, gp, bp) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rp + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gp + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bp + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun formatRgbHex(rgb: Int): String {
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private data class SaliencyTuple(
        val cx: Float,
        val cy: Float,
        val bw: Float,
        val bh: Float,
        val confidence: Float
    )
}
