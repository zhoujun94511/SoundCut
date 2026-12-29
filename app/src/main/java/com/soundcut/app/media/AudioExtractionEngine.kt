package com.soundcut.app.media

import android.content.Context
import androidx.core.net.toUri
import android.os.SystemClock
import com.soundcut.app.data.AppLogger
import com.soundcut.app.data.FileNaming
import com.soundcut.app.data.StorageManager
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.MediaInspectionResult
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ProcessingPath
import com.soundcut.app.model.TaskSpec
import java.io.File
import java.util.UUID

interface AudioExtractor {
    fun extract(
        spec: TaskSpec,
        isCancelled: () -> Boolean,
        onStageProgress: (stage: ExtractionStage, progressPercent: Int?) -> Unit,
    ): AudioRecord
}

class AndroidAudioExtractionEngine(
    private val context: Context,
    private val storageManager: StorageManager,
) : AudioExtractor {

    /**
     * Inspects a video URI to discover available audio tracks and total duration for the
     * optional Trim & Track-Selection sheet.
     */
    fun inspectMedia(uriString: String): MediaInspectionResult {
        val uri = uriString.toUri()
        val metadata = MediaInputHelper.queryMetadata(context.contentResolver, uri)
        val prepared = MediaInputHelper.openMediaInput(
            contentResolver = context.contentResolver,
            uri = uri,
            metadata = metadata,
            storageManager = storageManager,
            isCancelled = { false },
            onCopyProgress = {},
        )
        return prepared.use { input ->
            val tracks = AudioTrackSelector.listAudioTracks(input.extractor)
            val maxDurationMs = tracks.maxOfOrNull { it.durationMs } ?: 0L
            val primaryUsable = tracks.firstOrNull { it.usable } ?: tracks.firstOrNull()
            val peaks = if (primaryUsable != null && maxDurationMs > 0L) {
                WaveformExtractor.sampleEnvelope(
                    extractor = input.extractor,
                    trackIndex = primaryUsable.trackIndex,
                    durationMs = primaryUsable.durationMs.takeIf { it > 0L } ?: maxDurationMs,
                )
            } else {
                emptyList()
            }
            MediaInspectionResult(
                uriString = uriString,
                displayName = metadata.displayName,
                durationMs = maxDurationMs,
                tracks = tracks,
                waveformPeaks = peaks,
            )
        }
    }

    override fun extract(
        spec: TaskSpec,
        isCancelled: () -> Boolean,
        onStageProgress: (stage: ExtractionStage, progressPercent: Int?) -> Unit,
    ): AudioRecord {
        val startMs = SystemClock.elapsedRealtime()
        val uri = spec.inputUriString.toUri()
        val contentResolver = context.contentResolver

        onStageProgress(ExtractionStage.PREPARING, null)
        val metadata = MediaInputHelper.queryMetadata(contentResolver, uri)

        var tempOutputFile: File? = null
        var committed = false

        try {
            val preparedInput = MediaInputHelper.openMediaInput(
                contentResolver = contentResolver,
                uri = uri,
                metadata = metadata,
                storageManager = storageManager,
                isCancelled = isCancelled,
                onCopyProgress = { pct ->
                    onStageProgress(ExtractionStage.COPYING_INPUT, pct)
                },
            )

            preparedInput.use { input ->
                if (isCancelled()) throw InterruptedException("Cancelled after opening media")

                val track = AudioTrackSelector.selectAudioTrack(
                    extractor = input.extractor,
                    outputFormat = spec.outputFormat,
                    preferredTrackIndex = spec.preferredTrackIndex,
                )

                // Rough upper-bound output size estimate for free-space check
                val estimatedOutputBytes = estimateOutputBytes(track, spec)
                if (!storageManager.hasEnoughSpace(estimatedOutputBytes)) {
                    throw ExtractionException(
                        ExtractionErrorType.INSUFFICIENT_STORAGE,
                        "Insufficient available storage space for output audio",
                    )
                }

                tempOutputFile = storageManager.createTempFile(
                    prefix = "out_${spec.outputFormat.extension}",
                    suffix = ".${spec.outputFormat.extension}.tmp",
                )

                var processingPath: ProcessingPath
                when (spec.outputFormat) {
                    OutputFormat.M4A -> {
                        if (spec.preset.preferDirectRemux && track.canDirectRemuxToM4a) {
                            processingPath = ProcessingPath.M4A_DIRECT_REMUX
                            onStageProgress(ExtractionStage.REMUXING_M4A, if (track.durationUs > 0L) 0 else null)
                            try {
                                M4aExtractorPipeline.remuxAacToM4a(
                                    extractor = input.extractor,
                                    track = track,
                                    outputFile = tempOutputFile!!,
                                    isCancelled = isCancelled,
                                    onProgress = { pct ->
                                        onStageProgress(ExtractionStage.REMUXING_M4A, pct)
                                    },
                                    trimStartMs = spec.trimStartMs,
                                    trimEndMs = spec.trimEndMs,
                                )
                            } catch (remuxErr: ExtractionException) {
                                val canFallbackToTranscode = !isCancelled() &&
                                    remuxErr.errorType == ExtractionErrorType.ENCODING_FAILED &&
                                    PcmAudioProcessor.isSupportedInputLayout(track.sampleRate, track.channelCount)
                                if (!canFallbackToTranscode) throw remuxErr
                                AppLogger.warn(
                                    event = "m4a_remux_fallback_to_transcode",
                                    details = "rate=${track.sampleRate} ch=${track.channelCount}",
                                )
                                storageManager.deleteTempFileQuietly(tempOutputFile)
                                tempOutputFile = storageManager.createTempFile(
                                    prefix = "out_${spec.outputFormat.extension}",
                                    suffix = ".${spec.outputFormat.extension}.tmp",
                                )
                                processingPath = ProcessingPath.M4A_AAC_TRANSCODE
                                onStageProgress(ExtractionStage.TRANSCODING_M4A, if (track.durationUs > 0L) 0 else null)
                                M4aExtractorPipeline.transcodeToM4a(
                                    extractor = input.extractor,
                                    track = track,
                                    preset = spec.preset,
                                    outputFile = tempOutputFile!!,
                                    isCancelled = isCancelled,
                                    onProgress = { pct ->
                                        onStageProgress(ExtractionStage.TRANSCODING_M4A, pct)
                                    },
                                    rewindExtractor = true,
                                    trimStartMs = spec.trimStartMs,
                                    trimEndMs = spec.trimEndMs,
                                )
                            }
                        } else {
                            processingPath = ProcessingPath.M4A_AAC_TRANSCODE
                            onStageProgress(ExtractionStage.TRANSCODING_M4A, if (track.durationUs > 0L) 0 else null)
                            M4aExtractorPipeline.transcodeToM4a(
                                extractor = input.extractor,
                                track = track,
                                preset = spec.preset,
                                outputFile = tempOutputFile!!,
                                isCancelled = isCancelled,
                                onProgress = { pct ->
                                    onStageProgress(ExtractionStage.TRANSCODING_M4A, pct)
                                },
                                trimStartMs = spec.trimStartMs,
                                trimEndMs = spec.trimEndMs,
                            )
                        }
                    }

                    OutputFormat.MP3 -> {
                        processingPath = ProcessingPath.MP3_LAME_ENCODE
                        onStageProgress(ExtractionStage.ENCODING_MP3, if (track.durationUs > 0L) 0 else null)
                        Mp3ExtractorPipeline.encodeToMp3(
                            extractor = input.extractor,
                            track = track,
                            preset = spec.preset,
                            outputFile = tempOutputFile!!,
                            isCancelled = isCancelled,
                            onProgress = { pct ->
                                onStageProgress(ExtractionStage.ENCODING_MP3, pct)
                            },
                            trimStartMs = spec.trimStartMs,
                            trimEndMs = spec.trimEndMs,
                        )
                    }

                    OutputFormat.WAV -> {
                        processingPath = ProcessingPath.WAV_PCM_WRITE
                        onStageProgress(ExtractionStage.ENCODING_WAV, if (track.durationUs > 0L) 0 else null)
                        WavExtractorPipeline.encodeToWav(
                            extractor = input.extractor,
                            track = track,
                            preset = spec.preset,
                            outputFile = tempOutputFile!!,
                            isCancelled = isCancelled,
                            onProgress = { pct ->
                                onStageProgress(ExtractionStage.ENCODING_WAV, pct)
                            },
                            trimStartMs = spec.trimStartMs,
                            trimEndMs = spec.trimEndMs,
                        )
                    }

                    OutputFormat.FLAC -> {
                        processingPath = ProcessingPath.FLAC_ENCODE
                        onStageProgress(ExtractionStage.ENCODING_FLAC, if (track.durationUs > 0L) 0 else null)
                        FlacExtractorPipeline.encodeToFlac(
                            extractor = input.extractor,
                            track = track,
                            preset = spec.preset,
                            outputFile = tempOutputFile!!,
                            isCancelled = isCancelled,
                            onProgress = { pct ->
                                onStageProgress(ExtractionStage.ENCODING_FLAC, pct)
                            },
                            trimStartMs = spec.trimStartMs,
                            trimEndMs = spec.trimEndMs,
                        )
                    }

                    OutputFormat.OGG -> {
                        processingPath = ProcessingPath.OGG_OPUS_ENCODE
                        onStageProgress(ExtractionStage.ENCODING_OGG, if (track.durationUs > 0L) 0 else null)
                        OggOpusExtractorPipeline.encodeToOggOpus(
                            extractor = input.extractor,
                            track = track,
                            preset = spec.preset,
                            outputFile = tempOutputFile!!,
                            isCancelled = isCancelled,
                            onProgress = { pct ->
                                onStageProgress(ExtractionStage.ENCODING_OGG, pct)
                            },
                            trimStartMs = spec.trimStartMs,
                            trimEndMs = spec.trimEndMs,
                        )
                    }
                }

                if (isCancelled()) throw InterruptedException("Cancelled before validation")

                onStageProgress(ExtractionStage.VALIDATING, null)
                val validated = OutputValidator.validate(tempOutputFile!!, spec.outputFormat, isCancelled)

                if (isCancelled()) throw InterruptedException("Cancelled before commit")

                val internalFileName = storageManager.newInternalFileName(spec.outputFormat)
                val committedFile = try {
                    storageManager.commitTempFile(tempOutputFile!!, internalFileName)
                } catch (e: java.io.IOException) {
                    val type = if (CodecSupport.isOutOfSpace(e)) {
                        ExtractionErrorType.INSUFFICIENT_STORAGE
                    } else {
                        ExtractionErrorType.SAVE_FAILED
                    }
                    throw ExtractionException(type, "Failed to commit output", e)
                }
                committed = true

                val displaySourceName = spec.sourceDisplayName.takeIf { it.isNotBlank() } ?: metadata.displayName
                val displayOutputName = FileNaming.buildOutputDisplayName(displaySourceName, spec.outputFormat)
                val elapsedMs = SystemClock.elapsedRealtime() - startMs

                AppLogger.info(
                    event = "extraction_success",
                    details = "format=${spec.outputFormat.storageKey} path=${processingPath.key} " +
                        "elapsedMs=$elapsedMs durationMs=${validated.durationMs} bytes=${committedFile.length()}",
                )

                return AudioRecord(
                    id = UUID.randomUUID().toString(),
                    internalFileName = internalFileName,
                    displayFileName = displayOutputName,
                    format = spec.outputFormat,
                    durationMs = validated.durationMs,
                    sizeBytes = committedFile.length(),
                    createdAtMs = System.currentTimeMillis(),
                    isSaved = false,
                    trackIndex = track.trackIndex,
                    trackLanguage = track.language,
                    sampleRate = validated.sampleRate.takeIf { it > 0 } ?: track.sampleRate,
                    channelCount = validated.channelCount.takeIf { it > 0 } ?: track.channelCount,
                    processingPath = processingPath,
                )
            }
        } catch (e: InterruptedException) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            AppLogger.info(
                event = "extraction_cancelled",
                details = "format=${spec.outputFormat.storageKey} elapsedMs=$elapsedMs",
            )
            throw e
        } catch (e: ExtractionException) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            AppLogger.warn(
                event = "extraction_failed",
                details = "format=${spec.outputFormat.storageKey} error=${e.errorType.name} " +
                    "reason=${e.message} cause=${e.cause?.javaClass?.simpleName} elapsedMs=$elapsedMs",
            )
            throw e
        } catch (e: Throwable) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            AppLogger.error(
                event = "extraction_unexpected_error",
                details = "format=${spec.outputFormat.storageKey} elapsedMs=$elapsedMs",
                throwable = e,
            )
            throw ExtractionException(
                if (CodecSupport.isOutOfSpace(e)) ExtractionErrorType.INSUFFICIENT_STORAGE else ExtractionErrorType.UNKNOWN,
                "Unexpected error during audio extraction",
                e,
            )
        } finally {
            if (!committed) {
                storageManager.deleteTempFileQuietly(tempOutputFile)
            }
        }
    }

    private fun estimateOutputBytes(track: SelectedAudioTrack, spec: TaskSpec): Long {
        val trimStartUs = spec.trimStartMs?.takeIf { it > 0L }?.times(1_000L)
        val trimEndUs = spec.trimEndMs?.takeIf { it > 0L }?.times(1_000L)
        val effectiveDurationUs = WavExtractorPipeline.computeEffectiveDurationUs(
            track.durationUs,
            trimStartUs,
            trimEndUs,
        )
        if (effectiveDurationUs <= 0L) return 4L * 1024L * 1024L
        val durationSec = effectiveDurationUs / 1_000_000.0
        val outChannels = if (spec.preset.channelMode == ChannelModePreference.MONO) {
            1
        } else {
            PcmAudioProcessor.targetChannelCountOrNull(track.channelCount) ?: track.channelCount
        }
        val kbps = spec.preset.bitrateKbpsForChannels(outChannels)
        return ((durationSec * kbps * 1000.0) / 8.0 * 1.25).toLong().coerceAtLeast(256 * 1024L)
    }
}
