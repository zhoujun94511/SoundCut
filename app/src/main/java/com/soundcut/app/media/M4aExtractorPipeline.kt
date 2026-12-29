package com.soundcut.app.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.File
import java.nio.ByteBuffer

object M4aExtractorPipeline {
    private const val TIMEOUT_US = 10_000L
    private const val DEFAULT_READ_BUFFER_SIZE = 256 * 1024 // 256 KB minimum read buffer
    private const val MAX_READ_BUFFER_SIZE = 2 * 1024 * 1024 // 2 MB upper cap

    /**
     * Directly remuxes a compatible AAC audio track into an MPEG-4 (.m4a) container
     * without decoding or re-encoding. Also supports zero-reencode sample-accurate trimming
     * (`[trimStartMs, trimEndMs]`) since every AAC frame (~21.3ms) is independently decodable.
     */
    fun remuxAacToM4a(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        CodecSupport.unselectOtherTracks(extractor, track.trackIndex)
        extractor.selectTrack(track.trackIndex)
        CodecSupport.seekForTrimStart(extractor, trimStartMs)

        val trimStartUs = trimStartMs?.takeIf { it > 0L }?.times(1_000L)
        val trimEndUs = trimEndMs?.takeIf { it > 0L }?.times(1_000L)
        val targetDurationUs = WavExtractorPipeline.computeEffectiveDurationUs(track.durationUs, trimStartUs, trimEndUs)

        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxerFormat = CodecSupport.sanitizeMuxerAacFormat(
                source = track.format,
                sampleRate = track.sampleRate,
                channelCount = track.channelCount,
            )
            val muxerTrackIndex = muxer.addTrack(muxerFormat)
            muxer.start()
            muxerStarted = true

            val declaredMax = track.format.getIntegerOrDefault(
                MediaFormat.KEY_MAX_INPUT_SIZE,
                DEFAULT_READ_BUFFER_SIZE,
            )
            val readBufferCapacity = maxOf(DEFAULT_READ_BUFFER_SIZE, declaredMax)
                .coerceAtMost(MAX_READ_BUFFER_SIZE)
            val buffer = ByteBuffer.allocateDirect(readBufferCapacity)
            val bufferInfo = MediaCodec.BufferInfo()

            var firstPtsUs: Long? = null
            var lastWrittenPtsUs = -1L
            var writtenSamples = 0
            var lastPercent = -1

            while (true) {
                if (isCancelled()) throw InterruptedException("Cancelled during M4A direct remux")

                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                CodecSupport.rejectEncryptedSample(extractor)

                val sampleTimeUs = extractor.sampleTime
                if (trimStartUs != null && sampleTimeUs >= 0L && sampleTimeUs < trimStartUs) {
                    if (!extractor.advance()) break
                    continue
                }
                if (trimEndUs != null && sampleTimeUs >= trimEndUs) {
                    break
                }

                // Reject raw ADTS-framed AAC packets (0xFFFx syncword) since MP4 requires raw AAC access units;
                // throwing ENCODING_FAILED triggers clean fallback to transcodeToM4a in AudioExtractionEngine.
                if (writtenSamples == 0 && sampleSize >= 7) {
                    val b0 = buffer.get(0).toInt() and 0xFF
                    val b1 = buffer.get(1).toInt() and 0xFF
                    if (b0 == 0xFF && (b1 and 0xF6) == 0xF0) {
                        throw ExtractionException(
                            ExtractionErrorType.ENCODING_FAILED,
                            "ADTS-framed AAC stream requires transcoding for MP4 muxer",
                        )
                    }
                }

                val effectiveSampleTimeUs = if (sampleTimeUs == -1L) (lastWrittenPtsUs.coerceAtLeast(0L)) else sampleTimeUs
                if (firstPtsUs == null) {
                    firstPtsUs = effectiveSampleTimeUs
                }
                val normalizedPtsUs = (effectiveSampleTimeUs - firstPtsUs).coerceAtLeast(0L)
                val safePtsUs = if (lastWrittenPtsUs >= 0L && normalizedPtsUs <= lastWrittenPtsUs) {
                    lastWrittenPtsUs + 1L
                } else {
                    normalizedPtsUs
                }
                lastWrittenPtsUs = safePtsUs

                val extractorFlags = extractor.sampleFlags
                var muxerFlags = 0
                if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    muxerFlags = muxerFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }

                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = safePtsUs
                bufferInfo.flags = muxerFlags

                muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
                writtenSamples++

                if (targetDurationUs > 0L) {
                    val pct = ((safePtsUs * 100L) / targetDurationUs).toInt().coerceIn(0, 99)
                    if (pct != lastPercent) {
                        lastPercent = pct
                        onProgress(pct)
                    }
                } else if (lastPercent == -1) {
                    lastPercent = 0
                    onProgress(null)
                }

                if (!extractor.advance()) break
            }

            if (writtenSamples == 0) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "No AAC samples were written during direct remux",
                )
            }
            muxerStarted = false
            muxer.stop()
            onProgress(100)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw CodecSupport.wrapFailure("Failed to remux AAC track to M4A", e)
        } finally {
            if (muxer != null) {
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }
        }
    }

    /**
     * Decodes an audio track via unified [MediaCodecPcmDecoder] and encodes to AAC-LC into an .m4a file.
     */
    fun transcodeToM4a(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        rewindExtractor: Boolean = false,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrackIndex = -1
        var outputSampleRate = track.sampleRate
        var outputChannels = track.channelCount
        val encInfo = MediaCodec.BufferInfo()
        var totalEncodedFrames = 0L
        var lastWrittenPtsUs = -1L
        var writtenAacFrames = 0

        fun drainEncoder(endOfStream: Boolean, stall: CodecSupport.StallGuard) {
            val enc = encoder ?: return
            val mx = muxer ?: return
            while (true) {
                if (isCancelled()) throw InterruptedException("Cancelled during AAC encoding")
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
                            writtenAacFrames++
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
                rewindExtractor = rewindExtractor,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                isCancelled = isCancelled,
                onProgress = onProgress,
                sink = object : MediaCodecPcmDecoder.PcmByteSink {
                    override fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        outputSampleRate = processor.outputSampleRate
                        outputChannels = processor.outputChannelCount
                        PcmConverter.validateForAacTranscode(outputSampleRate, outputChannels)
                        val bitrateBps = preset.bitrateKbpsForChannels(outputChannels) * 1000
                        val encFormat = MediaFormat.createAudioFormat(
                            MediaFormat.MIMETYPE_AUDIO_AAC,
                            outputSampleRate,
                            outputChannels,
                        ).apply {
                            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                        }
                        encoder = CodecSupport.createAacEncoder(encFormat)
                        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    }

                    override fun onPcm16LeBytes(pcmBytes: ByteArray, validByteCount: Int, stall: CodecSupport.StallGuard) {
                        val enc = encoder ?: return
                        var offset = 0
                        val bytesPerFrame = outputChannels * 2
                        while (offset < validByteCount) {
                            if (isCancelled()) throw InterruptedException("Cancelled during AAC feed")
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
                                val ptsUs = (totalEncodedFrames * 1_000_000L) / outputSampleRate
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
                            if (isCancelled()) throw InterruptedException("Cancelled sending AAC EOS")
                            stall.check()
                            val inIndex = enc.dequeueInputBuffer(TIMEOUT_US)
                            if (inIndex >= 0) {
                                val ptsUs = (totalEncodedFrames * 1_000_000L) / outputSampleRate
                                enc.queueInputBuffer(inIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                break
                            }
                            drainEncoder(endOfStream = false, stall = stall)
                        }
                        drainEncoder(endOfStream = true, stall = stall)
                    }
                },
            )

            if (writtenAacFrames == 0 || !muxerStarted) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "AAC encoder produced no audio frames",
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
            throw CodecSupport.wrapFailure("Failed to transcode audio to M4A", e)
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxer != null) {
                if (muxerStarted) {
                    runCatching { muxer!!.stop() }
                }
                runCatching { muxer!!.release() }
            }
        }
    }
}
