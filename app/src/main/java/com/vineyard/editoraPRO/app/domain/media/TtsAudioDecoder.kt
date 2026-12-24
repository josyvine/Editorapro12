package com.vineyard.editoraPRO.app.domain.media

import android.util.Base64
import com.vineyard.editoraPRO.app.data.model.PcmAudioBuffer
import com.vineyard.editoraPRO.app.domain.engine.TtsRequest
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

object TtsAudioDecoder {

    private const val PREVIEW_DIR_NAME = "tts_audio"
    private const val CACHE_DIR_NAME = "tts_cache"
    private const val MAX_DISK_CACHE_FILES = 80
    private val RATE_REGEX = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE)

    fun base64ToPlayableWavBytes(base64Data: String, mimeType: String): ByteArray {
        val raw = Base64.decode(base64Data, Base64.DEFAULT)
        if (raw.size >= 4 &&
            raw[0] == 0x52.toByte() && // R
            raw[1] == 0x49.toByte() && // I
            raw[2] == 0x46.toByte() && // F
            raw[3] == 0x46.toByte()    // F
        ) {
            return raw
        }

        val lowerMime = mimeType.lowercase(Locale.US)
        if (lowerMime.contains("wav")) {
            return raw
        }

        val parsedRate = RATE_REGEX.find(lowerMime)?.groupValues?.getOrNull(1)?.toIntOrNull()

        return when {
            lowerMime.contains("mulaw") -> {
                val pcm = decodeMuLawToPcm16(raw)
                wrapPcm16InWav(pcm, parsedRate ?: 8000)
            }
            lowerMime.contains("alaw") -> {
                val pcm = decodeALawToPcm16(raw)
                wrapPcm16InWav(pcm, parsedRate ?: 8000)
            }
            else -> {
                wrapPcm16InWav(raw, parsedRate ?: 24000)
            }
        }
    }

    fun wavBytesToPcmAudioBuffer(wavBytes: ByteArray): PcmAudioBuffer {
        if (wavBytes.size < 44) {
            throw IllegalArgumentException("Invalid WAV audio payload (${wavBytes.size} bytes).")
        }

        var sampleRate = 24000
        var channels = 1
        var bitsPerSample = 16
        var dataOffset = 44
        var dataLength = wavBytes.size - 44

        val hasRiffWave = wavBytes[0] == 0x52.toByte() &&
            wavBytes[1] == 0x49.toByte() &&
            wavBytes[2] == 0x46.toByte() &&
            wavBytes[3] == 0x46.toByte() &&
            wavBytes[8] == 0x57.toByte() &&
            wavBytes[9] == 0x41.toByte() &&
            wavBytes[10] == 0x56.toByte() &&
            wavBytes[11] == 0x45.toByte()

        if (hasRiffWave) {
            val bb = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
            var offset = 12
            var foundData = false
            while (offset + 8 <= wavBytes.size) {
                val c0 = wavBytes[offset].toInt().toChar()
                val c1 = wavBytes[offset + 1].toInt().toChar()
                val c2 = wavBytes[offset + 2].toInt().toChar()
                val c3 = wavBytes[offset + 3].toInt().toChar()
                val chunkId = "$c0$c1$c2$c3"
                val chunkSize = bb.getInt(offset + 4)
                if (chunkSize < 0) break

                val payloadStart = offset + 8
                val safeSize = chunkSize.coerceAtMost((wavBytes.size - payloadStart).coerceAtLeast(0))

                if (chunkId == "fmt " && safeSize >= 16) {
                    channels = bb.getShort(payloadStart + 2).toInt().and(0xFFFF).coerceAtLeast(1)
                    sampleRate = bb.getInt(payloadStart + 4).coerceAtLeast(8000)
                    bitsPerSample = bb.getShort(payloadStart + 14).toInt().and(0xFFFF).coerceAtLeast(8)
                } else if (chunkId == "data") {
                    dataOffset = payloadStart
                    dataLength = safeSize
                    foundData = true
                    break
                }

                // RIFF chunks are word-aligned (even offset padding byte if odd chunkSize)
                val paddedSize = chunkSize + (chunkSize and 1)
                offset = payloadStart + paddedSize
            }
            if (!foundData) {
                dataOffset = 44
                dataLength = (wavBytes.size - 44).coerceAtLeast(0)
            }
        } else {
            // Raw 16-bit mono PCM fallback
            dataOffset = 0
            dataLength = wavBytes.size
        }

        val samples: FloatArray = when (bitsPerSample) {
            8 -> {
                val count = dataLength
                FloatArray(count) { i ->
                    val u = wavBytes[dataOffset + i].toInt() and 0xFF
                    ((u - 128) / 128f).coerceIn(-1f, 1f)
                }
            }
            else -> {
                val sampleCount = dataLength / 2
                val out = FloatArray(sampleCount)
                val bb = ByteBuffer.wrap(wavBytes, dataOffset, sampleCount * 2)
                    .order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until sampleCount) {
                    out[i] = (bb.short / 32768f).coerceIn(-1f, 1f)
                }
                out
            }
        }

        val frames = if (channels > 0) samples.size / channels else samples.size
        val durationSec = if (sampleRate > 0) frames.toFloat() / sampleRate.toFloat() else 0f
        return PcmAudioBuffer(samples, sampleRate, channels, durationSec)
    }

    fun writeTempWavFile(cacheDir: File, wavBytes: ByteArray, prefix: String = "tts_preview"): File {
        val dir = File(cacheDir, PREVIEW_DIR_NAME).apply { mkdirs() }
        val file = File(dir, "${prefix}_${System.currentTimeMillis()}.wav")
        file.outputStream().use { out ->
            out.write(wavBytes)
            out.flush()
        }
        return file
    }

    fun buildCacheKey(
        modelId: String,
        request: TtsRequest,
        resolvedVoiceId: String,
        resolvedStyle: String,
        resolvedLanguage: String,
        resolvedEncoding: String,
        resolvedTemperature: Float,
        resolvedSendTemp: Boolean
    ): String {
        val turnsSig = if (request.turns.isNotEmpty()) {
            request.turns.joinToString("||") { t ->
                "${t.speaker.trim()}::${t.voice.trim()}::${t.style.trim()}::${t.text.trim()}"
            }
        } else {
            "${request.speaker.trim()}::${request.voice.trim()}::${request.style.trim()}::${request.text.trim()}"
        }
        val canonical = buildString {
            append("m=").append(modelId.trim().removePrefix("models/").lowercase(Locale.US)).append('\n')
            append("v=").append(resolvedVoiceId.trim()).append('\n')
            append("s=").append(resolvedStyle.trim()).append('\n')
            append("l=").append(resolvedLanguage.trim()).append('\n')
            append("e=").append(resolvedEncoding.trim().uppercase(Locale.US)).append('\n')
            append("st=").append(resolvedSendTemp).append('\n')
            if (resolvedSendTemp) {
                append("t=").append(Math.round(resolvedTemperature.coerceIn(0f, 2f) * 10.0) / 10.0).append('\n')
            }
            append("turns=").append(turnsSig)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun readCachedPcm(cacheDir: File, cacheKey: String): PcmAudioBuffer? {
        val file = File(File(cacheDir, CACHE_DIR_NAME), "$cacheKey.wav")
        if (!file.exists() || file.length() <= 44L) return null
        return runCatching {
            val bytes = file.readBytes()
            wavBytesToPcmAudioBuffer(bytes).takeIf { it.samples.isNotEmpty() && it.durationSec > 0.01f }
        }.getOrNull()
    }

    fun writeCachedWav(cacheDir: File, cacheKey: String, wavBytes: ByteArray) {
        if (wavBytes.size <= 44) return
        runCatching {
            val dir = File(cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val tmp = File(dir, "$cacheKey.tmp")
            val dest = File(dir, "$cacheKey.wav")
            tmp.outputStream().use { out ->
                out.write(wavBytes)
                out.flush()
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            pruneOldCacheFiles(dir)
        }
    }

    private fun pruneOldCacheFiles(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: return
        if (files.size <= MAX_DISK_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_DISK_CACHE_FILES)
            .forEach { runCatching { it.delete() } }
    }

    private fun wrapPcm16InWav(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
        val dataSize = pcmBytes.size
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('R'.code.toByte())
            put('I'.code.toByte())
            put('F'.code.toByte())
            put('F'.code.toByte())
            putInt(36 + dataSize)
            put('W'.code.toByte())
            put('A'.code.toByte())
            put('V'.code.toByte())
            put('E'.code.toByte())
            put('f'.code.toByte())
            put('m'.code.toByte())
            put('t'.code.toByte())
            put(' '.code.toByte())
            putInt(16)
            putShort(1.toShort()) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put('d'.code.toByte())
            put('a'.code.toByte())
            put('t'.code.toByte())
            put('a'.code.toByte())
            putInt(dataSize)
        }.array()

        return ByteArray(header.size + dataSize).also { out ->
            System.arraycopy(header, 0, out, 0, header.size)
            System.arraycopy(pcmBytes, 0, out, header.size, dataSize)
        }
    }

    private fun decodeMuLawToPcm16(muLawBytes: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(muLawBytes.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (raw in muLawBytes) {
            val u = raw.toInt().inv() and 0xFF
            val sign = u and 0x80
            val exp = (u shr 4) and 0x07
            val mant = u and 0x0F
            var sample = (((mant shl 3) + 0x84) shl exp) - 0x84
            if (sign != 0) sample = -sample
            out.putShort(sample.coerceIn(-32768, 32767).toShort())
        }
        return out.array()
    }

    private fun decodeALawToPcm16(aLawBytes: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(aLawBytes.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (raw in aLawBytes) {
            val a = (raw.toInt() and 0xFF) xor 0x55
            val sign = a and 0x80
            val exp = (a shr 4) and 0x07
            val mant = a and 0x0F
            var sample = if (exp == 0) {
                (mant shl 4) + 8
            } else {
                ((mant shl 4) + 0x108) shl (exp - 1)
            }
            if (sign == 0) sample = -sample
            out.putShort(sample.coerceIn(-32768, 32767).toShort())
        }
        return out.array()
    }
}