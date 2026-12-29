package com.soundcut.app.media

import com.soundcut.app.model.ExtractionErrorType
import com.soundcut.app.model.ExtractionException
import com.soundcut.app.model.VolumeBoostMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Stateful, zero-steady-state-allocation PCM16 audio signal processor providing:
 * 1. Calibrated ITU-R BS.775 multi-channel (3..8ch: 3.0, Quad, 5.0, 5.1, 6.1, 7.1) -> Stereo (2.0)
 *    downmixing with mathematical headroom normalization (never silently drops channels or clips).
 * 2. Anti-aliased streaming sample-rate conversion (4,000..192,000 Hz -> standard MPEG/AAC rate)
 *    using a per-channel 2nd-order Butterworth low-pass biquad filter and seam-exact fractional
 *    linear interpolation across arbitrary chunk boundaries.
 * 3. Streaming loudness modes: +6 dB soft-limited boost (`NORMALIZE`) or Smart Peak Normalizer
 *    targeting -1.0 dBFS (`AUTO_PEAK`) with smooth envelope gain adaptation.
 * 4. Click-free half-cosine Fade-In / Fade-Out envelope across arbitrary trimmed stream lengths.
 * 5. O(1) zero-copy passthrough whenever input is already 1..2ch at a supported rate with no DSP.
 */
class PcmAudioProcessor(
    val inputSampleRate: Int,
    val inputChannelCount: Int,
    val sourceMime: String? = null,
    targetSampleRateOverride: Int? = null,
    val forceMono: Boolean = false,
    val volumeBoost: Boolean = false,
    val volumeMode: VolumeBoostMode = if (volumeBoost) VolumeBoostMode.NORMALIZE else VolumeBoostMode.OFF,
    val fadeDurationMs: Long = 0L,
    val expectedTotalDurationUs: Long = 0L,
) {
    val outputChannelCount: Int
    val outputSampleRate: Int

    private val needsDownmix: Boolean
    private val needsMonoFold: Boolean
    private val usesVorbisChannelOrder: Boolean
    private val needsResample: Boolean
    private val effectiveVolumeMode: VolumeBoostMode =
        if (volumeBoost && volumeMode == VolumeBoostMode.OFF) VolumeBoostMode.NORMALIZE else volumeMode

    // Fade-in / fade-out frame boundaries in output sample rate domain
    private val fadeFrames: Long
    private val expectedTotalOutFrames: Long
    private val hasFadeIn: Boolean
    private val hasFadeOut: Boolean
    private var processedOutFrames: Long = 0L

    // Smart AUTO_PEAK normalizer state (-1.0 dBFS = 29196 / 32767)
    private var currentAutoGain: Double = 1.6
    private var observedPeak: Double = 4096.0

    // Reusable intermediate & output buffers (grow only if an unusually huge codec buffer arrives)
    private var downmixBuf = ShortArray(0)
    private var monoBuf = ShortArray(0)
    private var boostBuf = ShortArray(0)
    private var filteredBuf = FloatArray(0)
    private var resampleOutBuf = ShortArray(0)
    private var byteOutBuf = ByteArray(0)

    // Streaming resampler state across chunk boundaries (max 2 output channels)
    private val step: Double
    private var phase: Double = 0.0
    private var hasPrevFrame = false
    private val prevLastSample = FloatArray(2)

    // 2nd-order Butterworth low-pass biquad state & coefficients for anti-aliasing when downsampling
    private val useLowPass: Boolean
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private val x1 = DoubleArray(2)
    private val x2 = DoubleArray(2)
    private val y1 = DoubleArray(2)
    private val y2 = DoubleArray(2)
    private var biquadPrimed = false

    init {
        validateInputLayout(inputSampleRate, inputChannelCount)
        outputChannelCount = if (forceMono) 1 else resolveTargetChannelCount(inputChannelCount)
        outputSampleRate = targetSampleRateOverride ?: resolveTargetSampleRate(inputSampleRate)
        if (outputSampleRate !in PcmConverter.SUPPORTED_MP3_SAMPLE_RATES) {
            throw ExtractionException(
                ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                "Unsupported target sample rate: $outputSampleRate Hz",
            )
        }

        needsDownmix = inputChannelCount > 2
        needsMonoFold = forceMono && inputChannelCount > 1
        usesVorbisChannelOrder = isVorbisFamilyMime(sourceMime)
        needsResample = inputSampleRate != outputSampleRate
        step = inputSampleRate.toDouble() / outputSampleRate.toDouble()

        val rawFadeFrames = if (fadeDurationMs > 0L) (fadeDurationMs * outputSampleRate) / 1_000L else 0L
        expectedTotalOutFrames = if (expectedTotalDurationUs > 0L) {
            (expectedTotalDurationUs * outputSampleRate) / 1_000_000L
        } else {
            0L
        }
        fadeFrames = if (expectedTotalOutFrames > 0L) {
            minOf(rawFadeFrames, expectedTotalOutFrames / 2L)
        } else {
            rawFadeFrames
        }
        hasFadeIn = fadeFrames > 0L
        hasFadeOut = fadeFrames > 0L && expectedTotalOutFrames > fadeFrames

        useLowPass = needsResample && inputSampleRate > outputSampleRate
        if (useLowPass) {
            // Cutoff at 0.42 * f_out (< 0.5 * f_out Nyquist) ensures clean stopband attenuation
            val fc = 0.42 * outputSampleRate.toDouble()
            val omega = tan(PI * fc / inputSampleRate.toDouble())
            val k2 = omega * omega
            val root2 = sqrt(2.0)
            val norm = 1.0 / (1.0 + root2 * omega + k2)
            b0 = k2 * norm
            b1 = 2.0 * b0
            b2 = b0
            a1 = 2.0 * (k2 - 1.0) * norm
            a2 = (1.0 - root2 * omega + k2) * norm
        }
    }

    val isPassthrough: Boolean
        get() = !needsDownmix &&
            !needsMonoFold &&
            !needsResample &&
            effectiveVolumeMode == VolumeBoostMode.OFF &&
            !hasFadeIn

    /**
     * Processes [validSamples] interleaved signed 16-bit PCM samples from [input]
     * (must be aligned to [inputChannelCount]) and returns `(outputArray, outputValidSamples)`
     * at `([outputSampleRate], [outputChannelCount])`.
     */
    fun processInterleavedPcm16(
        input: ShortArray,
        validSamples: Int,
    ): Pair<ShortArray, Int> {
        if (validSamples <= 0) return input to 0
        val frames = validSamples / inputChannelCount
        if (frames <= 0) return input to 0

        if (isPassthrough) {
            return input to (frames * inputChannelCount)
        }

        // Stage 1: Downmix 3..8ch -> Stereo (2ch) if needed
        var stage1Shorts: ShortArray
        var stage1Channels: Int
        if (needsDownmix) {
            val needed = frames * 2
            if (downmixBuf.size < needed) {
                downmixBuf = ShortArray(maxOf(needed, downmixBuf.size * 2, 8192))
            }
            downmixChunkToStereo(input, frames, inputChannelCount, usesVorbisChannelOrder, downmixBuf)
            stage1Shorts = downmixBuf
            stage1Channels = 2
        } else {
            stage1Shorts = input
            stage1Channels = inputChannelCount
        }

        // Stage 1b: Optional stereo -> mono fold (L + R) / 2
        if (needsMonoFold && stage1Channels == 2) {
            if (monoBuf.size < frames) {
                monoBuf = ShortArray(maxOf(frames, monoBuf.size * 2, 4096))
            }
            var s = 0
            for (f in 0 until frames) {
                val avg = (stage1Shorts[s].toInt() + stage1Shorts[s + 1].toInt()) / 2
                monoBuf[f] = avg.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                s += 2
            }
            stage1Shorts = monoBuf
            stage1Channels = 1
        }

        val finalArr: ShortArray
        val finalCount: Int
        if (!needsResample) {
            finalArr = stage1Shorts
            finalCount = frames * stage1Channels
        } else {
            // Stage 2: Anti-aliased streaming resample at stage1Channels (always 1 or 2)
            val stage1TotalSamples = frames * stage1Channels
            if (filteredBuf.size < stage1TotalSamples) {
                filteredBuf = FloatArray(maxOf(stage1TotalSamples, filteredBuf.size * 2, 8192))
            }

            if (useLowPass) {
                if (!biquadPrimed) {
                    // Prime filter state to the first sample's DC value to avoid turn-on transient
                    for (ch in 0 until stage1Channels) {
                        val s0 = stage1Shorts[ch].toDouble()
                        x1[ch] = s0
                        x2[ch] = s0
                        y1[ch] = s0
                        y2[ch] = s0
                    }
                    biquadPrimed = true
                }
                var idx = 0
                for (f in 0 until frames) {
                    for (ch in 0 until stage1Channels) {
                        val x0 = stage1Shorts[idx].toDouble()
                        val y0 = b0 * x0 + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
                        x2[ch] = x1[ch]
                        x1[ch] = x0
                        y2[ch] = y1[ch]
                        y1[ch] = y0
                        filteredBuf[idx] = y0.toFloat()
                        idx++
                    }
                }
            } else {
                for (i in 0 until stage1TotalSamples) {
                    filteredBuf[i] = stage1Shorts[i].toFloat()
                }
            }

            val maxExpectedOutFrames = ((frames.toDouble() + 2.0) / step).toInt() + 4
            val neededOutSamples = maxExpectedOutFrames * stage1Channels
            if (resampleOutBuf.size < neededOutSamples) {
                resampleOutBuf = ShortArray(maxOf(neededOutSamples, resampleOutBuf.size * 2, 8192))
            }

            if (!hasPrevFrame) {
                for (ch in 0 until stage1Channels) {
                    prevLastSample[ch] = filteredBuf[ch]
                }
                phase = 0.0
                hasPrevFrame = true
            }

            val lastFrameLimit = (frames - 1).toDouble()
            var outIdx = 0
            while (phase <= lastFrameLimit) {
                if (phase < 0.0) {
                    val frac = (phase + 1.0).toFloat()
                    val oneMinus = 1.0f - frac
                    for (ch in 0 until stage1Channels) {
                        val v = oneMinus * prevLastSample[ch] + frac * filteredBuf[ch]
                        resampleOutBuf[outIdx++] = clampToPcm16(v)
                    }
                } else {
                    val baseFrame = phase.toInt()
                    val frac = (phase - baseFrame.toDouble()).toFloat()
                    val baseOffset = baseFrame * stage1Channels
                    if (baseFrame >= frames - 1 || frac <= 1e-6f) {
                        for (ch in 0 until stage1Channels) {
                            resampleOutBuf[outIdx++] = clampToPcm16(filteredBuf[baseOffset + ch])
                        }
                    } else {
                        val oneMinus = 1.0f - frac
                        val nextOffset = baseOffset + stage1Channels
                        for (ch in 0 until stage1Channels) {
                            val v = oneMinus * filteredBuf[baseOffset + ch] + frac * filteredBuf[nextOffset + ch]
                            resampleOutBuf[outIdx++] = clampToPcm16(v)
                        }
                    }
                }
                phase += step
            }

            val tailOffset = (frames - 1) * stage1Channels
            for (ch in 0 until stage1Channels) {
                prevLastSample[ch] = filteredBuf[tailOffset + ch]
            }
            phase -= frames.toDouble()

            finalArr = resampleOutBuf
            finalCount = outIdx
        }

        if (finalCount <= 0) return finalArr to 0
        val outFrames = finalCount / outputChannelCount

        // Stage 3: Volume processing (NORMALIZE +6dB or AUTO_PEAK -1.0 dBFS) + half-cosine Fade In/Out
        val needsStage3 = effectiveVolumeMode != VolumeBoostMode.OFF || hasFadeIn || hasFadeOut
        if (!needsStage3) {
            processedOutFrames += outFrames
            return finalArr to finalCount
        }

        if (boostBuf.size < finalCount) {
            boostBuf = ShortArray(maxOf(finalCount, boostBuf.size * 2, 8192))
        }

        if (effectiveVolumeMode == VolumeBoostMode.AUTO_PEAK) {
            // Measure chunk peak above noise floor (-42 dBFS ~ 260) and smoothly adapt target gain
            var chunkPeak = 0
            for (i in 0 until finalCount) {
                val a = abs(finalArr[i].toInt())
                if (a > chunkPeak) chunkPeak = a
            }
            if (chunkPeak > 260) {
                if (chunkPeak > observedPeak) {
                    // Fast attack when a louder transient arrives so we immediately reduce gain
                    observedPeak = chunkPeak.toDouble()
                } else {
                    // Gentle decay so sustained quiet sections can recover upward smoothly
                    observedPeak = observedPeak * 0.992 + chunkPeak.toDouble() * 0.008
                }
                val desiredGain = (TARGET_PEAK_MINUS_1DBFS / observedPeak).coerceIn(0.85, MAX_AUTO_PEAK_GAIN)
                currentAutoGain = if (desiredGain < currentAutoGain) {
                    currentAutoGain * 0.35 + desiredGain * 0.65
                } else {
                    currentAutoGain * 0.94 + desiredGain * 0.06
                }
            }
        }

        val scale = 1.0 / 32767.0
        val fadeOutStartFrame = if (hasFadeOut) expectedTotalOutFrames - fadeFrames else Long.MAX_VALUE
        var idx = 0
        for (f in 0 until outFrames) {
            val globalFrame = processedOutFrames + f
            var fadeGain = 1.0
            if (hasFadeIn && globalFrame < fadeFrames) {
                val ratio = globalFrame.toDouble() / fadeFrames.toDouble()
                fadeGain *= 0.5 * (1.0 - cos(PI * ratio))
            }
            if (hasFadeOut && globalFrame >= fadeOutStartFrame) {
                val remaining = (expectedTotalOutFrames - globalFrame).coerceAtLeast(0L)
                val ratio = (remaining.toDouble() / fadeFrames.toDouble()).coerceIn(0.0, 1.0)
                fadeGain *= 0.5 * (1.0 - cos(PI * ratio))
            }

            for (ch in 0 until outputChannelCount) {
                val raw = finalArr[idx].toDouble()
                val processedSample = when (effectiveVolumeMode) {
                    VolumeBoostMode.OFF -> raw * fadeGain
                    VolumeBoostMode.NORMALIZE -> {
                        val boosted = (raw * fadeGain) * scale * 2.0
                        softLimitNormalized(boosted) * 32767.0
                    }
                    VolumeBoostMode.AUTO_PEAK -> {
                        val amplified = (raw * currentAutoGain * fadeGain) * scale
                        softLimitNormalized(amplified) * 32767.0
                    }
                }
                boostBuf[idx] = processedSample.roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
                idx++
            }
        }
        processedOutFrames += outFrames
        return boostBuf to finalCount
    }

    /**
     * Converts processed PCM16 shorts into little-endian bytes for MediaCodec encoder input,
     * reusing an internal [ByteArray] for zero steady-state allocations.
     */
    fun shortsToLittleEndianBytesReusable(shorts: ShortArray, validSamples: Int): Pair<ByteArray, Int> {
        val neededBytes = validSamples * 2
        if (neededBytes <= 0) return byteOutBuf to 0
        if (byteOutBuf.size < neededBytes) {
            byteOutBuf = ByteArray(maxOf(neededBytes, byteOutBuf.size * 2, 16 * 1024))
        }
        var j = 0
        for (i in 0 until validSamples) {
            val v = shorts[i].toInt()
            byteOutBuf[j++] = (v and 0xFF).toByte()
            byteOutBuf[j++] = ((v ushr 8) and 0xFF).toByte()
        }
        return byteOutBuf to neededBytes
    }

    companion object {
        const val MIN_INPUT_SAMPLE_RATE = 4_000
        const val MAX_INPUT_SAMPLE_RATE = 192_000
        const val MAX_INPUT_CHANNELS = 8
        private const val MINUS_3DB = 0.70710677f
        private const val LFE_GAIN = 0.25f
        private const val TARGET_PEAK_MINUS_1DBFS = 29_196.0 // -1.0 dBFS in 16-bit signed PCM
        private const val MAX_AUTO_PEAK_GAIN = 4.5 // +13 dB maximum automatic boost ceiling
        private const val SOFT_LIMIT_THRESHOLD = 0.90 // Linear below -0.92 dBFS, soft-knee near full scale
        private const val SOFT_LIMIT_HEADROOM = 1.0 - SOFT_LIMIT_THRESHOLD

        internal fun softLimitNormalized(x: Double): Double {
            val ax = abs(x)
            if (ax <= SOFT_LIMIT_THRESHOLD) return x
            val sign = if (x >= 0.0) 1.0 else -1.0
            val excess = ax - SOFT_LIMIT_THRESHOLD
            return sign * (SOFT_LIMIT_THRESHOLD + SOFT_LIMIT_HEADROOM * tanh(excess / SOFT_LIMIT_HEADROOM))
        }

        fun isSupportedInputLayout(sampleRate: Int, channelCount: Int): Boolean {
            return channelCount in 1..MAX_INPUT_CHANNELS &&
                sampleRate in MIN_INPUT_SAMPLE_RATE..MAX_INPUT_SAMPLE_RATE
        }

        fun validateInputLayout(sampleRate: Int, channelCount: Int) {
            if (channelCount !in 1..MAX_INPUT_CHANNELS) {
                throw ExtractionException(
                    ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                    "Unsupported audio channel count: ${channelCount}ch (supported 1..$MAX_INPUT_CHANNELS)",
                )
            }
            if (sampleRate !in MIN_INPUT_SAMPLE_RATE..MAX_INPUT_SAMPLE_RATE) {
                throw ExtractionException(
                    ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                    "Unsupported audio sample rate: $sampleRate Hz",
                )
            }
        }

        fun resolveTargetChannelCount(inputChannels: Int): Int {
            validateInputLayout(48_000, inputChannels)
            return if (inputChannels == 1) 1 else 2
        }

        fun targetChannelCountOrNull(inputChannels: Int): Int? {
            if (inputChannels !in 1..MAX_INPUT_CHANNELS) return null
            return if (inputChannels == 1) 1 else 2
        }

        fun resolveTargetSampleRate(inputSampleRate: Int): Int {
            if (inputSampleRate !in MIN_INPUT_SAMPLE_RATE..MAX_INPUT_SAMPLE_RATE) {
                throw ExtractionException(
                    ExtractionErrorType.UNSUPPORTED_AUDIO_FORMAT,
                    "Unsupported audio sample rate: $inputSampleRate Hz",
                )
            }
            if (inputSampleRate in PcmConverter.SUPPORTED_MP3_SAMPLE_RATES) {
                return inputSampleRate
            }
            return when {
                inputSampleRate < 8_000 -> 8_000
                inputSampleRate > 48_000 && inputSampleRate % 11_025 == 0 -> 44_100
                inputSampleRate > 48_000 -> 48_000
                inputSampleRate <= 11_025 -> 11_025
                inputSampleRate <= 12_000 -> 12_000
                inputSampleRate <= 16_000 -> 16_000
                inputSampleRate <= 22_050 -> 22_050
                inputSampleRate <= 24_000 -> 24_000
                inputSampleRate <= 32_000 -> 32_000
                inputSampleRate <= 44_100 -> 44_100
                else -> 48_000
            }
        }

        fun isVorbisFamilyMime(mime: String?): Boolean {
            if (mime.isNullOrBlank()) return false
            return mime.equals("audio/opus", ignoreCase = true) ||
                mime.equals("audio/vorbis", ignoreCase = true)
        }

        private fun clampToPcm16(value: Float): Short {
            if (value.isNaN()) return 0
            val rounded = value.roundToInt()
            return rounded.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        /**
         * ITU-R BS.775 downmix from 3..8ch to interleaved 2.0 Stereo.
         */
        private fun downmixChunkToStereo(
            src: ShortArray,
            frames: Int,
            channels: Int,
            vorbisOrder: Boolean,
            dst: ShortArray,
        ) {
            var s = 0
            var d = 0
            when (channels) {
                3 -> {
                    val norm = 1.0f / (1.0f + MINUS_3DB)
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr = (if (vorbisOrder) src[s + 2] else src[s + 1]).toFloat()
                        val fc = (if (vorbisOrder) src[s + 1] else src[s + 2]).toFloat() * MINUS_3DB
                        dst[d++] = clampToPcm16((fl + fc) * norm)
                        dst[d++] = clampToPcm16((fr + fc) * norm)
                        s += 3
                    }
                }
                4 -> {
                    val norm = 1.0f / (1.0f + MINUS_3DB)
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr = src[s + 1].toFloat()
                        val bl = src[s + 2].toFloat() * MINUS_3DB
                        val br = src[s + 3].toFloat() * MINUS_3DB
                        dst[d++] = clampToPcm16((fl + bl) * norm)
                        dst[d++] = clampToPcm16((fr + br) * norm)
                        s += 4
                    }
                }
                5 -> {
                    val norm = 1.0f / (1.0f + 2.0f * MINUS_3DB)
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr = (if (vorbisOrder) src[s + 2] else src[s + 1]).toFloat()
                        val fc = (if (vorbisOrder) src[s + 1] else src[s + 2]).toFloat() * MINUS_3DB
                        val bl = src[s + 3].toFloat() * MINUS_3DB
                        val br = src[s + 4].toFloat() * MINUS_3DB
                        dst[d++] = clampToPcm16((fl + fc + bl) * norm)
                        dst[d++] = clampToPcm16((fr + fc + br) * norm)
                        s += 5
                    }
                }
                6 -> {
                    val norm = 1.0f / (1.0f + 2.0f * MINUS_3DB + LFE_GAIN)
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr: Float
                        val fc: Float
                        val lfe: Float
                        val sl: Float
                        val sr: Float
                        if (vorbisOrder) {
                            fc = src[s + 1].toFloat() * MINUS_3DB
                            fr = src[s + 2].toFloat()
                            sl = src[s + 3].toFloat() * MINUS_3DB
                            sr = src[s + 4].toFloat() * MINUS_3DB
                            lfe = src[s + 5].toFloat() * LFE_GAIN
                        } else {
                            fr = src[s + 1].toFloat()
                            fc = src[s + 2].toFloat() * MINUS_3DB
                            lfe = src[s + 3].toFloat() * LFE_GAIN
                            sl = src[s + 4].toFloat() * MINUS_3DB
                            sr = src[s + 5].toFloat() * MINUS_3DB
                        }
                        val centerAndLfe = fc + lfe
                        dst[d++] = clampToPcm16((fl + centerAndLfe + sl) * norm)
                        dst[d++] = clampToPcm16((fr + centerAndLfe + sr) * norm)
                        s += 6
                    }
                }
                7 -> {
                    val norm = 1.0f / (1.0f + 2.5f * MINUS_3DB + LFE_GAIN)
                    val bcGain = 0.5f * MINUS_3DB
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr: Float
                        val fc: Float
                        val lfe: Float
                        val bc: Float
                        val sl: Float
                        val sr: Float
                        if (vorbisOrder) {
                            fc = src[s + 1].toFloat() * MINUS_3DB
                            fr = src[s + 2].toFloat()
                            sl = src[s + 3].toFloat() * MINUS_3DB
                            sr = src[s + 4].toFloat() * MINUS_3DB
                            bc = src[s + 5].toFloat() * bcGain
                            lfe = src[s + 6].toFloat() * LFE_GAIN
                        } else {
                            fr = src[s + 1].toFloat()
                            fc = src[s + 2].toFloat() * MINUS_3DB
                            lfe = src[s + 3].toFloat() * LFE_GAIN
                            bc = src[s + 4].toFloat() * bcGain
                            sl = src[s + 5].toFloat() * MINUS_3DB
                            sr = src[s + 6].toFloat() * MINUS_3DB
                        }
                        val shared = fc + lfe + bc
                        dst[d++] = clampToPcm16((fl + shared + sl) * norm)
                        dst[d++] = clampToPcm16((fr + shared + sr) * norm)
                        s += 7
                    }
                }
                else -> {
                    val norm = 1.0f / (1.0f + 3.0f * MINUS_3DB + LFE_GAIN)
                    for (f in 0 until frames) {
                        val fl = src[s].toFloat()
                        val fr: Float
                        val fc: Float
                        val lfe: Float
                        val bl: Float
                        val br: Float
                        val sl: Float
                        val sr: Float
                        if (vorbisOrder) {
                            fc = src[s + 1].toFloat() * MINUS_3DB
                            fr = src[s + 2].toFloat()
                            sl = src[s + 3].toFloat() * MINUS_3DB
                            sr = src[s + 4].toFloat() * MINUS_3DB
                            bl = src[s + 5].toFloat() * MINUS_3DB
                            br = src[s + 6].toFloat() * MINUS_3DB
                            lfe = src[s + 7].toFloat() * LFE_GAIN
                        } else {
                            fr = src[s + 1].toFloat()
                            fc = src[s + 2].toFloat() * MINUS_3DB
                            lfe = src[s + 3].toFloat() * LFE_GAIN
                            bl = src[s + 4].toFloat() * MINUS_3DB
                            br = src[s + 5].toFloat() * MINUS_3DB
                            sl = src[s + 6].toFloat() * MINUS_3DB
                            sr = src[s + 7].toFloat() * MINUS_3DB
                        }
                        val centerAndLfe = fc + lfe
                        dst[d++] = clampToPcm16((fl + centerAndLfe + bl + sl) * norm)
                        dst[d++] = clampToPcm16((fr + centerAndLfe + br + sr) * norm)
                        s += 8
                    }
                }
            }
        }
    }
}
