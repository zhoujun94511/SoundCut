package com.soundcut.app.model

enum class ExtractionStage {
    PREPARING,
    COPYING_INPUT,
    REMUXING_M4A,
    TRANSCODING_M4A,
    ENCODING_MP3,
    ENCODING_WAV,
    ENCODING_FLAC,
    ENCODING_OGG,
    VALIDATING,
}

enum class ExtractionErrorType(val retryable: Boolean) {
    NO_AUDIO_TRACK(retryable = false),
    UNSUPPORTED_AUDIO_FORMAT(retryable = false),
    INPUT_READ_FAILED(retryable = true),
    PERMISSION_EXPIRED(retryable = false),
    INSUFFICIENT_STORAGE(retryable = true),
    ENCODING_FAILED(retryable = true),
    SAVE_FAILED(retryable = true),
    INTERRUPTED(retryable = false),
    UNKNOWN(retryable = true),
}

class ExtractionException(
    val errorType: ExtractionErrorType,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

data class AudioTrackSummary(
    val trackIndex: Int,
    val mime: String,
    val sampleRate: Int,
    val channelCount: Int,
    val durationMs: Long,
    val language: String?,
    val usable: Boolean,
)

data class MediaInspectionResult(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val tracks: List<AudioTrackSummary>,
    val waveformPeaks: List<Float> = emptyList(),
)

/**
 * Immutable snapshot captured when an extraction task starts.
 * Changing user settings while this task runs never mutates this spec.
 */
data class TaskSpec(
    val taskId: String,
    val inputUriString: String,
    val sourceDisplayName: String,
    val outputFormat: OutputFormat,
    val preset: EncodingPreset = outputFormat.defaultPreset(),
    val preferredTrackIndex: Int? = null,
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
) {
    val hasTrim: Boolean
        get() = (trimStartMs != null && trimStartMs > 0L) || (trimEndMs != null && trimEndMs > 0L)
}

sealed interface ExtractionUiState {
    data object Idle : ExtractionUiState

    data class Running(
        val spec: TaskSpec,
        val stage: ExtractionStage,
        /** Null when total duration/size cannot be accurately estimated. */
        val progressPercent: Int?,
        val isCancelling: Boolean = false,
        val queueIndex: Int = 1,
        val queueTotal: Int = 1,
    ) : ExtractionUiState

    data class Success(
        val record: AudioRecord,
        val batchCompletedCount: Int = 1,
        val batchFailedCount: Int = 0,
        val batchRecords: List<AudioRecord> = listOf(record),
    ) : ExtractionUiState

    data class Failure(
        val spec: TaskSpec,
        val errorType: ExtractionErrorType,
        val detailMessage: String? = null,
    ) : ExtractionUiState

    data class Cancelled(
        val spec: TaskSpec,
    ) : ExtractionUiState
}
