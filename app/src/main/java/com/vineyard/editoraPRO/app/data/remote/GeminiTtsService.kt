package com.vineyard.editoraPRO.app.data.remote

import com.vineyard.editoraPRO.app.data.model.TokenUsageSnapshot
import com.vineyard.editoraPRO.app.data.model.TtsCatalog
import com.vineyard.editoraPRO.app.data.model.TtsVoice
import com.vineyard.editoraPRO.app.data.model.VoiceType
import com.vineyard.editoraPRO.app.data.model.isLegacyPreviewModel
import com.vineyard.editoraPRO.app.domain.engine.TtsRequest
import com.vineyard.editoraPRO.app.security.SecurityGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class TtsSpeechResult(
    val base64Data: String,
    val mimeType: String,
    val usage: TokenUsageSnapshot? = null
)

class GeminiTtsService(
    private val baseUrlProvider: () -> String = { SecurityGuard.getAiStudioBaseUrl() },
    private val httpClient: OkHttpClient = defaultTtsClient()
) {
    private fun normalizedV1BetaBaseUrl(): String {
        val raw = baseUrlProvider().trim().trimEnd('/')
        return when {
            raw.endsWith("/v1beta", ignoreCase = true) || raw.endsWith("/v1", ignoreCase = true) -> raw
            else -> "$raw/v1beta"
        }
    }

    suspend fun fetchLiveVoices(apiKey: String): List<TtsVoice> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Missing AI Studio API key." }
        val base = normalizedV1BetaBaseUrl()
        val results = mutableListOf<TtsVoice>()
        val seenTokens = mutableSetOf<String>()
        var pageToken: String? = null

        try {
            do {
                val urlBuilder = "$base/voices".toHttpUrl().newBuilder()
                    .addQueryParameter("pageSize", "100")
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("pageToken", pageToken)
                }

                val req = Request.Builder()
                    .url(urlBuilder.build())
                    .header("x-goog-api-key", cleanKey)
                    .get()
                    .build()

                val call = httpClient.newCall(req)
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }

                pageToken = try {
                    call.execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val msg = parseApiError(body, resp.code)
                            throw GeminiHttpException(resp.code, "[HTTP ${resp.code}] $msg")
                        }
                        val root = JSONObject(body)
                        val arr = root.optJSONArray("voices")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val rawId = item.optString("id")
                                    .ifBlank { item.optString("name") }
                                    .removePrefix("voices/")
                                    .trim()
                                if (rawId.isEmpty()) continue

                                val typeRaw = item.optString("type").lowercase(Locale.US)
                                val isCustom = rawId.startsWith("voice_") ||
                                    rawId.startsWith("voicekey_") ||
                                    typeRaw.contains("prompted") ||
                                    typeRaw.contains("replicated")

                                val displayName = item.optString("display_name")
                                    .ifBlank { item.optString("displayName") }
                                    .ifBlank { rawId }
                                    .trim()

                                val descParts = listOf(
                                    item.optString("description"),
                                    item.optString("style"),
                                    item.optString("pitch"),
                                    item.optString("gender"),
                                    item.optString("accent"),
                                    item.optString("region")
                                        .ifBlank { item.optString("language_code") }
                                        .ifBlank { item.optString("languageCode") }
                                ).map { it.trim() }.filter { it.isNotEmpty() }

                                val description = if (descParts.isNotEmpty()) {
                                    descParts.joinToString(" · ")
                                } else if (isCustom) {
                                    "Custom API Voice"
                                } else {
                                    "Prebuilt Studio Voice"
                                }

                                results.add(
                                    TtsVoice(
                                        id = rawId,
                                        name = displayName,
                                        type = if (isCustom) VoiceType.CUSTOM else VoiceType.PREBUILT,
                                        description = description
                                    )
                                )
                            }
                        }
                        root.optString("nextPageToken")
                            .takeIf { it.isNotBlank() && seenTokens.add(it) }
                    }
                } finally {
                    cancelHandle?.dispose()
                }
            } while (!pageToken.isNullOrBlank())

            results
        } catch (e: IOException) {
            if (!coroutineContext.isActive) throw CancellationException("Cancelled by user.")
            throw e
        }
    }

    suspend fun generateSpeech(
        apiKey: String,
        modelId: String,
        payloadJson: String
    ): TtsSpeechResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().removePrefix("models/")
        require(cleanKey.isNotEmpty()) { "Missing AI Studio API key." }
        require(cleanModel.isNotEmpty()) { "Missing TTS model ID." }

        val base = normalizedV1BetaBaseUrl()
        val url = "$base/models".toHttpUrl().newBuilder()
            .addPathSegment("$cleanModel:generateContent")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanKey)
            .post(payloadJson.toRequestBody(JSON_MEDIA))
            .build()

        val call = httpClient.newCall(req)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }

        try {
            call.execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = parseApiError(body, resp.code)
                    throw GeminiHttpException(resp.code, "[HTTP ${resp.code}] $msg")
                }

                val root = JSONObject(body)
                val usage = root.optJSONObject("usageMetadata")?.let { parseUsageMetadata(it) }

                val candidates = root.optJSONArray("candidates")
                val parts = candidates
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")

                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        val inlineData = part.optJSONObject("inlineData") ?: continue
                        val data = inlineData.optString("data")
                        if (data.isNotBlank()) {
                            val mime = inlineData.optString("mimeType").ifBlank { "audio/wav" }
                            return@withContext TtsSpeechResult(
                                base64Data = data,
                                mimeType = mime,
                                usage = usage
                            )
                        }
                    }
                }

                throw IOException("Gemini TTS response did not contain inline audio data.")
            }
        } catch (e: IOException) {
            if (!coroutineContext.isActive) throw CancellationException("Cancelled by user.")
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    suspend fun deleteCustomVoice(apiKey: String, voiceId: String) = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanVoice = voiceId.trim().removePrefix("voices/")
        require(cleanKey.isNotEmpty()) { "Missing AI Studio API key." }
        require(cleanVoice.isNotEmpty()) { "Missing voice ID." }

        val base = normalizedV1BetaBaseUrl()
        val url = "$base/voices".toHttpUrl().newBuilder()
            .addPathSegment(cleanVoice)
            .build()

        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanKey)
            .delete()
            .build()

        val call = httpClient.newCall(req)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val msg = parseApiError(body, resp.code)
                    throw GeminiHttpException(resp.code, "[HTTP ${resp.code}] $msg")
                }
            }
        } catch (e: IOException) {
            if (!coroutineContext.isActive) throw CancellationException("Cancelled by user.")
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    fun buildVoiceConfig(voiceId: String, modelId: String): JSONObject {
        val cleanVoice = voiceId.trim().ifBlank { TtsCatalog.DEFAULT_VOICE_ID }
        val isCustom = cleanVoice.startsWith("voice_") || cleanVoice.startsWith("voicekey_")
        return if (isLegacyPreviewModel(modelId) && !isCustom) {
            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", cleanVoice))
        } else {
            JSONObject().put("voice", cleanVoice)
        }
    }

    fun buildPreviewPayload(voiceId: String, voiceName: String, modelId: String): JSONObject {
        val safeName = voiceName.trim().ifBlank { voiceId }
        val part = JSONObject().put("text", "Hi! I am $safeName. Ready whenever you are.")
        val content = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(part))
        val speechConfig = JSONObject()
            .put("voiceConfig", buildVoiceConfig(voiceId, modelId))
        val genConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", speechConfig)
        return JSONObject()
            .put("contents", JSONArray().put(content))
            .put("generationConfig", genConfig)
    }

    fun buildTtsPayload(
        request: TtsRequest,
        resolvedModel: String,
        defaultVoiceId: String,
        defaultStyle: String,
        defaultLanguage: String,
        defaultEncoding: String,
        defaultTemperature: Float,
        defaultSendTemperature: Boolean,
        availableVoices: List<TtsVoice>
    ): JSONObject {
        data class ResolvedTurn(
            val speaker: String,
            val voiceId: String,
            val style: String,
            val text: String
        )

        val fallbackPrimaryVoice = resolveVoiceId(defaultVoiceId, availableVoices)
            .ifBlank { TtsCatalog.DEFAULT_VOICE_ID }

        val rawTurns: List<ResolvedTurn> = if (request.turns.isNotEmpty()) {
            request.turns.mapIndexedNotNull { idx, turn ->
                val cleanText = turn.text.trim()
                if (cleanText.isEmpty()) return@mapIndexedNotNull null
                val speaker = turn.speaker.trim().ifBlank { "Speaker ${idx + 1}" }
                val rawVoice = turn.voice.trim()
                val resolvedVoice = if (rawVoice.isNotEmpty() && !isGenericVoicePlaceholder(rawVoice)) {
                    resolveVoiceId(rawVoice, availableVoices)
                } else if (idx % 2 == 1 && request.turns.size > 1) {
                    "Puck"
                } else {
                    fallbackPrimaryVoice
                }
                val style = turn.style.trim().ifBlank { defaultStyle.trim() }
                ResolvedTurn(speaker, resolvedVoice, style, cleanText)
            }
        } else {
            val cleanText = request.text.trim()
            if (cleanText.isNotEmpty()) {
                val speaker = request.speaker.trim().ifBlank { "Speaker 1" }
                val rawVoice = request.voice.trim()
                val resolvedVoice = if (rawVoice.isNotEmpty() && !isGenericVoicePlaceholder(rawVoice)) {
                    resolveVoiceId(rawVoice, availableVoices)
                } else {
                    fallbackPrimaryVoice
                }
                val style = request.style.trim().ifBlank { defaultStyle.trim() }
                listOf(ResolvedTurn(speaker, resolvedVoice, style, cleanText))
            } else {
                emptyList()
            }
        }

        require(rawTurns.isNotEmpty()) { "TTS text is empty." }

        val uniqueSpeakers = linkedMapOf<String, String>()
        for (turn in rawTurns) {
            if (!uniqueSpeakers.containsKey(turn.speaker)) {
                uniqueSpeakers[turn.speaker] = turn.voiceId
            }
        }
        val isMultiSpeaker = uniqueSpeakers.size > 1

        val partsArr = JSONArray()
        for (turn in rawTurns) {
            val partObj = JSONObject().put("text", turn.text)
            val meta = JSONObject()
            if (isMultiSpeaker) {
                meta.put("speaker", turn.speaker)
            }
            if (turn.style.isNotBlank()) {
                meta.put("style", turn.style)
            }
            if (meta.length() > 0) {
                partObj.put("speechMetadata", meta)
            }
            partsArr.put(partObj)
        }

        val speechConfig = JSONObject()
        val cleanLang = defaultLanguage.trim()
        if (cleanLang.isNotEmpty()) {
            speechConfig.put("languageCode", cleanLang)
        }
        if (isMultiSpeaker) {
            val configsArr = JSONArray()
            for ((speaker, voiceId) in uniqueSpeakers) {
                configsArr.put(
                    JSONObject()
                        .put("speaker", speaker)
                        .put("voiceConfig", buildVoiceConfig(voiceId, resolvedModel))
                )
            }
            speechConfig.put(
                "multiSpeakerVoiceConfig",
                JSONObject().put("speakerVoiceConfigs", configsArr)
            )
        } else {
            val singleVoice = uniqueSpeakers.values.firstOrNull() ?: fallbackPrimaryVoice
            speechConfig.put("voiceConfig", buildVoiceConfig(singleVoice, resolvedModel))
        }

        val genConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", speechConfig)

        if (defaultSendTemperature) {
            val roundedTemp = Math.round(defaultTemperature.coerceIn(0f, 2f) * 10.0) / 10.0
            genConfig.put("temperature", roundedTemp)
        }

        val mimeType = TtsCatalog.findEncoding(defaultEncoding).responseMimeType
        if (!mimeType.isNullOrBlank()) {
            genConfig.put("responseMimeType", mimeType)
        }

        val contentObj = JSONObject()
            .put("role", "user")
            .put("parts", partsArr)

        return JSONObject()
            .put("contents", JSONArray().put(contentObj))
            .put("generationConfig", genConfig)
    }

    private fun isGenericVoicePlaceholder(raw: String): Boolean {
        return raw.lowercase(Locale.US) in NON_VOICE_PLACEHOLDERS
    }

    private fun resolveVoiceId(raw: String, availableVoices: List<TtsVoice>): String {
        val clean = raw.trim().removePrefix("voices/")
        if (clean.isEmpty()) return ""
        val byId = availableVoices.firstOrNull { it.id.equals(clean, ignoreCase = true) }
        if (byId != null) return byId.id
        val byName = availableVoices.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        if (byName != null) return byName.id
        return clean
    }

    private fun parseUsageMetadata(um: JSONObject): TokenUsageSnapshot? {
        val snap = TokenUsageSnapshot(
            promptTokens = um.optInt("promptTokenCount", 0),
            candidatesTokens = um.optInt("candidatesTokenCount", 0),
            thoughtsTokens = um.optInt("thoughtsTokenCount", 0),
            cachedTokens = um.optInt("cachedContentTokenCount", 0),
            totalTokens = um.optInt("totalTokenCount", 0)
        )
        return if (snap.hasData) snap else null
    }

    private fun parseApiError(body: String, code: Int): String {
        if (body.isNotBlank()) {
            val parsed = runCatching {
                JSONObject(body).optJSONObject("error")?.optString("message")
            }.getOrNull()
            if (!parsed.isNullOrBlank()) return parsed
        }
        return "HTTP $code"
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val NON_VOICE_PLACEHOLDERS = setOf(
            "auto", "default", "single", "multi", "none", "null", "undefined", "standard", "custom"
        )

        fun defaultTtsClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}