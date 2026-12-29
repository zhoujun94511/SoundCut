package com.soundcut.app.media

import android.media.AudioFormat
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin PCM conversion and format validation utilities.
 * Supports 16-bit, float, 8-bit, 24-bit packed, and 32-bit integer PCM outputs from OEM decoders,
 * with reusable output buffer support for zero steady-state GC churn on long videos.
 */
object PcmConverter {

    // Android API 31+ constants defined explicitly for clarity across compile/runtime SDKs
    const val ENCODING_PCM_24BIT_PACKED_COMPAT = 21
    const val ENCODING_PCM_32BIT_COMPAT = 22

    val SUPPORTED_MP3_SAMPLE_RATES: Set<Int> = setOf(
        8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000,
    )

    val SUPPORTED_AAC_SAMPLE_RATES: Set<Int> = setOf(
        8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000,
    )

    /**
     * Caps the requested CBR bitrate to the maximum allowed by the MPEG version for [sampleRate]:
     * MPEG-1 (32–48 kHz) 320 kbps, MPEG-2 (16–24 kHz) 160 kbps, MPEG-2.5 (8–12 kHz) 64 kbps.
     */
    fun effectiveMp3Bitrate(sampleRate: Int, requestedKbps: Int): Int {
        val max = when {
            sampleRate >= 32000 -> 320
            sampleRate >= 16000 -> 160
            else -> 64
        }
        return minOf(requestedKbps, max)
    }

    fun validateForMp3(sampleRate: Int, channelCount: Int) {
        if (channelCount !in 1..2) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "MP3 encoding only supports mono (1ch) and stereo (2ch); got ${channelCount}ch",
            )
        }
        if (sampleRate !in SUPPORTED_MP3_SAMPLE_RATES) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Unsupported sample rate for MP3 encoding: $sampleRate Hz",
            )
        }
    }

    fun validateForAacTranscode(sampleRate: Int, channelCount: Int) {
        if (channelCount !in 1..2) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "AAC transcoding only supports mono (1ch) and stereo (2ch); got ${channelCount}ch",
            )
        }
        if (sampleRate !in SUPPORTED_AAC_SAMPLE_RATES) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Unsupported sample rate for AAC transcoding: $sampleRate Hz",
            )
        }
    }

    fun bytesPerSampleFor(pcmEncoding: Int): Int = when (pcmEncoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_16BIT -> 2
        ENCODING_PCM_24BIT_PACKED_COMPAT -> 3
        AudioFormat.ENCODING_PCM_FLOAT, ENCODING_PCM_32BIT_COMPAT -> 4
        else -> throw ExtractionException(
            ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
            "Unsupported decoded PCM encoding: $pcmEncoding",
        )
    }

    /**
     * Reusable-buffer overload: converts up to [byteCount] bytes from [buffer] into [reusableOut]
     * (growing it only when needed) and returns `(array, validSampleCount)`.
     * Aligned to whole [channelCount] frames so partial trailing bytes never corrupt channel alignment.
     */
    fun toPcm16ShortsReusable(
        buffer: ByteBuffer,
        byteCount: Int,
        pcmEncoding: Int,
        channelCount: Int,
        reusableOut: ShortArray,
    ): Pair<ShortArray, Int> {
        if (byteCount <= 0) return reusableOut to 0
        val safeBytes = minOf(byteCount, buffer.remaining())
        val bytesPerSample = bytesPerSampleFor(pcmEncoding)
        val rawSamples = safeBytes / bytesPerSample
        val alignedSamples = if (channelCount > 1) (rawSamples / channelCount) * channelCount else rawSamples
        if (alignedSamples <= 0) return reusableOut to 0

        val out = if (reusableOut.size >= alignedSamples) reusableOut else ShortArray(maxOf(alignedSamples, reusableOut.size * 2))
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                for (i in 0 until alignedSamples) {
                    out[i] = dup.short
                }
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                for (i in 0 until alignedSamples) {
                    val f = dup.float
                    val clamped = if (f.isNaN()) 0f else f.coerceIn(-1.0f, 1.0f)
                    out[i] = (clamped * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                for (i in 0 until alignedSamples) {
                    val unsigned = dup.get().toInt() and 0xFF
                    out[i] = ((unsigned - 128) shl 8).toShort()
                }
            }
            ENCODING_PCM_24BIT_PACKED_COMPAT -> {
                for (i in 0 until alignedSamples) {
                    val b0 = dup.get().toInt() and 0xFF
                    val b1 = dup.get().toInt() and 0xFF
                    val b2 = dup.get().toInt() // sign-extended MSB
                    val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                    out[i] = (sample24 shr 8).toShort()
                }
            }
            ENCODING_PCM_32BIT_COMPAT -> {
                for (i in 0 until alignedSamples) {
                    out[i] = (dup.int shr 16).toShort()
                }
            }
            else -> throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Unsupported decoded PCM encoding: $pcmEncoding",
            )
        }
        return out to alignedSamples
    }

    /**
     * Reusable-buffer overload for AAC transcoding: writes signed 16-bit little-endian bytes into
     * [reusableBytes] and returns `(byteArray, validByteCount)`.
     */
    fun toPcm16LittleEndianBytesReusable(
        buffer: ByteBuffer,
        byteCount: Int,
        pcmEncoding: Int,
        channelCount: Int,
        reusableBytes: ByteArray,
        reusableShorts: ShortArray,
    ): Triple<ByteArray, Int, ShortArray> {
        if (byteCount <= 0) return Triple(reusableBytes, 0, reusableShorts)
        val safeBytes = minOf(byteCount, buffer.remaining())
        if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
            val frameBytes = maxOf(1, channelCount) * 2
            val alignedBytes = (safeBytes / frameBytes) * frameBytes
            if (alignedBytes <= 0) return Triple(reusableBytes, 0, reusableShorts)
            val out = if (reusableBytes.size >= alignedBytes) reusableBytes else ByteArray(maxOf(alignedBytes, reusableBytes.size * 2))
            buffer.duplicate().get(out, 0, alignedBytes)
            return Triple(out, alignedBytes, reusableShorts)
        }
        val (shorts, sampleCount) = toPcm16ShortsReusable(buffer, safeBytes, pcmEncoding, channelCount, reusableShorts)
        val neededBytes = sampleCount * 2
        if (neededBytes <= 0) return Triple(reusableBytes, 0, shorts)
        val out = if (reusableBytes.size >= neededBytes) reusableBytes else ByteArray(maxOf(neededBytes, reusableBytes.size * 2))
        var j = 0
        for (i in 0 until sampleCount) {
            val v = shorts[i].toInt()
            out[j++] = (v and 0xFF).toByte()
            out[j++] = ((v ushr 8) and 0xFF).toByte()
        }
        return Triple(out, neededBytes, shorts)
    }

    /**
     * Convenience wrapper allocating an exact-sized ShortArray (used in unit tests).
     */
    fun toPcm16Shorts(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int, channelCount: Int = 1): ShortArray {
        val (arr, count) = toPcm16ShortsReusable(buffer, byteCount, pcmEncoding, channelCount, ShortArray(0))
        return if (arr.size == count) arr else arr.copyOf(count)
    }

    /**
     * Convenience wrapper allocating an exact-sized ByteArray (used in unit tests).
     */
    fun toPcm16LittleEndianBytes(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int, channelCount: Int = 1): ByteArray {
        val (arr, count, _) = toPcm16LittleEndianBytesReusable(buffer, byteCount, pcmEncoding, channelCount, ByteArray(0), ShortArray(0))
        return if (arr.size == count) arr else arr.copyOf(count)
    }
}
