package com.soundcut.app.model

import android.os.Build
import androidx.annotation.StringRes
import com.soundcut.app.R

enum class OutputFormat(
    val storageKey: String,
    val extension: String,
    val mimeType: String,
    val displayLabel: String,
    val isLossless: Boolean,
) {
    M4A(
        storageKey = "M4A",
        extension = "m4a",
        mimeType = "audio/mp4",
        displayLabel = "M4A",
        isLossless = false,
    ),
    MP3(
        storageKey = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        displayLabel = "MP3",
        isLossless = false,
    ),
    WAV(
        storageKey = "WAV",
        extension = "wav",
        mimeType = "audio/wav",
        displayLabel = "WAV",
        isLossless = true,
    ),
    FLAC(
        storageKey = "FLAC",
        extension = "flac",
        mimeType = "audio/flac",
        displayLabel = "FLAC",
        isLossless = true,
    ),
    OGG(
        storageKey = "OGG",
        extension = "ogg",
        mimeType = "audio/ogg",
        displayLabel = "OGG",
        isLossless = false,
    ),
    ;

    fun isSupportedOnSdk(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return this != OGG || sdkInt == 0 || sdkInt >= Build.VERSION_CODES.Q
    }

    fun defaultPreset(
        quality: AudioQualityPreset = AudioQualityPreset.DEFAULT,
        channelMode: ChannelModePreference = ChannelModePreference.DEFAULT,
        volumeBoost: VolumeBoostMode = VolumeBoostMode.DEFAULT,
        fadeMode: FadeMode = FadeMode.DEFAULT,
    ): EncodingPreset = when (this) {
        M4A -> {
            val (mono, stereo) = when (quality) {
                AudioQualityPreset.STANDARD -> 96 to 128
                AudioQualityPreset.HIGH -> 128 to 192
                AudioQualityPreset.ULTRA -> 160 to 256
            }
            EncodingPreset(
                format = M4A,
                monoBitrateKbps = mono,
                stereoBitrateKbps = stereo,
                preferDirectRemux = channelMode == ChannelModePreference.AUTO &&
                    volumeBoost == VolumeBoostMode.OFF &&
                    fadeMode == FadeMode.OFF,
                quality = quality,
                channelMode = channelMode,
                volumeBoost = volumeBoost,
                fadeMode = fadeMode,
            )
        }
        MP3 -> {
            val (mono, stereo) = when (quality) {
                AudioQualityPreset.STANDARD -> 64 to 128
                AudioQualityPreset.HIGH -> 96 to 192
                AudioQualityPreset.ULTRA -> 160 to 320
            }
            EncodingPreset(
                format = MP3,
                monoBitrateKbps = mono,
                stereoBitrateKbps = stereo,
                preferDirectRemux = false,
                quality = quality,
                channelMode = channelMode,
                volumeBoost = volumeBoost,
                fadeMode = fadeMode,
            )
        }
        WAV -> EncodingPreset(
            format = WAV,
            monoBitrateKbps = 768,
            stereoBitrateKbps = 1536,
            preferDirectRemux = false,
            quality = quality,
            channelMode = channelMode,
            volumeBoost = volumeBoost,
            fadeMode = fadeMode,
        )
        FLAC -> EncodingPreset(
            format = FLAC,
            monoBitrateKbps = 450,
            stereoBitrateKbps = 900,
            preferDirectRemux = false,
            quality = quality,
            channelMode = channelMode,
            volumeBoost = volumeBoost,
            fadeMode = fadeMode,
        )
        OGG -> {
            val (mono, stereo) = when (quality) {
                AudioQualityPreset.STANDARD -> 48 to 96
                AudioQualityPreset.HIGH -> 64 to 128
                AudioQualityPreset.ULTRA -> 96 to 192
            }
            EncodingPreset(
                format = OGG,
                monoBitrateKbps = mono,
                stereoBitrateKbps = stereo,
                preferDirectRemux = false,
                quality = quality,
                channelMode = channelMode,
                volumeBoost = volumeBoost,
                fadeMode = fadeMode,
            )
        }
    }

    companion object {
        val DEFAULT: OutputFormat = M4A

        fun supportedEntries(sdkInt: Int = Build.VERSION.SDK_INT): List<OutputFormat> {
            return entries.filter { it.isSupportedOnSdk(sdkInt) }
        }

        fun fromStorageKeyRaw(key: String?): OutputFormat {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }

        fun fromStorageKey(key: String?, sdkInt: Int = Build.VERSION.SDK_INT): OutputFormat {
            val parsed = fromStorageKeyRaw(key)
            return if (parsed.isSupportedOnSdk(sdkInt)) parsed else DEFAULT
        }
    }
}

enum class AudioQualityPreset(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    STANDARD("STANDARD", R.string.quality_standard),
    HIGH("HIGH", R.string.quality_high),
    ULTRA("ULTRA", R.string.quality_ultra),
    ;

    companion object {
        val DEFAULT: AudioQualityPreset = HIGH

        fun fromStorageKey(key: String?): AudioQualityPreset {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}

enum class ChannelModePreference(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    AUTO("AUTO", R.string.channel_mode_auto),
    MONO("MONO", R.string.channel_mode_mono),
    ;

    companion object {
        val DEFAULT: ChannelModePreference = AUTO

        fun fromStorageKey(key: String?): ChannelModePreference {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}

enum class VolumeBoostMode(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    OFF("OFF", R.string.volume_boost_off),
    NORMALIZE("NORMALIZE", R.string.volume_boost_on),
    AUTO_PEAK("AUTO_PEAK", R.string.volume_boost_auto_peak),
    ;

    companion object {
        val DEFAULT: VolumeBoostMode = OFF

        fun fromStorageKey(key: String?): VolumeBoostMode {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}

enum class FadeMode(
    val storageKey: String,
    val durationMs: Long,
    @StringRes val labelRes: Int,
) {
    OFF("OFF", 0L, R.string.fade_mode_off),
    SHORT_500MS("SHORT_500MS", 500L, R.string.fade_mode_short),
    MEDIUM_1S("MEDIUM_1S", 1_000L, R.string.fade_mode_medium),
    LONG_2S("LONG_2S", 2_000L, R.string.fade_mode_long),
    ;

    companion object {
        val DEFAULT: FadeMode = OFF

        fun fromStorageKey(key: String?): FadeMode {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}

data class EncodingPreset(
    val format: OutputFormat,
    val monoBitrateKbps: Int,
    val stereoBitrateKbps: Int,
    val preferDirectRemux: Boolean,
    val quality: AudioQualityPreset = AudioQualityPreset.DEFAULT,
    val channelMode: ChannelModePreference = ChannelModePreference.DEFAULT,
    val volumeBoost: VolumeBoostMode = VolumeBoostMode.DEFAULT,
    val fadeMode: FadeMode = FadeMode.DEFAULT,
) {
    fun bitrateKbpsForChannels(channelCount: Int): Int {
        return if (channelCount <= 1) monoBitrateKbps else stereoBitrateKbps
    }
}
