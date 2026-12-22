package com.vineyard.editoraPRO.app.data.model

import android.graphics.Bitmap
import android.net.Uri
import java.io.File

enum class TrimResolutionPreset(val label: String, val targetShortEdge: Int) {
    SOURCE("Source (Original)", 0),
    P480("480p", 480),
    P720("720p HD", 720),
    P1080("1080p Full HD", 1080),
    K2("2K QHD", 1440),
    K4("4K UHD", 2160)
}

data class TrimSegment(
    val id: String,
    val startSec: Float,
    val endSec: Float,
    val isRemoved: Boolean = false
) {
    val durationSec: Float
        get() = (endSec - startSec).coerceAtLeast(0f)
}

data class TrimExportOptions(
    val resolution: TrimResolutionPreset = TrimResolutionPreset.SOURCE,
    val fps: Int = 30,
    val bitrateMbps: Int = 12,
    val includeAudio: Boolean = true
)

data class TrimTimelineThumbnail(
    val timeSec: Float,
    val bitmap: Bitmap
)

data class TrimExportResult(
    val file: File,
    val shareUri: Uri,
    val width: Int,
    val height: Int,
    val durationSec: Float,
    val sizeBytes: Long
)

data class ClipTrimmerState(
    val isOpen: Boolean = false,
    val clipId: String = "",
    val clipName: String = "",
    val sourceFile: File? = null,
    val sourceUri: Uri? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceDurationSec: Float = 0f,
    val sourceHasAudio: Boolean = false,
    val sourceFps: Int = 30,
    val segments: List<TrimSegment> = emptyList(),
    val selectedSegmentId: String? = null,
    val undoStack: List<List<TrimSegment>> = emptyList(),
    val thumbnails: List<TrimTimelineThumbnail> = emptyList(),
    val isLoadingThumbnails: Boolean = false,
    val exportOptions: TrimExportOptions = TrimExportOptions(),
    val isExportSheetOpen: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStatusText: String = "",
    val exportFrameText: String = "",
    val exportEtaText: String = "",
    val exportedFile: File? = null,
    val exportedUri: Uri? = null,
    val exportedWidth: Int = 0,
    val exportedHeight: Int = 0,
    val exportedDurationSec: Float = 0f,
    val exportedSizeBytes: Long = 0L,
    val isSavingToGallery: Boolean = false,
    val errorMessage: String? = null
) {
    val keptSegments: List<TrimSegment>
        get() = segments.filter { !it.isRemoved && it.endSec > it.startSec }

    val keptDurationSec: Float
        get() = keptSegments.sumOf { it.durationSec.toDouble() }.toFloat()

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val hasCuts: Boolean
        get() = segments.size > 1 || segments.any { it.isRemoved }

    val selectedSegment: TrimSegment?
        get() = segments.firstOrNull { it.id == selectedSegmentId }
}