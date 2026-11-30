package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppThemePreference
import com.example.domain.model.BuildHistoryItem
import com.example.domain.model.GeneratedApkItem
import com.example.domain.storage.BuildWorkspaceDirs
import com.example.domain.storage.DocumentFileSummary
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "apk_icon_changer_settings"
)

class StorageManagerImpl(
    private val context: Context,
    private val taskRunner: ApkProcessingTaskRunner
) : StorageManager {

    private object Keys {
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val OUTPUT_FOLDER = stringPreferencesKey("output_folder")
        val KEY_WARNING_ACKNOWLEDGED = booleanPreferencesKey("key_warning_acknowledged")
    }

    private val historyFile: File
        get() = File(context.filesDir, HISTORY_JSON_FILENAME)

    private val historyIconsDir: File
        get() = File(context.filesDir, HISTORY_ICONS_DIR).apply { if (!exists()) mkdirs() }

    private val generatedApksFile: File
        get() = File(context.filesDir, GENERATED_APKS_JSON_FILENAME)

    private val generatedIconsDir: File
        get() = File(context.filesDir, GENERATED_ICONS_DIR).apply { if (!exists()) mkdirs() }

    private val builtApksDir: File
        get() = File(context.filesDir, BUILT_APKS_DIR).apply { if (!exists()) mkdirs() }

    private val signingTempDir: File
        get() = File(context.cacheDir, SIGNING_TEMP_DIR).apply { if (!exists()) mkdirs() }

    private val _buildHistory = MutableStateFlow(loadHistoryFromDisk())
    override val buildHistory: Flow<List<BuildHistoryItem>> = _buildHistory.asStateFlow()

    private val _generatedApks = MutableStateFlow(loadGeneratedApksFromDisk())
    override val generatedApks: Flow<List<GeneratedApkItem>> = _generatedApks.asStateFlow()

    override val themePreference: Flow<AppThemePreference> =
        context.settingsDataStore.data.map { prefs ->
            when (prefs[Keys.THEME_PREFERENCE]) {
                AppThemePreference.DARK.name -> AppThemePreference.DARK
                AppThemePreference.SYSTEM.name -> AppThemePreference.SYSTEM
                else -> AppThemePreference.LIGHT
            }
        }

    override val outputFolderPath: Flow<String> =
        context.settingsDataStore.data.map { prefs ->
            prefs[Keys.OUTPUT_FOLDER] ?: DEFAULT_OUTPUT_FOLDER
        }

    override val hasAcknowledgedKeyWarning: Flow<Boolean> =
        context.settingsDataStore.data.map { prefs ->
            prefs[Keys.KEY_WARNING_ACKNOWLEDGED] ?: false
        }

    override suspend fun queryDocumentSummary(uriString: String): Result<DocumentFileSummary> =
        taskRunner.runIoTask {
            runCatching {
                val uri = Uri.parse(uriString)
                var displayName: String? = null
                var sizeBytes = -1L

                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                } ?: throw FileNotFoundException("Selected document is unavailable.")

                val resolvedName = displayName?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment?.substringAfterLast('/')
                    ?: "selected.apk"

                DocumentFileSummary(
                    displayName = resolvedName,
                    sizeBytes = sizeBytes.coerceAtLeast(0L)
                )
            }
        }

    override fun getApkWorkspaceDir(): File {
        val dir = File(context.cacheDir, WORKSPACE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    override fun createBuildWorkspace(projectId: String): BuildWorkspaceDirs {
        val safeId = sanitizeFileSegment(projectId)
        val root = File(File(context.cacheDir, BUILD_WORKSPACES_ROOT), safeId).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val processedIconDir = File(root, "processed_icon").apply { mkdirs() }
        val workingDir = File(root, "working").apply { mkdirs() }
        val resourcesDir = File(root, "resources").apply { mkdirs() }
        val outputDir = File(root, "output").apply { mkdirs() }
        val buildLogDir = File(root, "build_log").apply { mkdirs() }

        return BuildWorkspaceDirs(
            rootDir = root,
            originalApkFile = File(root, "original.apk"),
            processedIconDir = processedIconDir,
            workingDir = workingDir,
            resourcesDir = resourcesDir,
            outputDir = outputDir,
            buildLogDir = buildLogDir
        )
    }

    override fun cleanupTemporaryBuildWorkspace(workspace: BuildWorkspaceDirs) {
        workspace.rootDir.deleteRecursively()
    }

    override fun allocateUniqueOutputApkFile(appName: String): File {
        val base = sanitizeFileSegment(appName).ifBlank { "App" }
        return allocateUniqueFileInDir(builtApksDir, base)
    }

    override fun allocateSigningTempFile(fileName: String): File {
        val safe = sanitizeFileSegment(fileName.substringBeforeLast('.')).ifBlank { "tmp" }
        return File(signingTempDir, "${safe}_${System.currentTimeMillis()}.apk")
    }

    override fun cleanupSigningTempDir() {
        val dir = File(context.cacheDir, SIGNING_TEMP_DIR)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    override suspend fun saveBuildHistoryRecord(item: BuildHistoryItem) {
        taskRunner.runIoTask {
            val persistedOriginalIcon = item.originalIconPath?.let { src ->
                copyIconThumbnail(src, historyIconsDir, "${item.id}_orig.png")
            }
            val persistedNewIcon = item.newIconPath?.let { src ->
                copyIconThumbnail(src, historyIconsDir, "${item.id}_new.png")
            }

            val persistedItem = item.copy(
                originalIconPath = persistedOriginalIcon ?: item.originalIconPath,
                newIconPath = persistedNewIcon ?: item.newIconPath
            )

            val updated = listOf(persistedItem) + _buildHistory.value.filterNot { it.id == item.id }
            writeHistoryToDisk(updated)
            _buildHistory.value = updated
        }
    }

    override suspend fun clearBuildHistory() {
        taskRunner.runIoTask {
            if (historyFile.exists()) historyFile.delete()
            if (historyIconsDir.exists()) historyIconsDir.deleteRecursively()
            _buildHistory.value = emptyList()
        }
    }

    override suspend fun saveGeneratedApkRecord(item: GeneratedApkItem) {
        taskRunner.runIoTask {
            val persistedIcon = item.iconPath?.let { src ->
                copyIconThumbnail(src, generatedIconsDir, "${item.id}_icon.png")
            }
            val persistedOriginalIcon = item.originalIconPath?.let { src ->
                copyIconThumbnail(src, generatedIconsDir, "${item.id}_orig_icon.png")
            }
            val persistedItem = item.copy(
                iconPath = persistedIcon ?: item.iconPath,
                originalIconPath = persistedOriginalIcon ?: item.originalIconPath
            )
            val updated = listOf(persistedItem) +
                _generatedApks.value.filterNot {
                    it.id == item.id || it.outputApkPath == item.outputApkPath
                }
            writeGeneratedApksToDisk(updated)
            _generatedApks.value = updated
        }
    }

    override suspend fun deleteGeneratedApk(id: String): Result<Unit> = taskRunner.runIoTask {
        runCatching {
            val existing = _generatedApks.value.firstOrNull { it.id == id }
                ?: return@runCatching

            // Strictly confine deletion to our app's built_apks directory; never touch original APKs
            val baseCanonical = builtApksDir.canonicalPath + File.separator
            val targetFile = File(existing.outputApkPath)
            if (targetFile.exists() && targetFile.canonicalPath.startsWith(baseCanonical)) {
                targetFile.delete()
            }

            val iconsBase = generatedIconsDir.canonicalPath + File.separator
            listOfNotNull(existing.iconPath, existing.originalIconPath).forEach { iconPath ->
                val iconFile = File(iconPath)
                if (iconFile.exists() && iconFile.canonicalPath.startsWith(iconsBase)) {
                    iconFile.delete()
                }
            }

            val updated = _generatedApks.value.filterNot { it.id == id }
            writeGeneratedApksToDisk(updated)
            _generatedApks.value = updated
        }
    }

    override suspend fun exportApkToDocumentUri(
        sourceApkPath: String,
        destinationUriString: String
    ): Result<Unit> = taskRunner.runIoTask {
        runCatching {
            val src = File(sourceApkPath)
            if (!src.exists() || !src.canRead() || src.length() == 0L) {
                throw FileNotFoundException("Generated APK is no longer available.")
            }
            val destUri = Uri.parse(destinationUriString)
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                val buf = ByteArray(STREAM_BUFFER_SIZE)
                FileInputStream(src).use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                }
            } ?: throw IOException("Unable to open destination output stream.")
            Unit
        }
    }

    override suspend fun clearApkWorkspace() {
        clearTemporaryFiles()
    }

    override suspend fun clearTemporaryFiles() {
        taskRunner.runIoTask {
            val dir = File(context.cacheDir, WORKSPACE_DIR_NAME)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.deleteRecursively() }
            }
            val buildsRoot = File(context.cacheDir, BUILD_WORKSPACES_ROOT)
            if (buildsRoot.exists()) {
                buildsRoot.deleteRecursively()
            }
            val signTmp = File(context.cacheDir, SIGNING_TEMP_DIR)
            if (signTmp.exists()) {
                signTmp.deleteRecursively()
            }
        }
    }

    override suspend fun setThemePreference(preference: AppThemePreference) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.THEME_PREFERENCE] = preference.name
        }
    }

    override suspend fun setOutputFolderPath(path: String) {
        val sanitized = path.trim().ifBlank { DEFAULT_OUTPUT_FOLDER }
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.OUTPUT_FOLDER] = sanitized
        }
    }

    override suspend fun setKeyWarningAcknowledged(acknowledged: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.KEY_WARNING_ACKNOWLEDGED] = acknowledged
        }
    }

    override suspend fun clearWorkspaceCache() {
        clearTemporaryFiles()
    }

    private fun copyIconThumbnail(sourcePath: String, targetDir: File, targetName: String): String? {
        return runCatching {
            val src = File(sourcePath)
            if (!src.exists() || src.length() == 0L) return null
            val dst = File(targetDir, targetName)
            src.copyTo(dst, overwrite = true)
            dst.absolutePath
        }.getOrNull()
    }

    private fun loadHistoryFromDisk(): List<BuildHistoryItem> {
        return runCatching {
            if (!historyFile.exists()) return emptyList()
            val raw = historyFile.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        BuildHistoryItem(
                            id = obj.optString("id"),
                            appName = obj.optString("appName"),
                            packageName = obj.optString("packageName"),
                            originalIconPath = obj.optString("originalIconPath").takeIf { it.isNotBlank() },
                            newIconPath = obj.optString("newIconPath").takeIf { it.isNotBlank() },
                            outputApkName = obj.optString("outputApkName"),
                            apkSizeFormatted = obj.optString("apkSizeFormatted"),
                            timestampFormatted = obj.optString("timestampFormatted"),
                            outputLocation = obj.optString("outputLocation"),
                            buildStatus = obj.optString("buildStatus", "Signed & Verified"),
                            technicalDetails = obj.optString("technicalDetails").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeHistoryToDisk(items: List<BuildHistoryItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("appName", item.appName)
                put("packageName", item.packageName)
                put("originalIconPath", item.originalIconPath ?: "")
                put("newIconPath", item.newIconPath ?: "")
                put("outputApkName", item.outputApkName)
                put("apkSizeFormatted", item.apkSizeFormatted)
                put("timestampFormatted", item.timestampFormatted)
                put("outputLocation", item.outputLocation)
                put("buildStatus", item.buildStatus)
                put("technicalDetails", item.technicalDetails ?: "")
            }
            arr.put(obj)
        }
        historyFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun loadGeneratedApksFromDisk(): List<GeneratedApkItem> {
        return runCatching {
            if (!generatedApksFile.exists()) return emptyList()
            val raw = generatedApksFile.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("outputApkPath")
                    if (path.isNotBlank() && File(path).exists()) {
                        add(
                            GeneratedApkItem(
                                id = obj.optString("id"),
                                appName = obj.optString("appName"),
                                packageName = obj.optString("packageName"),
                                versionName = obj.optString("versionName").takeIf { it.isNotBlank() },
                                iconPath = obj.optString("iconPath").takeIf { it.isNotBlank() },
                                originalIconPath = obj.optString("originalIconPath").takeIf { it.isNotBlank() },
                                outputApkPath = path,
                                outputFileName = obj.optString("outputFileName"),
                                apkSizeBytes = obj.optLong("apkSizeBytes"),
                                apkSizeFormatted = obj.optString("apkSizeFormatted"),
                                createdAtFormatted = obj.optString("createdAtFormatted"),
                                statusLabel = obj.optString("statusLabel", "Signed • Verified"),
                                isSigned = obj.optBoolean("isSigned", true),
                                isVerified = obj.optBoolean("isVerified", true)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeGeneratedApksToDisk(items: List<GeneratedApkItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("appName", item.appName)
                put("packageName", item.packageName)
                put("versionName", item.versionName ?: "")
                put("iconPath", item.iconPath ?: "")
                put("originalIconPath", item.originalIconPath ?: "")
                put("outputApkPath", item.outputApkPath)
                put("outputFileName", item.outputFileName)
                put("apkSizeBytes", item.apkSizeBytes)
                put("apkSizeFormatted", item.apkSizeFormatted)
                put("createdAtFormatted", item.createdAtFormatted)
                put("statusLabel", item.statusLabel)
                put("isSigned", item.isSigned)
                put("isVerified", item.isVerified)
            }
            arr.put(obj)
        }
        generatedApksFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    companion object {
        const val DEFAULT_OUTPUT_FOLDER = "Documents/APKIconChanger"
        const val WORKSPACE_DIR_NAME = "apk_workspace"
        const val BUILD_WORKSPACES_ROOT = "apk_build_workspaces"
        private const val SIGNING_TEMP_DIR = "apk_signing_tmp"
        private const val BUILT_APKS_DIR = "built_apks"
        private const val HISTORY_ICONS_DIR = "history_icons"
        private const val GENERATED_ICONS_DIR = "generated_icons"
        private const val HISTORY_JSON_FILENAME = "build_history.json"
        private const val GENERATED_APKS_JSON_FILENAME = "generated_apks.json"
        private const val STREAM_BUFFER_SIZE = 65_536

        fun sanitizeFileSegment(raw: String): String {
            return raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .replace(Regex("_+"), "_")
                .trim('_')
                .take(48)
        }

        fun allocateUniqueFileInDir(dir: File, sanitizedBaseName: String): File {
            val base = sanitizedBaseName.ifBlank { "App" }
            val first = File(dir, "${base}_custom_icon.apk")
            if (!first.exists()) return first

            var counter = 2
            while (true) {
                val candidate = File(dir, "${base}_custom_icon_${counter}.apk")
                if (!candidate.exists()) return candidate
                counter++
            }
        }
    }
}
