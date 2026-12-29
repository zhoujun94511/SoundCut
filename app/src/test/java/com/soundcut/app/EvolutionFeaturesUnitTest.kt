package com.soundcut.app

import com.soundcut.app.data.AppLogger
import com.soundcut.app.data.HistoryRepository
import com.soundcut.app.data.StorageManager
import com.soundcut.app.media.PcmAudioProcessor
import com.soundcut.app.model.AudioQualityPreset
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ChannelModePreference
import com.soundcut.app.model.FadeMode
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ProcessingPath
import com.soundcut.app.model.VolumeBoostMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

class EvolutionFeaturesUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `fade in and fade out ramp starts and ends near zero without clipping`() {
        val sampleRate = 16_000
        // 1.0 second mono clip (16,000 frames) with 200ms fade in/out (3,200 frames each)
        val processor = PcmAudioProcessor(
            inputSampleRate = sampleRate,
            inputChannelCount = 1,
            fadeDurationMs = 200L,
            expectedTotalDurationUs = 1_000_000L,
        )
        assertFalse(processor.isPassthrough)

        val input = ShortArray(16_000) { 20_000 }
        val (out, count) = processor.processInterleavedPcm16(input, input.size)
        assertEquals(16_000, count)
        // Frame 0 has ratio 0 -> gain 0
        assertEquals(0, out[0].toInt())
        // Midpoint of clip (frame 8000) has full gain
        assertEquals(20_000, out[8_000].toInt())
        // Final frame (frame 15999) is faded down to near zero (< 50)
        assertTrue("Expected tail sample near zero, was ${out[15_999]}", abs(out[15_999].toInt()) < 50)
    }

    @Test
    fun `smart auto peak normalizer boosts quiet audio without exceeding full scale`() {
        val processor = PcmAudioProcessor(
            inputSampleRate = 48_000,
            inputChannelCount = 1,
            volumeMode = VolumeBoostMode.AUTO_PEAK,
        )
        // Quiet ~ -20 dBFS tone (amplitude 3200)
        val quiet = ShortArray(4_800) { idx -> if (idx % 2 == 0) 3_200 else -3_200 }
        var peakOut = 0
        repeat(4) {
            val (out, count) = processor.processInterleavedPcm16(quiet, quiet.size)
            for (i in 0 until count) {
                peakOut = maxOf(peakOut, abs(out[i].toInt()))
            }
        }
        assertTrue("Expected quiet audio to be boosted significantly (peak=$peakOut)", peakOut > 5_500)
        assertTrue("Expected output within 16-bit PCM bounds", peakOut <= Short.MAX_VALUE.toInt())
    }

    @Test
    fun `m4a direct remux preference disables when fade or boost or mono is enabled`() {
        val direct = OutputFormat.M4A.defaultPreset(
            quality = AudioQualityPreset.HIGH,
            channelMode = ChannelModePreference.AUTO,
            volumeBoost = VolumeBoostMode.OFF,
            fadeMode = FadeMode.OFF,
        )
        assertTrue(direct.preferDirectRemux)

        val withFade = OutputFormat.M4A.defaultPreset(fadeMode = FadeMode.SHORT_500MS)
        assertFalse(withFade.preferDirectRemux)

        val withAutoPeak = OutputFormat.M4A.defaultPreset(volumeBoost = VolumeBoostMode.AUTO_PEAK)
        assertFalse(withAutoPeak.preferDirectRemux)
    }

    @Test
    fun `history repository recovers from bak when primary json is corrupted and supports rename and clean saved`() = runTest {
        val storage = StorageManager(tempFolder.newFolder("storage"))
        val f1 = storage.getExtractedFile("a.m4a").apply { writeBytes(ByteArray(128) { 1 }) }
        val f2 = storage.getExtractedFile("b.mp3").apply { writeBytes(ByteArray(256) { 2 }) }
        assertTrue(f1.exists() && f2.exists())

        val repo = HistoryRepository(storage)
        val r1 = AudioRecord(
            id = "rec-1",
            internalFileName = "a.m4a",
            displayFileName = "demo_1.m4a",
            format = OutputFormat.M4A,
            durationMs = 5_000L,
            sizeBytes = 128L,
            createdAtMs = 1_000L,
            isSaved = true,
            processingPath = ProcessingPath.M4A_DIRECT_REMUX,
        )
        val r2 = AudioRecord(
            id = "rec-2",
            internalFileName = "b.mp3",
            displayFileName = "demo_2.mp3",
            format = OutputFormat.MP3,
            durationMs = 6_000L,
            sizeBytes = 256L,
            createdAtMs = 2_000L,
            isSaved = false,
            processingPath = ProcessingPath.MP3_LAME_ENCODE,
        )
        repo.addRecord(r1)
        repo.addRecord(r2)

        // Rename rec-2 with illegal chars and verify extension lock
        val renamed = repo.renameRecord("rec-2", "My:Lecture/Clip")
        assertNotNull(renamed)
        assertEquals("My_Lecture_Clip.mp3", renamed!!.displayFileName)

        // Corrupt primary records.json and verify self-healing recovery from records.json.bak
        File(storage.historyDir, "records.json").writeText("{corrupted_json!!!", Charsets.UTF_8)
        val recoveredRepo = HistoryRepository(storage)
        assertTrue(recoveredRepo.loadedCleanly)
        assertEquals(2, recoveredRepo.records.value.size)

        // Clean saved local copies: should remove rec-1 (isSaved=true) but preserve rec-2 (isSaved=false)
        val removedIds = recoveredRepo.deleteSavedCopies()
        assertEquals(listOf("rec-1"), removedIds)
        assertFalse(f1.exists())
        assertTrue(f2.exists())
        assertEquals(1, recoveredRepo.records.value.size)
        assertEquals("rec-2", recoveredRepo.records.value.single().id)
    }

    @Test
    fun `diagnostic file logger redacts sensitive paths and exports bundle`() {
        val logDir = tempFolder.newFolder("logs")
        AppLogger.init(logDir, versionName = "1.1.0", verboseCompiled = true)
        AppLogger.clearLogs()
        AppLogger.warn(
            event = "test_redaction",
            details = "uri=content://media/external/video/999 path=/storage/emulated/0/DCIM/secret.mp4 code=E_TEST",
        )
        val exported = AppLogger.buildExportFile()
        assertNotNull(exported)
        val text = exported!!.readText(Charsets.UTF_8)
        assertTrue(text.contains("test_redaction"))
        assertTrue(text.contains("<redacted>"))
        assertFalse(text.contains("secret.mp4"))
        assertFalse(text.contains("content://media"))
    }
}
