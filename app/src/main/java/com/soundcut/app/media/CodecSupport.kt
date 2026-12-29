package com.soundcut.app.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.system.ErrnoException
import android.system.OsConstants
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.nio.ByteBuffer

internal object CodecSupport {
    private const val STALL_LIMIT_MS = 15_000L

    /**
     * Creates and starts an audio decoder for [track], automatically falling back to AOSP software
     * decoders (`c2.android.*` / `OMX.google.*`) if a vendor hardware decoder rejects the format.
     */
    fun createDecoder(track: SelectedAudioTrack): MediaCodec {
        // 1. Primary default decoder by MIME
        runCatching {
            val primary = MediaCodec.createDecoderByType(track.mime)
            try {
                primary.configure(track.format, null, null, 0)
                primary.start()
                return primary
            } catch (e: Exception) {
                runCatching { primary.release() }
                throw e
            }
        }

        // 2. Fallback: enumerate all matching decoders, preferring AOSP software codecs
        val candidates = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(track.mime, ignoreCase = true) } }
            .sortedByDescending { isSoftwareCodecName(it.name) }

        var lastError: Exception? = null
        val minimalFormat = MediaFormat.createAudioFormat(track.mime, track.sampleRate, track.channelCount).apply {
            copyCsdBuffers(track.format, this)
        }

        for (info in candidates) {
            for (fmt in listOf(track.format, minimalFormat)) {
                var codec: MediaCodec? = null
                try {
                    codec = MediaCodec.createByCodecName(info.name)
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                    return codec
                } catch (e: Exception) {
                    lastError = e
                    runCatching { codec?.release() }
                }
            }
        }

        throw ExtractionException(
            ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
            "No compatible decoder available for ${track.mime}",
            lastError,
        )
    }

    /**
     * Creates and starts an AAC-LC encoder, falling back to AOSP software AAC encoder if needed.
     */
    fun createAacEncoder(encFormat: MediaFormat): MediaCodec =
        createAudioEncoder(MediaFormat.MIMETYPE_AUDIO_AAC, encFormat, "AAC encoder rejected PCM layout")

    fun createFlacEncoder(sampleRate: Int, channelCount: Int): MediaCodec {
        val encFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_FLAC,
            sampleRate,
            channelCount,
        ).apply {
            setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        return createAudioEncoder(MediaFormat.MIMETYPE_AUDIO_FLAC, encFormat, "FLAC encoder unavailable or rejected PCM layout")
    }

    fun createOpusEncoder(sampleRate: Int, channelCount: Int, bitrateBps: Int): MediaCodec {
        val encFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_OPUS,
            sampleRate,
            channelCount,
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        return createAudioEncoder(MediaFormat.MIMETYPE_AUDIO_OPUS, encFormat, "Opus encoder unavailable or rejected PCM layout")
    }

    private fun createAudioEncoder(mime: String, encFormat: MediaFormat, errorMessage: String): MediaCodec {
        runCatching {
            val primary = MediaCodec.createEncoderByType(mime)
            try {
                primary.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                primary.start()
                return primary
            } catch (e: Exception) {
                runCatching { primary.release() }
                throw e
            }
        }

        val candidates = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            .filter {
                it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) }
            }
            .sortedByDescending { isSoftwareCodecName(it.name) }

        var lastError: Exception? = null
        for (info in candidates) {
            var codec: MediaCodec? = null
            try {
                codec = MediaCodec.createByCodecName(info.name)
                codec.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                return codec
            } catch (e: Exception) {
                lastError = e
                runCatching { codec?.release() }
            }
        }

        throw ExtractionException(
            ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
            errorMessage,
            lastError,
        )
    }

    fun seekForTrimStart(extractor: MediaExtractor, trimStartMs: Long?) {
        val startMs = trimStartMs?.takeIf { it > 0L } ?: return
        runCatching {
            extractor.seekTo(startMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }
    }

    /**
     * Builds a clean MPEG-4 MediaMuxer-safe AAC MediaFormat containing only well-defined keys,
     * stripping vendor/container-specific keys that can crash OEM MPEG4Writer implementations.
     */
    fun sanitizeMuxerAacFormat(source: MediaFormat, sampleRate: Int, channelCount: Int): MediaFormat {
        return MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            channelCount,
        ).apply {
            val profile = source.getIntegerOrDefault(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC,
            )
            setInteger(MediaFormat.KEY_AAC_PROFILE, profile)
            val bitrate = source.getIntegerOrDefault(MediaFormat.KEY_BIT_RATE, 0)
            if (bitrate > 0) {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            }
            val maxInput = source.getIntegerOrDefault(MediaFormat.KEY_MAX_INPUT_SIZE, 0)
            if (maxInput > 0) {
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInput)
            }
            val lang = source.getString(MediaFormat.KEY_LANGUAGE)?.trim()
            if (!lang.isNullOrBlank()) {
                setString(MediaFormat.KEY_LANGUAGE, lang)
            }
            val csd0 = runCatching { source.getByteBuffer("csd-0") }.getOrNull()
            if (csd0 != null && csd0.remaining() > 0) {
                val copy = ByteBuffer.allocate(csd0.remaining())
                copy.put(csd0.duplicate())
                copy.flip()
                setByteBuffer("csd-0", copy)
            }
        }
    }

    private fun copyCsdBuffers(from: MediaFormat, to: MediaFormat) {
        for (key in listOf("csd-0", "csd-1", "csd-2")) {
            val buf = runCatching { from.getByteBuffer(key) }.getOrNull() ?: continue
            if (buf.remaining() > 0) {
                val copy = ByteBuffer.allocate(buf.remaining())
                copy.put(buf.duplicate())
                copy.flip()
                to.setByteBuffer(key, copy)
            }
        }
    }

    private fun isSoftwareCodecName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("c2.android.") || lower.startsWith("omx.google.")
    }

    fun unselectOtherTracks(extractor: MediaExtractor, selectedTrackIndex: Int) {
        for (i in 0 until extractor.trackCount) {
            if (i != selectedTrackIndex) {
                runCatching { extractor.unselectTrack(i) }
            }
        }
    }

    fun rejectEncryptedSample(extractor: MediaExtractor) {
        if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Audio samples are encrypted",
            )
        }
    }

    fun ensureSamePcmLayout(format: MediaFormat, sampleRate: Int, channels: Int) {
        val newRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
        val newChannels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
        if (newRate != sampleRate || newChannels != channels) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Audio layout changed mid-stream",
            )
        }
    }

    fun wrapFailure(message: String, e: Exception): ExtractionException {
        val type = if (isOutOfSpace(e)) ExtractionErrorType.INSUFFICIENT_STORAGE else ExtractionErrorType.ENCODING_FAILED
        return ExtractionException(type, message, e)
    }

    fun isOutOfSpace(error: Throwable?): Boolean {
        var current = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is ErrnoException && current.errno == OsConstants.ENOSPC) return true
            if (current.message?.contains("ENOSPC") == true) return true
            current = current.cause
            depth++
        }
        return false
    }

    class StallGuard {
        private var lastProgress = SystemClock.elapsedRealtime()

        fun progressed() {
            lastProgress = SystemClock.elapsedRealtime()
        }

        fun check() {
            if (SystemClock.elapsedRealtime() - lastProgress > STALL_LIMIT_MS) {
                throw ExtractionException(ExtractionErrorType.ENCODING_FAILED, "Codec stalled")
            }
        }
    }
}
