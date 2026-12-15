package com.yume.app.debug

import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Region
import com.yume.app.YumeApp
import com.yume.app.engine.BrushCategory
import com.yume.app.engine.BrushLibrary
import com.yume.app.engine.DrawingEngine
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.History
import com.yume.app.engine.InputEvent
import com.yume.app.engine.Layer
import com.yume.app.engine.LayerBlend
import com.yume.app.engine.TileStoreConfig
import com.yume.app.engine.Tool
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Debug only: repaints a planned study stroke by stroke through Yume's own
 * brush engine, the way a pen would, on named layers. The result is saved as
 * an artwork in the gallery and as PNGs in files/ for review.
 */
internal object IconPainting {
    const val SIZE = 2048

    private fun p(x: Float, y: Float) = PointF(x, y)
    private val PAPER = 0xFFEEE9E6.toInt()

    // -------------------------------------------------------------- painter
    data class Pt(val x: Float, val y: Float, val p: Float)

    private class Painter(val s: DrawingSession, val e: DrawingEngine, seed: Long) {
        val rnd = java.util.Random(seed)
        var strokes = 0
        fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

        fun layer(name: String, blend: LayerBlend = LayerBlend.Normal, opacity: Float = 1f, clipping: Boolean = false): Layer {
            val l = e.newLayer(name)
            l.blend = blend
            l.opacity = opacity
            l.clipping = clipping
            e.selectLayer(l.id)
            e.compositeAll()
            return l
        }

        fun brush(id: String, size: Float, opacity: Float, color: Int) {
            val preset = s.presets.first { it.id == id }
            s.category = preset.category
            s.tool = when (preset.category) {
                BrushCategory.Eraser -> Tool.Eraser
                BrushCategory.Smudge -> Tool.Smudge
                else -> Tool.Brush
            }
            s.activePresetId = id
            s.setBrushSize(size)
            s.setBrushOpacity(opacity)
            s.runCommands()
            s.color = color
        }

        /** Painting stays inside [path] (masking fluid), or anywhere for null. */
        fun mask(path: Path?) {
            if (path == null) { e.setSelection(null); return }
            val rg = Region()
            rg.setPath(path, Region(0, 0, SIZE, SIZE))
            e.setSelection(rg)
        }

        fun stroke(pts: List<Pt>, tilt: Float = 0f) {
            if (pts.size < 2) return
            val f = pts.first()
            s.pushInput(InputEvent.Down(0, f.x, f.y, f.p.coerceIn(0.02f, 1f), tilt, true, false))
            s.runInput()
            for (i in 1 until pts.size) {
                val q = pts[i]
                s.pushInput(InputEvent.Move(0, floatArrayOf(q.x), floatArrayOf(q.y), floatArrayOf(q.p.coerceIn(0.02f, 1f)), tilt))
                s.runInput()
            }
            s.pushInput(InputEvent.Up(0))
            s.runInput()
            s.runCommands()
            strokes++
        }

        /**
         * A stroke through [ctrl] (Catmull-Rom), with the pen pressing
         * [pressure] in the middle and lifting over [taperIn] / [taperOut] of
         * its length.
         */
        fun line(
            ctrl: List<PointF>, pressure: Float = 1f, taperIn: Float = 0.15f, taperOut: Float = 0.3f,
            minP: Float = 0.08f, tilt: Float = 0f, wobble: Float = 0f
        ) {
            val path = spline(ctrl)
            val n = path.size
            val out = ArrayList<Pt>(n)
            for (i in 0 until n) {
                val t = if (n == 1) 0f else i / (n - 1f)
                val a = if (taperIn > 0f) smooth(min(1f, t / taperIn)) else 1f
                val b = if (taperOut > 0f) smooth(min(1f, (1f - t) / taperOut)) else 1f
                val pr = minP + (pressure - minP) * min(a, b)
                val q = path[i]
                val w = if (wobble > 0f) (sin(t * 9.0 + i * 0.03).toFloat() * wobble) else 0f
                out.add(Pt(q.x + w, q.y - w * 0.5f, pr))
            }
            stroke(out, tilt)
        }

        /** Back-and-forth wash over a rectangle region, at [angle] degrees, [gap] apart. */
        fun wash(x0: Float, y0: Float, x1: Float, y1: Float, gap: Float, angle: Float, pressure: Float = 0.8f) {
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            val half = hypot(x1 - x0, y1 - y0) / 2
            val rad = angle * PI.toFloat() / 180f
            val dx = cos(rad); val dy = sin(rad)
            val nx = -dy; val ny = dx
            var o = -half
            var flip = false
            while (o <= half) {
                val ax = cx + nx * o - dx * half; val ay = cy + ny * o - dy * half
                val bx = cx + nx * o + dx * half; val by = cy + ny * o + dy * half
                val clipped = clipSeg(ax, ay, bx, by, x0, y0, x1, y1)
                if (clipped != null) {
                    val (sx, sy, ex, ey) = clipped
                    val pts = if (flip) listOf(p(ex, ey), p(sx, sy)) else listOf(p(sx, sy), p(ex, ey))
                    line(pts, pressure, 0.05f, 0.05f, minP = pressure * 0.6f)
                    flip = !flip
                }
                o += gap
            }
        }

        /** A soft round patch: a few circling strokes, like dabbing a wet brush. */
        fun dab(cx: Float, cy: Float, radius: Float, turns: Int = 2, pressure: Float = 0.7f) {
            val ctrl = ArrayList<PointF>()
            val steps = 10 * turns
            for (i in 0..steps) {
                val a = i / 10f * 2f * PI.toFloat()
                val rr = radius * (0.25f + 0.75f * (i.toFloat() / steps))
                ctrl.add(p(cx + cos(a) * rr, cy + sin(a) * rr))
            }
            line(ctrl, pressure, 0.1f, 0.1f, minP = pressure * 0.5f)
        }
    }

    private fun smooth(t: Float) = t * t * (3 - 2 * t)

    private data class Seg(val sx: Float, val sy: Float, val ex: Float, val ey: Float)

    /** Liang-Barsky: the part of a segment inside a rectangle. */
    private fun clipSeg(ax: Float, ay: Float, bx: Float, by: Float, x0: Float, y0: Float, x1: Float, y1: Float): Seg? {
        var t0 = 0f; var t1 = 1f
        val dx = bx - ax; val dy = by - ay
        val ps = floatArrayOf(-dx, dx, -dy, dy)
        val qs = floatArrayOf(ax - x0, x1 - ax, ay - y0, y1 - ay)
        for (i in 0 until 4) {
            if (ps[i] == 0f) { if (qs[i] < 0f) return null; continue }
            val t = qs[i] / ps[i]
            if (ps[i] < 0f) { if (t > t1) return null; if (t > t0) t0 = t } else { if (t < t0) return null; if (t < t1) t1 = t }
        }
        return Seg(ax + t0 * dx, ay + t0 * dy, ax + t1 * dx, ay + t1 * dy)
    }

    private fun spline(ctrl: List<PointF>, step: Float = 3f): List<PointF> {
        if (ctrl.size < 2) return ctrl
        val out = ArrayList<PointF>()
        for (i in 0 until ctrl.size - 1) {
            val p0 = ctrl[max(0, i - 1)]; val p1 = ctrl[i]; val p2 = ctrl[i + 1]; val p3 = ctrl[min(ctrl.size - 1, i + 2)]
            val n = max(2, (hypot(p2.x - p1.x, p2.y - p1.y) / step).toInt())
            for (k in 0 until n) {
                val t = k / n.toFloat(); val t2 = t * t; val t3 = t2 * t
                out.add(p(
                    0.5f * (2 * p1.x + (-p0.x + p2.x) * t + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3),
                    0.5f * (2 * p1.y + (-p0.y + p2.y) * t + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3)
                ))
            }
        }
        out.add(ctrl.last())
        return out
    }

    // ------------------------------------------------------------ replay

    /**
     * Repaints a planned study (files/strokes.txt, from a reference the user
     * painted) with a flat watercolour brush: one layer per brush size, big
     * washes first, then smaller and smaller strokes, each following the form.
     * Lines: "L<TAB>name<TAB>opacity" starts a layer; "S<TAB>size<TAB>RRGGBB<TAB>x,y x,y …"
     * is a stroke.
     */
    fun replay(app: YumeApp): String {
        val src = File(app.filesDir, "strokes.txt")
        if (!src.exists()) return "iconreplay: no files/strokes.txt\n"
        val oldS = TileStoreConfig.useSparseLayers
        TileStoreConfig.useSparseLayers = true
        val t0 = System.currentTimeMillis()
        try {
            val title = src.useLines { ls -> ls.firstOrNull { it.startsWith("T\t") } }?.substring(2) ?: "Flat watercolour study"
            val ps = app.projectStore
            val project = ps.createProject(title, SIZE, SIZE, PAPER)
            val engine = DrawingEngine(SIZE, SIZE)
            engine.backgroundColor = PAPER
            val session = DrawingSession(project.id, title, engine, History())
            session.view.setViewport(SIZE, SIZE)
            session.view.pan(SIZE / 2f, SIZE / 2f)
            val base = BrushLibrary.defaults.first { it.id == "wc-wet-edge" }
            val flat = base.copy(
                id = "flat-watercolour", name = "Flat Watercolour", builtIn = false,
                shapeId = "yume-flat", rotationMode = 1, rotation = 90f,
                hardness = 0.75f, flow = 0.55f, spacing = 0.02f, smoothing = 0.2f,
                grain = 0.25f, grainId = "yume-paper", pressureSize = 0.35f, pressureOpacity = 0.25f,
                wetEdges = 0.45f, wetMix = 0.12f
            )
            session.presets = BrushLibrary.defaults + flat
            session.assist = 0f
            session.quickShapeEnabled = false
            session.runCommands()
            engine.layers.firstOrNull()?.name = "Paper"
            val pa = Painter(session, engine, 3L)
            var layers = 0
            src.forEachLine { line ->
                val f = line.split('\t')
                when (f[0]) {
                    "T" -> Unit
                    "L" -> { pa.layer(f[1], LayerBlend.Normal, f[2].toFloat()); layers++ }
                    "S" -> {
                        val size = f[1].toFloat()
                        val color = (0xFF000000L or f[2].toLong(16)).toInt()
                        val pts = f[3].split(' ').map { q -> val (x, y) = q.split(','); p(x.toFloat(), y.toFloat()) }
                        pa.brush("flat-watercolour", size, 0.9f, color)
                        if (pts.size == 1) {
                            // A dab: a short touch along the brush's own width.
                            val q = pts[0]
                            pa.line(listOf(p(q.x - size * 0.15f, q.y + size * 0.05f), q, p(q.x + size * 0.15f, q.y - size * 0.05f)), 0.85f, 0.2f, 0.3f, minP = 0.5f)
                        } else {
                            pa.line(pts, 0.9f, 0.08f, 0.2f, minP = 0.55f)
                        }
                    }
                }
            }
            engine.compositeAll()
            ps.saveProject(project.id, session.snapshotNow())
            val out = engine.flatten()
            File(app.filesDir, "icon-study.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val small = Bitmap.createScaledBitmap(out, 512, 512, true)
            File(app.filesDir, "icon-study-512.png").outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
            small.recycle(); out.recycle()
            val secs = (System.currentTimeMillis() - t0) / 1000
            return "iconreplay: ${pa.strokes} strokes on $layers layers in ${secs}s, project ${project.id}\n"
        } finally {
            TileStoreConfig.useSparseLayers = oldS
        }
    }
}
