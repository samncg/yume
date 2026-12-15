package com.yume.app.engine

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws what can be touched in the 3D scene over the canvas, in screen
 * pixels: always crisp and finger-sized, whatever the zoom. While something
 * is dragged, only what belongs to it stays.
 */
internal class SceneGizmo {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    fun draw(c: Canvas, h: SceneHandles, active: Handle?, dragging: Boolean, accent: Int) {
        val dp = h.view.dp
        val held = active?.takeIf { dragging }
        val scene = h.scene
        // A drag of the object itself or of the view: no handles in the way.
        val bare = dragging && active == null
        h.sunBall?.let { b ->
            if (!bare) { stroke(c, 0x77202024, 3f * dp); c.drawCircle(b.x, b.y, b.z, line); stroke(c, 0xCCFFFFFF.toInt(), 1.3f * dp); c.drawCircle(b.x, b.y, b.z, line) }
        }
        // Lines and rings first, then the things on them.
        for (x in h.all) {
            val p = x.line ?: continue
            when (x.kind) {
                HandleKind.Ring, HandleKind.Ground -> if (!bare && (held == null || (held.kind == x.kind && held.index == x.index))) {
                    val color = if (x.kind == HandleKind.Ground) accent else AXES[x.index]
                    ring(c, x, color, dp, active != null && active.kind == x.kind && active.index == x.index)
                }
                HandleKind.Foot, HandleKind.Aim -> if (!bare) dashed(c, p[0], p[1], p[2], p[3], if (x.kind == HandleKind.Aim) tint(scene.lights[x.index].color) else 0xFFFFFFFF.toInt(), dp)
                HandleKind.Cone, HandleKind.Corner -> if (!bare) {
                    val l = scene.lights[x.index]
                    path.reset()
                    path.moveTo(p[0], p[1])
                    var i = 2
                    while (i < p.size) { path.lineTo(p[i], p[i + 1]); i += 2 }
                    if (x.kind == HandleKind.Corner) { fill.color = (l.color and 0xFFFFFF) or 0x33000000; c.drawPath(path, fill) }
                    stroke(c, 0x99202024.toInt(), 3.8f * dp); c.drawPath(path, line)
                    stroke(c, tint(l.color), 1.7f * dp); c.drawPath(path, line)
                    if (x.kind == HandleKind.Cone) h.all.firstOrNull { it.kind == HandleKind.Light && it.index == x.index && !it.edge }?.let { top ->
                        // The cone's two sides: from the light to the edge's widest points as seen from it.
                        val (a, b) = sides(top.x, top.y, p)
                        dashed(c, top.x, top.y, p[a * 2], p[a * 2 + 1], tint(l.color), dp)
                        dashed(c, top.x, top.y, p[b * 2], p[b * 2 + 1], tint(l.color), dp)
                    }
                }
                else -> {}
            }
        }
        for (x in h.all) {
            val same = held != null && held.kind == x.kind && held.index == x.index
            when (x.kind) {
                HandleKind.Part -> if (!bare && (held == null || held.kind == HandleKind.Part)) {
                    val on = h.choice.part?.ordinal == x.index
                    val r = (if (same || on) 9f else 7f) * dp
                    fill.color = 0x55000000; c.drawCircle(x.x, x.y + dp, r + 1.6f * dp, fill)
                    fill.color = if (same || on) accent else 0xF2FFFFFF.toInt(); c.drawCircle(x.x, x.y, r, fill)
                    stroke(c, if (same || on) 0xFFFFFFFF.toInt() else accent, 2.2f * dp); c.drawCircle(x.x, x.y, r, line)
                }
                HandleKind.Stretch -> if (!bare && (held == null || same)) {
                    val r = 7.5f * dp
                    fill.color = 0x55000000; c.drawRoundRect(x.x - r - dp, x.y - r, x.x + r + dp, x.y + r + 2 * dp, 3 * dp, 3 * dp, fill)
                    fill.color = AXES[x.index]; c.drawRoundRect(x.x - r, x.y - r, x.x + r, x.y + r, 2.5f * dp, 2.5f * dp, fill)
                    stroke(c, 0xFFFFFFFF.toInt(), 1.8f * dp); c.drawRoundRect(x.x - r, x.y - r, x.x + r, x.y + r, 2.5f * dp, 2.5f * dp, line)
                }
                HandleKind.Lift, HandleKind.Size, HandleKind.Copy, HandleKind.Delete, HandleKind.OnOff ->
                    if (!bare && (held == null || same)) button(c, x, dp, active?.let { it.kind == x.kind && it.index == x.index } == true, accent, scene)
                HandleKind.Foot -> if (!bare) {
                    stroke(c, 0xBB202024.toInt(), 4.4f * dp); c.drawOval(x.x - 15 * dp, x.y - 7 * dp, x.x + 15 * dp, x.y + 7 * dp, line)
                    stroke(c, 0xFFFFFFFF.toInt(), 2f * dp); c.drawOval(x.x - 15 * dp, x.y - 7 * dp, x.x + 15 * dp, x.y + 7 * dp, line)
                    dot(c, x.x, x.y, 3.5f * dp, 0xFFFFFFFF.toInt(), dp)
                }
                HandleKind.Aim -> if (!bare) {
                    val q = tint(scene.lights[x.index].color)
                    for (k in 0..1) {
                        stroke(c, if (k == 0) 0x88000000.toInt() else q, (if (k == 0) 4.5f else 2.2f) * dp)
                        c.drawCircle(x.x, x.y, 11 * dp, line)
                        for (t in 0 until 4) { val a = t * Math.PI / 2; val u = cos(a).toFloat(); val v = sin(a).toFloat(); c.drawLine(x.x + u * 7 * dp, x.y + v * 7 * dp, x.x + u * 16 * dp, x.y + v * 16 * dp, line) }
                    }
                }
                HandleKind.Cone, HandleKind.Corner -> if (!bare) dot(c, x.x, x.y, 7f * dp, 0xFFFFFFFF.toInt(), dp)
                HandleKind.Light -> if (!bare || h.choice.light == x.index) lamp(c, x, scene.lights[x.index], h.choice.light == x.index, accent, dp)
                else -> {}
            }
        }
    }

    private fun stroke(c: Canvas, color: Int, w: Float) { line.color = color; line.strokeWidth = w; line.pathEffect = null }

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int, dp: Float) {
        fill.color = 0x66000000; c.drawCircle(x, y + dp * 0.5f, r + 1.7f * dp, fill)
        fill.color = color; c.drawCircle(x, y, r, fill)
    }

    private fun dashed(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, color: Int, dp: Float) {
        stroke(c, 0x99202024.toInt(), 3.4f * dp); c.drawLine(x0, y0, x1, y1, line)
        line.color = color; line.strokeWidth = 1.5f * dp
        line.pathEffect = DashPathEffect(floatArrayOf(7f * dp, 5f * dp), 0f)
        c.drawLine(x0, y0, x1, y1, line)
        line.pathEffect = null
    }

    private fun ring(c: Canvas, h: Handle, color: Int, dp: Float, on: Boolean) {
        val p = h.line!!
        for (pass in 0..2) {
            // The far side faint, a dark edge under the near side, then the near side.
            path.reset()
            var pen = false
            for (i in 0 until SceneHandles.PIECES) {
                val near = h.near!![i]
                if (near == (pass == 0)) { pen = false; continue }
                if (!pen) path.moveTo(p[i * 2], p[i * 2 + 1])
                path.lineTo(p[i * 2 + 2], p[i * 2 + 3])
                pen = true
            }
            when (pass) {
                0 -> stroke(c, (color and 0xFFFFFF) or 0x40000000, 1.5f * dp)
                1 -> stroke(c, 0x44000000, (if (on) 6.5f else 5f) * dp)
                else -> stroke(c, if (on) 0xFFFFFFFF.toInt() else color, (if (on) 4.5f else 3.2f) * dp)
            }
            c.drawPath(path, line)
        }
    }

    /** The two points of outline [p] furthest to either side as seen from (x, y). */
    private fun sides(x: Float, y: Float, p: FloatArray): Pair<Int, Int> {
        var mx = 0f; var my = 0f
        for (i in 0 until SceneHandles.PIECES) { mx += p[i * 2]; my += p[i * 2 + 1] }
        val mid = atan2(my / SceneHandles.PIECES - y, mx / SceneHandles.PIECES - x)
        var a = 0; var b = 0; var lo = 9f; var hi = -9f
        for (i in 0 until SceneHandles.PIECES) {
            var d = atan2(p[i * 2 + 1] - y, p[i * 2] - x) - mid
            if (d > Math.PI) d -= (2 * Math.PI).toFloat()
            if (d < -Math.PI) d += (2 * Math.PI).toFloat()
            if (d < lo) { lo = d; a = i }
            if (d > hi) { hi = d; b = i }
        }
        return a to b
    }

    private fun button(c: Canvas, h: Handle, dp: Float, on: Boolean, accent: Int, scene: Scene3D) {
        val x = h.x; val y = h.y
        fill.color = 0x40000000; c.drawCircle(x, y + 1.5f * dp, 19.5f * dp, fill)
        fill.color = if (on) accent else 0xF02A2A30.toInt(); c.drawCircle(x, y, 18.5f * dp, fill)
        stroke(c, if (h.kind == HandleKind.Delete) 0xFFFF7B7F.toInt() else 0xFFFFFFFF.toInt(), 2f * dp)
        fun l(x0: Float, y0: Float, x1: Float, y1: Float) = c.drawLine(x + x0 * dp, y + y0 * dp, x + x1 * dp, y + y1 * dp, line)
        when (h.kind) {
            HandleKind.Lift -> {
                l(0f, -8f, 0f, 8f); l(0f, -8f, -4f, -4f); l(0f, -8f, 4f, -4f); l(0f, 8f, -4f, 4f); l(0f, 8f, 4f, 4f)
            }
            HandleKind.Size -> {
                l(-6.5f, 6.5f, 6.5f, -6.5f); l(6.5f, -6.5f, 1f, -6.5f); l(6.5f, -6.5f, 6.5f, -1f); l(-6.5f, 6.5f, -1f, 6.5f); l(-6.5f, 6.5f, -6.5f, 1f)
            }
            HandleKind.Copy -> {
                c.drawRoundRect(x - 7.5f * dp, y - 3f * dp, x + 3f * dp, y + 7.5f * dp, 2.5f * dp, 2.5f * dp, line)
                path.reset(); path.moveTo(x - 3f * dp, y - 7f * dp); path.lineTo(x + 5f * dp, y - 7f * dp); path.quadTo(x + 7.5f * dp, y - 7f * dp, x + 7.5f * dp, y - 4.5f * dp); path.lineTo(x + 7.5f * dp, y + 3f * dp)
                c.drawPath(path, line)
            }
            HandleKind.Delete -> {
                l(-7f, -5f, 7f, -5f); l(-2.5f, -8f, 2.5f, -8f)
                path.reset(); path.moveTo(x - 5f * dp, y - 5f * dp); path.lineTo(x - 4f * dp, y + 7.5f * dp); path.lineTo(x + 4f * dp, y + 7.5f * dp); path.lineTo(x + 5f * dp, y - 5f * dp)
                c.drawPath(path, line)
                l(-1.5f, -1.5f, -1.2f, 4f); l(1.5f, -1.5f, 1.2f, 4f)
            }
            else -> {
                // On and off.
                if (scene.lights.getOrNull(h.index)?.on == false) line.color = 0x99FFFFFF.toInt()
                c.drawArc(x - 7f * dp, y - 6f * dp, x + 7f * dp, y + 8f * dp, -50f, 280f, false, line)
                l(0f, -8f, 0f, 0f)
            }
        }
    }

    private fun lamp(c: Canvas, h: Handle, l: Light3D, chosen: Boolean, accent: Int, dp: Float) {
        val x = h.x; val y = h.y
        val r = (if (chosen) 17f else 14f) * dp
        val a = if (h.behind && !chosen) 0.55f else 1f
        val color = if (l.on) tint(l.color) else 0xFF77777E.toInt()
        fun fade(v: Int) = (v and 0xFFFFFF) or (((v ushr 24) * a).toInt() shl 24)
        if (h.edge) h.line?.let { d ->
            // Out of sight: an arrow points to where it is.
            fill.color = color
            path.reset()
            val px = -d[1]; val py = d[0]
            path.moveTo(x + d[0] * 25 * dp, y + d[1] * 25 * dp)
            path.lineTo(x + d[0] * 17 * dp + px * 6 * dp, y + d[1] * 17 * dp + py * 6 * dp)
            path.lineTo(x + d[0] * 17 * dp - px * 6 * dp, y + d[1] * 17 * dp - py * 6 * dp)
            path.close()
            c.drawPath(path, fill)
        }
        if (chosen) { fill.color = 0x55000000; c.drawCircle(x, y, r + 4.5f * dp, fill); fill.color = accent; c.drawCircle(x, y, r + 3f * dp, fill) }
        fill.color = fade(0x66000000); c.drawCircle(x, y + dp, r + 1.5f * dp, fill)
        fill.color = fade(color); c.drawCircle(x, y, r, fill)
        stroke(c, fade(0xFF1E1E22.toInt()), 1.8f * dp)
        when (l.type) {
            LightType.Point -> {
                c.drawCircle(x, y - 1.5f * dp, 4.5f * dp, line)
                c.drawLine(x - 2f * dp, y + 6f * dp, x + 2f * dp, y + 6f * dp, line)
            }
            LightType.Sun -> {
                c.drawCircle(x, y, 3.6f * dp, line)
                for (k in 0 until 8) { val q = k * Math.PI / 4; val u = cos(q).toFloat(); val v = sin(q).toFloat(); c.drawLine(x + u * 6.3f * dp, y + v * 6.3f * dp, x + u * 8.6f * dp, y + v * 8.6f * dp, line) }
            }
            LightType.Spot -> {
                path.reset(); path.moveTo(x, y - 6.5f * dp); path.lineTo(x - 6f * dp, y + 4f * dp); path.lineTo(x + 6f * dp, y + 4f * dp); path.close()
                c.drawPath(path, line)
                c.drawArc(x - 6f * dp, y + 1f * dp, x + 6f * dp, y + 7.5f * dp, 0f, 180f, false, line)
            }
            LightType.Area -> {
                c.drawRoundRect(x - 6.5f * dp, y - 6f * dp, x + 6.5f * dp, y + 1f * dp, dp, dp, line)
                for (k in -1..1) c.drawLine(x + k * 4.5f * dp, y + 3.5f * dp, x + k * 5.5f * dp, y + 7f * dp, line)
            }
        }
        if (!l.on) c.drawLine(x - 9f * dp, y - 9f * dp, x + 9f * dp, y + 9f * dp, line)
    }

    companion object {
        /** Width, height, depth: red, green, blue, as in other 3D programs. */
        val AXES = intArrayOf(0xFFE5484D.toInt(), 0xFF3FA65B.toInt(), 0xFF3E7BFA.toInt())

        /** A light's colour, light enough to be seen as a mark. */
        private fun tint(c: Int): Int {
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            fun up(v: Int) = 255 - (255 - v) * 3 / 4
            return (255 shl 24) or (up(r) shl 16) or (up(g) shl 8) or up(b)
        }
    }
}
