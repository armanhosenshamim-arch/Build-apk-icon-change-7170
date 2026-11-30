package com.example.data.safety

import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkSuitabilityStatus
import com.example.domain.model.ApkValidationStatus
import com.example.domain.model.SelectedIconInfo
import com.example.domain.safety.SafetyUsageManager

class SafetyUsageManagerImpl : SafetyUsageManager {

    override fun canContinueFromApkAnalysis(
        selectedApk: ApkMetadata?,
        validationStatus: ApkValidationStatus,
        hasUserConfirmedPermission: Boolean
    ): Boolean {
        return selectedApk != null &&
            selectedApk.isAnalyzed &&
            !selectedApk.packageName.isNullOrBlank() &&
            selectedApk.suitability != ApkSuitabilityStatus.UNSUPPORTED &&
            validationStatus == ApkValidationStatus.VALID &&
            hasUserConfirmedPermission
    }

    override fun canBuildModifiedApk(
        selectedApk: ApkMetadata?,
        selectedIcon: SelectedIconInfo?,
        hasUserConfirmedPermission: Boolean
    ): Boolean {
        return selectedApk != null &&
            selectedApk.isAnalyzed &&
            !selectedApk.packageName.isNullOrBlank() &&
            selectedApk.suitability != ApkSuitabilityStatus.UNSUPPORTED &&
            selectedIcon != null &&
            !selectedIcon.processedIconPath.isNullOrBlank() &&
            hasUserConfirmedPermission
    }

    override fun getUsagePolicySummary(): String {
        return "Use only APK files you own or have permission to modify. " +
            "Make sure you have the right to use any image, logo, character, trademark, or artwork selected as an app icon."
    }
}
