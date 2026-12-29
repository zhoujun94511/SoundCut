package com.soundcut.app.media

import android.media.MediaExtractor
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lossless 16-bit signed PCM RIFF/WAVE (.wav) extraction pipeline powered by [MediaCodecPcmDecoder].
 * Streams bounded PCM chunks to disk and patches the 44-byte WAV header on completion.
 */
object WavExtractorPipeline {
    private const val FILE_BUFFER_SIZE = 32 * 1024
    private const val WAV_HEADER_SIZE = 44

    fun encodeToWav(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        var outputStream: BufferedOutputStream? = null
        var totalDataBytes = 0L
        var finalSampleRate = track.sampleRate
        var finalChannels = track.channelCount

        try {
            val fileOut = BufferedOutputStream(FileOutputStream(outputFile), FILE_BUFFER_SIZE)
            outputStream = fileOut
            fileOut.write(ByteArray(WAV_HEADER_SIZE))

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
                        finalSampleRate = processor.outputSampleRate
                        finalChannels = processor.outputChannelCount
                    }

                    override fun onPcm16LeBytes(pcmBytes: ByteArray, validByteCount: Int, stall: CodecSupport.StallGuard) {
                        fileOut.write(pcmBytes, 0, validByteCount)
                        totalDataBytes += validByteCount
                    }

                    override fun onDecoderEos(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        fileOut.flush()
                    }
                },
            )

            fileOut.close()
            outputStream = null

            if (totalDataBytes <= 0L) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "WAV output contains zero PCM bytes",
                )
            }

            val header = buildWavHeader(
                sampleRate = finalSampleRate,
                channelCount = finalChannels,
                dataSizeBytes = totalDataBytes,
            )
            RandomAccessFile(outputFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
            onProgress(100)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw CodecSupport.wrapFailure("Failed to extract WAV audio", e)
        } finally {
            runCatching { outputStream?.close() }
        }
    }

    internal fun buildWavHeader(
        sampleRate: Int,
        channelCount: Int,
        dataSizeBytes: Long,
    ): ByteArray {
        val bitsPerSample = 16
        val byteRate = sampleRate * channelCount * (bitsPerSample / 8)
        val blockAlign = channelCount * (bitsPerSample / 8)
        val clampedData = dataSizeBytes.coerceAtMost(0xFFFF_FFD0L).toInt()
        val riffChunkSize = clampedData + 36

        val buf = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('R'.code.toByte()).put('I'.code.toByte()).put('F'.code.toByte()).put('F'.code.toByte())
        buf.putInt(riffChunkSize)
        buf.put('W'.code.toByte()).put('A'.code.toByte()).put('V'.code.toByte()).put('E'.code.toByte())
        buf.put('f'.code.toByte()).put('m'.code.toByte()).put('t'.code.toByte()).put(' '.code.toByte())
        buf.putInt(16) // PCM fmt chunk size
        buf.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        buf.putShort(channelCount.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign.toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put('d'.code.toByte()).put('a'.code.toByte()).put('t'.code.toByte()).put('a'.code.toByte())
        buf.putInt(clampedData)
        return buf.array()
    }

    internal fun computeEffectiveDurationUs(
        trackDurationUs: Long,
        trimStartUs: Long?,
        trimEndUs: Long?,
    ): Long {
        if (trackDurationUs <= 0L && trimEndUs == null) return -1L
        val start = (trimStartUs ?: 0L).coerceAtLeast(0L)
        val end = when {
            trimEndUs != null && trackDurationUs > 0L -> minOf(trimEndUs, trackDurationUs)
            trimEndUs != null -> trimEndUs
            else -> trackDurationUs
        }
        return (end - start).coerceAtLeast(0L)
    }
}
