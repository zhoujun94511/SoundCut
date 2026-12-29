package com.soundcut.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.soundcut.app.export.ExportShareHelper
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.i18n.ProvideAppI18n
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.ui.AppShell
import com.soundcut.app.ui.BrandLottieSplashScreen
import com.soundcut.app.ui.BrandWelcomeScreen
import com.soundcut.app.ui.MainViewModel
import com.soundcut.app.ui.UiMessageEvent
import com.soundcut.app.ui.notice.AppNoticeType
import com.soundcut.app.ui.notice.LocalAppNoticeController
import com.soundcut.app.ui.notice.rememberAppNoticeController
import com.soundcut.app.ui.theme.AudioExtractorTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var incomingShareCount by mutableIntStateOf(0)
    private var exportLogJob: Job? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.startExtractionFromUri(uri)
        }
    }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            if (!viewModel.isTaskActive()) retainDocumentGrant(uri)
            viewModel.startExtractionFromUri(uri)
        }
    }

    private val openAdvancedDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            if (!viewModel.isTaskActive()) retainDocumentGrant(uri)
            viewModel.inspectUriForAdvancedExtract(uri)
        }
    }

    private val openMultipleDocumentsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            if (!viewModel.isTaskActive()) retainDocumentGrants(uris)
            if (uris.size > 1) maybeRequestNotificationPermissionForBatch()
            viewModel.startBatchExtractionFromUris(uris)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // Non-blocking: foreground extraction continues regardless of notification permission grant
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val destUri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        viewModel.completePendingSave(destUri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        val isLauncherEntry = savedInstanceState == null &&
            intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true

        var startupPrefsReady by mutableStateOf(!isLauncherEntry)
        var systemSplashDismissed by mutableStateOf(!isLauncherEntry)

        // Hold OS SplashScreen briefly (~30ms) while DataStore resolves locale/theme/onboarding so Frame 1 never flashes
        splashScreen.setKeepOnScreenCondition { isLauncherEntry && !startupPrefsReady }
        splashScreen.setOnExitAnimationListener { screen ->
            screen.remove()
            systemSplashDismissed = true
        }

        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        // Only consume initial share intent on fresh launch, never on configuration change recreation
        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val isDark = when (uiState.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                onDispose {}
            }

            var showSplash by rememberSaveable { mutableStateOf(isLauncherEntry) }
            var onboardingDone by rememberSaveable { mutableStateOf(!isLauncherEntry) }
            var onboardingLoaded by rememberSaveable { mutableStateOf(!isLauncherEntry) }

            // If a share intent arrives while splash/welcome is visible, jump straight into AppShell
            LaunchedEffect(incomingShareCount) {
                if (incomingShareCount > 0) {
                    startupPrefsReady = true
                    systemSplashDismissed = true
                    showSplash = false
                    onboardingDone = true
                    onboardingLoaded = true
                }
            }

            LaunchedEffect(Unit) {
                if (!onboardingLoaded) {
                    onboardingDone = viewModel.awaitStartupPreferences()
                    onboardingLoaded = true
                    startupPrefsReady = true
                    // Fallback in case OS skips OnExitAnimationListener (e.g. pre-Android 12 or warm window)
                    delay(200L)
                    systemSplashDismissed = true
                }
            }

            ProvideAppI18n(language = uiState.appLanguage) {
                AudioExtractorTheme(darkTheme = isDark) {
                    val noticeController = rememberAppNoticeController()

                    LaunchedEffect(noticeController) {
                        viewModel.events.collect { event ->
                            when (event) {
                                is UiMessageEvent.ShowNotice -> {
                                    noticeController.show(
                                        message = event.message,
                                        type = event.type,
                                    )
                                }
                            }
                        }
                    }

                    val activeStage = when {
                        showSplash || !onboardingLoaded -> 0
                        !onboardingDone -> 1
                        else -> 2
                    }

                    AnimatedContent(
                        targetState = activeStage,
                        transitionSpec = {
                            fadeIn(tween(260)) togetherWith fadeOut(tween(180))
                        },
                        label = "rootLaunchStage",
                    ) { stage ->
                        when (stage) {
                            0 -> {
                                BrandLottieSplashScreen(
                                    readyToAnimate = systemSplashDismissed && onboardingLoaded,
                                    holdDurationMs = if (!onboardingDone) 3000L else 2400L,
                                    onFinished = { showSplash = false },
                                    onSkip = {
                                        if (onboardingLoaded) {
                                            showSplash = false
                                        }
                                    },
                                )
                            }

                            1 -> {
                                BrandWelcomeScreen(
                                    onToggleLanguage = {
                                        val next = if (AppI18n.isChineseActive(this@MainActivity, uiState.appLanguage)) {
                                            AppLanguage.EN
                                        } else {
                                            AppLanguage.ZH_CN
                                        }
                                        viewModel.setAppLanguage(next)
                                    },
                                    onFinishOnboarding = {
                                        onboardingDone = true
                                        viewModel.completeOnboarding()
                                    },
                                )
                            }

                            else -> {
                            CompositionLocalProvider(LocalAppNoticeController provides noticeController) {
                                AppShell(
                                    uiState = uiState,
                                    noticeController = noticeController,
                                    incomingShareCount = incomingShareCount,
                                    onSelectFormat = viewModel::setOutputFormat,
                                    onSelectQuality = viewModel::setQualityPreset,
                                    onSelectChannelMode = viewModel::setChannelMode,
                                    onSelectVolumeBoost = viewModel::setVolumeBoost,
                                    onSelectFadeMode = viewModel::setFadeMode,
                                    onSelectLanguage = viewModel::setAppLanguage,
                                    onSelectTheme = viewModel::setThemePreference,
                                    onRequestPicker = {
                                        if (viewModel.isTaskActive()) {
                                            viewModel.notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
                                            false
                                        } else {
                                            true
                                        }
                                    },
                                    onPickFromGallery = ::launchGalleryPickerWithFallback,
                                    onPickFromFiles = ::launchFilePicker,
                                    onPickAdvanced = ::launchAdvancedFilePicker,
                                    onPickBatch = ::launchBatchFilePicker,
                                    onDismissInspection = viewModel::dismissInspection,
                                    onToggleTrimPreview = viewModel::toggleTrimPreview,
                                    onConfirmAdvancedExtraction = viewModel::startAdvancedExtraction,
                                    onCancelExtraction = viewModel::cancelExtraction,
                                    onRetryExtraction = viewModel::retryLastFailed,
                                    onDismissExtractionStatus = viewModel::dismissExtractionAlert,
                                    onTogglePlay = viewModel::togglePlayPause,
                                    onReplay = viewModel::replay,
                                    onSeek = viewModel::seekTo,
                                    onSeekRelative = viewModel::seekRelative,
                                    onCycleSpeed = viewModel::cyclePlaybackSpeed,
                                    onStopPlayback = viewModel::stopPlayback,
                                    onSaveRecord = ::launchSaveDocument,
                                    onQuickSaveMusic = { rec -> viewModel.quickSaveToMusic(rec, ::launchSaveDocument) },
                                    onRenameRecord = viewModel::renameRecord,
                                    onShareRecord = ::launchShareRecord,
                                    onDeleteRecord = viewModel::deleteRecord,
                                    onBatchQuickSaveMusic = viewModel::batchQuickSaveToMusic,
                                    onBatchShareRecords = ::launchBatchShareRecords,
                                    onBatchDeleteRecords = viewModel::deleteRecords,
                                    onCleanExportedCopies = viewModel::cleanExportedLocalCopies,
                                    onClearTempAndLogs = viewModel::clearTempCacheAndLogs,
                                    onExportDiagnosticLog = ::launchExportDiagnosticLog,
                                )
                            }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppI18n.onSystemConfigurationChanged(this, viewModel.appLanguage.value)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.pausePlayback()
    }

    private fun retainDocumentGrant(uri: Uri) {
        retainDocumentGrants(listOf(uri))
    }

    private fun retainDocumentGrants(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val keepSet = uris.toSet()
        runCatching {
            contentResolver.persistedUriPermissions
                .filter { it.uri !in keepSet && it.isReadPermission }
                .forEach {
                    runCatching {
                        contentResolver.releasePersistableUriPermission(
                            it.uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                }
            uris.forEach { uri ->
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
        }
    }

    private fun launchGalleryPickerWithFallback() {
        val available = photoPickerAvailabilityOverride
            ?: ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)
        if (!available) {
            viewModel.notifyMessage(R.string.photo_picker_fallback, AppNoticeType.WARNING)
            launchFilePicker()
            return
        }
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
            )
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.photo_picker_fallback, AppNoticeType.WARNING)
            launchFilePicker()
        }
    }

    private fun launchFilePicker() {
        try {
            openDocumentLauncher.launch(VIDEO_PICKER_MIMES)
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
        }
    }

    private fun launchAdvancedFilePicker() {
        try {
            openAdvancedDocumentLauncher.launch(VIDEO_PICKER_MIMES)
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
        }
    }

    private fun launchBatchFilePicker() {
        try {
            openMultipleDocumentsLauncher.launch(VIDEO_PICKER_MIMES)
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
        }
    }

    private fun maybeRequestNotificationPermissionForBatch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return
        lifecycleScope.launch {
            if (viewModel.consumeNotificationPermissionPrompt()) {
                runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    private fun launchSaveDocument(record: AudioRecord) {
        val sourceFile = viewModel.getFileForRecord(record)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            viewModel.notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
            return
        }
        viewModel.pendingSaveRecordId = record.id
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = record.format.mimeType
            putExtra(Intent.EXTRA_TITLE, record.displayFileName)
        }
        try {
            createDocumentLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            viewModel.pendingSaveRecordId = null
            viewModel.notifyMessage(R.string.error_save_failed, AppNoticeType.ERROR)
        }
    }

    private fun launchShareRecord(record: AudioRecord) {
        val sourceFile = viewModel.getFileForRecord(record)
        val shareIntent = ExportShareHelper.createShareIntent(
            context = this,
            record = record,
            sourceFile = sourceFile,
            chooserTitle = AppI18n.getString(this, R.string.share_chooser_title),
        )
        if (shareIntent == null) {
            viewModel.notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
            return
        }
        try {
            startActivity(shareIntent)
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.no_share_target, AppNoticeType.WARNING)
        }
    }

    private fun launchBatchShareRecords(records: List<AudioRecord>) {
        val items = records.map { rec -> rec to viewModel.getFileForRecord(rec) }
        val shareIntent = ExportShareHelper.createBatchShareIntent(
            context = this,
            items = items,
            chooserTitle = AppI18n.getString(this, R.string.share_chooser_title),
        )
        if (shareIntent == null) {
            viewModel.notifyMessage(R.string.file_missing_error, AppNoticeType.ERROR)
            return
        }
        try {
            startActivity(shareIntent)
        } catch (_: ActivityNotFoundException) {
            viewModel.notifyMessage(R.string.no_share_target, AppNoticeType.WARNING)
        }
    }

    private fun launchExportDiagnosticLog() {
        if (exportLogJob?.isActive == true) return
        viewModel.notifyMessage(R.string.log_export_running, AppNoticeType.INFO)
        exportLogJob = lifecycleScope.launch {
            val logFile = viewModel.prepareDiagnosticLogFile()
            if (logFile == null) {
                viewModel.notifyMessage(R.string.log_export_failed, AppNoticeType.ERROR)
                return@launch
            }
            val shareIntent = ExportShareHelper.createDiagnosticShareIntent(
                context = this@MainActivity,
                logFile = logFile,
                chooserTitle = AppI18n.getString(this@MainActivity, R.string.log_export_share_title),
            )
            if (shareIntent == null) {
                viewModel.notifyMessage(R.string.log_export_failed, AppNoticeType.ERROR)
                return@launch
            }
            try {
                startActivity(shareIntent)
            } catch (_: ActivityNotFoundException) {
                viewModel.notifyMessage(R.string.no_share_target, AppNoticeType.WARNING)
            }
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_SEND) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        val alreadyConsumed = runCatching {
            val consumed = intent.getBooleanExtra(EXTRA_SHARE_CONSUMED, false)
            if (!consumed) {
                intent.putExtra(EXTRA_SHARE_CONSUMED, true)
            }
            consumed
        }.getOrElse {
            viewModel.notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
            return
        }
        if (alreadyConsumed) return
        val uri = extractStreamUri(intent)
        if (uri == null || !isAllowedIncomingShareUri(uri)) {
            viewModel.notifyMessage(R.string.error_input_read_failed, AppNoticeType.ERROR)
            return
        }
        incomingShareCount++
        viewModel.startExtractionFromUri(uri)
    }

    private fun isAllowedIncomingShareUri(uri: Uri): Boolean {
        return isAllowedShareUriParts(uri.scheme, uri.authority, packageName)
    }

    private fun extractStreamUri(intent: Intent): Uri? {
        return runCatching {
            val fromExtra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            if (fromExtra != null) return@runCatching fromExtra
            val clip = intent.clipData
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).uri
            } else {
                null
            }
        }.getOrNull()
    }

    companion object {
        private const val EXTRA_SHARE_CONSUMED = "com.soundcut.app.extra.SHARE_CONSUMED"
        private val VIDEO_PICKER_MIMES = arrayOf(
            "video/*",
            "application/mp4",
            "application/x-matroska",
            "application/webm",
            "application/ogg",
        )

        /** Test hook for verifying the gallery fallback path. */
        @Volatile
        var photoPickerAvailabilityOverride: Boolean? = null

        internal fun isAllowedShareUriParts(
            scheme: String?,
            authority: String?,
            ownPackageName: String,
        ): Boolean {
            if (!scheme.equals("content", ignoreCase = true)) return false
            if (authority.isNullOrBlank()) return false
            val normalizedAuthority = authority.substringAfterLast('@')
            val ownAuthority = "$ownPackageName.fileprovider"
            return !normalizedAuthority.equals(ownAuthority, ignoreCase = true)
        }
    }
}
