package com.example.data.permission

import com.example.domain.permission.PermissionManager

class PermissionManagerImpl : PermissionManager {
    override fun usesZeroPermissionDocumentPicker(): Boolean = true
    override fun usesZeroPermissionPhotoPicker(): Boolean = true
    override fun isExportInstallSupportedInCurrentPhase(): Boolean = false
}
