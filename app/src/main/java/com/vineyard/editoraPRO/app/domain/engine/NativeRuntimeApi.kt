package com.vineyard.editoraPRO.app.domain.engine

import android.graphics.Bitmap
import com.vineyard.editoraPRO.app.data.model.ClipAsset
import com.vineyard.editoraPRO.app.data.model.DetectedBox
import com.vineyard.editoraPRO.app.data.model.PcmAudioBuffer
import com.vineyard.editoraPRO.app.data.model.TtsCatalog
import com.vineyard.editoraPRO.app.data.model.TtsVoice
import com.vineyard.editoraPRO.app.domain.vision.MaskResult
import com.vineyard.editoraPRO.app.domain.vision.SamPromptOptions

enum class ScriptAudioOrigin {
    NONE,
    MUTED,
    TIMELINE_MIX,
    TRIMMED_REF,
    TRIMMED_CUSTOM,
    CLIP_OR_SYNTH,
    TTS
}

data class AudioTimelineSegment(
    val sourceTag: String,
    val inSec: Float = 0f,
    val outSec: Float = -1f,
    val atSec: Float = 0f,
    val gain: Float = 1f,
    val fadeInSec: Float = 0f,
    val fadeOutSec: Float = 0f,
    val speed: Float = 1f,
    val buffer: PcmAudioBuffer? = null
)

data class TtsTurnSpec(
    val speaker: String = "Speaker 1",
    val voice: String = "",
    val style: String = "",
    val text: String = ""
)

data class TtsRequest(
    val text: String = "",
    val voice: String = "",
    val style: String = "",
    val speaker: String = "",
    val turns: List<TtsTurnSpec> = emptyList(),
    val language: String = "",
    val model: String = "",
    val encoding: String = "",
    val temperature: Float? = null,
    val sendTemperature: Boolean? = null
)

data class TtsRuntimeConfig(
    val available: Boolean = false,
    val defaultModel: String = TtsCatalog.DEFAULT_TTS_MODEL,
    val defaultVoiceId: String = TtsCatalog.DEFAULT_VOICE_ID,
    val defaultVoiceName: String = TtsCatalog.DEFAULT_VOICE_ID,
    val defaultStyle: String = "",
    val languageCode: String = "",
    val encoding: String = "LINEAR16",
    val temperature: Float = 1.0f,
    val sendTemperature: Boolean = false,
    val availableVoices: List<TtsVoice> = emptyList()
)

/**
 * Raw host primitives contract exposed to the QuickJS JavaScript runtime.
 * All media, canvas, shader, vision, audio, and TTS methods are 100% dynamic and resolve on the fly.
 */
interface NativeRuntimeApi {
    fun getCanvas(key: String, width: Int, height: Int): String
    suspend fun seekClip(clipIndex: Int, timeSec: Float)
    suspend fun getFrame(clipIndex: Int, timeSec: Float): String
    fun drawCover(ctxHandle: String, sourceHandleOrClipIndex: Any?, x: Float, y: Float, width: Float, height: Float, zoom: Float = 1f)
    suspend fun runShader(
        key: String,
        outWidth: Int,
        outHeight: Int,
        fragmentGlsl: String,
        texturesMap: Map<String, String>,
        uniformsMap: Map<String, Any?>
    ): String

    suspend fun detectBoxes(clipIndexOrHandle: Any?, timestampSec: Float): List<DetectedBox>
    suspend fun getMediaPipeMask(clipIndexOrHandle: Any?, width: Int, height: Int): MaskResult
    suspend fun segmentMediaPipe(clipIndexOrHandle: Any?, width: Int, height: Int, feather: Float, hardEdge: Boolean, threshold: Float): String
    suspend fun getSamMask(clipIndexOrHandle: Any?, width: Int, height: Int, promptOpts: SamPromptOptions): MaskResult
    suspend fun segmentSam(clipIndexOrHandle: Any?, width: Int, height: Int, promptOpts: SamPromptOptions, feather: Float, hardEdge: Boolean, threshold: Float): String
    fun chromaKey(clipIndexOrHandle: Any?, width: Int, height: Int, targetRgb: List<Int>, tolerance: Float, feather: Float): String

    // ---- Dynamic On-The-Fly Audio APIs ----
    fun extractAudio(clipIndex: Int): PcmAudioBuffer?
    suspend fun extractAudioRange(clipIndex: Int, startSec: Float, endSec: Float): PcmAudioBuffer?

    fun extractReferenceAudio(): PcmAudioBuffer?
    suspend fun extractReferenceAudioRange(startSec: Float, endSec: Float): PcmAudioBuffer?

    fun extractCustomAudio(): PcmAudioBuffer?
    suspend fun extractCustomAudioRange(startSec: Float, endSec: Float): PcmAudioBuffer?

    fun sliceAudio(buffer: PcmAudioBuffer, startSec: Float, endSec: Float): PcmAudioBuffer
    fun setAudioBuffer(buffer: PcmAudioBuffer?)

    // ---- Dynamic Duration & Multi-Source Audio Timeline APIs ----
    fun setDuration(durationSec: Float)
    suspend fun setAudioTimeline(segments: List<AudioTimelineSegment>)

    // ---- On-The-Fly Gemini Dedicated TTS API ----
    suspend fun generateTts(request: TtsRequest): Pair<String, PcmAudioBuffer>?
}