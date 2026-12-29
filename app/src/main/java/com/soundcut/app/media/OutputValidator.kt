package com.soundcut.app.media

import android.media.MediaExtractor
import android.media.MediaFormat
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.OutputFormat
import java.io.File

data class ValidatedOutputInfo(
    val durationMs: Long,
    val sizeBytes: Long,
    val sampleRate: Int,
    val channelCount: Int,
)

object OutputValidator {

    /**
     * Validates a temporary output audio file before committing it to user-visible history:
     * - File exists and is non-empty
     * - MediaExtractor can parse it
     * - Contains zero video tracks and at least one audio track matching expected codec
     */
    fun validate(
        file: File,
        expectedFormat: OutputFormat,
        isCancelled: () -> Boolean = { false },
    ): ValidatedOutputInfo {
        if (!file.exists() || file.length() <= 0L) {
            throw ExtractionException(
                ExtractionErrorType.ENCODING_FAILED,
                "Output file is missing or empty",
            )
        }

        if (expectedFormat == OutputFormat.FLAC) {
            val magic = ByteArray(4)
            val read = runCatching { file.inputStream().use { it.read(magic) } }.getOrDefault(0)
            if (read < 4 ||
                magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
                magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
            ) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "FLAC output is missing fLaC header",
                )
            }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val acceptedMimes = when (expectedFormat) {
                OutputFormat.M4A -> setOf(MediaFormat.MIMETYPE_AUDIO_AAC)
                OutputFormat.MP3 -> setOf(MediaFormat.MIMETYPE_AUDIO_MPEG)
                OutputFormat.WAV -> setOf(MediaFormat.MIMETYPE_AUDIO_RAW)
                // Android's FlacExtractor decodes .flac internally and reports audio/raw on most AOSP builds
                OutputFormat.FLAC -> setOf(MediaFormat.MIMETYPE_AUDIO_FLAC, MediaFormat.MIMETYPE_AUDIO_RAW)
                OutputFormat.OGG -> setOf(MediaFormat.MIMETYPE_AUDIO_OPUS)
            }

            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    throw ExtractionException(
                        ExtractionErrorType.ENCODING_FAILED,
                        "Output file unexpectedly contains a video track",
                    )
                }
                if (acceptedMimes.any { it.equals(mime, ignoreCase = true) } && audioFormat == null) {
                    audioFormat = fmt
                }
            }

            if (audioFormat == null || extractor.trackCount != 1) {
                throw ExtractionException(
                    ExtractionErrorType.ENCODING_FAILED,
                    "Output file does not contain expected ${expectedFormat.displayLabel} audio track",
                )
            }

            var durationUs = audioFormat.getLongOrDefault(MediaFormat.KEY_DURATION, 0L).coerceAtLeast(0L)
            if (durationUs == 0L) {
                extractor.selectTrack(0)
                var lastUs = 0L
                while (extractor.sampleTrackIndex >= 0) {
                    if (isCancelled()) throw InterruptedException("Cancelled during output validation")
                    lastUs = maxOf(lastUs, extractor.sampleTime)
                    if (!extractor.advance()) break
                }
                durationUs = lastUs
            }
            val sampleRate = audioFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0)
            val channelCount = audioFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0)

            return ValidatedOutputInfo(
                durationMs = (durationUs + 500L) / 1000L,
                sizeBytes = file.length(),
                sampleRate = sampleRate,
                channelCount = channelCount,
            )
        } catch (e: InterruptedException) {
            throw e
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw ExtractionException(
                ExtractionErrorType.ENCODING_FAILED,
                "Output validation failed for ${expectedFormat.displayLabel}",
                e,
            )
        } finally {
            runCatching { extractor.release() }
        }
    }
}
