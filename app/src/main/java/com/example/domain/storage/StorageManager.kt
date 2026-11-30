package com.example.domain.storage

import com.example.domain.model.AppThemePreference
import com.example.domain.model.BuildHistoryItem
import com.example.domain.model.GeneratedApkItem
import kotlinx.coroutines.flow.Flow
import java.io.File

data class DocumentFileSummary(
    val displayName: String,
    val sizeBytes: Long
)

data class BuildWorkspaceDirs(
    val rootDir: File,
    val originalApkFile: File,
    val processedIconDir: File,
    val workingDir: File,
    val resourcesDir: File,
    val outputDir: File,
    val buildLogDir: File
)

/**
 * Storage Manager contract for zero-permission SAF document queries, structured build
 * workspaces, output APK naming, persistent build history, generated APKs ("My APKs"),
 * SAF export, and DataStore preferences.
 */
interface StorageManager {
    val themePreference: Flow<AppThemePreference>
    val outputFolderPath: Flow<String>
    val hasAcknowledgedKeyWarning: Flow<Boolean>
    val buildHistory: Flow<List<BuildHistoryItem>>
    val generatedApks: Flow<List<GeneratedApkItem>>

    suspend fun queryDocumentSummary(uriString: String): Result<DocumentFileSummary>
    fun getApkWorkspaceDir(): File
    fun createBuildWorkspace(projectId: String): BuildWorkspaceDirs
    fun cleanupTemporaryBuildWorkspace(workspace: BuildWorkspaceDirs)
    fun allocateUniqueOutputApkFile(appName: String): File
    fun allocateSigningTempFile(fileName: String): File
    fun cleanupSigningTempDir()
    suspend fun saveBuildHistoryRecord(item: BuildHistoryItem)
    suspend fun clearBuildHistory()
    suspend fun saveGeneratedApkRecord(item: GeneratedApkItem)
    suspend fun deleteGeneratedApk(id: String): Result<Unit>
    suspend fun exportApkToDocumentUri(sourceApkPath: String, destinationUriString: String): Result<Unit>
    suspend fun clearApkWorkspace()
    suspend fun clearTemporaryFiles()
    suspend fun setThemePreference(preference: AppThemePreference)
    suspend fun setOutputFolderPath(path: String)
    suspend fun setKeyWarningAcknowledged(acknowledged: Boolean)
    suspend fun clearWorkspaceCache()
}
