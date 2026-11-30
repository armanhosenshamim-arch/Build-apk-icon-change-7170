package com.example

import com.example.data.analyzer.ApkAnalyzerImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkAnalyzerValidationTest {

    @Test
    fun `hasApkExtension accepts only apk files`() {
        assertTrue(ApkAnalyzerImpl.hasApkExtension("myapp.apk"))
        assertTrue(ApkAnalyzerImpl.hasApkExtension("MyApp-release.APK"))
        assertFalse(ApkAnalyzerImpl.hasApkExtension("bundle.aab"))
        assertFalse(ApkAnalyzerImpl.hasApkExtension("archive.zip"))
        assertFalse(ApkAnalyzerImpl.hasApkExtension("image.png"))
    }

    @Test
    fun `isZipMagicHeader validates PK local header`() {
        assertTrue(ApkAnalyzerImpl.isZipMagicHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(ApkAnalyzerImpl.isZipMagicHeader(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertFalse(ApkAnalyzerImpl.isZipMagicHeader(byteArrayOf(0x50, 0x4B)))
    }

    @Test
    fun `formatByteSize formats bytes, KB, and MB cleanly`() {
        assertEquals("Not available", ApkAnalyzerImpl.formatByteSize(0L))
        assertEquals("512 B", ApkAnalyzerImpl.formatByteSize(512L))
        assertEquals("2.0 KB", ApkAnalyzerImpl.formatByteSize(2048L))
        assertEquals("1.5 MB", ApkAnalyzerImpl.formatByteSize(1_572_864L))
    }
}
