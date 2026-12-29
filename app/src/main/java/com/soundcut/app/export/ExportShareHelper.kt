package com.soundcut.app.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.soundcut.app.model.AudioRecord
import java.io.File
import java.io.FileInputStream
import java.io.IOException

object ExportShareHelper {
    private const val COPY_BUFFER_SIZE = 64 * 1024
    const val PUBLIC_MUSIC_SUBFOLDER = "Music/SoundCut"

    val supportsZeroPermissionMusicSave: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * Zero-permission one-tap export into Android 10+ (API 29+) public `Music/SoundCut/` via
     * scoped [MediaStore.Audio.Media]. Automatically indexes title/duration/MIME in system media library.
     */
    fun saveToSystemMusicLibrary(
        context: Context,
        record: AudioRecord,
        sourceFile: File,
    ): Result<Uri> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("MediaStore scoped write requires API 29+"))
        }
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return Result.failure(IOException("Source audio file does not exist"))
        }
        val resolver = context.contentResolver
        val baseTitle = record.displayFileName.substringBeforeLast('.', record.displayFileName)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, record.displayFileName)
            put(MediaStore.Audio.Media.TITLE, baseTitle)
            put(MediaStore.Audio.Media.MIME_TYPE, record.format.mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/SoundCut")
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            if (record.durationMs > 0L) {
                put(MediaStore.Audio.Media.DURATION, record.durationMs)
            }
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        var itemUri: Uri? = null
        return try {
            itemUri = resolver.insert(collection, values)
                ?: throw IOException("MediaStore.insert returned null URI")
            val outStream = resolver.openOutputStream(itemUri)
                ?: throw IOException("MediaStore openOutputStream returned null")
            var written = 0L
            outStream.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                    }
                    output.flush()
                }
            }
            if (written != sourceFile.length()) {
                throw IOException("Incomplete MediaStore write ($written/${sourceFile.length()})")
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
            Result.success(itemUri)
        } catch (e: Exception) {
            if (itemUri != null) {
                runCatching { resolver.delete(itemUri, null, null) }
            }
            Result.failure(e)
        }
    }

    /**
     * Copies a private extracted audio file to a user-selected SAF destination URI.
     * On write failure, attempts to remove the incomplete document if the provider supports deletion.
     */
    fun copyToDestinationUri(
        context: Context,
        sourceFile: File,
        destinationUri: Uri,
    ): Result<Unit> {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return Result.failure(IOException("Source audio file does not exist"))
        }
        return try {
            val resolver = context.contentResolver
            val outStream = try {
                resolver.openOutputStream(destinationUri, "wt")
            } catch (_: IllegalArgumentException) {
                resolver.openOutputStream(destinationUri, "w")
            } catch (_: java.io.FileNotFoundException) {
                resolver.openOutputStream(destinationUri, "w")
            } ?: throw IOException("ContentResolver returned null OutputStream")
            var written = 0L
            outStream.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                    }
                    output.flush()
                }
            }
            if (written != sourceFile.length()) throw IOException("Incomplete export")
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, destinationUri)
            }
            Result.failure(e)
        }
    }

    /**
     * Builds an ACTION_SEND Intent using FileProvider with temporary read permission
     * and the exact MIME type recorded on [record].
     */
    fun createShareIntent(
        context: Context,
        record: AudioRecord,
        sourceFile: File,
        chooserTitle: String,
    ): Intent? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, sourceFile, record.displayFileName)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = record.format.mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_TITLE, record.displayFileName)
            clipData = ClipData.newUri(context.contentResolver, record.displayFileName, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Builds an ACTION_SEND_MULTIPLE Intent for batch sharing multiple extracted audio files.
     */
    fun createBatchShareIntent(
        context: Context,
        items: List<Pair<AudioRecord, File>>,
        chooserTitle: String,
    ): Intent? {
        val valid = items.filter { (_, f) -> f.exists() && f.length() > 0L }
        if (valid.isEmpty()) return null
        if (valid.size == 1) {
            val (rec, file) = valid.first()
            return createShareIntent(context, rec, file, chooserTitle)
        }
        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>(valid.size)
        var clipData: ClipData? = null
        val distinctMimes = mutableSetOf<String>()

        for ((rec, file) in valid) {
            val uri = FileProvider.getUriForFile(context, authority, file, rec.displayFileName)
            uris.add(uri)
            distinctMimes.add(rec.format.mimeType)
            if (clipData == null) {
                clipData = ClipData.newUri(context.contentResolver, rec.displayFileName, uri)
            } else {
                clipData.addItem(ClipData.Item(uri))
            }
        }
        val mime = if (distinctMimes.size == 1) distinctMimes.first() else "audio/*"
        val sendIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            this.clipData = clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Builds a share intent for the privacy-sanitized diagnostic log report.
     */
    fun createDiagnosticShareIntent(
        context: Context,
        logFile: File,
        chooserTitle: String,
    ): Intent? {
        if (!logFile.exists() || logFile.length() <= 0L) return null
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, logFile, logFile.name)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, logFile.name)
            clipData = ClipData.newUri(context.contentResolver, logFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
