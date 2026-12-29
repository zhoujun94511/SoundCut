package com.soundcut.app.media

import android.media.MediaExtractor
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

object Mp3ExtractorPipeline {
    private const val FILE_BUFFER_SIZE = 32 * 1024

    /**
     * Decodes [track] via unified [MediaCodecPcmDecoder], encodes to genuine CBR MP3 via
     * pure-Java [Jump3rMp3Encoder] (zero NDK bloat), and flushes remaining frames on EOS.
     */
    fun encodeToMp3(
        extractor: MediaExtractor,
        track: SelectedAudioTrack,
        preset: EncodingPreset,
        outputFile: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int?) -> Unit,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
    ) {
        var mp3Encoder: Jump3rMp3Encoder? = null
        var outputStream: BufferedOutputStream? = null
        var totalMp3BytesWritten = 0L

        try {
            val fileOut = BufferedOutputStream(FileOutputStream(outputFile), FILE_BUFFER_SIZE)
            outputStream = fileOut

            MediaCodecPcmDecoder.decodeToShorts(
                extractor = extractor,
                track = track,
                preset = preset,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                isCancelled = isCancelled,
                onProgress = onProgress,
                sink = object : MediaCodecPcmDecoder.PcmShortSink {
                    override fun onConfigured(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        PcmConverter.validateForMp3(processor.outputSampleRate, processor.outputChannelCount)
                        val bitrateKbps = preset.bitrateKbpsForChannels(processor.outputChannelCount)
                        mp3Encoder = Jump3rMp3Encoder(
                            sampleRate = processor.outputSampleRate,
                            channelCount = processor.outputChannelCount,
                            bitrateKbps = bitrateKbps,
                        )
                    }

                    override fun onPcm16Shorts(pcmShorts: ShortArray, validSampleCount: Int, stall: CodecSupport.StallGuard) {
                        val enc = mp3Encoder ?: return
                        totalMp3BytesWritten += enc.encodeInterleavedPcm16(pcmShorts, fileOut, validSampleCount)
                    }

                    override fun onDecoderEos(processor: PcmAudioProcessor, stall: CodecSupport.StallGuard) {
                        val enc = mp3Encoder ?: return
                        totalMp3BytesWritten += enc.flush(fileOut)
                    }
                },
            )

            fileOut.close()
            outputStream = null

            if (totalMp3BytesWritten <= 0L) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "MP3 encoder produced no output bytes",
                )
            }
            onProgress(100)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw CodecSupport.wrapFailure("Failed to encode audio to MP3", e)
        } finally {
            runCatching { mp3Encoder?.close() }
            runCatching { outputStream?.close() }
        }
    }
}
