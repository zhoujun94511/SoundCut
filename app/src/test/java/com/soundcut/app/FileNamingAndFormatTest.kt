package com.soundcut.app

import com.soundcut.app.data.AppLogger
import com.soundcut.app.data.FileNaming
import com.soundcut.app.model.OutputFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamingAndFormatTest {

    @Test
    fun outputFormatDefaultAndMappingsAreCorrect() {
        assertEquals(OutputFormat.M4A, OutputFormat.DEFAULT)
        assertEquals(OutputFormat.M4A, OutputFormat.fromStorageKey(null))
        assertEquals(OutputFormat.M4A, OutputFormat.fromStorageKey("invalid"))
        assertEquals(OutputFormat.MP3, OutputFormat.fromStorageKey("MP3"))
        assertEquals(OutputFormat.MP3, OutputFormat.fromStorageKey("mp3"))

        assertEquals("m4a", OutputFormat.M4A.extension)
        assertEquals("audio/mp4", OutputFormat.M4A.mimeType)
        assertEquals("mp3", OutputFormat.MP3.extension)
        assertEquals("audio/mpeg", OutputFormat.MP3.mimeType)
        assertEquals("wav", OutputFormat.WAV.extension)
        assertEquals("audio/wav", OutputFormat.WAV.mimeType)
        assertEquals("flac", OutputFormat.FLAC.extension)
        assertEquals("audio/flac", OutputFormat.FLAC.mimeType)
        assertEquals("ogg", OutputFormat.OGG.extension)
        assertEquals("audio/ogg", OutputFormat.OGG.mimeType)

        val mp3Preset = OutputFormat.MP3.defaultPreset()
        assertEquals(96, mp3Preset.bitrateKbpsForChannels(1))
        assertEquals(192, mp3Preset.bitrateKbpsForChannels(2))

        val wavHeader = com.soundcut.app.media.WavExtractorPipeline.buildWavHeader(48_000, 2, 192_000L)
        assertEquals(44, wavHeader.size)
        assertEquals('R'.code.toByte(), wavHeader[0])
        assertEquals('I'.code.toByte(), wavHeader[1])
        assertEquals('W'.code.toByte(), wavHeader[8])
        assertEquals('d'.code.toByte(), wavHeader[36])
    }

    @Test
    fun fileNamingPreservesChineseAndStripsVideoExtension() {
        assertEquals(
            "我的会议录像.m4a",
            FileNaming.buildOutputDisplayName("我的会议录像.mp4", OutputFormat.M4A),
        )
        assertEquals(
            "我的会议录像.mp3",
            FileNaming.buildOutputDisplayName("我的会议录像.MOV", OutputFormat.MP3),
        )
    }

    @Test
    fun fileNamingHandlesEmptyIllegalAndOverlyLongNames() {
        assertEquals(
            "extracted_audio.m4a",
            FileNaming.buildOutputDisplayName(null, OutputFormat.M4A),
        )
        assertEquals(
            "extracted_audio.mp3",
            FileNaming.buildOutputDisplayName("   ", OutputFormat.MP3),
        )
        assertEquals(
            "a_b_c_d.m4a",
            FileNaming.buildOutputDisplayName("a/b:c*d?.mp4", OutputFormat.M4A),
        )
        val longName = "非常长的视频名称".repeat(20) + ".mp4"
        val out = FileNaming.buildOutputDisplayName(longName, OutputFormat.MP3)
        assertTrue(out.endsWith(".mp3"))
        assertTrue(out.length <= 84)
    }

    @Test
    fun fileNamingProtectsUtf16SurrogatePairsAndFat32ReservedNames() {
        // 79 ASCII chars + 1 emoji (2 UTF-16 code units = 81 chars total) -> must cut cleanly at 79, never leaving lone high surrogate
        val emojiBoundary = "a".repeat(79) + "\uD83C\uDFB5" + "extra.mp4"
        val out = FileNaming.buildOutputDisplayName(emojiBoundary, OutputFormat.M4A)
        assertEquals("a".repeat(79) + ".m4a", out)
        assertFalse(out.any { Character.isSurrogate(it) })

        // FAT32 / exFAT / FUSE reserved DOS device names
        assertEquals("audio_CON.m4a", FileNaming.buildOutputDisplayName("CON.mp4", OutputFormat.M4A))
        assertEquals("audio_aux.mp3", FileNaming.buildOutputDisplayName("aux.mov", OutputFormat.MP3))
        assertEquals("audio_COM1.mp3", FileNaming.buildOutputDisplayName("COM1.mkv", OutputFormat.MP3))
        assertEquals("audio_LPT9.m4a", FileNaming.buildOutputDisplayName("LPT9.webm", OutputFormat.M4A))

        // Provider DISPLAY_NAME containing directory prefixes must strip path segments cleanly
        assertEquals("我的视频.m4a", FileNaming.buildOutputDisplayName("../../Movies/2026/我的视频.mp4", OutputFormat.M4A))
        assertEquals("clip.mp3", FileNaming.buildOutputDisplayName("C:\\Videos\\clip.mov", OutputFormat.MP3))
    }

    @Test
    fun appLoggerRedactsUrisAndPrivateFilesystemPaths() {
        val raw = "Failed reading content://media/external/video/media/9175 and /data/user/0/com.soundcut.app/files/a.m4a or /sdcard/Movies/test.mp4"
        val clean = AppLogger.sanitize(raw)
        assertFalse(clean.contains("content://"))
        assertFalse(clean.contains("/data/user/0"))
        assertFalse(clean.contains("/sdcard/"))
        assertTrue(clean.contains("<redacted>"))
    }

    @Test
    fun oggIsHiddenAndFallsBackToM4aBelowApi29() {
        assertFalse(OutputFormat.OGG.isSupportedOnSdk(28))
        assertTrue(OutputFormat.OGG.isSupportedOnSdk(29))
        assertFalse(OutputFormat.OGG in OutputFormat.supportedEntries(28))
        assertTrue(OutputFormat.OGG in OutputFormat.supportedEntries(29))
        assertEquals(OutputFormat.M4A, OutputFormat.fromStorageKey("OGG", sdkInt = 28))
        assertEquals(OutputFormat.OGG, OutputFormat.fromStorageKey("OGG", sdkInt = 29))
        assertEquals(OutputFormat.OGG, OutputFormat.fromStorageKeyRaw("OGG"))
    }

    @Test
    fun shareUriValidatorRejectsNonContentAndUserPrefixedOwnProvider() {
        assertTrue(MainActivity.isAllowedShareUriParts("content", "media", "com.soundcut.app"))
        assertTrue(MainActivity.isAllowedShareUriParts("content", "0@com.android.providers.media.documents", "com.soundcut.app"))
        assertFalse(MainActivity.isAllowedShareUriParts("file", null, "com.soundcut.app"))
        assertFalse(MainActivity.isAllowedShareUriParts("content", "com.soundcut.app.fileprovider", "com.soundcut.app"))
        assertFalse(MainActivity.isAllowedShareUriParts("content", "0@com.soundcut.app.fileprovider", "com.soundcut.app"))
        assertFalse(MainActivity.isAllowedShareUriParts("content", "10@com.soundcut.app.fileprovider", "com.soundcut.app"))
    }
}
