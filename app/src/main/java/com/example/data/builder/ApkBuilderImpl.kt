package com.example.data.builder

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import com.example.data.analyzer.ApkAnalyzerImpl
import com.example.data.apk.IconFileFormat
import com.example.data.apk.IconReplacementTarget
import com.example.data.apk.IconTargetRole
import com.example.data.apk.LauncherIconInspector
import com.example.data.icon.ImageIconManagerImpl
import com.example.domain.builder.ApkBuilder
import com.example.domain.builder.BuildProgress
import com.example.domain.model.ApkMetadata
import com.example.domain.model.BuildFailureReason
import com.example.domain.model.BuildStage
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.RebuiltApkSummary
import com.example.domain.model.SelectedIconInfo
import com.example.domain.storage.BuildWorkspaceDirs
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin streaming APK Icon Replacement & Rebuild Engine:
 * - Never modifies the user's original APK.
 * - Inspects AndroidManifest.xml, resources.arsc, and adaptive-icon XMLs.
 * - Generates density-matched legacy/round/adaptive-foreground/adaptive-background raster assets.
 * - Rebuilds APK via streaming ZipOutputStream preserving STORED alignment for resources.arsc and .so libs.
 * - Strips old META-INF v1 signature entries so output is cleanly prepared for signing.
 * - Verifies manifest references, adaptive icon XML integrity, and decoded icon bitmaps.
 */
class ApkBuilderImpl(
    private val context: Context,
    private val storageManager: StorageManager,
    private val taskRunner: ApkProcessingTaskRunner
) : ApkBuilder {

    override val isBuilderAvailableInCurrentPhase: Boolean = true

    override fun buildModifiedApk(
        apk: ApkMetadata,
        icon: SelectedIconInfo
    ): Flow<BuildProgress> = flow {
        val projectId = "build_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val workspace = storageManager.createBuildWorkspace(projectId)
        val buildLogs = StringBuilder()

        fun log(line: String) {
            buildLogs.appendLine(line)
        }

        try {
            // Stage 1: Preparing APK workspace
            emit(BuildProgress.StageUpdate(BuildStage.PREPARING_APK, "Preparing APK…"))
            log("Starting build for package=${apk.packageName}, file=${apk.fileName}")

            val sourcePrepared = prepareOriginalApkCopy(apk, workspace.originalApkFile)
            if (!sourcePrepared) {
                emit(
                    BuildProgress.Failed(
                        reason = BuildFailureReason.APK_REBUILD_FAILED,
                        userMessage = "Source APK could not be copied to the working workspace.",
                        technicalDetails = "Failed reading stagedFilePath=${apk.stagedFilePath} and uri=${apk.uriString}"
                    )
                )
                return@flow
            }

            // Copy processed icon into workspace/processed_icon/
            val processedIconFile = icon.processedIconPath?.let { File(it) }
            if (processedIconFile == null || !processedIconFile.exists() || processedIconFile.length() == 0L) {
                emit(
                    BuildProgress.Failed(
                        reason = BuildFailureReason.INVALID_RESOURCE_CONFIGURATION,
                        userMessage = "Processed icon file is missing. Please re-confirm your icon in the editor.",
                        technicalDetails = "processedIconPath=${icon.processedIconPath}"
                    )
                )
                return@flow
            }
            val workspaceIconCopy = File(workspace.processedIconDir, "source_icon_512.png")
            processedIconFile.copyTo(workspaceIconCopy, overwrite = true)

            // Stage 2: Detecting launcher icon configuration & generating replacement resources
            emit(BuildProgress.StageUpdate(BuildStage.REPLACING_ICON, "Replacing icon…"))

            val inspection = ZipFile(workspace.originalApkFile).use { zip ->
                LauncherIconInspector.inspect(zip)
            }
            log("Inspection: ${inspection.diagnosticSummary}")

            if (inspection.targets.isEmpty() ||
                (inspection.hasAdaptiveXml && inspection.adaptiveForegroundIsVectorOnly)
            ) {
                val detail = buildString {
                    appendLine(inspection.diagnosticSummary)
                    if (inspection.adaptiveForegroundIsVectorOnly) {
                        appendLine("Adaptive icon foreground uses a compiled Vector XML without raster layers; bitmap substitution would corrupt XML.")
                    }
                }
                emit(
                    BuildProgress.Failed(
                        reason = BuildFailureReason.UNSUPPORTED_ICON_STRUCTURE,
                        userMessage = "This APK uses an icon configuration that this version of APK Icon Changer cannot safely modify.",
                        technicalDetails = detail.trim()
                    )
                )
                return@flow
            }

            // Generate density-matched replacement icon files in workspace/resources/
            val replacementFiles = generateReplacementAssets(
                sourceIconFile = workspaceIconCopy,
                targets = inspection.targets,
                editOptions = icon.editOptions,
                resourcesDir = workspace.resourcesDir
            )
            if (replacementFiles.isEmpty()) {
                emit(
                    BuildProgress.Failed(
                        reason = BuildFailureReason.RESOURCE_REPLACEMENT_FAILED,
                        userMessage = "Failed to generate replacement launcher icon assets.",
                        technicalDetails = "Targets count=${inspection.targets.size}, generated=0"
                    )
                )
                return@flow
            }
            log("Generated ${replacementFiles.size} density replacement entries.")

            // Stage 3: Rebuilding APK
            emit(BuildProgress.StageUpdate(BuildStage.REBUILDING_APK, "Rebuilding APK…"))

            val unsignedWorkingApk = File(workspace.outputDir, "rebuilt_unsigned.apk")
            rebuildZipArchive(
                originalApk = workspace.originalApkFile,
                outputApk = unsignedWorkingApk,
                replacements = replacementFiles
            )
            log("Rebuilt APK size=${unsignedWorkingApk.length()} bytes")

            // Stage 4: Verifying Rebuilt Output APK
            emit(BuildProgress.StageUpdate(BuildStage.VERIFYING_APK, "Verifying APK…"))

            val verificationFailure = verifyRebuiltApk(
                rebuiltApk = unsignedWorkingApk,
                originalMetadata = apk,
                expectedReplacedPaths = replacementFiles.keys,
                adaptiveXmlPaths = inspection.adaptiveXmlPaths
            )
            if (verificationFailure != null) {
                log("Verification failed: ${verificationFailure.technicalDetails}")
                writeBuildLog(workspace, buildLogs.toString())
                emit(verificationFailure)
                return@flow
            }

            // Move verified APK to unique output file in app's built_apks/ directory
            val appLabel = apk.appName ?: apk.fileName.removeSuffix(".apk")
            val finalOutputFile = storageManager.allocateUniqueOutputApkFile(appLabel)
            copyFileStreaming(unsignedWorkingApk, finalOutputFile)

            if (!finalOutputFile.exists() || finalOutputFile.length() == 0L) {
                emit(
                    BuildProgress.Failed(
                        reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                        userMessage = "Final rebuilt APK could not be written to output storage.",
                        technicalDetails = "finalOutputFile=${finalOutputFile.absolutePath}"
                    )
                )
                return@flow
            }

            val summary = RebuiltApkSummary(
                outputApkPath = finalOutputFile.absolutePath,
                outputFileName = finalOutputFile.name,
                outputSizeBytes = finalOutputFile.length(),
                outputSizeFormatted = ApkAnalyzerImpl.formatByteSize(finalOutputFile.length()),
                appName = appLabel,
                packageName = apk.packageName.orEmpty(),
                versionName = apk.versionName,
                versionCode = apk.versionCode,
                replacedEntryCount = replacementFiles.size,
                adaptiveIconPreserved = inspection.hasAdaptiveXml,
                isUnsignedPreparedForSigning = true,
                processedIconPath = icon.processedIconPath,
                originalIconPath = apk.extractedIconPath,
                iconConsistencyWarning = inspection.consistencyWarning
            )

            // Clean temporary workspace after successful completion
            storageManager.cleanupTemporaryBuildWorkspace(workspace)

            emit(BuildProgress.StageUpdate(BuildStage.COMPLETED, "APK Ready for Signing"))
            emit(BuildProgress.Completed(summary))
        } catch (e: Exception) {
            writeBuildLog(workspace, buildLogs.appendLine("Exception: ${e.stackTraceToString()}").toString())
            emit(
                BuildProgress.Failed(
                    reason = BuildFailureReason.APK_REBUILD_FAILED,
                    userMessage = "APK could not be rebuilt cleanly.",
                    technicalDetails = "${e::class.java.simpleName}: ${e.message}"
                )
            )
        }
    }.flowOn(taskRunner.ioDispatcher)

    private fun prepareOriginalApkCopy(apk: ApkMetadata, targetOriginalCopy: File): Boolean {
        val staged = apk.stagedFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        if (staged != null) {
            copyFileStreaming(staged, targetOriginalCopy)
            return targetOriginalCopy.exists() && targetOriginalCopy.length() > 0L
        }

        return runCatching {
            val uri = Uri.parse(apk.uriString)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetOriginalCopy).use { out ->
                    val buf = ByteArray(STREAM_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                }
            }
            targetOriginalCopy.exists() && targetOriginalCopy.length() > 0L
        }.getOrDefault(false)
    }

    private fun generateReplacementAssets(
        sourceIconFile: File,
        targets: List<IconReplacementTarget>,
        editOptions: PhotoEditOptions,
        resourcesDir: File
    ): Map<String, File> {
        val baseBitmap = BitmapFactory.decodeFile(
            sourceIconFile.absolutePath,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        ) ?: return emptyMap()

        val result = LinkedHashMap<String, File>()
        // Cache generated byte arrays by (role, sizePx, format) so duplicate resolutions share work
        val renderedCache = HashMap<String, ByteArray>()

        try {
            for ((index, target) in targets.withIndex()) {
                val targetPx = targetPixelSizeForRoleAndDensity(target.role, target.densityDpi)
                val cacheKey = "${target.role.name}_${targetPx}_${target.format.name}"

                val encodedBytes = renderedCache.getOrPut(cacheKey) {
                    val renderedBitmap = when (target.role) {
                        IconTargetRole.ADAPTIVE_FOREGROUND ->
                            renderAdaptiveForegroundBitmap(baseBitmap, targetPx, editOptions)
                        IconTargetRole.ADAPTIVE_BACKGROUND ->
                            renderAdaptiveBackgroundBitmap(baseBitmap, targetPx, editOptions)
                        IconTargetRole.ROUND_LAUNCHER ->
                            renderRoundIconBitmap(baseBitmap, targetPx)
                        IconTargetRole.LEGACY_LAUNCHER ->
                            Bitmap.createScaledBitmap(baseBitmap, targetPx, targetPx, true)
                    }
                    try {
                        compressBitmapForFormat(renderedBitmap, target.format)
                    } finally {
                        if (renderedBitmap !== baseBitmap) {
                            renderedBitmap.recycle()
                        }
                    }
                }

                val outFile = File(resourcesDir, "res_entry_$index.${target.format.name.lowercase(Locale.US)}")
                outFile.writeBytes(encodedBytes)
                result[target.zipPath] = outFile
            }
        } finally {
            baseBitmap.recycle()
        }

        return result
    }

    private fun renderAdaptiveForegroundBitmap(
        source: Bitmap,
        canvasSizePx: Int,
        editOptions: PhotoEditOptions
    ): Bitmap {
        val output = Bitmap.createBitmap(canvasSizePx, canvasSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // If user/AI already framed inside ADAPTIVE_SAFE with background fill, avoid double-shrinking
        val alreadySafePadded = editOptions.shapeOption == IconShapeOption.ADAPTIVE_SAFE &&
            editOptions.backgroundOption != IconBackgroundOption.TRANSPARENT
        val safeFraction = if (alreadySafePadded) 0.92f else (66f / 108f)
        val safeZonePx = (canvasSizePx * safeFraction).toInt().coerceAtLeast(1)
        val offset = (canvasSizePx - safeZonePx) / 2f
        val scaled = Bitmap.createScaledBitmap(source, safeZonePx, safeZonePx, true)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(scaled, offset, offset, paint)
        scaled.recycle()
        return output
    }

    private fun renderAdaptiveBackgroundBitmap(
        source: Bitmap,
        canvasSizePx: Int,
        editOptions: PhotoEditOptions
    ): Bitmap {
        val output = Bitmap.createBitmap(canvasSizePx, canvasSizePx, Bitmap.Config.ARGB_8888)
        when (editOptions.backgroundOption) {
            IconBackgroundOption.WHITE -> output.eraseColor(Color.WHITE)
            IconBackgroundOption.CUSTOM -> {
                val color = ImageIconManagerImpl.parseColorSafe(editOptions.customBackgroundHex, Color.WHITE)
                output.eraseColor(color)
            }
            IconBackgroundOption.GRADIENT -> {
                val startColor = ImageIconManagerImpl.parseColorSafe(
                    editOptions.gradientStartHex,
                    Color.parseColor("#1D5CE5")
                )
                val endColor = ImageIconManagerImpl.parseColorSafe(
                    editOptions.gradientEndHex,
                    Color.parseColor("#0D7A6F")
                )
                val canvas = Canvas(output)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        canvasSizePx.toFloat(),
                        canvasSizePx.toFloat(),
                        startColor,
                        endColor,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, canvasSizePx.toFloat(), canvasSizePx.toFloat(), paint)
            }
            IconBackgroundOption.BLUR, IconBackgroundOption.SIMPLIFIED -> {
                val blurred = ImageIconManagerImpl.createBackdropBitmap(
                    source = source,
                    targetSizePx = canvasSizePx,
                    blurIntensity = editOptions.blurIntensity,
                    simplified = editOptions.backgroundOption == IconBackgroundOption.SIMPLIFIED
                )
                val canvas = Canvas(output)
                canvas.drawBitmap(blurred, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                blurred.recycle()
            }
            IconBackgroundOption.TRANSPARENT, IconBackgroundOption.ORIGINAL -> {
                val corner = source.getPixel(0, 0)
                val bgColor = if (Color.alpha(corner) >= 240) corner else Color.WHITE
                output.eraseColor(bgColor)
            }
        }
        return output
    }

    private fun renderRoundIconBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawOval(rect, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val scaled = Bitmap.createScaledBitmap(source, sizePx, sizePx, true)
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        scaled.recycle()
        return output
    }

    @Suppress("DEPRECATION")
    private fun compressBitmapForFormat(bitmap: Bitmap, format: IconFileFormat): ByteArray {
        val out = ByteArrayOutputStream()
        val compressFormat = when (format) {
            IconFileFormat.PNG -> Bitmap.CompressFormat.PNG
            IconFileFormat.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSLESS
                } else {
                    Bitmap.CompressFormat.WEBP
                }
            }
            IconFileFormat.JPEG -> Bitmap.CompressFormat.JPEG
        }
        bitmap.compress(compressFormat, 100, out)
        return out.toByteArray()
    }

    private fun rebuildZipArchive(
        originalApk: File,
        outputApk: File,
        replacements: Map<String, File>
    ) {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        ZipFile(originalApk).use { zip ->
            val countingOut = CountingOutputStream(FileOutputStream(outputApk).buffered(STREAM_BUFFER_SIZE))
            ZipOutputStream(countingOut).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val origEntry = entries.nextElement()
                    val name = origEntry.name

                    // Strip stale JAR signature files; modified APK must be cleanly unsigned until signing
                    if (isSignatureEntry(name)) continue

                    val replacementFile = replacements[name]
                    if (replacementFile != null) {
                        val newEntry = ZipEntry(name).apply {
                            method = ZipEntry.DEFLATED
                            time = origEntry.time
                        }
                        zos.putNextEntry(newEntry)
                        FileInputStream(replacementFile).use { input ->
                            streamCopy(input, zos, buffer)
                        }
                        zos.closeEntry()
                    } else if (origEntry.method == ZipEntry.STORED) {
                        // Preserve STORED entries (e.g., resources.arsc, uncompressed .so libs) with exact alignment
                        val nameBytes = name.toByteArray(Charsets.UTF_8)
                        val alignment = if (name.endsWith(".so")) 4096 else 4
                        val headerBaseOffset = countingOut.bytesWritten + 30L + nameBytes.size
                        val paddingLen = ((alignment - (headerBaseOffset % alignment)) % alignment).toInt()

                        val storedEntry = ZipEntry(name).apply {
                            method = ZipEntry.STORED
                            size = origEntry.size
                            compressedSize = origEntry.size
                            crc = origEntry.crc
                            time = origEntry.time
                            if (paddingLen > 0) {
                                extra = ByteArray(paddingLen)
                            }
                        }
                        zos.putNextEntry(storedEntry)
                        zip.getInputStream(origEntry).use { input ->
                            streamCopy(input, zos, buffer)
                        }
                        zos.closeEntry()
                    } else {
                        val deflatedEntry = ZipEntry(name).apply {
                            method = ZipEntry.DEFLATED
                            time = origEntry.time
                        }
                        zos.putNextEntry(deflatedEntry)
                        zip.getInputStream(origEntry).use { input ->
                            streamCopy(input, zos, buffer)
                        }
                        zos.closeEntry()
                    }
                }
                zos.finish()
            }
        }
    }

    private fun verifyRebuiltApk(
        rebuiltApk: File,
        originalMetadata: ApkMetadata,
        expectedReplacedPaths: Set<String>,
        adaptiveXmlPaths: List<String>
    ): BuildProgress.Failed? {
        // 1 & 2. Exists, readable, non-empty
        if (!rebuiltApk.exists() || !rebuiltApk.canRead() || rebuiltApk.length() == 0L) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: rebuilt APK file is empty or unreadable.",
                technicalDetails = "exists=${rebuiltApk.exists()}, length=${rebuiltApk.length()}"
            )
        }

        // 3, 7, 8. ZIP validity, AndroidManifest.xml, adaptive XML structure, decoded icon bitmaps, no stale signatures
        val zipCheckError = runCatching {
            ZipFile(rebuiltApk).use { zip ->
                if (zip.getEntry("AndroidManifest.xml") == null) {
                    return@use "AndroidManifest.xml missing in rebuilt APK."
                }
                val adaptiveXmlErr = LauncherIconInspector.verifyAdaptiveIconStructures(zip, adaptiveXmlPaths)
                if (adaptiveXmlErr != null) {
                    return@use adaptiveXmlErr
                }
                for (path in expectedReplacedPaths) {
                    val entry = zip.getEntry(path)
                    if (entry == null || entry.size <= 0L) {
                        return@use "Replaced icon entry missing or empty: $path"
                    }
                    val decoded = zip.getInputStream(entry).use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                    if (decoded == null || decoded.width <= 0 || decoded.height <= 0) {
                        decoded?.recycle()
                        return@use "Replaced icon entry could not be decoded as a valid image: $path"
                    }
                    decoded.recycle()
                }
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (isSignatureEntry(name)) {
                        return@use "Stale signature entry still present: $name"
                    }
                }
                null
            }
        }.getOrElse { err -> "Failed opening rebuilt ZIP: ${err.message}" }

        if (zipCheckError != null) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: APK archive or icon structure is invalid.",
                technicalDetails = zipCheckError
            )
        }

        // 4, 5, 6, 7. PackageManager archive parsing & metadata preservation
        val pkgInfo = loadPackageArchiveInfo(rebuiltApk)
        val appInfo = pkgInfo?.applicationInfo
        if (pkgInfo == null || appInfo == null || pkgInfo.packageName.isNullOrBlank()) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: Android package metadata could not be parsed.",
                technicalDetails = "PackageManager.getPackageArchiveInfo returned null or missing packageName."
            )
        }

        if (originalMetadata.packageName != null && pkgInfo.packageName != originalMetadata.packageName) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: package name mismatch.",
                technicalDetails = "expected=${originalMetadata.packageName}, actual=${pkgInfo.packageName}"
            )
        }

        appInfo.sourceDir = rebuiltApk.absolutePath
        appInfo.publicSourceDir = rebuiltApk.absolutePath
        val pm = context.packageManager

        val rebuiltVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        if (originalMetadata.versionCode != null && rebuiltVersionCode != originalMetadata.versionCode) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: version code changed unexpectedly.",
                technicalDetails = "expected=${originalMetadata.versionCode}, actual=$rebuiltVersionCode"
            )
        }

        if (originalMetadata.versionName != null && pkgInfo.versionName != originalMetadata.versionName) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: version name changed unexpectedly.",
                technicalDetails = "expected=${originalMetadata.versionName}, actual=${pkgInfo.versionName}"
            )
        }

        val rebuiltAppName = runCatching {
            val hasExplicitLabel = appInfo.labelRes != 0 || appInfo.nonLocalizedLabel != null
            if (hasExplicitLabel) appInfo.loadLabel(pm).toString().trim() else null
        }.getOrNull()

        if (originalMetadata.appName != null && rebuiltAppName != originalMetadata.appName) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: application name changed unexpectedly.",
                technicalDetails = "expected=${originalMetadata.appName}, actual=$rebuiltAppName"
            )
        }

        // Verify launcher icon loads cleanly from rebuilt APK
        val iconLoaded = runCatching {
            appInfo.loadIcon(pm) != null
        }.getOrDefault(false)
        if (!iconLoaded) {
            return BuildProgress.Failed(
                reason = BuildFailureReason.OUTPUT_VERIFICATION_FAILED,
                userMessage = "Output verification failed: replaced launcher icon could not be loaded.",
                technicalDetails = "applicationInfo.loadIcon(pm) failed on rebuilt APK."
            )
        }

        return null
    }

    private fun loadPackageArchiveInfo(apkFile: File): PackageInfo? {
        val pm = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA).toLong()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA
                )
            }
        }.getOrNull()
    }

    private fun writeBuildLog(workspace: BuildWorkspaceDirs, content: String) {
        runCatching {
            File(workspace.buildLogDir, "build.log").writeText(content, Charsets.UTF_8)
        }
    }

    private fun copyFileStreaming(src: File, dst: File) {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { out ->
                streamCopy(input, out, buf)
                out.flush()
            }
        }
    }

    private fun streamCopy(input: java.io.InputStream, output: OutputStream, buffer: ByteArray) {
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 65_536

        fun isSignatureEntry(entryName: String): Boolean {
            val upper = entryName.uppercase(Locale.US)
            if (!upper.startsWith("META-INF/")) return false
            return upper == "META-INF/MANIFEST.MF" ||
                upper.endsWith(".SF") ||
                upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") ||
                upper.endsWith(".EC")
        }

        fun targetPixelSizeForRoleAndDensity(role: IconTargetRole, densityDpi: Int): Int {
            val baseDp = when (role) {
                IconTargetRole.ADAPTIVE_FOREGROUND,
                IconTargetRole.ADAPTIVE_BACKGROUND -> 108
                IconTargetRole.LEGACY_LAUNCHER,
                IconTargetRole.ROUND_LAUNCHER -> 48
            }
            val scale = when {
                densityDpi <= 0 -> 4.0f // nodpi / unspecified -> crisp xxxhdpi
                densityDpi <= 120 -> 0.75f // ldpi
                densityDpi <= 160 -> 1.0f // mdpi
                densityDpi <= 240 -> 1.5f // hdpi
                densityDpi <= 320 -> 2.0f // xhdpi
                densityDpi <= 480 -> 3.0f // xxhdpi
                else -> 4.0f // xxxhdpi / anydpi
            }
            return (baseDp * scale).toInt().coerceIn(36, 512)
        }

        fun computeAlignedExtraPadding(currentOffset: Long, entryNameBytesLen: Int, alignment: Int): Int {
            val headerBaseOffset = currentOffset + 30L + entryNameBytesLen
            return ((alignment - (headerBaseOffset % alignment)) % alignment).toInt()
        }
    }
}
