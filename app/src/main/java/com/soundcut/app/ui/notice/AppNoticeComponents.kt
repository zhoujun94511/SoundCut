package com.soundcut.app.ui.notice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import com.soundcut.app.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundcut.app.R
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.i18n.LocalAppLanguage
import com.soundcut.app.i18n.UiText
import com.soundcut.app.ui.theme.ExtractorTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified 4-level semantic notification type for floating capsules and inline status banners.
 */
enum class AppNoticeType {
    SUCCESS,
    INFO,
    WARNING,
    ERROR,
}

data class AppNoticeData(
    val id: Long,
    val message: UiText,
    val type: AppNoticeType = AppNoticeType.INFO,
    val actionLabel: UiText? = null,
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = defaultDurationFor(type, actionLabel != null),
) {
    companion object {
        fun defaultDurationFor(type: AppNoticeType, hasAction: Boolean): Long = when {
            hasAction -> 4_000L
            type == AppNoticeType.ERROR || type == AppNoticeType.WARNING -> 3_200L
            else -> 2_400L
        }
    }
}

/**
 * Reactive, preemptive floating notice controller:
 * - Immediately replaces any older notice without Material Snackbar's 4s sequential queue lag;
 * - Auto-dismisses cleanly on a cancellable coroutine timer;
 * - Carries componentized [UiText] so messages re-localize live if language switches while visible.
 */
@Stable
class AppNoticeController(
    private val scope: CoroutineScope,
) {
    private val idCounter = AtomicLong(0L)
    private var autoHideJob: Job? = null

    var currentNotice by mutableStateOf<AppNoticeData?>(null)
        private set

    fun show(
        message: UiText,
        type: AppNoticeType = AppNoticeType.INFO,
        actionLabel: UiText? = null,
        onAction: (() -> Unit)? = null,
        durationMs: Long = AppNoticeData.defaultDurationFor(type, actionLabel != null),
    ) {
        autoHideJob?.cancel()
        val next = AppNoticeData(
            id = idCounter.incrementAndGet(),
            message = message,
            type = type,
            actionLabel = actionLabel,
            onAction = onAction,
            durationMs = durationMs,
        )
        currentNotice = next
        if (durationMs > 0L) {
            autoHideJob = scope.launch {
                delay(durationMs)
                if (currentNotice?.id == next.id) {
                    currentNotice = null
                }
            }
        }
    }

    fun dismiss() {
        autoHideJob?.cancel()
        currentNotice = null
    }
}

@Composable
fun rememberAppNoticeController(): AppNoticeController {
    val scope = rememberCoroutineScope()
    return remember(scope) { AppNoticeController(scope) }
}

val LocalAppNoticeController = compositionLocalOf<AppNoticeController?> { null }

private data class NoticeVisualSpec(
    val accent: Color,
    val badgeBg: Color,
    val containerBg: Color,
    val borderColor: Color,
    val icon: ImageVector,
)

@Composable
private fun resolveNoticeVisualSpec(type: AppNoticeType): NoticeVisualSpec {
    val semantic = ExtractorTheme.semantic
    val scheme = MaterialTheme.colorScheme
    return when (type) {
        AppNoticeType.SUCCESS -> NoticeVisualSpec(
            accent = semantic.success,
            badgeBg = semantic.successContainer,
            containerBg = scheme.surface,
            borderColor = semantic.success.copy(alpha = 0.38f),
            icon = Icons.Rounded.Check,
        )
        AppNoticeType.INFO -> NoticeVisualSpec(
            accent = scheme.primary,
            badgeBg = scheme.primaryContainer,
            containerBg = scheme.surface,
            borderColor = scheme.primary.copy(alpha = 0.32f),
            icon = Icons.Rounded.Info,
        )
        AppNoticeType.WARNING -> NoticeVisualSpec(
            accent = semantic.warning,
            badgeBg = semantic.warningContainer,
            containerBg = scheme.surface,
            borderColor = semantic.warning.copy(alpha = 0.40f),
            icon = AppIcons.PriorityHigh,
        )
        AppNoticeType.ERROR -> NoticeVisualSpec(
            accent = semantic.danger,
            badgeBg = semantic.dangerContainer,
            containerBg = scheme.surface,
            borderColor = semantic.danger.copy(alpha = 0.42f),
            icon = AppIcons.PriorityHigh,
        )
    }
}

/**
 * Preemptive floating capsule notification host:
 * Renders a crisp floating capsule with a semantic icon badge, message text, optional action,
 * and close button, hovering cleanly above the bottom navigation bar.
 */
@Composable
fun AppNoticeHost(
    controller: AppNoticeController,
    modifier: Modifier = Modifier,
) {
    val notice = controller.currentNotice
    // Observe LocalAppLanguage so visible notices re-resolve immediately on live language switch
    @Suppress("UNUSED_VARIABLE")
    val activeLang = LocalAppLanguage.current
    val context = LocalContext.current

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier.fillMaxWidth(),
    ) {
        AnimatedVisibility(
            visible = notice != null,
            enter = fadeIn(tween(180)) + slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMedium,
                ),
                initialOffsetY = { it / 2 + 24 },
            ),
            exit = fadeOut(tween(140)) + slideOutVertically(
                animationSpec = tween(140),
                targetOffsetY = { it / 2 + 16 },
            ),
        ) {
            val activeNotice = notice
            if (activeNotice != null) {
                AnimatedContent(
                    targetState = activeNotice,
                    transitionSpec = {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(110))
                    },
                    contentKey = { it.id },
                    label = "noticeContentSwitch",
                ) { item ->
                    val visual = resolveNoticeVisualSpec(item.type)
                    val resolvedMessage = item.message.resolve(context)
                    val resolvedAction = item.actionLabel?.resolve(context)

                    Surface(
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shape = RoundedCornerShape(999.dp),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .widthIn(max = 520.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("app_notice_capsule_${item.type.name}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .heightIn(min = 46.dp)
                                .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
                                .testTag("app_notice_banner"),
                        ) {
                            // 26dp solid semantic circular icon badge (Stitch _2 & _7)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(visual.accent),
                            ) {
                                Icon(
                                    imageVector = visual.icon,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                            }

                            Text(
                                text = resolvedMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )

                            if (!resolvedAction.isNullOrBlank() && item.onAction != null) {
                                TextButton(
                                    onClick = {
                                        controller.dismiss()
                                        item.onAction.invoke()
                                    },
                                    modifier = Modifier.heightIn(min = 34.dp),
                                ) {
                                    Text(
                                        text = resolvedAction,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ExtractorTheme.semantic.electricCyan,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            IconButton(
                                onClick = { controller.dismiss() },
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("app_notice_dismiss"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = AppI18n.s(R.string.notice_dismiss_desc),
                                    tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.78f),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable in-page semantic alert and status banner unifying task failure, cancellation,
 * and inline playback alerts into one cohesive design-system component.
 */
@Composable
fun AppInlineNoticeBanner(
    type: AppNoticeType,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    primaryActionLabel: String? = null,
    primaryActionIcon: ImageVector? = null,
    primaryActionTag: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    secondaryActionTag: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    dismissTag: String = "inline_notice_dismiss",
) {
    val semantic = ExtractorTheme.semantic
    val scheme = MaterialTheme.colorScheme

    val (containerBg, borderColor, accent, iconBg, iconTint, icon) = when (type) {
        AppNoticeType.ERROR -> NoticeInlineTokens(
            containerBg = semantic.dangerContainer,
            borderColor = semantic.danger.copy(alpha = 0.45f),
            accent = semantic.danger,
            iconBg = semantic.danger,
            iconTint = Color.White,
            icon = AppIcons.ErrorOutline,
        )
        AppNoticeType.WARNING -> NoticeInlineTokens(
            containerBg = semantic.warningContainer,
            borderColor = semantic.warning.copy(alpha = 0.35f),
            accent = semantic.warning,
            iconBg = semantic.warning.copy(alpha = 0.15f),
            iconTint = semantic.warning,
            icon = AppIcons.PriorityHigh,
        )
        AppNoticeType.SUCCESS -> NoticeInlineTokens(
            containerBg = semantic.successContainer,
            borderColor = semantic.success.copy(alpha = 0.35f),
            accent = semantic.success,
            iconBg = semantic.success.copy(alpha = 0.15f),
            iconTint = semantic.success,
            icon = Icons.Rounded.Check,
        )
        AppNoticeType.INFO -> NoticeInlineTokens(
            containerBg = scheme.surface,
            borderColor = semantic.cardBorder,
            accent = scheme.primary,
            iconBg = scheme.primaryContainer,
            iconTint = scheme.primary,
            icon = Icons.Rounded.Info,
        )
    }

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = if (message.isNullOrBlank()) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconBg),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp),
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (type == AppNoticeType.ERROR) accent else scheme.onSurface,
                    )
                    if (!message.isNullOrBlank()) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = if (type == AppNoticeType.ERROR) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                            color = if (type == AppNoticeType.ERROR) accent.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
                        )
                    }
                }

                // Compact single-row trailing action when there's no body message and only secondary action
                if (message.isNullOrBlank() && onPrimaryAction == null && !secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                    TextButton(
                        onClick = onSecondaryAction,
                        modifier = if (secondaryActionTag != null) Modifier.testTag(secondaryActionTag) else Modifier,
                    ) {
                        Text(
                            text = secondaryActionLabel,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                        )
                    }
                }

                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag(dismissTag),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = AppI18n.s(R.string.notice_dismiss_desc),
                            tint = if (type == AppNoticeType.ERROR) accent.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            val showBottomButtons = (onPrimaryAction != null && !primaryActionLabel.isNullOrBlank()) ||
                (!message.isNullOrBlank() && onSecondaryAction != null && !secondaryActionLabel.isNullOrBlank())

            if (showBottomButtons) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (onPrimaryAction != null && !primaryActionLabel.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onPrimaryAction,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = scheme.surface,
                                contentColor = scheme.onSurface,
                            ),
                            border = BorderStroke(1.dp, semantic.cardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .then(if (primaryActionTag != null) Modifier.testTag(primaryActionTag) else Modifier),
                        ) {
                            if (primaryActionIcon != null) {
                                Icon(primaryActionIcon, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(primaryActionLabel)
                        }
                    }
                    if (onSecondaryAction != null && !secondaryActionLabel.isNullOrBlank()) {
                        Button(
                            onClick = onSecondaryAction,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .then(if (secondaryActionTag != null) Modifier.testTag(secondaryActionTag) else Modifier),
                        ) {
                            Text(secondaryActionLabel)
                        }
                    }
                }
            }
        }
    }
}

private data class NoticeInlineTokens(
    val containerBg: Color,
    val borderColor: Color,
    val accent: Color,
    val iconBg: Color,
    val iconTint: Color,
    val icon: ImageVector,
)
