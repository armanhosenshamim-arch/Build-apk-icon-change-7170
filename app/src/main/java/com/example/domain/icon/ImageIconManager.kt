package com.example.domain.icon

import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.SelectedIconInfo

data class ProcessedIconResult(
    val processedIconPath: String,
    val sizePx: Int,
    val appliedOptions: PhotoEditOptions
)

/**
 * Image/Icon Manager contract for memory-efficient image inspection, offline editing
 * preparation, and high-resolution launcher icon asset generation.
 */
interface ImageIconManager {
    val isProcessingEngineAvailable: Boolean

    suspend fun inspectSelectedImage(uriString: String): Result<SelectedIconInfo>

    suspend fun renderAndSaveFinalIcon(
        selectedIcon: SelectedIconInfo,
        options: PhotoEditOptions
    ): Result<ProcessedIconResult>
}
