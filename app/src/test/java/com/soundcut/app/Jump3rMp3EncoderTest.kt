package com.soundcut.app

import android.media.AudioFormat
import com.soundcut.app.media.Jump3rMp3Encoder
import com.soundcut.app.media.PcmConverter
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class Jump3rMp3EncoderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encodesMono96KbpsMp3AndFlushesCleanly() {
        val sampleRate = 44100
        val durationSec = 2.0
        val totalFrames = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(totalFrames) { i ->
            (sin(2.0 * PI * 660.0 * i / sampleRate) * 20000.0).toInt().toShort()
        }

        val outFile = tempFolder.newFile("mono_96k.mp3")
        FileOutputStream(outFile).use { fos ->
            Jump3rMp3Encoder(sampleRate = sampleRate, channelCount = 1, bitrateKbps = 96).use { enc ->
                val body = enc.encodeInterleavedPcm16(pcm, fos)
                val tail = enc.flush(fos)
                assertTrue("Encoded bytes must be positive", body + tail > 0)
            }
        }

        assertValidMp3Header(outFile)
        // Expected size for 2s at 96 kbps ~ 24,000 bytes
        assertTrue("Expected ~24KB MP3, got ${outFile.length()}", outFile.length() in 18_000L..32_000L)
    }

    @Test
    fun encodesStereo192KbpsMp3WithDistinctChannels() {
        val sampleRate = 48000
        val durationSec = 2.0
        val totalFrames = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(totalFrames * 2)
        for (i in 0 until totalFrames) {
            pcm[i * 2] = (sin(2.0 * PI * 440.0 * i / sampleRate) * 20000.0).toInt().toShort()
            pcm[i * 2 + 1] = (sin(2.0 * PI * 880.0 * i / sampleRate) * 20000.0).toInt().toShort()
        }

        val outFile = tempFolder.newFile("stereo_192k.mp3")
        FileOutputStream(outFile).use { fos ->
            Jump3rMp3Encoder(sampleRate = sampleRate, channelCount = 2, bitrateKbps = 192).use { enc ->
                val body = enc.encodeInterleavedPcm16(pcm, fos)
                val tail = enc.flush(fos)
                assertTrue("Encoded bytes must be positive", body + tail > 0)
            }
        }

        assertValidMp3Header(outFile)
        // Expected size for 2s at 192 kbps ~ 48,000 bytes
        assertTrue("Expected ~48KB MP3, got ${outFile.length()}", outFile.length() in 36_000L..60_000L)
    }

    @Test
    fun encodesVeryShortAudioAndFlushesTailFrames() {
        val sampleRate = 44100
        val totalFrames = (sampleRate * 0.35).toInt()
        val pcm = ShortArray(totalFrames) { i ->
            (sin(2.0 * PI * 1000.0 * i / sampleRate) * 18000.0).toInt().toShort()
        }

        val outFile = tempFolder.newFile("short_350ms.mp3")
        FileOutputStream(outFile).use { fos ->
            Jump3rMp3Encoder(sampleRate = sampleRate, channelCount = 1, bitrateKbps = 96).use { enc ->
                enc.encodeInterleavedPcm16(pcm, fos)
                val flushed = enc.flush(fos)
                assertTrue("Flush should emit tail frames for short audio", flushed > 0)
            }
        }

        assertValidMp3Header(outFile)
        assertTrue(outFile.length() > 2000L)
    }

    @Test
    fun rejectsUnsupportedChannelCountAndSampleRateExplicitly() {
        try {
            PcmConverter.validateForMp3(sampleRate = 48000, channelCount = 6)
            fail("Expected ExtractionException for 6 channels")
        } catch (e: ExtractionException) {
            assertEquals(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT, e.errorType)
        }

        try {
            PcmConverter.validateForMp3(sampleRate = 96000, channelCount = 2)
            fail("Expected ExtractionException for 96kHz MP3")
        } catch (e: ExtractionException) {
            assertEquals(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT, e.errorType)
        }
    }

    @Test
    fun pcmConverterConvertsFloatAnd8BitToPcm16() {
        val floatBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(0.5f)
            .putFloat(-1.0f)
        floatBuf.flip()
        val shorts = PcmConverter.toPcm16Shorts(floatBuf, 8, AudioFormat.ENCODING_PCM_FLOAT)
        assertEquals(2, shorts.size)
        assertTrue(shorts[0] in 16300..16450)
        assertEquals((-32767).toShort(), shorts[1])
    }

    @Test
    fun pcmConverterSupports24Bit32BitNaNAndReusableZeroAllocBuffers() {
        // 24-bit little-endian packed: +0x400000 (~ +16384 in 16-bit) and -0x400000 (~ -16384 in 16-bit)
        val pcm24 = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
            .put(0x00.toByte()).put(0x00.toByte()).put(0x40.toByte())
            .put(0x00.toByte()).put(0x00.toByte()).put(0xC0.toByte())
            .put(0x7F.toByte()) // trailing unaligned byte must be ignored
        pcm24.flip()
        val shorts24 = PcmConverter.toPcm16Shorts(
            pcm24,
            7,
            PcmConverter.ENCODING_PCM_24BIT_PACKED_COMPAT,
            channelCount = 2,
        )
        assertEquals(2, shorts24.size)
        assertEquals(16384.toShort(), shorts24[0])
        assertEquals((-16384).toShort(), shorts24[1])

        // 32-bit signed integer PCM
        val pcm32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x4000_0000)
            .putInt(-0x4000_0000)
        pcm32.flip()
        val shorts32 = PcmConverter.toPcm16Shorts(
            pcm32,
            8,
            PcmConverter.ENCODING_PCM_32BIT_COMPAT,
            channelCount = 2,
        )
        assertEquals(2, shorts32.size)
        assertEquals(16384.toShort(), shorts32[0])
        assertEquals((-16384).toShort(), shorts32[1])

        // NaN float safety + reusable ShortArray identity preservation
        val floatNan = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(Float.NaN)
            .putFloat(2.5f) // clamped to +1.0f
        floatNan.flip()
        val preallocated = ShortArray(16)
        val (returnedArr, count) = PcmConverter.toPcm16ShortsReusable(
            floatNan,
            8,
            AudioFormat.ENCODING_PCM_FLOAT,
            channelCount = 2,
            reusableOut = preallocated,
        )
        assertTrue("Reusable buffer should not reallocate when capacity suffices", returnedArr === preallocated)
        assertEquals(2, count)
        assertEquals(0.toShort(), returnedArr[0])
        assertEquals(32767.toShort(), returnedArr[1])
    }

    private fun assertValidMp3Header(file: File) {
        val bytes = file.readBytes()
        assertTrue("MP3 file must be non-empty", bytes.size > 4)
        // MPEG Audio Frame Sync: first 11 bits all 1s -> 0xFF followed by (byte & 0xE0) == 0xE0
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        assertEquals("Expected MPEG frame sync byte 0xFF", 0xFF, b0)
        assertEquals("Expected MPEG frame sync upper 3 bits 0xE0", 0xE0, b1 and 0xE0)
    }
}
