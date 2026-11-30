package com.example.domain.builder

import com.example.domain.model.ApkMetadata
import com.example.domain.model.BuildFailureReason
import com.example.domain.model.BuildStage
import com.example.domain.model.RebuiltApkSummary
import com.example.domain.model.SelectedIconInfo
import kotlinx.coroutines.flow.Flow

sealed interface BuildProgress {
    data class StageUpdate(
        val stage: BuildStage,
        val statusText: String
    ) : BuildProgress

    data class Completed(val summary: RebuiltApkSummary) : BuildProgress

    data class Failed(
        val reason: BuildFailureReason,
        val userMessage: String,
        val technicalDetails: String
    ) : BuildProgress
}

/**
 * APK Builder contract for replacing launcher icon resources and rebuilding
 * a verified unsigned APK ready for the signing stage.
 */
interface ApkBuilder {
    val isBuilderAvailableInCurrentPhase: Boolean

    fun buildModifiedApk(
        apk: ApkMetadata,
        icon: SelectedIconInfo
    ): Flow<BuildProgress>
}
