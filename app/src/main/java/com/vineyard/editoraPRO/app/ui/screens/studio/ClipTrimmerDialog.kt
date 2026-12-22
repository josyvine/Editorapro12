package com.vineyard.editoraPRO.app.ui.screens.studio

import android.content.Intent
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.vineyard.editoraPRO.app.data.model.ClipTrimmerState
import com.vineyard.editoraPRO.app.data.model.TrimExportOptions
import com.vineyard.editoraPRO.app.data.model.TrimResolutionPreset
import com.vineyard.editoraPRO.app.ui.components.EditoraButton
import com.vineyard.editoraPRO.app.ui.components.EditoraButtonTone
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccent
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccentCyan
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccentIndigo
import com.vineyard.editoraPRO.app.ui.theme.EditoraBg
import com.vineyard.editoraPRO.app.ui.theme.EditoraBorder
import com.vineyard.editoraPRO.app.ui.theme.EditoraDangerText
import com.vineyard.editoraPRO.app.ui.theme.EditoraMonoStyle
import com.vineyard.editoraPRO.app.ui.theme.EditoraSuccessGreen
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface2
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextMuted
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextPrimary
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Full-screen CapCut-style User Video Player, Timeline Filmstrip Splitter/Trimmer,
 * and Standalone Background HD Exporter. Strictly read-only on the original attached clip.
 */
@Composable
fun ClipTrimmerDialog(
    state: ClipTrimmerState,
    onDismiss: () -> Unit,
    onSelectSegment: (String?) -> Unit,
    onSplitAtTime: (Float) -> Unit,
    onDeleteSelectedSegment: () -> Unit,
    onToggleRemoveSegment: (String) -> Unit,
    onUndo: () -> Unit,
    onResetSegments: () -> Unit,
    onSetExportSheetOpen: (Boolean) -> Unit,
    onUpdateExportOptions: (TrimExportOptions) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onSaveToGallery: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sourceUri = state.sourceUri

    val exoPlayer = remember(sourceUri) {
        if (sourceUri == null) null
        else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(sourceUri))
            prepare()
            playWhenReady = false
        }
    }

    var currentTimeSec by remember(state.clipId) { mutableFloatStateOf(0f) }
    var isPlaying by remember(state.clipId) { mutableStateOf(false) }
    var zoomFactor by remember(state.clipId) { mutableFloatStateOf(1f) }
    val scrollState = rememberScrollState()

    DisposableEffect(exoPlayer) {
        onDispose {
            runCatching { exoPlayer?.release() }
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer?.playWhenReady = false
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.isExporting, state.isExportSheetOpen) {
        if (state.isExporting || state.isExportSheetOpen) {
            exoPlayer?.playWhenReady = false
            isPlaying = false
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, state.segments) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (isPlaying) {
            val posSec = (player.currentPosition / 1000f).coerceIn(0f, state.sourceDurationSec)
            val kept = state.keptSegments
            val insideRemoved = state.segments.any {
                it.isRemoved && posSec >= it.startSec && posSec < it.endSec - 0.03f
            }
            if (insideRemoved || player.playbackState == Player.STATE_ENDED) {
                val nextKept = kept.firstOrNull { it.startSec > posSec + 0.02f }
                if (nextKept != null && player.playbackState != Player.STATE_ENDED) {
                    player.seekTo((nextKept.startSec * 1000f).roundToLong())
                    currentTimeSec = nextKept.startSec
                } else {
                    player.playWhenReady = false
                    isPlaying = false
                    val restartAt = kept.firstOrNull()?.startSec ?: 0f
                    player.seekTo((restartAt * 1000f).roundToLong())
                    currentTimeSec = restartAt
                    break
                }
            } else {
                currentTimeSec = posSec
            }
            delay(35L)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(EditoraBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = EditoraBg
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // ---- Top Bar ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EditoraSurface)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close Trimmer",
                            tint = EditoraTextPrimary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.clipName.ifBlank { "Video Trimmer" },
                            color = EditoraTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Kept ${formatTrimTime(state.keptDurationSec)} / ${formatTrimTime(state.sourceDurationSec)} • Original untouched",
                            color = EditoraAccentCyan,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Transparent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                brush = Brush.linearGradient(listOf(EditoraAccent, EditoraAccentIndigo)),
                                alpha = if (!state.isExporting) 1f else 0.45f
                            )
                            .clickable(enabled = !state.isExporting) {
                                onSetExportSheetOpen(true)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.HighQuality,
                                contentDescription = "Export HD",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Export HD",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // ---- Full Video Preview Area ----
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (exoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    player = exoPlayer
                                }
                            },
                            update = { view ->
                                if (view.player !== exoPlayer) {
                                    view.player = exoPlayer
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable {
                                    val player = exoPlayer
                                    if (isPlaying) {
                                        player.playWhenReady = false
                                        isPlaying = false
                                    } else {
                                        val kept = state.keptSegments
                                        val inRemoved = state.segments.any {
                                            it.isRemoved && currentTimeSec >= it.startSec && currentTimeSec < it.endSec - 0.03f
                                        }
                                        if (inRemoved || currentTimeSec >= state.sourceDurationSec - 0.05f) {
                                            val startSec = kept.firstOrNull()?.startSec ?: 0f
                                            player.seekTo((startSec * 1000f).roundToLong())
                                            currentTimeSec = startSec
                                        }
                                        player.playWhenReady = true
                                        isPlaying = true
                                    }
                                }
                        )
                    }

                    if (!isPlaying && !state.isExporting) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .clickable {
                                    val player = exoPlayer ?: return@clickable
                                    val kept = state.keptSegments
                                    val inRemoved = state.segments.any {
                                        it.isRemoved && currentTimeSec >= it.startSec && currentTimeSec < it.endSec - 0.03f
                                    }
                                    if (inRemoved || currentTimeSec >= state.sourceDurationSec - 0.05f) {
                                        val startSec = kept.firstOrNull()?.startSec ?: 0f
                                        player.seekTo((startSec * 1000f).roundToLong())
                                        currentTimeSec = startSec
                                    }
                                    player.playWhenReady = true
                                    isPlaying = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Play Video",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    // Active Background Export Overlay / Secondary Export Result Banner
                    if (state.isExporting) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .align(Alignment.Center),
                            shape = RoundedCornerShape(14.dp),
                            color = EditoraSurface.copy(alpha = 0.96f),
                            border = BorderStroke(1.dp, EditoraAccentCyan.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = state.exportStatusText.ifBlank { "Exporting HD MP4..." },
                                    color = EditoraTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                LinearProgressIndicator(
                                    progress = { state.exportProgress.coerceIn(0f, 1f) },
                                    color = EditoraAccentCyan,
                                    trackColor = EditoraSurface2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = state.exportFrameText,
                                        style = EditoraMonoStyle.copy(fontSize = 11.sp),
                                        color = EditoraAccentCyan
                                    )
                                    Text(
                                        text = state.exportEtaText,
                                        style = EditoraMonoStyle.copy(fontSize = 11.sp),
                                        color = EditoraTextMuted
                                    )
                                }
                                Text(
                                    text = "Running in background service — safe to minimize or close screen.",
                                    color = EditoraTextMuted,
                                    fontSize = 11.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EditoraButton(
                                        text = "Minimize",
                                        onClick = onDismiss,
                                        tone = EditoraButtonTone.SECONDARY,
                                        testTag = "trimmer_export_minimize_btn",
                                        modifier = Modifier.weight(1f)
                                    )
                                    EditoraButton(
                                        text = "Cancel",
                                        onClick = onCancelExport,
                                        tone = EditoraButtonTone.DANGER,
                                        testTag = "trimmer_export_cancel_btn",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    } else if (state.exportedFile != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.94f)
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = EditoraSurface.copy(alpha = 0.95f),
                            border = BorderStroke(1.dp, EditoraSuccessGreen.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Secondary HD Export Ready (${state.exportedWidth}x${state.exportedHeight} • ${formatTrimTime(state.exportedDurationSec)} • ${"%.1f".format(state.exportedSizeBytes / (1024.0 * 1024.0))} MB)",
                                    color = EditoraSuccessGreen,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EditoraButton(
                                        text = if (state.isSavingToGallery) "Saving..." else "Save to Gallery",
                                        onClick = onSaveToGallery,
                                        enabled = !state.isSavingToGallery,
                                        tone = EditoraButtonTone.PRIMARY,
                                        testTag = "trimmer_save_gallery_btn",
                                        modifier = Modifier.weight(1f)
                                    )
                                    EditoraButton(
                                        text = "Share",
                                        onClick = {
                                            val shareUri = state.exportedUri
                                            if (shareUri != null) {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "video/mp4"
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Share Trimmed Video"))
                                            } else {
                                                onShowToast("Exported file URI unavailable.")
                                            }
                                        },
                                        tone = EditoraButtonTone.SECONDARY,
                                        testTag = "trimmer_share_btn",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    } else if (!state.errorMessage.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = EditoraSurface,
                            border = BorderStroke(1.dp, EditoraDangerText)
                        ) {
                            Text(
                                text = state.errorMessage,
                                color = EditoraDangerText,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // ---- Playback Controls, Timecode & CapCut Timeline Filmstrip ----
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EditoraSurface)
                        .padding(top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Playback & Zoom Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatTrimTime(currentTimeSec)} / ${formatTrimTime(state.sourceDurationSec)}",
                            style = EditoraMonoStyle.copy(fontSize = 11.5.sp),
                            color = EditoraTextPrimary
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val player = exoPlayer ?: return@IconButton
                                    if (isPlaying) {
                                        player.playWhenReady = false
                                        isPlaying = false
                                    } else {
                                        val kept = state.keptSegments
                                        val inRemoved = state.segments.any {
                                            it.isRemoved && currentTimeSec >= it.startSec && currentTimeSec < it.endSec - 0.03f
                                        }
                                        if (inRemoved || currentTimeSec >= state.sourceDurationSec - 0.05f) {
                                            val startSec = kept.firstOrNull()?.startSec ?: 0f
                                            player.seekTo((startSec * 1000f).roundToLong())
                                            currentTimeSec = startSec
                                        }
                                        player.playWhenReady = true
                                        isPlaying = true
                                    }
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = EditoraAccentCyan
                                )
                            }

                            IconButton(
                                onClick = onUndo,
                                enabled = state.canUndo && !state.isExporting,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo Split/Delete",
                                    tint = if (state.canUndo && !state.isExporting) EditoraTextPrimary else EditoraTextMuted.copy(alpha = 0.35f)
                                )
                            }

                            IconButton(
                                onClick = { zoomFactor = (zoomFactor / 1.5f).coerceAtLeast(1f) },
                                enabled = zoomFactor > 1.05f,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ZoomOut,
                                    contentDescription = "Zoom Out Timeline",
                                    tint = if (zoomFactor > 1.05f) EditoraTextPrimary else EditoraTextMuted.copy(alpha = 0.35f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = { zoomFactor = (zoomFactor * 1.5f).coerceAtMost(8f) },
                                enabled = zoomFactor < 7.95f,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ZoomIn,
                                    contentDescription = "Zoom In Timeline",
                                    tint = if (zoomFactor < 7.95f) EditoraTextPrimary else EditoraTextMuted.copy(alpha = 0.35f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Horizontal Scrollable CapCut Thumbnail Filmstrip with Fixed Center Playhead
                    val dur = state.sourceDurationSec.coerceAtLeast(0.1f)
                    val density = LocalDensity.current
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(78.dp)
                            .background(EditoraBg)
                    ) {
                        val viewportWidthDp = maxWidth
                        val halfViewportDp = viewportWidthDp / 2f
                        val baseDpPerSec = (540f / dur).coerceIn(3f, 44f)
                        val railWidthDp = (dur * baseDpPerSec * zoomFactor).coerceIn(220f, 4800f)
                        val railWidthPx = with(density) { railWidthDp.dp.toPx() }
                        val pxPerSec = (railWidthPx / dur).coerceAtLeast(1f)

                        LaunchedEffect(scrollState.value, scrollState.isScrollInProgress, pxPerSec) {
                            if (scrollState.isScrollInProgress) {
                                if (isPlaying) {
                                    exoPlayer?.playWhenReady = false
                                    isPlaying = false
                                }
                                val targetSec = (scrollState.value / pxPerSec).coerceIn(0f, dur)
                                currentTimeSec = targetSec
                                exoPlayer?.seekTo((targetSec * 1000f).roundToLong())
                            }
                        }

                        LaunchedEffect(currentTimeSec, isPlaying, pxPerSec) {
                            if (isPlaying && !scrollState.isScrollInProgress) {
                                val targetPx = (currentTimeSec * pxPerSec).roundToInt()
                                scrollState.scrollTo(targetPx)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(scrollState)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(modifier = Modifier.width(halfViewportDp))

                            Box(
                                modifier = Modifier
                                    .width(railWidthDp.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EditoraSurface2)
                            ) {
                                // Thumbnail Strip
                                Row(modifier = Modifier.fillMaxSize()) {
                                    if (state.thumbnails.isEmpty()) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (state.isLoadingThumbnails) "Loading filmstrip..." else "Timeline",
                                                color = EditoraTextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                    } else {
                                        state.thumbnails.forEach { thumb ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                            ) {
                                                if (!thumb.bitmap.isRecycled) {
                                                    Image(
                                                        bitmap = thumb.bitmap.asImageBitmap(),
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Segment Split & Removed Overlays
                                Row(modifier = Modifier.fillMaxSize()) {
                                    state.segments.forEachIndexed { idx, seg ->
                                        val segFraction = (seg.durationSec / dur).coerceAtLeast(0.001f)
                                        val isSelected = seg.id == state.selectedSegmentId
                                        val borderColor = when {
                                            isSelected && seg.isRemoved -> EditoraDangerText
                                            isSelected -> EditoraAccentCyan
                                            else -> Color.Transparent
                                        }

                                        Box(
                                            modifier = Modifier
                                                .weight(segFraction)
                                                .fillMaxHeight()
                                                .background(
                                                    if (seg.isRemoved) Color(0xBB180408) else Color.Transparent
                                                )
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(2.dp, borderColor, RoundedCornerShape(4.dp))
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable {
                                                    onSelectSegment(seg.id)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (seg.isRemoved) {
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = EditoraDangerText.copy(alpha = 0.85f)
                                                ) {
                                                    Text(
                                                        text = "CUT",
                                                        color = Color.White,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                            if (idx > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.CenterStart)
                                                        .width(2.dp)
                                                        .fillMaxHeight()
                                                        .background(Color.White.copy(alpha = 0.9f))
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(halfViewportDp))
                        }

                        // Fixed Center White Playhead
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .background(Color.White)
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = EditoraBorder)

                    // ---- Bottom CapCut-Style Action Toolbar ----
                    val selectedSeg = state.selectedSegment
                    val deleteLabel = if (selectedSeg?.isRemoved == true) "Restore" else "Delete"
                    val deleteEnabled = selectedSeg != null && !state.isExporting

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrimmerToolbarAction(
                            icon = Icons.Outlined.ContentCut,
                            label = "Split",
                            enabled = !state.isExporting,
                            tint = EditoraAccentCyan,
                            onClick = { onSplitAtTime(currentTimeSec) }
                        )

                        TrimmerToolbarAction(
                            icon = if (selectedSeg?.isRemoved == true) Icons.Outlined.Restore else Icons.Outlined.DeleteOutline,
                            label = deleteLabel,
                            enabled = deleteEnabled,
                            tint = if (selectedSeg?.isRemoved == true) EditoraSuccessGreen else EditoraDangerText,
                            onClick = onDeleteSelectedSegment
                        )

                        TrimmerToolbarAction(
                            icon = Icons.Outlined.Refresh,
                            label = "Reset Cuts",
                            enabled = state.hasCuts && !state.isExporting,
                            tint = EditoraTextPrimary,
                            onClick = onResetSegments
                        )
                    }
                }
            }
        }
    }

    // ---- HD Export Settings Sheet ----
    if (state.isExportSheetOpen) {
        TrimExportSettingsDialog(
            state = state,
            onDismiss = { onSetExportSheetOpen(false) },
            onUpdateOptions = onUpdateExportOptions,
            onStartExport = onStartExport
        )
    }
}

@Composable
private fun TrimmerToolbarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    val effColor = if (enabled) tint else EditoraTextMuted.copy(alpha = 0.35f)
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = if (enabled) EditoraTextPrimary else EditoraTextMuted.copy(alpha = 0.4f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TrimExportSettingsDialog(
    state: ClipTrimmerState,
    onDismiss: () -> Unit,
    onUpdateOptions: (TrimExportOptions) -> Unit,
    onStartExport: () -> Unit
) {
    val opts = state.exportOptions
    val keptDur = state.keptDurationSec.coerceAtLeast(0.1f)
    val estSizeMb = (opts.bitrateMbps.toFloat() * keptDur) / 8f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(18.dp)),
            shape = RoundedCornerShape(18.dp),
            color = EditoraSurface,
            border = BorderStroke(1.dp, EditoraBorder),
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "HD Trim Export Settings",
                        color = EditoraTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close Export Settings",
                            tint = EditoraTextMuted
                        )
                    }
                }

                Text(
                    text = "Resolution",
                    color = EditoraTextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val resRows = TrimResolutionPreset.entries.chunked(3)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    resRows.forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowPresets.forEach { preset ->
                                val selected = opts.resolution == preset
                                val shortLabel = when (preset) {
                                    TrimResolutionPreset.SOURCE -> "Source"
                                    TrimResolutionPreset.P480 -> "480p"
                                    TrimResolutionPreset.P720 -> "720p"
                                    TrimResolutionPreset.P1080 -> "1080p"
                                    TrimResolutionPreset.K2 -> "2K"
                                    TrimResolutionPreset.K4 -> "4K"
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onUpdateOptions(opts.copy(resolution = preset))
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) EditoraAccentCyan.copy(alpha = 0.18f) else EditoraSurface2,
                                    border = BorderStroke(1.dp, if (selected) EditoraAccentCyan else EditoraBorder)
                                ) {
                                    Text(
                                        text = shortLabel,
                                        color = if (selected) EditoraAccentCyan else EditoraTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Frame Rate (FPS)",
                    color = EditoraTextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(24, 25, 30, 50, 60).forEach { fps ->
                        val selected = opts.fps == fps
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onUpdateOptions(opts.copy(fps = fps))
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) EditoraAccentCyan.copy(alpha = 0.18f) else EditoraSurface2,
                            border = BorderStroke(1.dp, if (selected) EditoraAccentCyan else EditoraBorder)
                        ) {
                            Text(
                                text = "$fps",
                                color = if (selected) EditoraAccentCyan else EditoraTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Bitrate (Mbps)",
                        color = EditoraTextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${opts.bitrateMbps} Mbps",
                        style = EditoraMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        color = EditoraAccentCyan
                    )
                }
                Slider(
                    value = opts.bitrateMbps.toFloat(),
                    onValueChange = { v ->
                        onUpdateOptions(opts.copy(bitrateMbps = v.roundToInt().coerceIn(2, 100)))
                    },
                    valueRange = 2f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = EditoraAccentCyan,
                        activeTrackColor = EditoraAccentCyan,
                        inactiveTrackColor = EditoraSurface2
                    )
                )

                if (state.sourceHasAudio) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Include Audio Track",
                            color = EditoraTextPrimary,
                            fontSize = 12.5.sp
                        )
                        Switch(
                            checked = opts.includeAudio,
                            onCheckedChange = { onUpdateOptions(opts.copy(includeAudio = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = EditoraAccent
                            )
                        )
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = EditoraSurface2,
                    border = BorderStroke(1.dp, EditoraBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Kept Duration: ${formatTrimTime(keptDur)} • Est. Size: ~${"%.1f".format(estSizeMb)} MB",
                            style = EditoraMonoStyle.copy(fontSize = 11.sp),
                            color = EditoraAccentCyan
                        )
                        Text(
                            text = "Runs in background foreground service. Your original attached clip stays completely untouched.",
                            color = EditoraTextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                EditoraButton(
                    text = "Export HD Secondary Video",
                    onClick = onStartExport,
                    tone = EditoraButtonTone.PRIMARY,
                    testTag = "trimmer_start_export_btn",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun formatTrimTime(sec: Float): String {
    val safe = max(0f, sec)
    val totalTenths = (safe * 10f).roundToInt()
    val tenths = totalTenths % 10
    val totalSeconds = totalTenths / 10
    val hours = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
    }
}