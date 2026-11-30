package com.example.data.analyzer

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import com.example.domain.analyzer.ApkAnalysisOutcome
import com.example.domain.analyzer.ApkAnalyzer
import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkSuitabilityStatus
import com.example.domain.model.ApkValidationStatus
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile

class ApkAnalyzerImpl(
    private val context: Context,
    private val storageManager: StorageManager,
    private val taskRunner: ApkProcessingTaskRunner
) : ApkAnalyzer {

    override val isAnalysisSupportedInCurrentPhase: Boolean = true

    override suspend fun analyzeApk(uriString: String): ApkAnalysisOutcome =
        taskRunner.runIoTask {
            val uri = try {
                Uri.parse(uriString)
            } catch (_: Exception) {
                return@runIoTask ApkAnalysisOutcome.Failure(
                    status = ApkValidationStatus.FILE_UNAVAILABLE,
                    reasonMessage = "File unavailable"
                )
            }

            // 1. Query document metadata safely
            val docSummary = storageManager.queryDocumentSummary(uriString).getOrElse { error ->
                return@runIoTask mapExceptionToOutcome(error)
            }

            if (!hasApkExtension(docSummary.displayName)) {
                return@runIoTask ApkAnalysisOutcome.Failure(
                    status = ApkValidationStatus.INVALID_APK,
                    reasonMessage = "Invalid APK"
                )
            }

            // 2. Verify readable stream & ZIP local file header before staging
            val workspaceDir = storageManager.getApkWorkspaceDir()
            storageManager.clearApkWorkspace()
            val stagedFile = File(workspaceDir, STAGED_APK_FILENAME)

            val streamResult = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val header = ByteArray(4)
                    val headerRead = readFully(input, header)
                    if (headerRead < 4 || !isZipMagicHeader(header)) {
                        return@runIoTask ApkAnalysisOutcome.Failure(
                            status = ApkValidationStatus.INVALID_APK,
                            reasonMessage = "Invalid APK"
                        )
                    }

                    FileOutputStream(stagedFile).use { output ->
                        output.write(header, 0, headerRead)
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        while (true) {
                            val bytesRead = input.read(buffer)
                            if (bytesRead <= 0) break
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                } ?: return@runIoTask ApkAnalysisOutcome.Failure(
                    status = ApkValidationStatus.FILE_UNAVAILABLE,
                    reasonMessage = "File unavailable"
                )
            }

            streamResult.onFailure { error ->
                stagedFile.delete()
                return@runIoTask mapExceptionToOutcome(error)
            }

            if (!stagedFile.exists() || stagedFile.length() == 0L) {
                stagedFile.delete()
                return@runIoTask ApkAnalysisOutcome.Failure(
                    status = ApkValidationStatus.FILE_UNAVAILABLE,
                    reasonMessage = "File unavailable"
                )
            }

            // 3. Validate ZIP structure & AndroidManifest.xml without loading APK into RAM
            val structureValidation = taskRunner.runCpuTask {
                validateZipStructure(stagedFile)
            }
            if (structureValidation != null) {
                stagedFile.delete()
                return@runIoTask structureValidation
            }

            // 4. Parse APK metadata & current launcher icon via Android PackageManager
            val packageInfo = loadPackageArchiveInfo(stagedFile)
            val appInfo = packageInfo?.applicationInfo
            val packageName = packageInfo?.packageName?.takeIf { it.isNotBlank() }

            if (packageInfo == null || appInfo == null || packageName == null) {
                val isSplit = packageInfo?.splitNames?.isNotEmpty() == true
                stagedFile.delete()
                return@runIoTask if (isSplit) {
                    ApkAnalysisOutcome.Failure(
                        status = ApkValidationStatus.UNSUPPORTED_APK,
                        reasonMessage = "This APK format is currently unsupported."
                    )
                } else {
                    ApkAnalysisOutcome.Failure(
                        status = ApkValidationStatus.CORRUPTED_APK,
                        reasonMessage = "APK could not be read"
                    )
                }
            }

            // Critical: point sourceDir/publicSourceDir to staged file so label & icon resolve
            appInfo.sourceDir = stagedFile.absolutePath
            appInfo.publicSourceDir = stagedFile.absolutePath

            val pm = context.packageManager

            val appName = runCatching {
                val hasExplicitLabel = appInfo.labelRes != 0 || appInfo.nonLocalizedLabel != null
                if (hasExplicitLabel) {
                    appInfo.loadLabel(pm).toString().trim().takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }.getOrNull()

            val versionName = packageInfo.versionName?.trim()?.takeIf { it.isNotEmpty() }
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }

            val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                appInfo.minSdkVersion.takeIf { it > 0 }
            } else {
                null
            }
            val targetSdk = appInfo.targetSdkVersion.takeIf { it > 0 }

            val actualSizeBytes = if (docSummary.sizeBytes > 0L) {
                docSummary.sizeBytes
            } else {
                stagedFile.length()
            }

            // 5. Extract & persist bounded icon preview (max 192x192 PNG)
            val iconExtraction = extractAndSaveLauncherIcon(
                pm = pm,
                packageInfo = packageInfo,
                workspaceDir = workspaceDir
            )

            val suitability = when {
                iconExtraction.isAdaptive -> ApkSuitabilityStatus.SUITABLE_ADAPTIVE
                iconExtraction.iconPath != null -> ApkSuitabilityStatus.SUITABLE
                else -> ApkSuitabilityStatus.NO_ICON_RESOURCE
            }

            ApkAnalysisOutcome.Success(
                ApkMetadata(
                    uriString = uriString,
                    stagedFilePath = stagedFile.absolutePath,
                    fileName = docSummary.displayName,
                    apkSizeBytes = actualSizeBytes,
                    formattedSize = formatByteSize(actualSizeBytes),
                    appName = appName,
                    packageName = packageName,
                    versionName = versionName,
                    versionCode = versionCode,
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    extractedIconPath = iconExtraction.iconPath,
                    isAdaptiveIcon = iconExtraction.isAdaptive,
                    hasCurrentIcon = iconExtraction.iconPath != null,
                    isAnalyzed = true,
                    suitability = suitability
                )
            )
        }

    private fun validateZipStructure(stagedFile: File): ApkAnalysisOutcome.Failure? {
        return try {
            ZipFile(stagedFile).use { zip ->
                if (zip.getEntry("BundleConfig.pb") != null ||
                    zip.getEntry("base/manifest/AndroidManifest.xml") != null
                ) {
                    return ApkAnalysisOutcome.Failure(
                        status = ApkValidationStatus.UNSUPPORTED_APK,
                        reasonMessage = "This APK format is currently unsupported."
                    )
                }

                if (zip.getEntry("AndroidManifest.xml") == null) {
                    return ApkAnalysisOutcome.Failure(
                        status = ApkValidationStatus.INVALID_APK,
                        reasonMessage = "Invalid APK"
                    )
                }
                null
            }
        } catch (_: ZipException) {
            ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.CORRUPTED_APK,
                reasonMessage = "APK could not be read"
            )
        } catch (_: IOException) {
            ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.CORRUPTED_APK,
                reasonMessage = "APK could not be read"
            )
        }
    }

    private fun loadPackageArchiveInfo(stagedFile: File): PackageInfo? {
        val pm = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    stagedFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA).toLong()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    stagedFile.absolutePath,
                    PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA
                )
            }
        }.getOrNull()
    }

    private data class IconExtractionResult(
        val iconPath: String?,
        val isAdaptive: Boolean
    )

    private fun extractAndSaveLauncherIcon(
        pm: PackageManager,
        packageInfo: PackageInfo,
        workspaceDir: File
    ): IconExtractionResult {
        val appInfo = packageInfo.applicationInfo ?: return IconExtractionResult(null, false)
        if (appInfo.icon == 0) {
            return IconExtractionResult(null, false)
        }

        val drawable: Drawable = runCatching {
            appInfo.loadIcon(pm)
        }.getOrNull() ?: return IconExtractionResult(null, false)

        val isAdaptive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            drawable is AdaptiveIconDrawable

        val iconFile = File(workspaceDir, EXTRACTED_ICON_FILENAME)
        var bitmap: Bitmap? = null
        return try {
            bitmap = drawableToBoundedBitmap(drawable, ICON_PREVIEW_MAX_PX)
            FileOutputStream(iconFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            IconExtractionResult(iconPath = iconFile.absolutePath, isAdaptive = isAdaptive)
        } catch (_: Exception) {
            iconFile.delete()
            IconExtractionResult(iconPath = null, isAdaptive = isAdaptive)
        } finally {
            bitmap?.recycle()
        }
    }

    private fun drawableToBoundedBitmap(drawable: Drawable, maxSizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            if (src.width <= maxSizePx && src.height <= maxSizePx && src.width > 0 && src.height > 0) {
                return src.copy(Bitmap.Config.ARGB_8888, false)
            }
        }

        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxSizePx
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxSizePx
        val scale = minOf(
            maxSizePx.toFloat() / intrinsicW.toFloat(),
            maxSizePx.toFloat() / intrinsicH.toFloat(),
            1.0f
        )
        val targetW = (intrinsicW * scale).toInt().coerceIn(48, maxSizePx)
        val targetH = (intrinsicH * scale).toInt().coerceIn(48, maxSizePx)

        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun mapExceptionToOutcome(error: Throwable): ApkAnalysisOutcome.Failure {
        return when (error) {
            is SecurityException -> ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.ACCESS_ERROR,
                reasonMessage = "Unable to access the selected file."
            )
            is FileNotFoundException -> ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.FILE_UNAVAILABLE,
                reasonMessage = "File unavailable"
            )
            is IOException -> ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.CORRUPTED_APK,
                reasonMessage = "APK could not be read"
            )
            else -> ApkAnalysisOutcome.Failure(
                status = ApkValidationStatus.FILE_UNAVAILABLE,
                reasonMessage = "File unavailable"
            )
        }
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read == -1) break
            offset += read
        }
        return offset
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 65_536
        private const val ICON_PREVIEW_MAX_PX = 192
        private const val STAGED_APK_FILENAME = "staged_target.apk"
        private const val EXTRACTED_ICON_FILENAME = "current_icon.png"

        fun hasApkExtension(fileName: String): Boolean {
            return fileName.trim().lowercase(Locale.US).endsWith(".apk")
        }

        fun isZipMagicHeader(bytes: ByteArray): Boolean {
            return bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() &&
                bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() &&
                bytes[3] == 0x04.toByte()
        }

        fun formatByteSize(bytes: Long): String {
            if (bytes <= 0L) return "Not available"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            return when {
                mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
                kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
                else -> "$bytes B"
            }
        }
    }
}
