package com.vineyard.editoraPRO.app.domain.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.vineyard.editoraPRO.app.data.model.TrimTimelineThumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Memory-safe progressive filmstrip thumbnail extractor for the standalone CapCut-style
 * user video trimmer rail. Uses fast keyframe seeking (OPTION_CLOSEST_SYNC) and small
 * RGB_565 thumbnails so even long (15+ minute) videos load smoothly without OOM.
 */
object TimelineThumbnailExtractor {

    suspend fun extractThumbnails(
        file: File,
        durationSec: Float,
        maxCount: Int = 48,
        thumbHeightPx: Int = 96,
        onBatch: (List<TrimTimelineThumbnail>) -> Unit = {}
    ): List<TrimTimelineThumbnail> = withContext(Dispatchers.IO) {
        if (!file.exists() || durationSec <= 0.05f || maxCount <= 0) {
            return@withContext emptyList()
        }

        val count = when {
            durationSec <= 2f -> maxCount.coerceAtMost(8)
            durationSec <= 10f -> maxCount.coerceAtMost(16)
            durationSec <= 30f -> maxCount.coerceAtMost(24)
            durationSec <= 90f -> maxCount.coerceAtMost(36)
            else -> maxCount.coerceIn(12, 48)
        }.coerceAtLeast(1)

        val retriever = MediaMetadataRetriever()
        val collected = ArrayList<TrimTimelineThumbnail>(count)

        try {
            retriever.setDataSource(file.absolutePath)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 16
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 9
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val dispW = (if (rot == 90 || rot == 270) rawH else rawW).coerceAtLeast(1)
            val dispH = (if (rot == 90 || rot == 270) rawW else rawH).coerceAtLeast(1)

            val targetH = thumbHeightPx.coerceIn(48, 160)
            val targetW = ((targetH.toFloat() * dispW.toFloat()) / dispH.toFloat())
                .roundToInt()
                .coerceIn(48, 220)

            val safeEnd = (durationSec - 0.05f).coerceAtLeast(0.05f)
            val step = if (count > 1) safeEnd / (count - 1).toFloat() else 0f

            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val tSec = if (i == 0) 0f else (i * step).coerceIn(0f, safeEnd)
                val timeUs = (tSec * 1_000_000.0).toLong()

                val rawFrame = extractScaledFrame(retriever, timeUs, targetW, targetH)
                if (rawFrame != null) {
                    val thumb = normalizeThumbnailBitmap(rawFrame, targetW, targetH)
                    if (thumb !== rawFrame && !rawFrame.isRecycled) {
                        rawFrame.recycle()
                    }
                    collected.add(TrimTimelineThumbnail(timeSec = tSec, bitmap = thumb))
                    if (collected.size % 4 == 0 || i == count - 1) {
                        onBatch(ArrayList(collected))
                    }
                }
            }

            collected
        } catch (ce: CancellationException) {
            recycleAll(collected)
            throw ce
        } catch (_: Throwable) {
            collected
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun recycleAll(thumbnails: List<TrimTimelineThumbnail>) {
        for (item in thumbnails) {
            runCatching {
                if (!item.bitmap.isRecycled) {
                    item.bitmap.recycle()
                }
            }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val scaled = runCatching {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetW,
                    targetH
                )
            }.getOrNull()
            if (scaled != null) return scaled
        }
        return runCatching {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull()
    }

    private fun normalizeThumbnailBitmap(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val scaled = if (src.width == targetW && src.height == targetH) {
            src
        } else {
            Bitmap.createScaledBitmap(src, targetW, targetH, true)
        }
        if (scaled.config == Bitmap.Config.RGB_565) {
            return scaled
        }
        val compact = runCatching { scaled.copy(Bitmap.Config.RGB_565, false) }.getOrNull()
        if (compact != null) {
            if (scaled !== src && !scaled.isRecycled) scaled.recycle()
            return compact
        }
        return scaled
    }
}