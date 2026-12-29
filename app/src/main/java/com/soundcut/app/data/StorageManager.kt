package com.soundcut.app.data

import android.os.StatFs
import com.soundcut.app.model.OutputFormat
import java.io.File
import java.io.IOException
import java.util.UUID

data class PrivateStorageStats(
    val extractedBytes: Long,
    val extractedCount: Int,
    val tempAndLogsBytes: Long,
) {
    val totalBytes: Long
        get() = extractedBytes + tempAndLogsBytes
}

/**
 * Manages app-private directories for temporary extraction files, committed audio outputs,
 * history JSON backups, and rotating diagnostic logs.
 * Never deletes committed results during temporary cleanup.
 */
class StorageManager(
    private val baseDir: File,
    private val availableBytesOverride: (() -> Long)? = null,
) {
    val tempDir: File = File(baseDir, "tmp")
    val extractedDir: File = File(baseDir, "extracted")
    val historyDir: File = File(baseDir, "history")
    val logsDir: File = File(baseDir, "logs")
    private val activeTaskMarker: File = File(baseDir, "active_task.marker")

    fun markTaskActive(outputFormat: OutputFormat) {
        runCatching { activeTaskMarker.writeText(outputFormat.storageKey, Charsets.UTF_8) }
    }

    fun clearTaskActive() {
        runCatching { activeTaskMarker.delete() }
    }

    /** Returns the format of a task that was still running when the previous process died. */
    fun consumeInterruptedTask(): OutputFormat? {
        if (!activeTaskMarker.exists()) return null
        val format = runCatching {
            OutputFormat.fromStorageKey(activeTaskMarker.readText(Charsets.UTF_8))
        }.getOrDefault(OutputFormat.DEFAULT)
        clearTaskActive()
        return format
    }

    /** Removes committed-but-unrecorded outputs left by an interrupted commit. */
    fun cleanupUnrecordedOutputs(recordedFileNames: Set<String>): Int {
        val files = extractedDir.listFiles() ?: return 0
        var deleted = 0
        for (file in files) {
            if (file.isFile && file.name !in recordedFileNames && runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
            }
        }
        return deleted
    }

    init {
        tempDir.mkdirs()
        extractedDir.mkdirs()
        historyDir.mkdirs()
        logsDir.mkdirs()
    }

    fun createTempFile(prefix: String, suffix: String): File {
        tempDir.mkdirs()
        return File(tempDir, "${prefix}_${UUID.randomUUID()}$suffix")
    }

    fun getExtractedFile(internalFileName: String): File {
        return File(extractedDir, internalFileName)
    }

    fun newInternalFileName(format: OutputFormat): String {
        return "${UUID.randomUUID()}.${format.extension}"
    }

    /**
     * Atomically commits a validated temporary file into the extracted directory.
     * Falls back to copy-and-delete if cross-mount rename fails.
     */
    fun commitTempFile(tempFile: File, internalFileName: String): File {
        extractedDir.mkdirs()
        val target = File(extractedDir, internalFileName)
        if (tempFile.renameTo(target)) {
            return target
        }
        try {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
            return target
        } catch (e: Exception) {
            target.delete()
            throw IOException("Failed to commit extracted audio file", e)
        }
    }

    fun deleteTempFileQuietly(file: File?) {
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    fun deleteExtractedFileQuietly(internalFileName: String) {
        val file = getExtractedFile(internalFileName)
        if (file.exists()) {
            runCatching { file.delete() }
        }
    }

    /**
     * Removes any orphaned temp files left behind by a killed process or interrupted task.
     * Only touches [tempDir]; never touches [extractedDir].
     */
    fun cleanupOrphanedTempFiles(): Int {
        val files = tempDir.listFiles() ?: return 0
        var deleted = 0
        for (file in files) {
            if (file.isFile && runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
            }
        }
        return deleted
    }

    fun computeStorageStats(): PrivateStorageStats {
        val extractedFiles = extractedDir.listFiles()?.filter { it.isFile }.orEmpty()
        val extractedBytes = extractedFiles.sumOf { it.length().coerceAtLeast(0L) }
        val tempBytes = tempDir.listFiles()?.filter { it.isFile }?.sumOf { it.length().coerceAtLeast(0L) } ?: 0L
        val logBytes = logsDir.listFiles()?.filter { it.isFile }?.sumOf { it.length().coerceAtLeast(0L) } ?: 0L
        return PrivateStorageStats(
            extractedBytes = extractedBytes,
            extractedCount = extractedFiles.size,
            tempAndLogsBytes = tempBytes + logBytes,
        )
    }

    fun clearTempAndLogs(isTaskRunning: Boolean): Int {
        var removed = 0
        if (!isTaskRunning) {
            removed += cleanupOrphanedTempFiles()
        }
        AppLogger.clearLogs()
        return removed
    }

    fun getAvailableBytes(): Long {
        availableBytesOverride?.let { return it() }
        return runCatching {
            val stat = StatFs(baseDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(Long.MAX_VALUE)
    }

    fun hasEnoughSpace(requiredBytes: Long, safetyMarginBytes: Long = MIN_FREE_SPACE_BYTES): Boolean {
        val needed = requiredBytes.coerceAtLeast(0L) + safetyMarginBytes
        return getAvailableBytes() >= needed
    }

    companion object {
        const val MIN_FREE_SPACE_BYTES: Long = 16L * 1024L * 1024L // 16 MB safety margin
    }
}
