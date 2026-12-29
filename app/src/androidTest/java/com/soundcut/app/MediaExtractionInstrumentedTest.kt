package com.soundcut.app

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Debug
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.soundcut.app.data.StorageManager
import com.soundcut.app.export.ExportShareHelper
import com.soundcut.app.media.AndroidAudioExtractionEngine
import com.soundcut.app.model.AudioRecord
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.ExtractionStage
import com.soundcut.app.model.OutputFormat
import com.soundcut.app.model.ProcessingPath
import com.soundcut.app.model.TaskSpec
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class MediaExtractionInstrumentedTest {

    private lateinit var context: Context
    private lateinit var testRoot: File
    private lateinit var storage: StorageManager
    private lateinit var engine: AndroidAudioExtractionEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testRoot = File(context.cacheDir, "media_test_${UUID.randomUUID()}").apply { mkdirs() }
        storage = StorageManager(testRoot)
        engine = AndroidAudioExtractionEngine(context, storage)
    }

    @After
    fun tearDown() {
        assertEquals("Temp dir must be empty after every task", 0, storage.tempDir.listFiles()?.size ?: 0)
        testRoot.deleteRecursively()
    }

    private fun spec(name: String, format: OutputFormat, uri: Uri = TestSamples.uri(name)) = TaskSpec(
        taskId = UUID.randomUUID().toString(),
        inputUriString = uri.toString(),
        sourceDisplayName = name,
        outputFormat = format,
    )

    private fun extract(name: String, format: OutputFormat): AudioRecord =
        engine.extract(spec(name, format), { false }, { _, _ -> })

    private fun output(record: AudioRecord): File = storage.getExtractedFile(record.internalFileName)

    private fun decodeChecked(label: String, record: AudioRecord, expectedMs: Long, toleranceMs: Long): DecodedAudio {
        val file = output(record)
        TestSamples.keepOutput(context, file, label)
        val audio = DecodedAudio.decode(file)
        audio.log(label, expectedMs)
        val acceptedMimes = when (record.format) {
            OutputFormat.M4A -> setOf("audio/mp4a-latm")
            OutputFormat.MP3 -> setOf("audio/mpeg")
            OutputFormat.WAV -> setOf("audio/raw")
            OutputFormat.FLAC -> setOf("audio/flac", "audio/raw")
            OutputFormat.OGG -> setOf("audio/opus")
        }
        assertTrue("Unexpected mime ${audio.mime} for ${record.format}", audio.mime in acceptedMimes)
        assertEquals(1, audio.trackCount)
        assertTrue(
            "$label duration ${audio.durationMs}ms not within ${toleranceMs}ms of $expectedMs",
            abs(audio.durationMs - expectedMs) <= toleranceMs,
        )
        return audio
    }

    private fun assertFails(name: String, format: OutputFormat, expected: Set<ExtractionErrorType>, uri: Uri = TestSamples.uri(name)) {
        try {
            engine.extract(spec(name, format, uri), { false }, { _, _ -> })
            fail("Expected failure for $name")
        } catch (e: ExtractionException) {
            Log.i("AudioExtractorTest", "failure $name $format -> ${e.errorType}")
            assertTrue("$name got ${e.errorType}", e.errorType in expected)
        }
        assertEquals(0, storage.extractedDir.listFiles()?.size ?: 0)
    }

    private fun assertStereoTones(audio: DecodedAudio) {
        audio.assertDominant(0, 440.0, listOf(880.0), 500, 2500)
        audio.assertDominant(1, 880.0, listOf(440.0), 500, 2500)
    }

    @Test
    fun aacStereoMp4DirectRemuxesToM4aWithoutReencoding() {
        val record = extract("sample_aac_stereo.mp4", OutputFormat.M4A)
        assertEquals(ProcessingPath.M4A_DIRECT_REMUX, record.processingPath)
        assertEquals("sample_aac_stereo.m4a", record.displayFileName)

        val src = readPackets(TestSamples.file(context, "sample_aac_stereo.mp4"))
        val out = readPackets(output(record))
        assertTrue(src.isNotEmpty())
        assertEquals(src.size, out.size)
        for (i in src.indices) {
            assertArrayEquals("packet $i", src[i].first, out[i].first)
            val relSrc = src[i].second - src[0].second
            val relOut = out[i].second - out[0].second
            assertTrue("pts $i $relSrc vs $relOut", abs(relSrc - relOut) <= 1_000)
        }
        val audio = decodeChecked("remux_aac_stereo", record, 3000, AAC_TOLERANCE)
        assertEquals(2, audio.channels)
        assertEquals(48000, audio.sampleRate)
        assertStereoTones(audio)
    }

    @Test
    fun nonAacOpusWebmTranscodesToDecodableM4a() {
        val record = extract("sample_opus_stereo.webm", OutputFormat.M4A)
        assertEquals(ProcessingPath.M4A_AAC_TRANSCODE, record.processingPath)
        val audio = decodeChecked("transcode_opus_stereo", record, 3000, AAC_TOLERANCE)
        assertEquals(2, audio.channels)
        assertEquals(48000, audio.sampleRate)
        assertStereoTones(audio)
        decodeChecked("mp3_opus_stereo", extract("sample_opus_stereo.webm", OutputFormat.MP3), 3000, MP3_TOLERANCE)
    }

    @Test
    fun nonAacVorbisMkvMonoTranscodesToM4aAndMp3Mono96k() {
        val m4a = extract("sample_vorbis_mono.mkv", OutputFormat.M4A)
        assertEquals(ProcessingPath.M4A_AAC_TRANSCODE, m4a.processingPath)
        val a = decodeChecked("transcode_vorbis_mono", m4a, 3000, AAC_TOLERANCE)
        assertEquals(1, a.channels)
        assertEquals(44100, a.sampleRate)

        val mp3 = extract("sample_vorbis_mono.mkv", OutputFormat.MP3)
        assertEquals(ProcessingPath.MP3_LAME_ENCODE, mp3.processingPath)
        val b = decodeChecked("mp3_vorbis_mono", mp3, 3000, MP3_TOLERANCE)
        assertEquals(1, b.channels)
        assertEquals(44100, b.sampleRate)
        b.assertDominant(0, 660.0, listOf(440.0, 880.0), 500, 2500)
        assertBitrate(mp3, 96)
    }

    @Test
    fun aacStereoMp4EncodesToMp3Stereo192kWithDistinctLeftRightChannels() {
        val record = extract("sample_aac_stereo.mp4", OutputFormat.MP3)
        assertEquals("sample_aac_stereo.mp3", record.displayFileName)
        val audio = decodeChecked("mp3_aac_stereo", record, 3000, MP3_TOLERANCE)
        assertEquals(2, audio.channels)
        assertEquals(48000, audio.sampleRate)
        assertStereoTones(audio)
        assertBitrate(record, 192)
    }

    private fun assertBitrate(record: AudioRecord, kbps: Int) {
        val measured = record.sizeBytes * 8.0 / record.durationMs
        Log.i("AudioExtractorTest", "bitrate ${record.displayFileName} measured=${measured}kbps expected=$kbps")
        assertTrue("bitrate $measured vs $kbps", abs(measured - kbps) <= kbps * 0.08)
    }

    @Test
    fun headAndTailMarkersArePreservedOnAllPaths() {
        val cases = listOf(
            Triple("sample_markers_aac.mp4", OutputFormat.M4A, "markers_remux"),
            Triple("sample_markers_opus.webm", OutputFormat.M4A, "markers_transcode"),
            Triple("sample_markers_aac.mp4", OutputFormat.MP3, "markers_mp3"),
        )
        for ((name, format, label) in cases) {
            val tol = if (format == OutputFormat.M4A) AAC_TOLERANCE else MP3_TOLERANCE
            val audio = decodeChecked(label, extract(name, format), 3000, tol)
            val end = audio.durationMs
            audio.assertDominant(0, 300.0, listOf(700.0, 1500.0, 450.0), 100, 400)
            audio.assertDominant(1, 450.0, listOf(1000.0, 2200.0, 300.0), 100, 400)
            audio.assertDominant(0, 700.0, listOf(300.0, 1500.0), 1000, 2000)
            audio.assertDominant(0, 1500.0, listOf(300.0, 700.0, 2200.0), end - 400, end - 100)
            audio.assertDominant(1, 2200.0, listOf(450.0, 1000.0, 1500.0), end - 400, end - 100)
            assertTrue("$label head energy", audio.rms(0, 50, 150) > 2000)
            assertTrue("$label tail energy", audio.rms(0, end - 150, end - 80) > 2000)
        }
    }

    @Test
    fun movContainerSupportsBothM4aAndMp3() {
        val m4a = extract("sample_mov_aac.mov", OutputFormat.M4A)
        assertEquals(ProcessingPath.M4A_DIRECT_REMUX, m4a.processingPath)
        decodeChecked("mov_m4a", m4a, 2000, AAC_TOLERANCE)
        decodeChecked("mov_mp3", extract("sample_mov_aac.mov", OutputFormat.MP3), 2000, MP3_TOLERANCE)
    }

    @Test
    fun shortTrack350msSucceedsAndFlushesForBothFormats() {
        for (name in listOf("sample_short.mp4", "sample_short_opus.webm")) {
            for (format in OutputFormat.entries) {
                val label = "short_${name.substringBefore('.')}_${format.extension}"
                val audio = decodeChecked(label, extract(name, format), 350, 150)
                audio.assertDominant(0, 1000.0, listOf(500.0, 2000.0), 80, 280)
                assertTrue("$label tail", audio.rms(0, 250, 320) > 500)
            }
        }
    }

    @Test
    fun multiTrackAndNonZeroStartAndSilentTrackBehaveCorrectly() {
        val multiM4a = extract("sample_multitrack.mp4", OutputFormat.M4A)
        val multiMp3 = extract("sample_multitrack.mp4", OutputFormat.MP3)
        assertEquals(multiM4a.trackIndex, multiMp3.trackIndex)
        assertEquals("eng", multiM4a.trackLanguage)
        assertEquals("eng", multiMp3.trackLanguage)
        DecodedAudio.decode(output(multiMp3)).assertDominant(0, 440.0, listOf(880.0), 500, 2500)

        for (format in OutputFormat.entries) {
            val nz = extract("sample_nonzero_start.mp4", format)
            val packets = readPackets(output(nz))
            assertTrue("output should start near 0: ${packets.first().second}", packets.first().second < 100_000)
            val audio = decodeChecked("nonzero_${format.extension}", nz, 2500, 200)
            assertTrue("no leading silence", audio.rms(0, 100, 400) > 500)

            val silent = decodeChecked("silent_${format.extension}", extract("sample_silent.mp4", format), 2000, 200)
            assertTrue(silent.rms(0) < 50)
        }
    }

    @Test
    fun surround51AndHiRes96kConvertCleanlyToStereoStandardRate() {
        // 1. 5.1ch (6ch) Opus WebM -> ITU-R BS.775 2.0 Stereo M4A & MP3
        for (format in OutputFormat.entries) {
            val tol = if (format == OutputFormat.M4A) AAC_TOLERANCE else MP3_TOLERANCE
            val rec = extract("sample_surround_opus.webm", format)
            assertEquals(2, rec.channelCount)
            assertEquals(48_000, rec.sampleRate)
            val decoded = decodeChecked("surround51_${format.extension}", rec, 2000, tol)
            assertEquals(2, decoded.channels)
            assertEquals(48_000, decoded.sampleRate)
            decoded.assertDominant(0, 440.0, listOf(880.0, 1500.0), 300, 1700)
            decoded.assertDominant(1, 440.0, listOf(880.0, 1500.0), 300, 1700)
        }

        // 2. Hi-Res 96 kHz Stereo FLAC MKV -> 48 kHz Stereo M4A & MP3
        for (format in OutputFormat.entries) {
            val tol = if (format == OutputFormat.M4A) AAC_TOLERANCE else MP3_TOLERANCE
            val rec = extract("sample_hires_96k.mkv", format)
            assertEquals(2, rec.channelCount)
            assertEquals(48_000, rec.sampleRate)
            val decoded = decodeChecked("hires96k_${format.extension}", rec, 2000, tol)
            assertEquals(2, decoded.channels)
            assertEquals(48_000, decoded.sampleRate)
            decoded.assertDominant(0, 440.0, listOf(880.0), 300, 1700)
            decoded.assertDominant(1, 880.0, listOf(440.0), 300, 1700)
        }
    }

    @Test
    fun wavFlacOggTrimTrackSelectMonoAndBoostAllSucceedOnDevice() {
        // 1. WAV, FLAC, OGG/Opus full extraction & decode verification
        for (format in listOf(OutputFormat.WAV, OutputFormat.FLAC, OutputFormat.OGG)) {
            val rec = extract("sample_aac_stereo.mp4", format)
            assertEquals(format, rec.format)
            assertTrue(rec.displayFileName.endsWith(".${format.extension}"))
            val decoded = decodeChecked("ext_${format.extension}", rec, 3000, 250L)
            assertEquals(2, decoded.channels)
            assertStereoTones(decoded)
        }

        // 2. Trim range (0.5s .. 1.8s -> ~1.3s) + Force Mono + Volume Boost
        val trimmedSpec = TaskSpec(
            taskId = "trim-mono-boost",
            inputUriString = TestSamples.uri("sample_aac_stereo.mp4").toString(),
            sourceDisplayName = "sample_aac_stereo.mp4",
            outputFormat = OutputFormat.WAV,
            preset = OutputFormat.WAV.defaultPreset(
                channelMode = com.soundcut.app.model.ChannelModePreference.MONO,
                volumeBoost = com.soundcut.app.model.VolumeBoostMode.NORMALIZE,
            ),
            trimStartMs = 500L,
            trimEndMs = 1_800L,
        )
        val trimmedRec = engine.extract(trimmedSpec, { false }, { _, _ -> })
        assertEquals(1, trimmedRec.channelCount)
        val trimmedDecoded = decodeChecked("trimmed_mono_wav", trimmedRec, 1300L, 250L)
        assertEquals(1, trimmedDecoded.channels)

        // 3. Multi-track selection: inspect & explicitly pick 2nd audio track (zho, 880Hz)
        val inspected = engine.inspectMedia(TestSamples.uri("sample_multitrack.mp4").toString())
        assertTrue("Expected at least 2 usable audio tracks", inspected.tracks.count { it.usable } >= 2)
        val zhoTrack = inspected.tracks.first { it.language == "zho" }
        val track2Spec = TaskSpec(
            taskId = "track2-select",
            inputUriString = TestSamples.uri("sample_multitrack.mp4").toString(),
            sourceDisplayName = "sample_multitrack.mp4",
            outputFormat = OutputFormat.MP3,
            preferredTrackIndex = zhoTrack.trackIndex,
        )
        val track2Rec = engine.extract(track2Spec, { false }, { _, _ -> })
        assertEquals("zho", track2Rec.trackLanguage)
        DecodedAudio.decode(output(track2Rec)).assertDominant(0, 880.0, listOf(440.0), 500, 2500)
    }

    @Test
    fun invalidInputsFailCleanlyWithoutHalfBakedFiles() {
        assertFails("sample_no_audio.mp4", OutputFormat.M4A, setOf(ExtractionErrorType.NO_AUDIO_TRACK))
        assertFails("sample_corrupt.mp4", OutputFormat.MP3, setOf(ExtractionErrorType.INPUT_READ_FAILED))
        assertFails("sample_10ch_unsupported.mkv", OutputFormat.MP3, setOf(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT))
        assertFails("sample_10ch_unsupported.mkv", OutputFormat.M4A, setOf(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT))
        for (format in OutputFormat.entries) {
            assertFails(
                "sample_encrypted.mp4",
                format,
                setOf(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT, ExtractionErrorType.INPUT_READ_FAILED),
            )
        }
        assertFails("missing.mp4", OutputFormat.M4A, setOf(ExtractionErrorType.INPUT_READ_FAILED))
        assertFails(
            "denied.mp4",
            OutputFormat.M4A,
            setOf(ExtractionErrorType.PERMISSION_EXPIRED),
            SampleProvider.uri("denied", "sample_aac_stereo.mp4"),
        )
    }

    @Test
    fun nonSeekableStreamIsCopiedAndExtracted() {
        val stages = mutableSetOf<ExtractionStage>()
        val record = engine.extract(
            spec("", OutputFormat.MP3, SampleProvider.uri("pipe", "sample_aac_stereo.mp4")),
            { false },
            { stage, _ -> stages += stage },
        )
        assertTrue(ExtractionStage.COPYING_INPUT in stages)
        assertEquals("extracted_audio.mp3", record.displayFileName)
        decodeChecked("pipe_mp3", record, 3000, MP3_TOLERANCE)
    }

    @Test
    fun insufficientStorageIsReported() {
        val lowStorage = StorageManager(File(testRoot, "low").apply { mkdirs() }) { 1024L }
        val lowEngine = AndroidAudioExtractionEngine(context, lowStorage)
        try {
            lowEngine.extract(spec("sample_aac_stereo.mp4", OutputFormat.M4A), { false }, { _, _ -> })
            fail("Expected INSUFFICIENT_STORAGE")
        } catch (e: ExtractionException) {
            assertEquals(ExtractionErrorType.INSUFFICIENT_STORAGE, e.errorType)
        }
    }

    @Test
    fun cancellingLarge30sExtractionCleansTempFilesAndAllowsRestart() {
        for ((name, format) in listOf(
            "sample_large_30s.mp4" to OutputFormat.MP3,
            "sample_large_30s.mp4" to OutputFormat.M4A,
            "sample_opus_stereo.webm" to OutputFormat.M4A,
        )) {
            var cancel = false
            try {
                engine.extract(spec(name, format), { cancel }, { _, pct -> if (pct != null && pct >= 10) cancel = true })
                fail("Expected cancellation")
            } catch (_: InterruptedException) {
            }
            assertEquals(0, storage.tempDir.listFiles()?.size ?: 0)
            assertEquals(0, storage.extractedDir.listFiles()?.size ?: 0)
        }
        assertTrue(output(extract("sample_short.mp4", OutputFormat.MP3)).exists())
    }

    @Test
    fun largeInputUsesBoundedMemory() {
        Runtime.getRuntime().gc()
        val before = usedMemory()
        var peak = before
        val start = System.currentTimeMillis()
        val record = engine.extract(spec("sample_large_30s.mp4", OutputFormat.MP3), { false }, { _, _ ->
            peak = maxOf(peak, usedMemory())
        })
        val growthMb = (peak - before) / (1024.0 * 1024.0)
        Log.i("AudioExtractorTest", "large30s mp3 elapsedMs=${System.currentTimeMillis() - start} heapGrowthMb=$growthMb")
        assertTrue("heap growth $growthMb MB", growthMb < 64)
        decodeChecked("large30s_mp3", record, 30_000, MP3_TOLERANCE)
    }

    private fun usedMemory(): Long {
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory() + Debug.getNativeHeapAllocatedSize()
    }

    @Test
    fun shareAndExportUseRecordFormat() {
        val appStorage = StorageManager(context.filesDir)
        for (format in OutputFormat.entries) {
            val record = extract("sample_short.mp4", format)
            val shared = appStorage.getExtractedFile("test_share_${record.internalFileName}")
            output(record).copyTo(shared, overwrite = true)
            try {
                val chooser = ExportShareHelper.createShareIntent(context, record, shared, "Share")!!
                @Suppress("DEPRECATION")
                val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                assertEquals(format.mimeType, send.type)
                @Suppress("DEPRECATION")
                val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
                assertEquals("content", uri.scheme)
                assertEquals(format.mimeType, context.contentResolver.getType(uri))
                val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                assertArrayEquals(shared.readBytes(), bytes)

                val dest = SampleProvider.uri("out", "export_${format.extension}")
                assertTrue(ExportShareHelper.copyToDestinationUri(context, shared, dest).isSuccess)
                assertArrayEquals(shared.readBytes(), context.contentResolver.openInputStream(dest)!!.use { it.readBytes() })
                assertTrue(ExportShareHelper.copyToDestinationUri(context, shared, SampleProvider.uri("denied", "x")).isFailure)
            } finally {
                shared.delete()
            }
        }
    }

    private fun readPackets(file: File): List<Pair<ByteArray, Long>> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            }
            extractor.selectTrack(track)
            val buf = ByteBuffer.allocate(256 * 1024)
            val packets = mutableListOf<Pair<ByteArray, Long>>()
            while (true) {
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val bytes = ByteArray(size)
                buf.get(bytes, 0, size)
                packets += bytes to extractor.sampleTime
                extractor.advance()
            }
            return packets
        } finally {
            extractor.release()
        }
    }

    private companion object {
        const val AAC_TOLERANCE = 150L
        const val MP3_TOLERANCE = 200L
    }
}
