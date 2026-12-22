package com.vineyard.editoraPRO.app.domain.export

import android.content.ContentValues
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.FileProvider
import com.vineyard.editoraPRO.app.data.model.TrimExportOptions
import com.vineyard.editoraPRO.app.data.model.TrimExportResult
import com.vineyard.editoraPRO.app.data.model.TrimResolutionPreset
import com.vineyard.editoraPRO.app.data.model.TrimSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Standalone read-only HD video trimmer & multi-segment concatenator.
 * Streams audio segment-by-segment directly into a temp AAC-LC track and transcodes video
 * via GPU SurfaceTexture -> OpenGL ES 2.0 -> Hardware H.264 InputSurface, keeping RAM usage
 * minimal even for long (15+ min) 1080p/2K/4K clips while NEVER modifying the source file.
 */
class StandaloneClipTrimmerExporter(
    private val context: Context,
    private val onLog: (String) -> Unit = {}
) {
    private val exportDir: File by lazy {
        File(context.cacheDir, "trimmed_exports").apply { mkdirs() }
    }

    fun clearCache() {
        runCatching {
            if (exportDir.exists()) {
                exportDir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }
    }

    fun resolveOutputDimensions(
        sourceW: Int,
        sourceH: Int,
        preset: TrimResolutionPreset
    ): Pair<Int, Int> {
        val safeW = sourceW.coerceAtLeast(2)
        val safeH = sourceH.coerceAtLeast(2)
        val targetShort = preset.targetShortEdge
        if (targetShort <= 0) {
            return makeEven(safeW) to makeEven(safeH)
        }
        return if (safeW <= safeH) {
            val outW = targetShort
            val outH = ((safeH.toFloat() * outW.toFloat()) / safeW.toFloat()).roundToInt()
            makeEven(outW.coerceAtLeast(2)) to makeEven(outH.coerceAtLeast(2))
        } else {
            val outH = targetShort
            val outW = ((safeW.toFloat() * outH.toFloat()) / safeH.toFloat()).roundToInt()
            makeEven(outW.coerceAtLeast(2)) to makeEven(outH.coerceAtLeast(2))
        }
    }

    suspend fun exportTrimmedVideo(
        sourceFile: File,
        sourceWidth: Int,
        sourceHeight: Int,
        sourceHasAudio: Boolean,
        keptSegments: List<TrimSegment>,
        options: TrimExportOptions,
        onProgress: (Float, String) -> Unit,
        onFrameProgress: (Int, Int, Long) -> Unit
    ): TrimExportResult {
        require(sourceFile.exists()) { "Source video file is missing." }
        val sortedSegments = keptSegments
            .filter { !it.isRemoved && it.endSec > it.startSec + 0.03f }
            .sortedBy { it.startSec }
        require(sortedSegments.isNotEmpty()) { "At least one kept segment is required." }

        val exportId = System.currentTimeMillis()
        val outFile = File(exportDir, "trimmed_$exportId.mp4")
        val tempAudioFile = File(exportDir, "tmp_audio_$exportId.m4a")
        val totalKeptDurationSec = sortedSegments.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(0.05f)

        val encoderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "Editora-TrimEncode").apply { isDaemon = true }
        }
        val encoderDispatcher = encoderExecutor.asCoroutineDispatcher()

        try {
            // 1. Pre-check & negotiate real hardware encoder resolution/FPS/bitrate
            val (reqW, reqH) = resolveOutputDimensions(sourceWidth, sourceHeight, options.resolution)
            val (encW, encH, encFps, encBitrate) = negotiateVideoParams(
                reqW = reqW,
                reqH = reqH,
                reqFps = options.fps.coerceIn(15, 60),
                reqBitrateMbps = options.bitrateMbps.coerceIn(2, 100)
            )
            onLog("Trimmer negotiated encoder: ${encW}x${encH} @ ${encFps}fps, ${encBitrate / 1_000_000}Mbps")

            // 2. Stage 1: Stream-trim & re-encode audio track (if enabled & present) into temp .m4a (<2MB RAM)
            val includeAudio = sourceHasAudio && options.includeAudio && hasTrack(sourceFile, "audio/")
            var audioReady = false
            if (includeAudio) {
                onProgress(0.04f, "Trimming & syncing audio track...")
                audioReady = withContext(Dispatchers.IO) {
                    buildContinuousTrimmedAudio(
                        sourceFile = sourceFile,
                        tempAudioFile = tempAudioFile,
                        segments = sortedSegments,
                        checkCancelled = { coroutineContext.ensureActive() },
                        onSubProgress = { frac ->
                            onProgress(0.04f + frac * 0.14f, "Trimming audio (${(frac * 100).roundToInt()}%)...")
                        }
                    )
                }
            }

            // 3. Stage 2: Dedicated single-thread GPU decode -> GLES20 scale -> Hardware H.264 encode + mux
            val startBaseProgress = if (audioReady) 0.18f else 0.05f
            val totalExpectedFrames = ceil(totalKeptDurationSec * encFps).toInt().coerceAtLeast(1)
            onProgress(startBaseProgress, "Encoding HD video (${encW}x${encH} @ ${encFps}fps)...")

            val checkCancel: suspend () -> Unit = { coroutineContext.ensureActive() }
            val resultFrames = withContext(encoderDispatcher) {
                encodeAndMuxTrimmedVideo(
                    sourceFile = sourceFile,
                    tempAudioFile = if (audioReady && tempAudioFile.exists() && tempAudioFile.length() > 100L) tempAudioFile else null,
                    outFile = outFile,
                    segments = sortedSegments,
                    outW = encW,
                    outH = encH,
                    targetFps = encFps,
                    bitrateBps = encBitrate,
                    totalExpectedFrames = totalExpectedFrames,
                    startBaseProgress = startBaseProgress,
                    isCancelledCheck = { !isContextActive(checkCancel) },
                    onProgress = onProgress,
                    onFrameProgress = onFrameProgress
                )
            }

            if (!outFile.exists() || outFile.length() <= 1024L) {
                throw IllegalStateException("Trimmed output MP4 was empty.")
            }

            val shareUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            onProgress(1f, "Trimmed HD video ready!")
            onFrameProgress(resultFrames, resultFrames, 0L)
            return TrimExportResult(
                file = outFile,
                shareUri = shareUri,
                width = encW,
                height = encH,
                durationSec = totalKeptDurationSec,
                sizeBytes = outFile.length()
            )
        } catch (ce: CancellationException) {
            runCatching { if (outFile.exists()) outFile.delete() }
            throw ce
        } catch (err: Throwable) {
            runCatching { if (outFile.exists()) outFile.delete() }
            throw err
        } finally {
            runCatching { if (tempAudioFile.exists()) tempAudioFile.delete() }
            encoderDispatcher.close()
            encoderExecutor.shutdown()
        }
    }

    suspend fun saveToMoviesGallery(sourceFile: File, displayName: String): Uri? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
        runCatching {
            val resolver = context.contentResolver
            val safeName = if (displayName.endsWith(".mp4", ignoreCase = true)) displayName else "$displayName.mp4"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/editoraPRO")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, 128 * 1024) }
                } ?: return@runCatching null
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "editoraPRO"
                ).apply { mkdirs() }
                val dest = File(moviesDir, safeName)
                sourceFile.copyTo(dest, overwrite = true)
                Uri.fromFile(dest)
            }
        }.getOrNull()
    }

    private suspend fun isContextActive(checkCancel: suspend () -> Unit): Boolean {
        return try {
            checkCancel()
            true
        } catch (_: CancellationException) {
            false
        }
    }

    private fun makeEven(v: Int): Int = (v.coerceAtLeast(2) and 1.inv()).coerceAtLeast(2)

    private fun hasTrack(file: File, mimePrefix: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith(mimePrefix)) return true
            }
            false
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private data class NegotiatedVideoParams(
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrateBps: Int
    )

    private fun negotiateVideoParams(
        reqW: Int,
        reqH: Int,
        reqFps: Int,
        reqBitrateMbps: Int
    ): NegotiatedVideoParams {
        val safeReqW = makeEven(reqW)
        val safeReqH = makeEven(reqH)
        val aspect = safeReqW.toFloat() / safeReqH.coerceAtLeast(1).toFloat()
        val isPortrait = safeReqH > safeReqW
        val reqShort = min(safeReqW, safeReqH)

        val probeFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, safeReqW, safeReqH)
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val encoderName = runCatching { codecList.findEncoderForFormat(probeFormat) }.getOrNull()
        val caps = encoderName?.let { name ->
            codecList.codecInfos.firstOrNull { it.name == name }
                ?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                ?.videoCapabilities
        }

        if (caps == null) {
            return NegotiatedVideoParams(
                width = safeReqW,
                height = safeReqH,
                fps = reqFps,
                bitrateBps = reqBitrateMbps * 1_000_000
            )
        }

        val candidatesShort = listOf(reqShort, 1440, 1080, 720, 480)
            .filter { it <= reqShort }
            .distinct()
        val fpsCandidates = listOf(reqFps, 30, 24)
            .filter { it <= reqFps }
            .distinct()

        for (fps in fpsCandidates) {
            for (shortEdge in candidatesShort) {
                val cw: Int
                val ch: Int
                if (isPortrait) {
                    cw = makeEven(shortEdge)
                    ch = makeEven((shortEdge / aspect).roundToInt())
                } else {
                    ch = makeEven(shortEdge)
                    cw = makeEven((shortEdge * aspect).roundToInt())
                }
                if (runCatching { caps.areSizeAndRateSupported(cw, ch, fps.toDouble()) }.getOrDefault(false)) {
                    val range = caps.bitrateRange
                    val bps = (reqBitrateMbps * 1_000_000).coerceIn(range.lower, range.upper)
                    return NegotiatedVideoParams(cw, ch, fps, bps)
                }
            }
        }

        val fallbackRange = caps.bitrateRange
        val fallbackW = makeEven(min(safeReqW, caps.supportedWidths.upper))
        val fallbackH = makeEven(min(safeReqH, caps.supportedHeights.upper))
        return NegotiatedVideoParams(
            width = fallbackW,
            height = fallbackH,
            fps = min(reqFps, 30),
            bitrateBps = (reqBitrateMbps * 1_000_000).coerceIn(fallbackRange.lower, fallbackRange.upper)
        )
    }

    // ---- Stage 1: Streaming Audio Segment Trim & Continuous AAC-LC Encode ----

    private fun buildContinuousTrimmedAudio(
        sourceFile: File,
        tempAudioFile: File,
        segments: List<TrimSegment>,
        checkCancelled: () -> Unit,
        onSubProgress: (Float) -> Unit
    ): Boolean {
        val outSr = 48_000
        val outCh = 2
        val outBitrate = 128_000

        val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, outSr, outCh).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, outBitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }

        val aacEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var audioTrackIdx = -1
        var wroteAnyAudio = false
        var totalOutFrames = 0L
        val encInfo = MediaCodec.BufferInfo()

        fun drainEncoder(endOfStream: Boolean) {
            while (true) {
                val outIdx = aacEncoder.dequeueOutputBuffer(encInfo, if (endOfStream) 10_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxer == null) {
                            val m = MediaMuxer(tempAudioFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                            audioTrackIdx = m.addTrack(aacEncoder.outputFormat)
                            m.start()
                            muxer = m
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = aacEncoder.getOutputBuffer(outIdx)
                        if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted && audioTrackIdx >= 0) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer?.writeSampleData(audioTrackIdx, outBuf, encInfo)
                            wroteAnyAudio = true
                        }
                        aacEncoder.releaseOutputBuffer(outIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        }

        fun feedStereoPcm16(pcmBytes: ByteArray, byteCount: Int) {
            var offset = 0
            while (offset < byteCount) {
                val inIdx = aacEncoder.dequeueInputBuffer(10_000L)
                if (inIdx < 0) {
                    drainEncoder(false)
                    continue
                }
                val inBuf = aacEncoder.getInputBuffer(inIdx) ?: continue
                inBuf.clear()
                val rawChunk = min(inBuf.remaining(), byteCount - offset)
                // Keep 4-byte stereo PCM16 frame alignment
                val chunk = rawChunk - (rawChunk % 4)
                if (chunk <= 0) {
                    aacEncoder.queueInputBuffer(inIdx, 0, 0, (totalOutFrames * 1_000_000L) / outSr, 0)
                    break
                }
                inBuf.put(pcmBytes, offset, chunk)
                val ptsUs = (totalOutFrames * 1_000_000L) / outSr
                aacEncoder.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                offset += chunk
                totalOutFrames += (chunk / 4).toLong()
                drainEncoder(false)
            }
        }

        try {
            aacEncoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aacEncoder.start()

            val totalDur = segments.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(0.05f)
            var doneDur = 0f

            for (seg in segments) {
                checkCancelled()
                val segStartUs = (seg.startSec * 1_000_000.0).toLong()
                val segEndUs = (seg.endSec * 1_000_000.0).toLong()
                val targetSegFrames = ((seg.durationSec * outSr.toFloat())).roundToInt().coerceAtLeast(0)
                val segFramesBefore = totalOutFrames

                decodeAudioSegmentToEncoder(
                    sourceFile = sourceFile,
                    segStartUs = segStartUs,
                    segEndUs = segEndUs,
                    outSr = outSr,
                    checkCancelled = checkCancelled,
                    onStereoPcm16 = { bytes, len ->
                        val curSegFrames = (totalOutFrames - segFramesBefore).toInt()
                        val remainingAllowed = (targetSegFrames - curSegFrames).coerceAtLeast(0)
                        val clampedBytes = min(len, remainingAllowed * 4)
                        if (clampedBytes > 0) {
                            feedStereoPcm16(bytes, clampedBytes)
                        }
                    }
                )

                // Pad silence if decoded segment ended early so A/V stays locked across cuts
                val emittedFrames = (totalOutFrames - segFramesBefore).toInt()
                var missingFrames = (targetSegFrames - emittedFrames).coerceAtLeast(0)
                if (missingFrames > 0) {
                    val silenceBuf = ByteArray(min(missingFrames, 4096) * 4)
                    while (missingFrames > 0) {
                        checkCancelled()
                        val batch = min(missingFrames, 4096)
                        feedStereoPcm16(silenceBuf, batch * 4)
                        missingFrames -= batch
                    }
                }

                doneDur += seg.durationSec
                onSubProgress((doneDur / totalDur).coerceIn(0f, 1f))
            }

            // Signal EOS cleanly
            val eosIdx = aacEncoder.dequeueInputBuffer(10_000L)
            if (eosIdx >= 0) {
                aacEncoder.queueInputBuffer(
                    eosIdx,
                    0,
                    0,
                    (totalOutFrames * 1_000_000L) / outSr,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainEncoder(true)
            return wroteAnyAudio
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            onLog("Trimmer audio warning (${err.message}); continuing without audio.")
            runCatching { if (tempAudioFile.exists()) tempAudioFile.delete() }
            return false
        } finally {
            runCatching { aacEncoder.stop() }
            runCatching { aacEncoder.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private fun decodeAudioSegmentToEncoder(
        sourceFile: File,
        segStartUs: Long,
        segEndUs: Long,
        outSr: Int,
        checkCancelled: () -> Unit,
        onStereoPcm16: (ByteArray, Int) -> Unit
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioIdx = -1
            var inFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioIdx = i
                    inFormat = fmt
                    break
                }
            }
            if (audioIdx < 0 || inFormat == null) return

            val mime = inFormat.getString(MediaFormat.KEY_MIME) ?: return
            extractor.selectTrack(audioIdx)
            extractor.seekTo(max(0L, segStartUs - 200_000L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var srcSr = if (inFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else outSr
            var srcCh = if (inFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            val dec = MediaCodec.createDecoderByType(mime)
            decoder = dec
            dec.configure(inFormat, null, null, 0)
            dec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var resamplePhase = 0.0

            while (!outputDone) {
                checkCancelled()
                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = dec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            dec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            if (pts > segEndUs + 200_000L) {
                                inputDone = true
                            }
                            extractor.advance()
                        }
                    }
                }

                val outIdx = dec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = dec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSr = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcCh = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = dec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val framePtsUs = info.presentationTimeUs
                            val sampleBytesPerFrame = srcCh * 2
                            val totalInFrames = info.size / sampleBytesPerFrame
                            val bufDurUs = (totalInFrames * 1_000_000.0 / srcSr).toLong()
                            val bufEndUs = framePtsUs + bufDurUs

                            if (bufEndUs >= segStartUs && framePtsUs <= segEndUs && totalInFrames > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val sb = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer()
                                val rawShorts = ShortArray(sb.remaining())
                                sb.get(rawShorts)

                                val skipFrames = if (framePtsUs < segStartUs) {
                                    (((segStartUs - framePtsUs) * srcSr) / 1_000_000.0).toInt().coerceIn(0, totalInFrames)
                                } else 0
                                val endFrame = if (bufEndUs > segEndUs) {
                                    (((segEndUs - framePtsUs) * srcSr) / 1_000_000.0).roundToInt().coerceIn(skipFrames, totalInFrames)
                                } else totalInFrames

                                val availIn = endFrame - skipFrames
                                if (availIn > 0) {
                                    val ratio = srcSr.toDouble() / outSr.toDouble()
                                    val estOut = ceil(availIn / ratio).toInt().coerceAtLeast(1) + 2
                                    val outBytes = ByteArray(estOut * 4)
                                    val outBb = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                                    var pos = resamplePhase
                                    while (pos < availIn) {
                                        val idx0 = skipFrames + pos.toInt()
                                        val idx1 = min(endFrame - 1, idx0 + 1)
                                        val frac = (pos - pos.toInt()).toFloat()
                                        val l0 = rawShorts[idx0 * srcCh].toFloat()
                                        val l1 = rawShorts[idx1 * srcCh].toFloat()
                                        val r0 = if (srcCh > 1) rawShorts[idx0 * srcCh + 1].toFloat() else l0
                                        val r1 = if (srcCh > 1) rawShorts[idx1 * srcCh + 1].toFloat() else l1
                                        val l = (l0 + (l1 - l0) * frac).roundToInt().coerceIn(-32768, 32767).toShort()
                                        val r = (r0 + (r1 - r0) * frac).roundToInt().coerceIn(-32768, 32767).toShort()
                                        if (outBb.remaining() >= 4) {
                                            outBb.putShort(l)
                                            outBb.putShort(r)
                                        }
                                        pos += ratio
                                    }
                                    resamplePhase = (pos - availIn).coerceAtLeast(0.0)
                                    if (outBb.position() > 0) {
                                        onStereoPcm16(outBytes, outBb.position())
                                    }
                                }
                            } else if (framePtsUs > segEndUs) {
                                outputDone = true
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    // ---- Stage 2: GPU SurfaceTexture -> GLES20 -> Hardware H.264 InputSurface + MP4 Mux ----

    private suspend fun encodeAndMuxTrimmedVideo(
        sourceFile: File,
        tempAudioFile: File?,
        outFile: File,
        segments: List<TrimSegment>,
        outW: Int,
        outH: Int,
        targetFps: Int,
        bitrateBps: Int,
        totalExpectedFrames: Int,
        startBaseProgress: Float,
        isCancelledCheck: suspend () -> Boolean,
        onProgress: (Float, String) -> Unit,
        onFrameProgress: (Int, Int, Long) -> Unit
    ): Int {
        val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
        }

        val videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var videoTrackIdx = -1
        var audioTrackIdx = -1
        var lastVideoPtsUs = -1L

        val audioExtractor = if (tempAudioFile != null) {
            MediaExtractor().apply {
                setDataSource(tempAudioFile.absolutePath)
                for (i in 0 until trackCount) {
                    val fmt = getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        selectTrack(i)
                        break
                    }
                }
            }
        } else null
        val audioCopyBuf = if (audioExtractor != null) ByteBuffer.allocate(64 * 1024) else null
        val audioCopyInfo = MediaCodec.BufferInfo()
        var audioCopyDone = audioExtractor == null

        fun copyAudioUpTo(limitPtsUs: Long) {
            val ext = audioExtractor ?: return
            val buf = audioCopyBuf ?: return
            if (!muxerStarted || audioTrackIdx < 0 || audioCopyDone) return
            while (true) {
                val samplePts = ext.sampleTime
                if (samplePts < 0L) {
                    audioCopyDone = true
                    break
                }
                if (samplePts > limitPtsUs) break
                buf.clear()
                val size = ext.readSampleData(buf, 0)
                if (size < 0) {
                    audioCopyDone = true
                    break
                }
                audioCopyInfo.offset = 0
                audioCopyInfo.size = size
                audioCopyInfo.presentationTimeUs = samplePts
                audioCopyInfo.flags = ext.sampleFlags
                buf.position(0)
                buf.limit(size)
                muxer.writeSampleData(audioTrackIdx, buf, audioCopyInfo)
                ext.advance()
            }
        }

        val encInfo = MediaCodec.BufferInfo()
        fun drainVideoEncoder(endOfStream: Boolean) {
            while (true) {
                val outIdx = videoEncoder.dequeueOutputBuffer(encInfo, if (endOfStream) 10_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            videoTrackIdx = muxer.addTrack(videoEncoder.outputFormat)
                            if (audioExtractor != null && audioExtractor.trackCount > 0) {
                                for (i in 0 until audioExtractor.trackCount) {
                                    val fmt = audioExtractor.getTrackFormat(i)
                                    if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                                        audioTrackIdx = muxer.addTrack(fmt)
                                        break
                                    }
                                }
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = videoEncoder.getOutputBuffer(outIdx)
                        if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted && videoTrackIdx >= 0) {
                            var ptsUs = encInfo.presentationTimeUs
                            if (ptsUs <= lastVideoPtsUs) {
                                ptsUs = lastVideoPtsUs + 1L
                            }
                            lastVideoPtsUs = ptsUs
                            encInfo.presentationTimeUs = ptsUs

                            copyAudioUpTo(ptsUs)

                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(videoTrackIdx, outBuf, encInfo)
                        }
                        videoEncoder.releaseOutputBuffer(outIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        }

        var eglState: EglVideoBridge? = null
        val stThread = HandlerThread("Editora-TrimST").apply { start() }
        var outputFrames = 0
        val exportStartMs = SystemClock.elapsedRealtime()
        val targetFrameIntervalUs = 1_000_000.0 / targetFps.toDouble()

        try {
            videoEncoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encInputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()

            eglState = EglVideoBridge(encInputSurface, outW, outH)
            val decoderSurfaceTexture = eglState.createDecoderSurfaceTexture(Handler(stThread.looper))
            val decoderSurface = Surface(decoderSurfaceTexture)

            try {
                for ((segIdx, seg) in segments.withIndex()) {
                    if (isCancelledCheck()) throw CancellationException("Trim export cancelled.")
                    val segStartUs = (seg.startSec * 1_000_000.0).toLong()
                    val segEndUs = (seg.endSec * 1_000_000.0).toLong()
                    var nextSampleTargetUs = segStartUs.toDouble()

                    val extractor = MediaExtractor()
                    var decoder: MediaCodec? = null
                    try {
                        extractor.setDataSource(sourceFile.absolutePath)
                        var vidIdx = -1
                        var vidFormat: MediaFormat? = null
                        for (i in 0 until extractor.trackCount) {
                            val fmt = extractor.getTrackFormat(i)
                            if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                                vidIdx = i
                                vidFormat = fmt
                                break
                            }
                        }
                        if (vidIdx < 0 || vidFormat == null) {
                            throw IllegalStateException("Source video track not found.")
                        }

                        val mime = vidFormat.getString(MediaFormat.KEY_MIME)!!
                        extractor.selectTrack(vidIdx)
                        extractor.seekTo(max(0L, segStartUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                        val dec = MediaCodec.createDecoderByType(mime)
                        decoder = dec
                        dec.configure(vidFormat, decoderSurface, null, 0)
                        dec.start()

                        val decInfo = MediaCodec.BufferInfo()
                        var inputDone = false
                        var outputDone = false

                        while (!outputDone) {
                            if (isCancelledCheck()) throw CancellationException("Trim export cancelled.")

                            if (!inputDone) {
                                val inIdx = dec.dequeueInputBuffer(10_000L)
                                if (inIdx >= 0) {
                                    val inBuf = dec.getInputBuffer(inIdx)
                                    val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sampleSize < 0) {
                                        dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputDone = true
                                    } else {
                                        val pts = extractor.sampleTime
                                        dec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                        if (pts > segEndUs + 250_000L) {
                                            dec.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                            inputDone = true
                                        }
                                        extractor.advance()
                                    }
                                }
                            }

                            val outIdx = dec.dequeueOutputBuffer(decInfo, 10_000L)
                            when {
                                outIdx >= 0 -> {
                                    val framePtsUs = decInfo.presentationTimeUs
                                    val shouldRender = decInfo.size > 0 &&
                                        framePtsUs >= segStartUs &&
                                        framePtsUs <= segEndUs

                                    if (framePtsUs > segEndUs && (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
                                        dec.releaseOutputBuffer(outIdx, false)
                                        outputDone = true
                                    } else if (shouldRender) {
                                        eglState.prepareForFrame()
                                        dec.releaseOutputBuffer(outIdx, true)
                                        if (eglState.awaitNewFrame()) {
                                            var emittedForThis = 0
                                            while (nextSampleTargetUs <= framePtsUs.toDouble() + targetFrameIntervalUs * 0.25 &&
                                                emittedForThis < 8
                                            ) {
                                                val ptsNs = (outputFrames.toLong() * 1_000_000_000L) / targetFps.toLong()
                                                eglState.drawAndSwap(ptsNs)
                                                outputFrames++
                                                emittedForThis++
                                                nextSampleTargetUs += targetFrameIntervalUs
                                                drainVideoEncoder(false)

                                                val frac = (outputFrames.toFloat() / totalExpectedFrames.toFloat()).coerceIn(0f, 1f)
                                                val elapsedSec = max(0.001, (SystemClock.elapsedRealtime() - exportStartMs) / 1000.0)
                                                val etaSec = if (outputFrames > 4) {
                                                    val remFrames = (totalExpectedFrames - outputFrames).coerceAtLeast(0)
                                                    ((elapsedSec / outputFrames.toDouble()) * remFrames).toLong()
                                                } else -1L
                                                onProgress(
                                                    startBaseProgress + frac * (0.98f - startBaseProgress),
                                                    "Exporting part ${segIdx + 1}/${segments.size} (${outW}x${outH})..."
                                                )
                                                onFrameProgress(outputFrames, max(outputFrames, totalExpectedFrames), etaSec)
                                            }
                                        }
                                    } else {
                                        dec.releaseOutputBuffer(outIdx, false)
                                    }

                                    if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                        outputDone = true
                                    }
                                }
                            }
                        }
                    } finally {
                        runCatching { decoder?.stop() }
                        runCatching { decoder?.release() }
                        runCatching { extractor.release() }
                    }
                }
            } finally {
                runCatching { decoderSurface.release() }
            }

            videoEncoder.signalEndOfInputStream()
            drainVideoEncoder(true)
            copyAudioUpTo(Long.MAX_VALUE)
            return outputFrames
        } finally {
            runCatching { eglState?.release() }
            runCatching { stThread.quitSafely() }
            runCatching { videoEncoder.stop() }
            runCatching { videoEncoder.release() }
            runCatching { audioExtractor?.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    /**
     * Minimal single-thread EGL14 + GLES20 SurfaceTexture bridge for direct GPU-to-encoder blits.
     */
    private class EglVideoBridge(
        private val encoderSurface: Surface,
        private val viewportW: Int,
        private val viewportH: Int
    ) {
        private val eglDisplay: EGLDisplay
        private val eglContext: EGLContext
        private val eglSurface: EGLSurface
        private val oesTexId: Int
        private val program: Int
        private val aPosLoc: Int
        private val aTexLoc: Int
        private val uTexMatrixLoc: Int
        private val uTexLoc: Int
        private val stMatrix = FloatArray(16)
        private val frameLock = ReentrantLock()
        private val frameAvailableCond = frameLock.newCondition()
        private var frameAvailable = false
        private var surfaceTexture: SurfaceTexture? = null

        private val vertexBuf: FloatBuffer = createDirectFloatBuffer(
            floatArrayOf(
                -1f, -1f,
                 1f, -1f,
                -1f,  1f,
                 1f,  1f
            )
        )
        private val texBuf: FloatBuffer = createDirectFloatBuffer(
            floatArrayOf(
                0f, 0f,
                1f, 0f,
                0f, 1f,
                1f, 1f
            )
        )

        init {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            require(eglDisplay != EGL14.EGL_NO_DISPLAY) { "Unable to get EGL14 display." }
            val version = IntArray(2)
            require(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "Unable to init EGL14." }

            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            require(EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) && configs[0] != null) {
                "Unable to choose EGLConfig."
            }

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            require(eglContext != EGL14.EGL_NO_CONTEXT) { "Unable to create EGLContext." }

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], encoderSurface, surfaceAttribs, 0)
            require(eglSurface != EGL14.EGL_NO_SURFACE) { "Unable to create EGL window surface." }

            require(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed." }

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            oesTexId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)

            aPosLoc = GLES20.glGetAttribLocation(program, "aPosition")
            aTexLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uTexLoc = GLES20.glGetUniformLocation(program, "sTexture")
        }

        fun createDecoderSurfaceTexture(handler: Handler): SurfaceTexture {
            val st = SurfaceTexture(oesTexId)
            st.setOnFrameAvailableListener(
                {
                    frameLock.withLock {
                        frameAvailable = true
                        frameAvailableCond.signalAll()
                    }
                },
                handler
            )
            surfaceTexture = st
            return st
        }

        fun prepareForFrame() {
            frameLock.withLock {
                frameAvailable = false
            }
        }

        fun awaitNewFrame(timeoutMs: Long = 1000L): Boolean {
            frameLock.withLock {
                if (!frameAvailable) {
                    val remainingNs = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                    var left = remainingNs
                    while (!frameAvailable && left > 0L) {
                        left = frameAvailableCond.awaitNanos(left)
                    }
                }
                val ok = frameAvailable
                frameAvailable = false
                if (!ok) return false
            }
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)
            return true
        }

        fun drawAndSwap(presentationTimeNs: Long) {
            GLES20.glViewport(0, 0, viewportW, viewportH)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glUniform1i(uTexLoc, 0)
            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, stMatrix, 0)

            vertexBuf.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuf)

            texBuf.position(0)
            GLES20.glEnableVertexAttribArray(aTexLoc)
            GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 0, texBuf)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPosLoc)
            GLES20.glDisableVertexAttribArray(aTexLoc)

            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            runCatching { surfaceTexture?.setOnFrameAvailableListener(null) }
            runCatching { surfaceTexture?.release() }
            surfaceTexture = null
            runCatching { GLES20.glDeleteProgram(program) }
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(oesTexId), 0) }
            runCatching {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
            runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
            runCatching { EGL14.eglReleaseThread() }
            runCatching { EGL14.eglTerminate(eglDisplay) }
            runCatching { encoderSurface.release() }
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            return shader
        }

        private fun createDirectFloatBuffer(data: FloatArray): FloatBuffer {
            return ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(data)
                    position(0)
                }
        }
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """
    }
}