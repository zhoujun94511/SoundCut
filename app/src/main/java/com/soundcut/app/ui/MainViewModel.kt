package com.soundcut.app.ui

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.soundcut.app.AudioExtractorApp
import com.soundcut.app.R
import com.soundcut.app.data.AppLogger
import com.soundcut.app.data.PrivateStorageStats
import com.soundcut.app.export.ExportShareHelper
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.i18n.UiText
import com.soundcut.app.media.MediaInputHelper
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.MediaInspectionResult
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.model.VolumeBoostMode
import com.soundcut.app.playback.AudioPreviewPlayer
import com.soundcut.app.playback.PlaybackUiState
import com.soundcut.app.task.StartTaskResult
import com.soundcut.app.ui.notice.AppNoticeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

sealed interface UiMessageEvent {
    data class ShowNotice(
        val message: UiText,
        val type: AppNoticeType = AppNoticeType.INFO,
    ) : UiMessageEvent
}

@Immutable
data class AppUiState(
    val outputFormat: OutputFormat? = null,
    val qualityPreset: AudioQualityPreset = AudioQualityPreset.DEFAULT,
    val channelMode: ChannelModePreference = ChannelModePreference.DEFAULT,
    val volumeBoost: VolumeBoostMode = VolumeBoostMode.DEFAULT,
    val fadeMode: FadeMode = FadeMode.DEFAULT,
    val appLanguage: AppLanguage = AppLanguage.DEFAULT,
    val themePreference: ThemePreference = ThemePreference.DEFAULT,
    val extractionState: ExtractionUiState = ExtractionUiState.Idle,
    val historyRecords: List<AudioRecord> = emptyList(),
    val playbackState: PlaybackUiState = PlaybackUiState(),
    val pendingInspection: MediaInspectionResult? = null,
    val storageStats: PrivateStorageStats = PrivateStorageStats(0L, 0, 0L),
)

class MainViewModel(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {
    private val app = application as AudioExtractorApp

    private val coordinator = app.coordinator
    private val previewPlayer = AudioPreviewPlayer(app)

    private val optimisticFormat = MutableStateFlow<OutputFormat?>(null)
    private val optimisticLanguage = MutableStateFlow<AppLanguage?>(null)

    /** Null until the persisted setting has been loaded from DataStore. */
    val outputFormat: StateFlow<OutputFormat?> = combine(
        app.settingsRepository.outputFormat.onEach { persisted ->
            if (optimisticFormat.value == persisted) {
                optimisticFormat.value = null
            }
        },
        optimisticFormat,
    ) { persisted, pending ->
        pending ?: persisted
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    val appLanguage: StateFlow<AppLanguage> = combine(
        app.settingsRepository.appLanguage.onEach { persisted ->
            if (optimisticLanguage.value == persisted) {
                optimisticLanguage.value = null
            }
        },
        optimisticLanguage,
    ) { persisted, pending ->
        pending ?: persisted
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppI18n.activeLanguage,
        )

    val qualityPreset: StateFlow<AudioQualityPreset> = app.settingsRepository.qualityPreset
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AudioQualityPreset.DEFAULT,
        )

    val channelMode: StateFlow<ChannelModePreference> = app.settingsRepository.channelMode
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ChannelModePreference.DEFAULT,
        )

    val volumeBoost: StateFlow<VolumeBoostMode> = app.settingsRepository.volumeBoost
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = VolumeBoostMode.DEFAULT,
        )

    val fadeMode: StateFlow<FadeMode> = app.settingsRepository.fadeMode
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = FadeMode.DEFAULT,
        )

    val themePreference: StateFlow<ThemePreference> = app.settingsRepository.themePreference
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ThemePreference.DEFAULT,
        )

    val extractionState: StateFlow<ExtractionUiState> = coordinator.uiState
    val historyRecords: StateFlow<List<AudioRecord>> = app.historyRepository.records
    val playbackState: StateFlow<PlaybackUiState> = previewPlayer.state

    private val _pendingInspection = MutableStateFlow<MediaInspectionResult?>(null)
    val pendingInspection: StateFlow<MediaInspectionResult?> = _pendingInspection.asStateFlow()

    private val _storageStats = MutableStateFlow(PrivateStorageStats(0L, 0, 0L))
    val storageStats: StateFlow<PrivateStorageStats> = _storageStats.asStateFlow()

    private val settingsTupleFlow = combine(
        outputFormat,
        qualityPreset,
        channelMode,
        volumeBoost,
        fadeMode,
    ) { fmt, qual, ch, boost, fade ->
        SettingsSlice(fmt, qual, ch, boost, fade)
    }

    private val chromeTupleFlow = combine(
        appLanguage,
        themePreference,
        pendingInspection,
        _storageStats,
    ) { lang, theme, insp, stats ->
        ChromeSlice(lang, theme, insp, stats)
    }

    /** Unified immutable UI state tree consumed by [AppShell] for high Compose skippability. */
    val uiState: StateFlow<AppUiState> = combine(
        settingsTupleFlow,
        chromeTupleFlow,
        extractionState,
        historyRecords,
        playbackState,
    ) { settings, chrome, extraction, history, playback ->
        AppUiState(
            outputFormat = settings.outputFormat,
            qualityPreset = settings.qualityPreset,
            channelMode = settings.channelMode,
            volumeBoost = settings.volumeBoost,
            fadeMode = settings.fadeMode,
            appLanguage = chrome.appLanguage,
            themePreference = chrome.themePreference,
            extractionState = extraction,
            historyRecords = history,
            playbackState = playback,
            pendingInspection = chrome.pendingInspection,
            storageStats = chrome.storageStats,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppUiState(),
    )

    private data class SettingsSlice(
        val outputFormat: OutputFormat?,
        val qualityPreset: AudioQualityPreset,
        val channelMode: ChannelModePreference,
        val volumeBoost: VolumeBoostMode,
        val fadeMode: FadeMode,
    )

    private data class ChromeSlice(
        val appLanguage: AppLanguage,
        val themePreference: ThemePreference,
        val pendingInspection: MediaInspectionResult?,
        val storageStats: PrivateStorageStats,
    )

    private val _events = Channel<UiMessageEvent>(Channel.BUFFERED)
    val events: Flow<UiMessageEvent> = _events.receiveAsFlow()

    private val pendingStart = AtomicBoolean(false)
    private val inspectingMedia = AtomicBoolean(false)
    private val fileOpMutex = Mutex()

    init {
        refreshStorageStats()
        viewModelScope.launch {
            historyRecords.collect {
                refreshStorageStats()
            }
        }
        viewModelScope.launch {
            val saved = app.settingsRepository.awaitAppLanguage()
            val systemOverride = AppI18n.readSystemPerAppLanguage(app)
            val initial = if (systemOverride != null && systemOverride != AppLanguage.SYSTEM && systemOverride != saved) {
                app.settingsRepository.setAppLanguage(systemOverride)
                systemOverride
            } else {
                saved
            }
            AppI18n.applyLanguage(app, initial, syncSystemLocaleManager = false)

            app.settingsRepository.appLanguage.distinctUntilChanged().collect { lang ->
                AppI18n.applyLanguage(app, lang, syncSystemLocaleManager = false)
            }
        }
        viewModelScope.launch {
            previewPlayer.state.map { it.errorOccurred }.distinctUntilChanged().collect { failed ->
                if (failed) notifyMessage(R.string.playback_error, AppNoticeType.ERROR)
            }
        }
        viewModelScope.launch {
            var previous: ExtractionUiState = extractionState.value
            extractionState.collect { current ->
                if (previous is ExtractionUiState.Running) {
                    when (current) {
                        is ExtractionUiState.Success -> {
                            if (current.batchFailedCount > 0) {
                                notifyMessage(
                                    R.string.notice_batch_partial_complete,
                                    AppNoticeType.WARNING,
                                    current.batchCompletedCount,
                                    current.batchFailedCount,
                                )
                            } else {
                                notifyMessage(
                                    R.string.notice_extracted_format,
                                    AppNoticeType.SUCCESS,
                                    current.record.format.displayLabel,
                                )
                            }
                        }
                        is ExtractionUiState.Failure -> {
                            notifyMessage(
                                errorNoticeRes(current.errorType),
                                AppNoticeType.ERROR,
                            )
                        }
                        else -> Unit
                    }
                }
                previous = current
            }
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _storageStats.value = app.storageManager.computeStorageStats()
        }
    }

    @StringRes
    private fun errorNoticeRes(type: ExtractionErrorType): Int = when (type) {
        ExtractionErrorType.NO_AUDIO_TRACK -> R.string.error_no_audio_track
        ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT -> R.string.error_unsupported_audio
        ExtractionErrorType.INPUT_READ_FAILED -> R.string.error_input_read_failed
        ExtractionErrorType.PERMISSION_EXPIRED -> R.string.error_permission_expired
        ExtractionErrorType.INSUFFICIENT_STORAGE -> R.string.error_insufficient_storage
        ExtractionErrorType.ENCODING_FAILED -> R.string.error_encoding_failed
        ExtractionErrorType.SAVE_FAILED -> R.string.error_save_failed
        ExtractionErrorType.INTERRUPTED -> R.string.error_interrupted
        ExtractionErrorType.UNKNOWN -> R.string.error_unknown
    }

    fun setOutputFormat(format: OutputFormat) {
        if (outputFormat.value == format) return
        optimisticFormat.value = format
        viewModelScope.launch {
            app.settingsRepository.setOutputFormat(format)
        }
    }

    fun setQualityPreset(preset: AudioQualityPreset) {
        viewModelScope.launch {
            app.settingsRepository.setQualityPreset(preset)
        }
    }

    fun setChannelMode(mode: ChannelModePreference) {
        viewModelScope.launch {
            app.settingsRepository.setChannelMode(mode)
        }
    }

    fun setVolumeBoost(mode: VolumeBoostMode) {
        viewModelScope.launch {
            app.settingsRepository.setVolumeBoost(mode)
        }
    }

    fun setFadeMode(mode: FadeMode) {
        viewModelScope.launch {
            app.settingsRepository.setFadeMode(mode)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        optimisticLanguage.value = language
        // Apply immediately on main thread so all screens, bottom sheets, and dialogs recompose in 0ms
        AppI18n.applyLanguage(app, language, syncSystemLocaleManager = true)
        viewModelScope.launch {
            app.settingsRepository.setAppLanguage(language)
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch {
            app.settingsRepository.setThemePreference(theme)
        }
    }

    suspend fun awaitOnboardingCompleted(): Boolean =
        app.settingsRepository.awaitOnboardingCompleted()

    suspend fun awaitStartupPreferences(): Boolean {
        val savedLang = app.settingsRepository.awaitAppLanguage()
        val systemOverride = AppI18n.readSystemPerAppLanguage(app)
        val effectiveLang = if (systemOverride != null && systemOverride != AppLanguage.SYSTEM && systemOverride != savedLang) {
            systemOverride
        } else {
            savedLang
        }
        AppI18n.applyLanguage(app, effectiveLang, syncSystemLocaleManager = false)
        return app.settingsRepository.awaitOnboardingCompleted()
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            app.settingsRepository.setOnboardingCompleted(true)
        }
    }

    /** Returns true at most once across app installs so batch notification permission is never re-prompted. */
    suspend fun consumeNotificationPermissionPrompt(): Boolean {
        if (app.settingsRepository.awaitNotificationPermissionPrompted()) return false
        app.settingsRepository.setNotificationPermissionPrompted(true)
        return true
    }

    fun inspectUriForAdvancedExtract(uri: Uri) {
        if (isTaskActive() || !inspectingMedia.compareAndSet(false, true)) {
            notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            return
        }
        viewModelScope.launch {
            try {
                val inspected = runCatching {
                    withContext(Dispatchers.IO) {
                        app.extractionEngine.inspectMedia(uri.toString())
                    }
                }.getOrNull()
                if (inspected == null) {
                    notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
                } else if (inspected.tracks.none { it.usable }) {
                    notifyMessage(R.string.error_no_audio_track, AppNoticeType.ERROR)
                } else {
                    _pendingInspection.value = inspected
                }
            } finally {
                inspectingMedia.set(false)
            }
        }
    }

    fun dismissInspection() {
        previewPlayer.stopIfPlaying(AudioPreviewPlayer.TRIM_PREVIEW_ID)
        _pendingInspection.value = null
    }

    fun toggleTrimPreview(uriString: String, trimStartMs: Long, trimEndMs: Long) {
        previewPlayer.toggleTrimPreview(uriString, trimStartMs, trimEndMs)
    }

    fun startAdvancedExtraction(
        uriString: String,
        displayName: String,
        preferredTrackIndex: Int?,
        trimStartMs: Long?,
        trimEndMs: Long?,
        volumeBoostOverride: VolumeBoostMode?,
        fadeModeOverride: FadeMode? = null,
    ) {
        previewPlayer.stopIfPlaying(AudioPreviewPlayer.TRIM_PREVIEW_ID)
        _pendingInspection.value = null
        if (isTaskActive() || !pendingStart.compareAndSet(false, true)) {
            notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            return
        }
        viewModelScope.launch {
            try {
                val result = coordinator.startExtraction(
                    inputUriString = uriString,
                    sourceDisplayName = displayName,
                    preferredTrackIndex = preferredTrackIndex,
                    trimStartMs = trimStartMs,
                    trimEndMs = trimEndMs,
                    volumeBoostOverride = volumeBoostOverride,
                    fadeModeOverride = fadeModeOverride,
                )
                if (result == StartTaskResult.BUSY) {
                    notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
                }
            } finally {
                pendingStart.set(false)
            }
        }
    }

    fun startBatchExtractionFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            startExtractionFromUri(uris.first())
            return
        }
        if (isTaskActive() || !pendingStart.compareAndSet(false, true)) {
            notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            return
        }
        viewModelScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        val meta = MediaInputHelper.queryMetadata(app.contentResolver, uri)
                        uri.toString() to meta.displayName
                    }
                }
                val result = coordinator.startBatchExtraction(items)
                if (result == StartTaskResult.BUSY) {
                    notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
                }
            } finally {
                pendingStart.set(false)
            }
        }
    }

    fun isTaskActive(): Boolean = pendingStart.get() || inspectingMedia.get() || coordinator.isBusy()

    fun startExtractionFromUri(uri: Uri) {
        if (isTaskActive() || !pendingStart.compareAndSet(false, true)) {
            notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            return
        }
        viewModelScope.launch {
            try {
                val metadata = withContext(Dispatchers.IO) {
                    MediaInputHelper.queryMetadata(app.contentResolver, uri)
                }
                val result = coordinator.startExtraction(
                    inputUriString = uri.toString(),
                    sourceDisplayName = metadata.displayName,
                )
                if (result == StartTaskResult.BUSY) {
                    notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
                }
            } finally {
                pendingStart.set(false)
            }
        }
    }

    fun retryLastFailed() {
        if (isTaskActive() || !pendingStart.compareAndSet(false, true)) {
            notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            return
        }
        viewModelScope.launch {
            try {
                val result = coordinator.retryLastFailed()
                if (result == StartTaskResult.BUSY) {
                    notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
                }
            } finally {
                pendingStart.set(false)
            }
        }
    }

    fun cancelExtraction() {
        viewModelScope.launch {
            coordinator.cancelCurrentTask()
        }
    }

    fun dismissExtractionAlert() {
        viewModelScope.launch {
            coordinator.dismissTerminalAlert()
        }
    }

    fun togglePlayPause(record: AudioRecord) {
        val file = app.historyRepository.getFileForRecord(record)
        val ok = previewPlayer.togglePlayPause(record.id, file, record.durationMs, record.format.mimeType)
        if (!ok) notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
    }

    fun replay(record: AudioRecord) {
        val file = app.historyRepository.getFileForRecord(record)
        val ok = previewPlayer.replay(record.id, file, record.durationMs, record.format.mimeType)
        if (!ok) notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
    }

    fun seekTo(recordId: String, positionMs: Long) {
        previewPlayer.seekTo(recordId, positionMs)
    }

    fun seekRelative(recordId: String, deltaMs: Long) {
        previewPlayer.seekRelative(recordId, deltaMs)
    }

    fun cyclePlaybackSpeed() {
        previewPlayer.cyclePlaybackSpeed()
    }

    fun pausePlayback() {
        previewPlayer.pause()
    }

    fun stopPlayback() {
        previewPlayer.stop()
    }

    var pendingSaveRecordId: String?
        get() = savedState[KEY_PENDING_SAVE]
        set(value) {
            savedState[KEY_PENDING_SAVE] = value
        }

    fun completePendingSave(destinationUri: Uri?) {
        val recordId = pendingSaveRecordId ?: return
        pendingSaveRecordId = null
        val record = app.historyRepository.findById(recordId)
        if (record == null) {
            notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
            return
        }
        saveRecordToUri(record, destinationUri)
    }

    fun saveRecordToUri(record: AudioRecord, destinationUri: Uri?) {
        if (destinationUri == null) {
            notifyMessage(R.string.save_cancelled, AppNoticeType.INFO)
            return
        }
        viewModelScope.launch {
            fileOpMutex.withLock {
                val file = app.historyRepository.getFileForRecord(record)
                val result = withContext(Dispatchers.IO) {
                    ExportShareHelper.copyToDestinationUri(app, file, destinationUri)
                }
                if (result.isSuccess) {
                    withContext(Dispatchers.IO) { app.historyRepository.markSaved(record.id) }
                    coordinator.markCurrentResultSaved(record.id)
                    notifyMessage(R.string.save_success, AppNoticeType.SUCCESS)
                } else {
                    notifyMessage(R.string.error_save_failed, AppNoticeType.ERROR)
                }
            }
        }
    }

    /** Zero-permission one-tap save into public `Music/SoundCut/` on Android 10+. */
    fun quickSaveToMusic(record: AudioRecord, onFallbackSaf: (AudioRecord) -> Unit) {
        if (!ExportShareHelper.supportsZeroPermissionMusicSave) {
            onFallbackSaf(record)
            return
        }
        viewModelScope.launch {
            fileOpMutex.withLock {
                val file = app.historyRepository.getFileForRecord(record)
                if (!file.exists() || file.length() <= 0L) {
                    notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
                    return@withLock
                }
                val result = withContext(Dispatchers.IO) {
                    ExportShareHelper.saveToSystemMusicLibrary(app, record, file)
                }
                if (result.isSuccess) {
                    withContext(Dispatchers.IO) { app.historyRepository.markSaved(record.id) }
                    coordinator.markCurrentResultSaved(record.id)
                    notifyMessage(R.string.quick_save_music_success, AppNoticeType.SUCCESS)
                } else {
                    notifyMessage(R.string.error_save_failed, AppNoticeType.ERROR)
                }
            }
        }
    }

    fun batchQuickSaveToMusic(records: List<AudioRecord>) {
        if (records.isEmpty() || !ExportShareHelper.supportsZeroPermissionMusicSave) return
        viewModelScope.launch {
            fileOpMutex.withLock {
                val savedIds = mutableSetOf<String>()
                withContext(Dispatchers.IO) {
                    for (rec in records) {
                        val file = app.historyRepository.getFileForRecord(rec)
                        if (file.exists() && file.length() > 0L) {
                            if (ExportShareHelper.saveToSystemMusicLibrary(app, rec, file).isSuccess) {
                                savedIds.add(rec.id)
                            }
                        }
                    }
                    if (savedIds.isNotEmpty()) {
                        app.historyRepository.markAllSaved(savedIds)
                    }
                }
                if (savedIds.isNotEmpty()) {
                    savedIds.forEach { coordinator.markCurrentResultSaved(it) }
                    notifyMessage(R.string.batch_quick_save_success, AppNoticeType.SUCCESS, savedIds.size)
                } else {
                    notifyMessage(R.string.error_save_failed, AppNoticeType.ERROR)
                }
            }
        }
    }

    fun renameRecord(record: AudioRecord, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            fileOpMutex.withLock {
                val updated = withContext(Dispatchers.IO) {
                    app.historyRepository.renameRecord(record.id, newName)
                }
                if (updated != null) {
                    coordinator.onRecordRenamed(updated)
                    notifyMessage(R.string.rename_success, AppNoticeType.SUCCESS)
                }
            }
        }
    }

    fun getFileForRecord(record: AudioRecord): File {
        return app.historyRepository.getFileForRecord(record)
    }

    fun deleteRecord(record: AudioRecord) {
        previewPlayer.stopIfPlaying(record.id)
        viewModelScope.launch {
            fileOpMutex.withLock {
                withContext(Dispatchers.IO) { app.historyRepository.deleteRecord(record.id) }
                coordinator.onRecordDeleted(record.id)
                refreshStorageStats()
                notifyMessage(R.string.delete_success, AppNoticeType.SUCCESS)
            }
        }
    }

    fun deleteRecords(records: List<AudioRecord>) {
        if (records.isEmpty()) return
        val ids = records.map { it.id }.toSet()
        previewPlayer.stopIfPlayingAny(ids)
        viewModelScope.launch {
            fileOpMutex.withLock {
                val count = withContext(Dispatchers.IO) {
                    app.historyRepository.deleteRecords(ids)
                }
                coordinator.onRecordsDeleted(ids)
                refreshStorageStats()
                if (count > 0) {
                    notifyMessage(R.string.batch_delete_success, AppNoticeType.SUCCESS, count)
                }
            }
        }
    }

    fun cleanExportedLocalCopies() {
        viewModelScope.launch {
            fileOpMutex.withLock {
                val savedIds = historyRecords.value.filter { it.isSaved }.map { it.id }.toSet()
                if (savedIds.isEmpty()) {
                    notifyMessage(R.string.settings_clean_exported_empty, AppNoticeType.INFO)
                    return@withLock
                }
                previewPlayer.stopIfPlayingAny(savedIds)
                val removedIds = withContext(Dispatchers.IO) {
                    app.historyRepository.deleteSavedCopies()
                }
                coordinator.onRecordsDeleted(removedIds.toSet())
                refreshStorageStats()
                notifyMessage(R.string.settings_clean_exported_done, AppNoticeType.SUCCESS, removedIds.size)
            }
        }
    }

    fun clearTempCacheAndLogs() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.storageManager.clearTempAndLogs(isTaskRunning = isTaskActive())
            }
            refreshStorageStats()
            notifyMessage(R.string.settings_clear_temp_done, AppNoticeType.SUCCESS)
        }
    }

    suspend fun prepareDiagnosticLogFile(): File? = withContext(Dispatchers.IO) {
        AppLogger.buildExportFile()
    }

    fun notifyMessage(
        @StringRes messageResId: Int,
        type: AppNoticeType = AppNoticeType.INFO,
        vararg args: Any,
    ) {
        _events.trySend(UiMessageEvent.ShowNotice(UiText.of(messageResId, *args), type))
    }

    override fun onCleared() {
        super.onCleared()
        previewPlayer.release()
    }

    private companion object {
        const val KEY_PENDING_SAVE = "pending_save_record_id"
    }
}
