package com.example

import com.example.data.icon.ImageIconManagerImpl
import com.example.ui.components.formatColorIntToHex
import com.example.ui.components.isLightColor
import com.example.ui.components.normalizeHexColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class ImageIconManagerMathTest {

    @Test
    fun `calculateInSampleSize downsamples large photos cleanly`() {
        assertEquals(1, ImageIconManagerImpl.calculateInSampleSize(800, 600, 1024, 1024))
        assertEquals(2, ImageIconManagerImpl.calculateInSampleSize(4000, 3000, 1024, 1024))
        assertEquals(8, ImageIconManagerImpl.calculateInSampleSize(8192, 8192, 1024, 1024))
    }

    @Test
    fun `clampZoom prevents extreme unusable zoom levels`() {
        assertEquals(ImageIconManagerImpl.MIN_ZOOM, ImageIconManagerImpl.clampZoom(0.05f), 0.001f)
        assertEquals(ImageIconManagerImpl.MAX_ZOOM, ImageIconManagerImpl.clampZoom(12.0f), 0.001f)
        assertEquals(1.75f, ImageIconManagerImpl.clampZoom(1.75f), 0.001f)
    }

    @Test
    fun `normalizeRotation wraps negative and large angles cleanly`() {
        assertEquals(270, ImageIconManagerImpl.normalizeRotation(-90))
        assertEquals(0, ImageIconManagerImpl.normalizeRotation(360))
        assertEquals(90, ImageIconManagerImpl.normalizeRotation(450))
    }

    @Test
    fun `normalizeHexColor accepts valid hex codes and rejects invalid inputs`() {
        assertEquals("#1D5CE5", normalizeHexColor("#1d5ce5"))
        assertEquals("#FF00AA", normalizeHexColor("  ff00aa "))
        assertNull(normalizeHexColor("#12345"))
        assertNull(normalizeHexColor("#GGGGGG"))
        assertNull(normalizeHexColor(""))
    }

    @Test
    fun `formatColorIntToHex and isLightColor return expected values`() {
        assertEquals("#1D5CE5", formatColorIntToHex(0xFF1D5CE5.toInt()))
        assertEquals("#FFFFFF", formatColorIntToHex(0xFFFFFFFF.toInt()))
        assertTrue(isLightColor(0xFFFFFFFF.toInt()))
        assertFalse(isLightColor(0xFF1D5CE5.toInt()))
    }

    @Test
    fun `classifyFailureReason distinguishes content URI, permission, format, and decode errors`() {
        assertEquals("FileNotFoundException", ImageIconManagerImpl.classifyFailureReason(FileNotFoundException("missing")))
        assertEquals("SecurityException", ImageIconManagerImpl.classifyFailureReason(SecurityException("denied")))
        assertEquals("IOException", ImageIconManagerImpl.classifyFailureReason(IOException("io")))
        assertEquals(
            "URI access failure",
            ImageIconManagerImpl.classifyFailureReason(ImageIconManagerImpl.UriAccessFailureException("bad uri"))
        )
        assertEquals(
            "Unsupported image format",
            ImageIconManagerImpl.classifyFailureReason(ImageIconManagerImpl.UnsupportedImageFormatException("bad mime"))
        )
        assertEquals(
            "Bitmap decode failure",
            ImageIconManagerImpl.classifyFailureReason(ImageIconManagerImpl.BitmapDecodeFailureException("decode null"))
        )
    }
}
