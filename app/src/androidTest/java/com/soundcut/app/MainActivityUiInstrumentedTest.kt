package com.soundcut.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.ui.MainViewModel
import com.soundcut.app.ui.notice.AppNoticeType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityUiInstrumentedTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: AudioExtractorApp = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var monitor: Instrumentation.ActivityMonitor? = null

    @Before
    fun setUp() {
        resetApp()
    }

    @After
    fun tearDown() {
        monitor?.let { instrumentation.removeMonitor(it) }
        MainActivity.photoPickerAvailabilityOverride = null
        resetApp()
    }

    private fun resetApp() = runBlocking {
        app.coordinator.cancelCurrentTask()
        val deadline = System.currentTimeMillis() + 10_000
        while (app.coordinator.isBusy() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        app.historyRepository.records.value.forEach {
            app.historyRepository.deleteRecord(it.id)
            app.coordinator.onRecordDeleted(it.id)
        }
        app.settingsRepository.setOutputFormat(OutputFormat.M4A)
        app.settingsRepository.setAppLanguage(AppLanguage.SYSTEM)
        app.settingsRepository.setThemePreference(ThemePreference.SYSTEM)
        app.settingsRepository.setOnboardingCompleted(true)
        AppI18n.applyLanguage(app, AppLanguage.SYSTEM, syncSystemLocaleManager = true)
    }

    private fun setFormat(format: OutputFormat) = runBlocking { app.settingsRepository.setOutputFormat(format) }

    private fun shareIntent(name: String) = Intent(app, MainActivity::class.java).apply {
        action = Intent.ACTION_SEND
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, TestSamples.uri(name))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun waitForTag(tag: String, timeout: Long = 30_000) {
        composeRule.waitUntil(timeout) { composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun dismissNoticeIfShown() {
        if (composeRule.onAllNodesWithTag("app_notice_dismiss").fetchSemanticsNodes().isNotEmpty()) {
            runCatching { composeRule.onNodeWithTag("app_notice_dismiss").performClick() }
        }
        composeRule.waitUntil(4_000) {
            composeRule.onAllNodesWithTag("app_notice_banner").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun waitForRecords(count: Int): List<AudioRecord> {
        composeRule.waitUntil(40_000) { app.historyRepository.records.value.size >= count }
        composeRule.waitForIdle()
        return app.historyRepository.records.value
    }

    private fun stubActivityResult(result: Uri?, seen: MutableList<Intent>) {
        monitor?.let { instrumentation.removeMonitor(it) }
        monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.packageName == app.packageName) return null
                seen += intent
                return if (result == null) {
                    Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                } else {
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(result))
                }
            }
        }.also { instrumentation.addMonitor(it) }
    }

    private fun waitReady(format: OutputFormat) {
        composeRule.waitUntil(10_000) {
            runCatching { composeRule.onNodeWithTag("format_chip_${format.storageKey}").assertIsSelected() }.isSuccess
        }
    }

    @Test
    fun homePickerSheetShowsBothGalleryAndFileEntriesAndSettingsSync() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitReady(OutputFormat.M4A)
            composeRule.onNodeWithTag("format_chip_MP3").performClick()
            waitReady(OutputFormat.MP3)
            composeRule.onNodeWithTag("settings_button").performClick()
            composeRule.onNodeWithTag("settings_quality_HIGH").assertIsDisplayed().assertIsSelected()
            composeRule.onNodeWithTag("tab_extract").performClick()
            composeRule.onNodeWithTag("select_video_button").performClick()
            composeRule.onNodeWithTag("pick_from_gallery_button").assertIsDisplayed()
            composeRule.onNodeWithTag("pick_from_files_button").assertIsDisplayed()
        }
        assertEquals(OutputFormat.MP3, runBlocking { app.settingsRepository.awaitCurrentFormat() })
    }

    @Test
    fun pickerMatrixStartsImmediatelyWithSelectedFormat() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitReady(OutputFormat.M4A)
            var count = 0
            for (entry in listOf("pick_from_gallery_button", "pick_from_files_button")) {
                for (format in OutputFormat.supportedEntries()) {
                    val seen = mutableListOf<Intent>()
                    stubActivityResult(TestSamples.uri("sample_aac_stereo.mp4"), seen)
                    composeRule.onNodeWithTag("format_chip_${format.storageKey}").performClick()
                    waitReady(format)
                    composeRule.onNodeWithTag("select_video_button").performClick()
                    composeRule.onNodeWithTag(entry).performClick()
                    val latest = waitForRecords(++count).first()
                    assertEquals(format, latest.format)
                    assertTrue(latest.displayFileName.endsWith(".${format.extension}"))
                    val launched = seen.single()
                    if (entry == "pick_from_files_button") {
                        assertEquals(Intent.ACTION_OPEN_DOCUMENT, launched.action)
                    } else {
                        assertEquals("video/*", launched.type)
                    }
                    val audio = DecodedAudio.decode(app.historyRepository.getFileForRecord(latest))
                    assertTrue(audio.frames > 0)
                }
            }
        }
    }

    @Test
    fun cancelledPickerCreatesNoTaskAndGalleryFallsBack() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitReady(OutputFormat.M4A)
            val before = app.coordinator.uiState.value
            val seen = mutableListOf<Intent>()
            stubActivityResult(null, seen)
            MainActivity.photoPickerAvailabilityOverride = false
            composeRule.onNodeWithTag("select_video_button").performClick()
            composeRule.onNodeWithTag("pick_from_gallery_button").performClick()
            composeRule.waitUntil(5_000) { seen.isNotEmpty() }
            composeRule.waitForIdle()
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, seen.single().action)
            assertEquals(before, app.coordinator.uiState.value)
            assertTrue(app.historyRepository.records.value.isEmpty())
        }
    }

    @Test
    fun shareIntentUsesPersistedFormatOnColdAndWarmStart() {
        for (format in OutputFormat.supportedEntries()) {
            resetApp()
            setFormat(format)
            ActivityScenario.launch<MainActivity>(shareIntent("sample_aac_stereo.mp4")).use { scenario ->
                waitForTag("latest_result_card")
                assertEquals(format, waitForRecords(1).first().format)
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, shareIntent("sample_mov_aac.mov"))
                }
                val records = waitForRecords(2)
                assertEquals(format, records.first().format)
                assertEquals("sample_mov_aac.${format.extension}", records.first().displayFileName)
            }
        }
    }

    @Test
    fun runningTaskSurvivesRecreationAndKeepsLockedFormat() {
        setFormat(OutputFormat.MP3)
        ActivityScenario.launch<MainActivity>(shareIntent("sample_large_30s.mp4")).use { scenario ->
            val deadline = System.currentTimeMillis() + 10_000
            while (app.coordinator.uiState.value !is ExtractionUiState.Running && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue("Expected Running state", app.coordinator.uiState.value is ExtractionUiState.Running)
            // Send duplicate request immediately while task 1 is still active -> must be rejected
            scenario.onActivity { instrumentation.callActivityOnNewIntent(it, shareIntent("sample_short.mp4")) }
            // Change setting to M4A while task 1 is still running -> must not affect task 1
            composeRule.onNodeWithTag("format_chip_M4A").performClick()
            // Simulate configuration change (recreate) and brief backgrounding (CREATED -> RESUMED)
            scenario.recreate()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            val records = waitForRecords(1)
            Thread.sleep(1_000)
            assertEquals(1, app.historyRepository.records.value.size)
            assertEquals(OutputFormat.MP3, records.first().format)
            assertEquals("sample_large_30s.mp3", records.first().displayFileName)
            // Next task picks up the new M4A setting
            scenario.onActivity { instrumentation.callActivityOnNewIntent(it, shareIntent("sample_short.mp4")) }
            assertEquals(OutputFormat.M4A, waitForRecords(2).first().format)
        }
    }

    @Test
    fun cancelAndErrorStatesAreShown() {
        setFormat(OutputFormat.MP3)
        ActivityScenario.launch<MainActivity>(shareIntent("sample_large_30s.mp4")).use { scenario ->
            waitForTag("cancel_task_button")
            composeRule.onNodeWithTag("cancel_task_button").performClick()
            waitForTag("cancelled_card")
            assertTrue(app.historyRepository.records.value.isEmpty())
            assertEquals(0, app.storageManager.tempDir.listFiles()?.size ?: 0)

            scenario.onActivity { instrumentation.callActivityOnNewIntent(it, shareIntent("sample_no_audio.mp4")) }
            waitForTag("failure_card")
            composeRule.onNodeWithTag("reselect_button").assertIsDisplayed()
            assertTrue(app.coordinator.uiState.value is ExtractionUiState.Failure)

            // Tapping the 'x' close button on the failure banner dismisses it back to Idle
            composeRule.onNodeWithTag("inline_notice_dismiss").performClick()
            composeRule.waitUntil(3_000) {
                app.coordinator.uiState.value == ExtractionUiState.Idle
            }
            assertTrue(composeRule.onAllNodesWithTag("failure_card").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun saveSurvivesRecreationAndMarksRecordSaved() {
        ActivityScenario.launch<MainActivity>(shareIntent("sample_short.mp4")).use { scenario ->
            waitForTag("latest_result_card")
            dismissNoticeIfShown()
            val seen = mutableListOf<Intent>()
            stubActivityResult(null, seen)
            composeRule.onNodeWithTag("latest_save_button").performScrollTo().performClick()
            composeRule.waitUntil(5_000) { seen.isNotEmpty() }
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, seen.single().action)
            assertEquals("audio/mp4", seen.single().type)
            composeRule.waitForIdle()
            assertTrue(!app.historyRepository.records.value.first().isSaved)

            scenario.recreate()
            waitForTag("latest_result_card")
            dismissNoticeIfShown()
            val dest = SampleProvider.uri("out", "ui_saved.m4a")
            stubActivityResult(dest, mutableListOf())
            composeRule.onNodeWithTag("latest_save_button").performScrollTo().performClick()
            composeRule.waitUntil(10_000) { app.historyRepository.records.value.first().isSaved }
        }
    }

    @Test
    fun previewPlaysBothFormats() {
        for (format in OutputFormat.supportedEntries()) {
            resetApp()
            setFormat(format)
            ActivityScenario.launch<MainActivity>(shareIntent("sample_aac_stereo.mp4")).use { scenario ->
                waitForTag("latest_result_card")
                lateinit var vm: com.soundcut.app.ui.MainViewModel
                scenario.onActivity { vm = androidx.lifecycle.ViewModelProvider(it)[com.soundcut.app.ui.MainViewModel::class.java] }
                composeRule.onNodeWithTag("playback_toggle").performClick()
                composeRule.waitUntil(10_000) { vm.playbackState.value.isPlaying }
                composeRule.waitUntil(10_000) { vm.playbackState.value.positionMs > 300 }
                composeRule.onAllNodesWithTag("playback_toggle")[0].performClick()
                composeRule.waitUntil(5_000) { !vm.playbackState.value.isPlaying }
                assertTrue(!vm.playbackState.value.errorOccurred)
            }
        }
    }

    @Test
    fun languageAndThemeSegmentedControlsSwitchLiveInSettings() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitReady(OutputFormat.M4A)
            var initialActivityHash = 0
            scenario.onActivity { initialActivityHash = System.identityHashCode(it) }

            composeRule.onNodeWithTag("settings_button").performClick()

            // Switch to Simplified Chinese inside Settings — must NOT recreate Activity (zero screen flash)
            composeRule.onNodeWithTag("settings_language_ZH_CN").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                runCatching { composeRule.onNodeWithText("音频设置").assertIsDisplayed() }.isSuccess
            }
            scenario.onActivity {
                assertEquals("Switching to ZH_CN must not recreate MainActivity", initialActivityHash, System.identityHashCode(it))
            }

            composeRule.onNodeWithTag("settings_theme_DARK").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                runCatching { composeRule.onNodeWithTag("settings_theme_DARK").assertIsSelected() }.isSuccess
            }

            // Switch to Extract Tab via Bottom Tab Bar and verify Chinese workbench text
            // AND verify ModalBottomSheet subcomposition renders Chinese (regression for Dialog LocalContext clobbering)
            composeRule.onNodeWithTag("tab_extract").performClick()
            composeRule.onNodeWithText("选择视频").assertIsDisplayed()
            composeRule.onNodeWithText("裁剪与选轨").assertIsDisplayed()
            composeRule.onNodeWithText("批量提取").assertIsDisplayed()
            composeRule.onNodeWithTag("select_video_button").performClick()
            composeRule.waitUntil(5_000) {
                runCatching { composeRule.onNodeWithText("选择视频来源").assertIsDisplayed() }.isSuccess
            }
            composeRule.onNodeWithText("从相册选择").assertIsDisplayed()
            composeRule.onNodeWithText("从文件选择").assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithTag("pick_advanced_button").fetchSemanticsNodes().isEmpty())
            assertTrue(composeRule.onAllNodesWithTag("pick_batch_button").fetchSemanticsNodes().isEmpty())
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            composeRule.waitForIdle()

            // Switch to Settings Tab -> English and verify live switch without Activity recreation
            composeRule.onNodeWithTag("settings_button").performClick()
            composeRule.onNodeWithTag("settings_language_EN").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                runCatching { composeRule.onNodeWithText("General").assertIsDisplayed() }.isSuccess
            }
            scenario.onActivity {
                assertEquals("Switching to EN must not recreate MainActivity", initialActivityHash, System.identityHashCode(it))
            }
            composeRule.onNodeWithTag("tab_extract").performClick()
            composeRule.onNodeWithText("Select Video").assertIsDisplayed()
            composeRule.onNodeWithTag("select_video_button").performClick()
            composeRule.waitUntil(5_000) {
                runCatching { composeRule.onNodeWithText("Choose Video Source").assertIsDisplayed() }.isSuccess
            }
            composeRule.onNodeWithText("Choose from Gallery").assertIsDisplayed()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        }
        assertEquals(AppLanguage.EN, runBlocking { app.settingsRepository.awaitAppLanguage() })
    }

    @Test
    fun threeTabNavigationSeparatesExtractLibraryAndSettings() {
        ActivityScenario.launch<MainActivity>(shareIntent("sample_short.mp4")).use { scenario ->
            waitForTag("latest_result_card")
            val m4aRec = waitForRecords(1).first()
            // Extract Tab must NOT render history_item_* list cards inline
            assertTrue(composeRule.onAllNodesWithTag("history_item_${m4aRec.id}").fetchSemanticsNodes().isEmpty())

            // Switch format to MP3 and run a second extraction
            composeRule.onNodeWithTag("format_chip_MP3").performClick()
            waitReady(OutputFormat.MP3)
            scenario.onActivity { instrumentation.callActivityOnNewIntent(it, shareIntent("sample_mov_aac.mov")) }
            val allRecords = waitForRecords(2)
            val mp3Rec = allRecords.first { it.format == OutputFormat.MP3 }

            // Switch to dedicated Library Tab (Tab 1)
            composeRule.onNodeWithTag("tab_library").performClick()
            waitForTag("history_item_${mp3Rec.id}")
            composeRule.onNodeWithTag("history_item_${m4aRec.id}").assertIsDisplayed()

            // Filter by M4A only in Library Tab
            composeRule.onNodeWithTag("library_filter_M4A").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("history_item_${m4aRec.id}").assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithTag("history_item_${mp3Rec.id}").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun appNoticeCapsuleRendersSemanticTypesAndPreemptsImmediately() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitReady(OutputFormat.M4A)
            lateinit var vm: MainViewModel
            scenario.onActivity {
                vm = androidx.lifecycle.ViewModelProvider(it)[MainViewModel::class.java]
            }

            // 1. Emit WARNING notice and verify semantic capsule renders
            vm.notifyMessage(R.string.task_busy_message, AppNoticeType.WARNING)
            waitForTag("app_notice_capsule_WARNING", timeout = 5_000)
            composeRule.onNodeWithTag("app_notice_capsule_WARNING").assertIsDisplayed()

            // 2. Immediately emit SUCCESS notice -> must preempt WARNING without 4s Snackbar queue delay
            vm.notifyMessage(R.string.save_success, AppNoticeType.SUCCESS)
            waitForTag("app_notice_capsule_SUCCESS", timeout = 1_500)
            composeRule.onNodeWithTag("app_notice_capsule_SUCCESS").assertIsDisplayed()

            // 3. Tap dismiss icon -> capsule disappears immediately
            composeRule.onNodeWithTag("app_notice_dismiss").performClick()
            composeRule.waitUntil(3_000) {
                composeRule.onAllNodesWithTag("app_notice_banner").fetchSemanticsNodes().isEmpty()
            }
        }
    }

    @Test
    fun largeFontDarkThemeSemanticsAndIdempotentShareGuardWorkCleanly() {
        // Apply 1.40x large font scale via system setting during test (restored in finally)
        val resolver = app.contentResolver
        val originalScale = runCatching {
            android.provider.Settings.System.getFloat(resolver, android.provider.Settings.System.FONT_SCALE, 1.0f)
        }.getOrDefault(1.0f)
        val uiAutomation = instrumentation.uiAutomation
        val changedScale = runCatching {
            uiAutomation.executeShellCommand("settings put system font_scale 1.35").close()
            true
        }.getOrDefault(false)

        try {
            val initialShare = shareIntent("sample_short.mp4")
            ActivityScenario.launch<MainActivity>(initialShare).use { scenario ->
                waitForTag("latest_result_card")
                assertEquals(1, waitForRecords(1).size)

                // Re-delivering the Activity's own already-consumed Intent instance must be ignored idempotently
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, activity.intent)
                }
                composeRule.waitForIdle()
                assertEquals(1, app.historyRepository.records.value.size)

                // Verify semantics & large-font responsive Settings segmented controls in Dark Theme + Chinese/English
                dismissNoticeIfShown()
                composeRule.onNodeWithTag("settings_button").performClick()
                composeRule.onNodeWithTag("settings_theme_DARK").performScrollTo().performClick()
                composeRule.waitUntil(5_000) {
                    runCatching { composeRule.onNodeWithTag("settings_theme_DARK").assertIsSelected() }.isSuccess
                }
                composeRule.onNodeWithTag("settings_language_ZH_CN").performScrollTo().performClick()
                composeRule.waitUntil(5_000) {
                    runCatching { composeRule.onNodeWithText("语言").performScrollTo().assertIsDisplayed() }.isSuccess
                }
                composeRule.onNodeWithTag("tab_library").performClick()
                val rec = app.historyRepository.records.value.first()
                waitForTag("history_item_${rec.id}")
                composeRule.onNodeWithTag("history_item_${rec.id}").assertIsDisplayed()
            }
        } finally {
            if (changedScale) {
                runCatching {
                    uiAutomation.executeShellCommand("settings put system font_scale $originalScale").close()
                }
            }
        }
    }
}
