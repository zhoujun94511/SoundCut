package com.soundcut.app

import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.StorageManager
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ProcessingPath
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageAndHistoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun orphanTempCleanupNeverDeletesCommittedResults() {
        val storage = StorageManager(tempFolder.root)
        val tmp1 = storage.createTempFile("out", ".tmp").apply { writeText("partial") }
        val tmp2 = storage.createTempFile("input", ".tmp").apply { writeText("copied") }

        val validTmp = storage.createTempFile("valid", ".m4a.tmp").apply { writeText("audio-data") }
        val committedName = storage.newInternalFileName(OutputFormat.M4A)
        val committed = storage.commitTempFile(validTmp, committedName)

        assertTrue(committed.exists())
        assertFalse(validTmp.exists())

        val cleaned = storage.cleanupOrphanedTempFiles()
        assertEquals(2, cleaned)
        assertFalse(tmp1.exists())
        assertFalse(tmp2.exists())
        assertTrue("Committed output must not be deleted", committed.exists())
    }

    @Test
    fun historyPersistsAcrossRestartAndSupportsSameInputDifferentFormats() = runTest {
        val storage = StorageManager(tempFolder.root)
        val repo1 = HistoryRepository(storage)

        val m4aFile = storage.newInternalFileName(OutputFormat.M4A)
        storage.getExtractedFile(m4aFile).writeBytes(byteArrayOf(1, 2, 3, 4))
        val mp3File = storage.newInternalFileName(OutputFormat.MP3)
        storage.getExtractedFile(mp3File).writeBytes(byteArrayOf(5, 6, 7, 8))

        val r1 = AudioRecord(
            id = "rec-m4a",
            internalFileName = m4aFile,
            displayFileName = "demo.m4a",
            format = OutputFormat.M4A,
            durationMs = 3000L,
            sizeBytes = 4L,
            createdAtMs = 1000L,
            processingPath = ProcessingPath.M4A_DIRECT_REMUX,
        )
        val r2 = AudioRecord(
            id = "rec-mp3",
            internalFileName = mp3File,
            displayFileName = "demo.mp3",
            format = OutputFormat.MP3,
            durationMs = 3000L,
            sizeBytes = 4L,
            createdAtMs = 2000L,
            processingPath = ProcessingPath.MP3_LAME_ENCODE,
        )

        repo1.addRecord(r1)
        repo1.addRecord(r2)
        repo1.markSaved("rec-mp3")

        // Simulate app restart by creating a new HistoryRepository on the same directory
        val repo2 = HistoryRepository(storage)
        val loaded = repo2.records.value
        assertEquals(2, loaded.size)
        assertEquals("rec-mp3", loaded[0].id)
        assertEquals(OutputFormat.MP3, loaded[0].format)
        assertTrue(loaded[0].isSaved)
        assertEquals("rec-m4a", loaded[1].id)
        assertEquals(OutputFormat.M4A, loaded[1].format)
        assertFalse(loaded[1].isSaved)

        // Delete private copy of MP3 record
        val externalCopy = tempFolder.newFile("exported_demo.mp3").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
        repo2.deleteRecord("rec-mp3")

        assertEquals(1, repo2.records.value.size)
        assertFalse(storage.getExtractedFile(mp3File).exists())
        assertTrue("Externally saved file must remain untouched", externalCopy.exists())
        assertTrue("Other format result must remain intact", storage.getExtractedFile(m4aFile).exists())
    }

    @Test
    fun backupSyncsLatestWriteAndCorruptPrimaryNeverClobbersBackup() = runTest {
        val storage = StorageManager(tempFolder.root)
        val repo1 = HistoryRepository(storage)

        val f1 = storage.newInternalFileName(OutputFormat.M4A)
        storage.getExtractedFile(f1).writeBytes(byteArrayOf(1, 2, 3))
        val f2 = storage.newInternalFileName(OutputFormat.MP3)
        storage.getExtractedFile(f2).writeBytes(byteArrayOf(4, 5, 6))

        repo1.addRecord(
            AudioRecord(
                id = "r1",
                internalFileName = f1,
                displayFileName = "first.m4a",
                format = OutputFormat.M4A,
                durationMs = 1000L,
                sizeBytes = 3L,
                createdAtMs = 1000L,
            ),
        )
        repo1.addRecord(
            AudioRecord(
                id = "r2",
                internalFileName = f2,
                displayFileName = "second.mp3",
                format = OutputFormat.MP3,
                durationMs = 2000L,
                sizeBytes = 3L,
                createdAtMs = 2000L,
            ),
        )

        // Corrupt primary records.json after latest write; `.bak` must already contain BOTH r1 and r2
        java.io.File(storage.historyDir, "records.json").writeText("{corrupt_json")

        val recovered = HistoryRepository(storage)
        assertTrue(recovered.loadedCleanly)
        assertEquals(listOf("r2", "r1"), recovered.records.value.map { it.id })
    }

    @Test
    fun unreadableHistoryReconstructsOrphanAudioAndClearsCleanupBlock() = runTest {
        val storage = StorageManager(tempFolder.root)
        storage.historyDir.mkdirs()
        // An audio file exists on disk when both primary and backup history become corrupted
        val orphanFile = storage.newInternalFileName(OutputFormat.M4A)
        storage.getExtractedFile(orphanFile).writeBytes(byteArrayOf(7, 7, 7))
        java.io.File(storage.historyDir, "records.json").writeText("{corrupt_primary")
        java.io.File(storage.historyDir, "records.json.bak").writeText("{corrupt_backup")

        val repo1 = HistoryRepository(storage)
        assertTrue("Recovered history should heal cleanly once all audio files are indexed", repo1.loadedCleanly)
        assertEquals(1, repo1.records.value.size)
        assertEquals(orphanFile, repo1.records.value.first().internalFileName)
        assertEquals(OutputFormat.M4A, repo1.records.value.first().format)
        assertFalse(java.io.File(storage.historyDir, ".cleanup_blocked").exists())

        // On restart, recovered record persists and user can delete it from Library
        val repo2 = HistoryRepository(storage)
        assertTrue(repo2.loadedCleanly)
        assertEquals(1, repo2.records.value.size)
        repo2.deleteRecord(repo2.records.value.first().id)
        assertTrue(repo2.records.value.isEmpty())
        assertFalse(storage.getExtractedFile(orphanFile).exists())
    }

    @Test
    fun partialCorruptionReconstructsMissingAudioAndBlocksOnlyForUnrecognizedFiles() {
        val storage = StorageManager(tempFolder.root)
        storage.historyDir.mkdirs()
        val f1 = storage.newInternalFileName(OutputFormat.M4A)
        storage.getExtractedFile(f1).writeBytes(byteArrayOf(1, 2, 3))
        val f2 = storage.newInternalFileName(OutputFormat.MP3)
        storage.getExtractedFile(f2).writeBytes(byteArrayOf(4, 5, 6))
        val validJson = AudioRecord(
            id = "ok-1",
            internalFileName = f1,
            displayFileName = "ok.m4a",
            format = OutputFormat.M4A,
            durationMs = 1000L,
            sizeBytes = 3L,
            createdAtMs = 1000L,
        ).toJson().toString()
        // Mix 1 valid entry with 1 malformed entry whose audio file (f2) is still on disk
        val partialJson = """{"schemaVersion":2,"records":[$validJson,{"id":""}]}"""
        java.io.File(storage.historyDir, "records.json").writeText(partialJson)

        val repo = HistoryRepository(storage)
        assertEquals(2, repo.records.value.size)
        assertTrue(repo.records.value.any { it.internalFileName == f1 })
        assertTrue(repo.records.value.any { it.internalFileName == f2 && it.format == OutputFormat.MP3 })
        assertTrue("All audio files recovered and re-persisted cleanly", repo.loadedCleanly)

        // If an unrecognized non-audio file remains during corruption, cleanup stays blocked
        storage.getExtractedFile("unknown.bin").writeBytes(byteArrayOf(9, 9))
        java.io.File(storage.historyDir, "records.json").writeText("{corrupt")
        java.io.File(storage.historyDir, "records.json.bak").writeText("{corrupt")
        val repoWithUnknown = HistoryRepository(storage)
        assertFalse("Unrecognized leftover file must keep cleanup blocked", repoWithUnknown.loadedCleanly)
        assertTrue(java.io.File(storage.historyDir, ".cleanup_blocked").exists())
    }

    @Test
    fun renameRecordPreservesDotsInBaseName() = runTest {
        val storage = StorageManager(tempFolder.root)
        val repo = HistoryRepository(storage)

        val f1 = storage.newInternalFileName(OutputFormat.M4A)
        storage.getExtractedFile(f1).writeBytes(byteArrayOf(1, 2, 3))
        repo.addRecord(
            AudioRecord(
                id = "r-rename",
                internalFileName = f1,
                displayFileName = "old.m4a",
                format = OutputFormat.M4A,
                durationMs = 1000L,
                sizeBytes = 3L,
                createdAtMs = 1000L,
            ),
        )

        val renamed = repo.renameRecord("r-rename", "Song.v2")
        assertEquals("Song.v2.m4a", renamed?.displayFileName)
        assertEquals("Song.v2.m4a", repo.findById("r-rename")?.displayFileName)
    }
}
