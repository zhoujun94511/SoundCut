package com.soundcut.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.soundcut.app.BuildConfig
import com.soundcut.app.R
import com.soundcut.app.data.PrivateStorageStats
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.i18n.ProvideAppI18n
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.model.VolumeBoostMode
import com.soundcut.app.ui.theme.ExtractorTheme

/**
 * Tab 2 — Grouped Settings pane (hosted inside AppShell's unified TopAppBar + Bottom Bar).
 * Output format selection lives exclusively on the Home Workbench to avoid duplicate controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTabContent(
    selectedQuality: AudioQualityPreset,
    selectedChannelMode: ChannelModePreference,
    selectedVolumeBoost: VolumeBoostMode,
    selectedFadeMode: FadeMode = FadeMode.DEFAULT,
    selectedLanguage: AppLanguage,
    selectedTheme: ThemePreference,
    storageStats: PrivateStorageStats = PrivateStorageStats(0L, 0, 0L),
    onSelectQuality: (AudioQualityPreset) -> Unit,
    onSelectChannelMode: (ChannelModePreference) -> Unit,
    onSelectVolumeBoost: (VolumeBoostMode) -> Unit,
    onSelectFadeMode: (FadeMode) -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectTheme: (ThemePreference) -> Unit,
    onCleanExportedCopies: () -> Unit = {},
    onClearTempAndLogs: () -> Unit = {},
    onExportDiagnosticLog: () -> Unit = {},
) {
    val semantic = ExtractorTheme.semantic
    var showLicenseSheet by rememberSaveable { mutableStateOf(false) }
    val versionTapDetector = remember { MultiTapDetector(requiredTaps = 3, windowMs = 1_200L) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Section 1: Audio Settings (Quality / Channels / Volume / Fade)
        AppSectionHeader(title = AppI18n.s(R.string.settings_audio_params_section))

        AppSurfaceCard {
            val qualityOptions = AudioQualityPreset.entries.map { preset ->
                Triple(preset, AppI18n.s(preset.labelRes), "settings_quality_${preset.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_quality_title),
                options = qualityOptions,
                selected = selectedQuality,
                onSelect = onSelectQuality,
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val channelOptions = ChannelModePreference.entries.map { mode ->
                Triple(mode, AppI18n.s(mode.labelRes), "settings_channel_${mode.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_channel_title),
                options = channelOptions,
                selected = selectedChannelMode,
                onSelect = onSelectChannelMode,
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val boostOptions = VolumeBoostMode.entries.map { mode ->
                Triple(mode, AppI18n.s(mode.labelRes), "settings_boost_${mode.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_volume_boost_title),
                options = boostOptions,
                selected = selectedVolumeBoost,
                onSelect = onSelectVolumeBoost,
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val fadeOptions = FadeMode.entries.map { mode ->
                Triple(mode, AppI18n.s(mode.labelRes), "settings_fade_${mode.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_fade_title),
                options = fadeOptions,
                selected = selectedFadeMode,
                onSelect = onSelectFadeMode,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Section 2: General (Language / Theme)
        AppSectionHeader(title = AppI18n.s(R.string.settings_appearance_section))

        AppSurfaceCard {
            val languageOptions = AppLanguage.entries.map { lang ->
                Triple(lang, AppI18n.s(lang.labelRes), "settings_language_${lang.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_language_title),
                options = languageOptions,
                selected = selectedLanguage,
                onSelect = onSelectLanguage,
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val themeOptions = ThemePreference.entries.map { theme ->
                Triple(theme, AppI18n.s(theme.labelRes), "settings_theme_${theme.storageKey}")
            }
            AppSegmentedPreference(
                title = AppI18n.s(R.string.settings_theme_title),
                options = themeOptions,
                selected = selectedTheme,
                onSelect = onSelectTheme,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Section 3: Storage
        AppSectionHeader(title = AppI18n.s(R.string.settings_storage_section))

        AppSurfaceCard {
            AppPreferenceRow(
                title = AppI18n.s(R.string.settings_storage_usage_title),
                trailingText = AppI18n.s(
                    R.string.settings_storage_usage_value,
                    storageStats.extractedCount,
                    FormatUtils.formatFileSize(storageStats.totalBytes),
                ),
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            AppPreferenceRow(
                title = AppI18n.s(R.string.settings_clean_exported_title),
                showChevron = true,
                onClick = onCleanExportedCopies,
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            AppPreferenceRow(
                title = AppI18n.s(R.string.settings_clear_temp_title),
                trailingText = FormatUtils.formatFileSize(storageStats.tempAndLogsBytes),
                showChevron = true,
                onClick = onClearTempAndLogs,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Section 4: About (hidden 3-tap on Version row exports sanitized diagnostic logs)
        AppSectionHeader(title = AppI18n.s(R.string.settings_license_section))

        AppSurfaceCard {
            AppPreferenceRow(
                title = AppI18n.s(R.string.settings_license_item_title),
                trailingText = AppI18n.s(R.string.settings_license_jump3r),
                showChevron = true,
                onClick = { showLicenseSheet = true },
            )
            HorizontalDivider(
                thickness = 0.6.dp,
                color = semantic.cardBorder,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            AppPreferenceRow(
                title = AppI18n.s(R.string.settings_version_title),
                trailingText = AppI18n.s(R.string.settings_version_value, BuildConfig.VERSION_NAME),
                silentClick = true,
                onClick = {
                    if (versionTapDetector.onTap(SystemClock.uptimeMillis())) {
                        onExportDiagnosticLog()
                    }
                },
                modifier = Modifier.testTag("settings_version_row"),
            )
        }
    }

    if (showLicenseSheet) {
        val context = LocalContext.current
        val fallbackLicense = AppI18n.s(R.string.settings_license_jump3r)
        val licenseText = remember(fallbackLicense) {
            runCatching {
                context.assets.open("licenses/LGPL-2.1.txt").bufferedReader().use { it.readText() }
            }.getOrDefault(fallbackLicense)
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLicenseSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        ) {
            ProvideAppI18n(language = selectedLanguage) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = AppI18n.s(R.string.settings_license_sheet_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = { showLicenseSheet = false }) {
                            Text(AppI18n.s(R.string.license_hide))
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = AppI18n.s(R.string.settings_license_notice_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = semantic.cardBorder,
                            )
                            Text(
                                text = licenseText,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
