package com.example.domain.model

import androidx.compose.ui.geometry.Rect

enum class WorkflowStep(val stepNumber: Int) {
    APK(1),
    ICON(2),
    PREVIEW(3),
    BUILD(4),
    EXPORT(5)
}

enum class IconBackgroundOption {
    ORIGINAL,
    TRANSPARENT,
    WHITE,
    CUSTOM
}

enum class IconShapeOption {
    ORIGINAL,
    CIRCLE,
    ROUNDED_SQUARE,
    SQUARE
}

enum class AppThemePreference {
    LIGHT,
    SYSTEM,
    DARK
}

enum class ApkValidationStatus {
    IDLE,
    ANALYZING,
    VALID,
    INVALID_APK,
    CORRUPTED_APK,
    UNSUPPORTED_APK,
    FILE_UNAVAILABLE,
    ACCESS_ERROR
}

enum class ApkSuitabilityStatus {
    SUITABLE,
    SUITABLE_ADAPTIVE,
    NO_ICON_RESOURCE,
    UNSUPPORTED
}

enum class BuildStage {
    IDLE,
    PREPARING_APK,
    REPLACING_ICON,
    REBUILDING_APK,
    VERIFYING_APK,
    COMPLETED,
    FAILED
}

enum class BuildFailureReason {
    UNSUPPORTED_ICON_STRUCTURE,
    UNSUPPORTED_APK_STRUCTURE,
    INVALID_RESOURCE_CONFIGURATION,
    RESOURCE_REPLACEMENT_FAILED,
    APK_REBUILD_FAILED,
    OUTPUT_VERIFICATION_FAILED
}

enum class SigningStage {
    IDLE,
    NEEDS_KEY_CREATION,
    NEEDS_KEY_WARNING,
    SIGNING,
    VERIFYING_SIGNATURE,
    COMPLETED,
    FAILED
}

enum class SigningFailureReason {
    KEY_CREATION_FAILED,
    SIGNING_ERROR,
    VERIFICATION_ERROR,
    INPUT_MISSING
}

data class ApkMetadata(
    val uriString: String,
    val stagedFilePath: String? = null,
    val fileName: String,
    val apkSizeBytes: Long,
    val formattedSize: String,
    val appName: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val extractedIconPath: String? = null,
    val isAdaptiveIcon: Boolean = false,
    val hasCurrentIcon: Boolean = false,
    val isAnalyzed: Boolean = false,
    val suitability: ApkSuitabilityStatus = ApkSuitabilityStatus.UNSUPPORTED
)

data class PhotoEditOptions(
    val cropEnabled: Boolean = true,
    val resizeTargetPx: Int = 512,
    val rotationDegrees: Int = 0,
    val zoomFactor: Float = 1.0f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val backgroundOption: IconBackgroundOption = IconBackgroundOption.ORIGINAL,
    val customBackgroundHex: String = "#1D5CE5",
    val shapeOption: IconShapeOption = IconShapeOption.ROUNDED_SQUARE
)

data class IconEditorState(
    val crop: Rect = Rect(0f, 0f, 1f, 1f),
    val zoom: Float = 1.0f,
    val rotation: Float = 0f,
    val background: IconBackgroundOption = IconBackgroundOption.ORIGINAL,
    val shape: IconShapeOption = IconShapeOption.ROUNDED_SQUARE,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val customBackgroundHex: String = "#1D5CE5"
)

data class SelectedIconInfo(
    val uriString: String,
    val displayName: String,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String? = null,
    val editorPreviewPath: String? = null,
    val processedIconPath: String? = null,
    val processedSizePx: Int = 0,
    val editOptions: PhotoEditOptions = PhotoEditOptions()
)

data class ApkProject(
    val apk: ApkMetadata,
    val selectedIcon: SelectedIconInfo? = null,
    val validationStatus: ApkValidationStatus = ApkValidationStatus.VALID,
    val isPermissionConfirmed: Boolean = false,
    val isReadyForBuild: Boolean = false
)

data class RebuiltApkSummary(
    val outputApkPath: String,
    val outputFileName: String,
    val outputSizeBytes: Long,
    val outputSizeFormatted: String,
    val appName: String,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val replacedEntryCount: Int,
    val adaptiveIconPreserved: Boolean,
    val isUnsignedPreparedForSigning: Boolean = true,
    val processedIconPath: String?,
    val originalIconPath: String? = null,
    val iconConsistencyWarning: String? = null
)

data class SignedApkSummary(
    val outputApkPath: String,
    val outputFileName: String,
    val outputSizeBytes: Long,
    val outputSizeFormatted: String,
    val appName: String,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val processedIconPath: String?,
    val originalIconPath: String? = null,
    val certificateFingerprintShort: String,
    val isSigned: Boolean = true,
    val isVerified: Boolean = true,
    val iconConsistencyWarning: String? = null
)

data class GeneratedApkItem(
    val id: String,
    val appName: String,
    val packageName: String,
    val versionName: String? = null,
    val iconPath: String? = null,
    val originalIconPath: String? = null,
    val outputApkPath: String,
    val outputFileName: String,
    val apkSizeBytes: Long,
    val apkSizeFormatted: String,
    val createdAtFormatted: String,
    val statusLabel: String = "Signed • Verified",
    val isSigned: Boolean = true,
    val isVerified: Boolean = true
)

data class BuildResultInfo(
    val appName: String,
    val packageName: String = "",
    val versionName: String? = null,
    val originalIconPath: String? = null,
    val iconUriString: String?,
    val shapeOption: IconShapeOption,
    val backgroundOption: IconBackgroundOption,
    val apkSizeFormatted: String,
    val outputLocation: String,
    val outputFileName: String = "",
    val iconConsistencyWarning: String? = null,
    val isSigned: Boolean = false,
    val isVerified: Boolean = false
)

data class ProjectItem(
    val id: String,
    val appName: String,
    val packageName: String,
    val modifiedAtFormatted: String,
    val outputLocation: String
)

data class BuildHistoryItem(
    val id: String,
    val appName: String,
    val packageName: String = "",
    val originalIconPath: String? = null,
    val newIconPath: String? = null,
    val outputApkName: String = "",
    val apkSizeFormatted: String,
    val timestampFormatted: String,
    val outputLocation: String,
    val buildStatus: String = "Signed & Verified",
    val technicalDetails: String? = null
)
