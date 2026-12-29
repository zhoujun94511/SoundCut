package com.soundcut.app.media

import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import com.soundcut.app.model.AudioTrackSummary
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.OutputFormat

data class SelectedAudioTrack(
    val trackIndex: Int,
    val format: MediaFormat,
    val mime: String,
    val sampleRate: Int,
    val channelCount: Int,
    val durationUs: Long,
    val language: String?,
    val canDirectRemuxToM4a: Boolean,
)

object AudioTrackSelector {
    private const val MIME_AAC = MediaFormat.MIMETYPE_AUDIO_AAC

    /**
     * Lists all audio tracks present in [extractor] for optional multi-track selection UI.
     */
    fun listAudioTracks(extractor: MediaExtractor): List<AudioTrackSummary> {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val result = mutableListOf<AudioTrackSummary>()
        for (index in 0 until extractor.trackCount) {
            val format = runCatching { extractor.getTrackFormat(index) }.getOrNull() ?: continue
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("audio/")) continue
            val encrypted = isEncrypted(format)
            val sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0)
            val channelCount = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0)
            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L).coerceAtLeast(0L)
            val language = format.getString(MediaFormat.KEY_LANGUAGE)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            val decoderName = runCatching { codecList.findDecoderForFormat(format) }.getOrNull()
                ?: findDecoderByMime(codecList, mime)
            val usable = !encrypted &&
                decoderName != null &&
                PcmAudioProcessor.isSupportedInputLayout(sampleRate, channelCount)
            result += AudioTrackSummary(
                trackIndex = index,
                mime = mime,
                sampleRate = sampleRate,
                channelCount = channelCount,
                durationMs = (durationUs + 500L) / 1000L,
                language = language,
                usable = usable,
            )
        }
        return result
    }

    /**
     * Selects the first usable audio track in source order, or [preferredTrackIndex] when
     * explicitly requested by the user and valid/usable.
     */
    fun selectAudioTrack(
        extractor: MediaExtractor,
        outputFormat: OutputFormat,
        preferredTrackIndex: Int? = null,
    ): SelectedAudioTrack {
        val trackCount = extractor.trackCount
        if (trackCount <= 0) {
            throw ExtractionException(
                ExtractionErrorType.INPUT_READ_FAILED,
                "Container has no tracks",
            )
        }

        var foundAnyAudioTrack = false
        var foundEncryptedTrack = false
        var firstSharedUsable: SelectedAudioTrack? = null
        var fallback: SelectedAudioTrack? = null
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)

        for (index in 0 until trackCount) {
            val format = runCatching { extractor.getTrackFormat(index) }.getOrNull() ?: continue
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("audio/")) continue

            foundAnyAudioTrack = true

            // Skip encrypted / DRM-protected audio tracks
            if (isEncrypted(format)) {
                foundEncryptedTrack = true
                continue
            }

            val sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0)
            val channelCount = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0)
            if (sampleRate <= 0 || channelCount <= 0) {
                continue
            }

            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, -1L)
            val language = format.getString(MediaFormat.KEY_LANGUAGE)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }

            val canDirectRemux = isCompatibleAacForDirectRemux(format, mime, sampleRate, channelCount)
            val decoderName = runCatching { codecList.findDecoderForFormat(format) }.getOrNull()
                ?: findDecoderByMime(codecList, mime)

            val candidate = SelectedAudioTrack(
                trackIndex = index,
                format = format,
                mime = mime,
                sampleRate = sampleRate,
                channelCount = channelCount,
                durationUs = durationUs,
                language = language,
                canDirectRemuxToM4a = canDirectRemux,
            )
            // Shared rule for all outputs: decodable track (1..8ch, 4..192kHz).
            val sharedUsable = decoderName != null &&
                PcmAudioProcessor.isSupportedInputLayout(sampleRate, channelCount)
            if (sharedUsable) {
                if (preferredTrackIndex != null && index == preferredTrackIndex) {
                    return candidate
                }
                if (firstSharedUsable == null) {
                    firstSharedUsable = candidate
                    if (preferredTrackIndex == null) return candidate
                }
            }
            if (fallback == null && outputFormat == OutputFormat.M4A && canDirectRemux) {
                fallback = candidate
            }
        }

        firstSharedUsable?.let { return it }
        fallback?.let { return it }

        if (!foundAnyAudioTrack) {
            throw ExtractionException(
                ExtractionErrorType.NO_AUDIO_TRACK,
                "No audio track found in video",
            )
        }

        if (foundEncryptedTrack) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Audio track is encrypted or DRM-protected",
            )
        }

        throw ExtractionException(
            ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
            "No decodable or compatible audio track found on this device",
        )
    }

    private fun isCompatibleAacForDirectRemux(
        format: MediaFormat,
        mime: String,
        sampleRate: Int,
        channelCount: Int,
    ): Boolean {
        if (!mime.equals(MIME_AAC, ignoreCase = true)) return false
        // Direct remux is reserved for mono/stereo AAC so >2ch surround AAC uses calibrated stereo downmix
        if (sampleRate !in 8000..96000 || channelCount !in 1..2) return false
        val csd0 = runCatching { format.getByteBuffer("csd-0") }.getOrNull()
        return csd0 != null && csd0.remaining() >= 2
    }

    private fun isEncrypted(format: MediaFormat): Boolean {
        val cryptoMode = format.getIntegerOrDefault("crypto-mode", 0)
        if (cryptoMode != 0) return true
        val drmInit = runCatching { format.containsKey("drm-init-data") }.getOrDefault(false)
        return drmInit
    }

    private fun findDecoderByMime(codecList: MediaCodecList, mime: String): String? {
        for (info in codecList.codecInfos) {
            if (info.isEncoder) continue
            if (info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) {
                return info.name
            }
        }
        return null
    }
}

fun MediaFormat.getIntegerOrDefault(key: String, defaultValue: Int): Int {
    return if (containsKey(key)) {
        runCatching { getInteger(key) }.getOrDefault(defaultValue)
    } else {
        defaultValue
    }
}

fun MediaFormat.getLongOrDefault(key: String, defaultValue: Long): Long {
    return if (containsKey(key)) {
        runCatching { getLong(key) }.getOrDefault(defaultValue)
    } else {
        defaultValue
    }
}
