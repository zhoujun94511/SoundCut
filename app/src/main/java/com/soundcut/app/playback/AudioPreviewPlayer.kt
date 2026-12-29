package com.soundcut.app.playback

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
    val activeRecordId: String? = null,
    val isPlaying: Boolean = false,
    val isEnded: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val errorOccurred: Boolean = false,
)

class AudioPreviewPlayer(
    private val context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var currentSpeed: Float = 1.0f

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer ?: return
            _state.value = _state.value.copy(
                isPlaying = isPlaying,
                isEnded = player.playbackState == Player.STATE_ENDED,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs,
                playbackSpeed = currentSpeed,
            )
            if (isPlaying) {
                startProgressLoop()
            } else {
                stopProgressLoop()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            val ended = playbackState == Player.STATE_ENDED
            _state.value = _state.value.copy(
                isPlaying = player.isPlaying,
                isEnded = ended,
                positionMs = if (ended) {
                    player.duration.takeIf { it > 0L } ?: _state.value.durationMs
                } else {
                    player.currentPosition.coerceAtLeast(0L)
                },
                durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs,
                playbackSpeed = currentSpeed,
            )
            if (ended) {
                stopProgressLoop()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopProgressLoop()
            _state.value = _state.value.copy(
                isPlaying = false,
                errorOccurred = true,
            )
        }
    }

    fun togglePlayPause(
        recordId: String,
        file: File,
        fallbackDurationMs: Long,
        mimeType: String? = null,
    ): Boolean {
        if (!file.exists() || file.length() <= 0L) {
            stop()
            return false
        }
        val current = _state.value
        val player = ensurePlayer()
        if (current.activeRecordId == recordId && !current.errorOccurred) {
            if (current.isEnded || player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
                player.setPlaybackSpeed(currentSpeed)
                player.playWhenReady = true
                player.play()
            } else if (player.isPlaying || player.playWhenReady) {
                player.pause()
            } else {
                player.setPlaybackSpeed(currentSpeed)
                player.play()
            }
            return true
        }

        stopProgressLoop()
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackUiState(
            activeRecordId = recordId,
            isPlaying = false,
            isEnded = false,
            positionMs = 0L,
            durationMs = fallbackDurationMs.coerceAtLeast(0L),
            playbackSpeed = currentSpeed,
            errorOccurred = false,
        )
        val item = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setMimeType(mimeType)
            .build()
        player.setMediaItem(item)
        player.setPlaybackSpeed(currentSpeed)
        player.prepare()
        player.playWhenReady = true
        return true
    }

    /**
     * Auditions the selected `[trimStartMs, trimEndMs]` range directly from the source video [uriString]
     * inside the Waveform Trim Sheet using Media3 [MediaItem.ClippingConfiguration] without temp files.
     */
    fun toggleTrimPreview(
        uriString: String,
        trimStartMs: Long,
        trimEndMs: Long,
    ) {
        val current = _state.value
        val player = ensurePlayer()
        if (current.activeRecordId == TRIM_PREVIEW_ID && player.isPlaying) {
            player.pause()
            return
        }
        val safeStart = trimStartMs.coerceAtLeast(0L)
        val safeEnd = trimEndMs.takeIf { it > safeStart } ?: C.TIME_END_OF_SOURCE
        val clipDuration = if (safeEnd != C.TIME_END_OF_SOURCE) (safeEnd - safeStart).coerceAtLeast(0L) else 0L

        stopProgressLoop()
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackUiState(
            activeRecordId = TRIM_PREVIEW_ID,
            isPlaying = false,
            isEnded = false,
            positionMs = 0L,
            durationMs = clipDuration,
            playbackSpeed = 1.0f,
            errorOccurred = false,
        )
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(safeStart)
            .apply {
                if (safeEnd != C.TIME_END_OF_SOURCE) {
                    setEndPositionMs(safeEnd)
                }
            }
            .build()
        val item = MediaItem.Builder()
            .setUri(uriString.toUri())
            .setClippingConfiguration(clipping)
            .build()
        player.setMediaItem(item)
        player.setPlaybackSpeed(1.0f)
        player.prepare()
        player.playWhenReady = true
    }

    fun replay(
        recordId: String,
        file: File,
        fallbackDurationMs: Long,
        mimeType: String? = null,
    ): Boolean {
        if (!file.exists() || file.length() <= 0L) {
            stop()
            return false
        }
        val player = ensurePlayer()
        if (_state.value.activeRecordId == recordId && !_state.value.errorOccurred) {
            player.seekTo(0L)
            player.setPlaybackSpeed(currentSpeed)
            player.playWhenReady = true
            player.play()
            return true
        }
        return togglePlayPause(recordId, file, fallbackDurationMs, mimeType)
    }

    fun seekTo(recordId: String, positionMs: Long) {
        if (_state.value.activeRecordId != recordId) return
        val player = exoPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        player.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped, isEnded = false)
    }

    fun seekRelative(recordId: String, deltaMs: Long) {
        if (_state.value.activeRecordId != recordId) return
        val player = exoPlayer ?: return
        val dur = (player.duration.takeIf { it > 0L } ?: _state.value.durationMs).coerceAtLeast(0L)
        val target = (player.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, dur)
        player.seekTo(target)
        _state.value = _state.value.copy(positionMs = target, isEnded = false)
    }

    fun cyclePlaybackSpeed(): Float {
        val idx = SPEED_STEPS.indexOfFirst { kotlin.math.abs(it - currentSpeed) < 0.01f }
        currentSpeed = SPEED_STEPS[(idx + 1).mod(SPEED_STEPS.size)]
        exoPlayer?.setPlaybackSpeed(currentSpeed)
        _state.value = _state.value.copy(playbackSpeed = currentSpeed)
        return currentSpeed
    }

    fun stopIfPlaying(recordId: String) {
        if (_state.value.activeRecordId == recordId) {
            stop()
        }
    }

    fun stopIfPlayingAny(recordIds: Set<String>) {
        if (_state.value.activeRecordId in recordIds) {
            stop()
        }
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun stop() {
        stopProgressLoop()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _state.value = PlaybackUiState(playbackSpeed = currentSpeed)
    }

    fun release() {
        stopProgressLoop()
        exoPlayer?.removeListener(listener)
        exoPlayer?.release()
        exoPlayer = null
        _state.value = PlaybackUiState()
        scope.cancel()
    }

    private fun ensurePlayer(): ExoPlayer {
        return exoPlayer ?: ExoPlayer.Builder(appContext)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                it.addListener(listener)
                exoPlayer = it
            }
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val player = exoPlayer ?: break
                _state.value = _state.value.copy(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs,
                    playbackSpeed = currentSpeed,
                )
                delay(200L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    companion object {
        const val TRIM_PREVIEW_ID = "__trim_segment_preview__"
        val SPEED_STEPS = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
    }
}
