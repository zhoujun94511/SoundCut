package com.soundcut.app

import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.SettingsStore
import com.soundcut.app.data.StorageManager
import com.soundcut.app.media.AudioExtractor
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.TaskSpec
import com.soundcut.app.task.ExtractionTaskCoordinator
import com.soundcut.app.task.StartTaskResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionTaskCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeSettingsStore(
        initial: OutputFormat = OutputFormat.DEFAULT,
        private val loadDelayMs: Long = 0L,
    ) : SettingsStore {
        private val state = MutableStateFlow(initial)
        override val outputFormat: Flow<OutputFormat> = state

        override suspend fun awaitCurrentFormat(): OutputFormat {
            if (loadDelayMs > 0L) delay(loadDelayMs)
            return state.value
        }

        override suspend fun setOutputFormat(format: OutputFormat) {
            state.value = format
        }
    }

    @Test
    fun coldStartAwaitsPersistedMp3FormatBeforeStarting() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.MP3, loadDelayMs = 50L)

        var capturedSpec: TaskSpec? = null
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                capturedSpec = spec
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2, 3))
                return AudioRecord(
                    id = "r1",
                    internalFileName = internal,
                    displayFileName = "clip.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 2000L,
                    sizeBytes = 3L,
                    createdAtMs = 1L,
                )
            }
        }

        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher)
        val res = coordinator.startExtraction("content://test/1", "clip.mp4")
        assertEquals(StartTaskResult.STARTED, res)
        advanceUntilIdle()

        assertEquals(OutputFormat.MP3, capturedSpec?.outputFormat)
        val ui = coordinator.uiState.value as ExtractionUiState.Success
        assertEquals(OutputFormat.MP3, ui.record.format)
    }

    @Test
    fun concurrentColdStartRequestsReserveSlotAtomicallyBeforeDataStoreLoad() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.MP3, loadDelayMs = 120L)

        var executions = 0
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                executions++
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(7, 8, 9))
                return AudioRecord(
                    id = "atomic-1",
                    internalFileName = internal,
                    displayFileName = "clip.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 1000L,
                    sizeBytes = 3L,
                    createdAtMs = 1L,
                )
            }
        }

        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher)
        val firstDeferred = async(dispatcher) {
            coordinator.startExtraction("content://test/first", "first.mp4")
        }
        // Let first coroutine enter startExtraction and suspend on awaitCurrentFormat()
        testScheduler.runCurrent()
        assertTrue("Slot must be marked busy while awaiting DataStore cold load", coordinator.isBusy())

        val secondResult = coordinator.startExtraction("content://test/second", "second.mp4")
        assertEquals(StartTaskResult.BUSY, secondResult)

        advanceUntilIdle()
        assertEquals(StartTaskResult.STARTED, firstDeferred.await())
        assertEquals(1, executions)
    }

    @Test
    fun runtimeFormatChangeOnlyAffectsNextTaskAndDuplicateRequestIsRejected() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.M4A)

        val startedLatch = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val executedFormats = mutableListOf<OutputFormat>()

        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                executedFormats.add(spec.outputFormat)
                if (executedFormats.size == 1) {
                    startedLatch.countDown()
                    allowFinish.await(5, TimeUnit.SECONDS)
                }
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2))
                return AudioRecord(
                    id = "r-${executedFormats.size}",
                    internalFileName = internal,
                    displayFileName = "video.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 1000L,
                    sizeBytes = 2L,
                    createdAtMs = executedFormats.size.toLong(),
                )
            }
        }

        val realScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, realScope, kotlinx.coroutines.Dispatchers.IO)

        assertEquals(StartTaskResult.STARTED, coordinator.startExtraction("content://v/1", "video.mp4"))
        assertTrue(startedLatch.await(3, TimeUnit.SECONDS))

        // Duplicate request while running must be rejected
        assertEquals(StartTaskResult.BUSY, coordinator.startExtraction("content://v/2", "other.mp4"))

        // Changing format while task 1 is running must NOT change task 1
        settings.setOutputFormat(OutputFormat.MP3)
        val runningState = coordinator.uiState.value as ExtractionUiState.Running
        assertEquals(OutputFormat.M4A, runningState.spec.outputFormat)

        allowFinish.countDown()
        // Wait for IO completion
        val deadline = System.currentTimeMillis() + 3000L
        while (coordinator.uiState.value is ExtractionUiState.Running && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        val firstSuccess = coordinator.uiState.value as ExtractionUiState.Success
        assertEquals(OutputFormat.M4A, firstSuccess.record.format)

        // Second task picks up MP3
        assertEquals(StartTaskResult.STARTED, coordinator.startExtraction("content://v/1", "video.mp4"))
        val deadline2 = System.currentTimeMillis() + 3000L
        while (coordinator.uiState.value !is ExtractionUiState.Success ||
            (coordinator.uiState.value as ExtractionUiState.Success).record.id != "r-2"
        ) {
            if (System.currentTimeMillis() >= deadline2) break
            Thread.sleep(10)
        }
        val secondSuccess = coordinator.uiState.value as ExtractionUiState.Success
        assertEquals(OutputFormat.MP3, secondSuccess.record.format)
        assertEquals(listOf(OutputFormat.M4A, OutputFormat.MP3), executedFormats)
    }

    @Test
    fun retryPreservesFailedTaskLockedFormatEvenAfterSettingsChange() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.MP3)

        var attempt = 0
        val formats = mutableListOf<OutputFormat>()
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                attempt++
                formats.add(spec.outputFormat)
                if (attempt == 1) {
                    throw ExtractionException(ExtractionErrorType.INPUT_READ_FAILED, "transient error")
                }
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(9, 9))
                return AudioRecord(
                    id = "retry-ok",
                    internalFileName = internal,
                    displayFileName = "clip.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 1500L,
                    sizeBytes = 2L,
                    createdAtMs = 10L,
                )
            }
        }

        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher)
        coordinator.startExtraction("content://v/retry", "clip.mp4")
        advanceUntilIdle()
        assertTrue(coordinator.uiState.value is ExtractionUiState.Failure)

        // Change global format to M4A, then click Retry -> must still use failed task's locked MP3
        settings.setOutputFormat(OutputFormat.M4A)
        coordinator.retryLastFailed()
        advanceUntilIdle()

        val success = coordinator.uiState.value as ExtractionUiState.Success
        assertEquals(OutputFormat.MP3, success.record.format)
        assertEquals(listOf(OutputFormat.MP3, OutputFormat.MP3), formats)
    }

    @Test
    fun cancelVsCompleteRaceProducesSingleDeterministicCancelledState() = runTest {
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.M4A)

        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        var createdFileName: String? = null

        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                started.countDown()
                proceed.await(5, TimeUnit.SECONDS)
                // Simulate late completion ignoring isCancelled at the very last millisecond
                val internal = storage.newInternalFileName(spec.outputFormat)
                createdFileName = internal
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2, 3))
                return AudioRecord(
                    id = "late-rec",
                    internalFileName = internal,
                    displayFileName = "clip.m4a",
                    format = OutputFormat.M4A,
                    durationMs = 1000L,
                    sizeBytes = 3L,
                    createdAtMs = 1L,
                )
            }
        }

        val realScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, realScope, kotlinx.coroutines.Dispatchers.IO)
        coordinator.startExtraction("content://v/race", "clip.mp4")
        assertTrue(started.await(3, TimeUnit.SECONDS))

        coordinator.cancelCurrentTask()
        proceed.countDown()

        val deadline = System.currentTimeMillis() + 3000L
        while (coordinator.uiState.value is ExtractionUiState.Running && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue(coordinator.uiState.value is ExtractionUiState.Cancelled)
        assertTrue("History must not contain cancelled task", history.records.value.isEmpty())
        val f = createdFileName?.let { storage.getExtractedFile(it) }
        if (f != null) {
            assertTrue("Late committed file must be cleaned up when cancel wins", !f.exists())
        }
    }

    @Test
    fun batchExtractionProcessesQueueSequentiallyWithLockedFormat() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.WAV)

        val seenUris = mutableListOf<String>()
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                seenUris += spec.inputUriString
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2, 3, 4))
                return AudioRecord(
                    id = "batch-${seenUris.size}",
                    internalFileName = internal,
                    displayFileName = "${spec.sourceDisplayName}.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 1000L,
                    sizeBytes = 4L,
                    createdAtMs = seenUris.size.toLong(),
                )
            }
        }

        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher)
        val res = coordinator.startBatchExtraction(
            listOf(
                "content://v/1" to "one.mp4",
                "content://v/2" to "two.mp4",
                "content://v/3" to "three.mp4",
            ),
        )
        assertEquals(StartTaskResult.STARTED, res)
        advanceUntilIdle()

        val ui = coordinator.uiState.value as ExtractionUiState.Success
        assertEquals(3, ui.batchCompletedCount)
        assertEquals(3, history.records.value.size)
        assertEquals(listOf("content://v/1", "content://v/2", "content://v/3"), seenUris)
        assertTrue(history.records.value.all { it.format == OutputFormat.WAV })
    }

    @Test
    fun dismissTerminalAlertResetsFailureBackToIdle() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.M4A)

        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                throw ExtractionException(ExtractionErrorType.NO_AUDIO_TRACK, "no audio")
            }
        }

        val coordinator = ExtractionTaskCoordinator(settings, history, extractor, this, dispatcher)
        coordinator.startExtraction("content://v/silent", "launch.mp4")
        advanceUntilIdle()
        assertTrue(coordinator.uiState.value is ExtractionUiState.Failure)

        coordinator.dismissTerminalAlert()
        assertEquals(ExtractionUiState.Idle, coordinator.uiState.value)
    }

    @Test
    fun batchCancelOnSecondItemShowsCancellingStateAndMarkSavedPreservesBatchCount() = runTest {
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.M4A)

        val secondStarted = CountDownLatch(1)
        val allowSecondFinish = CountDownLatch(1)
        var callCount = 0
        val extractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                callCount++
                if (callCount == 2) {
                    secondStarted.countDown()
                    allowSecondFinish.await(5, TimeUnit.SECONDS)
                    if (isCancelled()) throw InterruptedException("Cancelled item 2")
                }
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2, 3))
                return AudioRecord(
                    id = "item-$callCount",
                    internalFileName = internal,
                    displayFileName = "${spec.sourceDisplayName}.${spec.outputFormat.extension}",
                    format = spec.outputFormat,
                    durationMs = 1000L,
                    sizeBytes = 3L,
                    createdAtMs = callCount.toLong(),
                )
            }
        }

        val realScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
        )
        val coordinator = ExtractionTaskCoordinator(
            settings,
            history,
            extractor,
            realScope,
            kotlinx.coroutines.Dispatchers.IO,
        )
        coordinator.startBatchExtraction(
            listOf(
                "content://v/1" to "first.mp4",
                "content://v/2" to "second.mp4",
                "content://v/3" to "third.mp4",
            ),
        )
        assertTrue(secondStarted.await(3, TimeUnit.SECONDS))

        coordinator.cancelCurrentTask()
        val cancellingState = coordinator.uiState.value as? ExtractionUiState.Running
        assertTrue("Expected Running(isCancelling=true) on 2nd batch item", cancellingState?.isCancelling == true)
        assertEquals(2, cancellingState?.queueIndex)

        allowSecondFinish.countDown()
        val deadline = System.currentTimeMillis() + 3000L
        while (coordinator.uiState.value is ExtractionUiState.Running && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue(coordinator.uiState.value is ExtractionUiState.Cancelled)
        assertEquals(1, history.records.value.size)

        // Now run a 2-item batch to completion and verify markCurrentResultSaved preserves batchCompletedCount
        val fastDispatcher = StandardTestDispatcher(testScheduler)
        val fastCoord = ExtractionTaskCoordinator(
            settings,
            history,
            object : AudioExtractor {
                var n = 10
                override fun extract(
                    spec: TaskSpec,
                    isCancelled: () -> Boolean,
                    onStageProgress: (ExtractionStage, Int?) -> Unit,
                ): AudioRecord {
                    n++
                    val internal = storage.newInternalFileName(spec.outputFormat)
                    storage.getExtractedFile(internal).writeBytes(byteArrayOf(5, 6))
                    return AudioRecord(
                        id = "ok-$n",
                        internalFileName = internal,
                        displayFileName = "ok_$n.m4a",
                        format = spec.outputFormat,
                        durationMs = 1000L,
                        sizeBytes = 2L,
                        createdAtMs = n.toLong(),
                    )
                }
            },
            this,
            fastDispatcher,
        )
        fastCoord.startBatchExtraction(listOf("content://v/a" to "a.mp4", "content://v/b" to "b.mp4"))
        advanceUntilIdle()
        val beforeSave = fastCoord.uiState.value as ExtractionUiState.Success
        assertEquals(2, beforeSave.batchCompletedCount)

        fastCoord.markCurrentResultSaved(beforeSave.record.id)
        val afterSave = fastCoord.uiState.value as ExtractionUiState.Success
        assertTrue(afterSave.record.isSaved)
        assertEquals(2, afterSave.batchCompletedCount)
    }

    @Test
    fun batchContinuesAfterItemFailureAndStopsOnInsufficientStorage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = StorageManager(tempFolder.root)
        val history = HistoryRepository(storage)
        val settings = FakeSettingsStore(initial = OutputFormat.M4A)

        // 1. Middle item fails with NO_AUDIO_TRACK -> remaining items still complete with partial counts
        val attempted = mutableListOf<String>()
        val partialExtractor = object : AudioExtractor {
            override fun extract(
                spec: TaskSpec,
                isCancelled: () -> Boolean,
                onStageProgress: (ExtractionStage, Int?) -> Unit,
            ): AudioRecord {
                attempted += spec.inputUriString
                if (spec.inputUriString == "content://v/bad") {
                    throw ExtractionException(ExtractionErrorType.NO_AUDIO_TRACK, "no audio")
                }
                val internal = storage.newInternalFileName(spec.outputFormat)
                storage.getExtractedFile(internal).writeBytes(byteArrayOf(1, 2, 3))
                return AudioRecord(
                    id = "ok-${attempted.size}",
                    internalFileName = internal,
                    displayFileName = "${spec.sourceDisplayName}.m4a",
                    format = spec.outputFormat,
                    durationMs = 1000L,
                    sizeBytes = 3L,
                    createdAtMs = attempted.size.toLong(),
                )
            }
        }
        val coord = ExtractionTaskCoordinator(settings, history, partialExtractor, this, dispatcher)
        coord.startBatchExtraction(
            listOf(
                "content://v/1" to "one.mp4",
                "content://v/bad" to "silent.mp4",
                "content://v/3" to "three.mp4",
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf("content://v/1", "content://v/bad", "content://v/3"), attempted)
        val partialSuccess = coord.uiState.value as ExtractionUiState.Success
        assertEquals(2, partialSuccess.batchCompletedCount)
        assertEquals(1, partialSuccess.batchFailedCount)
        assertEquals(2, history.records.value.size)

        // 2. All items fail -> terminal Failure state
        val allFailCoord = ExtractionTaskCoordinator(
            settings,
            history,
            object : AudioExtractor {
                override fun extract(
                    spec: TaskSpec,
                    isCancelled: () -> Boolean,
                    onStageProgress: (ExtractionStage, Int?) -> Unit,
                ): AudioRecord {
                    throw ExtractionException(ExtractionErrorType.NO_AUDIO_TRACK, "no audio")
                }
            },
            this,
            dispatcher,
        )
        allFailCoord.startBatchExtraction(listOf("content://v/x" to "x.mp4", "content://v/y" to "y.mp4"))
        advanceUntilIdle()
        val allFail = allFailCoord.uiState.value as ExtractionUiState.Failure
        assertEquals(ExtractionErrorType.NO_AUDIO_TRACK, allFail.errorType)

        // 3. INSUFFICIENT_STORAGE aborts remaining queue items immediately
        val storageAttempted = mutableListOf<String>()
        val diskFullCoord = ExtractionTaskCoordinator(
            settings,
            history,
            object : AudioExtractor {
                override fun extract(
                    spec: TaskSpec,
                    isCancelled: () -> Boolean,
                    onStageProgress: (ExtractionStage, Int?) -> Unit,
                ): AudioRecord {
                    storageAttempted += spec.inputUriString
                    if (spec.inputUriString == "content://v/full") {
                        throw ExtractionException(ExtractionErrorType.INSUFFICIENT_STORAGE, "disk full")
                    }
                    val internal = storage.newInternalFileName(spec.outputFormat)
                    storage.getExtractedFile(internal).writeBytes(byteArrayOf(9, 9))
                    return AudioRecord(
                        id = "disk-${storageAttempted.size}",
                        internalFileName = internal,
                        displayFileName = "ok.m4a",
                        format = spec.outputFormat,
                        durationMs = 1000L,
                        sizeBytes = 2L,
                        createdAtMs = 100L,
                    )
                }
            },
            this,
            dispatcher,
        )
        diskFullCoord.startBatchExtraction(
            listOf(
                "content://v/ok" to "ok.mp4",
                "content://v/full" to "full.mp4",
                "content://v/skipped" to "skipped.mp4",
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf("content://v/ok", "content://v/full"), storageAttempted)
        val diskFull = diskFullCoord.uiState.value as ExtractionUiState.Failure
        assertEquals(ExtractionErrorType.INSUFFICIENT_STORAGE, diskFull.errorType)
    }
}
