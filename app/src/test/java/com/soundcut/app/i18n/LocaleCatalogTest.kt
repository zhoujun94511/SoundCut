package com.soundcut.app.i18n

import com.soundcut.app.model.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Multi-language catalog & source-code i18n compliance gate:
 *
 * Executed automatically before every Debug & Release build (`validateLocaleCatalog` task):
 * 1. Verifies 100% identical string resource keys and non-blank translations across `values/` and `values-zh/`.
 * 2. Scans `values/strings.xml` and `values-zh/strings.xml` to prevent mixed Chinese/English UI copy.
 * 3. Scans every `.kt` file under `src/main/java` to forbid hardcoded CJK UI literals, hardcoded
 *    `Text("...")` UI strings, or `stringResource(` calls bypassing [AppI18n.s] (which would break
 *    inside `ModalBottomSheet` / `AlertDialog` subcomposition windows).
 */
class LocaleCatalogTest {

    private fun resolveModuleFile(relPath: String): File {
        val direct = File(relPath)
        if (direct.exists()) return direct
        val fromRoot = File("app/$relPath")
        if (fromRoot.exists()) return fromRoot
        return direct
    }

    @Test
    fun stringResourcesHaveIdenticalKeysNonBlankValuesAndNoLanguageMixing() {
        val enFile = resolveModuleFile("src/main/res/values/strings.xml")
        val zhFile = resolveModuleFile("src/main/res/values-zh/strings.xml")
        assertTrue("Missing values/strings.xml at ${enFile.absolutePath}", enFile.exists())
        assertTrue("Missing values-zh/strings.xml at ${zhFile.absolutePath}", zhFile.exists())

        val enMap = parseStringsXml(enFile)
        val zhMap = parseStringsXml(zhFile)
        assertTrue("English strings catalog is empty", enMap.isNotEmpty())
        assertEquals(
            "Key mismatch! Only in values: ${enMap.keys - zhMap.keys}; only in values-zh: ${zhMap.keys - enMap.keys}",
            enMap.keys,
            zhMap.keys,
        )

        val cjkRegex = Regex("[\\u4e00-\\u9fff]")
        // Only explicit language-selector autonyms may contain Chinese characters inside English values/strings.xml
        val allowedCjkKeysInEn = setOf("string/settings_language_zh", "string/welcome_language_toggle")
        // Keys in values-zh/strings.xml that legitimately consist of pure technical symbols/acronyms/format patterns
        val allowedPureAsciiKeysInZh = setOf(
            "string/format_m4a",
            "string/format_mp3",
            "string/format_wav",
            "string/format_flac",
            "string/format_ogg",
            "string/batch_progress_badge",
            "string/settings_language_en",
            "string/welcome_language_toggle",
            "string/splash_brand_sub",
            "string/settings_license_jump3r",
            "string/progress_percent",
            "string/trim_range_value",
            "string/playback_speed_format",
            "string/settings_version_value",
        )

        val violations = mutableListOf<String>()
        enMap.forEach { (k, v) ->
            if (v.isBlank()) violations += "Blank English string for '$k'"
            if (k !in allowedCjkKeysInEn && cjkRegex.containsMatchIn(v)) {
                violations += "Unexpected CJK characters in English values/strings.xml '$k': $v"
            }
        }
        zhMap.forEach { (k, v) ->
            if (v.isBlank()) violations += "Blank Chinese string for '$k'"
            if (k !in allowedPureAsciiKeysInZh && !cjkRegex.containsMatchIn(v)) {
                violations += "Untranslated ASCII-only string in Chinese values-zh/strings.xml '$k': $v"
            }
            if (v.contains("OFFLINE ENGINE", ignoreCase = true) || v.contains(" / EN")) {
                violations += "Mixed Chinese/English copy in values-zh/strings.xml '$k': $v"
            }
        }
        assertTrue("i18n resource catalog violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun kotlinSourcesContainNoHardcodedCjkNoDirectStringResourceAndNoHardcodedUiText() {
        val javaRoot = resolveModuleFile("src/main/java")
        assertTrue("Missing src/main/java at ${javaRoot.absolutePath}", javaRoot.exists())

        val cjkRegex = Regex("[\\u4e00-\\u9fff]")
        val blockCommentRegex = Regex("/\\*[\\s\\S]*?\\*/")
        val lineCommentRegex = Regex("//.*$")
        val forbiddenStringResourceRegex = Regex("\\bstringResource\\s*\\(")
        val hardcodedUiTextCallRegex = Regex("\\bText\\s*\\(\\s*(?:text\\s*=\\s*)?\"([^\"]+)\"")

        val violations = mutableListOf<String>()
        javaRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val raw = file.readText(Charsets.UTF_8)
                val withoutBlockComments = blockCommentRegex.replace(raw) { match ->
                    // Preserve line numbers by keeping newline characters
                    match.value.map { ch -> if (ch == '\n') '\n' else ' ' }.joinToString("")
                }
                val rel = file.relativeTo(javaRoot).path.replace('\\', '/')
                withoutBlockComments.lines().forEachIndexed { idx, rawLine ->
                    val codeLine = lineCommentRegex.replace(rawLine, "")
                    val lineNo = idx + 1
                    if (cjkRegex.containsMatchIn(codeLine)) {
                        violations += "$rel:$lineNo contains hardcoded CJK in executable Kotlin code: ${codeLine.trim()}"
                    }
                    if (forbiddenStringResourceRegex.containsMatchIn(codeLine)) {
                        violations += "$rel:$lineNo calls stringResource(...) directly; use AppI18n.s(...) so Dialog/BottomSheet windows stay synced"
                    }
                    if (rel.contains("/ui/") || rel.endsWith("MainActivity.kt")) {
                        hardcodedUiTextCallRegex.findAll(codeLine).forEach { m ->
                            val literal = m.groupValues[1]
                            // Only pure punctuation/extension suffix like ".mp3" is non-translatable
                            if (!literal.startsWith(".")) {
                                violations += "$rel:$lineNo contains hardcoded Text(\"$literal\") literal; move to strings.xml"
                            }
                        }
                    }
                }
            }

        assertTrue(
            "Kotlin i18n source-code violations (${violations.size}):\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun localesConfigDeclaresEnAndZhCn() {
        val configFile = resolveModuleFile("src/main/res/xml/locales_config.xml")
        assertTrue("Missing res/xml/locales_config.xml", configFile.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(configFile)
        val nodes = doc.documentElement.getElementsByTagName("locale")
        val locales = mutableSetOf<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttribute("android:name").ifBlank { el.getAttribute("name") }
            if (name.isNotBlank()) locales.add(name)
        }
        assertEquals(setOf("en", "zh-CN"), locales)
    }

    @Test
    fun appLanguageAndThemePreferenceResolveCleanly() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorageKey(null))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromStorageKey("ZH_CN"))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromLanguageTag("zh-Hans-CN"))
        assertEquals(AppLanguage.EN, AppLanguage.fromLanguageTag("en-US"))

        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.ZH_CN.resolveJavaLocale(Locale.US))
        assertEquals(Locale.ENGLISH, AppLanguage.EN.resolveJavaLocale(Locale.CHINA))
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.SYSTEM.resolveJavaLocale(Locale.SIMPLIFIED_CHINESE))
        assertEquals(Locale.ENGLISH, AppLanguage.SYSTEM.resolveJavaLocale(Locale.FRANCE))

        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromStorageKey(null))
        assertEquals(ThemePreference.LIGHT, ThemePreference.fromStorageKey("LIGHT"))
        assertEquals(ThemePreference.DARK, ThemePreference.fromStorageKey("dark"))
    }

    private fun parseStringsXml(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val root = doc.documentElement
        val out = linkedMapOf<String, String>()
        for (tag in listOf("string", "plurals", "string-array")) {
            val nodes = root.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                if (el.getAttribute("translatable") != "false") {
                    out["$tag/${el.getAttribute("name")}"] = el.textContent.orEmpty().trim()
                }
            }
        }
        return out
    }
}
