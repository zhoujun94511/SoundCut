package com.soundcut.app.export

import android.net.Uri
import androidx.core.content.FileProvider
import com.soundcut.app.R
import com.soundcut.app.model.OutputFormat

/** FileProvider that reports the canonical MIME type for each output format. */
class AudioFileProvider : FileProvider(R.xml.file_paths) {
    override fun getType(uri: Uri): String? {
        val name = uri.lastPathSegment.orEmpty().lowercase()
        val format = OutputFormat.entries.firstOrNull { name.endsWith(".${it.extension}") }
        return format?.mimeType ?: super.getType(uri)
    }
}
