package com.example.data.apk

import java.util.Locale
import java.util.zip.ZipFile

enum class IconTargetRole {
    LEGACY_LAUNCHER,
    ROUND_LAUNCHER,
    ADAPTIVE_FOREGROUND,
    ADAPTIVE_BACKGROUND
}

enum class IconFileFormat {
    PNG,
    WEBP,
    JPEG
}

data class IconReplacementTarget(
    val zipPath: String,
    val densityDpi: Int,
    val role: IconTargetRole,
    val format: IconFileFormat
)

data class LauncherIconInspection(
    val packageName: String?,
    val targets: List<IconReplacementTarget>,
    val adaptiveXmlPaths: List<String> = emptyList(),
    val hasAdaptiveXml: Boolean,
    val adaptiveForegroundIsVectorOnly: Boolean,
    val hasUnmodifiableAuxiliaryLayers: Boolean = false,
    val consistencyWarning: String? = null,
    val diagnosticSummary: String
)

/**
 * Inspects an APK's AndroidManifest.xml, resources.arsc, and adaptive icon XMLs
 * to pinpoint exact replaceable launcher icon resource paths safely.
 */
object LauncherIconInspector {

    fun inspect(zip: ZipFile): LauncherIconInspection {
        val manifestEntry = zip.getEntry("AndroidManifest.xml")
            ?: return LauncherIconInspection(
                packageName = null,
                targets = emptyList(),
                hasAdaptiveXml = false,
                adaptiveForegroundIsVectorOnly = false,
                diagnosticSummary = "AndroidManifest.xml missing."
            )

        val manifestBytes = zip.getInputStream(manifestEntry).use { it.readBytes() }
        val manifestRefs = AxmlManifestParser.parseManifestIconRefs(manifestBytes)
            ?: return LauncherIconInspection(
                packageName = null,
                targets = emptyList(),
                hasAdaptiveXml = false,
                adaptiveForegroundIsVectorOnly = false,
                diagnosticSummary = "Failed to parse binary AndroidManifest.xml."
            )

        val rootResIds = (
            listOfNotNull(manifestRefs.iconResId, manifestRefs.roundIconResId) +
                manifestRefs.activityIconResIds +
                manifestRefs.activityRoundIconResIds
            ).toSet()

        if (rootResIds.isEmpty()) {
            return LauncherIconInspection(
                packageName = manifestRefs.packageName,
                targets = emptyList(),
                hasAdaptiveXml = false,
                adaptiveForegroundIsVectorOnly = false,
                diagnosticSummary = "No android:icon or android:roundIcon resource reference found in manifest."
            )
        }

        val arscEntry = zip.getEntry("resources.arsc")
            ?: return LauncherIconInspection(
                packageName = manifestRefs.packageName,
                targets = emptyList(),
                hasAdaptiveXml = false,
                adaptiveForegroundIsVectorOnly = false,
                diagnosticSummary = "resources.arsc missing."
            )

        val arscBytes = zip.getInputStream(arscEntry).use { it.readBytes() }
        val directResolved = ArscResourceParser.resolveFilePathsForResources(arscBytes, rootResIds)

        val targets = mutableListOf<IconReplacementTarget>()
        val adaptiveXmlPaths = mutableListOf<String>()
        val roundIdSet = buildSet {
            manifestRefs.roundIconResId?.let { add(it) }
            addAll(manifestRefs.activityRoundIconResIds)
        }

        for (entry in directResolved) {
            val role = if (entry.resId in roundIdSet) {
                IconTargetRole.ROUND_LAUNCHER
            } else {
                IconTargetRole.LEGACY_LAUNCHER
            }
            val fmt = detectImageFormat(entry.zipPath)
            if (fmt != null && zip.getEntry(entry.zipPath) != null) {
                targets.add(
                    IconReplacementTarget(
                        zipPath = entry.zipPath,
                        densityDpi = entry.densityDpi,
                        role = role,
                        format = fmt
                    )
                )
            } else if (entry.zipPath.lowercase(Locale.US).endsWith(".xml") &&
                zip.getEntry(entry.zipPath) != null
            ) {
                adaptiveXmlPaths.add(entry.zipPath)
            }
        }

        var hasAdaptiveXml = false
        var vectorOnlyForeground = false
        var unmodifiableAuxLayers = false
        val adaptiveForegroundIds = mutableSetOf<Int>()
        val adaptiveBackgroundIds = mutableSetOf<Int>()
        val validAdaptiveXmlPaths = mutableListOf<String>()

        for (xmlPath in adaptiveXmlPaths.distinct()) {
            val zipEntry = zip.getEntry(xmlPath) ?: continue
            val xmlBytes = zip.getInputStream(zipEntry).use { it.readBytes() }
            val adaptiveRefs = AxmlManifestParser.parseAdaptiveIconXml(xmlBytes)
            if (adaptiveRefs != null && adaptiveRefs.isAdaptiveIconXml) {
                hasAdaptiveXml = true
                validAdaptiveXmlPaths.add(xmlPath)
                adaptiveRefs.foregroundResId?.let { adaptiveForegroundIds.add(it) }
                adaptiveRefs.backgroundResId?.let { adaptiveBackgroundIds.add(it) }
                if (adaptiveRefs.monochromeResId != null) {
                    unmodifiableAuxLayers = true
                }
            }
        }

        if (adaptiveForegroundIds.isNotEmpty()) {
            val fgResolved = ArscResourceParser.resolveFilePathsForResources(
                arscBytes,
                adaptiveForegroundIds
            )
            val nestedResIds = mutableSetOf<Int>()
            var foundVectorTag = false

            for (fgEntry in fgResolved) {
                val fmt = detectImageFormat(fgEntry.zipPath)
                if (fmt != null && zip.getEntry(fgEntry.zipPath) != null) {
                    targets.add(
                        IconReplacementTarget(
                            zipPath = fgEntry.zipPath,
                            densityDpi = fgEntry.densityDpi,
                            role = IconTargetRole.ADAPTIVE_FOREGROUND,
                            format = fmt
                        )
                    )
                } else if (fgEntry.zipPath.lowercase(Locale.US).endsWith(".xml") &&
                    zip.getEntry(fgEntry.zipPath) != null
                ) {
                    val nestedBytes = zip.getInputStream(zip.getEntry(fgEntry.zipPath)).use {
                        it.readBytes()
                    }
                    val nestedInfo = AxmlManifestParser.parseNestedIconXml(nestedBytes)
                    if (nestedInfo?.rootTag == "vector" || nestedInfo?.rootTag == "animated-vector") {
                        foundVectorTag = true
                    } else if (nestedInfo != null && nestedInfo.drawableResIds.isNotEmpty()) {
                        nestedResIds.addAll(nestedInfo.drawableResIds)
                    }
                }
            }

            if (nestedResIds.isNotEmpty()) {
                val nestedResolved = ArscResourceParser.resolveFilePathsForResources(
                    arscBytes,
                    nestedResIds
                )
                for (nEntry in nestedResolved) {
                    val fmt = detectImageFormat(nEntry.zipPath)
                    if (fmt != null && zip.getEntry(nEntry.zipPath) != null) {
                        targets.add(
                            IconReplacementTarget(
                                zipPath = nEntry.zipPath,
                                densityDpi = nEntry.densityDpi,
                                role = IconTargetRole.ADAPTIVE_FOREGROUND,
                                format = fmt
                            )
                        )
                    }
                }
            }

            val hasAdaptiveFgRaster = targets.any { it.role == IconTargetRole.ADAPTIVE_FOREGROUND }
            if (hasAdaptiveXml && !hasAdaptiveFgRaster && foundVectorTag) {
                vectorOnlyForeground = true
            }
        }

        // Also update raster adaptive <background> bitmaps if present so old background art doesn't bleed through
        if (adaptiveBackgroundIds.isNotEmpty()) {
            val bgResolved = ArscResourceParser.resolveFilePathsForResources(
                arscBytes,
                adaptiveBackgroundIds
            )
            for (bgEntry in bgResolved) {
                val fmt = detectImageFormat(bgEntry.zipPath)
                if (fmt != null && zip.getEntry(bgEntry.zipPath) != null) {
                    targets.add(
                        IconReplacementTarget(
                            zipPath = bgEntry.zipPath,
                            densityDpi = bgEntry.densityDpi,
                            role = IconTargetRole.ADAPTIVE_BACKGROUND,
                            format = fmt
                        )
                    )
                } else if (bgEntry.zipPath.lowercase(Locale.US).endsWith(".xml") &&
                    zip.getEntry(bgEntry.zipPath) != null
                ) {
                    val bgBytes = zip.getInputStream(zip.getEntry(bgEntry.zipPath)).use { it.readBytes() }
                    val bgInfo = AxmlManifestParser.parseNestedIconXml(bgBytes)
                    if (bgInfo?.rootTag == "vector") {
                        unmodifiableAuxLayers = true
                    }
                }
            }
        }

        val distinctTargets = targets.distinctBy { it.zipPath }
        val warning = buildString {
            if (hasAdaptiveXml && distinctTargets.none { it.role == IconTargetRole.LEGACY_LAUNCHER }) {
                append("Only adaptive icon layers were found; older launchers may use the fallback adaptive asset. ")
            }
            if (unmodifiableAuxLayers) {
                append("This APK also declares vector monochrome or background XML layers (e.g. themed icons) that remain untouched to preserve XML validity.")
            }
        }.trim().takeIf { it.isNotEmpty() }

        val summary = buildString {
            append("pkg=${manifestRefs.packageName}, ")
            append("adaptiveXml=$hasAdaptiveXml, ")
            append("vectorOnlyFg=$vectorOnlyForeground, ")
            append("targets=${distinctTargets.size}")
        }

        return LauncherIconInspection(
            packageName = manifestRefs.packageName,
            targets = distinctTargets,
            adaptiveXmlPaths = validAdaptiveXmlPaths,
            hasAdaptiveXml = hasAdaptiveXml,
            adaptiveForegroundIsVectorOnly = vectorOnlyForeground,
            hasUnmodifiableAuxiliaryLayers = unmodifiableAuxLayers,
            consistencyWarning = warning,
            diagnosticSummary = summary
        )
    }

    /**
     * Verifies that adaptive icon XMLs in a rebuilt/signed APK remain valid and that all
     * expected icon entries exist and are non-empty.
     */
    fun verifyAdaptiveIconStructures(zip: ZipFile, adaptiveXmlPaths: List<String>): String? {
        for (xmlPath in adaptiveXmlPaths) {
            val entry = zip.getEntry(xmlPath)
                ?: return "Adaptive icon XML entry missing: $xmlPath"
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            val parsed = AxmlManifestParser.parseAdaptiveIconXml(bytes)
                ?: return "Adaptive icon XML could not be parsed: $xmlPath"
            if (!parsed.isAdaptiveIconXml || parsed.foregroundResId == null) {
                return "Adaptive icon XML structure is incomplete: $xmlPath"
            }
        }
        return null
    }

    fun detectImageFormat(zipPath: String): IconFileFormat? {
        val lower = zipPath.lowercase(Locale.US)
        return when {
            lower.endsWith(".png") -> IconFileFormat.PNG
            lower.endsWith(".webp") -> IconFileFormat.WEBP
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> IconFileFormat.JPEG
            else -> null
        }
    }
}
