package com.soundcut.app.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.os.Build
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.File

/**
 * High-efficiency Opus-in-OGG (.ogg) extraction pipeline (Android 10 / API 29+) powered by
 * [MediaCodecPcmDecoder]. Resamples audio to 48 kHz (native Opus clock) via [PcmAudioProcessor],
 * encodes via Android's native `audio/opus` MediaCodec, and muxes into an OGG container.
 */
object OggOpusExtractorPipeline {
    private const val TIMEOUT_US = 10_000L
    private const val OPUS_SAMPLE_RATE = 48_000

    fun encodeToOggOpus(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "OGG/Opus encoding requires Android 10 (API 29) or higher",
            )
        }

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrackIndex = -1
        var outputChannels = track.channelCount
        val encInfo = MediaCodec.BufferInfo()
        var totalEncodedFrames = 0L
        var lastWrittenPtsUs = -1L
        var writtenOpusFrames = 0

        fun drainEncoder(endOfStream: Boolean, stall: CodecSupport.StallGuard) {
            val enc = encoder ?: return
            val mx = muxer ?: return
            while (true) {
                if (isCancelled()) throw InterruptedException("Cancelled during OGG/Opus encoding")
                val outIndex = enc.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) return
                        stall.check()
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        stall.progressed()
                        if (!muxerStarted) {
                            muxerTrackIndex = mx.addTrack(enc.outputFormat)
                            mx.start()
                            muxerStarted = true
                        }
                    }
                    outIndex >= 0 -> {
                        stall.progressed()
                        val outBuf = enc.getOutputBuffer(outIndex)
                        val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && encInfo.size > 0 && outBuf != null && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            val pts = if (lastWrittenPtsUs >= 0L && encInfo.presentationTimeUs <= lastWrittenPtsUs) {
                                lastWrittenPtsUs + 1L
                            } else {
                                encInfo.presentationTimeUs.coerceAtLeast(0L)
                            }
                            lastWrittenPtsUs = pts
                            encInfo.presentationTimeUs = pts
                            mx.writeSampleData(muxerTrackIndex, outBuf, encInfo)
                            writtenOpusFrames++
                        }
                        enc.releaseOutputBuffer(outIndex, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            return
                        }
                    }
                }
            }
        }

        try {
            MediaCodecPcmDecoder.decodeToBytes(
                extractor = extractor,
                track = track,
                preset = preset,
                targetSampleRateOverride = OPUS_SAMPLE_RATE,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                isCancelled = isCancelled,
                onProgress = onProgress,
                sink = object : MediaCodecPcmDecoder.PcmByteSink {
                    override fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        outputChannels = processor.outputChannelCount
                        val bitrateBps = preset.bitrateKbpsForChannels(outputChannels) * 1000
                        encoder = CodecSupport.createOpusEncoder(OPUS_SAMPLE_RATE, outputChannels, bitrateBps)
                        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
                    }

                    override fun onPcm16LeBytes(pcmBytes: ByteArray, validByteCount: Int, stall: CodecSupport.StallGuard) {
                        val enc = encoder ?: return
                        var offset = 0
                        val bytesPerFrame = outputChannels * 2
                        while (offset < validByteCount) {
                            if (isCancelled()) throw InterruptedException("Cancelled during OGG/Opus feed")
                            stall.check()
                            val inIndex = enc.dequeueInputBuffer(TIMEOUT_US)
                            if (inIndex >= 0) {
                                stall.progressed()
                                val inBuf = enc.getInputBuffer(inIndex) ?: continue
                                inBuf.clear()
                                val chunk = minOf(inBuf.remaining(), validByteCount - offset)
                                val alignedChunk = (chunk / bytesPerFrame) * bytesPerFrame
                                if (alignedChunk <= 0) break
                                inBuf.put(pcmBytes, offset, alignedChunk)
                                val ptsUs = (totalEncodedFrames * 1_000_000L) / OPUS_SAMPLE_RATE
                                enc.queueInputBuffer(inIndex, 0, alignedChunk, ptsUs, 0)
                                totalEncodedFrames += alignedChunk / bytesPerFrame
                                offset += alignedChunk
                            }
                            drainEncoder(endOfStream = false, stall = stall)
                        }
                    }

                    override fun onDecoderEos(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        val enc = encoder ?: return
                        while (true) {
                            if (isCancelled()) throw InterruptedException("Cancelled sending OGG/Opus EOS")
                            stall.check()
                            val inIndex = enc.dequeueInputBuffer(TIMEOUT_US)
                            if (inIndex >= 0) {
                                val ptsUs = (totalEncodedFrames * 1_000_000L) / OPUS_SAMPLE_RATE
                                enc.queueInputBuffer(inIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                break
                            }
                            drainEncoder(endOfStream = false, stall = stall)
                        }
                        drainEncoder(endOfStream = true, stall = stall)
                    }
                },
            )

            if (writtenOpusFrames == 0 || !muxerStarted) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "Opus encoder produced no audio frames",
                )
            }
            muxerStarted = false
            muxer!!.stop()
            onProgress(100)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw CodecSupport.wrapFailure("Failed to encode OGG/Opus audio", e)
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxer != null) {
                if (muxerStarted) runCatching { muxer!!.stop() }
                runCatching { muxer!!.release() }
            }
        }
    }
}
