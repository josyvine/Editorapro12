package com.vineyard.editoraPRO.app.domain.share

import com.vineyard.editoraPRO.app.data.model.ClipAsset
import com.vineyard.editoraPRO.app.data.model.OutputMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class DecodedQrPackage(
    val title: String,
    val instruction: String,
    val scriptText: String,
    val sourceLabel: String
)

data class QrPartHeader(
    val groupId: String,
    val index: Int,
    val total: Int,
    val body: String
)

sealed class QrEncodeResult {
    data class Success(
        val parts: List<String>,
        val totalChars: Int,
        val compacted: Boolean
    ) : QrEncodeResult()

    data class Failure(
        val reason: String
    ) : QrEncodeResult()
}

/**
 * Dual-payload QR codec that packages User 2 setup instructions + executable JS/JSON scripts
 * into high-capacity QR-Alphanumeric payloads using GZIP compression + Base45 (RFC 9285).
 * Automatically compacts and, if still oversized for a single QR code, splits losslessly into
 * numbered multi-part QR cards (EPQR2:<group>:<idx>:<total>:<base45Chunk>).
 */
object QrScriptCodec {

    const val PART_SEPARATOR = "\n"

    private const val PAYLOAD_PREFIX = "EPQR1:"
    private const val MULTI_PART_PREFIX = "EPQR2:"
    private const val MAX_QR_ALPHANUMERIC_CHARS = 4250
    private const val MAX_MULTI_PART_BODY_CHARS = 4200
    private const val MAX_MULTI_QR_PARTS = 20
    private const val BASE45_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class WireQrPayload(
        val t: String = "",
        val i: String = "",
        val s: String = "",
        val src: String = ""
    )

    fun encodePackage(
        title: String,
        instruction: String,
        scriptText: String,
        sourceLabel: String
    ): String? {
        return when (val res = encodePackageResult(title, instruction, scriptText, sourceLabel)) {
            is QrEncodeResult.Success -> if (res.parts.size == 1) res.parts.first() else null
            is QrEncodeResult.Failure -> null
        }
    }

    fun encodePackageResult(
        title: String,
        instruction: String,
        scriptText: String,
        sourceLabel: String
    ): QrEncodeResult {
        val cleanScript = scriptText.trim()
        if (cleanScript.isBlank()) {
            return QrEncodeResult.Failure("Script content is empty.")
        }

        val cleanTitle = title.trim().take(64)
        val cleanInstruction = instruction.trim()
        val cleanSource = sourceLabel.trim().take(40)

        return try {
            // 1. Raw single-QR attempt (exact formatting preserved)
            val rawBase45 = compressToBase45(
                WireQrPayload(
                    t = cleanTitle,
                    i = cleanInstruction,
                    s = cleanScript,
                    src = cleanSource
                )
            )
            val rawSingle = PAYLOAD_PREFIX + rawBase45
            if (rawSingle.length <= MAX_QR_ALPHANUMERIC_CHARS) {
                return QrEncodeResult.Success(
                    parts = listOf(rawSingle),
                    totalChars = rawSingle.length,
                    compacted = false
                )
            }

            // 2. Lossless compaction (safe comment strip + blank/indent trim)
            val compactScript = compactScriptForQr(cleanScript)
            val compactInstrFull = compactInstructionText(cleanInstruction)
            val compactBase45Full = compressToBase45(
                WireQrPayload(
                    t = cleanTitle,
                    i = compactInstrFull,
                    s = compactScript,
                    src = cleanSource
                )
            )
            val compactSingleFull = PAYLOAD_PREFIX + compactBase45Full
            if (compactSingleFull.length <= MAX_QR_ALPHANUMERIC_CHARS) {
                return QrEncodeResult.Success(
                    parts = listOf(compactSingleFull),
                    totalChars = compactSingleFull.length,
                    compacted = true
                )
            }

            // 3. Try trimmed instruction to squeeze borderline scripts into 1 QR
            if (compactInstrFull.length > 480) {
                val compactBase45ShortInstr = compressToBase45(
                    WireQrPayload(
                        t = cleanTitle,
                        i = compactInstrFull.take(480),
                        s = compactScript,
                        src = cleanSource
                    )
                )
                val compactSingleShort = PAYLOAD_PREFIX + compactBase45ShortInstr
                if (compactSingleShort.length <= MAX_QR_ALPHANUMERIC_CHARS) {
                    return QrEncodeResult.Success(
                        parts = listOf(compactSingleShort),
                        totalChars = compactSingleShort.length,
                        compacted = true
                    )
                }
            }

            // 4. Multi-QR split using the smaller full-instruction payload (preserves everything)
            val useCompacted = compactBase45Full.length <= rawBase45.length
            val chosenBase45 = if (useCompacted) compactBase45Full else rawBase45
            val chunks = chosenBase45.chunked(MAX_MULTI_PART_BODY_CHARS)
            if (chunks.size > MAX_MULTI_QR_PARTS) {
                return QrEncodeResult.Failure(
                    "Script needs ${chunks.size} QR parts (max $MAX_MULTI_QR_PARTS supported)."
                )
            }

            val groupId = sha256Short(cleanScript).take(6).uppercase(Locale.US)
            val total = chunks.size
            val parts = chunks.mapIndexed { idx, bodyChunk ->
                "$MULTI_PART_PREFIX$groupId:${idx + 1}:$total:$bodyChunk"
            }
            QrEncodeResult.Success(
                parts = parts,
                totalChars = chosenBase45.length,
                compacted = useCompacted
            )
        } catch (err: Throwable) {
            QrEncodeResult.Failure(err.message ?: "QR compression failed.")
        }
    }

    fun splitStoredPayloads(storedPayload: String): List<String> {
        if (storedPayload.isEmpty()) return emptyList()
        return storedPayload
            .split(PART_SEPARATOR)
            .map { it.trim('\r') }
            .filter { it.isNotEmpty() }
    }

    fun parsePartHeader(raw: String): QrPartHeader? {
        val cleaned = raw.trim('\r', '\n')
        if (!cleaned.startsWith(MULTI_PART_PREFIX)) return null
        val segments = cleaned.split(':', limit = 5)
        if (segments.size < 5) return null
        val groupId = segments[1].trim()
        val index = segments[2].trim().toIntOrNull() ?: return null
        val total = segments[3].trim().toIntOrNull() ?: return null
        val body = segments[4]
        if (groupId.isBlank() || index < 1 || total < 1 || index > total || total > MAX_MULTI_QR_PARTS) {
            return null
        }
        return QrPartHeader(
            groupId = groupId,
            index = index,
            total = total,
            body = body
        )
    }

    fun decodePackageParts(parts: List<String>): DecodedQrPackage? {
        if (parts.isEmpty()) return null
        val parsedHeaders = parts.mapNotNull { parsePartHeader(it) }
        if (parsedHeaders.size != parts.size) return null

        val groupId = parsedHeaders.first().groupId
        val total = parsedHeaders.first().total
        if (parsedHeaders.any { it.groupId != groupId || it.total != total }) return null

        val byIndex = parsedHeaders.associateBy { it.index }
        if (byIndex.size != total) return null

        val fullBase45 = StringBuilder()
        for (idx in 1..total) {
            val part = byIndex[idx] ?: return null
            fullBase45.append(part.body)
        }

        return decodeBase45WirePackage(fullBase45.toString())
    }

    fun decodePackage(rawQrPayload: String): DecodedQrPackage? {
        val cleaned = rawQrPayload.trim('\r', '\n')
        if (cleaned.isEmpty()) return null

        if (cleaned.startsWith(PAYLOAD_PREFIX)) {
            val b45Body = cleaned.removePrefix(PAYLOAD_PREFIX)
            return decodeBase45WirePackage(b45Body)
        }

        if (cleaned.startsWith(MULTI_PART_PREFIX)) {
            val header = parsePartHeader(cleaned) ?: return null
            return if (header.total == 1) decodeBase45WirePackage(header.body) else null
        }

        val trimmed = cleaned.trim()
        // Graceful fallback if scanning an uncompressed plain-text script QR
        if (trimmed.contains("===JSON_RESULT===") || trimmed.contains("renderFrame")) {
            val instrMarker = "===INSTRUCTION_RESULT==="
            val jsonMarker = "===JSON_RESULT==="
            val iIdx = trimmed.indexOf(instrMarker)
            val jIdx = trimmed.indexOf(jsonMarker)
            val instruction = if (iIdx != -1 && jIdx > iIdx) {
                trimmed.substring(iIdx + instrMarker.length, jIdx).trim()
            } else {
                "External script loaded from QR. Upload matching media in Step 2A and tap Run Offline."
            }
            val cleanScript = if (jIdx != -1) trimmed.substring(jIdx).trim() else trimmed
            return DecodedQrPackage(
                title = "Imported Script QR",
                instruction = instruction,
                scriptText = cleanScript,
                sourceLabel = "Plain Script QR"
            )
        }

        return null
    }

    fun buildDefaultInstruction(
        prompt: String,
        clips: List<ClipAsset>,
        hasRefVideo: Boolean,
        hasCustomAudio: Boolean,
        outputMode: OutputMode
    ): String {
        val imgCount = clips.count { it.isImage }
        val vidCount = clips.count { !it.isImage }

        val refLine = if (hasRefVideo) {
            "• Step 1 (Reference): Optional — upload a reference video if you want matching music/timing, or skip."
        } else {
            "• Step 1 (Reference): Skip Step 1 (not needed for this preset)."
        }

        val mediaLine = when {
            imgCount == 0 && vidCount == 0 ->
                "• Step 2A (Media): No media clips required (procedural render), or add optional backdrop media."
            imgCount > 0 && vidCount > 0 ->
                "• Step 2A (Media): Upload $imgCount photo(s) and $vidCount video clip(s)."
            imgCount > 0 ->
                "• Step 2A (Media): Upload $imgCount photo(s)."
            else ->
                "• Step 2A (Media): Upload $vidCount video clip(s)."
        }

        val audioLine = when {
            outputMode == OutputMode.IMAGE -> "• Output Mode: Still Image (${outputMode.label}) — no audio required."
            hasCustomAudio -> "• Audio: Attach a custom music track in Step 2A (recommended)."
            else -> "• Audio: Optional — attach custom music or let script audio run automatically."
        }

        val effectLine = if (prompt.isNotBlank()) {
            "• Prompt / Style: ${prompt.replace('\n', ' ').take(160)}"
        } else {
            "• Prompt / Style: Ready-to-run ${outputMode.label} preset."
        }

        return listOf(refLine, mediaLine, audioLine, effectLine).joinToString("\n")
    }

    fun sha256Short(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun compactInstructionText(raw: String): String {
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun compactScriptForQr(rawScript: String): String {
        val codeMarker = "===CODE_RESULT==="
        val cIdx = rawScript.indexOf(codeMarker)
        if (cIdx < 0) {
            return rawScript.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }

        val headerSection = rawScript.substring(0, cIdx + codeMarker.length)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        val codeSection = rawScript.substring(cIdx + codeMarker.length)
        val compactedCode = stripSafeStandaloneComments(codeSection)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("//") }
            .joinToString("\n")

        return "$headerSection\n$compactedCode"
    }

    private fun stripSafeStandaloneComments(code: String): String {
        val sb = StringBuilder(code.length)
        var i = 0
        val len = code.length
        var inSingle = false
        var inDouble = false
        var inTemplate = false
        var inBlockComment = false
        var escaped = false

        while (i < len) {
            val ch = code[i]
            val next = if (i + 1 < len) code[i + 1] else '\u0000'

            if (inBlockComment) {
                if (ch == '*' && next == '/') {
                    inBlockComment = false
                    i += 2
                    continue
                }
                if (ch == '\n') sb.append('\n')
                i++
                continue
            }

            if (inSingle) {
                sb.append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '\'') inSingle = false
                i++
                continue
            }

            if (inDouble) {
                sb.append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inDouble = false
                i++
                continue
            }

            if (inTemplate) {
                sb.append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '`') inTemplate = false
                i++
                continue
            }

            if (ch == '/' && next == '*') {
                inBlockComment = true
                i += 2
                continue
            }
            if (ch == '\'') {
                inSingle = true
                sb.append(ch)
                i++
                continue
            }
            if (ch == '"') {
                inDouble = true
                sb.append(ch)
                i++
                continue
            }
            if (ch == '`') {
                inTemplate = true
                sb.append(ch)
                i++
                continue
            }

            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    private fun decodeBase45WirePackage(b45Body: String): DecodedQrPackage? {
        return runCatching {
            val gzBytes = decodeBase45(b45Body)
            val jsonStr = gunzip(gzBytes)
            val wire = json.decodeFromString<WireQrPayload>(jsonStr)
            if (wire.s.isBlank()) return null
            DecodedQrPackage(
                title = wire.t.ifBlank { "Shared editoraPRO Script" },
                instruction = wire.i.ifBlank { "Follow Step 2 media upload and tap Run Offline." },
                scriptText = wire.s,
                sourceLabel = wire.src.ifBlank { "QR Preset" }
            )
        }.getOrNull()
    }

    private fun compressToBase45(wire: WireQrPayload): String {
        val rawJson = json.encodeToString(wire)
        val compressed = gzip(rawJson.toByteArray(Charsets.UTF_8))
        return encodeBase45(compressed)
    }

    private fun gzip(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun gunzip(compressed: ByteArray): String {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            return gis.readBytes().toString(Charsets.UTF_8)
        }
    }

    private fun encodeBase45(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size * 3 + 1) / 2)
        var i = 0
        while (i + 1 < bytes.size) {
            val v = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            val c = v / 2025
            val rem = v % 2025
            val b = rem / 45
            val a = rem % 45
            sb.append(BASE45_ALPHABET[a])
            sb.append(BASE45_ALPHABET[b])
            sb.append(BASE45_ALPHABET[c])
            i += 2
        }
        if (i < bytes.size) {
            val v = bytes[i].toInt() and 0xFF
            val b = v / 45
            val a = v % 45
            sb.append(BASE45_ALPHABET[a])
            sb.append(BASE45_ALPHABET[b])
        }
        return sb.toString()
    }

    private fun decodeBase45(encoded: String): ByteArray {
        val bos = ByteArrayOutputStream()
        var i = 0
        val len = encoded.length
        while (i + 2 < len) {
            val a = BASE45_ALPHABET.indexOf(encoded[i])
            val b = BASE45_ALPHABET.indexOf(encoded[i + 1])
            val c = BASE45_ALPHABET.indexOf(encoded[i + 2])
            require(a >= 0 && b >= 0 && c >= 0) { "Invalid Base45 character" }
            val v = a + b * 45 + c * 2025
            require(v <= 65535) { "Base45 overflow" }
            bos.write((v shr 8) and 0xFF)
            bos.write(v and 0xFF)
            i += 3
        }
        if (i < len) {
            require(len - i == 2) { "Truncated Base45 payload" }
            val a = BASE45_ALPHABET.indexOf(encoded[i])
            val b = BASE45_ALPHABET.indexOf(encoded[i + 1])
            require(a >= 0 && b >= 0) { "Invalid Base45 character" }
            val v = a + b * 45
            require(v <= 255) { "Base45 byte overflow" }
            bos.write(v and 0xFF)
        }
        return bos.toByteArray()
    }
}