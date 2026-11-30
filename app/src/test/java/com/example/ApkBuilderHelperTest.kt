package com.example

import com.example.data.apk.ArscResourceParser
import com.example.data.apk.AxmlManifestParser
import com.example.data.apk.IconFileFormat
import com.example.data.apk.IconTargetRole
import com.example.data.apk.LauncherIconInspector
import com.example.data.builder.ApkBuilderImpl
import com.example.data.storage.StorageManagerImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ApkBuilderHelperTest {

    @Test
    fun `sanitizeFileSegment replaces unsafe chars and collapses underscores`() {
        assertEquals("My_Cool_App", StorageManagerImpl.sanitizeFileSegment("  My Cool! App  "))
        assertEquals("", StorageManagerImpl.sanitizeFileSegment("///"))
        assertEquals(48, StorageManagerImpl.sanitizeFileSegment("A".repeat(80)).length)
    }

    @Test
    fun `allocateUniqueFileInDir avoids overwriting existing custom icon APKs`() {
        val tempDir = Files.createTempDirectory("apk_unique_output_test").toFile()
        try {
            val first = StorageManagerImpl.allocateUniqueFileInDir(tempDir, "DemoApp")
            assertEquals("DemoApp_custom_icon.apk", first.name)
            first.writeText("v1")

            val second = StorageManagerImpl.allocateUniqueFileInDir(tempDir, "DemoApp")
            assertEquals("DemoApp_custom_icon_2.apk", second.name)
            second.writeText("v2")

            val third = StorageManagerImpl.allocateUniqueFileInDir(tempDir, "DemoApp")
            assertEquals("DemoApp_custom_icon_3.apk", third.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `isSignatureEntry strips v1 META-INF signature files only`() {
        assertTrue(ApkBuilderImpl.isSignatureEntry("META-INF/MANIFEST.MF"))
        assertTrue(ApkBuilderImpl.isSignatureEntry("META-INF/CERT.SF"))
        assertTrue(ApkBuilderImpl.isSignatureEntry("META-INF/CERT.RSA"))
        assertTrue(ApkBuilderImpl.isSignatureEntry("META-INF/ANDROID.DSA"))
        assertTrue(ApkBuilderImpl.isSignatureEntry("META-INF/KEY.EC"))

        assertFalse(ApkBuilderImpl.isSignatureEntry("META-INF/services/com.example.Service"))
        assertFalse(ApkBuilderImpl.isSignatureEntry("META-INF/com/android/build/gradle/app-metadata.properties"))
        assertFalse(ApkBuilderImpl.isSignatureEntry("res/mipmap-xxhdpi-v4/ic_launcher.png"))
        assertFalse(ApkBuilderImpl.isSignatureEntry("AndroidManifest.xml"))
    }

    @Test
    fun `targetPixelSizeForRoleAndDensity returns expected launcher and adaptive sizes`() {
        assertEquals(48, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.LEGACY_LAUNCHER, 160))
        assertEquals(72, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.LEGACY_LAUNCHER, 240))
        assertEquals(96, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.LEGACY_LAUNCHER, 320))
        assertEquals(144, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ROUND_LAUNCHER, 480))
        assertEquals(192, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.LEGACY_LAUNCHER, 640))

        assertEquals(108, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_FOREGROUND, 160))
        assertEquals(216, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_FOREGROUND, 320))
        assertEquals(324, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_FOREGROUND, 480))
        assertEquals(432, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_FOREGROUND, 640))

        assertEquals(108, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_BACKGROUND, 160))
        assertEquals(216, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_BACKGROUND, 320))
        assertEquals(324, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_BACKGROUND, 480))
        assertEquals(432, ApkBuilderImpl.targetPixelSizeForRoleAndDensity(IconTargetRole.ADAPTIVE_BACKGROUND, 640))
    }

    @Test
    fun `computeAlignedExtraPadding aligns payload start to 4-byte and 4096-byte boundaries`() {
        val pad4 = ApkBuilderImpl.computeAlignedExtraPadding(
            currentOffset = 100L,
            entryNameBytesLen = "resources.arsc".length,
            alignment = 4
        )
        assertEquals(0L, (100L + 30L + "resources.arsc".length + pad4) % 4L)

        val soName = "lib/arm64-v8a/libnative.so"
        val pad4096 = ApkBuilderImpl.computeAlignedExtraPadding(
            currentOffset = 12345L,
            entryNameBytesLen = soName.length,
            alignment = 4096
        )
        assertEquals(0L, (12345L + 30L + soName.length + pad4096) % 4096L)
    }

    @Test
    fun `detectImageFormat classifies supported raster icon extensions`() {
        assertEquals(IconFileFormat.PNG, LauncherIconInspector.detectImageFormat("res/mipmap-xxhdpi/ic_launcher.png"))
        assertEquals(IconFileFormat.WEBP, LauncherIconInspector.detectImageFormat("res/mipmap-xxxhdpi-v4/ic_launcher.WEBP"))
        assertEquals(IconFileFormat.JPEG, LauncherIconInspector.detectImageFormat("res/drawable/icon.jpg"))
        assertEquals(IconFileFormat.JPEG, LauncherIconInspector.detectImageFormat("res/drawable/icon.jpeg"))
        assertNull(LauncherIconInspector.detectImageFormat("res/mipmap-anydpi-v26/ic_launcher.xml"))
    }

    @Test
    fun `binary AXML and ARSC parsers fail gracefully on empty or truncated bytes`() {
        assertNull(AxmlManifestParser.parseManifestIconRefs(ByteArray(0)))
        assertNull(AxmlManifestParser.parseAdaptiveIconXml(byteArrayOf(0x01, 0x02, 0x03)))
        assertNull(AxmlManifestParser.parseNestedIconXml(byteArrayOf(0x00, 0x00, 0x00, 0x00)))
        assertTrue(ArscResourceParser.resolveFilePathsForResources(ByteArray(0), setOf(0x7f0e0000)).isEmpty())
        assertTrue(ArscResourceParser.resolveFilePathsForResources(byteArrayOf(1, 2, 3, 4), setOf(0x7f0e0000)).isEmpty())
    }

    @Test
    fun `verifyAdaptiveIconStructures detects missing or corrupt XML entries and accepts valid XML`() {
        val tempDir = Files.createTempDirectory("adaptive_xml_verify_test").toFile()
        try {
            val validAdaptiveAxml = buildMinimalBinaryAxml(
                strings = listOf("adaptive-icon", "foreground", "drawable"),
                tags = listOf(
                    0 to emptyList(),
                    1 to listOf(Triple(2, 0x01, 0x7f080001))
                )
            )
            val validZipFile = java.io.File(tempDir, "valid.apk")
            java.util.zip.ZipOutputStream(java.io.FileOutputStream(validZipFile)).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("res/mipmap-anydpi-v26/ic_launcher.xml"))
                zos.write(validAdaptiveAxml)
                zos.closeEntry()
            }
            java.util.zip.ZipFile(validZipFile).use { zip ->
                assertNull(
                    LauncherIconInspector.verifyAdaptiveIconStructures(
                        zip,
                        listOf("res/mipmap-anydpi-v26/ic_launcher.xml")
                    )
                )
                assertTrue(
                    LauncherIconInspector.verifyAdaptiveIconStructures(
                        zip,
                        listOf("res/mipmap-anydpi-v26/missing.xml")
                    )?.contains("missing") == true
                )
            }

            val brokenZipFile = java.io.File(tempDir, "broken.apk")
            java.util.zip.ZipOutputStream(java.io.FileOutputStream(brokenZipFile)).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("res/mipmap-anydpi-v26/ic_launcher.xml"))
                zos.write(byteArrayOf(0x05, 0x00, 0x00, 0x00))
                zos.closeEntry()
            }
            java.util.zip.ZipFile(brokenZipFile).use { zip ->
                assertTrue(
                    LauncherIconInspector.verifyAdaptiveIconStructures(
                        zip,
                        listOf("res/mipmap-anydpi-v26/ic_launcher.xml")
                    ) != null
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `parseManifestIconRefs captures application and activity launcher icon references`() {
        val manifestAxml = buildMinimalBinaryAxml(
            strings = listOf(
                "manifest",
                "package",
                "com.demo.testapp",
                "application",
                "icon",
                "roundIcon",
                "activity-alias"
            ),
            tags = listOf(
                0 to listOf(Triple(1, 0x03, 2)),
                3 to listOf(
                    Triple(4, 0x01, 0x7f0e0001),
                    Triple(5, 0x01, 0x7f0e0002)
                ),
                6 to listOf(
                    Triple(4, 0x01, 0x7f0e0003),
                    Triple(5, 0x01, 0x7f0e0004)
                )
            )
        )
        val parsed = AxmlManifestParser.parseManifestIconRefs(manifestAxml)
        assertEquals("com.demo.testapp", parsed?.packageName)
        assertEquals(0x7f0e0001, parsed?.iconResId)
        assertEquals(0x7f0e0002, parsed?.roundIconResId)
        assertEquals(listOf(0x7f0e0003), parsed?.activityIconResIds)
        assertEquals(listOf(0x7f0e0004), parsed?.activityRoundIconResIds)
    }

    private fun buildMinimalBinaryAxml(
        strings: List<String>,
        tags: List<Pair<Int, List<Triple<Int, Int, Int>>>>
    ): ByteArray {
        val poolStream = java.io.ByteArrayOutputStream()
        val stringPayloads = java.io.ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((index, str) in strings.withIndex()) {
            offsets[index] = stringPayloads.size()
            val utf8 = str.toByteArray(Charsets.UTF_8)
            stringPayloads.write(str.length and 0x7F)
            stringPayloads.write(utf8.size and 0x7F)
            stringPayloads.write(utf8)
            stringPayloads.write(0)
        }
        while (stringPayloads.size() % 4 != 0) stringPayloads.write(0)

        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val poolChunkSize = stringsStart + stringPayloads.size()
        val poolBuf = java.nio.ByteBuffer.allocate(poolChunkSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        poolBuf.putShort(0x0001) // CHUNK_STRING_POOL
        poolBuf.putShort(headerSize.toShort())
        poolBuf.putInt(poolChunkSize)
        poolBuf.putInt(strings.size)
        poolBuf.putInt(0) // styleCount
        poolBuf.putInt(1 shl 8) // UTF-8 flag
        poolBuf.putInt(stringsStart)
        poolBuf.putInt(0) // stylesStart
        offsets.forEach { poolBuf.putInt(it) }
        poolBuf.put(stringPayloads.toByteArray())
        poolStream.write(poolBuf.array())

        val tagStream = java.io.ByteArrayOutputStream()
        for ((nameIdx, attrs) in tags) {
            val attrSize = 20
            val startTagChunkSize = 36 + attrs.size * attrSize
            val buf = java.nio.ByteBuffer.allocate(startTagChunkSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buf.putShort(0x0102) // CHUNK_XML_START_TAG
            buf.putShort(16) // headerSize
            buf.putInt(startTagChunkSize)
            buf.putInt(1) // lineNumber
            buf.putInt(-1) // comment
            buf.putInt(-1) // ns
            buf.putInt(nameIdx) // name
            buf.putShort(20) // attrStart relative to header (16 + 20 = 36)
            buf.putShort(attrSize.toShort())
            buf.putShort(attrs.size.toShort())
            buf.putShort(0) // idIndex
            buf.putShort(0) // classIndex
            buf.putShort(0) // styleIndex
            for ((attrNameIdx, valType, data) in attrs) {
                buf.putInt(-1) // ns
                buf.putInt(attrNameIdx)
                buf.putInt(if (valType == 0x03) data else -1)
                buf.putShort(8) // size
                buf.put(0) // res0
                buf.put(valType.toByte())
                buf.putInt(data)
            }
            tagStream.write(buf.array())
        }

        val totalSize = 8 + poolStream.size() + tagStream.size()
        val out = java.nio.ByteBuffer.allocate(totalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0003) // CHUNK_AXML_FILE
        out.putShort(8)
        out.putInt(totalSize)
        out.put(poolStream.toByteArray())
        out.put(tagStream.toByteArray())
        return out.array()
    }
}
