package com.soundcut.app.model

import androidx.annotation.StringRes
import com.soundcut.app.R

enum class ThemePreference(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    SYSTEM("SYSTEM", R.string.settings_theme_system),
    LIGHT("LIGHT", R.string.settings_theme_light),
    DARK("DARK", R.string.settings_theme_dark),
    ;

    companion object {
        val DEFAULT: ThemePreference = SYSTEM

        fun fromStorageKey(key: String?): ThemePreference {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}
