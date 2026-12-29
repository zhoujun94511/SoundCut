package com.soundcut.app.data

import com.soundcut.app.model.OutputFormat
import java.util.Locale

object FileNaming {
    private const val DEFAULT_BASE_NAME = "extracted_audio"
    private const val MAX_BASE_NAME_LENGTH = 80
    private val ILLEGAL_CHARS_REGEX = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val FILESYSTEM_PATH_PREFIX_REGEX = Regex("^(?:[A-Za-z]:[\\\\/]|\\.{1,2}[\\\\/]|[\\\\/])")
    // Reserved DOS / FAT32 / exFAT / FUSE device names rejected on external storage & USB OTG
    private val RESERVED_FAT_NAMES: Set<String> = buildSet {
        addAll(listOf("CON", "PRN", "AUX", "NUL"))
        for (i in 1..9) {
            add("COM$i")
            add("LPT$i")
        }
    }

    /**
     * Generates a safe output display filename from a source video's display name.
     * Preserves Chinese and other Unicode letters, strips the video extension,
     * removes illegal filesystem characters, guards UTF-16 surrogate boundaries and FAT32
     * reserved device names, truncates overly long names, and appends the format extension.
     */
    fun buildOutputDisplayName(sourceDisplayName: String?, format: OutputFormat): String {
        val trimmed = sourceDisplayName?.trim().orEmpty()
        val leafName = if (FILESYSTEM_PATH_PREFIX_REGEX.containsMatchIn(trimmed)) {
            trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
        } else {
            trimmed
        }
        val withoutExt = stripKnownOrLastExtension(leafName)
        val sanitized = sanitizeBaseName(withoutExt)
        return "$sanitized.${format.extension}"
    }

    fun sanitizeBaseName(rawBase: String?): String {
        if (rawBase.isNullOrBlank()) return DEFAULT_BASE_NAME
        var cleaned = ILLEGAL_CHARS_REGEX.replace(rawBase, "_")
        cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
        cleaned = cleaned.trim('.', ' ', '_')
        if (cleaned.isBlank()) return DEFAULT_BASE_NAME
        if (cleaned.length > MAX_BASE_NAME_LENGTH) {
            var end = MAX_BASE_NAME_LENGTH
            // Never split a UTF-16 surrogate pair (e.g. emoji) in half
            if (Character.isHighSurrogate(cleaned[end - 1])) {
                end -= 1
            }
            cleaned = cleaned.substring(0, end).trim('.', ' ', '_')
        }
        if (cleaned.isBlank()) return DEFAULT_BASE_NAME
        if (cleaned.uppercase(Locale.ROOT) in RESERVED_FAT_NAMES) {
            cleaned = "audio_$cleaned"
        }
        return cleaned
    }

    private fun stripKnownOrLastExtension(name: String): String {
        if (name.isBlank()) return ""
        val lastDot = name.lastIndexOf('.')
        if (lastDot <= 0 || lastDot == name.length - 1) return name
        val ext = name.substring(lastDot + 1)
        return if (ext.length in 1..6 && ext.all { it.isLetterOrDigit() }) {
            name.substring(0, lastDot)
        } else {
            name
        }
    }
}
