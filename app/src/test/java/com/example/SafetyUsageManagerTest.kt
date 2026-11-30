package com.example

import com.example.data.safety.SafetyUsageManagerImpl
import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkSuitabilityStatus
import com.example.domain.model.ApkValidationStatus
import com.example.domain.model.SelectedIconInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyUsageManagerTest {

    private val safetyManager = SafetyUsageManagerImpl()

    private val analyzedApk = ApkMetadata(
        uriString = "content://com.example.provider/sample.apk",
        stagedFilePath = "/cache/apk_workspace/staged_target.apk",
        fileName = "sample.apk",
        apkSizeBytes = 1024L,
        formattedSize = "1.0 KB",
        appName = "Sample App",
        packageName = "com.example.sample",
        versionName = "1.0.0",
        versionCode = 1L,
        isAnalyzed = true,
        suitability = ApkSuitabilityStatus.SUITABLE
    )

    private val unconfirmedIcon = SelectedIconInfo(
        uriString = "content://media/picker/101",
        displayName = "icon.png",
        widthPx = 512,
        heightPx = 512,
        processedIconPath = null
    )

    private val savedIcon = unconfirmedIcon.copy(
        processedIconPath = "/cache/apk_workspace/processed_icon_512.png",
        processedSizePx = 512
    )

    @Test
    fun `continue disabled when apk missing, unanalyzed, invalid, unsupported, or unconfirmed`() {
        assertFalse(
            safetyManager.canContinueFromApkAnalysis(null, ApkValidationStatus.VALID, true)
        )
        assertFalse(
            safetyManager.canContinueFromApkAnalysis(
                analyzedApk.copy(isAnalyzed = false),
                ApkValidationStatus.VALID,
                true
            )
        )
        assertFalse(
            safetyManager.canContinueFromApkAnalysis(
                analyzedApk,
                ApkValidationStatus.INVALID_APK,
                true
            )
        )
        assertFalse(
            safetyManager.canContinueFromApkAnalysis(
                analyzedApk.copy(suitability = ApkSuitabilityStatus.UNSUPPORTED),
                ApkValidationStatus.VALID,
                true
            )
        )
        assertFalse(
            safetyManager.canContinueFromApkAnalysis(
                analyzedApk,
                ApkValidationStatus.VALID,
                false
            )
        )
    }

    @Test
    fun `continue enabled only when apk valid, analyzed, suitable, and confirmed`() {
        assertTrue(
            safetyManager.canContinueFromApkAnalysis(
                analyzedApk,
                ApkValidationStatus.VALID,
                true
            )
        )
    }

    @Test
    fun `build disabled until apk analyzed, processed icon saved, and permission confirmed`() {
        assertFalse(safetyManager.canBuildModifiedApk(analyzedApk, null, true))
        assertFalse(safetyManager.canBuildModifiedApk(analyzedApk, unconfirmedIcon, true))
        assertFalse(safetyManager.canBuildModifiedApk(analyzedApk, savedIcon, false))
        assertFalse(
            safetyManager.canBuildModifiedApk(
                analyzedApk.copy(isAnalyzed = false),
                savedIcon,
                true
            )
        )
        assertTrue(safetyManager.canBuildModifiedApk(analyzedApk, savedIcon, true))
    }
}
