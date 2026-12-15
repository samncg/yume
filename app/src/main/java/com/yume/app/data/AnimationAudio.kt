package com.yume.app.data

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * An animation's sound track: the file is decoded with Android's own codecs
 * (whatever the tablet plays: MP3, AAC, WAV, OGG, FLAC...), for the
 * timeline's waveform and for MP4 export, where it is encoded as AAC and
 * muxed in beside the picture.
 */
object AnimationAudio {

    /** Waveform resolution: one peak per this many milliseconds. */
    const val PEAK_MS = 10

    /** The file's first audio track, selected, or null. */
    private fun openAudio(file: File): Pair<MediaExtractor, MediaFormat>? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    ex.selectTrack(i)
                    return ex to f
                }
            }
            ex.release()
            null
        } catch (t: Throwable) {
            ex.release()
            null
        }
    }

    /** Length of the sound, in milliseconds (0 when it cannot be read). */
    fun durationMs(file: File): Long {
        val (ex, f) = openAudio(file) ?: return 0L
        ex.release()
        return if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
    }

    /**
     * Decodes from [startUs] to [endUs] (or the end), handing over 16-bit PCM
     * (interleaved) with its channel count and sample rate, and the time of
     * its first sample. False when the file cannot be decoded.
     */
    fun decode(
        file: File,
        startUs: Long = 0L,
        endUs: Long = Long.MAX_VALUE,
        cancelled: () -> Boolean = { false },
        onPcm: (pcm: ShortArray, count: Int, channels: Int, rate: Int, timeUs: Long) -> Unit
    ): Boolean {
        val (ex, format) = openAudio(file) ?: return false
        val mime = format.getString(MediaFormat.KEY_MIME) ?: run { ex.release(); return false }
        val codec = runCatching { MediaCodec.createDecoderByType(mime) }.getOrNull() ?: run { ex.release(); return false }
        var ok = false
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var channels = format.getIntegerOr(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var rate = format.getIntegerOr(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            var shorts = ShortArray(0)
            while (!outputDone) {
                if (cancelled()) return false
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > endUs) {
                            codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(idx, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        channels = of.getIntegerOr(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        rate = of.getIntegerOr(MediaFormat.KEY_SAMPLE_RATE, rate)
                    }
                    out >= 0 -> {
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(out)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val sb = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val count = sb.remaining()
                            if (shorts.size < count) shorts = ShortArray(count)
                            sb.get(shorts, 0, count)
                            // Samples before the start (decoding begins at a sync point) are skipped.
                            if (info.presentationTimeUs + count / max(1, channels) * 1_000_000L / max(1, rate) >= startUs &&
                                info.presentationTimeUs <= endUs
                            ) {
                                var skip = 0
                                if (info.presentationTimeUs < startUs) {
                                    skip = (((startUs - info.presentationTimeUs) * rate / 1_000_000L).toInt() * channels).coerceIn(0, count)
                                }
                                if (skip > 0) System.arraycopy(shorts, skip, shorts, 0, count - skip)
                                onPcm(shorts, count - skip, channels, rate, max(startUs, info.presentationTimeUs))
                            }
                        }
                        codec.releaseOutputBuffer(out, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            ok = true
        } catch (t: Throwable) {
            android.util.Log.w("Yume", "audio decode", t)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            ex.release()
        }
        return ok
    }

    private fun MediaFormat.getIntegerOr(key: String, def: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(def) else def

    /** The loudest sample in each [PEAK_MS] stretch, 0..1, for the waveform. */
    fun peaks(file: File, cancelled: () -> Boolean = { false }): FloatArray? {
        val out = ArrayList<Float>()
        var bucket = 0f
        var inBucket = 0
        var perBucket = 0
        val ok = decode(file, cancelled = cancelled) { pcm, count, channels, rate, _ ->
            if (perBucket == 0) perBucket = max(1, rate * PEAK_MS / 1000)
            var i = 0
            while (i < count) {
                var m = 0
                for (c in 0 until channels) if (i + c < count) m = max(m, abs(pcm[i + c].toInt()))
                bucket = max(bucket, m / 32768f)
                inBucket++
                if (inBucket >= perBucket) {
                    out.add(bucket)
                    bucket = 0f
                    inBucket = 0
                }
                i += channels
            }
        }
        if (!ok) return null
        if (inBucket > 0) out.add(bucket)
        return out.toFloatArray()
    }

    /**
     * The sound from [startUs], [durationUs] long, encoded as AAC into an
     * M4A file. Shorter sounds end early; nothing is padded.
     */
    fun encodeAac(file: File, startUs: Long, durationUs: Long, outFile: File): Boolean {
        // The source's layout, read up front (the encoder is set up before decoding).
        val (probe, pf) = openAudio(file) ?: return false
        probe.release()
        var channels = pf.getIntegerOr(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 2)
        var rate = pf.getIntegerOr(MediaFormat.KEY_SAMPLE_RATE, 44100)
        // Some sources report a different layout once decoding: decode a little first to see.
        decode(file, startUs, startUs + 50_000L) { _, _, ch, r, _ -> channels = ch.coerceIn(1, 2); rate = r }
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000 * channels / 2 + 64_000 * (2 - channels))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }.getOrNull() ?: return false
        var muxer: MediaMuxer? = null
        var ok = false
        try {
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val mx = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            var track = -1
            var started = false
            val info = MediaCodec.BufferInfo()
            var written = 0
            var eosOut = false
            fun drain(timeoutUs: Long, untilEos: Boolean) {
                // The end can come out during any drain: once it has, there is nothing more to wait for.
                var idle = 0
                while (!eosOut) {
                    val idx = enc.dequeueOutputBuffer(info, timeoutUs)
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!untilEos) return
                        // An encoder that never finishes is given up on after a few seconds.
                        if (++idle > 500) throw java.io.IOException("aac encoder stalled")
                        continue
                    }
                    idle = 0
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mx.addTrack(enc.outputFormat)
                        mx.start()
                        started = true
                        continue
                    }
                    if (idx < 0) continue
                    val buf = enc.getOutputBuffer(idx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && started) {
                        mx.writeSampleData(track, buf, info)
                        written++
                    }
                    enc.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) eosOut = true
                }
            }
            // PCM in, a frame at a time, timed by the samples fed so far.
            val frameBytes = 1024 * 2 * channels
            val pending = ByteBuffer.allocate(frameBytes * 4).order(ByteOrder.nativeOrder())
            var fedSamples = 0L
            val limitSamples = durationUs * rate / 1_000_000L
            fun feed(bytes: ByteBuffer, eos: Boolean) {
                var waits = 0
                while (bytes.remaining() > 0 || eos) {
                    val idx = enc.dequeueInputBuffer(10_000)
                    if (idx < 0) {
                        if (++waits > 500) throw java.io.IOException("aac encoder takes no input")
                        drain(0, false)
                        continue
                    }
                    waits = 0
                    val ib = enc.getInputBuffer(idx)!!
                    ib.clear()
                    val n = min(bytes.remaining(), ib.capacity())
                    val old = bytes.limit()
                    bytes.limit(bytes.position() + n)
                    ib.put(bytes)
                    bytes.limit(old)
                    val pts = fedSamples * 1_000_000L / rate
                    fedSamples += n / (2 * channels)
                    val last = eos && bytes.remaining() == 0
                    enc.queueInputBuffer(idx, 0, n, pts, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    drain(0, false)
                    if (last) return
                }
            }
            val decoded = decode(file, startUs, startUs + durationUs) { pcm, count, ch, _, _ ->
                // Down- or up-mix to the encoder's channel count.
                var i = 0
                while (i < count && fedSamples + pending.position() / (2 * channels) < limitSamples) {
                    if (channels == ch) {
                        for (c in 0 until channels) pending.putShort(pcm[i + c])
                    } else if (channels == 1) {
                        var s = 0
                        for (c in 0 until ch) s += pcm[i + c]
                        pending.putShort((s / ch).toShort())
                    } else {
                        pending.putShort(pcm[i]); pending.putShort(pcm[i])
                    }
                    i += ch
                    if (pending.position() >= frameBytes) {
                        pending.flip()
                        feed(pending, false)
                        pending.clear()
                    }
                }
            }
            pending.flip()
            feed(pending, true)
            drain(10_000, true)
            ok = decoded && written > 0
        } catch (t: Throwable) {
            android.util.Log.w("Yume", "aac encode", t)
            ok = false
        } finally {
            runCatching { enc.stop() }
            runCatching { enc.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
        return ok
    }

    /** One MP4 with the picture of [video] and the sound of [audio]. */
    fun mux(video: File, audio: File, outFile: File): Boolean {
        val vx = MediaExtractor()
        val ax = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            vx.setDataSource(video.absolutePath)
            ax.setDataSource(audio.absolutePath)
            val mx = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            fun pick(ex: MediaExtractor, prefix: String): Int {
                for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true) return i
                return -1
            }
            val vi = pick(vx, "video/")
            val ai = pick(ax, "audio/")
            if (vi < 0 || ai < 0) return false
            vx.selectTrack(vi)
            ax.selectTrack(ai)
            val vt = mx.addTrack(vx.getTrackFormat(vi))
            val at = mx.addTrack(ax.getTrackFormat(ai))
            mx.start()
            val buf = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            // Interleaved by time, as players like.
            var vDone = false
            var aDone = false
            while (!vDone || !aDone) {
                val takeVideo = !vDone && (aDone || vx.sampleTime <= ax.sampleTime)
                val ex = if (takeVideo) vx else ax
                val n = ex.readSampleData(buf, 0)
                if (n < 0) {
                    if (takeVideo) vDone = true else aDone = true
                    continue
                }
                info.set(0, n, ex.sampleTime, if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                mx.writeSampleData(if (takeVideo) vt else at, buf, info)
                ex.advance()
            }
            true
        } catch (t: Throwable) {
            android.util.Log.w("Yume", "mux", t)
            false
        } finally {
            vx.release()
            ax.release()
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }
}
