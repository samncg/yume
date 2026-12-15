package com.yume.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.yume.app.engine.DrawingSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Animation exports: every frame of the timeline composited like the canvas,
 * one at a time on the engine's thread (so memory stays at one frame), then
 * written as an animated GIF, an MP4 video, an animated WebP or a zip of PNGs.
 */
object AnimationExport {

    /** Long edge of the exported frames, per format. */
    fun maxEdge(format: ExportFormat): Int = when (format) {
        ExportFormat.AnimGif -> 800
        ExportFormat.AnimMp4 -> 1920
        ExportFormat.AnimWebp -> 1600
        ExportFormat.AnimApng -> 1600
        ExportFormat.AnimSheet -> 1024
        else -> 4096
    }

    /** A sprite sheet's long edge at most. */
    const val SHEET_MAX = 8192

    /**
     * Writes the animation in [format]: every frame, or only [range] when
     * given. [audio], when given, becomes the MP4's sound (from the range's
     * start).
     */
    fun write(
        session: DrawingSession,
        format: ExportFormat,
        out: OutputStream,
        scratch: File,
        range: IntRange? = null,
        audio: File? = null
    ): Boolean {
        val engine = session.engine
        val all = 0 until engine.frameCount
        val frames = range?.let { maxOf(it.first, 0)..minOf(it.last, engine.frameCount - 1) }?.takeIf { !it.isEmpty() } ?: all
        val first = frames.first
        val n = frames.last - frames.first + 1
        if (n < 1) return false
        var maxPx = min(maxEdge(format), max(engine.width, engine.height))
        if (format == ExportFormat.AnimSheet) {
            // The sheet itself stays within SHEET_MAX.
            val cols = kotlin.math.ceil(kotlin.math.sqrt(n.toDouble())).toInt()
            maxPx = min(maxPx, SHEET_MAX / cols)
        }
        val keep = engine.currentFrame
        val transparent = engine.isTransparentBackground
        fun frame(f: Int): Bitmap? {
            var b: Bitmap? = null
            if (!session.runOnOwner(120_000L) { b = engine.renderFrame(first + f, maxPx) }) return null
            Exporter.progress = (f + 1f) / n
            return b
        }
        return try {
            when (format) {
                ExportFormat.AnimGif -> writeGif(n, engine.fps, transparent, out, ::frame)
                ExportFormat.AnimWebp -> writeWebp(n, engine.fps, out, ::frame)
                ExportFormat.AnimPngs -> writePngs(n, out, ::frame)
                ExportFormat.AnimApng -> writeApng(n, engine.fps, out, ::frame)
                ExportFormat.AnimSheet -> writeSheet(n, out, ::frame)
                ExportFormat.AnimMp4 -> {
                    val tmp = File(scratch, "animation-tmp.mp4")
                    var ok = writeMp4(n, engine.fps, tmp, frame = ::frame)
                    var result = tmp
                    if (ok && audio != null && audio.exists()) {
                        // The sound for the frames exported, then both in one file.
                        val sound = File(scratch, "animation-sound.m4a")
                        val both = File(scratch, "animation-with-sound.mp4")
                        val startUs = first * 1_000_000L / engine.fps
                        val lenUs = n * 1_000_000L / engine.fps
                        if (AnimationAudio.encodeAac(audio, startUs, lenUs, sound) && AnimationAudio.mux(tmp, sound, both)) result = both
                        sound.delete()
                    }
                    if (ok) result.inputStream().use { it.copyTo(out) }
                    tmp.delete()
                    File(scratch, "animation-with-sound.mp4").delete()
                    ok
                }
                else -> false
            }
        } catch (t: Throwable) {
            android.util.Log.w("Yume", "animation export failed", t)
            false
        } finally {
            session.runOnOwner { engine.setFrame(keep) }
        }
    }

    // ------------------------------------------------------------- PNGs

    private fun writePngs(n: Int, out: OutputStream, frame: (Int) -> Bitmap?): Boolean {
        val zip = ZipOutputStream(out)
        for (f in 0 until n) {
            val b = frame(f) ?: return false
            zip.putNextEntry(ZipEntry("frame_%04d.png".format(f + 1)))
            b.compress(Bitmap.CompressFormat.PNG, 100, zip)
            zip.closeEntry()
            b.recycle()
        }
        zip.finish()
        return true
    }

    // ------------------------------------------------------------- APNG

    /**
     * Animated PNG: each frame encoded by Android's own PNG encoder, its
     * image data then carried in fcTL / fdAT chunks. A viewer without APNG
     * support shows the first frame.
     */
    fun writeApng(n: Int, fps: Int, out: OutputStream, frame: (Int) -> Bitmap?): Boolean {
        val body = ByteArrayOutputStream()
        var ihdr: ByteArray? = null
        var seq = 0
        for (f in 0 until n) {
            val b = frame(f) ?: return false
            // Every frame RGBA, so they share one header.
            b.setHasAlpha(true)
            val png = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            b.recycle()
            val chunks = pngChunks(png) ?: return false
            val head = chunks.firstOrNull { it.first == "IHDR" }?.second ?: return false
            if (ihdr == null) ihdr = head else if (!head.contentEquals(ihdr)) return false
            val w = be32(head, 0)
            val h = be32(head, 4)
            // fcTL: the whole canvas, 1/fps seconds, replacing what was there.
            val fctl = ByteArrayOutputStream().apply {
                write(be32b(seq++)); write(be32b(w)); write(be32b(h)); write(be32b(0)); write(be32b(0))
                write(be16b(1)); write(be16b(fps.coerceIn(1, 1000)))
                write(1) // dispose: to transparent
                write(0) // blend: source
            }.toByteArray()
            writePngChunk(body, "fcTL", fctl)
            for ((id, data) in chunks) {
                if (id != "IDAT") continue
                if (f == 0) writePngChunk(body, "IDAT", data)
                else writePngChunk(body, "fdAT", be32b(seq++) + data)
            }
        }
        val head = ihdr ?: return false
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val file = ByteArrayOutputStream()
        writePngChunk(file, "IHDR", head)
        writePngChunk(file, "acTL", be32b(n) + be32b(0)) // n frames, loop forever
        out.write(file.toByteArray())
        out.write(body.toByteArray())
        val end = ByteArrayOutputStream().also { writePngChunk(it, "IEND", ByteArray(0)) }
        out.write(end.toByteArray())
        out.flush()
        return true
    }

    /** A PNG file's chunks (type, data), or null when it is not a PNG. */
    internal fun pngChunks(png: ByteArray): List<Pair<String, ByteArray>>? {
        if (png.size < 8 || png[1] != 'P'.code.toByte() || png[2] != 'N'.code.toByte()) return null
        val out = ArrayList<Pair<String, ByteArray>>()
        var q = 8
        while (q + 12 <= png.size) {
            val len = be32(png, q)
            if (len < 0 || q + 12 + len > png.size) return null
            val id = String(png, q + 4, 4, Charsets.US_ASCII)
            out.add(id to png.copyOfRange(q + 8, q + 8 + len))
            q += 12 + len
            if (id == "IEND") break
        }
        return out
    }

    private fun writePngChunk(out: ByteArrayOutputStream, id: String, data: ByteArray) {
        val type = id.toByteArray(Charsets.US_ASCII)
        out.write(be32b(data.size))
        out.write(type)
        out.write(data)
        val crc = java.util.zip.CRC32()
        crc.update(type)
        crc.update(data)
        out.write(be32b(crc.value.toInt()))
    }

    internal fun be32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 255) shl 24) or ((b[at + 1].toInt() and 255) shl 16) or ((b[at + 2].toInt() and 255) shl 8) or (b[at + 3].toInt() and 255)

    private fun be32b(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun be16b(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())

    // ------------------------------------------------------------- sprite sheet

    /** Every frame in one PNG, left to right then down, in a near-square grid. */
    private fun writeSheet(n: Int, out: OutputStream, frame: (Int) -> Bitmap?): Boolean {
        val cols = kotlin.math.ceil(kotlin.math.sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = (n + cols - 1) / cols
        var sheet: Bitmap? = null
        var canvas: Canvas? = null
        var cw = 0
        var ch = 0
        try {
            for (f in 0 until n) {
                val b = frame(f) ?: return false
                if (sheet == null) {
                    cw = b.width
                    ch = b.height
                    sheet = Bitmap.createBitmap(cw * cols, ch * rows, Bitmap.Config.ARGB_8888)
                    canvas = Canvas(sheet)
                }
                canvas!!.drawBitmap(b, ((f % cols) * cw).toFloat(), ((f / cols) * ch).toFloat(), null)
                b.recycle()
            }
            sheet?.compress(Bitmap.CompressFormat.PNG, 100, out) ?: return false
            out.flush()
            return true
        } finally {
            sheet?.recycle()
        }
    }

    // ------------------------------------------------------------- MP4

    /**
     * H.264 at the animation's speed, on white (video has no transparency).
     * Every frame is queued as its own input buffer with its own timestamp,
     * so none can be dropped (an input surface skips frames posted faster
     * than the encoder takes them).
     */
    fun writeMp4(
        n: Int,
        fps: Int,
        outFile: File,
        /** The video's size (rounded to the 16-pixel grid); null: the first frame's. */
        size: Pair<Int, Int>? = null,
        /** Behind each frame (frames are fitted inside, centred). */
        background: Int = Color.WHITE,
        /** False: the frames belong to the caller (it may hand the same one again). */
        recycleFrames: Boolean = true,
        frame: (Int) -> Bitmap?
    ): Boolean {
        val first = frame(0) ?: return false
        // Even sizes on a 16-pixel grid, as encoders want.
        val w = max(16, ((size?.first ?: first.width) / 16) * 16)
        val h = max(16, ((size?.second ?: first.height) / 16) * 16)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * fps * 0.25f).toInt().coerceIn(2_000_000, 20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull()
        if (codec == null) {
            if (recycleFrames) first.recycle()
            return false
        }
        var muxer: MediaMuxer? = null
        var ok = false
        val frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBmp)
        val px = IntArray(w * h)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mx = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            var track = -1
            var written = 0
            var done = false
            val info = MediaCodec.BufferInfo()
            fun drain(timeoutUs: Long) {
                while (!done) {
                    val idx = codec.dequeueOutputBuffer(info, timeoutUs)
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mx.addTrack(codec.outputFormat)
                        mx.start()
                        continue
                    }
                    if (idx < 0) continue
                    val buf = codec.getOutputBuffer(idx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && track >= 0) {
                        mx.writeSampleData(track, buf, info)
                        written++
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                }
            }
            fun queue(bmp: Bitmap?, index: Int) {
                var inIdx: Int
                while (true) {
                    inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) break
                    drain(0)
                }
                val pts = index * 1_000_000L / fps
                if (bmp == null) {
                    codec.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    return
                }
                frameCanvas.drawColor(background)
                // Fitted inside, centred: a frame of another shape gets bars.
                val fs = min(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
                val dw = bmp.width * fs
                val dh = bmp.height * fs
                frameCanvas.drawBitmap(bmp, null, RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), paint)
                frameBmp.getPixels(px, 0, w, 0, 0, w, h)
                val image = codec.getInputImage(inIdx) ?: throw java.io.IOException("no input image")
                fillYuv(image, px, w, h)
                codec.queueInputBuffer(inIdx, 0, w * h * 3 / 2, pts, 0)
                drain(0)
            }
            queue(first, 0)
            if (recycleFrames) first.recycle()
            for (f in 1 until n) {
                val b = frame(f) ?: throw java.io.IOException("frame $f")
                queue(b, f)
                if (recycleFrames) b.recycle()
            }
            queue(null, n)
            while (!done) drain(10_000)
            ok = written == n
            if (!ok) android.util.Log.w("Yume", "mp4: $written of $n frames written")
        } catch (t: Throwable) {
            android.util.Log.w("Yume", "mp4", t)
            ok = false
        } finally {
            frameBmp.recycle()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
        return ok
    }

    /** ARGB (opaque) into the encoder's YUV 4:2:0 image (BT.601, video range), any plane layout. */
    private fun fillYuv(image: android.media.Image, px: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val yP = planes[0]
        val uP = planes[1]
        val vP = planes[2]
        val yb = yP.buffer
        val ub = uP.buffer
        val vb = vP.buffer
        for (y in 0 until h) {
            val row = y * yP.rowStride
            for (x in 0 until w) {
                val c = px[y * w + x]
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                yb.put(row + x * yP.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
            }
        }
        for (y in 0 until h / 2) {
            for (x in 0 until w / 2) {
                // The average of the 2 x 2 block.
                var r = 0; var g = 0; var b = 0
                for (dy in 0..1) for (dx in 0..1) {
                    val c = px[(y * 2 + dy) * w + x * 2 + dx]
                    r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255
                }
                r /= 4; g /= 4; b /= 4
                val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                ub.put(y * uP.rowStride + x * uP.pixelStride, u.coerceIn(0, 255).toByte())
                vb.put(y * vP.rowStride + x * vP.pixelStride, v.coerceIn(0, 255).toByte())
            }
        }
    }

    // ------------------------------------------------------------- WebP

    /**
     * Animated WebP: each frame compressed by Android's own WebP encoder,
     * then its image chunks wrapped in ANMF frames (VP8X + ANIM header).
     */
    fun writeWebp(n: Int, fps: Int, out: OutputStream, frame: (Int) -> Bitmap?): Boolean {
        val body = ByteArrayOutputStream()
        var w = 0
        var h = 0
        var anyAlpha = false
        val durationMs = (1000f / fps).roundToInt().coerceIn(1, 0xFFFFFF)
        val frames = ByteArrayOutputStream()
        for (f in 0 until n) {
            val b = frame(f) ?: return false
            if (f == 0) { w = b.width; h = b.height }
            val one = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            b.compress(fmt, 92, one)
            b.recycle()
            val chunks = imageChunks(one.toByteArray()) ?: return false
            if (chunks.any { it.first == "ALPH" || it.first == "VP8L" }) anyAlpha = true
            val payload = ByteArrayOutputStream()
            payload.write(le24(0)); payload.write(le24(0))
            payload.write(le24(w - 1)); payload.write(le24(h - 1))
            payload.write(le24(durationMs))
            // Do not blend with the previous frame; keep it (each frame is whole).
            payload.write(0x02)
            for ((id, data) in chunks) writeChunk(payload, id, data)
            writeChunk(frames, "ANMF", payload.toByteArray())
        }
        val vp8x = ByteArray(10)
        vp8x[0] = (0x02 or (if (anyAlpha) 0x10 else 0)).toByte()
        le24(w - 1).copyInto(vp8x, 4)
        le24(h - 1).copyInto(vp8x, 7)
        writeChunk(body, "VP8X", vp8x)
        // Background colour (unused by most players), loop forever.
        writeChunk(body, "ANIM", byteArrayOf(0, 0, 0, 0, 0, 0))
        frames.writeTo(body)
        val bytes = body.toByteArray()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32(bytes.size + 4))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        return true
    }

    /** The image chunks (VP8, VP8L, ALPH) of a still WebP file, or null if it is not one. */
    internal fun imageChunks(webp: ByteArray): List<Pair<String, ByteArray>>? {
        if (webp.size < 12 || String(webp, 0, 4, Charsets.US_ASCII) != "RIFF" || String(webp, 8, 4, Charsets.US_ASCII) != "WEBP") return null
        val out = ArrayList<Pair<String, ByteArray>>()
        var p = 12
        while (p + 8 <= webp.size) {
            val id = String(webp, p, 4, Charsets.US_ASCII)
            val size = (webp[p + 4].toInt() and 255) or ((webp[p + 5].toInt() and 255) shl 8) or
                ((webp[p + 6].toInt() and 255) shl 16) or ((webp[p + 7].toInt() and 255) shl 24)
            if (size < 0 || p + 8 + size > webp.size) return null
            if (id == "VP8 " || id == "VP8L" || id == "ALPH") out.add(id to webp.copyOfRange(p + 8, p + 8 + size))
            p += 8 + size + (size and 1)
        }
        return out.takeIf { c -> c.any { it.first != "ALPH" } }
    }

    private fun writeChunk(out: ByteArrayOutputStream, id: String, data: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        out.write(le32(data.size))
        out.write(data)
        if (data.size and 1 == 1) out.write(0)
    }

    private fun le24(v: Int) = byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte(), ((v shr 16) and 255).toByte())
    private fun le32(v: Int) = byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte(), ((v shr 16) and 255).toByte(), ((v shr 24) and 255).toByte())

    // ------------------------------------------------------------- GIF

    /**
     * Animated GIF, looping: each frame with its own 256-colour palette
     * (median cut), see-through pixels kept when the background is
     * transparent, and the frame delay from the animation's speed.
     */
    fun writeGif(n: Int, fps: Int, transparent: Boolean, out: OutputStream, frame: (Int) -> Bitmap?): Boolean {
        var w = 0
        var h = 0
        val delayCs = (100f / fps).roundToInt().coerceIn(2, 65535)
        for (f in 0 until n) {
            val b = frame(f) ?: return false
            if (f == 0) {
                w = b.width
                h = b.height
                out.write("GIF89a".toByteArray(Charsets.US_ASCII))
                out.write(le16(w)); out.write(le16(h))
                // No global colour table; each frame has its own.
                out.write(0x00); out.write(0); out.write(0)
                // Loop forever (NETSCAPE2.0).
                out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
                out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
                out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))
            }
            val px = IntArray(w * h)
            if (b.width == w && b.height == h) b.getPixels(px, 0, w, 0, 0, w, h)
            else Bitmap.createScaledBitmap(b, w, h, true).also { it.getPixels(px, 0, w, 0, 0, w, h); it.recycle() }
            b.recycle()
            val (palette, indices, clearIndex) = quantize(px, transparent)
            // Graphic control: delay, and (transparent) clear to background before the next frame.
            val packed = (if (transparent) (2 shl 2) else (1 shl 2)) or (if (clearIndex >= 0) 1 else 0)
            out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, packed.toByte()))
            out.write(le16(delayCs))
            out.write(if (clearIndex >= 0) clearIndex else 0)
            out.write(0)
            // Image descriptor with a 256-entry local colour table.
            out.write(0x2C)
            out.write(le16(0)); out.write(le16(0)); out.write(le16(w)); out.write(le16(h))
            out.write(0x80 or 0x07)
            val table = ByteArray(256 * 3)
            for (i in palette.indices) {
                table[i * 3] = ((palette[i] shr 16) and 255).toByte()
                table[i * 3 + 1] = ((palette[i] shr 8) and 255).toByte()
                table[i * 3 + 2] = (palette[i] and 255).toByte()
            }
            out.write(table)
            lzw(indices, out)
        }
        out.write(0x3B)
        return true
    }

    private fun le16(v: Int) = byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte())

    private class Box(val colors: IntArray, val from: Int, val to: Int) {
        // Colours are 15-bit (5 bits per channel) histogram entries.
        fun range(shift: Int): Int {
            var lo = 31; var hi = 0
            for (i in from until to) { val v = (colors[i] shr shift) and 31; if (v < lo) lo = v; if (v > hi) hi = v }
            return hi - lo
        }
    }

    /**
     * Up to 255 colours by median cut over a 5-bit-per-channel histogram
     * (one more slot for transparency), and each pixel's palette index.
     */
    internal fun quantize(px: IntArray, transparent: Boolean): Triple<IntArray, ByteArray, Int> {
        val counts = IntArray(32768)
        var anyClear = false
        for (p in px) {
            if (transparent && (p ushr 24) < 128) { anyClear = true; continue }
            counts[((p shr 9) and 0x7C00) or ((p shr 6) and 0x3E0) or ((p shr 3) and 0x1F)]++
        }
        val used = (0 until 32768).filter { counts[it] > 0 }.toIntArray()
        val maxColors = if (anyClear) 255 else 256
        val boxes = ArrayList<Box>()
        if (used.isNotEmpty()) boxes.add(Box(used, 0, used.size))
        while (boxes.size < maxColors) {
            // Split the box with the widest channel (and more than one colour).
            var best = -1; var bestRange = 0; var bestShift = 0
            for ((i, bx) in boxes.withIndex()) {
                if (bx.to - bx.from < 2) continue
                for (shift in intArrayOf(10, 5, 0)) {
                    val r = bx.range(shift)
                    if (r > bestRange) { bestRange = r; best = i; bestShift = shift }
                }
            }
            if (best < 0) break
            val bx = boxes.removeAt(best)
            val sub = bx.colors.copyOfRange(bx.from, bx.to).sortedBy { (it shr bestShift) and 31 }.toIntArray()
            // Median by pixel count, so busy colours get their own entries.
            val total = sub.sumOf { counts[it].toLong() }
            var acc = 0L
            var cut = 1
            for (i in sub.indices) {
                acc += counts[sub[i]]
                if (acc * 2 >= total) { cut = (i + 1).coerceIn(1, sub.size - 1); break }
            }
            sub.copyInto(bx.colors, bx.from)
            boxes.add(Box(bx.colors, bx.from, bx.from + cut))
            boxes.add(Box(bx.colors, bx.from + cut, bx.to))
        }
        val palette = IntArray(boxes.size + if (anyClear) 1 else 0)
        val lut = ShortArray(32768)
        for ((i, bx) in boxes.withIndex()) {
            var r = 0L; var g = 0L; var b = 0L; var c = 0L
            for (k in bx.from until bx.to) {
                val v = bx.colors[k]
                val n = counts[v].toLong()
                r += ((v shr 10) and 31) * n; g += ((v shr 5) and 31) * n; b += (v and 31) * n; c += n
            }
            if (c == 0L) c = 1
            fun ch(s: Long) = ((s.toFloat() / c) * 255f / 31f).roundToInt().coerceIn(0, 255)
            palette[i] = (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
            for (k in bx.from until bx.to) lut[bx.colors[k]] = i.toShort()
        }
        val clear = if (anyClear) palette.size - 1 else -1
        val idx = ByteArray(px.size)
        for (i in px.indices) {
            val p = px[i]
            idx[i] = if (transparent && (p ushr 24) < 128) clear.toByte()
            else lut[((p shr 9) and 0x7C00) or ((p shr 6) and 0x3E0) or ((p shr 3) and 0x1F)].toByte()
        }
        return Triple(palette, idx, clear)
    }

    /** GIF's variable-length LZW for 8-bit indices, in 255-byte sub-blocks. */
    internal fun lzw(indices: ByteArray, out: OutputStream) {
        val minCode = 8
        out.write(minCode)
        val clearCode = 1 shl minCode
        val endCode = clearCode + 1
        val block = ByteArray(255)
        var blockLen = 0
        var bitBuf = 0
        var bitCount = 0
        fun flushBlock() {
            if (blockLen > 0) {
                out.write(blockLen)
                out.write(block, 0, blockLen)
                blockLen = 0
            }
        }
        fun emit(code: Int, size: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += size
            while (bitCount >= 8) {
                block[blockLen++] = (bitBuf and 255).toByte()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
                if (blockLen == 255) flushBlock()
            }
        }
        // Dictionary: (prefix code << 8 | byte) -> code.
        val dict = HashMap<Int, Int>(8192)
        var codeSize = minCode + 1
        var next = endCode + 1
        emit(clearCode, codeSize)
        if (indices.isEmpty()) {
            emit(endCode, codeSize)
        } else {
            var prefix = indices[0].toInt() and 255
            for (i in 1 until indices.size) {
                val k = indices[i].toInt() and 255
                val key = (prefix shl 8) or k
                val found = dict[key]
                if (found != null) {
                    prefix = found
                    continue
                }
                emit(prefix, codeSize)
                if (next < 4096) {
                    dict[key] = next++
                    if (next > (1 shl codeSize) && codeSize < 12) codeSize++
                } else {
                    // Table full: start again.
                    emit(clearCode, codeSize)
                    dict.clear()
                    codeSize = minCode + 1
                    next = endCode + 1
                }
                prefix = k
            }
            emit(prefix, codeSize)
            // The decoder widens its codes once the table reaches the next
            // power of two, before reading the end code.
            if (next >= (1 shl codeSize) && codeSize < 12) codeSize++
            emit(endCode, codeSize)
        }
        if (bitCount > 0) {
            block[blockLen++] = (bitBuf and 255).toByte()
            if (blockLen == 255) flushBlock()
        }
        flushBlock()
        out.write(0)
    }
}
