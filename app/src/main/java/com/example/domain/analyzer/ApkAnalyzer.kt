package com.example.domain.analyzer

import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkValidationStatus

sealed interface ApkAnalysisOutcome {
    data class Success(val metadata: ApkMetadata) : ApkAnalysisOutcome
    data class Failure(
        val status: ApkValidationStatus,
        val reasonMessage: String
    ) : ApkAnalysisOutcome
}

/**
 * APK Analyzer contract for validating an APK archive and extracting
 * Application Name, Package Name, Version Name/Code, SDK levels, and Current Launcher Icon.
 */
interface ApkAnalyzer {
    val isAnalysisSupportedInCurrentPhase: Boolean
    suspend fun analyzeApk(uriString: String): ApkAnalysisOutcome
}
