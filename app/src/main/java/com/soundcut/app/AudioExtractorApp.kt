package com.soundcut.app

import android.app.Application
import com.soundcut.app.data.AppLogger
import com.soundcut.app.data.DataStoreSettingsRepository
import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.StorageManager
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.media.AndroidAudioExtractionEngine
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.service.ExtractionForegroundService
import com.soundcut.app.task.ExtractionTaskCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AudioExtractorApp : Application() {

    lateinit var storageManager: StorageManager
        private set

    lateinit var settingsRepository: DataStoreSettingsRepository
        private set

    lateinit var historyRepository: HistoryRepository
        private set

    lateinit var extractionEngine: AndroidAudioExtractionEngine
        private set

    /** Process-wide coordinator so every entry point shares one single-task slot. */
    lateinit var coordinator: ExtractionTaskCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        storageManager = StorageManager(filesDir)
        AppI18n.applyLanguage(this, AppLanguage.DEFAULT, syncSystemLocaleManager = false)
        AppLogger.init(
            directory = storageManager.logsDir,
            versionName = BuildConfig.VERSION_NAME,
            verboseCompiled = BuildConfig.LOG_VERBOSE_COMPILED,
        )
        val cleaned = storageManager.cleanupOrphanedTempFiles()
        if (cleaned > 0) {
            AppLogger.info("startup_temp_cleanup", "removed=$cleaned")
        }
        val interrupted = storageManager.consumeInterruptedTask()
        settingsRepository = DataStoreSettingsRepository(this)
        historyRepository = HistoryRepository(storageManager)
        if (historyRepository.loadedCleanly) {
            val orphans = storageManager.cleanupUnrecordedOutputs(
                historyRepository.records.value.map { it.internalFileName }.toSet(),
            )
            if (interrupted != null || orphans > 0) {
                AppLogger.info(
                    "startup_storage_reconcile",
                    "interrupted=${interrupted != null} orphans=$orphans",
                )
            }
        }
        extractionEngine = AndroidAudioExtractionEngine(this, storageManager)
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        coordinator = ExtractionTaskCoordinator(
            settingsStore = settingsRepository,
            historyRepository = historyRepository,
            extractor = extractionEngine,
            scope = appScope,
            storageManager = storageManager,
            interruptedFormat = interrupted,
        )
        appScope.launch {
            coordinator.uiState
                .map { it is ExtractionUiState.Running }
                .distinctUntilChanged()
                .collect { isRunning ->
                    if (isRunning) {
                        ExtractionForegroundService.startIfAllowed(this@AudioExtractorApp)
                    }
                }
        }
    }
}
