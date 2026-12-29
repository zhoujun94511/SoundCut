package com.soundcut.app.model

import org.json.JSONObject

enum class ProcessingPath(val key: String) {
    M4A_DIRECT_REMUX("m4a_direct_remux"),
    M4A_AAC_TRANSCODE("m4a_aac_transcode"),
    MP3_LAME_ENCODE("mp3_lame_encode"),
    WAV_PCM_WRITE("wav_pcm_write"),
    FLAC_ENCODE("flac_encode"),
    OGG_OPUS_ENCODE("ogg_opus_encode"),
    ;

    companion object {
        fun fromKey(key: String?): ProcessingPath {
            return entries.firstOrNull { it.key == key } ?: M4A_DIRECT_REMUX
        }
    }
}

data class AudioRecord(
    val id: String,
    val internalFileName: String,
    val displayFileName: String,
    val format: OutputFormat,
    val durationMs: Long,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val isSaved: Boolean = false,
    val trackIndex: Int = 0,
    val trackLanguage: String? = null,
    val sampleRate: Int = 0,
    val channelCount: Int = 0,
    val processingPath: ProcessingPath = ProcessingPath.M4A_DIRECT_REMUX,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("internalFileName", internalFileName)
        put("displayFileName", displayFileName)
        put("format", format.storageKey)
        put("durationMs", durationMs)
        put("sizeBytes", sizeBytes)
        put("createdAtMs", createdAtMs)
        put("isSaved", isSaved)
        put("trackIndex", trackIndex)
        if (trackLanguage != null) {
            put("trackLanguage", trackLanguage)
        }
        put("sampleRate", sampleRate)
        put("channelCount", channelCount)
        put("processingPath", processingPath.key)
    }

    companion object {
        fun fromJson(obj: JSONObject): AudioRecord? {
            val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: return null
            val internalFileName = obj.optString("internalFileName", "").takeIf { it.isNotBlank() } ?: return null
            val displayFileName = obj.optString("displayFileName", "").takeIf { it.isNotBlank() } ?: return null
            val format = OutputFormat.fromStorageKeyRaw(obj.optString("format", ""))
            val lang = obj.optString("trackLanguage", "").takeIf { it.isNotBlank() }
            return AudioRecord(
                id = id,
                internalFileName = internalFileName,
                displayFileName = displayFileName,
                format = format,
                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                createdAtMs = obj.optLong("createdAtMs", 0L),
                isSaved = obj.optBoolean("isSaved", false),
                trackIndex = obj.optInt("trackIndex", 0),
                trackLanguage = lang,
                sampleRate = obj.optInt("sampleRate", 0),
                channelCount = obj.optInt("channelCount", 0),
                processingPath = ProcessingPath.fromKey(obj.optString("processingPath", "")),
            )
        }
    }
}
