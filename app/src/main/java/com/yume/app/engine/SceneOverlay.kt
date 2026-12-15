package com.yume.app.engine

import android.graphics.Bitmap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The 3D scene's picture over the canvas. While something moves it is drawn
 * at once, smaller and simpler, as large as keeps up with the finger; when
 * things settle, the full picture is made in the background and takes its
 * place. Used by the render thread.
 */
internal class SceneOverlay(private val wake: () -> Unit) {
    /** What a picture shows: it is made again only when one of these changes. */
    private data class Key(val scene: Scene3D, val w: Int, val h: Int, val selected: Int, val accent: Int)

    private class Picture(val key: Key, val bitmap: Bitmap)

    private var quick: Picture? = null
    private val quickBuffers = Scene3DRenderer.Buffers()
    /** Which of [SIZES] a drag is drawn at, and for how many frames it could have been larger, or was late. */
    private var size = 3
    private var spareTime = 0
    private var late = 0
    private val long: Int get() = SIZES[size]

    @Volatile private var fine: Picture? = null
    @Volatile private var wanted: Key? = null
    private val queued = AtomicBoolean(false)
    /** The picture before the last: its memory is used for the next one. */
    private var spare: Bitmap? = null
    private val fineBuffers = Scene3DRenderer.Buffers()

    /** How long the last quick picture took (ms), and its longer side. */
    var quickMs = 0f
        private set
    val quickSize: Int get() = long

    /**
     * The picture of [scene] for a canvas of [w] x [h]. [moving]: a drag is
     * under way. [wait]: the full picture, however long it takes.
     */
    fun picture(scene: Scene3D, w: Int, h: Int, selected: Int, accent: Int, moving: Boolean, wait: Boolean = false): Bitmap? {
        val side = maxOf(w, h).coerceAtLeast(1)
        fun fit(most: Int) = minOf(side, most).let { t -> (w.toLong() * t / side).toInt().coerceAtLeast(1) to (h.toLong() * t / side).toInt().coerceAtLeast(1) }
        val (fw, fh) = fit(FINE_PX)
        val full = Key(scene, fw, fh, selected, accent)
        fine?.let { if (it.key == full) { wanted = full; return it.bitmap } }
        if (wait) {
            wanted = full
            make(full)
            return fine?.bitmap
        }
        wanted = if (moving) null else full
        if (!moving && queued.compareAndSet(false, true)) WORKER.execute { settle() }
        quick?.let { q -> if (q.key.copy(w = 0, h = 0) == full.copy(w = 0, h = 0)) return q.bitmap }
        val (qw, qh) = fit(long)
        val key = Key(scene, qw, qh, selected, accent)
        val t = System.nanoTime()
        val bmp = runCatching { Scene3DRenderer.render(scene, qw, qh, selected, accent, fine = false, reuse = quick?.bitmap, buffers = quickBuffers) }
            .getOrNull() ?: return quick?.bitmap
        quick = Picture(key, bmp)
        quickMs = (System.nanoTime() - t) / 1e6f
        // As large as keeps up with the finger, with time left to put it on the screen within a frame at 60 Hz.
        // (It changes seldom: each size needs memory of its own.)
        if (moving) {
            // (The smallest is soft to look at: only when it would stutter.)
            late = if (quickMs > (if (size > 1) 14.5f else 19f)) late + 1 else 0
            spareTime = if (quickMs < 9.5f) spareTime + 1 else 0
            if (late >= 3 && size > 0) { size--; late = 0 }
            if (spareTime >= 12 && size < SIZES.size - 1) { size++; spareTime = 0 }
        }
        return bmp
    }

    /** Makes the full picture once the scene has stopped changing (a slider or a view button changes it many times a second). */
    private fun settle() {
        while (true) {
            val k = wanted
            Thread.sleep(SETTLE_MS)
            if (wanted != k) continue
            queued.set(false)
            if (k != null && fine?.key != k) { make(k); wake() }
            return
        }
    }

    @Synchronized
    private fun make(key: Key) {
        val old = fine
        val bmp = runCatching { Scene3DRenderer.render(key.scene, key.w, key.h, key.selected, key.accent, fine = true, reuse = spare, buffers = fineBuffers) }.getOrNull() ?: return
        fine = Picture(key, bmp)
        spare = old?.bitmap
    }

    companion object {
        private const val FINE_PX = 1900
        private val SIZES = intArrayOf(480, 580, 700, 850, 1000, 1200)
        private const val SETTLE_MS = 70L
        private val WORKER by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "yume-3d-full").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } } }
    }
}
