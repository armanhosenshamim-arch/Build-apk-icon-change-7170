package com.example

import com.example.data.signer.ApkV2SignerEngine
import com.example.data.signer.SigningMaterial
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkSigningEngineTest {

    @Test
    fun `signApk produces valid v2 signature that verifies and preserves unsigned APK`() {
        val tempDir = Files.createTempDirectory("apk_v2_sign_test").toFile()
        try {
            val unsignedApk = File(tempDir, "rebuilt_unsigned.apk")
            createMinimalApkZip(unsignedApk)
            val originalSha256 = MessageDigest.getInstance("SHA-256").digest(unsignedApk.readBytes())

            val keyPair = generateRsaKeyPair()
            val cert = generateSelfSignedX509Cert(keyPair)
            val signingMaterial = SigningMaterial(
                certificate = cert,
                signData = { data ->
                    Signature.getInstance("SHA256withRSA").run {
                        initSign(keyPair.private)
                        update(data)
                        sign()
                    }
                }
            )

            val signedApk = File(tempDir, "MyApp_custom_icon.apk")
            val signResult = ApkV2SignerEngine.signApk(unsignedApk, signedApk, signingMaterial)
            assertTrue("Expected signApk to succeed: ${signResult.exceptionOrNull()}", signResult.isSuccess)
            val certSha256 = signResult.getOrThrow()

            // Original unsigned APK remains completely untouched
            assertArrayEquals(originalSha256, MessageDigest.getInstance("SHA-256").digest(unsignedApk.readBytes()))

            // Signed APK is still a valid ZIP archive with expected entries
            ZipFile(signedApk).use { zip ->
                assertTrue(zip.getEntry("AndroidManifest.xml") != null)
                assertTrue(zip.getEntry("resources.arsc") != null)
                assertTrue(zip.getEntry("res/mipmap-xxhdpi-v4/ic_launcher.png") != null)
            }

            // V2 verification passes with matching certificate
            val verifyOk = ApkV2SignerEngine.verifyV2Signature(signedApk, certSha256)
            assertTrue("Expected v2 signature verification to succeed: ${verifyOk.failureReason}", verifyOk.isValid)
            assertArrayEquals(certSha256, verifyOk.certificateSha256)

            // Format short fingerprint produces 8 hex octets
            val shortFp = ApkV2SignerEngine.formatShortFingerprint(certSha256)
            assertEquals(8, shortFp.split(":").size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `verifyV2Signature rejects unsigned APKs, mismatched certificates, and tampered bytes`() {
        val tempDir = Files.createTempDirectory("apk_v2_tamper_test").toFile()
        try {
            val unsignedApk = File(tempDir, "unsigned.apk")
            createMinimalApkZip(unsignedApk)

            // Unsigned APK fails verification
            val unsignedCheck = ApkV2SignerEngine.verifyV2Signature(unsignedApk)
            assertFalse(unsignedCheck.isValid)

            val keyPair = generateRsaKeyPair()
            val cert = generateSelfSignedX509Cert(keyPair)
            val signingMaterial = SigningMaterial(
                certificate = cert,
                signData = { data ->
                    Signature.getInstance("SHA256withRSA").run {
                        initSign(keyPair.private)
                        update(data)
                        sign()
                    }
                }
            )

            val signedApk = File(tempDir, "signed.apk")
            val certSha256 = ApkV2SignerEngine.signApk(unsignedApk, signedApk, signingMaterial).getOrThrow()

            // Wrong certificate SHA-256 fails verification
            val wrongCertDigest = ByteArray(32) { 0x42 }
            assertFalse(ApkV2SignerEngine.verifyV2Signature(signedApk, wrongCertDigest).isValid)

            // Tampering a byte inside Section 1 ZIP payload breaks the v2 content digest
            val tamperedApk = File(tempDir, "tampered.apk")
            val bytes = signedApk.readBytes()
            bytes[10] = (bytes[10].toInt() xor 0xFF).toByte()
            tamperedApk.writeBytes(bytes)

            val tamperedCheck = ApkV2SignerEngine.verifyV2Signature(tamperedApk, certSha256)
            assertFalse("Tampered APK must fail verification", tamperedCheck.isValid)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun createMinimalApkZip(targetFile: File) {
        ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write("binary-manifest-placeholder".toByteArray())
            zos.closeEntry()

            val arscBytes = "arsc-placeholder".toByteArray()
            val crc = java.util.zip.CRC32().apply { update(arscBytes) }.value
            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = arscBytes.size.toLong()
                compressedSize = arscBytes.size.toLong()
                this.crc = crc
            }
            zos.putNextEntry(arscEntry)
            zos.write(arscBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("res/mipmap-xxhdpi-v4/ic_launcher.png"))
            zos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            zos.closeEntry()
        }
    }

    private fun generateRsaKeyPair(): KeyPair {
        return KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    /**
     * Minimal pure-JDK ASN.1 DER X.509 v3 self-signed certificate builder for JVM tests.
     */
    private fun generateSelfSignedX509Cert(keyPair: KeyPair): X509Certificate {
        // OID 1.2.840.113549.1.1.11 (sha256WithRSAEncryption) + NULL
        val sha256WithRsaAlgId = derSequence(
            byteArrayOf(
                0x06, 0x09,
                0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B,
                0x05, 0x00
            )
        )
        // CN=TestSigner (OID 2.5.4.3 = 55 04 03)
        val cnAttr = derSet(
            derSequence(
                byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03) +
                    derUtf8String("APK Icon Changer Test Key")
            )
        )
        val nameSeq = derSequence(cnAttr)

        // Validity: 2024-01-01 to 2049-01-01 in UTCTime
        val validitySeq = derSequence(
            derUtcTime("240101000000Z") + derUtcTime("490101000000Z")
        )

        val versionExplicit0 = derExplicitTag0(derInteger(BigInteger.valueOf(2)))
        val serialInt = derInteger(BigInteger.valueOf(123456789L))
        val spki = keyPair.public.encoded

        val tbsCert = derSequence(
            versionExplicit0 + serialInt + sha256WithRsaAlgId + nameSeq + validitySeq + nameSeq + spki
        )

        val sigBytes = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private)
            update(tbsCert)
            sign()
        }

        val fullCertDer = derSequence(tbsCert + sha256WithRsaAlgId + derBitString(sigBytes))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            else -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(content: ByteArray) = derTag(0x30, content)
    private fun derSet(content: ByteArray) = derTag(0x31, content)
    private fun derExplicitTag0(content: ByteArray) = derTag(0xA0, content)
    private fun derInteger(value: BigInteger) = derTag(0x02, value.toByteArray())
    private fun derUtf8String(text: String) = derTag(0x0C, text.toByteArray(Charsets.UTF_8))
    private fun derUtcTime(utc: String) = derTag(0x17, utc.toByteArray(Charsets.US_ASCII))
    private fun derBitString(bytes: ByteArray) = derTag(0x03, byteArrayOf(0x00) + bytes)
}
