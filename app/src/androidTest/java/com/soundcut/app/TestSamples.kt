package com.soundcut.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.soundcut.app.media.getIntegerOrDefault
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

object TestSamples {
    /** Copies a bundled sample into the app-private cache directory. */
    fun file(context: Context, name: String): File {
        val dir = File(context.cacheDir, "test_samples").apply { mkdirs() }
        val target = File(dir, name)
        if (!target.exists()) {
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            assets.open(name).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        return target
    }

    fun uri(name: String): Uri = SampleProvider.uri("file", name)

    /** Keeps a copy of an output so it can be pulled and inspected with ffprobe. */
    fun keepOutput(context: Context, file: File, label: String) {
        val dir = File(context.filesDir, "test_outputs").apply { mkdirs() }
        file.copyTo(File(dir, "$label.${file.extension}"), overwrite = true)
    }
}

class DecodedAudio(
    val mime: String,
    val trackCount: Int,
    val sampleRate: Int,
    val channels: Int,
    val pcm: ShortArray,
) {
    val frames: Int get() = pcm.size / channels
    val durationMs: Long get() = frames * 1000L / sampleRate

    fun rms(channel: Int, fromMs: Long = 0, toMs: Long = durationMs): Double {
        val (a, b) = range(fromMs, toMs)
        if (b <= a) return 0.0
        var sum = 0.0
        for (f in a until b) {
            val v = pcm[f * channels + channel].toDouble()
            sum += v * v
        }
        return sqrt(sum / (b - a))
    }

    /** Goertzel power of [freq] in the given window. */
    fun power(channel: Int, freq: Double, fromMs: Long, toMs: Long): Double {
        val (a, b) = range(fromMs, toMs)
        val coeff = 2 * cos(2 * PI * freq / sampleRate)
        var s1 = 0.0
        var s2 = 0.0
        for (f in a until b) {
            val s0 = pcm[f * channels + channel] + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return s1 * s1 + s2 * s2 - coeff * s1 * s2
    }

    fun assertDominant(channel: Int, freq: Double, others: List<Double>, fromMs: Long, toMs: Long) {
        val target = power(channel, freq, fromMs, toMs)
        for (other in others) {
            val p = power(channel, other, fromMs, toMs)
            assertTrue("ch$channel ${freq}Hz should dominate ${other}Hz in $fromMs-$toMs ms ($target vs $p)", target > p * 10)
        }
    }

    private fun range(fromMs: Long, toMs: Long): Pair<Int, Int> {
        val a = (fromMs * sampleRate / 1000).toInt().coerceIn(0, frames)
        val b = (toMs * sampleRate / 1000).toInt().coerceIn(0, frames)
        return a to b
    }

    fun log(label: String, expectedMs: Long) {
        Log.i("AudioExtractorTest", "$label mime=$mime rate=$sampleRate ch=$channels durationMs=$durationMs expectedMs=$expectedMs deltaMs=${durationMs - expectedMs}")
    }

    companion object {
        fun decode(file: File): DecodedAudio {
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(file.absolutePath)
                val trackCount = extractor.trackCount
                val index = (0 until trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
                }
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                extractor.selectTrack(index)
                var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(format, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var buf = ShortArray(1 shl 16)
                var size = 0
                var inputDone = false
                var done = false
                val deadline = System.currentTimeMillis() + 60_000
                while (!done) {
                    assertTrue("Decoder timed out", System.currentTimeMillis() < deadline)
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val inBuf = decoder.getInputBuffer(i)!!
                            val n = extractor.readSampleData(inBuf, 0)
                            if (n < 0) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(i, 0, n, extractor.sampleTime.coerceAtLeast(0), 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        rate = decoder.outputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, rate)
                        channels = decoder.outputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                    } else if (o >= 0) {
                        val out = decoder.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val shorts = out.asShortBuffer()
                        val count = shorts.remaining()
                        if (size + count > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + count))
                        shorts.get(buf, size, count)
                        size += count
                        decoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    }
                }
                return DecodedAudio(mime, trackCount, rate, channels, buf.copyOf(size))
            } finally {
                runCatching { decoder?.stop() }
                runCatching { decoder?.release() }
                extractor.release()
            }
        }
    }
}
