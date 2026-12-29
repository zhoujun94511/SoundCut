package com.soundcut.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.EncodingPreset
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.model.VolumeBoostMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

private val Context.audioExtractorDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "audio_extractor_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class ExtractionSettingsSnapshot(
    val outputFormat: OutputFormat,
    val qualityPreset: AudioQualityPreset = AudioQualityPreset.DEFAULT,
    val channelMode: ChannelModePreference = ChannelModePreference.DEFAULT,
    val volumeBoost: VolumeBoostMode = VolumeBoostMode.DEFAULT,
    val fadeMode: FadeMode = FadeMode.DEFAULT,
) {
    fun toEncodingPreset(): EncodingPreset = outputFormat.defaultPreset(
        quality = qualityPreset,
        channelMode = channelMode,
        volumeBoost = volumeBoost,
        fadeMode = fadeMode,
    )
}

interface SettingsStore {
    val outputFormat: Flow<OutputFormat>
    val qualityPreset: Flow<AudioQualityPreset>
        get() = flowOf(AudioQualityPreset.DEFAULT)
    val channelMode: Flow<ChannelModePreference>
        get() = flowOf(ChannelModePreference.DEFAULT)
    val volumeBoost: Flow<VolumeBoostMode>
        get() = flowOf(VolumeBoostMode.DEFAULT)
    val fadeMode: Flow<FadeMode>
        get() = flowOf(FadeMode.DEFAULT)
    val appLanguage: Flow<AppLanguage>
        get() = flowOf(AppLanguage.DEFAULT)
    val themePreference: Flow<ThemePreference>
        get() = flowOf(ThemePreference.DEFAULT)
    val onboardingCompleted: Flow<Boolean>
        get() = flowOf(true)

    suspend fun awaitCurrentFormat(): OutputFormat
    suspend fun awaitExtractionSettings(): ExtractionSettingsSnapshot {
        return ExtractionSettingsSnapshot(outputFormat = awaitCurrentFormat())
    }

    suspend fun setOutputFormat(format: OutputFormat)
    suspend fun setQualityPreset(preset: AudioQualityPreset) {}
    suspend fun setChannelMode(mode: ChannelModePreference) {}
    suspend fun setVolumeBoost(mode: VolumeBoostMode) {}
    suspend fun setFadeMode(mode: FadeMode) {}
    suspend fun setAppLanguage(language: AppLanguage) {}
    suspend fun setThemePreference(theme: ThemePreference) {}
    suspend fun setOnboardingCompleted(completed: Boolean) {}
    suspend fun awaitNotificationPermissionPrompted(): Boolean = true
    suspend fun setNotificationPermissionPrompted(prompted: Boolean) {}
}

class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : SettingsStore {

    constructor(context: Context) : this(context.applicationContext.audioExtractorDataStore)

    private val safePrefsFlow: Flow<Preferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }

    override val outputFormat: Flow<OutputFormat> = safePrefsFlow.map { prefs ->
        OutputFormat.fromStorageKey(prefs[KEY_OUTPUT_FORMAT])
    }

    override val qualityPreset: Flow<AudioQualityPreset> = safePrefsFlow.map { prefs ->
        AudioQualityPreset.fromStorageKey(prefs[KEY_QUALITY_PRESET])
    }

    override val channelMode: Flow<ChannelModePreference> = safePrefsFlow.map { prefs ->
        ChannelModePreference.fromStorageKey(prefs[KEY_CHANNEL_MODE])
    }

    override val volumeBoost: Flow<VolumeBoostMode> = safePrefsFlow.map { prefs ->
        VolumeBoostMode.fromStorageKey(prefs[KEY_VOLUME_BOOST])
    }

    override val fadeMode: Flow<FadeMode> = safePrefsFlow.map { prefs ->
        FadeMode.fromStorageKey(prefs[KEY_FADE_MODE])
    }

    override val appLanguage: Flow<AppLanguage> = safePrefsFlow.map { prefs ->
        AppLanguage.fromStorageKey(prefs[KEY_APP_LANGUAGE])
    }

    override val themePreference: Flow<ThemePreference> = safePrefsFlow.map { prefs ->
        ThemePreference.fromStorageKey(prefs[KEY_THEME_PREFERENCE])
    }

    override val onboardingCompleted: Flow<Boolean> = safePrefsFlow.map { prefs ->
        prefs[KEY_ONBOARDING_COMPLETED] ?: false
    }

    private val writeMutex = Mutex()

    override suspend fun awaitCurrentFormat(): OutputFormat {
        // Wait for any in-flight settings write so a task never snapshots a stale format.
        writeMutex.withLock { }
        return outputFormat.first()
    }

    override suspend fun awaitExtractionSettings(): ExtractionSettingsSnapshot {
        writeMutex.withLock { }
        val prefs = safePrefsFlow.first()
        return ExtractionSettingsSnapshot(
            outputFormat = OutputFormat.fromStorageKey(prefs[KEY_OUTPUT_FORMAT]),
            qualityPreset = AudioQualityPreset.fromStorageKey(prefs[KEY_QUALITY_PRESET]),
            channelMode = ChannelModePreference.fromStorageKey(prefs[KEY_CHANNEL_MODE]),
            volumeBoost = VolumeBoostMode.fromStorageKey(prefs[KEY_VOLUME_BOOST]),
            fadeMode = FadeMode.fromStorageKey(prefs[KEY_FADE_MODE]),
        )
    }

    suspend fun awaitAppLanguage(): AppLanguage {
        writeMutex.withLock { }
        return appLanguage.first()
    }

    suspend fun awaitOnboardingCompleted(): Boolean {
        writeMutex.withLock { }
        return onboardingCompleted.first()
    }

    override suspend fun awaitNotificationPermissionPrompted(): Boolean {
        writeMutex.withLock { }
        return safePrefsFlow.first()[KEY_NOTIFICATION_PROMPTED] ?: false
    }

    private suspend fun safeEdit(transform: (MutablePreferences) -> Unit) {
        writeMutex.withLock {
            try {
                dataStore.edit { prefs -> transform(prefs) }
            } catch (e: IOException) {
                AppLogger.warn("settings_write_failed", "reason=${e.javaClass.simpleName}")
            }
        }
    }

    override suspend fun setOutputFormat(format: OutputFormat) {
        safeEdit { prefs ->
            prefs[KEY_OUTPUT_FORMAT] = format.storageKey
        }
    }

    override suspend fun setQualityPreset(preset: AudioQualityPreset) {
        safeEdit { prefs ->
            prefs[KEY_QUALITY_PRESET] = preset.storageKey
        }
    }

    override suspend fun setChannelMode(mode: ChannelModePreference) {
        safeEdit { prefs ->
            prefs[KEY_CHANNEL_MODE] = mode.storageKey
        }
    }

    override suspend fun setVolumeBoost(mode: VolumeBoostMode) {
        safeEdit { prefs ->
            prefs[KEY_VOLUME_BOOST] = mode.storageKey
        }
    }

    override suspend fun setFadeMode(mode: FadeMode) {
        safeEdit { prefs ->
            prefs[KEY_FADE_MODE] = mode.storageKey
        }
    }

    override suspend fun setAppLanguage(language: AppLanguage) {
        safeEdit { prefs ->
            prefs[KEY_APP_LANGUAGE] = language.storageKey
        }
    }

    override suspend fun setThemePreference(theme: ThemePreference) {
        safeEdit { prefs ->
            prefs[KEY_THEME_PREFERENCE] = theme.storageKey
        }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        safeEdit { prefs ->
            prefs[KEY_ONBOARDING_COMPLETED] = completed
        }
    }

    override suspend fun setNotificationPermissionPrompted(prompted: Boolean) {
        safeEdit { prefs ->
            prefs[KEY_NOTIFICATION_PROMPTED] = prompted
        }
    }

    companion object {
        private val KEY_OUTPUT_FORMAT = stringPreferencesKey("output_format")
        private val KEY_QUALITY_PRESET = stringPreferencesKey("quality_preset")
        private val KEY_CHANNEL_MODE = stringPreferencesKey("channel_mode")
        private val KEY_VOLUME_BOOST = stringPreferencesKey("volume_boost")
        private val KEY_FADE_MODE = stringPreferencesKey("fade_mode")
        private val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        private val KEY_THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_NOTIFICATION_PROMPTED = booleanPreferencesKey("notification_permission_prompted")
    }
}
