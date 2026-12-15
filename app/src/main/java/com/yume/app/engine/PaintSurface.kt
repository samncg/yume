package com.yume.app.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Process
import java.nio.IntBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The patch of canvas a real-paint stroke is working on, held in memory.
 *
 * A real-paint dab reads the canvas under the tip and lerps the layer toward
 * the mixed paint. Going through bitmaps for that costs a fixed 60-100 us per
 * dab however small the brush is, and a small brush lays over a thousand dabs
 * per 1000 px of stroke. Here the dabs of a pen movement are read from and laid
 * into plain arrays, and the layer is written once at the end of it ([flush]).
 *
 * Each symmetry copy works in its own window. Windows in use never overlap:
 * loading one over another first writes that one back and lets it go.
 *
 * Window pixels are premultiplied, as they sit in a bitmap's memory (red in
 * the low byte), so nothing is lost on the way in and out.
 */
internal class PaintSurface {

    /** The layer being painted: how to read and write it. */
    interface Target {
        /** The layer as it was before the stroke, for [rect], to the top left of [out]. */
        fun readBase(rect: Rect, out: Bitmap)
        /** The layer as it is now. */
        fun readLive(rect: Rect, out: Bitmap)
        /** Replaces [rect] (document px) with [src]'s [from]. */
        fun write(rect: Rect, src: Bitmap, from: Rect)
    }

    class Window {
        val rect = Rect()
        val dirty = Rect()
        var active = false
        var base = IntArray(0)
        var live = IntArray(0)
    }

    private var target: Target? = null
    private val windows = ArrayList<Window>()
    /** Window edge, and the row stride of its arrays. */
    private var side = 0
    private var scratch: Bitmap? = null
    private val from = Rect()

    fun begin(t: Target) {
        drop()
        target = t
    }

    /** Forgets all windows without writing (the layer changed under them, or the stroke is over). */
    fun drop() {
        for (w in windows) { w.active = false; w.dirty.setEmpty() }
    }

    /** Writes everything painted since the last flush into the layer. */
    fun flush() {
        for (w in windows) flush(w)
    }

    private fun flush(w: Window) {
        if (!w.active || w.dirty.isEmpty) return
        val s = scratch ?: return
        s.copyPixelsFromBuffer(IntBuffer.wrap(w.live, 0, side * side))
        from.set(w.dirty)
        from.offset(-w.rect.left, -w.rect.top)
        target?.write(w.dirty, s, from)
        w.dirty.setEmpty()
    }

    /** The window of [copy], holding all of [box] (which lies inside the document). */
    fun acquire(copy: Int, box: Rect, docW: Int, docH: Int): Window? {
        while (windows.size <= copy) windows.add(Window())
        val w = windows[copy]
        if (w.active && w.rect.contains(box)) return w
        val t = target ?: return null
        val need = max(box.width(), box.height())
        val pad = (need / 2).coerceIn(24, 96)
        if (need + 2 * pad > side) {
            flush()
            drop()
            // A little over, so a tip growing with pressure does not outgrow it at once.
            side = (need + need / 4 + 2 * pad + 31) / 32 * 32
            scratch?.recycle()
            scratch = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        }
        val s = scratch ?: return null
        flush(w)
        // Leave the room on the side the brush is moving to.
        val room = side - need
        var leadX = 0f
        var leadY = 0f
        if (w.active) {
            val dx = (box.centerX() - w.rect.centerX()).toFloat()
            val dy = (box.centerY() - w.rect.centerY()).toFloat()
            val m = max(abs(dx), abs(dy))
            if (m > 0f) { leadX = dx / m; leadY = dy / m }
        }
        w.active = false
        val l = (box.left - room * 0.5f + leadX * room * 0.4f).toInt()
        val tp = (box.top - room * 0.5f + leadY * room * 0.4f).toInt()
        w.rect.set(max(0, l), max(0, tp), min(docW, l + side), min(docH, tp + side))
        for (o in windows) if (o.active && Rect.intersects(o.rect, w.rect)) {
            flush(o)
            o.active = false
        }
        val n = side * side
        if (w.base.size != n) { w.base = IntArray(n); w.live = IntArray(n) }
        t.readBase(w.rect, s)
        s.copyPixelsToBuffer(IntBuffer.wrap(w.base))
        t.readLive(w.rect, s)
        s.copyPixelsToBuffer(IntBuffer.wrap(w.live))
        w.dirty.setEmpty()
        w.active = true
        return w
    }

    /**
     * Rows [v0] until [v1] of the pre-stroke canvas under the tip, resampled
     * into the [n] x [n] tip frame as unpremultiplied ARGB. Texels the tip does
     * not reach ([mask] about 0) are left out.
     */
    fun sample(
        w: Window, x: Float, y: Float, half: Float, angle: Float,
        n: Int, mask: FloatArray, out: IntArray, v0: Int, v1: Int
    ) {
        val rad = Math.toRadians(angle.toDouble())
        val texel = 2f * half / n
        val sx = cos(rad).toFloat() * texel
        val sy = sin(rad).toFloat() * texel
        val ox = x - w.rect.left - 0.5f
        val oy = y - w.rect.top - 0.5f
        val ww = w.rect.width()
        val wh = w.rect.height()
        val src = w.base
        val stride = side
        val h = n * 0.5f
        for (v in v0 until v1) {
            val ly = v + 0.5f - h
            val bx = ox - ly * sy
            val by = oy + ly * sx
            for (u in 0 until n) {
                val i = v * n + u
                if (mask[i] <= 0.002f) { out[i] = 0; continue }
                val lx = u + 0.5f - h
                val fx = bx + lx * sx
                val fy = by + lx * sy
                var ix = fx.toInt(); if (ix > fx) ix--
                var iy = fy.toInt(); if (iy > fy) iy--
                val p: Int
                if (ix >= 0 && iy >= 0 && ix + 1 < ww && iy + 1 < wh) {
                    val k = iy * stride + ix
                    p = bilerp(src[k], src[k + 1], src[k + stride], src[k + stride + 1],
                        ((fx - ix) * 256f).toInt(), ((fy - iy) * 256f).toInt())
                } else {
                    // The canvas edge: clamp beside it, nothing further out.
                    if (ix < -1 || iy < -1 || ix >= ww || iy >= wh) { out[i] = 0; continue }
                    val x0 = if (ix < 0) 0 else ix
                    val x1 = if (ix + 1 < ww) ix + 1 else ww - 1
                    val y0 = (if (iy < 0) 0 else iy) * stride
                    val y1 = (if (iy + 1 < wh) iy + 1 else wh - 1) * stride
                    p = bilerp(src[y0 + x0], src[y0 + x1], src[y1 + x0], src[y1 + x1],
                        ((fx - ix) * 256f).toInt(), ((fy - iy) * 256f).toInt())
                }
                out[i] = toArgb(p)
            }
        }
    }

    private var tipColour = IntArray(0)
    private var tipCover = IntArray(0)

    fun prepareTip(n: Int) {
        if (tipColour.size < n * n) { tipColour = IntArray(n * n); tipCover = IntArray(n * n) }
    }

    /** Rows of the mixer's output, made ready for [lay]. */
    fun pack(n: Int, colour: IntArray, cover: IntArray, v0: Int, v1: Int) {
        for (i in v0 * n until v1 * n) {
            tipCover[i] = cover[i] ushr 24
            tipColour[i] = toPremul(colour[i])
        }
    }

    /**
     * Lays the packed tip on [box] of the layer:
     * out = layer * (1 - cover) + paint, or with [lock] only where there is paint already.
     */
    fun lay(w: Window, box: Rect, x: Float, y: Float, half: Float, angle: Float, n: Int, lock: Boolean) {
        val rad = Math.toRadians(angle.toDouble())
        val k = n / (2f * half)
        val ca = cos(rad).toFloat() * k
        val sa = sin(rad).toFloat() * k
        val dst = w.live
        val stride = side
        val hn = n * 0.5f
        val nf = n.toFloat()
        val cols = box.width()
        val x0 = box.left + 0.5f - x
        MixPool.rows(box.height(), MixPool.LAY_ROWS) { r0, r1 ->
            for (r in r0 until r1) {
                val dy = box.top + r + 0.5f - y
                val tu0 = x0 * ca + dy * sa + hn
                val tv0 = -x0 * sa + dy * ca + hn
                // The columns of this row that fall inside the (turned) tip.
                var lo = 0f
                var hi = cols - 1f
                if (abs(ca) > 1e-5f) {
                    val a = -tu0 / ca
                    val b = (nf - tu0) / ca
                    lo = max(lo, min(a, b)); hi = min(hi, max(a, b))
                } else if (tu0 < 0f || tu0 >= nf) continue
                if (abs(sa) > 1e-5f) {
                    val a = tv0 / sa
                    val b = (tv0 - nf) / sa
                    lo = max(lo, min(a, b)); hi = min(hi, max(a, b))
                } else if (tv0 < 0f || tv0 >= nf) continue
                if (hi < lo) continue
                val c0 = ceil(lo).toInt()
                val c1 = floor(hi).toInt()
                val row = (box.top + r - w.rect.top) * stride + box.left - w.rect.left
                for (c in c0..c1) {
                    val fu = tu0 + c * ca - 0.5f
                    val fv = tv0 - c * sa - 0.5f
                    var iu = fu.toInt(); if (iu > fu) iu--
                    var iv = fv.toInt(); if (iv > fv) iv--
                    val wu = ((fu - iu) * 256f).toInt()
                    val wv = ((fv - iv) * 256f).toInt()
                    val u0 = if (iu < 0) 0 else if (iu < n) iu else n - 1
                    val u1 = if (iu + 1 < 0) 0 else if (iu + 1 < n) iu + 1 else n - 1
                    val v0 = (if (iv < 0) 0 else if (iv < n) iv else n - 1) * n
                    val v1 = (if (iv + 1 < 0) 0 else if (iv + 1 < n) iv + 1 else n - 1) * n
                    val cover = tipCover
                    val top = cover[v0 + u0] * (256 - wu) + cover[v0 + u1] * wu
                    val bot = cover[v1 + u0] * (256 - wu) + cover[v1 + u1] * wu
                    val m = (top * (256 - wv) + bot * wv + 32768) shr 16
                    val tip = tipColour
                    val s = bilerp(tip[v0 + u0], tip[v0 + u1], tip[v1 + u0], tip[v1 + u1], wu, wv)
                    if (m == 0 && s == 0) continue
                    val i = row + c
                    val d = dst[i]
                    dst[i] = if (lock) add(scale(s, d ushr 24), scale(d, 255 - (s ushr 24)))
                    else if (m == 255) s
                    else add(scale(d, 255 - m), s)
                }
            }
        }
        if (w.dirty.isEmpty) w.dirty.set(box) else w.dirty.union(box)
    }

    private companion object {
        private const val LANES = 0x00FF00FF

        /** Bilinear blend of four packed pixels, weights in 1/256. */
        fun bilerp(a: Int, b: Int, c: Int, d: Int, wx: Int, wy: Int): Int {
            if (a == b && a == c && a == d) return a
            val ix = 256 - wx
            val iy = 256 - wy
            val t0 = (((a and LANES) * ix + (b and LANES) * wx + 0x00800080) ushr 8) and LANES
            val t1 = (((a ushr 8) and LANES) * ix + ((b ushr 8) and LANES) * wx + 0x00800080 ushr 8) and LANES
            val u0 = (((c and LANES) * ix + (d and LANES) * wx + 0x00800080) ushr 8) and LANES
            val u1 = (((c ushr 8) and LANES) * ix + ((d ushr 8) and LANES) * wx + 0x00800080 ushr 8) and LANES
            val lo = ((t0 * iy + u0 * wy + 0x00800080) ushr 8) and LANES
            val hi = (t1 * iy + u1 * wy + 0x00800080) and LANES.inv()
            return lo or hi
        }

        /** [p] times [s] / 255, rounded, every channel. */
        fun scale(p: Int, s: Int): Int {
            if (s == 255) return p
            if (s == 0) return 0
            var lo = (p and LANES) * s + 0x00800080
            lo = ((lo + ((lo ushr 8) and LANES)) ushr 8) and LANES
            var hi = ((p ushr 8) and LANES) * s + 0x00800080
            hi = (hi + ((hi ushr 8) and LANES)) and LANES.inv()
            return lo or hi
        }

        /** Channel sums, stopping at 255. */
        fun add(a: Int, b: Int): Int {
            var lo = (a and LANES) + (b and LANES)
            var hi = ((a ushr 8) and LANES) + ((b ushr 8) and LANES)
            lo = (lo or (((lo ushr 8) and 0x00010001) * 255)) and LANES
            hi = (hi or (((hi ushr 8) and 0x00010001) * 255)) and LANES
            return lo or (hi shl 8)
        }

        /** Premultiplied, red lowest -> unpremultiplied ARGB. */
        fun toArgb(p: Int): Int {
            val a = p ushr 24
            if (a == 0) return 0
            var r = p and 0xFF
            var g = (p shr 8) and 0xFF
            var b = (p shr 16) and 0xFF
            if (a != 255) {
                val half = a shr 1
                r = min(255, (r * 255 + half) / a)
                g = min(255, (g * 255 + half) / a)
                b = min(255, (b * 255 + half) / a)
            }
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        /** Unpremultiplied ARGB -> premultiplied, red lowest. */
        fun toPremul(c: Int): Int {
            val a = c ushr 24
            if (a == 0) return 0
            val bgr = ((c and 0xFF) shl 16) or (c and 0xFF00) or ((c shr 16) and 0xFF)
            return (scale(bgr, a) and 0x00FFFFFF) or (a shl 24)
        }
    }
}

/**
 * Splits a big dab's rows over a few cores; a small one stays on the caller's.
 *
 * A dab takes 50-500 us and the next one follows at once, while waking a
 * sleeping thread takes 50 us or more. So the helpers keep looking for work for
 * a moment before they sleep, and the caller waits for the rows to be done, not
 * for the helpers: one that wakes late simply finds nothing left to do.
 */
internal object MixPool {
    /** From this many rows of tip texels it pays to share the mixing. */
    const val MIX_ROWS = 24
    /** Laying the tip is far lighter per pixel, so it takes a bigger dab. */
    const val LAY_ROWS = 64
    /** How long an idle helper stays awake: the gap between two dabs. */
    private const val AWAKE_NS = 300_000L

    private val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)

    private class Job(val rows: Int, val band: Int, val body: (Int, Int) -> Unit) {
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        @Volatile var error: Throwable? = null

        fun work() {
            while (true) {
                val a = next.getAndAdd(band)
                if (a >= rows) return
                val b = min(rows, a + band)
                try {
                    body(a, b)
                } catch (e: Throwable) {
                    error = e
                } finally {
                    done.addAndGet(b - a)
                }
            }
        }
    }

    @Volatile private var job: Job? = null
    private val busy = AtomicBoolean(false)

    private class Helper : Thread("yume-mix") {
        @Volatile var asleep = false

        override fun run() {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
            var last: Job? = null
            var idleFrom = System.nanoTime()
            while (true) {
                val j = job
                if (j != null && j !== last) {
                    last = j
                    j.work()
                    idleFrom = System.nanoTime()
                } else if (System.nanoTime() - idleFrom > AWAKE_NS) {
                    last = null
                    asleep = true
                    // Looked at again after saying so, or a job could slip between.
                    if (job == null) LockSupport.park(this)
                    asleep = false
                    idleFrom = System.nanoTime()
                }
            }
        }
    }

    private val helpers by lazy {
        Array(threads - 1) { Helper().apply { isDaemon = true; start() } }
    }

    /** Runs [body] over bands of 0 until [rows]; bands must not depend on each other. */
    inline fun rows(rows: Int, from: Int, crossinline body: (Int, Int) -> Unit) {
        if (rows < from) body(0, rows) else share(rows) { a, b -> body(a, b) }
    }

    fun share(rows: Int, body: (Int, Int) -> Unit) {
        // One dab at a time: another painter (a brush preview) does its own.
        if (threads < 2 || !busy.compareAndSet(false, true)) {
            body(0, rows)
            return
        }
        try {
            // Small bands from a shared counter: the fast cores take more of them.
            val j = Job(rows, max(4, rows / (threads * 3)), body)
            job = j
            for (h in helpers) if (h.asleep) LockSupport.unpark(h)
            j.work()
            var spins = 0
            while (j.done.get() < rows) if (++spins > 2000) Thread.yield()
            job = null
            j.error?.let { throw it }
        } finally {
            job = null
            busy.set(false)
        }
    }
}
