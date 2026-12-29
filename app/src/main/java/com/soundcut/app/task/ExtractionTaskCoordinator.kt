package com.soundcut.app.task

import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.SettingsStore
import com.soundcut.app.data.StorageManager
import com.soundcut.app.media.AudioExtractor
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.TaskSpec
import com.soundcut.app.model.VolumeBoostMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class StartTaskResult {
    STARTED,
    BUSY,
}

/**
 * Coordinates single-active-task audio extraction with:
 * - Atomic slot reservation BEFORE awaiting cold-start DataStore format load (zero race window)
 * - Immutable format/preset snapshotting per task
 * - Rejection of concurrent requests while a task is starting or running
 * - Deterministic Cancel vs Complete race resolution under NonCancellable + stateMutex
 */
class ExtractionTaskCoordinator(
    private val settingsStore: SettingsStore,
    private val historyRepository: HistoryRepository,
    private val extractor: AudioExtractor,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val storageManager: StorageManager? = null,
    interruptedFormat: OutputFormat? = null,
) {
    private val stateMutex = Mutex()
    private val slotReserved = AtomicBoolean(false)
    private var activeTaskId: String? = null
    private var activeJob: Job? = null
    private var activeCancelFlag: AtomicBoolean? = null

    private val _uiState = MutableStateFlow<ExtractionUiState>(
        if (interruptedFormat != null) {
            ExtractionUiState.Failure(
                spec = TaskSpec(
                    taskId = UUID.randomUUID().toString(),
                    inputUriString = "",
                    sourceDisplayName = "",
                    outputFormat = interruptedFormat,
                ),
                errorType = ExtractionErrorType.INTERRUPTED,
            )
        } else {
            ExtractionUiState.Idle
        },
    )
    val uiState: StateFlow<ExtractionUiState> = _uiState.asStateFlow()

    fun isBusy(): Boolean = slotReserved.get() || _uiState.value is ExtractionUiState.Running

    /**
     * Starts an extraction for [inputUriString] using the currently persisted extraction settings.
     * Atomically reserves the single-task slot before suspending on DataStore so concurrent
     * intents can never slip into the cold-start load window.
     */
    suspend fun startExtraction(
        inputUriString: String,
        sourceDisplayName: String,
        preferredTrackIndex: Int? = null,
        trimStartMs: Long? = null,
        trimEndMs: Long? = null,
        volumeBoostOverride: VolumeBoostMode? = null,
        fadeModeOverride: FadeMode? = null,
    ): StartTaskResult {
        if (!slotReserved.compareAndSet(false, true)) {
            return StartTaskResult.BUSY
        }
        var launched = false
        try {
            val snapshot = settingsStore.awaitExtractionSettings()
            val effectiveSnapshot = snapshot.copy(
                volumeBoost = volumeBoostOverride ?: snapshot.volumeBoost,
                fadeMode = fadeModeOverride ?: snapshot.fadeMode,
            )
            val spec = TaskSpec(
                taskId = UUID.randomUUID().toString(),
                inputUriString = inputUriString,
                sourceDisplayName = sourceDisplayName,
                outputFormat = effectiveSnapshot.outputFormat,
                preset = effectiveSnapshot.toEncodingPreset(),
                preferredTrackIndex = preferredTrackIndex,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
            )
            val res = launchReservedSpecs(listOf(spec))
            launched = (res == StartTaskResult.STARTED)
            return res
        } finally {
            if (!launched) {
                slotReserved.set(false)
            }
        }
    }

    /**
     * Sequentially extracts a batch of `(uriString, displayName)` inputs using a single locked
     * settings snapshot captured at batch start.
     */
    suspend fun startBatchExtraction(
        items: List<Pair<String, String>>,
    ): StartTaskResult {
        if (items.isEmpty()) return StartTaskResult.BUSY
        if (!slotReserved.compareAndSet(false, true)) {
            return StartTaskResult.BUSY
        }
        var launched = false
        try {
            val snapshot = settingsStore.awaitExtractionSettings()
            val preset = snapshot.toEncodingPreset()
            val specs = items.map { (uri, name) ->
                TaskSpec(
                    taskId = UUID.randomUUID().toString(),
                    inputUriString = uri,
                    sourceDisplayName = name,
                    outputFormat = snapshot.outputFormat,
                    preset = preset,
                )
            }
            val res = launchReservedSpecs(specs)
            launched = (res == StartTaskResult.STARTED)
            return res
        } finally {
            if (!launched) {
                slotReserved.set(false)
            }
        }
    }

    /**
     * Retries the last failed task using its exact locked [OutputFormat] and [EncodingPreset].
     */
    suspend fun retryLastFailed(): StartTaskResult {
        if (!slotReserved.compareAndSet(false, true)) {
            return StartTaskResult.BUSY
        }
        var launched = false
        try {
            val failed = _uiState.value as? ExtractionUiState.Failure ?: return StartTaskResult.BUSY
            if (failed.spec.inputUriString.isBlank()) return StartTaskResult.BUSY
            val retrySpec = failed.spec.copy(taskId = UUID.randomUUID().toString())
            val res = launchReservedSpecs(listOf(retrySpec))
            launched = (res == StartTaskResult.STARTED)
            return res
        } finally {
            if (!launched) {
                slotReserved.set(false)
            }
        }
    }

    private suspend fun launchReservedSpecs(specs: List<TaskSpec>): StartTaskResult {
        val firstSpec = specs.first()
        val cancelFlag = AtomicBoolean(false)
        val job = stateMutex.withLock {
            if (activeTaskId != null) {
                return StartTaskResult.BUSY
            }
            activeTaskId = firstSpec.taskId
            activeCancelFlag = cancelFlag
            _uiState.value = ExtractionUiState.Running(
                spec = firstSpec,
                stage = ExtractionStage.PREPARING,
                progressPercent = null,
                isCancelling = false,
                queueIndex = 1,
                queueTotal = specs.size,
            )
            scope.launch(start = CoroutineStart.LAZY) {
                if (specs.size == 1) {
                    runSingleTask(firstSpec, cancelFlag)
                } else {
                    runBatchTasks(specs, cancelFlag)
                }
            }.also { activeJob = it }
        }
        job.invokeOnCompletion {
            // Safety net if the parent scope or lazy job was cancelled before runTask entered its try/catch.
            val current = _uiState.value
            if (current is ExtractionUiState.Running && activeTaskId != null) {
                scope.launch(NonCancellable) { finalizeCancelledByAnchor(firstSpec.taskId, current.spec) }
            }
        }
        job.start()
        return StartTaskResult.STARTED
    }

    private suspend fun runSingleTask(spec: TaskSpec, cancelFlag: AtomicBoolean) {
        var producedRecord: AudioRecord? = null
        try {
            val record = withContext(ioDispatcher) {
                storageManager?.markTaskActive(spec.outputFormat)
                extractor.extract(
                    spec = spec,
                    isCancelled = { cancelFlag.get() },
                    onStageProgress = { stage, pct ->
                        updateProgressIfActive(spec.taskId, stage, pct)
                    },
                ).also { producedRecord = it }
            }
            withContext(NonCancellable) {
                completeTask(spec, record, batchCompletedCount = 1)
            }
        } catch (_: InterruptedException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedRecord)
                finalizeCancelled(spec)
            }
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedRecord)
                finalizeCancelled(spec)
            }
        } catch (e: ExtractionException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedRecord)
                finalizeFailure(spec, e.errorType, e.message)
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedRecord)
                finalizeFailure(spec, ExtractionErrorType.UNKNOWN, e.javaClass.simpleName)
            }
        }
    }

    private suspend fun runBatchTasks(specs: List<TaskSpec>, cancelFlag: AtomicBoolean) {
        val batchAnchorId = specs.first().taskId
        var lastSpec = specs.first()
        var lastRecord: AudioRecord? = null
        val completedRecords = mutableListOf<AudioRecord>()
        var completedCount = 0
        var failedCount = 0
        var lastFailureSpec: TaskSpec? = null
        var lastFailureType: ExtractionErrorType? = null
        var lastFailureDetail: String? = null
        var producedForCurrent: AudioRecord? = null
        try {
            withContext(ioDispatcher) {
                storageManager?.markTaskActive(lastSpec.outputFormat)
            }
            for ((idx, spec) in specs.withIndex()) {
                if (cancelFlag.get()) throw CancellationException("Batch cancelled")
                lastSpec = spec
                producedForCurrent = null
                _uiState.update { current ->
                    if (current is ExtractionUiState.Running && activeTaskId == batchAnchorId && !current.isCancelling) {
                        current.copy(
                            spec = spec,
                            stage = ExtractionStage.PREPARING,
                            progressPercent = null,
                            queueIndex = idx + 1,
                            queueTotal = specs.size,
                        )
                    } else {
                        current
                    }
                }
                try {
                    val record = withContext(ioDispatcher) {
                        extractor.extract(
                            spec = spec,
                            isCancelled = { cancelFlag.get() },
                            onStageProgress = { stage, pct ->
                                updateProgressIfActive(spec.taskId, stage, pct)
                            },
                        ).also { producedForCurrent = it }
                    }
                    withContext(NonCancellable) {
                        if (cancelFlag.get()) {
                            cleanupUnneededRecord(record)
                            throw CancellationException("Batch cancelled before commit")
                        }
                        try {
                            withContext(ioDispatcher) { historyRepository.addRecord(record) }
                        } catch (saveErr: Exception) {
                            cleanupUnneededRecord(record)
                            producedForCurrent = null
                            throw ExtractionException(
                                ExtractionErrorType.SAVE_FAILED,
                                saveErr.javaClass.simpleName,
                                saveErr,
                            )
                        }
                        lastRecord = record
                        completedRecords.add(record)
                        producedForCurrent = null
                        completedCount++
                    }
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ExtractionException) {
                    withContext(NonCancellable) {
                        cleanupUnneededRecord(producedForCurrent)
                        producedForCurrent = null
                    }
                    if (cancelFlag.get()) throw CancellationException("Batch cancelled during item")
                    if (e.errorType == ExtractionErrorType.INSUFFICIENT_STORAGE ||
                        e.errorType == ExtractionErrorType.SAVE_FAILED
                    ) {
                        throw e
                    }
                    failedCount++
                    lastFailureSpec = spec
                    lastFailureType = e.errorType
                    lastFailureDetail = e.message
                } catch (e: Throwable) {
                    withContext(NonCancellable) {
                        cleanupUnneededRecord(producedForCurrent)
                        producedForCurrent = null
                    }
                    if (cancelFlag.get()) throw CancellationException("Batch cancelled during item")
                    failedCount++
                    lastFailureSpec = spec
                    lastFailureType = ExtractionErrorType.UNKNOWN
                    lastFailureDetail = e.javaClass.simpleName
                }
            }
            withContext(NonCancellable) {
                stateMutex.withLock {
                    if (activeTaskId != batchAnchorId || activeCancelFlag?.get() == true) {
                        if (activeTaskId == batchAnchorId) finishLocked(ExtractionUiState.Cancelled(lastSpec))
                    } else if (lastRecord != null) {
                        finishLocked(
                            ExtractionUiState.Success(
                                record = lastRecord!!,
                                batchCompletedCount = completedCount,
                                batchFailedCount = failedCount,
                                batchRecords = completedRecords.toList(),
                            ),
                        )
                    } else {
                        finishLocked(
                            ExtractionUiState.Failure(
                                spec = lastFailureSpec ?: lastSpec,
                                errorType = lastFailureType ?: ExtractionErrorType.UNKNOWN,
                                detailMessage = lastFailureDetail,
                            ),
                        )
                    }
                }
            }
        } catch (_: InterruptedException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedForCurrent)
                finalizeCancelledByAnchor(batchAnchorId, lastSpec)
            }
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedForCurrent)
                finalizeCancelledByAnchor(batchAnchorId, lastSpec)
            }
        } catch (e: ExtractionException) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedForCurrent)
                finalizeFailureByAnchor(batchAnchorId, lastSpec, e.errorType, e.message)
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                cleanupUnneededRecord(producedForCurrent)
                finalizeFailureByAnchor(batchAnchorId, lastSpec, ExtractionErrorType.UNKNOWN, e.javaClass.simpleName)
            }
        }
    }

    suspend fun cancelCurrentTask() {
        val jobToCancel = stateMutex.withLock {
            if (activeTaskId == null) return
            activeCancelFlag?.set(true)
            _uiState.update { current ->
                if (current is ExtractionUiState.Running) {
                    current.copy(isCancelling = true)
                } else {
                    current
                }
            }
            activeJob
        }
        jobToCancel?.cancel()
    }

    suspend fun markCurrentResultSaved(recordId: String) {
        stateMutex.withLock {
            val current = _uiState.value
            if (current is ExtractionUiState.Success &&
                (current.record.id == recordId || current.batchRecords.any { it.id == recordId })
            ) {
                val updatedRecord = if (current.record.id == recordId) {
                    current.record.copy(isSaved = true)
                } else {
                    current.record
                }
                val updatedBatch = current.batchRecords.map { rec ->
                    if (rec.id == recordId) rec.copy(isSaved = true) else rec
                }
                _uiState.value = current.copy(record = updatedRecord, batchRecords = updatedBatch)
            }
        }
    }

    suspend fun onRecordRenamed(record: AudioRecord) {
        stateMutex.withLock {
            val current = _uiState.value
            if (current is ExtractionUiState.Success &&
                (current.record.id == record.id || current.batchRecords.any { it.id == record.id })
            ) {
                val updatedRecord = if (current.record.id == record.id) record else current.record
                val updatedBatch = current.batchRecords.map { rec ->
                    if (rec.id == record.id) record else rec
                }
                _uiState.value = current.copy(record = updatedRecord, batchRecords = updatedBatch)
            }
        }
    }

    suspend fun onRecordDeleted(recordId: String) {
        onRecordsDeleted(setOf(recordId))
    }

    suspend fun onRecordsDeleted(recordIds: Set<String>) {
        stateMutex.withLock {
            val current = _uiState.value
            if (current is ExtractionUiState.Success) {
                val remaining = current.batchRecords.filterNot { it.id in recordIds }
                if (remaining.isEmpty() && current.record.id in recordIds) {
                    _uiState.value = ExtractionUiState.Idle
                } else if (remaining.size != current.batchRecords.size) {
                    val nextPrimary = if (current.record.id in recordIds) remaining.last() else current.record
                    _uiState.value = current.copy(
                        record = nextPrimary,
                        batchRecords = remaining,
                        batchCompletedCount = remaining.size,
                    )
                }
            }
        }
    }

    /**
     * Dismisses a terminal [ExtractionUiState.Failure] or [ExtractionUiState.Cancelled] banner
     * back to [ExtractionUiState.Idle] without affecting any active running task.
     */
    suspend fun dismissTerminalAlert() {
        stateMutex.withLock {
            if (activeTaskId == null &&
                (_uiState.value is ExtractionUiState.Failure || _uiState.value is ExtractionUiState.Cancelled)
            ) {
                _uiState.value = ExtractionUiState.Idle
            }
        }
    }

    private fun updateProgressIfActive(taskId: String, stage: ExtractionStage, pct: Int?) {
        _uiState.update { current ->
            if (current is ExtractionUiState.Running && current.spec.taskId == taskId && !current.isCancelling) {
                current.copy(stage = stage, progressPercent = pct)
            } else {
                current
            }
        }
    }

    private suspend fun completeTask(
        spec: TaskSpec,
        record: AudioRecord,
        batchCompletedCount: Int = 1,
    ) {
        stateMutex.withLock {
            if (activeTaskId != spec.taskId || activeCancelFlag?.get() == true) {
                cleanupUnneededRecord(record)
                if (activeTaskId == spec.taskId) finishLocked(ExtractionUiState.Cancelled(spec))
                return
            }
            try {
                withContext(ioDispatcher) { historyRepository.addRecord(record) }
                finishLocked(ExtractionUiState.Success(record, batchCompletedCount = batchCompletedCount))
            } catch (e: Exception) {
                cleanupUnneededRecord(record)
                finishLocked(
                    ExtractionUiState.Failure(spec, ExtractionErrorType.SAVE_FAILED, e.javaClass.simpleName),
                )
            }
        }
    }

    private suspend fun finishLocked(finalState: ExtractionUiState) {
        activeTaskId = null
        activeJob = null
        activeCancelFlag = null
        if (storageManager != null) {
            withContext(ioDispatcher) {
                storageManager.clearTaskActive()
            }
        }
        _uiState.value = finalState
        slotReserved.set(false)
    }

    private fun cleanupUnneededRecord(record: AudioRecord?) {
        if (record == null) return
        historyRepository.getFileForRecord(record).let { file ->
            if (file.exists()) runCatching { file.delete() }
        }
    }

    private suspend fun finalizeCancelled(spec: TaskSpec) {
        finalizeCancelledByAnchor(spec.taskId, spec)
    }

    private suspend fun finalizeCancelledByAnchor(anchorId: String, spec: TaskSpec) {
        stateMutex.withLock {
            if (activeTaskId == anchorId) {
                finishLocked(ExtractionUiState.Cancelled(spec))
            }
        }
    }

    private suspend fun finalizeFailure(
        spec: TaskSpec,
        errorType: ExtractionErrorType,
        detail: String?,
    ) {
        finalizeFailureByAnchor(spec.taskId, spec, errorType, detail)
    }

    private suspend fun finalizeFailureByAnchor(
        anchorId: String,
        spec: TaskSpec,
        errorType: ExtractionErrorType,
        detail: String?,
    ) {
        stateMutex.withLock {
            if (activeTaskId == anchorId) {
                val cancelled = activeCancelFlag?.get() == true
                finishLocked(
                    if (cancelled) {
                        ExtractionUiState.Cancelled(spec)
                    } else {
                        ExtractionUiState.Failure(spec, errorType, detail)
                    },
                )
            }
        }
    }
}
