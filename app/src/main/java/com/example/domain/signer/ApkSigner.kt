package com.example.domain.signer

import com.example.domain.model.RebuiltApkSummary
import com.example.domain.model.SignedApkSummary
import com.example.domain.model.SigningFailureReason
import com.example.domain.model.SigningStage
import kotlinx.coroutines.flow.Flow

sealed interface SigningProgress {
    data class StageUpdate(val stage: SigningStage, val statusText: String) : SigningProgress
    data class Completed(val summary: SignedApkSummary) : SigningProgress
    data class Failed(
        val reason: SigningFailureReason,
        val userMessage: String,
        val technicalDetails: String? = null
    ) : SigningProgress
}

/**
 * APK Signer contract for local key creation, APK Signature Scheme v2 signing,
 * cryptographic + Android PackageManager signature verification, and install-readiness checks.
 * Strictly excludes signature/security/DRM bypass functionality.
 */
interface ApkSigner {
    val isSignerAvailableInCurrentPhase: Boolean

    suspend fun hasSigningKey(): Boolean
    suspend fun getSigningKeyFingerprintShort(): String?
    suspend fun createSigningKey(): Result<Unit>

    fun signAndVerifyApk(rebuiltApk: RebuiltApkSummary): Flow<SigningProgress>

    suspend fun verifyApkReadyForInstallation(apkPath: String): Result<Boolean>
}
