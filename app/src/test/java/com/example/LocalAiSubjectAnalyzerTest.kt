package com.example

import com.example.data.icon.ImageIconManagerImpl
import com.example.data.icon.LocalAiSubjectAnalyzer
import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkSuitabilityStatus
import com.example.domain.model.DetectedSubjectType
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconCreationMode
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiSubjectAnalyzerTest {

    private fun buildApkMetadata(isAdaptive: Boolean) = ApkMetadata(
        uriString = "content://test/app.apk",
        fileName = "app.apk",
        apkSizeBytes = 1024L,
        formattedSize = "1 KB",
        appName = "Sample App",
        packageName = "com.example.sample",
        isAdaptiveIcon = isAdaptive,
        isAnalyzed = true,
        suitability = if (isAdaptive) ApkSuitabilityStatus.SUITABLE_ADAPTIVE else ApkSuitabilityStatus.SUITABLE
    )

    @Test
    fun `detects off-center subject and shifts crop offset toward subject`() {
        val w = 80
        val h = 40
        val bg = 0xFFF4F6FA.toInt()
        val fg = 0xFF1D5CE5.toInt()
        val pixels = IntArray(w * h) { bg }

        // Place bright blue square subject on the right side (x in 56..72, y in 12..28)
        for (y in 12..28) {
            for (x in 56..72) {
                pixels[y * w + x] = fg
            }
        }

        val region = LocalAiSubjectAnalyzer.analyzePixelGrid(pixels, w, h)
        assertTrue("Expected subject centerX > 0.65, was ${region.centerXFraction}", region.centerXFraction > 0.65f)
        assertFalse(region.hasTransparentEdge)

        val options = LocalAiSubjectAnalyzer.computeCompositionStrategy(
            imageWidth = 1600,
            imageHeight = 800,
            subject = region,
            apkMetadata = buildApkMetadata(isAdaptive = false),
            variantIndex = 0
        )

        // Subject on the right (x > 0.5) must produce negative offsetXFraction to bring subject to center
        assertTrue("Expected negative offsetX to center right-side subject, was ${options.offsetXFraction}", options.offsetXFraction < -0.1f)
        assertEquals(IconCreationMode.AUTOMATIC_AI, options.creationMode)
    }

    @Test
    fun `transparent PNG emblem triggers logo type and gradient safe composition`() {
        val w = 60
        val h = 60
        val pixels = IntArray(w * h) { 0x00000000 } // transparent border
        val logoColor = 0xFFE11D48.toInt()
        for (y in 18..42) {
            for (x in 18..42) {
                pixels[y * w + x] = logoColor
            }
        }

        val region = LocalAiSubjectAnalyzer.analyzePixelGrid(pixels, w, h)
        assertTrue(region.hasTransparentEdge)
        assertEquals(DetectedSubjectType.LOGO_OR_EMBLEM, region.subjectType)

        val options = LocalAiSubjectAnalyzer.computeCompositionStrategy(
            imageWidth = 512,
            imageHeight = 512,
            subject = region,
            apkMetadata = buildApkMetadata(isAdaptive = true),
            variantIndex = 0
        )

        assertEquals(IconShapeOption.ADAPTIVE_SAFE, options.shapeOption)
        assertEquals(IconBackgroundOption.GRADIENT, options.backgroundOption)
        assertTrue(options.safeAreaPaddingFraction >= 0.10f)
    }

    @Test
    fun `face detection metadata overrides saliency with high confidence portrait`() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { 0xFFCBD5E1.toInt() }

        val region = LocalAiSubjectAnalyzer.analyzePixelGrid(
            pixels = pixels,
            width = w,
            height = h,
            detectedFaceCenterX = 0.25f,
            detectedFaceCenterY = 0.30f,
            detectedFaceSpan = 0.20f
        )

        assertEquals(DetectedSubjectType.FACE_OR_PERSON, region.subjectType)
        assertEquals(0.25f, region.centerXFraction, 0.001f)
        assertEquals(0.30f, region.centerYFraction, 0.001f)
        assertTrue(region.confidence >= 0.9f)
    }

    @Test
    fun `try again cycles through distinct valid compositions`() {
        val w = 60
        val h = 60
        val pixels = IntArray(w * h) { 0x00000000 }
        for (y in 15..45) {
            for (x in 15..45) {
                pixels[y * w + x] = 0xFF0D7A6F.toInt()
            }
        }
        val subject = LocalAiSubjectAnalyzer.analyzePixelGrid(pixels, w, h)
        val apk = buildApkMetadata(isAdaptive = false)

        val v0 = LocalAiSubjectAnalyzer.computeCompositionStrategy(512, 512, subject, apk, variantIndex = 0)
        val v1 = LocalAiSubjectAnalyzer.computeCompositionStrategy(512, 512, subject, apk, variantIndex = 1)
        val v2 = LocalAiSubjectAnalyzer.computeCompositionStrategy(512, 512, subject, apk, variantIndex = 2)
        val v3 = LocalAiSubjectAnalyzer.computeCompositionStrategy(512, 512, subject, apk, variantIndex = 3)

        val distinctCombinations = setOf(
            v0.backgroundOption to v0.shapeOption,
            v1.backgroundOption to v1.shapeOption,
            v2.backgroundOption to v2.shapeOption,
            v3.backgroundOption to v3.shapeOption
        )
        assertTrue("Expected distinct variants on TRY AGAIN", distinctCombinations.size >= 3)
        assertNotEquals(v0.backgroundOption, v1.backgroundOption)
    }

    @Test
    fun `flat uniform image falls back safely to centered default`() {
        val pixels = IntArray(40 * 40) { 0xFF8899AA.toInt() }
        val region = LocalAiSubjectAnalyzer.analyzePixelGrid(pixels, 40, 40)

        assertEquals(0.5f, region.centerXFraction, 0.01f)
        assertEquals(0.5f, region.centerYFraction, 0.01f)
        assertTrue(region.confidence <= 0.35f)
    }

    @Test
    fun `effectiveSafeAreaPadding uses adaptive safe default and explicit override`() {
        assertEquals(0.14f, ImageIconManagerImpl.effectiveSafeAreaPadding(PhotoEditOptions(shapeOption = IconShapeOption.ADAPTIVE_SAFE)), 0.001f)
        assertEquals(0f, ImageIconManagerImpl.effectiveSafeAreaPadding(PhotoEditOptions(shapeOption = IconShapeOption.ROUNDED_SQUARE)), 0.001f)
        assertEquals(0.18f, ImageIconManagerImpl.effectiveSafeAreaPadding(PhotoEditOptions(safeAreaPaddingFraction = 0.18f)), 0.001f)
    }
}
