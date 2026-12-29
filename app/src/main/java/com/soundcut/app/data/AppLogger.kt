package com.soundcut.app.data

import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Privacy-safe diagnostic logger with 512 KB x 2 ring-buffer file persistence:
 * - Records processing path, codec/sampleRate/channels, elapsed ms, and error codes.
 * - Never writes full URIs, filenames, or private filesystem paths (even inside Throwable messages).
 * - Supports exporting a sanitized `.txt` diagnostic report for offline troubleshooting.
 */
object AppLogger {
    private const val TAG = "AudioExtractor"
    private const val MAX_LOG_FILE_BYTES = 512 * 1024L
    private const val CURRENT_LOG_NAME = "diagnostic.log"
    private const val ROTATED_LOG_NAME = "diagnostic.log.1"
    private const val EXPORT_LOG_NAME = "soundcut_diagnostic_report.txt"

    private val SENSITIVE_PATH_REGEX = Regex("(content://\\S+|file://\\S+|/data/\\S+|/storage/\\S+|/sdcard/\\S+)")
    private val fileLock = Any()

    @Volatile
    private var logsDir: File? = null

    @Volatile
    private var appVersion: String = "1.1.0"

    @Volatile
    private var verboseEnabled: Boolean = true

    fun init(
        directory: File,
        versionName: String = "1.1.0",
        verboseCompiled: Boolean = true,
    ) {
        synchronized(fileLock) {
            directory.mkdirs()
            logsDir = directory
            appVersion = versionName
            verboseEnabled = verboseCompiled
        }
    }

    fun sanitize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        return SENSITIVE_PATH_REGEX.replace(text, "<redacted>")
    }

    fun debug(event: String, details: String = "") {
        if (!verboseEnabled) return
        runCatching {
            val clean = sanitize(details)
            val msg = if (clean.isBlank()) event else "$event | $clean"
            Log.d(TAG, msg)
        }
    }

    fun info(event: String, details: String = "") {
        runCatching {
            val clean = sanitize(details)
            val msg = if (clean.isBlank()) event else "$event | $clean"
            Log.i(TAG, msg)
            appendToDisk("INFO", msg)
        }
    }

    fun warn(event: String, details: String = "") {
        runCatching {
            val clean = sanitize(details)
            val msg = if (clean.isBlank()) event else "$event | $clean"
            Log.w(TAG, msg)
            appendToDisk("WARN", msg)
        }
    }

    fun error(event: String, details: String = "", throwable: Throwable? = null) {
        runCatching {
            val clean = sanitize(details)
            val errSummary = throwable?.let {
                "cause=${it.javaClass.simpleName}(${sanitize(it.message).take(120)})"
            }.orEmpty()
            val combined = listOf(clean, errSummary).filter { it.isNotBlank() }.joinToString(" ")
            val msg = if (combined.isBlank()) event else "$event | $combined"
            Log.e(TAG, msg)
            appendToDisk("ERROR", msg)
        }
    }

    /**
     * Builds a sanitized diagnostic bundle inside `logsDir` ready for FileProvider sharing.
     */
    fun buildExportFile(): File? {
        val dir = logsDir ?: return null
        return synchronized(fileLock) {
            runCatching {
                dir.mkdirs()
                val exportFile = File(dir, EXPORT_LOG_NAME)
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
                val header = buildString {
                    appendLine("=== SoundCut Privacy-Safe Diagnostic Report ===")
                    appendLine("Generated: $ts")
                    appendLine("AppVersion: $appVersion")
                    appendLine("AndroidSDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE.orEmpty()})")
                    appendLine("ABIs: ${(Build.SUPPORTED_ABIS ?: emptyArray()).joinToString(",")}")
                    appendLine("Policy: Zero filenames, URIs, or user paths are recorded.")
                    appendLine("===============================================")
                }
                val rotated = File(dir, ROTATED_LOG_NAME)
                val current = File(dir, CURRENT_LOG_NAME)
                FileOutputStream(exportFile, false).bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(header)
                    if (rotated.exists()) {
                        writer.write(rotated.readText(Charsets.UTF_8))
                    }
                    if (current.exists()) {
                        writer.write(current.readText(Charsets.UTF_8))
                    }
                    if (!rotated.exists() && !current.exists()) {
                        writer.write("(No diagnostic events recorded yet)\n")
                    }
                }
                exportFile
            }.getOrNull()
        }
    }

    fun clearLogs() {
        val dir = logsDir ?: return
        synchronized(fileLock) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun appendToDisk(level: String, sanitizedMessage: String) {
        val dir = logsDir ?: return
        synchronized(fileLock) {
            runCatching {
                dir.mkdirs()
                val current = File(dir, CURRENT_LOG_NAME)
                if (current.exists() && current.length() >= MAX_LOG_FILE_BYTES) {
                    val rotated = File(dir, ROTATED_LOG_NAME)
                    if (rotated.exists()) rotated.delete()
                    current.renameTo(rotated)
                }
                val ts = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val line = "$ts [$level] $sanitizedMessage\n"
                FileOutputStream(File(dir, CURRENT_LOG_NAME), true).use { out ->
                    out.write(line.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }
}
