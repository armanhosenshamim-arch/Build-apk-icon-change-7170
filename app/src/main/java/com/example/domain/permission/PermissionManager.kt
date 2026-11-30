package com.example.domain.permission

/**
 * Permission Manager contract enforcing least-privilege, Google Play compliant access:
 * - Zero-permission Storage Access Framework (SAF) for APK selection
 * - Zero-permission Android Photo Picker (PickVisualMedia) for icon image selection
 * No broad READ_EXTERNAL_STORAGE / READ_MEDIA_IMAGES permissions are requested.
 */
interface PermissionManager {
    fun usesZeroPermissionDocumentPicker(): Boolean
    fun usesZeroPermissionPhotoPicker(): Boolean
    fun isExportInstallSupportedInCurrentPhase(): Boolean
}
