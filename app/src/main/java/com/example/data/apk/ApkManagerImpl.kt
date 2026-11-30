package com.example.data.apk

import com.example.domain.apk.ApkManager
import com.example.domain.model.ApkMetadata
import com.example.domain.storage.StorageManager
import java.util.Locale

class ApkManagerImpl(
    private val storageManager: StorageManager
) : ApkManager {

    override suspend fun loadSelectedApk(uriString: String): Result<ApkMetadata> {
        return storageManager.queryDocumentSummary(uriString).mapCatching { summary ->
            if (!isValidApkFileName(summary.displayName)) {
                throw IllegalArgumentException("Selected file is not an .apk archive.")
            }
            ApkMetadata(
                uriString = uriString,
                fileName = summary.displayName,
                apkSizeBytes = summary.sizeBytes,
                formattedSize = formatByteSize(summary.sizeBytes),
                appName = null,
                packageName = null,
                versionName = null,
                versionCode = null,
                hasCurrentIcon = false,
                isAnalyzed = false
            )
        }
    }

    override fun isValidApkFileName(displayName: String): Boolean {
        return displayName.trim().lowercase(Locale.US).endsWith(".apk")
    }

    private fun formatByteSize(bytes: Long): String {
        if (bytes <= 0L) return "Unknown size"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }
}
