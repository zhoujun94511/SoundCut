package com.soundcut.app.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

val LocalAppLanguage = compositionLocalOf { AppLanguage.SYSTEM }

/**
 * Unified Android Resources-backed i18n component bridge:
 *
 * CRITICAL SUBCOMPOSITION GUARANTEE:
 * Material 3 `ModalBottomSheet`, `AlertDialog`, and `Popup` spawn a separate Android `Dialog` window
 * whose root `ComposeView` resets `LocalContext` and `LocalConfiguration` back to the unwrapped
 * Activity/Dialog window context. Therefore [AppI18n.s] NEVER trusts `LocalContext.current.resources`
 * directly; it always resolves strings through a cached locale-specific configuration context derived
 * from [LocalAppLanguage] / [activeLanguage], guaranteeing 100% consistent localization across main
 * screens, bottom sheets, dialogs, popups, foreground services, and share intents.
 */
object AppI18n {
    var activeLanguage: AppLanguage by mutableStateOf(AppLanguage.SYSTEM)
        private set

    private var systemLocaleEpoch: Int by mutableIntStateOf(0)

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var localizedAppContext: Context? = null

    private val localeContextCache = ConcurrentHashMap<String, Context>()

    /**
     * Reads OS per-app locale on Android 13+ if the user changed it from System Settings.
     */
    fun readSystemPerAppLanguage(context: Context): AppLanguage? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val locales = runCatching {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales
        }.getOrNull() ?: return null
        return if (locales.isEmpty) {
            AppLanguage.SYSTEM
        } else {
            AppLanguage.fromLanguageTag(locales.get(0)?.toLanguageTag())
        }
    }

    /**
     * Applies [language] to the in-memory localized configuration context immediately and optionally
     * syncs Android 13+ per-app [LocaleManager] when [syncSystemLocaleManager] is true.
     */
    fun applyLanguage(
        context: Context,
        language: AppLanguage,
        syncSystemLocaleManager: Boolean = false,
    ) {
        val appCtx = context.applicationContext ?: context
        appContextRef = appCtx
        localizedAppContext = resolveLocalizedContext(appCtx, language)
        activeLanguage = language

        if (syncSystemLocaleManager && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = appCtx.getSystemService(LocaleManager::class.java)
                val desired = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
                if (lm != null && lm.applicationLocales != desired) {
                    lm.applicationLocales = desired
                }
            }
        }
    }

    /**
     * Resolves a cached [Context] configured for [language]'s target [Locale] (zh-CN or en),
     * completely independent of whether the caller is inside a `Dialog` / `ModalBottomSheet` window.
     */
    fun resolveLocalizedContext(base: Context, language: AppLanguage): Context {
        val appCtx = base.applicationContext ?: appContextRef ?: base
        appContextRef = appCtx
        val systemLocale = resolveDeviceLocale(appCtx)
        val targetLocale = language.resolveJavaLocale(systemLocale)
        val cacheKey = targetLocale.toLanguageTag()
        return localeContextCache.getOrPut(cacheKey) {
            createLocalizedContext(appCtx, targetLocale)
        }
    }

    /**
     * Builds a ContextWrapper whose [Resources] and [Configuration] resolve strings in [language],
     * while delegating Activity/Window/LayoutInflater services to the original [base] Context.
     */
    fun wrapContext(base: Context, language: AppLanguage): Context {
        val configContext = resolveLocalizedContext(base, language)
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = configContext.resources
        }
    }

    /**
     * Non-Composable localized string accessor for Activities, Services, and UiText resolution.
     */
    fun getString(context: Context, @StringRes resId: Int, vararg args: Any): String {
        val ctx = localizedAppContext ?: resolveLocalizedContext(context, activeLanguage)
        return formatResource(ctx, resId, *args)
    }

    /**
     * Compose-aware localized string accessor.
     * Always resolves through [resolveLocalizedContext] for the active [LocalAppLanguage] /
     * [activeLanguage], so `ModalBottomSheet`, `AlertDialog`, and `Popup` windows never fall back
     * to the OS window locale.
     */
    @Composable
    @ReadOnlyComposable
    fun s(@StringRes resId: Int, vararg args: Any): String {
        @Suppress("UNUSED_VARIABLE")
        val epoch = systemLocaleEpoch
        val globalLang = activeLanguage
        val localLang = LocalAppLanguage.current
        // If a Dialog/Popup subcomposition did not inherit LocalAppLanguage (or inherited default),
        // prefer the explicitly active language synchronized by ProvideAppI18n / ViewModel.
        val effectiveLang = if (localLang != AppLanguage.SYSTEM || globalLang == AppLanguage.SYSTEM) {
            localLang
        } else {
            globalLang
        }
        val baseCtx = LocalContext.current
        val localizedCtx = resolveLocalizedContext(baseCtx, effectiveLang)
        return formatResource(localizedCtx, resId, *args)
    }

    /**
     * Resolves whether Simplified Chinese is currently the active rendered UI language.
     */
    fun isChineseActive(context: Context, language: AppLanguage = activeLanguage): Boolean {
        val systemLocale = resolveDeviceLocale(context.applicationContext ?: context)
        return language.resolveJavaLocale(systemLocale).language.equals("zh", ignoreCase = true)
    }

    fun onSystemConfigurationChanged(context: Context, language: AppLanguage = activeLanguage) {
        localeContextCache.clear()
        applyLanguage(context, language, syncSystemLocaleManager = false)
        systemLocaleEpoch++
    }

    fun invalidateCache() {
        localeContextCache.clear()
        appContextRef?.let { ctx ->
            localizedAppContext = resolveLocalizedContext(ctx, activeLanguage)
        }
    }

    private fun createLocalizedContext(base: Context, locale: Locale): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    private fun resolveDeviceLocale(context: Context): Locale {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sysLocales = runCatching {
                context.getSystemService(LocaleManager::class.java)?.systemLocales
            }.getOrNull()
            if (sysLocales != null && !sysLocales.isEmpty) {
                return sysLocales.get(0) ?: Locale.getDefault()
            }
        }
        return Resources.getSystem().configuration.locales.get(0) ?: Locale.getDefault()
    }

    private fun formatResource(ctx: Context, @StringRes resId: Int, vararg args: Any): String {
        return if (args.isEmpty()) {
            runCatching { ctx.getString(resId) }.getOrDefault("")
        } else {
            runCatching {
                ctx.getString(resId, *args)
            }.recoverCatching {
                ctx.getString(resId, *args.map { it.toString() }.toTypedArray())
            }.getOrElse {
                runCatching { ctx.getString(resId) }.getOrDefault("")
            }
        }
    }
}

/**
 * Root Compose i18n Provider Component:
 * Synchronizes [AppI18n.activeLanguage] and injects [LocalAppLanguage], localized [LocalContext],
 * and localized [LocalConfiguration] across the entire Compose hierarchy.
 */
@Composable
fun ProvideAppI18n(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val wrappedContext = remember(baseContext, baseConfiguration, language) {
        AppI18n.wrapContext(baseContext, language)
    }
    val localizedConfiguration = remember(wrappedContext) {
        wrappedContext.resources.configuration
    }
    SideEffect {
        if (AppI18n.activeLanguage != language) {
            AppI18n.applyLanguage(baseContext, language, syncSystemLocaleManager = false)
        }
    }
    CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalContext provides wrappedContext,
        LocalConfiguration provides localizedConfiguration,
        content = content,
    )
}
