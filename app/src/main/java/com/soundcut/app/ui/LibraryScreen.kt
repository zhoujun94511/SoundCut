package com.soundcut.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundcut.app.R
import com.soundcut.app.export.ExportShareHelper
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.ProvideAppI18n
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.playback.PlaybackUiState
import com.soundcut.app.ui.icons.AppIcons
import com.soundcut.app.ui.theme.ExtractorTheme

private enum class LibraryFilter {
    ALL,
    M4A,
    MP3,
    WAV,
    FLAC,
    OGG,
    SAVED,
}

/**
 * Tab 1 — Dedicated Audio Library screen with instant filename search, quick format/saved filter pills,
 * expandable inline AudioTransportConsole (with speed & +-5s skip), Rename, zero-permission Quick Save to
 * `Music/SoundCut`, SAF Save As, Share, Delete, and multi-select batch operations.
 */
@Composable
fun LibraryTabContent(
    historyRecords: List<AudioRecord>,
    playbackState: PlaybackUiState,
    onTogglePlay: (AudioRecord) -> Unit,
    onReplay: (AudioRecord) -> Unit,
    onSeek: (String, Long) -> Unit,
    onSeekRelative: (String, Long) -> Unit = { _, _ -> },
    onCycleSpeed: () -> Unit = {},
    onSaveRecord: (AudioRecord) -> Unit,
    onQuickSaveMusic: (AudioRecord) -> Unit = {},
    onRenameRecord: (AudioRecord, String) -> Unit = { _, _ -> },
    onShareRecord: (AudioRecord) -> Unit,
    onRequestDelete: (AudioRecord) -> Unit,
    onBatchQuickSaveMusic: (List<AudioRecord>) -> Unit = {},
    onBatchShareRecords: (List<AudioRecord>) -> Unit = {},
    onBatchDeleteRecords: (List<AudioRecord>, onConfirmed: () -> Unit) -> Unit = { _, _ -> },
    onGoExtractTab: () -> Unit,
) {
    var activeFilter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var batchMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var recordPendingRename by remember { mutableStateOf<AudioRecord?>(null) }

    if (historyRecords.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            AppSurfaceCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = AppIcons.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Text(
                        text = AppI18n.s(R.string.empty_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = AppI18n.s(R.string.recent_results_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onGoExtractTab,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.testTag("library_go_extract_button"),
                    ) {
                        Text(
                            text = AppI18n.s(R.string.go_extract_action),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        return
    }

    val filteredRecords = remember(historyRecords, activeFilter, searchQuery) {
        val byFormat = when (activeFilter) {
            LibraryFilter.ALL -> historyRecords
            LibraryFilter.M4A -> historyRecords.filter { it.format == OutputFormat.M4A }
            LibraryFilter.MP3 -> historyRecords.filter { it.format == OutputFormat.MP3 }
            LibraryFilter.WAV -> historyRecords.filter { it.format == OutputFormat.WAV }
            LibraryFilter.FLAC -> historyRecords.filter { it.format == OutputFormat.FLAC }
            LibraryFilter.OGG -> historyRecords.filter { it.format == OutputFormat.OGG }
            LibraryFilter.SAVED -> historyRecords.filter { it.isSaved }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            byFormat
        } else {
            byFormat.filter { it.displayFileName.contains(q, ignoreCase = true) }
        }
    }

    val m4aCount = remember(historyRecords) { historyRecords.count { it.format == OutputFormat.M4A } }
    val mp3Count = remember(historyRecords) { historyRecords.count { it.format == OutputFormat.MP3 } }
    val wavCount = remember(historyRecords) { historyRecords.count { it.format == OutputFormat.WAV } }
    val flacCount = remember(historyRecords) { historyRecords.count { it.format == OutputFormat.FLAC } }
    val oggCount = remember(historyRecords) { historyRecords.count { it.format == OutputFormat.OGG } }
    val savedCount = remember(historyRecords) { historyRecords.count { it.isSaved } }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search & Multi-select Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = AppI18n.s(R.string.library_search_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = AppI18n.s(R.string.notice_dismiss_desc),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                } else {
                    null
                },
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .weight(1f)
                    .testTag("library_search_input"),
            )

            Surface(
                onClick = {
                    batchMode = !batchMode
                    if (!batchMode) selectedIds = emptySet()
                },
                shape = RoundedCornerShape(12.dp),
                color = if (batchMode) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(0.8.dp, ExtractorTheme.semantic.cardBorder),
                modifier = Modifier.testTag("library_batch_toggle"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.Checklist,
                        contentDescription = null,
                        tint = if (batchMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (batchMode) {
                            AppI18n.s(R.string.library_batch_cancel)
                        } else {
                            AppI18n.s(R.string.library_batch_select)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (batchMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (batchMode) {
            val selectedRecords = remember(historyRecords, selectedIds) {
                historyRecords.filter { it.id in selectedIds }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = {
                                val visibleIds = filteredRecords.map { it.id }.toSet()
                                selectedIds = if (selectedIds.containsAll(visibleIds) && visibleIds.isNotEmpty()) {
                                    selectedIds - visibleIds
                                } else {
                                    selectedIds + visibleIds
                                }
                            },
                        ) {
                            Text(AppI18n.s(R.string.library_batch_select_all))
                        }
                        Text(
                            text = AppI18n.s(R.string.library_batch_selected_count, selectedRecords.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (ExportShareHelper.supportsZeroPermissionMusicSave) {
                            IconButton(
                                enabled = selectedRecords.isNotEmpty(),
                                onClick = {
                                    onBatchQuickSaveMusic(selectedRecords)
                                    batchMode = false
                                    selectedIds = emptySet()
                                },
                            ) {
                                Icon(
                                    imageVector = AppIcons.MusicNote,
                                    contentDescription = AppI18n.s(R.string.action_quick_save_music),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        IconButton(
                            enabled = selectedRecords.isNotEmpty(),
                            onClick = {
                                onBatchShareRecords(selectedRecords)
                            },
                        ) {
                            Icon(
                                imageVector = AppIcons.IosShare,
                                contentDescription = AppI18n.s(R.string.action_share),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            enabled = selectedRecords.isNotEmpty(),
                            onClick = {
                                onBatchDeleteRecords(selectedRecords) {
                                    batchMode = false
                                    selectedIds = emptySet()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = AppIcons.DeleteOutline,
                                contentDescription = AppI18n.s(R.string.action_delete),
                                tint = if (selectedRecords.isNotEmpty()) {
                                    ExtractorTheme.semantic.danger
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Quick Filter Pill Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val pills = buildList {
                add(Triple(LibraryFilter.ALL, AppI18n.s(R.string.filter_all), historyRecords.size))
                add(Triple(LibraryFilter.M4A, AppI18n.s(R.string.format_m4a), m4aCount))
                add(Triple(LibraryFilter.MP3, AppI18n.s(R.string.format_mp3), mp3Count))
                if (wavCount > 0 || activeFilter == LibraryFilter.WAV) {
                    add(Triple(LibraryFilter.WAV, AppI18n.s(R.string.format_wav), wavCount))
                }
                if (flacCount > 0 || activeFilter == LibraryFilter.FLAC) {
                    add(Triple(LibraryFilter.FLAC, AppI18n.s(R.string.format_flac), flacCount))
                }
                if (oggCount > 0 || activeFilter == LibraryFilter.OGG) {
                    add(Triple(LibraryFilter.OGG, AppI18n.s(R.string.format_ogg), oggCount))
                }
                add(Triple(LibraryFilter.SAVED, AppI18n.s(R.string.filter_saved), savedCount))
            }
            pills.forEach { (filter, label, count) ->
                val selected = activeFilter == filter
                Surface(
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    contentColor = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = RoundedCornerShape(999.dp),
                    border = if (selected) {
                        null
                    } else {
                        BorderStroke(0.8.dp, ExtractorTheme.semantic.cardBorder)
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { activeFilter = filter },
                        )
                        .testTag("library_filter_${filter.name}"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            },
                        )
                    }
                }
            }
        }

        if (filteredRecords.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                AppEmptyStateCard(
                    icon = AppIcons.LibraryMusic,
                    title = AppI18n.s(R.string.empty_filter_title),
                    subtitle = AppI18n.s(R.string.empty_filter_subtitle),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filteredRecords, key = { it.id }) { record ->
                    val isChecked = record.id in selectedIds
                    LibraryItemStudioCard(
                        record = record,
                        playbackState = playbackState,
                        batchMode = batchMode,
                        isBatchSelected = isChecked,
                        onToggleBatchSelect = {
                            if (!batchMode) {
                                batchMode = true
                                selectedIds = setOf(record.id)
                            } else {
                                selectedIds = if (isChecked) selectedIds - record.id else selectedIds + record.id
                            }
                        },
                        onTogglePlay = { onTogglePlay(record) },
                        onReplay = { onReplay(record) },
                        onSeek = { pos -> onSeek(record.id, pos) },
                        onSeekRelative = { delta -> onSeekRelative(record.id, delta) },
                        onCycleSpeed = onCycleSpeed,
                        onRename = { recordPendingRename = record },
                        onQuickSaveMusic = { onQuickSaveMusic(record) },
                        onSave = { onSaveRecord(record) },
                        onShare = { onShareRecord(record) },
                        onDelete = { onRequestDelete(record) },
                    )
                }
            }
        }
    }

    val renameTarget = recordPendingRename
    if (renameTarget != null) {
        val initialBase = remember(renameTarget) {
            renameTarget.displayFileName.substringBeforeLast('.', renameTarget.displayFileName)
        }
        var draftName by remember(renameTarget) { mutableStateOf(initialBase) }
        AlertDialog(
            onDismissRequest = { recordPendingRename = null },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                ProvideAppI18n(language = AppI18n.activeLanguage) {
                    Text(
                        text = AppI18n.s(R.string.rename_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            },
            text = {
                ProvideAppI18n(language = AppI18n.activeLanguage) {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        singleLine = true,
                        label = { Text(AppI18n.s(R.string.rename_dialog_hint)) },
                        suffix = {
                            Text(
                                text = ".${renameTarget.format.extension}",
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rename_dialog_input"),
                    )
                }
            },
            confirmButton = {
                ProvideAppI18n(language = AppI18n.activeLanguage) {
                    Button(
                        enabled = draftName.isNotBlank(),
                        onClick = {
                            val next = draftName.trim()
                            recordPendingRename = null
                            if (next.isNotEmpty()) {
                                onRenameRecord(renameTarget, next)
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.rename_confirm))
                    }
                }
            },
            dismissButton = {
                ProvideAppI18n(language = AppI18n.activeLanguage) {
                    OutlinedButton(
                        onClick = { recordPendingRename = null },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(AppI18n.s(R.string.cancel))
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryItemStudioCard(
    record: AudioRecord,
    playbackState: PlaybackUiState,
    batchMode: Boolean,
    isBatchSelected: Boolean,
    onToggleBatchSelect: () -> Unit,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onRename: () -> Unit,
    onQuickSaveMusic: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val semantic = ExtractorTheme.semantic
    val isActive = playbackState.activeRecordId == record.id
    val isPlaying = isActive && playbackState.isPlaying
    val formatBg = when (record.format) {
        OutputFormat.M4A -> semantic.m4aContainer
        OutputFormat.MP3 -> semantic.mp3Container
        OutputFormat.WAV -> semantic.wavContainer
        OutputFormat.FLAC -> semantic.flacContainer
        OutputFormat.OGG -> semantic.oggContainer
    }
    val formatFg = when (record.format) {
        OutputFormat.M4A -> semantic.m4aAccent
        OutputFormat.MP3 -> semantic.mp3Accent
        OutputFormat.WAV -> semantic.wavAccent
        OutputFormat.FLAC -> semantic.flacAccent
        OutputFormat.OGG -> semantic.oggAccent
    }

    AppSurfaceCard(
        borderColor = when {
            isBatchSelected -> MaterialTheme.colorScheme.primary
            isActive -> MaterialTheme.colorScheme.primary
            else -> semantic.cardBorder
        },
        modifier = Modifier
            .combinedClickable(
                onClick = {
                    if (batchMode) onToggleBatchSelect()
                },
                onLongClick = onToggleBatchSelect,
            )
            .testTag("history_item_${record.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (batchMode) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isBatchSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                            .clickable(role = Role.Checkbox, onClick = onToggleBatchSelect),
                    ) {
                        if (isBatchSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPlaying) MaterialTheme.colorScheme.primary else formatBg)
                            .clickable(role = Role.Button, onClick = onTogglePlay),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) {
                                AppI18n.s(R.string.action_pause)
                            } else {
                                AppI18n.s(R.string.action_play)
                            },
                            tint = if (isPlaying) MaterialTheme.colorScheme.onPrimary else formatFg,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = record.displayFileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${FormatUtils.formatDurationMs(record.durationMs)} · ${FormatUtils.formatFileSize(record.sizeBytes)} · ${FormatUtils.formatSampleRate(record.sampleRate)}",
                        style = MaterialTheme.typography.bodySmall,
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

            if (isActive && !batchMode) {
                AudioTransportConsole(
                    record = record,
                    playbackState = playbackState,
                    onTogglePlay = onTogglePlay,
                    onReplay = onReplay,
                    onSeek = onSeek,
                    onSeekRelative = onSeekRelative,
                    onCycleSpeed = onCycleSpeed,
                )
            }

            if (!batchMode) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = semantic.cardBorder,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = if (isPlaying) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClick = onTogglePlay),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (isPlaying) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = if (isPlaying) {
                                        AppI18n.s(R.string.action_pause)
                                    } else {
                                        AppI18n.s(R.string.action_play)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isPlaying) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                        if (record.isSaved) {
                            StatusDotPill(
                                label = AppI18n.s(R.string.badge_saved),
                                dotColor = semantic.success,
                                containerColor = semantic.successContainer,
                                textColor = semantic.onSuccessContainer,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        IconButton(
                            onClick = onRename,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Edit,
                                contentDescription = AppI18n.s(R.string.action_rename),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (ExportShareHelper.supportsZeroPermissionMusicSave) {
                            IconButton(
                                onClick = onQuickSaveMusic,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = AppIcons.MusicNote,
                                    contentDescription = AppI18n.s(R.string.action_quick_save_music),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = onSave,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.SaveAlt,
                                contentDescription = AppI18n.s(R.string.action_save_short),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.IosShare,
                                contentDescription = AppI18n.s(R.string.action_share),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.DeleteOutline,
                                contentDescription = AppI18n.s(R.string.action_delete),
                                tint = semantic.danger,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
