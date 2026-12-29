package com.soundcut.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundcut.app.R
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.AppLanguage
import com.soundcut.app.i18n.ProvideAppI18n
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ThemePreference
import com.soundcut.app.model.VolumeBoostMode
import com.soundcut.app.playback.AudioPreviewPlayer
import com.soundcut.app.ui.icons.AppIcons
import com.soundcut.app.ui.notice.AppNoticeController
import com.soundcut.app.ui.notice.AppNoticeHost
import com.soundcut.app.ui.theme.ExtractorTheme
import kotlin.math.sin

enum class MainTab(val testTag: String) {
    EXTRACT("tab_extract"),
    LIBRARY("tab_library"),
    SETTINGS("settings_button"),
}

/**
 * Mature 3-Tab Application Shell consuming converged immutable [AppUiState]:
 * - Tab 0: Extract (Focused Video-to-Audio Workbench + Live Task / Result)
 * - Tab 1: Library (Search, Format Filters, Rename, Quick Save to Music, Batch Ops & Playback)
 * - Tab 2: Settings (Default Format, Audio DSP, Language/Theme, Storage & Sanitized Diagnostics)
 * Automatically switches from slim Bottom Tab Bar to NavigationRail on wide/tablet screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShell(
    uiState: AppUiState,
    noticeController: AppNoticeController,
    incomingShareCount: Int,
    onSelectFormat: (OutputFormat) -> Unit,
    onSelectQuality: (AudioQualityPreset) -> Unit,
    onSelectChannelMode: (ChannelModePreference) -> Unit,
    onSelectVolumeBoost: (VolumeBoostMode) -> Unit,
    onSelectFadeMode: (FadeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectTheme: (ThemePreference) -> Unit,
    onRequestPicker: () -> Boolean,
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit,
    onPickAdvanced: () -> Unit,
    onPickBatch: () -> Unit,
    onDismissInspection: () -> Unit,
    onToggleTrimPreview: (uriString: String, trimStartMs: Long, trimEndMs: Long) -> Unit,
    onConfirmAdvancedExtraction: (
        uriString: String,
        displayName: String,
        preferredTrackIndex: Int?,
        trimStartMs: Long?,
        trimEndMs: Long?,
        volumeBoostOverride: VolumeBoostMode?,
        fadeModeOverride: FadeMode?,
    ) -> Unit,
    onCancelExtraction: () -> Unit,
    onRetryExtraction: () -> Unit,
    onDismissExtractionStatus: () -> Unit = {},
    onTogglePlay: (AudioRecord) -> Unit,
    onReplay: (AudioRecord) -> Unit,
    onSeek: (String, Long) -> Unit,
    onSeekRelative: (String, Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onStopPlayback: () -> Unit,
    onSaveRecord: (AudioRecord) -> Unit,
    onQuickSaveMusic: (AudioRecord) -> Unit,
    onRenameRecord: (AudioRecord, String) -> Unit,
    onShareRecord: (AudioRecord) -> Unit,
    onDeleteRecord: (AudioRecord) -> Unit,
    onBatchQuickSaveMusic: (List<AudioRecord>) -> Unit,
    onBatchShareRecords: (List<AudioRecord>) -> Unit,
    onBatchDeleteRecords: (List<AudioRecord>) -> Unit,
    onCleanExportedCopies: () -> Unit,
    onClearTempAndLogs: () -> Unit,
    onExportDiagnosticLog: () -> Unit,
) {
    val outputFormat = uiState.outputFormat
    val historyRecords = uiState.historyRecords
    val playbackState = uiState.playbackState

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.EXTRACT) }
    var showPickerSheet by remember { mutableStateOf(false) }
    var recordPendingDelete by remember { mutableStateOf<AudioRecord?>(null) }
    var recordsPendingBatchDelete by remember { mutableStateOf<List<AudioRecord>>(emptyList()) }
    var onBatchDeleteConfirmed by remember { mutableStateOf<(() -> Unit)?>(null) }

    val configuration = LocalConfiguration.current
    val isExpandedWidth = configuration.screenWidthDp >= 600
    val semantic = ExtractorTheme.semantic

    LaunchedEffect(incomingShareCount) {
        if (incomingShareCount > 0) {
            selectedTab = MainTab.EXTRACT
        }
    }

    BackHandler(enabled = selectedTab != MainTab.EXTRACT) {
        selectedTab = MainTab.EXTRACT
    }

    data class NavTabSpec(
        val tab: MainTab,
        val label: String,
        val icon: ImageVector,
        val badgeCount: Int = 0,
    )

    val navTabs = listOf(
        NavTabSpec(
            tab = MainTab.EXTRACT,
            label = AppI18n.s(R.string.tab_extract),
            icon = AppIcons.GraphicEq,
        ),
        NavTabSpec(
            tab = MainTab.LIBRARY,
            label = AppI18n.s(R.string.tab_library),
            icon = AppIcons.LibraryMusic,
            badgeCount = historyRecords.size,
        ),
        NavTabSpec(
            tab = MainTab.SETTINGS,
            label = AppI18n.s(R.string.tab_settings),
            icon = Icons.Rounded.Settings,
        ),
    )

    fun selectTab(next: MainTab) {
        if (next == selectedTab) return
        if (next == MainTab.SETTINGS) {
            onStopPlayback()
        }
        selectedTab = next
    }

    Row(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (isExpandedWidth) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                header = {
                    Image(
                        painter = painterResource(id = R.drawable.ic_brand_logo),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .padding(top = 12.dp, bottom = 14.dp)
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                },
            ) {
                navTabs.forEach { spec ->
                    NavigationRailItem(
                        selected = selectedTab == spec.tab,
                        onClick = { selectTab(spec.tab) },
                        icon = {
                            if (spec.badgeCount > 0 && spec.tab == MainTab.LIBRARY) {
                                BadgedBox(
                                    badge = {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ) {
                                            Text(spec.badgeCount.toString())
                                        }
                                    },
                                ) {
                                    Icon(spec.icon, contentDescription = spec.label)
                                }
                            } else {
                                Icon(spec.icon, contentDescription = spec.label)
                            }
                        },
                        label = { Text(spec.label) },
                        modifier = Modifier.testTag(spec.tab.testTag),
                    )
                }
            }
            VerticalDivider(
                thickness = 0.8.dp,
                color = semantic.cardBorder,
                modifier = Modifier.fillMaxHeight(),
            )
        }

        Scaffold(
            modifier = Modifier.weight(1f).fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                AppNoticeHost(controller = noticeController)
            },
            topBar = {
                TopAppBar(
                    windowInsets = stableTopBarWindowInsets(),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        when (selectedTab) {
                            MainTab.EXTRACT -> {
                                if (isExpandedWidth) {
                                    Text(
                                        text = AppI18n.s(R.string.tablet_workbench_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_brand_logo),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(9.dp)),
                                        )
                                        Text(
                                            text = AppI18n.s(R.string.app_name),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            MainTab.LIBRARY -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = AppI18n.s(R.string.tab_library),
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = historyRecords.size.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            MainTab.SETTINGS -> {
                                Text(
                                    text = AppI18n.s(R.string.settings_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!isExpandedWidth) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = semantic.cardBorder,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(stableNavigationBarsWindowInsets())
                                    .heightIn(min = 58.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                navTabs.forEach { spec ->
                                    val selected = selectedTab == spec.tab
                                    val tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 58.dp)
                                            .selectable(
                                                selected = selected,
                                                role = Role.Tab,
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = { selectTab(spec.tab) },
                                            )
                                            .semantics(mergeDescendants = true) {}
                                            .padding(vertical = 6.dp)
                                            .testTag(spec.tab.testTag),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(
                                                    if (selected) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                )
                                                .padding(horizontal = 18.dp, vertical = 4.dp),
                                        ) {
                                            if (spec.badgeCount > 0 && spec.tab == MainTab.LIBRARY) {
                                                BadgedBox(
                                                    badge = {
                                                        Badge(
                                                            containerColor = MaterialTheme.colorScheme.primary,
                                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                                        ) {
                                                            Text(
                                                                text = spec.badgeCount.toString(),
                                                                fontSize = 10.sp,
                                                                fontFamily = FontFamily.Monospace,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                        }
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = spec.icon,
                                                        contentDescription = null,
                                                        tint = tint,
                                                        modifier = Modifier.size(21.dp),
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    imageVector = spec.icon,
                                                    contentDescription = null,
                                                    tint = tint,
                                                    modifier = Modifier.size(21.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = spec.label,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = tint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                contentAlignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) {
                Box(
                    modifier = Modifier
                        .then(if (isExpandedWidth) Modifier.widthIn(max = 760.dp) else Modifier)
                        .fillMaxSize(),
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                                fadeOut(spring(stiffness = Spring.StiffnessMedium))
                        },
                        label = "tabTransition",
                    ) { activeTab ->
                        when (activeTab) {
                            MainTab.EXTRACT -> {
                                ExtractTabContent(
                                    outputFormat = outputFormat,
                                    qualityPreset = uiState.qualityPreset,
                                    channelMode = uiState.channelMode,
                                    volumeBoost = uiState.volumeBoost,
                                    extractionState = uiState.extractionState,
                                    historyRecords = historyRecords,
                                    playbackState = playbackState,
                                    onSelectFormat = onSelectFormat,
                                    onOpenPickerSheet = { if (onRequestPicker()) showPickerSheet = true },
                                    onPickAdvanced = { if (onRequestPicker()) onPickAdvanced() },
                                    onPickBatch = { if (onRequestPicker()) onPickBatch() },
                                    onCancelExtraction = onCancelExtraction,
                                    onRetryExtraction = onRetryExtraction,
                                    onDismissStatus = onDismissExtractionStatus,
                                    onTogglePlay = onTogglePlay,
                                    onReplay = onReplay,
                                    onSeek = onSeek,
                                    onSeekRelative = onSeekRelative,
                                    onCycleSpeed = onCycleSpeed,
                                    onSaveRecord = onSaveRecord,
                                    onQuickSaveMusic = onQuickSaveMusic,
                                    onShareRecord = onShareRecord,
                                    onOpenLibraryTab = { selectTab(MainTab.LIBRARY) },
                                    onOpenSettingsTab = { selectTab(MainTab.SETTINGS) },
                                )
                            }
                            MainTab.LIBRARY -> {
                                LibraryTabContent(
                                    historyRecords = historyRecords,
                                    playbackState = playbackState,
                                    onTogglePlay = onTogglePlay,
                                    onReplay = onReplay,
                                    onSeek = onSeek,
                                    onSeekRelative = onSeekRelative,
                                    onCycleSpeed = onCycleSpeed,
                                    onSaveRecord = onSaveRecord,
                                    onQuickSaveMusic = onQuickSaveMusic,
                                    onRenameRecord = onRenameRecord,
                                    onShareRecord = onShareRecord,
                                    onRequestDelete = { recordPendingDelete = it },
                                    onBatchQuickSaveMusic = onBatchQuickSaveMusic,
                                    onBatchShareRecords = onBatchShareRecords,
                                    onBatchDeleteRecords = { records, onConfirmed ->
                                        recordsPendingBatchDelete = records
                                        onBatchDeleteConfirmed = onConfirmed
                                    },
                                    onGoExtractTab = { selectTab(MainTab.EXTRACT) },
                                )
                            }
                            MainTab.SETTINGS -> {
                                SettingsTabContent(
                                    selectedQuality = uiState.qualityPreset,
                                    selectedChannelMode = uiState.channelMode,
                                    selectedVolumeBoost = uiState.volumeBoost,
                                    selectedFadeMode = uiState.fadeMode,
                                    selectedLanguage = uiState.appLanguage,
                                    selectedTheme = uiState.themePreference,
                                    storageStats = uiState.storageStats,
                                    onSelectQuality = onSelectQuality,
                                    onSelectChannelMode = onSelectChannelMode,
                                    onSelectVolumeBoost = onSelectVolumeBoost,
                                    onSelectFadeMode = onSelectFadeMode,
                                    onSelectLanguage = onSelectLanguage,
                                    onSelectTheme = onSelectTheme,
                                    onCleanExportedCopies = onCleanExportedCopies,
                                    onClearTempAndLogs = onClearTempAndLogs,
                                    onExportDiagnosticLog = onExportDiagnosticLog,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Video Source Picker ModalBottomSheet
    if (showPickerSheet && outputFormat != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPickerSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        ) {
            ProvideAppI18n(language = uiState.appLanguage) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.picker_sheet_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        FormatIdentityBadge(
                            format = outputFormat,
                            label = formatLabel(outputFormat),
                        )
                    }
                    IconButton(
                        onClick = { showPickerSheet = false },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = AppI18n.s(R.string.notice_dismiss_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                PickerSourceOptionCard(
                    title = AppI18n.s(R.string.pick_from_gallery),
                    subtitle = AppI18n.s(R.string.pick_from_gallery_desc),
                    icon = AppIcons.PhotoLibrary,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconBg = MaterialTheme.colorScheme.primaryContainer,
                    testTag = "pick_from_gallery_button",
                    onClick = {
                        showPickerSheet = false
                        onPickFromGallery()
                    },
                )

                PickerSourceOptionCard(
                    title = AppI18n.s(R.string.pick_from_files),
                    subtitle = AppI18n.s(R.string.pick_from_files_desc),
                    icon = AppIcons.FolderOpen,
                    iconTint = semantic.mp3Accent,
                    iconBg = semantic.mp3Container,
                    testTag = "pick_from_files_button",
                    onClick = {
                        showPickerSheet = false
                        onPickFromFiles()
                    },
                )
            }
            }
        }
    }

    // Advanced Waveform Trim, Audition Preview & Multi-Track Selection ModalBottomSheet
    val inspection = uiState.pendingInspection
    if (inspection != null && outputFormat != null) {
        val usableTracks = remember(inspection) { inspection.tracks.filter { it.usable } }
        var selectedTrackIdx by remember(inspection) {
            mutableStateOf(usableTracks.firstOrNull()?.trackIndex)
        }
        val totalSec = remember(inspection) { (inspection.durationMs / 1000f).coerceAtLeast(0f) }
        var trimRange by remember(inspection) { mutableStateOf(0f..totalSec) }
        var selectedBoost by remember(inspection, uiState.volumeBoost) {
            mutableStateOf(uiState.volumeBoost)
        }
        var selectedFade by remember(inspection, uiState.fadeMode) {
            mutableStateOf(uiState.fadeMode)
        }
        val isPreviewPlaying = playbackState.activeRecordId == AudioPreviewPlayer.TRIM_PREVIEW_ID &&
            playbackState.isPlaying

        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissInspection,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        ) {
            ProvideAppI18n(language = uiState.appLanguage) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.advanced_sheet_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        FormatIdentityBadge(
                            format = outputFormat,
                            label = formatLabel(outputFormat),
                        )
                    }
                    IconButton(
                        onClick = onDismissInspection,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = AppI18n.s(R.string.notice_dismiss_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Text(
                    text = inspection.displayName.ifBlank { AppI18n.s(R.string.unnamed_video) },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (usableTracks.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = AppI18n.s(R.string.advanced_track_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            usableTracks.forEachIndexed { idx, track ->
                                val label = if (!track.language.isNullOrBlank()) {
                                    AppI18n.s(R.string.advanced_track_option_lang, idx + 1, track.language)
                                } else {
                                    AppI18n.s(R.string.advanced_track_option_channels, idx + 1, track.channelCount)
                                }
                                FilterChip(
                                    selected = selectedTrackIdx == track.trackIndex,
                                    onClick = { selectedTrackIdx = track.trackIndex },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("track_option_${track.trackIndex}"),
                                )
                            }
                        }
                    }
                }

                if (totalSec >= 2f) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = AppI18n.s(R.string.advanced_trim_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(end = 8.dp),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = AppI18n.s(
                                        R.string.trim_range_value,
                                        FormatUtils.formatDurationMs((trimRange.start * 1000L).toLong()),
                                        FormatUtils.formatDurationMs((trimRange.endInclusive * 1000L).toLong()),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Surface(
                                    onClick = {
                                        onToggleTrimPreview(
                                            inspection.uriString,
                                            (trimRange.start * 1000L).toLong(),
                                            (trimRange.endInclusive * 1000L).toLong(),
                                        )
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isPreviewPlaying) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    modifier = Modifier.testTag("advanced_preview_clip_button"),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isPreviewPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = if (isPreviewPlaying) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = if (isPreviewPlaying) {
                                                AppI18n.s(R.string.advanced_stop_preview)
                                            } else {
                                                AppI18n.s(R.string.advanced_preview_clip)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = if (isPreviewPlaying) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Visual Acoustic Waveform Envelope + Selection Window
                        val previewFraction = if (isPreviewPlaying && totalSec > 0f) {
                            val clipStartMs = (trimRange.start * 1000L).toLong()
                            ((clipStartMs + playbackState.positionMs) / (totalSec * 1000f)).coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        WaveformTrimCanvas(
                            peaks = inspection.waveformPeaks,
                            startFraction = (trimRange.start / totalSec).coerceIn(0f, 1f),
                            endFraction = (trimRange.endInclusive / totalSec).coerceIn(0f, 1f),
                            playheadFraction = previewFraction,
                        )

                        RangeSlider(
                            value = trimRange,
                            onValueChange = { next ->
                                if (next.endInclusive - next.start >= 0.5f) {
                                    trimRange = next
                                }
                            },
                            valueRange = 0f..totalSec,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = FormatUtils.formatDurationMs(0L),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = AppI18n.s(R.string.advanced_total_duration, FormatUtils.formatDurationMs(inspection.durationMs)),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Loudness Mode Selector (Off / +6dB / Auto -1dBFS)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = AppI18n.s(R.string.settings_volume_boost_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VolumeBoostMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedBoost == mode,
                                onClick = { selectedBoost = mode },
                                label = { Text(AppI18n.s(mode.labelRes)) },
                                modifier = Modifier.testTag("advanced_boost_${mode.storageKey}"),
                            )
                        }
                    }
                }

                // Fade In/Out Selector (Off / 0.5s / 1.0s / 2.0s)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = AppI18n.s(R.string.settings_fade_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FadeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedFade == mode,
                                onClick = { selectedFade = mode },
                                label = { Text(AppI18n.s(mode.labelRes)) },
                                modifier = Modifier.testTag("advanced_fade_${mode.storageKey}"),
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val isFullSpan = trimRange.start <= 0.1f && trimRange.endInclusive >= totalSec - 0.1f
                        val startMs = if (isFullSpan) null else (trimRange.start * 1000L).toLong()
                        val endMs = if (isFullSpan) null else (trimRange.endInclusive * 1000L).toLong()
                        onConfirmAdvancedExtraction(
                            inspection.uriString,
                            inspection.displayName,
                            selectedTrackIdx,
                            startMs,
                            endMs,
                            selectedBoost,
                            selectedFade,
                        )
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("advanced_confirm_extract_button"),
                ) {
                    Icon(AppIcons.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(AppI18n.s(R.string.advanced_start_extract))
                }
            }
            }
        }
    }

    val pendingDelete = recordPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { recordPendingDelete = null },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Text(
                        text = AppI18n.s(R.string.delete_confirm_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            },
            text = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Text(
                        text = AppI18n.s(R.string.delete_confirm_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Button(
                        onClick = {
                            recordPendingDelete = null
                            onDeleteRecord(pendingDelete)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.confirm))
                    }
                }
            },
            dismissButton = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    OutlinedButton(
                        onClick = { recordPendingDelete = null },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.cancel))
                    }
                }
            },
        )
    }

    if (recordsPendingBatchDelete.isNotEmpty()) {
        val pendingBatch = recordsPendingBatchDelete
        AlertDialog(
            onDismissRequest = {
                recordsPendingBatchDelete = emptyList()
                onBatchDeleteConfirmed = null
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Text(
                        text = AppI18n.s(R.string.batch_delete_confirm_title, pendingBatch.size),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            },
            text = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Text(
                        text = AppI18n.s(R.string.delete_confirm_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    Button(
                        onClick = {
                            val confirmCb = onBatchDeleteConfirmed
                            recordsPendingBatchDelete = emptyList()
                            onBatchDeleteConfirmed = null
                            confirmCb?.invoke()
                            onBatchDeleteRecords(pendingBatch)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.confirm))
                    }
                }
            },
            dismissButton = {
                ProvideAppI18n(language = uiState.appLanguage) {
                    OutlinedButton(
                        onClick = {
                            recordsPendingBatchDelete = emptyList()
                            onBatchDeleteConfirmed = null
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.cancel))
                    }
                }
            },
        )
    }
}

@Composable
private fun WaveformTrimCanvas(
    peaks: List<Float>,
    startFraction: Float,
    endFraction: Float,
    playheadFraction: Float?,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val windowFill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    val playheadColor = ExtractorTheme.semantic.electricCyan

    val displayPeaks = remember(peaks) {
        if (peaks.isNotEmpty()) {
            peaks
        } else {
            List(64) { i ->
                (0.28f + 0.52f * kotlin.math.abs(sin(i * 0.34))).toFloat().coerceIn(0.15f, 0.92f)
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.8.dp, ExtractorTheme.semantic.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .testTag("advanced_waveform_canvas"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            val w = size.width
            val h = size.height
            val winLeft = (w * startFraction).coerceIn(0f, w)
            val winRight = (w * endFraction).coerceIn(winLeft, w)

            drawRoundRect(
                color = windowFill,
                topLeft = Offset(winLeft, 0f),
                size = Size((winRight - winLeft).coerceAtLeast(2f), h),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )

            val count = displayPeaks.size
            val slotWidth = w / count
            val barWidth = (slotWidth * 0.58f).coerceAtLeast(2f)
            val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

            for (i in 0 until count) {
                val centerFrac = (i + 0.5f) / count
                val inSelection = centerFrac in startFraction..endFraction
                val amp = displayPeaks[i].coerceIn(0.12f, 1.0f)
                val barHeight = (h * amp).coerceAtLeast(4.dp.toPx())
                val x = i * slotWidth + (slotWidth - barWidth) / 2f
                val y = (h - barHeight) / 2f
                drawRoundRect(
                    color = if (inSelection) activeColor else inactiveColor,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius,
                )
            }

            if (playheadFraction != null) {
                val px = (w * playheadFraction).coerceIn(0f, w)
                drawLine(
                    color = playheadColor,
                    start = Offset(px, 0f),
                    end = Offset(px, h),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}

@Composable
private fun PickerSourceOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.8.dp, ExtractorTheme.semantic.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
