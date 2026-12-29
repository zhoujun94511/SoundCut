package com.soundcut.app.media

import de.sciss.jump3r.mp3.BRHist
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.GetAudio
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.Closeable
import java.io.OutputStream

/**
 * Android-compatible pure-Java LAME 3.98.4 MP3 encoder wrapper (via de.sciss:jump3r:1.0.5, LGPL-2.1).
 * Uses jump3r's core [Lame] classes directly so it has zero dependency on `javax.sound.sampled`
 * and runs identically across arm64-v8a, armeabi-v7a, x86_64, x86, and JVM unit tests.
 */
class Jump3rMp3Encoder(
    val sampleRate: Int,
    val channelCount: Int,
    val bitrateKbps: Int,
    private val quality: Int = 5,
) : Closeable {

    private val lame: Lame
    private val gfp: LameGlobalFlags
    private var closed = false
    private var flushed = false

    // Reusable bounded buffers (4096 samples per channel per chunk)
    private val chunkSamplesPerChannel = 4096
    private val leftBuf = IntArray(chunkSamplesPerChannel)
    private val rightBuf = IntArray(chunkSamplesPerChannel)
    private val mp3Buf = ByteArray(16 * 1024)

    init {
        PcmConverter.validateForMp3(sampleRate, channelCount)
        require(bitrateKbps > 0) { "Bitrate must be positive: $bitrateKbps" }

        lame = Lame()
        val gaud = GetAudio()
        val ga = GainAnalysis()
        val bs = BitStream()
        val p = Presets()
        val qupvt = QuantizePVT()
        val qu = Quantize()
        val vbr = VBRTag()
        val ver = Version()
        val id3 = ID3Tag()
        val rv = Reservoir()
        val tak = Takehiro()
        val parse = Parse()
        val hist = BRHist()
        val mpg = MPGLib()
        val intf = Interface()
        val common = Common()

        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        gaud.setModules(parse, mpg)
        parse.setModules(ver, id3, p)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)
        // Keep reference to hist to mirror jump3r initialization cleanly
        hist.hashCode()

        gfp = lame.lame_init()
        id3.id3tag_init(gfp)
        gfp.write_id3tag_automatic = false
        gfp.num_channels = channelCount
        gfp.in_samplerate = sampleRate
        gfp.out_samplerate = sampleRate
        gfp.brate = PcmConverter.effectiveMp3Bitrate(sampleRate, bitrateKbps)
        gfp.quality = quality
        gfp.VBR = VbrMode.vbr_off // CBR fixed preset
        gfp.bWriteVbrTag = false
        gfp.mode = if (channelCount == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO

        val initRc = lame.lame_init_params(gfp)
        check(initRc >= 0) { "lame_init_params failed with code $initRc" }
        check(gfp.out_samplerate == sampleRate) { "MP3 encoder changed output sample rate" }
    }

    /**
     * Encodes interleaved signed 16-bit PCM samples into MP3 frames and writes them to [output].
     * @param pcmInterleaved interleaved 16-bit PCM array (length must be a multiple of [channelCount])
     * @param totalSamples total number of short values in [pcmInterleaved] to read (default: full array)
     * @return number of MP3 bytes written to [output]
     */
    fun encodeInterleavedPcm16(
        pcmInterleaved: ShortArray,
        output: OutputStream,
        totalSamples: Int = pcmInterleaved.size,
    ): Int {
        check(!closed) { "MP3 encoder is already closed" }
        require(totalSamples in 0..pcmInterleaved.size) { "PCM sample count out of range" }
        require(totalSamples % channelCount == 0) { "PCM buffer is not aligned to whole frames" }
        val framesTotal = totalSamples / channelCount
        if (framesTotal <= 0) return 0

        var writtenTotal = 0
        var frameOffset = 0
        while (frameOffset < framesTotal) {
            val framesInChunk = minOf(chunkSamplesPerChannel, framesTotal - frameOffset)
            if (channelCount == 1) {
                for (i in 0 until framesInChunk) {
                    val sample32 = pcmInterleaved[frameOffset + i].toInt() shl 16
                    leftBuf[i] = sample32
                    rightBuf[i] = sample32
                }
            } else {
                var srcIdx = frameOffset * 2
                for (i in 0 until framesInChunk) {
                    leftBuf[i] = pcmInterleaved[srcIdx++].toInt() shl 16
                    rightBuf[i] = pcmInterleaved[srcIdx++].toInt() shl 16
                }
            }

            val neededOut = (1.25 * framesInChunk + 7200).toInt()
            val outBuf = if (neededOut <= mp3Buf.size) mp3Buf else ByteArray(neededOut)
            val encoded = lame.lame_encode_buffer_int(
                gfp,
                leftBuf,
                rightBuf,
                framesInChunk,
                outBuf,
                0,
                outBuf.size,
            )
            if (encoded < 0) {
                throw IllegalStateException("lame_encode_buffer_int failed with code $encoded")
            }
            if (encoded > 0) {
                output.write(outBuf, 0, encoded)
                writtenTotal += encoded
            }
            frameOffset += framesInChunk
        }
        return writtenTotal
    }

    /**
     * Flushes any buffered MP3 frames at end-of-stream and writes them to [output].
     * Safe to call once; subsequent calls return 0.
     */
    fun flush(output: OutputStream): Int {
        if (closed || flushed) return 0
        flushed = true
        val encoded = lame.lame_encode_flush(gfp, mp3Buf, 0, mp3Buf.size)
        if (encoded < 0) {
            throw IllegalStateException("lame_encode_flush failed with code $encoded")
        }
        if (encoded > 0) {
            output.write(mp3Buf, 0, encoded)
        }
        output.flush()
        return encoded
    }

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { lame.lame_close(gfp) }
        }
    }
}
