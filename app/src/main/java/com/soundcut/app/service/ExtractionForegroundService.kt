package com.soundcut.app.service

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.soundcut.app.AudioExtractorApp
import com.soundcut.app.MainActivity
import com.soundcut.app.R
import com.soundcut.app.data.AppLogger
import com.soundcut.app.i18n.AppI18n
import com.soundcut.app.model.ExtractionUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * On-demand foreground service (`foregroundServiceType="mediaProcessing"`) that keeps long or
 * batch offline audio extraction alive when the user switches to another app, while providing a
 * silent progress notification with a one-tap Cancel action.
 *
 * Zero idle background residency: stops itself immediately whenever no extraction task is running.
 */
class ExtractionForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var lastNotificationUpdateMs: Long = 0L
    private var isForegroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as AudioExtractorApp
        val startedAsForeground = intent?.getBooleanExtra(EXTRA_STARTED_AS_FOREGROUND, false) == true
        val currentState = app.coordinator.uiState.value

        if (intent?.action == ACTION_CANCEL_EXTRACTION) {
            if (currentState is ExtractionUiState.Running) {
                serviceScope.launch {
                    app.coordinator.cancelCurrentTask()
                }
            } else {
                if (startedAsForeground && !isForegroundStarted) {
                    promoteToForegroundPlaceholder()
                }
                stopForegroundCompat()
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }

        if (currentState !is ExtractionUiState.Running) {
            if (startedAsForeground && !isForegroundStarted) {
                promoteToForegroundPlaceholder()
            }
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (!promoteToForeground(currentState)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (observeJob?.isActive != true) {
            observeJob = serviceScope.launch {
                app.coordinator.uiState.collect { state ->
                    if (state is ExtractionUiState.Running) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastNotificationUpdateMs >= 350L || state.isCancelling) {
                            lastNotificationUpdateMs = now
                            updateNotification(state)
                        }
                    } else {
                        stopForegroundCompat()
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(running: ExtractionUiState.Running): Boolean {
        val notification = buildNotification(running)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
            lastNotificationUpdateMs = SystemClock.elapsedRealtime()
            true
        }.getOrElse { err ->
            AppLogger.warn("fgs_promote_skipped", "reason=${err.javaClass.simpleName}")
            false
        }
    }

    private fun promoteToForegroundPlaceholder() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_soundcut)
            .setContentTitle(AppI18n.getString(this, R.string.app_name))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
        }.onFailure { err ->
            AppLogger.warn("fgs_placeholder_skipped", "reason=${err.javaClass.simpleName}")
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLogger.warn("fgs_timeout", "startId=$startId type=$fgsType")
        observeJob?.cancel()
        stopForegroundCompat()
        stopSelf(startId)
    }

    private fun updateNotification(running: ExtractionUiState.Running) {
        if (!isForegroundStarted) return
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIFICATION_ID, buildNotification(running))
        }
    }

    private fun buildNotification(running: ExtractionUiState.Running): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, ExtractionForegroundService::class.java).apply {
            action = ACTION_CANCEL_EXTRACTION
        }
        val cancelPending = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (running.queueTotal > 1) {
            "${AppI18n.getString(this, R.string.app_name)} · ${running.spec.outputFormat.displayLabel} (${running.queueIndex}/${running.queueTotal})"
        } else {
            "${AppI18n.getString(this, R.string.app_name)} · ${running.spec.outputFormat.displayLabel}"
        }
        val pct = running.progressPercent
        val subtitle = when {
            running.isCancelling -> AppI18n.getString(this, R.string.cancelling)
            pct != null -> "${running.spec.sourceDisplayName.ifBlank { AppI18n.getString(this, R.string.unnamed_video) }} · $pct%"
            else -> running.spec.sourceDisplayName.ifBlank { AppI18n.getString(this, R.string.unnamed_video) }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_soundcut)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (pct != null && !running.isCancelling) {
            builder.setProgress(100, pct.coerceIn(0, 100), false)
        } else {
            builder.setProgress(100, 0, true)
        }

        if (!running.isCancelling) {
            builder.addAction(
                0,
                AppI18n.getString(this, R.string.cancel),
                cancelPending,
            )
        }
        return builder.build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            AppI18n.getString(this, R.string.fgs_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = AppI18n.getString(this@ExtractionForegroundService, R.string.fgs_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun stopForegroundCompat() {
        if (isForegroundStarted) {
            isForegroundStarted = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        stopForegroundCompat()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "soundcut_media_extraction"
        private const val NOTIFICATION_ID = 4101
        private const val EXTRA_STARTED_AS_FOREGROUND = "com.soundcut.app.extra.STARTED_AS_FOREGROUND"
        const val ACTION_CANCEL_EXTRACTION = "com.soundcut.app.action.CANCEL_EXTRACTION"

        private fun isAppInForeground(): Boolean {
            val info = ActivityManager.RunningAppProcessInfo()
            return runCatching {
                ActivityManager.getMyMemoryState(info)
                info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }.getOrDefault(false)
        }

        fun startIfAllowed(context: Context) {
            runCatching {
                val intent = Intent(context, ExtractionForegroundService::class.java)
                if (isAppInForeground()) {
                    intent.putExtra(EXTRA_STARTED_AS_FOREGROUND, false)
                    context.startService(intent)
                } else {
                    intent.putExtra(EXTRA_STARTED_AS_FOREGROUND, true)
                    ContextCompat.startForegroundService(context, intent)
                }
            }.onFailure { err ->
                // Gracefully continue in-process if OS rejects background FGS launch
                AppLogger.debug("fgs_start_skipped", "reason=${err.javaClass.simpleName}")
            }
        }
    }
}
