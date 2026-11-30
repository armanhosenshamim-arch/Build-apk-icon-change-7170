package com.example.data.signer

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.analyzer.ApkAnalyzerImpl
import com.example.data.apk.LauncherIconInspector
import com.example.domain.model.RebuiltApkSummary
import com.example.domain.model.SignedApkSummary
import com.example.domain.model.SigningFailureReason
import com.example.domain.model.SigningStage
import com.example.domain.signer.ApkSigner
import com.example.domain.signer.SigningProgress
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Pure-Kotlin APK Signer & Verifier using AndroidKeyStore + APK Signature Scheme v2.
 * Never logs private keys or passwords, verifies signed APKs cryptographically and via
 * Android PackageManager, and cleans temporary signing artifacts automatically.
 */
class ApkSignerImpl(
    private val context: Context,
    private val storageManager: StorageManager,
    private val keyProvider: SigningKeyProvider,
    private val taskRunner: ApkProcessingTaskRunner
) : ApkSigner {

    override val isSignerAvailableInCurrentPhase: Boolean = true

    override suspend fun hasSigningKey(): Boolean = taskRunner.runIoTask {
        keyProvider.hasSigningKey()
    }

    override suspend fun getSigningKeyFingerprintShort(): String? = taskRunner.runIoTask {
        keyProvider.getCertificateFingerprintShort()
    }

    override suspend fun createSigningKey(): Result<Unit> = taskRunner.runIoTask {
        keyProvider.createSigningKey()
    }

    override fun signAndVerifyApk(rebuiltApk: RebuiltApkSummary): Flow<SigningProgress> = flow {
        val tempSignedFile = storageManager.allocateSigningTempFile("signed_working.apk")
        try {
            val unsignedFile = File(rebuiltApk.outputApkPath)
            if (!unsignedFile.exists() || !unsignedFile.canRead() || unsignedFile.length() == 0L) {
                emit(
                    SigningProgress.Failed(
                        reason = SigningFailureReason.INPUT_MISSING,
                        userMessage = "Rebuilt APK file could not be found for signing.",
                        technicalDetails = "Missing file: ${unsignedFile.name}"
                    )
                )
                return@flow
            }

            emit(SigningProgress.StageUpdate(SigningStage.SIGNING, "Signing APK…"))

            val signingMaterial = keyProvider.loadSigningMaterial()
            if (signingMaterial == null) {
                emit(
                    SigningProgress.Failed(
                        reason = SigningFailureReason.KEY_CREATION_FAILED,
                        userMessage = "Local signing key is unavailable. Please create a signing key first.",
                        technicalDetails = "AndroidKeyStore returned null signing material."
                    )
                )
                return@flow
            }

            val signResult = ApkV2SignerEngine.signApk(
                unsignedApk = unsignedFile,
                outputSignedApk = tempSignedFile,
                signingMaterial = signingMaterial
            )
            if (signResult.isFailure) {
                val err = signResult.exceptionOrNull()
                emit(
                    SigningProgress.Failed(
                        reason = SigningFailureReason.SIGNING_ERROR,
                        userMessage = "Unable to sign APK",
                        technicalDetails = "${err?.javaClass?.simpleName}: ${err?.message}"
                    )
                )
                return@flow
            }

            val expectedCertSha256 = signResult.getOrThrow()

            emit(SigningProgress.StageUpdate(SigningStage.VERIFYING_SIGNATURE, "Verifying signature…"))

            val verificationError = verifySignedApkComprehensive(
                signedApk = tempSignedFile,
                expectedPackageName = rebuiltApk.packageName,
                expectedCertSha256 = expectedCertSha256
            )
            if (verificationError != null) {
                emit(
                    SigningProgress.Failed(
                        reason = SigningFailureReason.VERIFICATION_ERROR,
                        userMessage = "APK signature verification failed",
                        technicalDetails = verificationError
                    )
                )
                return@flow
            }

            // Promote verified signed APK as the final output APK in filesDir/built_apks/
            val finalOutputFile = File(rebuiltApk.outputApkPath)
            copyFileStreaming(tempSignedFile, finalOutputFile)

            if (!finalOutputFile.exists() || finalOutputFile.length() != tempSignedFile.length()) {
                emit(
                    SigningProgress.Failed(
                        reason = SigningFailureReason.VERIFICATION_ERROR,
                        userMessage = "Unable to finalize signed APK output.",
                        technicalDetails = "Output size mismatch after finalizing signed APK."
                    )
                )
                return@flow
            }

            storageManager.cleanupSigningTempDir()
            storageManager.clearTemporaryFiles()

            val summary = SignedApkSummary(
                outputApkPath = finalOutputFile.absolutePath,
                outputFileName = finalOutputFile.name,
                outputSizeBytes = finalOutputFile.length(),
                outputSizeFormatted = ApkAnalyzerImpl.formatByteSize(finalOutputFile.length()),
                appName = rebuiltApk.appName,
                packageName = rebuiltApk.packageName,
                versionName = rebuiltApk.versionName,
                versionCode = rebuiltApk.versionCode,
                processedIconPath = rebuiltApk.processedIconPath,
                originalIconPath = rebuiltApk.originalIconPath,
                certificateFingerprintShort = ApkV2SignerEngine.formatShortFingerprint(expectedCertSha256),
                isSigned = true,
                isVerified = true,
                iconConsistencyWarning = rebuiltApk.iconConsistencyWarning
            )

            emit(SigningProgress.StageUpdate(SigningStage.COMPLETED, "APK Verified"))
            emit(SigningProgress.Completed(summary))
        } catch (e: Exception) {
            emit(
                SigningProgress.Failed(
                    reason = SigningFailureReason.SIGNING_ERROR,
                    userMessage = "Unable to sign APK",
                    technicalDetails = "${e::class.java.simpleName}: ${e.message}"
                )
            )
        } finally {
            if (tempSignedFile.exists()) {
                tempSignedFile.delete()
            }
            storageManager.cleanupSigningTempDir()
        }
    }.flowOn(taskRunner.ioDispatcher)

    override suspend fun verifyApkReadyForInstallation(apkPath: String): Result<Boolean> =
        taskRunner.runIoTask {
            val file = File(apkPath)
            val err = verifySignedApkComprehensive(
                signedApk = file,
                expectedPackageName = null,
                expectedCertSha256 = null
            )
            if (err == null) {
                Result.success(true)
            } else {
                Result.failure(IllegalStateException(err))
            }
        }

    private fun verifySignedApkComprehensive(
        signedApk: File,
        expectedPackageName: String?,
        expectedCertSha256: ByteArray?
    ): String? {
        if (!signedApk.exists() || !signedApk.canRead() || signedApk.length() == 0L) {
            return "Signed APK file does not exist or is unreadable."
        }

        // 1. Cryptographic APK Signature Scheme v2 verification
        val v2Result = ApkV2SignerEngine.verifyV2Signature(signedApk, expectedCertSha256)
        if (!v2Result.isValid) {
            return v2Result.failureReason ?: "APK Signature Scheme v2 verification failed."
        }

        // 2. ZIP structure, manifest presence, and launcher icon target presence check
        val zipError = runCatching {
            ZipFile(signedApk).use { zip ->
                if (zip.getEntry("AndroidManifest.xml") == null) {
                    return@use "AndroidManifest.xml missing from signed APK."
                }
                val inspection = LauncherIconInspector.inspect(zip)
                if (inspection.targets.isEmpty()) {
                    return@use "Launcher icon resource entries missing in signed APK."
                }
                val adaptiveErr = LauncherIconInspector.verifyAdaptiveIconStructures(
                    zip,
                    inspection.adaptiveXmlPaths
                )
                if (adaptiveErr != null) {
                    return@use adaptiveErr
                }
                null
            }
        }.getOrElse { "Unable to open signed APK archive: ${it.message}" }
        if (zipError != null) return zipError

        // 3. Android PackageManager parsing & OS signature check
        val pkgInfo = loadPackageInfoWithSigning(signedApk)
            ?: return "Android PackageManager could not read signed APK manifest or signature."

        val appInfo = pkgInfo.applicationInfo
            ?: return "Signed APK ApplicationInfo is missing."

        if (pkgInfo.packageName.isNullOrBlank()) {
            return "Signed APK package name could not be read."
        }

        if (!expectedPackageName.isNullOrBlank() && pkgInfo.packageName != expectedPackageName) {
            return "Signed APK package name mismatch (expected $expectedPackageName, got ${pkgInfo.packageName})."
        }

        if (!hasValidAndroidSigningCertificate(pkgInfo, v2Result.certificateSha256)) {
            return "Android PackageManager did not recognize a valid signing certificate."
        }

        appInfo.sourceDir = signedApk.absolutePath
        appInfo.publicSourceDir = signedApk.absolutePath
        val iconOk = runCatching { appInfo.loadIcon(context.packageManager) != null }.getOrDefault(false)
        if (!iconOk) {
            return "Signed APK launcher icon could not be loaded."
        }

        return null
    }

    @Suppress("DEPRECATION")
    private fun loadPackageInfoWithSigning(apkFile: File): PackageInfo? {
        val pm = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_ACTIVITIES
                )
            } else {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_SIGNATURES or PackageManager.GET_ACTIVITIES
                )
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun hasValidAndroidSigningCertificate(
        pkgInfo: PackageInfo,
        expectedCertSha256: ByteArray?
    ): Boolean {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners
        } else {
            pkgInfo.signatures
        } ?: return false

        if (signatures.isEmpty()) return false
        if (expectedCertSha256 == null) return true

        return signatures.any { sig ->
            val sha256 = ApkV2SignerEngine.sha256(sig.toByteArray())
            MessageDigest.isEqual(sha256, expectedCertSha256)
        }
    }

    private fun copyFileStreaming(src: File, dst: File) {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { out ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
        }
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 65_536
    }
}
