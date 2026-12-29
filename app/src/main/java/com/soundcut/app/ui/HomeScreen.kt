package com.soundcut.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import com.soundcut.app.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundcut.app.R
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.ExtractionUiState
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.VolumeBoostMode
import com.soundcut.app.playback.PlaybackUiState
import com.soundcut.app.ui.notice.AppInlineNoticeBanner
import com.soundcut.app.ui.notice.AppNoticeType
import com.soundcut.app.ui.theme.ExtractorTheme

/**
 * Tab 0 — Focused Extraction Studio Workbench.
 * History list lives exclusively in Tab 1 (LibraryTabContent) so the primary screen remains airy,
 * uncluttered, and task-focused.
 */
@Composable
fun ExtractTabContent(
    outputFormat: OutputFormat?,
    qualityPreset: AudioQualityPreset,
    channelMode: ChannelModePreference,
    volumeBoost: VolumeBoostMode,
    extractionState: ExtractionUiState,
    historyRecords: List<AudioRecord>,
    playbackState: PlaybackUiState,
    onSelectFormat: (OutputFormat) -> Unit,
    onOpenPickerSheet: () -> Unit,
    onPickAdvanced: () -> Unit,
    onPickBatch: () -> Unit,
    onCancelExtraction: () -> Unit,
    onRetryExtraction: () -> Unit,
    onDismissStatus: () -> Unit = {},
    onTogglePlay: (AudioRecord) -> Unit,
    onReplay: (AudioRecord) -> Unit,
    onSeek: (String, Long) -> Unit,
    onSeekRelative: (String, Long) -> Unit = { _, _ -> },
    onCycleSpeed: () -> Unit = {},
    onSaveRecord: (AudioRecord) -> Unit,
    onQuickSaveMusic: ((AudioRecord) -> Unit)? = null,
    onShareRecord: (AudioRecord) -> Unit,
    onOpenLibraryTab: () -> Unit,
    onOpenSettingsTab: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Primary Format & One-Tap Video Picker Card
        StudioWorkbenchCard(
            selectedFormat = outputFormat,
            qualityPreset = qualityPreset,
            channelMode = channelMode,
            volumeBoost = volumeBoost,
            onSelectFormat = onSelectFormat,
            onSelectVideoClick = onOpenPickerSheet,
            onOpenParamsClick = onOpenSettingsTab,
        )

        // 2. Quick Studio Modes (1-tap Trim/Track & Batch — balances mid-screen weight)
        QuickModesRow(
            onPickAdvanced = onPickAdvanced,
            onPickBatch = onPickBatch,
        )

        // 3. Active Task / Latest Result / Error / Cancelled / Balanced Lower Workspace
        when (val state = extractionState) {
            is ExtractionUiState.Idle -> {
                if (historyRecords.isNotEmpty()) {
                    RecentQuickPreviewSection(
                        records = historyRecords.take(3),
                        playbackState = playbackState,
                        onTogglePlay = onTogglePlay,
                        onOpenLibrary = onOpenLibraryTab,
                    )
                } else {
                    IdleStudioReadyCard(
                        onClick = onOpenPickerSheet,
                    )
                }
            }
            is ExtractionUiState.Running -> {
                RunningConsoleCard(
                    state = state,
                    onCancel = onCancelExtraction,
                )
            }
            is ExtractionUiState.Success -> {
                LatestResultStudioCard(
                    record = state.record,
                    batchRecords = state.batchRecords,
                    batchCompletedCount = state.batchCompletedCount,
                    batchFailedCount = state.batchFailedCount,
                    playbackState = playbackState,
                    onTogglePlay = onTogglePlay,
                    onReplay = onReplay,
                    onSeek = onSeek,
                    onSeekRelative = onSeekRelative,
                    onCycleSpeed = onCycleSpeed,
                    onSave = onSaveRecord,
                    onQuickSaveMusic = onQuickSaveMusic,
                    onShare = onShareRecord,
                    onOpenLibrary = onOpenLibraryTab,
                )
            }
            is ExtractionUiState.Failure -> {
                FailureAlertCard(
                    state = state,
                    onRetry = onRetryExtraction,
                    onReselect = onOpenPickerSheet,
                    onDismiss = onDismissStatus,
                )
            }
            is ExtractionUiState.Cancelled -> {
                CancelledNoticeCard(
                    onReselect = onOpenPickerSheet,
                    onDismiss = onDismissStatus,
                )
            }
        }
    }
}

@Composable
private fun QuickModesRow(
    onPickAdvanced: () -> Unit,
    onPickBatch: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppSurfaceCard(
            cornerRadius = 14.dp,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onPickAdvanced)
                .testTag("home_quick_advanced"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(semantic.successContainer),
                ) {
                    Icon(
                        imageVector = AppIcons.ContentCut,
                        contentDescription = null,
                        tint = semantic.success,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Text(
                    text = AppI18n.s(R.string.pick_advanced),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        AppSurfaceCard(
            cornerRadius = 14.dp,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onPickBatch)
                .testTag("home_quick_batch"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(semantic.warningContainer),
                ) {
                    Icon(
                        imageVector = AppIcons.LibraryAdd,
                        contentDescription = null,
                        tint = semantic.warning,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Text(
                    text = AppI18n.s(R.string.pick_batch),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RecentQuickPreviewSection(
    records: List<AudioRecord>,
    playbackState: PlaybackUiState,
    onTogglePlay: (AudioRecord) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic
    AppSurfaceCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = AppI18n.s(R.string.recent_results_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onOpenLibrary)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("open_library_shortcut"),
                ) {
                    Text(
                        text = AppI18n.s(R.string.see_all),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            records.forEachIndexed { idx, record ->
                val isPlaying = playbackState.activeRecordId == record.id && playbackState.isPlaying
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = { onTogglePlay(record) })
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                        .testTag("recent_preview_${record.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (records.size > 1) {
                        Text(
                            text = "%02d".format(idx + 1),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (isPlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        },
                        contentColor = if (isPlaying) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) {
                                    AppI18n.s(R.string.action_pause)
                                } else {
                                    AppI18n.s(R.string.action_play)
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = record.displayFileName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${FormatUtils.formatDurationMs(record.durationMs)} · ${FormatUtils.formatFileSize(record.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FormatIdentityBadge(
                        format = record.format,
                        label = formatLabel(record.format),
                    )
                }
                if (idx < records.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.6.dp,
                        color = semantic.cardBorder,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun IdleStudioReadyCard(
    onClick: () -> Unit,
) {
    AppSurfaceCard(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_brand_logo),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Text(
                text = AppI18n.s(R.string.empty_drop_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("MP4", "MOV", "WebM", "MKV").forEach { container ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = container,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioWorkbenchCard(
    selectedFormat: OutputFormat?,
    qualityPreset: AudioQualityPreset,
    channelMode: ChannelModePreference,
    volumeBoost: VolumeBoostMode,
    onSelectFormat: (OutputFormat) -> Unit,
    onSelectVideoClick: () -> Unit,
    onOpenParamsClick: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic
    AppSurfaceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Clean 2-Row 5-Format Selector (Row 1: M4A | MP3, Row 2: WAV | FLAC | OGG)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = AppI18n.s(R.string.output_format_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    // Compact active audio parameter pill (1-tap jump to Settings)
                    val summaryParts = buildList {
                        add(AppI18n.s(qualityPreset.labelRes))
                        add(AppI18n.s(channelMode.labelRes))
                        if (volumeBoost != VolumeBoostMode.OFF) {
                            add(AppI18n.s(volumeBoost.labelRes))
                        }
                    }.joinToString(" · ")
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(role = Role.Button, onClick = onOpenParamsClick),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            Text(
                                text = summaryParts,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                val primaryFormats = listOf(OutputFormat.M4A, OutputFormat.MP3)
                val extraFormats = listOf(OutputFormat.WAV, OutputFormat.FLAC, OutputFormat.OGG)
                    .filter { it.isSupportedOnSdk() }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        primaryFormats.forEach { format ->
                            FormatSegmentPill(
                                format = format,
                                isSelected = format == selectedFormat,
                                enabled = selectedFormat != null,
                                compact = false,
                                onSelect = { onSelectFormat(format) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        extraFormats.forEach { format ->
                            FormatSegmentPill(
                                format = format,
                                isSelected = format == selectedFormat,
                                enabled = selectedFormat != null,
                                compact = true,
                                onSelect = { onSelectFormat(format) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Primary Action CTA (Full Pill matching Stitch _1)
            Button(
                onClick = onSelectVideoClick,
                enabled = selectedFormat != null,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("select_video_button"),
            ) {
                Icon(
                    imageVector = AppIcons.VideoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = AppI18n.s(R.string.select_video),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun FormatSegmentPill(
    format: OutputFormat,
    isSelected: Boolean,
    enabled: Boolean,
    compact: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = ExtractorTheme.semantic
    val scheme = MaterialTheme.colorScheme
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) scheme.primaryContainer else scheme.surfaceContainerLow,
        animationSpec = tween(durationMillis = 120),
        label = "segmentBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) scheme.primary else semantic.cardBorder,
        animationSpec = tween(durationMillis = 120),
        label = "segmentBorder",
    )
    val titleColor by animateColorAsState(
        targetValue = if (isSelected) scheme.primary else scheme.onSurface,
        animationSpec = tween(durationMillis = 120),
        label = "segmentTitle",
    )
    val subColor by animateColorAsState(
        targetValue = if (isSelected) scheme.primary.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 120),
        label = "segmentSub",
    )
    Box(
        modifier = modifier
            .heightIn(min = if (compact) 54.dp else 60.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .selectable(
                selected = isSelected,
                enabled = enabled,
                role = Role.RadioButton,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (!isSelected) onSelect() },
            )
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp)
            .testTag("format_chip_${format.storageKey}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = formatLabel(format),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(16.dp),
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = AppIcons.CheckCircleOutline,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Text(
                text = formatTagLabel(format),
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RunningConsoleCard(
    state: ExtractionUiState.Running,
    onCancel: () -> Unit,
) {
    AppSurfaceCard(
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("running_task_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Icon(
                        imageVector = AppIcons.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.spec.sourceDisplayName.ifBlank { AppI18n.s(R.string.unnamed_video) },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.isCancelling) {
                            AppI18n.s(R.string.cancelling)
                        } else {
                            stageLabel(state.stage)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.queueTotal > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.batch_progress_badge, state.queueIndex, state.queueTotal),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                FormatIdentityBadge(
                    format = state.spec.outputFormat,
                    label = formatLabel(state.spec.outputFormat),
                    modifier = Modifier.testTag("running_task_format"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.progressPercent != null && !state.isCancelling) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = AppI18n.s(R.string.progress_percent, state.progressPercent),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.progressPercent.coerceIn(0, 100) / 100f },
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !state.isCancelling,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("cancel_task_button"),
                ) {
                    Text(AppI18n.s(R.string.cancel))
                }
            }
        }
    }
}

@Composable
private fun LatestResultStudioCard(
    record: AudioRecord,
    batchRecords: List<AudioRecord> = listOf(record),
    batchCompletedCount: Int,
    batchFailedCount: Int = 0,
    playbackState: PlaybackUiState,
    onTogglePlay: (AudioRecord) -> Unit,
    onReplay: (AudioRecord) -> Unit,
    onSeek: (String, Long) -> Unit,
    onSeekRelative: ((String, Long) -> Unit)? = null,
    onCycleSpeed: (() -> Unit)? = null,
    onSave: (AudioRecord) -> Unit,
    onQuickSaveMusic: ((AudioRecord) -> Unit)? = null,
    onShare: (AudioRecord) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic
    val hasPartialFailure = batchFailedCount > 0
    val statusAccent = if (hasPartialFailure) semantic.warning else semantic.success
    val displayBatch = if (batchRecords.size > 1) batchRecords else emptyList()

    AppSurfaceCard(
        borderColor = statusAccent.copy(alpha = 0.45f),
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("latest_result_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = statusAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = when {
                            hasPartialFailure -> AppI18n.s(
                                R.string.batch_partial_complete_title,
                                batchCompletedCount,
                                batchFailedCount,
                            )
                            batchCompletedCount > 1 -> AppI18n.s(R.string.batch_complete_title, batchCompletedCount)
                            else -> AppI18n.s(R.string.latest_result_title)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = statusAccent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (displayBatch.isNotEmpty()) {
                    FormatIdentityBadge(
                        format = record.format,
                        label = formatLabel(record.format),
                    )
                } else {
                    RecordBadgesRow(record)
                }
            }

            if (displayBatch.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayBatch.forEachIndexed { idx, item ->
                        val isItemActive = playbackState.activeRecordId == item.id
                        val isItemPlaying = isItemActive && playbackState.isPlaying
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("batch_result_item_${item.id}"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "%02d".format(idx + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Surface(
                                    onClick = { onTogglePlay(item) },
                                    shape = CircleShape,
                                    color = if (isItemPlaying) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                                    },
                                    contentColor = if (isItemPlaying) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isItemPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isItemPlaying) {
                                                AppI18n.s(R.string.action_pause)
                                            } else {
                                                AppI18n.s(R.string.action_play)
                                            },
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = item.displayFileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${FormatUtils.formatDurationMs(item.durationMs)} · ${FormatUtils.formatFileSize(item.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                                ) {
                                    if (onQuickSaveMusic != null && com.soundcut.app.export.ExportShareHelper.supportsZeroPermissionMusicSave) {
                                        IconButton(
                                            onClick = { onQuickSaveMusic(item) },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.MusicNote,
                                                contentDescription = AppI18n.s(R.string.action_quick_save_music),
                                                tint = if (item.isSaved) semantic.success else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onSave(item) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.SaveAlt,
                                            contentDescription = AppI18n.s(R.string.action_save_short),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onShare(item) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.IosShare,
                                            contentDescription = AppI18n.s(R.string.action_share),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                            }
                            if (isItemActive) {
                                AudioTransportConsole(
                                    record = item,
                                    playbackState = playbackState,
                                    showPlayButton = false,
                                    onTogglePlay = { onTogglePlay(item) },
                                    onReplay = { onReplay(item) },
                                    onSeek = { pos -> onSeek(item.id, pos) },
                                    onSeekRelative = onSeekRelative?.let { cb -> { delta -> cb(item.id, delta) } },
                                    onCycleSpeed = onCycleSpeed,
                                )
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = record.displayFileName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildMetaSummary(record),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                AudioTransportConsole(
                    record = record,
                    playbackState = playbackState,
                    onTogglePlay = { onTogglePlay(record) },
                    onReplay = { onReplay(record) },
                    onSeek = { pos -> onSeek(record.id, pos) },
                    onSeekRelative = onSeekRelative?.let { cb -> { delta -> cb(record.id, delta) } },
                    onCycleSpeed = onCycleSpeed,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = { onSave(record) },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("latest_save_button"),
                    ) {
                        Icon(AppIcons.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = AppI18n.s(R.string.action_save),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { onShare(record) },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("latest_share_button"),
                    ) {
                        Icon(AppIcons.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = AppI18n.s(R.string.action_share),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (onQuickSaveMusic != null && com.soundcut.app.export.ExportShareHelper.supportsZeroPermissionMusicSave) {
                    OutlinedButton(
                        onClick = { onQuickSaveMusic(record) },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .testTag("latest_quick_save_music_button"),
                    ) {
                        Icon(AppIcons.MusicNote, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = AppI18n.s(R.string.action_quick_save_music),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = semantic.cardBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onOpenLibrary)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = AppIcons.LibraryMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = AppI18n.s(R.string.view_in_library),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun FailureAlertCard(
    state: ExtractionUiState.Failure,
    onRetry: () -> Unit,
    onReselect: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppInlineNoticeBanner(
        type = AppNoticeType.ERROR,
        title = errorMessage(state.errorType),
        message = state.spec.sourceDisplayName.takeIf { it.isNotBlank() },
        primaryActionLabel = if (state.errorType.retryable) AppI18n.s(R.string.action_retry) else null,
        primaryActionTag = if (state.errorType.retryable) "retry_button" else null,
        onPrimaryAction = if (state.errorType.retryable) onRetry else null,
        secondaryActionLabel = AppI18n.s(R.string.action_reselect),
        secondaryActionTag = "reselect_button",
        onSecondaryAction = onReselect,
        onDismiss = onDismiss,
        modifier = Modifier.testTag("failure_card"),
    )
}

@Composable
private fun CancelledNoticeCard(
    onReselect: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppInlineNoticeBanner(
        type = AppNoticeType.INFO,
        title = AppI18n.s(R.string.task_cancelled),
        secondaryActionLabel = AppI18n.s(R.string.action_reselect),
        onSecondaryAction = onReselect,
        onDismiss = onDismiss,
        modifier = Modifier.testTag("cancelled_card"),
    )
}

/**
 * Cohesive Audio Transport Console shared by Tab 0 (Latest Result) and Tab 1 (Audio Library).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTransportConsole(
    record: AudioRecord,
    playbackState: PlaybackUiState,
    showPlayButton: Boolean = true,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekRelative: ((Long) -> Unit)? = null,
    onCycleSpeed: (() -> Unit)? = null,
) {
    val isActive = playbackState.activeRecordId == record.id
    val isPlaying = isActive && playbackState.isPlaying
    val duration = if (isActive && playbackState.durationMs > 0L) playbackState.durationMs else record.durationMs
    val position = if (isActive) playbackState.positionMs.coerceIn(0L, duration.coerceAtLeast(1L)) else 0L
    val seekLabel = AppI18n.s(R.string.playback_position)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (showPlayButton) {
                    Surface(
                        onClick = onTogglePlay,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("playback_toggle"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) {
                                    AppI18n.s(R.string.action_pause)
                                } else {
                                    AppI18n.s(R.string.action_play)
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                val sliderColors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledThumbColor = MaterialTheme.colorScheme.outline,
                    disabledActiveTrackColor = MaterialTheme.colorScheme.outline,
                    disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Slider(
                    value = position.toFloat(),
                    onValueChange = { newVal -> onSeek(newVal.toLong()) },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    enabled = isActive,
                    colors = sliderColors,
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                        )
                    },
                    track = { sliderState ->
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            colors = sliderColors,
                            enabled = isActive,
                            thumbTrackGapSize = 0.dp,
                            drawStopIndicator = null,
                            modifier = Modifier.height(5.dp),
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = seekLabel },
                )

                IconButton(
                    onClick = onReplay,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.Replay,
                        contentDescription = AppI18n.s(R.string.action_replay),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = FormatUtils.formatDurationMs(position),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                if (isActive && (onSeekRelative != null || onCycleSpeed != null)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (onSeekRelative != null) {
                            Surface(
                                onClick = { onSeekRelative(-5_000L) },
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.testTag("playback_skip_back"),
                            ) {
                                Text(
                                    text = AppI18n.s(R.string.playback_skip_back_5s),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Surface(
                                onClick = { onSeekRelative(5_000L) },
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.testTag("playback_skip_forward"),
                            ) {
                                Text(
                                    text = AppI18n.s(R.string.playback_skip_forward_5s),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (onCycleSpeed != null) {
                            val rawSpeed = if (playbackState.playbackSpeed % 1f == 0f) {
                                "${playbackState.playbackSpeed.toInt()}.0"
                            } else {
                                playbackState.playbackSpeed.toString()
                            }
                            val speedLabel = AppI18n.s(R.string.playback_speed_format, rawSpeed)
                            Surface(
                                onClick = onCycleSpeed,
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.testTag("playback_speed_button"),
                            ) {
                                Text(
                                    text = speedLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                Text(
                    text = FormatUtils.formatDurationMs(duration),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (isActive && playbackState.errorOccurred) {
                Text(
                    text = AppI18n.s(R.string.playback_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
fun RecordBadgesRow(record: AudioRecord) {
    val semantic = ExtractorTheme.semantic
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (record.isSaved) {
            StatusDotPill(
                label = AppI18n.s(R.string.badge_saved),
                dotColor = semantic.success,
                containerColor = semantic.successContainer,
                textColor = semantic.onSuccessContainer,
            )
        } else {
            StatusDotPill(
                label = AppI18n.s(R.string.badge_generated),
                dotColor = MaterialTheme.colorScheme.outline,
            )
        }
        FormatIdentityBadge(
            format = record.format,
            label = formatLabel(record.format),
        )
    }
}

@Composable
fun buildMetaSummary(record: AudioRecord): String {
    val base = "${FormatUtils.formatDurationMs(record.durationMs)} · ${FormatUtils.formatFileSize(record.sizeBytes)}"
    val sr = FormatUtils.formatSampleRate(record.sampleRate)
    val ch = when (record.channelCount) {
        1 -> AppI18n.s(R.string.channel_mono)
        2 -> AppI18n.s(R.string.channel_stereo)
        else -> AppI18n.s(R.string.channel_multi, record.channelCount)
    }
    val trackPart = if (!record.trackLanguage.isNullOrBlank()) {
        AppI18n.s(R.string.track_info_with_lang, record.trackIndex + 1, record.trackLanguage, sr, ch)
    } else {
        AppI18n.s(R.string.track_info_format, record.trackIndex + 1, sr, ch)
    }
    return "$base · $trackPart"
}

@Composable
fun formatLabel(format: OutputFormat): String = when (format) {
    OutputFormat.M4A -> AppI18n.s(R.string.format_m4a)
    OutputFormat.MP3 -> AppI18n.s(R.string.format_mp3)
    OutputFormat.WAV -> AppI18n.s(R.string.format_wav)
    OutputFormat.FLAC -> AppI18n.s(R.string.format_flac)
    OutputFormat.OGG -> AppI18n.s(R.string.format_ogg)
}

@Composable
fun formatTagLabel(format: OutputFormat): String = when (format) {
    OutputFormat.M4A -> AppI18n.s(R.string.format_m4a_tag)
    OutputFormat.MP3 -> AppI18n.s(R.string.format_mp3_tag)
    OutputFormat.WAV -> AppI18n.s(R.string.format_wav_tag)
    OutputFormat.FLAC -> AppI18n.s(R.string.format_flac_tag)
    OutputFormat.OGG -> AppI18n.s(R.string.format_ogg_tag)
}

@Composable
private fun stageLabel(stage: ExtractionStage): String = when (stage) {
    ExtractionStage.PREPARING -> AppI18n.s(R.string.stage_preparing)
    ExtractionStage.COPYING_INPUT -> AppI18n.s(R.string.stage_copying)
    ExtractionStage.REMUXING_M4A -> AppI18n.s(R.string.stage_remuxing)
    ExtractionStage.TRANSCODING_M4A -> AppI18n.s(R.string.stage_transcoding_aac)
    ExtractionStage.ENCODING_MP3 -> AppI18n.s(R.string.stage_encoding_mp3)
    ExtractionStage.ENCODING_WAV -> AppI18n.s(R.string.stage_encoding_wav)
    ExtractionStage.ENCODING_FLAC -> AppI18n.s(R.string.stage_encoding_flac)
    ExtractionStage.ENCODING_OGG -> AppI18n.s(R.string.stage_encoding_ogg)
    ExtractionStage.VALIDATING -> AppI18n.s(R.string.stage_validating)
}

@Composable
private fun errorMessage(errorType: ExtractionErrorType): String = when (errorType) {
    ExtractionErrorType.NO_AUDIO_TRACK -> AppI18n.s(R.string.error_no_audio_track)
    ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT -> AppI18n.s(R.string.error_unsupported_audio)
    ExtractionErrorType.INPUT_READ_FAILED -> AppI18n.s(R.string.error_input_read_failed)
    ExtractionErrorType.PERMISSION_EXPIRED -> AppI18n.s(R.string.error_permission_expired)
    ExtractionErrorType.INSUFFICIENT_STORAGE -> AppI18n.s(R.string.error_insufficient_storage)
    ExtractionErrorType.ENCODING_FAILED -> AppI18n.s(R.string.error_encoding_failed)
    ExtractionErrorType.SAVE_FAILED -> AppI18n.s(R.string.error_save_failed)
    ExtractionErrorType.INTERRUPTED -> AppI18n.s(R.string.error_interrupted)
    ExtractionErrorType.UNKNOWN -> AppI18n.s(R.string.error_unknown)
}
