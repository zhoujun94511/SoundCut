package com.soundcut.app.i18n

import android.content.Context
import androidx.annotation.StringRes

/**
 * Componentized localizable text carrier:
 * ViewModels and domain coordinators emit [UiText] with resource IDs & arguments rather than
 * hardcoded strings, resolving dynamically against the active [AppI18n] configuration.
 */
sealed interface UiText {
    data class Res(
        @StringRes val id: Int,
        val args: List<Any> = emptyList(),
    ) : UiText

    data class Raw(val text: String) : UiText

    fun resolve(context: Context): String = when (this) {
        is Res -> AppI18n.getString(context, id, *args.toTypedArray())
        is Raw -> text
    }

    companion object {
        fun of(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())
    }
}
