package com.soundcut.app.data

import com.soundcut.app.model.AudioRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Versioned, dual-backup (`records.json` + `records.json.bak`) repository for extracted audio history.
 * Backwards-compatible with schema v1 (bare JSONArray) and writes schema v2 envelope with automatic
 * self-healing recovery from `.bak` if primary JSON is ever corrupted.
 */
class HistoryRepository(
    private val storageManager: StorageManager,
) {
    private val historyFile: File = File(storageManager.historyDir, "records.json")
    private val backupFile: File = File(storageManager.historyDir, "records.json.bak")
    private val cleanupBlockedMarker: File = File(storageManager.historyDir, ".cleanup_blocked")
    private val mutex = Mutex()

    var loadedCleanly: Boolean = true
        private set

    private val _records = MutableStateFlow<List<AudioRecord>>(loadFromDisk())
    val records: StateFlow<List<AudioRecord>> = _records.asStateFlow()

    fun findById(recordId: String): AudioRecord? = _records.value.firstOrNull { it.id == recordId }

    /** Persists the new record first; throws [IOException] if history cannot be written. */
    suspend fun addRecord(record: AudioRecord) {
        mutex.withLock {
            val updated = (listOf(record) + _records.value.filterNot { it.id == record.id })
                .sortedByDescending { it.createdAtMs }
            persistToDisk(updated)
            _records.value = updated
        }
    }

    suspend fun markSaved(recordId: String): AudioRecord? {
        return mutex.withLock {
            var updatedItem: AudioRecord? = null
            val updated = _records.value.map { item ->
                if (item.id == recordId) {
                    item.copy(isSaved = true).also { updatedItem = it }
                } else {
                    item
                }
            }
            _records.value = updated
            runCatching { persistToDisk(updated) }
            updatedItem
        }
    }

    suspend fun markAllSaved(recordIds: Set<String>): Int {
        if (recordIds.isEmpty()) return 0
        return mutex.withLock {
            var count = 0
            val updated = _records.value.map { item ->
                if (item.id in recordIds) {
                    count++
                    item.copy(isSaved = true)
                } else {
                    item
                }
            }
            if (count > 0) {
                _records.value = updated
                runCatching { persistToDisk(updated) }
            }
            count
        }
    }

    /**
     * Sanitizes [rawNewName] and updates the record's [AudioRecord.displayFileName] while
     * preserving its locked format extension.
     */
    suspend fun renameRecord(recordId: String, rawNewName: String): AudioRecord? {
        return mutex.withLock {
            var renamed: AudioRecord? = null
            val updated = _records.value.map { item ->
                if (item.id == recordId) {
                    val safeBase = FileNaming.sanitizeBaseName(rawNewName)
                    val safeDisplay = "$safeBase.${item.format.extension}"
                    item.copy(displayFileName = safeDisplay).also { renamed = it }
                } else {
                    item
                }
            }
            if (renamed != null) {
                _records.value = updated
                runCatching { persistToDisk(updated) }
            }
            renamed
        }
    }

    suspend fun deleteRecord(recordId: String) {
        deleteRecords(setOf(recordId))
    }

    suspend fun deleteRecords(recordIds: Set<String>): Int {
        if (recordIds.isEmpty()) return 0
        return mutex.withLock {
            val targets = _records.value.filter { it.id in recordIds }
            if (targets.isEmpty()) return@withLock 0
            val updated = _records.value.filterNot { it.id in recordIds }
            _records.value = updated
            runCatching { persistToDisk(updated) }
            targets.forEach { target ->
                storageManager.deleteExtractedFileQuietly(target.internalFileName)
            }
            targets.size
        }
    }

    /** Deletes only private copies that the user has already exported (`isSaved == true`). */
    suspend fun deleteSavedCopies(): List<String> {
        return mutex.withLock {
            val savedTargets = _records.value.filter { it.isSaved }
            if (savedTargets.isEmpty()) return@withLock emptyList()
            val savedIds = savedTargets.map { it.id }.toSet()
            val updated = _records.value.filterNot { it.id in savedIds }
            _records.value = updated
            runCatching { persistToDisk(updated) }
            savedTargets.forEach { target ->
                storageManager.deleteExtractedFileQuietly(target.internalFileName)
            }
            savedTargets.map { it.id }
        }
    }

    fun getFileForRecord(record: AudioRecord): File {
        return storageManager.getExtractedFile(record.internalFileName)
    }

    private data class ParsedHistory(
        val records: List<AudioRecord>,
        val hadUnparseableEntries: Boolean,
    )

    private fun loadFromDisk(): List<AudioRecord> {
        val staleTmp = File(storageManager.historyDir, "records.json.tmp")
        if (staleTmp.exists()) {
            runCatching { staleTmp.delete() }
        }
        val staleBakTmp = File(storageManager.historyDir, "records.json.bak.tmp")
        if (staleBakTmp.exists()) {
            runCatching { staleBakTmp.delete() }
        }
        val existingNames = if (!storageManager.extractedDir.exists()) {
            emptySet()
        } else {
            val listed = storageManager.extractedDir.list()
            if (listed == null) {
                loadedCleanly = false
                markCleanupBlocked()
                return emptyList()
            }
            listed.toHashSet()
        }
        val hadCleanupMarker = cleanupBlockedMarker.exists()
        if (!historyFile.exists() && !backupFile.exists()) {
            return if (hadCleanupMarker) {
                recoverOrphanAudioFiles(emptyList(), existingNames)
            } else {
                emptyList()
            }
        }

        if (historyFile.exists()) {
            val primary = runCatching { parseRecordsText(historyFile.readText(Charsets.UTF_8), existingNames) }
            if (primary.isSuccess) {
                val parsed = primary.getOrThrow()
                return if (parsed.hadUnparseableEntries || hadCleanupMarker) {
                    recoverOrphanAudioFiles(parsed.records, existingNames)
                } else {
                    parsed.records
                }
            }
        }
        if (backupFile.exists()) {
            val fallback = runCatching { parseRecordsText(backupFile.readText(Charsets.UTF_8), existingNames) }
            if (fallback.isSuccess) {
                val parsed = fallback.getOrThrow()
                AppLogger.warn("history_recovered_from_backup", "count=${parsed.records.size}")
                return if (parsed.hadUnparseableEntries || hadCleanupMarker) {
                    recoverOrphanAudioFiles(parsed.records, existingNames)
                } else {
                    parsed.records
                }
            }
        }
        return recoverOrphanAudioFiles(emptyList(), existingNames)
    }

    /**
     * Reconstructs [AudioRecord] entries for any unrecorded audio files remaining on disk after
     * history corruption so they remain visible and manageable in the Library, then persists the
     * healed index and clears `.cleanup_blocked` once all audio files are accounted for.
     */
    private fun recoverOrphanAudioFiles(
        existingRecords: List<AudioRecord>,
        existingNames: Set<String>,
    ): List<AudioRecord> {
        val knownFiles = existingRecords.map { it.internalFileName }.toHashSet()
        val recovered = mutableListOf<AudioRecord>()
        var hasUnrecoverableFiles = false

        for (name in existingNames) {
            if (name in knownFiles) continue
            val file = storageManager.getExtractedFile(name)
            if (!file.isFile || file.length() <= 0L) continue
            val format = com.soundcut.app.model.OutputFormat.entries.firstOrNull {
                it.extension.equals(file.extension, ignoreCase = true)
            }
            if (format == null) {
                hasUnrecoverableFiles = true
                continue
            }
            recovered.add(
                AudioRecord(
                    id = "recovered_${file.nameWithoutExtension}",
                    internalFileName = name,
                    displayFileName = name,
                    format = format,
                    durationMs = 0L,
                    sizeBytes = file.length(),
                    createdAtMs = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    isSaved = false,
                ),
            )
        }

        val merged = (existingRecords + recovered).sortedByDescending { it.createdAtMs }
        val persisted = runCatching { persistToDisk(merged) }.isSuccess
        if (persisted && !hasUnrecoverableFiles) {
            if (cleanupBlockedMarker.exists()) {
                runCatching { cleanupBlockedMarker.delete() }
            }
            loadedCleanly = true
            if (recovered.isNotEmpty()) {
                AppLogger.warn("history_rebuilt_from_files", "recovered=${recovered.size}")
            }
        } else {
            loadedCleanly = false
            markCleanupBlocked()
        }
        return merged
    }

    private fun markCleanupBlocked() {
        runCatching {
            storageManager.historyDir.mkdirs()
            cleanupBlockedMarker.writeText("1", Charsets.UTF_8)
        }
    }

    private fun isValidHistoryFile(file: File): Boolean {
        if (!file.exists() || file.length() <= 2L) return false
        return runCatching {
            val trimmed = file.readText(Charsets.UTF_8).trim()
            if (trimmed.startsWith("{")) {
                JSONObject(trimmed).getJSONArray("records")
            } else {
                JSONArray(trimmed)
            }
            true
        }.getOrDefault(false)
    }

    private fun parseRecordsText(rawText: String, existingNames: Set<String>): ParsedHistory {
        val trimmed = rawText.trim()
        val array = if (trimmed.startsWith("{")) {
            JSONObject(trimmed).getJSONArray("records")
        } else {
            JSONArray(trimmed)
        }
        val list = mutableListOf<AudioRecord>()
        var hadUnparseable = false
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                hadUnparseable = true
                continue
            }
            val record = AudioRecord.fromJson(obj)
            if (record == null) {
                hadUnparseable = true
                continue
            }
            if (record.internalFileName in existingNames) {
                list.add(record)
            }
        }
        return ParsedHistory(
            records = list.sortedByDescending { it.createdAtMs },
            hadUnparseableEntries = hadUnparseable,
        )
    }

    private fun persistToDisk(records: List<AudioRecord>) {
        storageManager.historyDir.mkdirs()
        val array = JSONArray()
        records.forEach { array.put(it.toJson()) }
        val envelope = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("records", array)
        }
        val serialized = envelope.toString()
        val tmp = File(storageManager.historyDir, "records.json.tmp")
        val bakTmp = File(storageManager.historyDir, "records.json.bak.tmp")
        try {
            tmp.writeText(serialized, Charsets.UTF_8)
            // Only back up existing primary if it is valid JSON so a corrupt primary never clobbers `.bak`
            if (isValidHistoryFile(historyFile)) {
                runCatching { historyFile.copyTo(backupFile, overwrite = true) }
            }
            if (!tmp.renameTo(historyFile)) {
                tmp.copyTo(historyFile, overwrite = true)
                tmp.delete()
            }
            // Synchronously update `.bak` after every successful write so backup never lags behind
            runCatching {
                bakTmp.writeText(serialized, Charsets.UTF_8)
                if (!bakTmp.renameTo(backupFile)) {
                    bakTmp.copyTo(backupFile, overwrite = true)
                    bakTmp.delete()
                }
            }.onFailure {
                bakTmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            bakTmp.delete()
            throw e as? IOException ?: IOException("Failed to persist history", e)
        }
    }

    companion object {
        private const val SCHEMA_VERSION = 2
    }
}
