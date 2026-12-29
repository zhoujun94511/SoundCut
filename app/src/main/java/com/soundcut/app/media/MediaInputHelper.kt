package com.soundcut.app.media

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.media.MediaExtractor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.soundcut.app.data.StorageManager
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class InputVideoMetadata(
    val displayName: String,
    val sizeBytes: Long?,
)

class PreparedMediaInput(
    val extractor: MediaExtractor,
    private val afd: AssetFileDescriptor?,
    private val copiedTempFile: File?,
    private val storageManager: StorageManager,
) : Closeable {
    override fun close() {
        runCatching { extractor.release() }
        runCatching { afd?.close() }
        storageManager.deleteTempFileQuietly(copiedTempFile)
    }
}

object MediaInputHelper {
    private const val COPY_BUFFER_SIZE = 64 * 1024 // 64 KB bounded buffer
    private const val SPACE_CHECK_INTERVAL = 8L * 1024L * 1024L

    private fun isSeekable(pfd: ParcelFileDescriptor): Boolean = try {
        Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
        true
    } catch (_: ErrnoException) {
        false
    }

    fun queryMetadata(contentResolver: ContentResolver, uri: Uri): InputVideoMetadata {
        var displayName: String? = null
        var sizeBytes: Long? = null
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        val s = cursor.getLong(sizeIdx)
                        if (s > 0L) sizeBytes = s
                    }
                }
            }
        }
        val fallbackName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment
                ?.takeIf { uri.scheme == ContentResolver.SCHEME_FILE }
                ?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() }
            ?: ""
        return InputVideoMetadata(displayName = fallbackName, sizeBytes = sizeBytes)
    }

    /**
     * Opens [uri] with [MediaExtractor]. Prefers direct seekable [ParcelFileDescriptor].
     * If the provider stream is non-seekable or [MediaExtractor.setDataSource] fails on the FD,
     * falls back to cancellable bounded-buffer copy to an app-private temp file.
     */
    fun openMediaInput(
        contentResolver: ContentResolver,
        uri: Uri,
        metadata: InputVideoMetadata,
        storageManager: StorageManager,
        isCancelled: () -> Boolean,
        onCopyProgress: (percent: Int?) -> Unit,
    ): PreparedMediaInput {
        if (isCancelled()) throw InterruptedException("Cancelled")

        // 1. Try direct ParcelFileDescriptor first (zero copy for local & seekable providers)
        var afd: AssetFileDescriptor? = null
        try {
            afd = contentResolver.openAssetFileDescriptor(uri, "r")
        } catch (e: SecurityException) {
            throw ExtractionException(
                ExtractionErrorType.PERMISSION_EXPIRED,
                "URI access permission denied or expired",
                e,
            )
        } catch (e: Exception) {
            // Will try openInputStream fallback below
            afd = null
        }

        if (afd != null) {
            val pfd = afd.parcelFileDescriptor
            val seekable = isSeekable(pfd)
            val extractor = MediaExtractor()
            try {
                if (!seekable) throw IOException("Non-seekable input")
                if (afd.startOffset == 0L && afd.declaredLength < 0L) {
                    // Use 1-arg overload when startOffset == 0 and length is unknown so virtual/FUSE
                    // descriptors whose statSize is -1 still open directly without a stream copy.
                    extractor.setDataSource(pfd.fileDescriptor)
                } else {
                    val length = if (afd.declaredLength >= 0L) {
                        afd.declaredLength
                    } else {
                        (pfd.statSize - afd.startOffset).takeIf { it > 0L } ?: Long.MAX_VALUE
                    }
                    extractor.setDataSource(pfd.fileDescriptor, afd.startOffset, length)
                }
                if (extractor.trackCount > 0) {
                    return PreparedMediaInput(
                        extractor = extractor,
                        afd = afd,
                        copiedTempFile = null,
                        storageManager = storageManager,
                    )
                }
                extractor.release()
                runCatching { afd.close() }
                throw ExtractionException(
                    ExtractionErrorType.INPUT_READ_FAILED,
                    "Media container has no readable tracks",
                )
            } catch (e: ExtractionException) {
                throw e
            } catch (e: Exception) {
                runCatching { extractor.release() }
                runCatching { afd.close() }
                if (seekable) {
                    throw ExtractionException(
                        ExtractionErrorType.INPUT_READ_FAILED,
                        "Failed to parse media container",
                        e,
                    )
                }
                // Non-seekable pipe: fall back to streaming copy
            }
        }

        // 2. Fallback: stream-copy to private temp file (cancellable, bounded buffer, space check)
        val estimatedSize = metadata.sizeBytes ?: 0L
        if (!storageManager.hasEnoughSpace(estimatedSize)) {
            throw ExtractionException(
                ExtractionErrorType.INSUFFICIENT_STORAGE,
                "Insufficient storage for temporary input copy",
            )
        }

        val tempInput = storageManager.createTempFile("input", ".tmp")
        try {
            val inputStream = try {
                contentResolver.openInputStream(uri)
            } catch (e: SecurityException) {
                throw ExtractionException(
                    ExtractionErrorType.PERMISSION_EXPIRED,
                    "URI access permission denied or expired",
                    e,
                )
            } catch (e: Exception) {
                throw ExtractionException(
                    ExtractionErrorType.INPUT_READ_FAILED,
                    "Unable to open input stream for URI",
                    e,
                )
            } ?: throw ExtractionException(
                ExtractionErrorType.INPUT_READ_FAILED,
                "ContentResolver returned null InputStream",
            )

            inputStream.use { input ->
                FileOutputStream(tempInput).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var totalCopied = 0L
                    var lastSpaceCheck = 0L
                    var lastPercent = -1
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Cancelled during input copy")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        totalCopied += read
                        if (totalCopied - lastSpaceCheck >= SPACE_CHECK_INTERVAL) {
                            lastSpaceCheck = totalCopied
                            if (!storageManager.hasEnoughSpace(0L)) {
                                throw ExtractionException(
                                    ExtractionErrorType.INSUFFICIENT_STORAGE,
                                    "Insufficient storage while copying input",
                                )
                            }
                        }
                        if (estimatedSize > 0L) {
                            val pct = ((totalCopied * 100L) / estimatedSize).toInt().coerceIn(0, 100)
                            if (pct != lastPercent) {
                                lastPercent = pct
                                onCopyProgress(pct)
                            }
                        } else if (lastPercent == -1) {
                            lastPercent = 0
                            onCopyProgress(null)
                        }
                    }
                    output.flush()
                }
            }

            if (isCancelled()) throw InterruptedException("Cancelled after input copy")
            if (tempInput.length() <= 0L) {
                throw ExtractionException(
                    ExtractionErrorType.INPUT_READ_FAILED,
                    "Copied input file is empty",
                )
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(tempInput.absolutePath)
                return PreparedMediaInput(
                    extractor = extractor,
                    afd = null,
                    copiedTempFile = tempInput,
                    storageManager = storageManager,
                )
            } catch (e: Exception) {
                runCatching { extractor.release() }
                throw ExtractionException(
                    ExtractionErrorType.INPUT_READ_FAILED,
                    "Failed to parse media container",
                    e,
                )
            }
        } catch (e: IOException) {
            storageManager.deleteTempFileQuietly(tempInput)
            if (!storageManager.hasEnoughSpace(0L)) {
                throw ExtractionException(
                    ExtractionErrorType.INSUFFICIENT_STORAGE,
                    "Insufficient storage while copying input",
                    e,
                )
            }
            throw ExtractionException(
                ExtractionErrorType.INPUT_READ_FAILED,
                "I/O error while reading input video",
                e,
            )
        } catch (e: Throwable) {
            storageManager.deleteTempFileQuietly(tempInput)
            throw e
        }
    }
}
