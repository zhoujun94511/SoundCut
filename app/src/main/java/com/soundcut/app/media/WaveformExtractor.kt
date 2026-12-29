package com.soundcut.app.media

import android.media.MediaExtractor
import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * Ultra-fast (<80ms) acoustic envelope sampler for the interactive Waveform Trim Sheet.
 * Seeks evenly across [bucketCount] timestamps on the selected audio track and estimates
 * normalized relative energy `[0.10f..1.0f]` from compressed packet sizes & byte variance
 * without decoding the entire video first.
 */
internal object WaveformExtractor {
    private const val DEFAULT_BUCKETS = 72
    private const val PROBE_BUFFER_BYTES = 32 * 1024

    fun sampleEnvelope(
        extractor: MediaExtractor,
        trackIndex: Int,
        durationMs: Long,
        bucketCount: Int = DEFAULT_BUCKETS,
    ): List<Float> {
        if (trackIndex < 0 || durationMs <= 0L || bucketCount <= 0) return emptyList()
        return runCatching {
            CodecSupport.unselectOtherTracks(extractor, trackIndex)
            extractor.selectTrack(trackIndex)

            val buf = ByteBuffer.allocate(PROBE_BUFFER_BYTES)
            val totalUs = durationMs * 1_000L
            val rawEnergies = FloatArray(bucketCount)

            for (i in 0 until bucketCount) {
                val targetUs = ((i.toLong() * totalUs) / bucketCount).coerceAtLeast(0L)
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var accSize = 0
                var varianceAcc = 0.0
                var varianceSamples = 0
                // Read up to 3 consecutive audio packets per bucket for stable energy estimate
                repeat(3) {
                    buf.clear()
                    val n = extractor.readSampleData(buf, 0)
                    if (n > 0) {
                        accSize += n
                        val step = maxOf(1, n / 24)
                        var prev = (buf.get(0).toInt() and 0xFF) - 128
                        var pos = step
                        while (pos < n) {
                            val cur = (buf.get(pos).toInt() and 0xFF) - 128
                            val diff = (cur - prev).toDouble()
                            varianceAcc += diff * diff
                            varianceSamples++
                            prev = cur
                            pos += step
                        }
                        extractor.advance()
                    }
                }
                val rmsProxy = if (varianceSamples > 0) sqrt(varianceAcc / varianceSamples).toFloat() else 0f
                rawEnergies[i] = accSize.toFloat() * (0.35f + 0.65f * (rmsProxy / 180f).coerceIn(0f, 1.4f))
            }

            // Light 3-tap smoothing + normalize into [0.12f..1.0f]
            val smoothed = FloatArray(bucketCount)
            var minVal = Float.MAX_VALUE
            var maxVal = 0f
            for (i in 0 until bucketCount) {
                val prev = rawEnergies[(i - 1).coerceAtLeast(0)]
                val cur = rawEnergies[i]
                val next = rawEnergies[(i + 1).coerceAtMost(bucketCount - 1)]
                val v = 0.22f * prev + 0.56f * cur + 0.22f * next
                smoothed[i] = v
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
            val span = (maxVal - minVal).takeIf { it > 1e-3f } ?: maxVal.coerceAtLeast(1f)
            List(bucketCount) { idx ->
                val norm = ((smoothed[idx] - minVal * 0.65f) / span).coerceIn(0f, 1f)
                (0.12f + 0.88f * norm).coerceIn(0.12f, 1.0f)
            }
        }.getOrDefault(emptyList())
    }
}
