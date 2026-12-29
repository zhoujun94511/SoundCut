package com.soundcut.app.media

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException

/**
 * Unified, zero-steady-state-allocation `MediaExtractor` + `MediaCodec` PCM16 decoding engine
 * shared by all 5 transcoding/encoding pipelines (M4A-transcode, MP3, WAV, FLAC, OGG/Opus).
 *
 * Centralizes:
 * - Track selection, optional extractor rewind, and keyframe-aligned trim seek
 * - StallGuard deadlock protection and encrypted-sample rejection
 * - Dynamic `INFO_OUTPUT_FORMAT_CHANGED` validation
 * - Sample-window trim filtering (`[trimStartUs, trimEndUs]`)
 * - Reusable PCM16 conversion and `PcmAudioProcessor` DSP (BS.775 downmix, resampling, mono, boost/normalize, fade)
 */
internal object MediaCodecPcmDecoder {
    private const val TIMEOUT_US = 10_000L

    interface PcmByteSink {
        fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard)
        fun onPcm16LeBytes(pcmBytes: ByteArray, validByteCount: Int, stall: CodecSupport.StallGuard)
        fun onDecoderEos(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard)
    }

    interface PcmShortSink {
        fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard)
        fun onPcm16Shorts(pcmShorts: ShortArray, validSampleCount: Int, stall: CodecSupport.StallGuard)
        fun onDecoderEos(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard)
    }

    fun decodeToBytes(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        targetSampleRateOverride: Int? = null,
        rewindExtractor: Boolean = false,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        sink: PcmByteSink,
    ) {
        runDecodeLoop(
            extractor = extractor,
            track = track,
            preset = preset,
            targetSampleRateOverride = targetSampleRateOverride,
            rewindExtractor = rewindExtractor,
            trimStartMs = trimStartMs,
            trimEndMs = trimEndMs,
            isCancelled = isCancelled,
            onProgress = onProgress,
            onConfigured = sink::onConfigured,
            emitBytes = true,
            onBytes = sink::onPcm16LeBytes,
            onShorts = { _, _, _ -> },
            onEos = sink::onDecoderEos,
        )
    }

    fun decodeToShorts(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        targetSampleRateOverride: Int? = null,
        rewindExtractor: Boolean = false,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        sink: PcmShortSink,
    ) {
        runDecodeLoop(
            extractor = extractor,
            track = track,
            preset = preset,
            targetSampleRateOverride = targetSampleRateOverride,
            rewindExtractor = rewindExtractor,
            trimStartMs = trimStartMs,
            trimEndMs = trimEndMs,
            isCancelled = isCancelled,
            onProgress = onProgress,
            onConfigured = sink::onConfigured,
            emitBytes = false,
            onBytes = { _, _, _ -> },
            onShorts = sink::onPcm16Shorts,
            onEos = sink::onDecoderEos,
        )
    }

    private fun runDecodeLoop(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        targetSampleRateOverride: Int?,
        rewindExtractor: Boolean,
        trimStartMs: Long?,
        trimEndMs: Long?,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        onConfigured: (PcmAudioProcessor, CodecSupport.StallGuard) -> Unit,
        emitBytes: Boolean,
        onBytes: (ByteArray, Int, CodecSupport.StallGuard) -> Unit,
        onShorts: (ShortArray, Int, CodecSupport.StallGuard) -> Unit,
        onEos: (PcmAudioProcessor, CodecSupport.StallGuard) -> Unit,
    ) {
        CodecSupport.unselectOtherTracks(extractor, track.trackIndex)
        extractor.selectTrack(track.trackIndex)
        if (rewindExtractor) {
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }
        CodecSupport.seekForTrimStart(extractor, trimStartMs)

        val trimStartUs = trimStartMs?.takeIf { it > 0L }?.times(1_000L)
        val trimEndUs = trimEndMs?.takeIf { it > 0L }?.times(1_000L)
        val targetDurationUs = WavExtractorPipeline.computeEffectiveDurationUs(track.durationUs, trimStartUs, trimEndUs)

        var decoder: MediaCodec? = null
        try {
            decoder = CodecSupport.createDecoder(track)
            val stall = CodecSupport.StallGuard()

            var currentSampleRate = track.sampleRate
            var currentChannels = track.channelCount
            var currentPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var audioProcessor: PcmAudioProcessor? = null

            fun readDecoderFormat() {
                val outFmt = decoder.outputFormat
                if (audioProcessor != null) {
                    CodecSupport.ensureSamePcmLayout(outFmt, currentSampleRate, currentChannels)
                }
                currentSampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, currentSampleRate)
                currentChannels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, currentChannels)
                currentPcmEncoding = outFmt.getIntegerOrDefault(
                    MediaFormat.KEY_PCM_ENCODING,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
            }

            fun ensureConfigured(): PcmAudioProcessor {
                audioProcessor?.let { return it }
                val proc = PcmAudioProcessor(
                    inputSampleRate = currentSampleRate,
                    inputChannelCount = currentChannels,
                    sourceMime = track.mime,
                    targetSampleRateOverride = targetSampleRateOverride,
                    forceMono = preset.channelMode == ChannelModePreference.MONO,
                    volumeMode = preset.volumeBoost,
                    fadeDurationMs = preset.fadeMode.durationMs,
                    expectedTotalDurationUs = targetDurationUs.coerceAtLeast(0L),
                )
                audioProcessor = proc
                onConfigured(proc, stall)
                return proc
            }

            val decInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var totalEmittedFrames = 0L
            var lastPercent = -1
            var reusablePcmBytes = ByteArray(16 * 1024)
            var reusablePcmShorts = ShortArray(8192)

            while (!decoderDone) {
                if (isCancelled()) throw InterruptedException("Cancelled during audio decoding")
                stall.check()

                if (!extractorDone) {
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        stall.progressed()
                        val inBuf = decoder.getInputBuffer(inIndex)!!
                        inBuf.clear()
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val rawPtsUs = extractor.sampleTime
                        if (sampleSize < 0 || (trimEndUs != null && rawPtsUs > trimEndUs + 250_000L)) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            CodecSupport.rejectEncryptedSample(extractor)
                            decoder.queueInputBuffer(inIndex, 0, sampleSize, rawPtsUs.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        stall.progressed()
                        readDecoderFormat()
                    }
                    outIndex >= 0 -> {
                        stall.progressed()
                        val outBuf = decoder.getOutputBuffer(outIndex)
                        if (decInfo.size > 0 && outBuf != null) {
                            if (audioProcessor == null) {
                                readDecoderFormat()
                            }
                            val proc = ensureConfigured()
                            val ptsUs = decInfo.presentationTimeUs
                            val bytesPerInFrame = maxOf(1, currentChannels) * PcmConverter.bytesPerSampleFor(currentPcmEncoding)
                            val chunkDurUs = ((decInfo.size / bytesPerInFrame) * 1_000_000L) / maxOf(1, currentSampleRate)
                            val beforeStart = trimStartUs != null && (ptsUs + chunkDurUs) <= trimStartUs
                            val afterEnd = trimEndUs != null && ptsUs >= trimEndUs

                            if (!beforeStart && !afterEnd) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                if (emitBytes) {
                                    if (proc.isPassthrough && currentPcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                                        val (bytesBuf, validBytes, shortsBuf) = PcmConverter.toPcm16LittleEndianBytesReusable(
                                            buffer = outBuf,
                                            byteCount = decInfo.size,
                                            pcmEncoding = currentPcmEncoding,
                                            channelCount = currentChannels,
                                            reusableBytes = reusablePcmBytes,
                                            reusableShorts = reusablePcmShorts,
                                        )
                                        reusablePcmBytes = bytesBuf
                                        reusablePcmShorts = shortsBuf
                                        if (validBytes > 0) {
                                            onBytes(bytesBuf, validBytes, stall)
                                            totalEmittedFrames += validBytes / (proc.outputChannelCount * 2)
                                        }
                                    } else {
                                        val (rawShorts, rawSamples) = PcmConverter.toPcm16ShortsReusable(
                                            buffer = outBuf,
                                            byteCount = decInfo.size,
                                            pcmEncoding = currentPcmEncoding,
                                            channelCount = currentChannels,
                                            reusableOut = reusablePcmShorts,
                                        )
                                        reusablePcmShorts = rawShorts
                                        val (procShorts, procSamples) = proc.processInterleavedPcm16(rawShorts, rawSamples)
                                        val (bytesBuf, validBytes) = proc.shortsToLittleEndianBytesReusable(procShorts, procSamples)
                                        if (validBytes > 0) {
                                            onBytes(bytesBuf, validBytes, stall)
                                            totalEmittedFrames += procSamples / proc.outputChannelCount
                                        }
                                    }
                                } else {
                                    val (rawShorts, rawSamples) = PcmConverter.toPcm16ShortsReusable(
                                        buffer = outBuf,
                                        byteCount = decInfo.size,
                                        pcmEncoding = currentPcmEncoding,
                                        channelCount = currentChannels,
                                        reusableOut = reusablePcmShorts,
                                    )
                                    reusablePcmShorts = rawShorts
                                    val (procShorts, procSamples) = proc.processInterleavedPcm16(rawShorts, rawSamples)
                                    if (procSamples > 0) {
                                        onShorts(procShorts, procSamples, stall)
                                        totalEmittedFrames += procSamples / proc.outputChannelCount
                                    }
                                }

                                if (targetDurationUs > 0L) {
                                    val emittedUs = (totalEmittedFrames * 1_000_000L) / proc.outputSampleRate
                                    val pct = ((emittedUs * 100L) / targetDurationUs).toInt().coerceIn(0, 99)
                                    if (pct != lastPercent) {
                                        lastPercent = pct
                                        onProgress(pct)
                                    }
                                } else if (lastPercent == -1) {
                                    lastPercent = 0
                                    onProgress(null)
                                }
                            }
                            if (afterEnd) {
                                decoderDone = true
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }
            }

            if (isCancelled()) throw InterruptedException("Cancelled after audio decoding")
            val proc = audioProcessor ?: throw ExtractionException(
                ExtractionErrorType.ENCODING_FAILED,
                "Decoder produced no audio frames",
            )
            onEos(proc, stall)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
        }
    }
}
