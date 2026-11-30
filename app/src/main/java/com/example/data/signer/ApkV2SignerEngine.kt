package com.example.data.signer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import kotlin.math.min

data class V2VerificationResult(
    val isValid: Boolean,
    val certificateSha256: ByteArray?,
    val failureReason: String? = null
)

/**
 * Pure-Kotlin streaming implementation of Android APK Signature Scheme v2
 * (APK Sig Block 42, ID 0x7109871a, RSA PKCS1 v1.5 with SHA-256 0x0103).
 *
 * Signs and verifies APKs sequentially using 1 MB chunked Merkle SHA-256 digests and
 * 64 KB I/O streaming so large APKs never require loading the archive into heap memory.
 */
object ApkV2SignerEngine {

    private const val STREAM_BUFFER_SIZE = 65_536
    private const val CHUNK_SIZE_BYTES = 1_048_576
    private const val ZIP_EOCD_SIGNATURE = 0x06054b50
    private const val ZIP_EOCD_MIN_SIZE = 22
    private const val ZIP_EOCD_CD_OFFSET_POS = 16

    private const val APK_SIG_SCHEME_V2_BLOCK_ID = 0x7109871a
    private const val VERITY_PADDING_BLOCK_ID = 0x42726577
    private const val SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256 = 0x0103

    private val APK_SIG_BLOCK_MAGIC = byteArrayOf(
        0x41, 0x50, 0x4b, 0x20, 0x53, 0x69, 0x67, 0x20,
        0x42, 0x6c, 0x6f, 0x63, 0x6b, 0x20, 0x34, 0x32
    ) // "APK Sig Block 42"

    private data class ZipSections(
        val entriesEndOffset: Long,
        val cdOffset: Long,
        val cdSize: Long,
        val eocdOffset: Long,
        val eocdBytes: ByteArray
    )

    fun signApk(
        unsignedApk: File,
        outputSignedApk: File,
        signingMaterial: SigningMaterial
    ): Result<ByteArray> = runCatching {
        require(unsignedApk.exists() && unsignedApk.length() > ZIP_EOCD_MIN_SIZE) {
            "Unsigned APK file does not exist or is invalid."
        }

        val sections = findZipSections(unsignedApk)
        require(sections.entriesEndOffset == sections.cdOffset) {
            "APK must be cleanly rebuilt without a pre-existing signing block before signing."
        }

        // Compute 1 MB chunked SHA-256 digest over Section 1 (entries), Section 3 (CD), and Section 4 (EOCD)
        val contentDigest = computeV2ContentDigest(
            apkFile = unsignedApk,
            section1Length = sections.entriesEndOffset,
            section3Offset = sections.cdOffset,
            section3Length = sections.cdSize,
            eocdBytes = sections.eocdBytes,
            eocdDigestCdOffset = sections.entriesEndOffset
        )

        val certBytes = signingMaterial.certificate.encoded
        val publicKeyBytes = signingMaterial.certificate.publicKey.encoded

        val digestEntry = ByteArrayOutputStream().apply {
            write(leInt32(SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256))
            write(lengthPrefixed(contentDigest))
        }.toByteArray()

        val signedDataInner = ByteArrayOutputStream().apply {
            write(lengthPrefixed(lengthPrefixed(digestEntry)))       // digests
            write(lengthPrefixed(lengthPrefixed(certBytes)))         // certificates
            write(lengthPrefixed(ByteArray(0)))                      // additional-attributes
        }.toByteArray()

        val signatureBytes = signingMaterial.signData(signedDataInner)
        val signatureEntry = ByteArrayOutputStream().apply {
            write(leInt32(SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256))
            write(lengthPrefixed(signatureBytes))
        }.toByteArray()

        val signerInner = ByteArrayOutputStream().apply {
            write(lengthPrefixed(signedDataInner))
            write(lengthPrefixed(lengthPrefixed(signatureEntry)))    // signatures
            write(lengthPrefixed(publicKeyBytes))
        }.toByteArray()

        val v2Value = lengthPrefixed(lengthPrefixed(signerInner))
        val v2Pair = ByteArrayOutputStream().apply {
            write(leInt64(4L + v2Value.size))
            write(leInt32(APK_SIG_SCHEME_V2_BLOCK_ID))
            write(v2Value)
        }.toByteArray()

        // Align total APK Signing Block to 4096-byte page boundary using standard Verity padding ID
        val unpaddedBlockSize = 8 + v2Pair.size + 8 + APK_SIG_BLOCK_MAGIC.size
        val rem = unpaddedBlockSize % 4096
        val paddingPair = if (rem != 0) {
            var needed = 4096 - rem
            if (needed < 12) needed += 4096
            val zeroLen = needed - 12
            ByteArrayOutputStream().apply {
                write(leInt64(4L + zeroLen))
                write(leInt32(VERITY_PADDING_BLOCK_ID))
                write(ByteArray(zeroLen))
            }.toByteArray()
        } else {
            ByteArray(0)
        }

        val sizeOfBlockField = (v2Pair.size + paddingPair.size + 8 + APK_SIG_BLOCK_MAGIC.size).toLong()
        val apkSigningBlock = ByteArrayOutputStream().apply {
            write(leInt64(sizeOfBlockField))
            write(v2Pair)
            write(paddingPair)
            write(leInt64(sizeOfBlockField))
            write(APK_SIG_BLOCK_MAGIC)
        }.toByteArray()

        val newCdOffset = sections.entriesEndOffset + apkSigningBlock.size
        val updatedEocd = sections.eocdBytes.copyOf()
        writeLeInt32Into(updatedEocd, ZIP_EOCD_CD_OFFSET_POS, newCdOffset.toInt())

        // Stream signed APK to disk without loading full APK into RAM
        RandomAccessFile(unsignedApk, "r").use { raf ->
            FileOutputStream(outputSignedApk).use { out ->
                streamRange(raf, out, 0L, sections.entriesEndOffset)
                out.write(apkSigningBlock)
                streamRange(raf, out, sections.cdOffset, sections.cdSize)
                out.write(updatedEocd)
                out.flush()
            }
        }

        sha256(certBytes)
    }

    fun verifyV2Signature(
        signedApk: File,
        expectedCertSha256: ByteArray? = null
    ): V2VerificationResult {
        return runCatching {
            if (!signedApk.exists() || !signedApk.canRead() || signedApk.length() <= ZIP_EOCD_MIN_SIZE) {
                return V2VerificationResult(false, null, "Signed APK missing or too small.")
            }

            val sections = findZipSections(signedApk)
            val cdOffset = sections.cdOffset
            if (cdOffset < 32L) {
                return V2VerificationResult(false, null, "No APK Signing Block present before Central Directory.")
            }

            RandomAccessFile(signedApk, "r").use { raf ->
                val footer = ByteArray(24)
                raf.seek(cdOffset - 24L)
                raf.readFully(footer)

                val magic = footer.copyOfRange(8, 24)
                if (!magic.contentEquals(APK_SIG_BLOCK_MAGIC)) {
                    return V2VerificationResult(false, null, "APK Signing Block magic not found.")
                }

                val footerSize = readLeInt64(footer, 0)
                if (footerSize < 24L || footerSize >= cdOffset) {
                    return V2VerificationResult(false, null, "Invalid APK Signing Block footer size.")
                }

                val totalBlockSize = footerSize + 8L
                val blockStartOffset = cdOffset - totalBlockSize
                if (blockStartOffset <= 0L) {
                    return V2VerificationResult(false, null, "Invalid APK Signing Block start offset.")
                }

                val headerSizeBuf = ByteArray(8)
                raf.seek(blockStartOffset)
                raf.readFully(headerSizeBuf)
                val headerSize = readLeInt64(headerSizeBuf, 0)
                if (headerSize != footerSize) {
                    return V2VerificationResult(false, null, "APK Signing Block header/footer size mismatch.")
                }

                val pairsLen = (totalBlockSize - 32L).toInt()
                if (pairsLen <= 0 || pairsLen > 16 * 1024 * 1024) {
                    return V2VerificationResult(false, null, "APK Signing Block pairs region invalid.")
                }
                val pairsBytes = ByteArray(pairsLen)
                raf.seek(blockStartOffset + 8L)
                raf.readFully(pairsBytes)

                val v2Value = extractV2ValueFromPairs(pairsBytes)
                    ?: return V2VerificationResult(false, null, "APK Signature Scheme v2 block (0x7109871a) not found.")

                val v2Buf = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
                val signersBuf = readLengthPrefixedSlice(v2Buf)
                    ?: return V2VerificationResult(false, null, "Malformed v2 signers list.")
                if (!signersBuf.hasRemaining()) {
                    return V2VerificationResult(false, null, "No v2 signer present.")
                }

                val signerBuf = readLengthPrefixedSlice(signersBuf)
                    ?: return V2VerificationResult(false, null, "Malformed v2 signer block.")

                val signedDataBuf = readLengthPrefixedSlice(signerBuf)
                    ?: return V2VerificationResult(false, null, "Malformed v2 signed-data.")
                val signedDataInner = ByteArray(signedDataBuf.remaining()).also { signedDataBuf.get(it) }

                val signaturesBuf = readLengthPrefixedSlice(signerBuf)
                    ?: return V2VerificationResult(false, null, "Malformed v2 signatures.")
                val publicKeyBuf = readLengthPrefixedSlice(signerBuf)
                    ?: return V2VerificationResult(false, null, "Malformed v2 public key.")
                val publicKeyBytes = ByteArray(publicKeyBuf.remaining()).also { publicKeyBuf.get(it) }

                // Parse signed-data: digests + certificates
                val sdReader = ByteBuffer.wrap(signedDataInner).order(ByteOrder.LITTLE_ENDIAN)
                val digestsSeq = readLengthPrefixedSlice(sdReader)
                    ?: return V2VerificationResult(false, null, "Malformed v2 digests sequence.")
                val certsSeq = readLengthPrefixedSlice(sdReader)
                    ?: return V2VerificationResult(false, null, "Malformed v2 certificates sequence.")

                val embeddedDigest = findDigestForAlgorithm(digestsSeq, SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256)
                    ?: return V2VerificationResult(false, null, "SHA-256 RSA digest not found in v2 block.")

                val firstCertSlice = readLengthPrefixedSlice(certsSeq)
                    ?: return V2VerificationResult(false, null, "No X.509 certificate in v2 block.")
                val certBytes = ByteArray(firstCertSlice.remaining()).also { firstCertSlice.get(it) }
                val certSha256 = sha256(certBytes)

                if (expectedCertSha256 != null && !MessageDigest.isEqual(certSha256, expectedCertSha256)) {
                    return V2VerificationResult(false, certSha256, "Signing certificate does not match local key.")
                }

                val x509Cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate

                if (!x509Cert.publicKey.encoded.contentEquals(publicKeyBytes)) {
                    return V2VerificationResult(false, certSha256, "Certificate public key does not match signer public key.")
                }

                val sigBytes = findSignatureForAlgorithm(signaturesBuf, SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256)
                    ?: return V2VerificationResult(false, certSha256, "SHA256withRSA signature not found.")

                val verifier = Signature.getInstance("SHA256withRSA")
                verifier.initVerify(x509Cert.publicKey)
                verifier.update(signedDataInner)
                if (!verifier.verify(sigBytes)) {
                    return V2VerificationResult(false, certSha256, "Cryptographic RSA signature check failed.")
                }

                // Recompute 1 MB chunked SHA-256 content digest across the signed APK sections
                val recomputedDigest = computeV2ContentDigest(
                    apkFile = signedApk,
                    section1Length = blockStartOffset,
                    section3Offset = cdOffset,
                    section3Length = sections.cdSize,
                    eocdBytes = sections.eocdBytes,
                    eocdDigestCdOffset = blockStartOffset
                )

                if (!MessageDigest.isEqual(recomputedDigest, embeddedDigest)) {
                    return V2VerificationResult(false, certSha256, "APK content digest mismatch after signing.")
                }

                V2VerificationResult(isValid = true, certificateSha256 = certSha256)
            }
        }.getOrElse { error ->
            V2VerificationResult(false, null, "${error::class.java.simpleName}: ${error.message}")
        }
    }

    fun formatShortFingerprint(sha256Bytes: ByteArray): String {
        return sha256Bytes.take(8).joinToString(":") { "%02X".format(it) }
    }

    fun sha256(bytes: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
    }

    private fun extractV2ValueFromPairs(pairsBytes: ByteArray): ByteArray? {
        val buf = ByteBuffer.wrap(pairsBytes).order(ByteOrder.LITTLE_ENDIAN)
        while (buf.remaining() >= 12) {
            val pairLen = buf.long
            if (pairLen < 4L || pairLen > buf.remaining()) break
            val id = buf.int
            val valueLen = (pairLen - 4L).toInt()
            if (id == APK_SIG_SCHEME_V2_BLOCK_ID) {
                return ByteArray(valueLen).also { buf.get(it) }
            }
            buf.position(buf.position() + valueLen)
        }
        return null
    }

    private fun findDigestForAlgorithm(digestsSeq: ByteBuffer, targetAlgo: Int): ByteArray? {
        while (digestsSeq.hasRemaining()) {
            val entry = readLengthPrefixedSlice(digestsSeq) ?: break
            if (entry.remaining() < 8) continue
            val algo = entry.int
            val digestSlice = readLengthPrefixedSlice(entry) ?: continue
            if (algo == targetAlgo) {
                return ByteArray(digestSlice.remaining()).also { digestSlice.get(it) }
            }
        }
        return null
    }

    private fun findSignatureForAlgorithm(signaturesSeq: ByteBuffer, targetAlgo: Int): ByteArray? {
        while (signaturesSeq.hasRemaining()) {
            val entry = readLengthPrefixedSlice(signaturesSeq) ?: break
            if (entry.remaining() < 8) continue
            val algo = entry.int
            val sigSlice = readLengthPrefixedSlice(entry) ?: continue
            if (algo == targetAlgo) {
                return ByteArray(sigSlice.remaining()).also { sigSlice.get(it) }
            }
        }
        return null
    }

    private fun readLengthPrefixedSlice(buf: ByteBuffer): ByteBuffer? {
        if (buf.remaining() < 4) return null
        val len = buf.int
        if (len < 0 || len > buf.remaining()) return null
        val slice = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
        slice.limit(len)
        buf.position(buf.position() + len)
        return slice
    }

    private fun findZipSections(apkFile: File): ZipSections {
        val fileLen = apkFile.length()
        RandomAccessFile(apkFile, "r").use { raf ->
            val maxTail = min(fileLen, (ZIP_EOCD_MIN_SIZE + 65_535).toLong()).toInt()
            val tailStart = fileLen - maxTail
            val tail = ByteArray(maxTail)
            raf.seek(tailStart)
            raf.readFully(tail)

            val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
            for (i in (maxTail - ZIP_EOCD_MIN_SIZE) downTo 0) {
                if (buf.getInt(i) == ZIP_EOCD_SIGNATURE) {
                    val commentLen = buf.getShort(i + 20).toInt() and 0xFFFF
                    if (i + ZIP_EOCD_MIN_SIZE + commentLen == maxTail) {
                        val eocdOffset = tailStart + i
                        val diskNum = buf.getShort(i + 4).toInt() and 0xFFFF
                        val cdDisk = buf.getShort(i + 6).toInt() and 0xFFFF
                        require(diskNum == 0 && cdDisk == 0) { "Multi-disk ZIP archives are not supported." }

                        val cdSize = buf.getInt(i + 12).toLong() and 0xFFFFFFFFL
                        val cdOffset = buf.getInt(i + 16).toLong() and 0xFFFFFFFFL
                        require(cdOffset != 0xFFFFFFFFL && cdSize != 0xFFFFFFFFL) {
                            "ZIP64 APKs are not supported."
                        }
                        require(cdOffset + cdSize == eocdOffset) {
                            "Central Directory offset/size mismatch before EOCD."
                        }

                        val eocdCopy = tail.copyOfRange(i, maxTail)
                        return ZipSections(
                            entriesEndOffset = cdOffset,
                            cdOffset = cdOffset,
                            cdSize = cdSize,
                            eocdOffset = eocdOffset,
                            eocdBytes = eocdCopy
                        )
                    }
                }
            }
            throw IllegalArgumentException("ZIP End of Central Directory record not found.")
        }
    }

    private fun computeV2ContentDigest(
        apkFile: File,
        section1Length: Long,
        section3Offset: Long,
        section3Length: Long,
        eocdBytes: ByteArray,
        eocdDigestCdOffset: Long
    ): ByteArray {
        val chunkDigests = ArrayList<ByteArray>()
        val chunkBuffer = ByteArray(CHUNK_SIZE_BYTES)

        RandomAccessFile(apkFile, "r").use { raf ->
            addFileSectionChunks(raf, 0L, section1Length, chunkBuffer, chunkDigests)
            addFileSectionChunks(raf, section3Offset, section3Length, chunkBuffer, chunkDigests)
        }

        val patchedEocd = eocdBytes.copyOf()
        writeLeInt32Into(patchedEocd, ZIP_EOCD_CD_OFFSET_POS, eocdDigestCdOffset.toInt())
        addByteArrayChunks(patchedEocd, chunkDigests)

        val topMd = MessageDigest.getInstance("SHA-256")
        topMd.update(0x5a.toByte())
        topMd.update(leInt32(chunkDigests.size))
        for (digest in chunkDigests) {
            topMd.update(digest)
        }
        return topMd.digest()
    }

    private fun addFileSectionChunks(
        raf: RandomAccessFile,
        startOffset: Long,
        length: Long,
        buffer: ByteArray,
        outDigests: MutableList<ByteArray>
    ) {
        raf.seek(startOffset)
        var remaining = length
        while (remaining > 0L) {
            val chunkLen = min(remaining, CHUNK_SIZE_BYTES.toLong()).toInt()
            raf.readFully(buffer, 0, chunkLen)
            val md = MessageDigest.getInstance("SHA-256")
            md.update(0xa5.toByte())
            md.update(leInt32(chunkLen))
            md.update(buffer, 0, chunkLen)
            outDigests.add(md.digest())
            remaining -= chunkLen
        }
    }

    private fun addByteArrayChunks(
        bytes: ByteArray,
        outDigests: MutableList<ByteArray>
    ) {
        var offset = 0
        while (offset < bytes.size) {
            val chunkLen = min(bytes.size - offset, CHUNK_SIZE_BYTES)
            val md = MessageDigest.getInstance("SHA-256")
            md.update(0xa5.toByte())
            md.update(leInt32(chunkLen))
            md.update(bytes, offset, chunkLen)
            outDigests.add(md.digest())
            offset += chunkLen
        }
    }

    private fun streamRange(
        raf: RandomAccessFile,
        out: FileOutputStream,
        startOffset: Long,
        length: Long
    ) {
        raf.seek(startOffset)
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var remaining = length
        while (remaining > 0L) {
            val toRead = min(remaining, buffer.size.toLong()).toInt()
            raf.readFully(buffer, 0, toRead)
            out.write(buffer, 0, toRead)
            remaining -= toRead
        }
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        val out = ByteArray(4 + data.size)
        writeLeInt32Into(out, 0, data.size)
        System.arraycopy(data, 0, out, 4, data.size)
        return out
    }

    private fun leInt32(value: Int): ByteArray {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
    }

    private fun leInt64(value: Long): ByteArray {
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array()
    }

    private fun writeLeInt32Into(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readLeInt64(src: ByteArray, offset: Int): Long {
        return ByteBuffer.wrap(src, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long
    }
}
