package com.soundcut.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.soundcut.app.data.DataStoreSettingsRepository
import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.StorageManager
import com.soundcut.app.media.AudioExtractor
import com.soundcut.app.media.Jump3rMp3Encoder
import com.soundcut.app.media.PcmConverter
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.TaskSpec
import com.soundcut.app.task.ExtractionTaskCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsAndRecoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun dataStoreDefaultsToM4aAndPersistsMp3AcrossInstances() = runTest {
        val file = File(tempFolder.root, "settings.preferences_pb")

        val job1 = Job()
        val repo1 = DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job1)) { file },
        )
        assertEquals(OutputFormat.M4A, repo1.awaitCurrentFormat())
        repo1.setOutputFormat(OutputFormat.MP3)
        job1.cancelAndJoin()

        val job2 = Job()
        val repo2 = DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job2)) { file },
        )
        assertEquals(OutputFormat.MP3, repo2.awaitCurrentFormat())
        job2.cancelAndJoin()
    }

    @Test
    fun interruptedMarkerIsConsumedOnceAndSurfaced() {
        val storage = StorageManager(tempFolder.root)
        storage.markTaskActive(OutputFormat.MP3)
        val interrupted = storage.consumeInterruptedTask()
        assertEquals(OutputFormat.MP3, interrupted)
        assertNull(storage.consumeInterruptedTask())

        val coordinator = ExtractionTaskCoordinator(
            settingsStore = DataStoreSettingsRepository(
                PreferenceDataStoreFactory.create { File(tempFolder.root, "s.preferences_pb") },
            ),
            historyRepository = HistoryRepository(storage),
            extractor = object : AudioExtractor {
                override fun extract(
                    spec: TaskSpec,
                    isCancelled: () -> Boolean,
                    onStageProgress: (ExtractionStage, Int?) -> Unit,
                ): AudioRecord = error("unused")
            },
            scope = CoroutineScope(Dispatchers.Unconfined),
            interruptedFormat = interrupted,
        )
        val state = coordinator.uiState.value as ExtractionUiState.Failure
        assertEquals(ExtractionErrorType.INTERRUPTED, state.errorType)
        assertFalse(state.errorType.retryable)
    }

    @Test
    fun lateProgressCallbackCannotReviveFinishedTask() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val job = Job()
        val settings = DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                File(tempFolder.root, "late.preferences_pb")
            },
        )
        var lateCallback: ((ExtractionStage, Int?) -> Unit)? = null
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                lateCallback = onStageProgress
                val name = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(name).writeBytes(byteArrayOf(1))
                return AudioRecord("id", name, "a.m4a", spec.outputFormat, 1000L, 1L, 1L)
            }
        }
        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher, storage)
        coordinator.startExtraction("content://x/1", "a.mp4")
        advanceUntilIdle()
        assertTrue(coordinator.uiState.value is ExtractionUiState.Success)
        lateCallback!!(ExtractionStage.REMUXING_M4A, 50)
        assertTrue(coordinator.uiState.value is ExtractionUiState.Success)
        assertNull(storage.consumeInterruptedTask())
        job.cancelAndJoin()
    }

    @Test
    fun unrecordedOutputCleanupKeepsRecordedResults() {
        val storage = StorageManager(tempFolder.root)
        val kept = storage.getExtractedFile("kept.m4a").apply { writeText("x") }
        val orphan = storage.getExtractedFile("orphan.mp3").apply { writeText("y") }
        assertEquals(1, storage.cleanupUnrecordedOutputs(setOf("kept.m4a")))
        assertTrue(kept.exists())
        assertFalse(orphan.exists())
    }

    @Test
    fun lowSpaceIsDetected() {
        val storage = StorageManager(tempFolder.root) { 1024L }
        assertFalse(storage.hasEnoughSpace(0L))
    }

    @Test
    fun mp3EncoderSupportsEveryListedSampleRate() {
        for (rate in PcmConverter.SUPPORTED_MP3_SAMPLE_RATES) {
            for (channels in 1..2) {
                val requested = OutputFormat.MP3.defaultPreset().bitrateKbpsForChannels(channels)
                val pcm = ShortArray(rate * channels) { i ->
                    (sin(2.0 * PI * 440.0 * (i / channels) / rate) * 12000).toInt().toShort()
                }
                val out = ByteArrayOutputStream()
                Jump3rMp3Encoder(rate, channels, requested).use {
                    it.encodeInterleavedPcm16(pcm, out)
                    it.flush(out)
                }
                val effective = PcmConverter.effectiveMp3Bitrate(rate, requested)
                val expectedBytes = effective * 1000 / 8
                val actual = out.size()
                assertTrue(
                    "rate=$rate ch=$channels bytes=$actual expected~$expectedBytes",
                    actual in (expectedBytes * 0.85).toInt()..(expectedBytes * 1.25).toInt(),
                )
            }
        }
    }
}
