package com.soundcut.app

import com.soundcut.app.media.PcmAudioProcessor
import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.VolumeBoostMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class PcmAudioProcessorTest {

    @Test
    fun standardMonoAndStereoPassThroughWithZeroCopy() {
        val proc = PcmAudioProcessor(inputSampleRate = 48_000, inputChannelCount = 2)
        assertTrue(proc.isPassthrough)
        assertEquals(48_000, proc.outputSampleRate)
        assertEquals(2, proc.outputChannelCount)

        val input = ShortArray(200) { (it * 10).toShort() }
        val (out, count) = proc.processInterleavedPcm16(input, input.size)
        assertSame("Passthrough must return exact input array reference without copying", input, out)
        assertEquals(200, count)
    }

    @Test
    fun downmixes51And71SurroundToStereoPreservingSpatialBalanceWithoutClipping() {
        val proc51 = PcmAudioProcessor(inputSampleRate = 48_000, inputChannelCount = 6)
        assertEquals(2, proc51.outputChannelCount)
        assertEquals(48_000, proc51.outputSampleRate)

        // Frame 0: Front-Left only; Frame 1: Front-Right only; Frame 2: Center only;
        // Frame 3: Surround-Left only; Frame 4: Surround-Right only; Frame 5: All 6 channels +32767 full scale
        val src51 = shortArrayOf(
            20000, 0, 0, 0, 0, 0,
            0, 20000, 0, 0, 0, 0,
            0, 0, 20000, 0, 0, 0,
            0, 0, 0, 0, 20000, 0,
            0, 0, 0, 0, 0, 20000,
            32767, 32767, 32767, 32767, 32767, 32767,
        )
        val (out51, count51) = proc51.processInterleavedPcm16(src51, src51.size)
        assertEquals(12, count51)
        // Frame 0: Left > 0, Right == 0
        assertTrue(out51[0] > 7000)
        assertEquals(0, out51[1].toInt())
        // Frame 1: Left == 0, Right > 0
        assertEquals(0, out51[2].toInt())
        assertTrue(out51[3] > 7000)
        // Frame 2: Center distributes equally to Left & Right
        assertEquals(out51[4], out51[5])
        assertTrue(out51[4] > 5000)
        // Frame 3: Surround-Left -> Left only
        assertTrue(out51[6] > 5000)
        assertEquals(0, out51[7].toInt())
        // Frame 4: Surround-Right -> Right only
        assertEquals(0, out51[8].toInt())
        assertTrue(out51[9] > 5000)
        // Frame 5: Coherent full-scale across all 6 channels stays normalized at <= 32767
        assertTrue(out51[10] in 32760..32767)
        assertEquals(out51[10], out51[11])

        // 7.1 (8ch) full-scale check
        val proc71 = PcmAudioProcessor(inputSampleRate = 48_000, inputChannelCount = 8)
        val src71 = ShortArray(8) { Short.MIN_VALUE }
        val (out71, count71) = proc71.processInterleavedPcm16(src71, src71.size)
        assertEquals(2, count71)
        assertTrue(out71[0] in -32768..-32760)
        assertEquals(out71[0], out71[1])

        // RFC 7845 / Vorbis / Opus 5.1 channel order: FL(0), FC(1), FR(2), BL(3), BR(4), LFE(5)
        val procOpus51 = PcmAudioProcessor(inputSampleRate = 48_000, inputChannelCount = 6, sourceMime = "audio/opus")
        // Center at index 1 must map equally to Left & Right; FR at index 2 must map purely to Right
        val srcOpus = shortArrayOf(
            0, 20000, 0, 0, 0, 0,
            0, 0, 20000, 0, 0, 0,
        )
        val (outOpus, countOpus) = procOpus51.processInterleavedPcm16(srcOpus, srcOpus.size)
        assertEquals(4, countOpus)
        assertEquals(outOpus[0], outOpus[1])
        assertTrue(outOpus[0] > 5000)
        assertEquals(0, outOpus[2].toInt())
        assertTrue(outOpus[3] > 7000)
    }

    @Test
    fun streamingResamplerPreservesToneAcrossOddChunksAndAttenuatesUltrasonicAliasing() {
        // 96 kHz stereo -> 48 kHz stereo: Left = 1000 Hz tone + 36 kHz ultrasonic tone (above 24 kHz Nyquist), Right = 660 Hz
        val inRate = 96_000
        val totalInFrames = inRate // 1.0 second
        val fullInput = ShortArray(totalInFrames * 2)
        for (f in 0 until totalInFrames) {
            val t = f.toDouble() / inRate
            val audible = sin(2.0 * PI * 1000.0 * t) * 14000.0
            val ultrasonic = sin(2.0 * PI * 36000.0 * t) * 10000.0
            fullInput[f * 2] = (audible + ultrasonic).toInt().coerceIn(-32768, 32767).toShort()
            fullInput[f * 2 + 1] = (sin(2.0 * PI * 660.0 * t) * 16000.0).toInt().toShort()
        }

        val proc = PcmAudioProcessor(inputSampleRate = inRate, inputChannelCount = 2)
        assertEquals(48_000, proc.outputSampleRate)
        assertEquals(2, proc.outputChannelCount)

        // Feed in prime/odd-sized chunks (137, 509, 1021 frames) to exercise cross-chunk fractional state
        val chunkSizes = intArrayOf(137, 509, 1021)
        val collected = ShortArray(48_000 * 2 + 64)
        var collectedSamples = 0
        var frameCursor = 0
        var stepIdx = 0
        while (frameCursor < totalInFrames) {
            val takeFrames = minOf(chunkSizes[stepIdx % chunkSizes.size], totalInFrames - frameCursor)
            stepIdx++
            val slice = fullInput.copyOfRange(frameCursor * 2, (frameCursor + takeFrames) * 2)
            val (outBuf, outSamples) = proc.processInterleavedPcm16(slice, slice.size)
            System.arraycopy(outBuf, 0, collected, collectedSamples, outSamples)
            collectedSamples += outSamples
            frameCursor += takeFrames
        }

        val outFrames = collectedSamples / 2
        assertTrue("Expected ~48000 frames, got $outFrames", abs(outFrames - 48_000) <= 2)

        // Left channel: 1000 Hz should strongly dominate 12000 Hz (where 36 kHz would fold without anti-aliasing!)
        val p1000 = goertzelPower(collected, outFrames, 2, 0, 1000.0, 48_000)
        val pAlias12k = goertzelPower(collected, outFrames, 2, 0, 12000.0, 48_000)
        val pRight660 = goertzelPower(collected, outFrames, 2, 1, 660.0, 48_000)
        assertTrue("1000Hz must dominate aliased 12kHz ($p1000 vs $pAlias12k)", p1000 > pAlias12k * 8.0)
        assertTrue("Right 660Hz must dominate 1000Hz", pRight660 > goertzelPower(collected, outFrames, 2, 1, 1000.0, 48_000) * 50.0)

        // Also check 88.2 kHz -> 44.1 kHz mapping
        val proc88 = PcmAudioProcessor(inputSampleRate = 88_200, inputChannelCount = 1)
        assertEquals(44_100, proc88.outputSampleRate)
        assertEquals(1, proc88.outputChannelCount)
    }

    @Test
    fun forceMonoAndSoftLimitedVolumeBoostWorkWithoutClipping() {
        val monoProc = PcmAudioProcessor(
            inputSampleRate = 48_000,
            inputChannelCount = 2,
            forceMono = true,
            volumeBoost = false,
        )
        assertEquals(1, monoProc.outputChannelCount)
        val stereoIn = shortArrayOf(10000, 20000, -10000, -20000)
        val (monoOut, monoCount) = monoProc.processInterleavedPcm16(stereoIn, stereoIn.size)
        assertEquals(2, monoCount)
        assertEquals(15000.toShort(), monoOut[0])
        assertEquals((-15000).toShort(), monoOut[1])

        // Volume boost is exact linear 2x below threshold while soft-limiting full-scale signal safely
        val boostProc = PcmAudioProcessor(
            inputSampleRate = 48_000,
            inputChannelCount = 1,
            volumeBoost = true,
        )
        val boostIn = shortArrayOf(4000, 10000, 32767, -32767)
        val (boostOut, boostCount) = boostProc.processInterleavedPcm16(boostIn, boostIn.size)
        assertEquals(4, boostCount)
        assertEquals("Below threshold must remain exact linear 2x", 8000, boostOut[0].toInt())
        assertEquals("Below threshold must remain exact linear 2x", 20000, boostOut[1].toInt())
        assertTrue("Full-scale positive must stay soft-limited within Short range", boostOut[2] in 31000..32767)
        assertTrue("Full-scale negative must stay soft-limited within Short range", boostOut[3] in -32768..-31000)

        // AUTO_PEAK normalizer converges a steady quiet sine wave close to -1.0 dBFS (~29,196)
        val autoProc = PcmAudioProcessor(
            inputSampleRate = 48_000,
            inputChannelCount = 1,
            volumeMode = VolumeBoostMode.AUTO_PEAK,
        )
        val chunk = ShortArray(1024) { i ->
            (sin(2.0 * PI * 440.0 * i / 48_000.0) * 8000.0).toInt().toShort()
        }
        var lastPeak = 0
        repeat(80) {
            val (out, cnt) = autoProc.processInterleavedPcm16(chunk, chunk.size)
            var peak = 0
            for (i in 0 until cnt) {
                val a = abs(out[i].toInt())
                if (a > peak) peak = a
            }
            lastPeak = peak
        }
        assertTrue(
            "AUTO_PEAK should converge near -1.0 dBFS (~29196), got $lastPeak",
            lastPeak in 27500..30500,
        )
    }

    @Test
    fun rejectsOutOfBoundsChannelsAndSampleRates() {
        for ((rate, ch) in listOf(48_000 to 0, 48_000 to 9, 48_000 to 10, 2_000 to 2, 384_000 to 2)) {
            try {
                PcmAudioProcessor(inputSampleRate = rate, inputChannelCount = ch)
                fail("Expected UNSUPPORTED_AUDIO_FORMAT for rate=$rate ch=$ch")
            } catch (e: ExtractionException) {
                assertEquals(ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT, e.errorType)
            }
        }
    }

    private fun goertzelPower(
        pcm: ShortArray,
        frames: Int,
        channels: Int,
        channel: Int,
        freq: Double,
        sampleRate: Int,
    ): Double {
        val start = frames / 10
        val end = frames * 9 / 10
        val coeff = 2.0 * cos(2.0 * PI * freq / sampleRate)
        var s1 = 0.0
        var s2 = 0.0
        for (f in start until end) {
            val s0 = pcm[f * channels + channel] + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return s1 * s1 + s2 * s2 - coeff * s1 * s2
    }
}
