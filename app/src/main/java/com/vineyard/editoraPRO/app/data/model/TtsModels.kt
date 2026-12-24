package com.vineyard.editoraPRO.app.data.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
enum class VoiceType {
    PREBUILT,
    CUSTOM
}

enum class VoiceTypeFilter(val label: String) {
    ALL("All"),
    PREBUILT("Prebuilt"),
    CUSTOM("Custom")
}

@Serializable
data class TtsVoice(
    val id: String,
    val name: String,
    val type: VoiceType = VoiceType.PREBUILT,
    val description: String = ""
)

@Serializable
data class TtsLanguageOption(
    val code: String,
    val label: String
)

@Serializable
data class TtsAudioEncoding(
    val id: String,
    val label: String,
    val responseMimeType: String? = null
)

@Serializable
data class TtsExpressionTag(
    val tag: String,
    val label: String = tag
)

fun isLegacyPreviewModel(modelId: String): Boolean {
    return Regex("gemini-2\\.5|gemini-3\\.1", RegexOption.IGNORE_CASE).containsMatchIn(modelId)
}

object TtsCatalog {
    const val DEFAULT_TTS_MODEL = "gemini-3.8-flash-tts"
    const val DEFAULT_VOICE_ID = "Kore"
    const val DEFAULT_STYLE = ""

    val EXPRESSION_TAGS: List<TtsExpressionTag> = listOf(
        TtsExpressionTag("<gasp>"),
        TtsExpressionTag("<laugh>"),
        TtsExpressionTag("<chuckle>"),
        TtsExpressionTag("<sigh>"),
        TtsExpressionTag("<cough>"),
        TtsExpressionTag("<breath>"),
        TtsExpressionTag("<throat-clearing>"),
        TtsExpressionTag("<yawn>"),
        TtsExpressionTag("<sniff>"),
        TtsExpressionTag("<short pause>"),
        TtsExpressionTag("<long pause>")
    )

    val DEFAULT_MODELS: List<GeminiModelInfo> = listOf(
        GeminiModelInfo(
            name = "gemini-3.8-flash-tts",
            displayName = "Gemini 3.8 Flash TTS (Default)",
            description = "Dedicated expressive multilingual Gemini TTS model."
        ),
        GeminiModelInfo(
            name = "gemini-3.8-flash-lite-tts",
            displayName = "Gemini 3.8 Flash-Lite TTS",
            description = "Fast, lightweight dedicated Gemini TTS model."
        ),
        GeminiModelInfo(
            name = "gemini-3.1-flash-tts-preview",
            displayName = "Gemini 3.1 Flash TTS Preview",
            description = "Legacy preview TTS model (prebuiltVoiceConfig)."
        ),
        GeminiModelInfo(
            name = "gemini-2.5-flash-preview-tts",
            displayName = "Gemini 2.5 Flash Preview TTS",
            description = "Legacy 2.5 Flash preview TTS model (prebuiltVoiceConfig)."
        ),
        GeminiModelInfo(
            name = "gemini-2.5-pro-preview-tts",
            displayName = "Gemini 2.5 Pro Preview TTS",
            description = "Legacy 2.5 Pro preview TTS model (prebuiltVoiceConfig)."
        )
    )

    val LANGUAGE_OPTIONS: List<TtsLanguageOption> = listOf(
        TtsLanguageOption("", "Auto-Detect Language (Recommended)"),
        TtsLanguageOption("en-US", "English (US) · en-US"),
        TtsLanguageOption("en-IN", "English (India) · en-IN"),
        TtsLanguageOption("ml-IN", "Malayalam (India) · ml-IN"),
        TtsLanguageOption("hi-IN", "Hindi (India) · hi-IN"),
        TtsLanguageOption("ta-IN", "Tamil (India) · ta-IN"),
        TtsLanguageOption("te-IN", "Telugu (India) · te-IN"),
        TtsLanguageOption("kn-IN", "Kannada (India) · kn-IN"),
        TtsLanguageOption("es-ES", "Spanish (Spain) · es-ES"),
        TtsLanguageOption("fr-FR", "French (France) · fr-FR"),
        TtsLanguageOption("ja-JP", "Japanese · ja-JP")
    )

    val AUDIO_ENCODINGS: List<TtsAudioEncoding> = listOf(
        TtsAudioEncoding("LINEAR16", "WAV / LINEAR16 (24 kHz Default)", null),
        TtsAudioEncoding("MULAW", "G.711 μ-law (8 kHz)", "audio/mulaw"),
        TtsAudioEncoding("ALAW", "G.711 A-law (8 kHz)", "audio/alaw")
    )

    val FALLBACK_VOICES: List<TtsVoice> = listOf(
        TtsVoice("Kore", "Kore", VoiceType.PREBUILT, "Firm · Middle pitch"),
        TtsVoice("Puck", "Puck", VoiceType.PREBUILT, "Upbeat · Middle pitch"),
        TtsVoice("Charon", "Charon", VoiceType.PREBUILT, "Informative · Lower pitch"),
        TtsVoice("Aoede", "Aoede", VoiceType.PREBUILT, "Breezy · Middle pitch"),
        TtsVoice("Fenrir", "Fenrir", VoiceType.PREBUILT, "Excitable · Lower middle pitch"),
        TtsVoice("Leda", "Leda", VoiceType.PREBUILT, "Youthful · Higher pitch"),
        TtsVoice("Orus", "Orus", VoiceType.PREBUILT, "Firm · Lower middle pitch"),
        TtsVoice("Zephyr", "Zephyr", VoiceType.PREBUILT, "Bright · Higher pitch"),
        TtsVoice("Fola", "Fola", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Sola", "Sola", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Lumi", "Lumi", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Koda", "Koda", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Nika", "Nika", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Tavi", "Tavi", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Kira", "Kira", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Ludo", "Ludo", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Mako", "Mako", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Brio", "Brio", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Bodi", "Bodi", VoiceType.PREBUILT, "Studio Voice"),
        TtsVoice("Callirrhoe", "Callirrhoe", VoiceType.PREBUILT, "Easy-going · Middle pitch"),
        TtsVoice("Autonoe", "Autonoe", VoiceType.PREBUILT, "Bright · Middle pitch"),
        TtsVoice("Enceladus", "Enceladus", VoiceType.PREBUILT, "Breathy · Lower pitch"),
        TtsVoice("Iapetus", "Iapetus", VoiceType.PREBUILT, "Clear · Lower middle pitch"),
        TtsVoice("Umbriel", "Umbriel", VoiceType.PREBUILT, "Easy-going · Lower middle pitch"),
        TtsVoice("Algieba", "Algieba", VoiceType.PREBUILT, "Smooth · Lower pitch"),
        TtsVoice("Despina", "Despina", VoiceType.PREBUILT, "Smooth · Middle pitch"),
        TtsVoice("Erinome", "Erinome", VoiceType.PREBUILT, "Clear · Middle pitch"),
        TtsVoice("Algenib", "Algenib", VoiceType.PREBUILT, "Gravelly · Lower pitch"),
        TtsVoice("Rasalgethi", "Rasalgethi", VoiceType.PREBUILT, "Informative · Middle pitch"),
        TtsVoice("Laomedeia", "Laomedeia", VoiceType.PREBUILT, "Upbeat · Higher pitch"),
        TtsVoice("Achernar", "Achernar", VoiceType.PREBUILT, "Soft · Higher pitch"),
        TtsVoice("Alnilam", "Alnilam", VoiceType.PREBUILT, "Firm · Lower middle pitch"),
        TtsVoice("Schedar", "Schedar", VoiceType.PREBUILT, "Even · Lower middle pitch"),
        TtsVoice("Gacrux", "Gacrux", VoiceType.PREBUILT, "Mature · Middle pitch"),
        TtsVoice("Pulcherrima", "Pulcherrima", VoiceType.PREBUILT, "Forward · Middle pitch"),
        TtsVoice("Achird", "Achird", VoiceType.PREBUILT, "Friendly · Lower middle pitch"),
        TtsVoice("Zubenelgenubi", "Zubenelgenubi", VoiceType.PREBUILT, "Casual · Lower middle pitch"),
        TtsVoice("Vindemiatrix", "Vindemiatrix", VoiceType.PREBUILT, "Gentle · Middle pitch"),
        TtsVoice("Sadachbia", "Sadachbia", VoiceType.PREBUILT, "Lively · Lower pitch"),
        TtsVoice("Sadaltager", "Sadaltager", VoiceType.PREBUILT, "Knowledgeable · Middle pitch"),
        TtsVoice("Sulafat", "Sulafat", VoiceType.PREBUILT, "Warm · Middle pitch")
    )

    fun formatVoiceName(voiceId: String, voices: List<TtsVoice>): String {
        val clean = voiceId.trim()
        if (clean.isEmpty()) return DEFAULT_VOICE_ID
        return voices.firstOrNull { it.id.equals(clean, ignoreCase = true) }?.name ?: clean
    }

    fun defaultVoicesSorted(): List<TtsVoice> {
        return FALLBACK_VOICES.sortedWith(
            compareBy<TtsVoice> { if (it.type == VoiceType.CUSTOM) 0 else 1 }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    fun findEncoding(encodingId: String): TtsAudioEncoding {
        return AUDIO_ENCODINGS.firstOrNull { it.id.equals(encodingId.trim(), ignoreCase = true) }
            ?: AUDIO_ENCODINGS.first()
    }
}