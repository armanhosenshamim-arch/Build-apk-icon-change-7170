package com.example.domain.icon

import com.example.domain.model.AiIconPreviewResult
import com.example.domain.model.ApkMetadata
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.SelectedIconInfo

data class ProcessedIconResult(
    val processedIconPath: String,
    val sizePx: Int,
    val appliedOptions: PhotoEditOptions
)

/**
 * Image/Icon Manager contract for memory-efficient image inspection, local on-device
 * AI subject composition, manual editing preparation, and high-resolution launcher icon generation.
 */
interface ImageIconManager {
    val isProcessingEngineAvailable: Boolean

    suspend fun inspectSelectedImage(uriString: String): Result<SelectedIconInfo>

    suspend fun generateAutoAiIcon(
        selectedIcon: SelectedIconInfo,
        apkMetadata: ApkMetadata?,
        variantIndex: Int = 0
    ): Result<AiIconPreviewResult>

    suspend fun computeAiOptimizedOptions(
        selectedIcon: SelectedIconInfo,
        apkMetadata: ApkMetadata?,
        variantIndex: Int = 0
    ): Result<PhotoEditOptions>

    suspend fun renderAndSaveFinalIcon(
        selectedIcon: SelectedIconInfo,
        options: PhotoEditOptions
    ): Result<ProcessedIconResult>
}
