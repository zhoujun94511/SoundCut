package com.soundcut.app.i18n

import androidx.annotation.StringRes
import com.soundcut.app.R
import java.util.Locale

/**
 * User-selectable application language option.
 * [tag] is empty for [SYSTEM] (follow OS language).
 */
enum class AppLanguage(
    val storageKey: String,
    val tag: String,
    @StringRes val labelRes: Int,
) {
    SYSTEM("SYSTEM", "", R.string.settings_language_system),
    ZH_CN("ZH_CN", "zh-CN", R.string.settings_language_zh),
    EN("EN", "en", R.string.settings_language_en),
    ;

    fun resolveJavaLocale(systemLocale: Locale = Locale.getDefault()): Locale = when (this) {
        ZH_CN -> Locale.SIMPLIFIED_CHINESE
        EN -> Locale.ENGLISH
        SYSTEM -> if (systemLocale.language.equals("zh", ignoreCase = true)) {
            Locale.SIMPLIFIED_CHINESE
        } else {
            Locale.ENGLISH
        }
    }

    companion object {
        val DEFAULT: AppLanguage = SYSTEM

        fun fromStorageKey(key: String?): AppLanguage {
            if (key.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) }
                ?: fromLanguageTag(key)
        }

        fun fromLanguageTag(tag: String?): AppLanguage {
            val normalized = tag?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return when {
                normalized.isEmpty() -> SYSTEM
                normalized.startsWith("zh") -> ZH_CN
                normalized.startsWith("en") -> EN
                else -> SYSTEM
            }
        }
    }
}
