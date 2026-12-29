package com.soundcut.app.media

import android.media.MediaCodec
import android.media.MediaExtractor
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Lossless compressed FLAC (.flac) extraction pipeline powered by [MediaCodecPcmDecoder] and
 * Android's native MediaCodec FLAC encoder (`audio/flac`).
 */
object FlacExtractorPipeline {
    private const val TIMEOUT_US = 10_000L
    private const val FILE_BUFFER_SIZE = 32 * 1024

    fun encodeToFlac(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        var encoder: MediaCodec? = null
        var outputStream: BufferedOutputStream? = null
        var outputSampleRate = track.sampleRate
        var outputChannels = track.channelCount
        val encInfo = MediaCodec.BufferInfo()
        var totalEncodedFrames = 0L
        var totalBytesWritten = 0L
        var wroteFlacMagic = false
        var wroteAudioFrame = false
        var writeCopyBuf = ByteArray(16 * 1024)

        try {
            val fileOut = BufferedOutputStream(FileOutputStream(outputFile), FILE_BUFFER_SIZE)
            outputStream = fileOut

            fun writeBytesToSink(buf: ByteArray, length: Int) {
                if (length <= 0) return
                if (!wroteFlacMagic && length >= 4 &&
                    buf[0] == 'f'.code.toByte() && buf[1] == 'L'.code.toByte() &&
                    buf[2] == 'a'.code.toByte() && buf[3] == 'C'.code.toByte()
                ) {
                    wroteFlacMagic = true
                }
                fileOut.write(buf, 0, length)
                totalBytesWritten += length
            }

            fun drainEncoder(endOfStream: Boolean, stall: CodecSupport.StallGuard) {
                val enc = encoder ?: return
                while (true) {
                    if (isCancelled()) throw InterruptedException("Cancelled during FLAC encoding")
                    val outIndex = enc.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) return
                            stall.check()
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            stall.progressed()
                            if (!wroteFlacMagic) {
                                val csd0 = runCatching { enc.outputFormat.getByteBuffer("csd-0") }.getOrNull()
                                if (csd0 != null && csd0.remaining() > 0) {
                                    val dup = csd0.duplicate()
                                    val bytes = ByteArray(dup.remaining())
                                    dup.get(bytes)
                                    writeBytesToSink(bytes, bytes.size)
                                }
                            }
                        }
                        outIndex >= 0 -> {
                            stall.progressed()
                            val outBuf = enc.getOutputBuffer(outIndex)
                            val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (encInfo.size > 0 && outBuf != null && !(isConfig && wroteFlacMagic)) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                if (writeCopyBuf.size < encInfo.size) {
                                    writeCopyBuf = ByteArray(maxOf(encInfo.size, writeCopyBuf.size * 2))
                                }
                                outBuf.get(writeCopyBuf, 0, encInfo.size)
                                writeBytesToSink(writeCopyBuf, encInfo.size)
                                if (!isConfig) {
                                    wroteAudioFrame = true
                                }
                            }
                            enc.releaseOutputBuffer(outIndex, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                return
                            }
                        }
                    }
                }
            }

            MediaCodecPcmDecoder.decodeToBytes(
                extractor = extractor,
                track = track,
                preset = preset,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                isCancelled = isCancelled,
                onProgress = onProgress,
                sink = object : MediaCodecPcmDecoder.PcmByteSink {
                    override fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        outputSampleRate = processor.outputSampleRate
                        outputChannels = processor.outputChannelCount
                        encoder = CodecSupport.createFlacEncoder(outputSampleRate, outputChannels)
                    }

                    override fun onPcm16LeBytes(pcmBytes: ByteArray, validByteCount: Int, stall: CodecSupport.StallGuard) {
                        val enc = encoder ?: return
                        var offset = 0
                        val bytesPerFrame = outputChannels * 2
                        while (offset < validByteCount) {
                            if (isCancelled()) throw InterruptedException("Cancelled during FLAC feed")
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
                            if (isCancelled()) throw InterruptedException("Cancelled sending FLAC EOS")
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

            fileOut.flush()
            fileOut.close()
            outputStream = null

            if (!wroteFlacMagic || !wroteAudioFrame || totalEncodedFrames <= 0L || totalBytesWritten <= 42L) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "FLAC encoder produced no audio frames",
                )
            }
            patchStreamInfoTotalSamples(outputFile, totalEncodedFrames)
            onProgress(100)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw CodecSupport.wrapFailure("Failed to encode FLAC audio", e)
        } finally {
            runCatching { outputStream?.close() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
        }
    }

    /**
     * Backfills the 36-bit total-samples field in the FLAC STREAMINFO metadata block (bytes 21..25)
     * so players and MediaExtractor report exact duration without scanning the full stream.
     */
    internal fun patchStreamInfoTotalSamples(file: File, totalSamples: Long) {
        if (totalSamples <= 0L || !file.exists() || file.length() < 42L) return
        val clampedSamples = totalSamples.coerceAtMost(0xFFFFFFFFFL)
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val header = ByteArray(8)
                raf.seek(0L)
                if (raf.read(header) < 8) return
                if (header[0] != 'f'.code.toByte() || header[1] != 'L'.code.toByte() ||
                    header[2] != 'a'.code.toByte() || header[3] != 'C'.code.toByte()
                ) {
                    return
                }
                val blockType = header[4].toInt() and 0x7F
                val blockLen = ((header[5].toInt() and 0xFF) shl 16) or
                    ((header[6].toInt() and 0xFF) shl 8) or
                    (header[7].toInt() and 0xFF)
                if (blockType != 0 || blockLen != 34) return

                raf.seek(21L)
                val b21 = raf.read()
                if (b21 < 0) return
                val patched = ByteArray(5)
                patched[0] = ((b21 and 0xF0) or ((clampedSamples ushr 32).toInt() and 0x0F)).toByte()
                patched[1] = ((clampedSamples ushr 24) and 0xFFL).toByte()
                patched[2] = ((clampedSamples ushr 16) and 0xFFL).toByte()
                patched[3] = ((clampedSamples ushr 8) and 0xFFL).toByte()
                patched[4] = (clampedSamples and 0xFFL).toByte()
                raf.seek(21L)
                raf.write(patched)
            }
        }
    }
}
