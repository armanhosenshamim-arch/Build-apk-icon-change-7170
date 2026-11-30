package com.example.domain.apk

import com.example.domain.model.ApkMetadata

/**
 * APK Manager contract responsible for validating and staging user-selected APK files.
 */
interface ApkManager {
    suspend fun loadSelectedApk(uriString: String): Result<ApkMetadata>
    fun isValidApkFileName(displayName: String): Boolean
}
