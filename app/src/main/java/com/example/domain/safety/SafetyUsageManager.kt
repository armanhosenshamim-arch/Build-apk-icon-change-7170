package com.example.domain.safety

import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkValidationStatus
import com.example.domain.model.SelectedIconInfo

/**
 * Safety/Usage Manager contract enforcing ownership/permission confirmation and
 * ensuring no DRM, license, or signature bypass paths exist.
 */
interface SafetyUsageManager {
    fun canContinueFromApkAnalysis(
        selectedApk: ApkMetadata?,
        validationStatus: ApkValidationStatus,
        hasUserConfirmedPermission: Boolean
    ): Boolean

    fun canBuildModifiedApk(
        selectedApk: ApkMetadata?,
        selectedIcon: SelectedIconInfo?,
        hasUserConfirmedPermission: Boolean
    ): Boolean

    fun getUsagePolicySummary(): String
}
