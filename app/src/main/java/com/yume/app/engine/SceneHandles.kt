package com.yume.app.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The scene as it is on the screen: its camera, and how the canvas is
 * zoomed, turned and placed there. [m] maps canvas to screen points:
 * x' = m0 x + m2 y + m4, y' = m1 x + m3 y + m5.
 */
internal class SceneView(
    scene: Scene3D, docW: Int, docH: Int, private val m: FloatArray,
    /** Screen pixels per dp: handles are sized for fingers. */
    val dp: Float,
    /** The part of the screen that shows the canvas. */
    val left: Float, val top: Float, val right: Float, val bottom: Float
) {
    val cam = SceneCam(scene, docW, docH)
    val zoom = sqrt(abs(m[0] * m[3] - m[1] * m[2])).coerceAtLeast(1e-6f)

    /** Where a world point is on the screen (z: how far ahead of the camera), or null behind it. */
    fun screen(p: V3): V3? {
        val q = cam.project(p) ?: return null
        return V3(m[0] * q.x + m[2] * q.y + m[4], m[1] * q.x + m[3] * q.y + m[5], q.z)
    }

    /** The way a screen point looks into the scene; one unit ahead. */
    fun ray(sx: Float, sy: Float): V3 {
        val d = turnBack(sx - m[4], sy - m[5])
        return cam.ray(d[0], d[1])
    }

    /** A step on the screen as a step on the canvas. */
    private fun turnBack(x: Float, y: Float): FloatArray {
        val det = m[0] * m[3] - m[1] * m[2]
        return floatArrayOf((m[3] * x - m[2] * y) / det, (m[0] * y - m[1] * x) / det)
    }

    /** Screen pixels per metre at a world point. */
    fun scaleAt(p: V3): Float = cam.focal / max(0.05f, (p - cam.eye).dot(cam.ahead)) * zoom

    /** A step on the screen as seen from the camera: to its right and up (screen pixels). */
    fun seen(dx: Float, dy: Float): V3 {
        val d = turnBack(dx, dy)
        return V3(d[0] * zoom, -d[1] * zoom, 0f)
    }

    /** The screen step for a step to the camera's right and up (screen pixels). */
    fun shown(right: Float, up: Float): V3 {
        val x = right / zoom; val y = -up / zoom
        return V3(m[0] * x + m[2] * y, m[1] * x + m[3] * y, 0f)
    }

    /** The world point seen at a screen point, [z] ahead of the camera. */
    fun at(sx: Float, sy: Float, z: Float): V3 = cam.eye + ray(sx, sy) * z

    /** Where the screen point meets the level plane at height [y], or null. */
    fun ground(sx: Float, sy: Float, y: Float): V3? {
        val d = ray(sx, sy)
        if (abs(d.y) < 1e-5f) return null
        val t = (y - cam.ey) / d.y
        return if (t <= 0f) null else cam.eye + d * t
    }
}

/** What is chosen in the scene: an object (and a part of a figure), or a light. */
internal data class SceneChoice(val obj: Int = -1, val light: Int = -1, val part: Grab? = null)

internal enum class HandleKind {
    /** A dot on a figure, to take hold of that part. */
    Part,
    /** A ring that turns: an object or a joint about its own axis 0 x, 1 y, 2 z. */
    Ring,
    /** The ring round a figure's feet: turns it on the spot. */
    Ground,
    /** Pulls a side of a shape: 0 width, 1 height, 2 depth. */
    Stretch,
    Lift, Size, Copy, Delete,
    /** A light: the thing itself, the point on the ground below it, and what it aims at. */
    Light, Foot, Aim,
    /** The edge of a spot's cone; the corner of an area light's panel. */
    Cone, Corner,
    OnOff
}

/** Something on the screen to touch. */
internal class Handle(
    val kind: HandleKind, val index: Int, val x: Float, val y: Float,
    /** Its place in the scene. */
    val world: V3,
    /** Rings and outlines: points on the screen, x and y in turn. */
    val line: FloatArray? = null,
    /** For each piece of [line], whether it is on the near side. */
    val near: BooleanArray? = null,
    val axis: V3 = V3(0f, 1f, 0f),
    /** A light beyond the edge of the screen: shown at the edge, pointing out. */
    val edge: Boolean = false,
    /** Behind the figure (a sun). */
    val behind: Boolean = false
)

/**
 * Everything that can be touched for the current choice, in screen pixels,
 * and what a touch takes hold of.
 */
internal class SceneHandles(val scene: Scene3D, val choice: SceneChoice, val view: SceneView) {
    private val dp = view.dp
    val all: List<Handle>

    /** The middle and radius of the sphere a chosen sun rolls on, on the screen. */
    var sunBall: V3? = null
        private set

    init {
        val list = ArrayList<Handle>()
        // The lights first: what belongs to the chosen object lies over them.
        for (i in scene.lights.indices) light(list, i)
        scene.objects.getOrNull(choice.obj)?.let { if (it.shape == Shape3D.Figure) figure(list, it) else shape(list, it) }
        all = list
    }

    // -------------------------------------------------------------- objects

    private fun figure(list: ArrayList<Handle>, o: Object3D) {
        val m = SceneSolid.matrix(o)
        val k = o.sy / FigureRig.HEIGHT
        val joints = FigureRig.joints(o.pose, o.body)
        val base = V3(o.x, o.y, o.z)
        val up = m.dir(V3(0f, 1f, 0f)).unit()
        val part = choice.part
        if (part == null) {
            ring(list, HandleKind.Ground, 1, base, up, max(0.46f * k, 52f * dp / view.scaleAt(base)))
        } else {
            val j = m.times(joints[part.rings.ordinal])
            val c = j.origin
            val r = RING * dp / view.scaleAt(c)
            for (a in 0..2) ring(list, HandleKind.Ring, a, c, axis(j, a), r)
        }
        for (g in Grab.entries) {
            val p = m.point(g.at(joints))
            val s = view.screen(p) ?: continue
            list.add(Handle(HandleKind.Part, g.ordinal, s.x, s.y, p))
        }
        buttons(list, o)
    }

    private fun shape(list: ArrayList<Handle>, o: Object3D) {
        val m = SceneSolid.matrix(o)
        val c = m.point(V3(0f, 0.5f, 0f))
        val r = max(0.5f * sqrt(o.sx * o.sx + o.sy * o.sy + o.sz * o.sz) * 1.04f, 52f * dp / view.scaleAt(c))
        for (a in 0..2) ring(list, HandleKind.Ring, a, c, axis(m, a), r)
        val faces = arrayOf(V3(0.5f, 0.5f, 0f), V3(0f, 1f, 0f), V3(0f, 0.5f, 0.5f))
        for (a in 0..2) {
            // On whichever side faces the camera.
            var p = m.point(faces[a])
            var ax = axis(m, a)
            if (a != 1 && ax.dot(view.cam.eye - c) < 0f) { p = c + (c - p); ax = -ax }
            val s = view.screen(p) ?: continue
            val q = view.screen(p + ax * 0.1f) ?: continue
            val l = hypot(q.x - s.x, q.y - s.y)
            // Pointing straight at the viewer, there is nothing to pull along.
            if (l < 0.1f * view.scaleAt(p) * 0.2f) continue
            list.add(Handle(HandleKind.Stretch, a, s.x + (q.x - s.x) / l * 16f * dp, s.y + (q.y - s.y) / l * 16f * dp, p, axis = ax))
        }
        buttons(list, o)
    }

    /** Lift, size, copy and delete: a row above the object. */
    private fun buttons(list: ArrayList<Handle>, o: Object3D) {
        val p = SceneSolid.of(o).pos
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE
        val step = if (p.size > 3000) 21 else 3
        var i = 0
        while (i < p.size) {
            view.screen(V3(p[i], p[i + 1], p[i + 2]))?.let { x0 = min(x0, it.x); x1 = max(x1, it.x); y0 = min(y0, it.y) }
            i += step
        }
        if (x0 > x1) return
        val gap = 46f * dp
        val half = gap * 1.5f + 20f * dp
        val x = ((x0 + x1) / 2).coerceIn(view.left + half, max(view.left + half, view.right - half))
        val y = (y0 - (if (o.shape == Shape3D.Figure) 38f else 64f) * dp).coerceIn(view.top + 30f * dp, max(view.top + 30f * dp, view.bottom - 120f * dp))
        val base = V3(o.x, o.y, o.z)
        for ((k, kind) in OBJECT_BUTTONS.withIndex()) list.add(Handle(kind, 0, x + (k - 1.5f) * gap, y, base))
    }

    private fun axis(m: M4, a: Int) = V3(m.m[a * 4], m.m[a * 4 + 1], m.m[a * 4 + 2]).unit()

    private fun ring(list: ArrayList<Handle>, kind: HandleKind, index: Int, c: V3, axis: V3, r: Float) {
        val s = view.screen(c) ?: return
        val u = axis.across()
        val v = axis.cross(u)
        val line = FloatArray((PIECES + 1) * 2)
        val near = BooleanArray(PIECES + 1)
        val eye = (view.cam.eye - c).unit()
        for (i in 0..PIECES) {
            val a = i * 2.0 * Math.PI / PIECES
            val d = u * kotlin.math.cos(a).toFloat() + v * kotlin.math.sin(a).toFloat()
            val q = view.screen(c + d * r) ?: return
            line[i * 2] = q.x; line[i * 2 + 1] = q.y
            near[i] = d.dot(eye) > -0.06f || kind == HandleKind.Ground
        }
        list.add(Handle(kind, index, s.x, s.y, c, line, near, axis))
    }

    // --------------------------------------------------------------- lights

    private fun light(list: ArrayList<Handle>, i: Int) {
        val l = scene.lights[i]
        val chosen = i == choice.light
        val at = V3(l.x, l.y, l.z)
        val aim = V3(l.tx, l.ty, l.tz)
        val icon: Handle
        if (l.type == LightType.Sun) {
            // Where the sun is does not matter, only which way it shines: it
            // sits on a ball round what it lights, and rolls over it.
            val c = view.screen(aim) ?: return
            val r = sunReach(view)
            val d = (at - aim).let { if (it.length() < 1e-4f) V3(0f, 1f, 0f) else it.unit() }
            val s = view.shown(d.dot(view.cam.right) * r, d.dot(view.cam.up) * r)
            icon = Handle(HandleKind.Light, i, c.x + s.x, c.y + s.y, at, floatArrayOf(c.x, c.y, c.x + s.x, c.y + s.y), behind = d.dot(view.cam.ahead) > 0f)
            if (chosen) sunBall = V3(c.x, c.y, r)
        } else {
            val s = view.screen(at)
            val pad = 24f * dp
            val inside = s != null && s.x in view.left + pad..view.right - pad && s.y in view.top + pad..view.bottom - pad
            icon = if (inside) Handle(HandleKind.Light, i, s!!.x, s.y, at) else {
                // Out of sight: at the edge, on the side it is.
                val q = at - view.cam.eye
                val d = view.shown(q.dot(view.cam.right), q.dot(view.cam.up))
                val n = max(1e-4f, hypot(d.x, d.y))
                val cx = (view.left + view.right) / 2; val cy = (view.top + view.bottom) / 2
                val hx = (view.right - view.left) / 2 - pad; val hy = (view.bottom - view.top) / 2 - pad
                val k = min(hx / max(1e-4f, abs(d.x / n)), hy / max(1e-4f, abs(d.y / n)))
                Handle(HandleKind.Light, i, cx + d.x / n * k, cy + d.y / n * k, at, floatArrayOf(d.x / n, d.y / n), edge = true)
            }
        }
        if (chosen) {
            val way = (aim - at).let { if (it.length() < 1e-4f) V3(0f, -1f, 0f) else it.unit() }
            if (l.type != LightType.Sun && at.y > 0.02f) {
                val f = V3(l.x, 0f, l.z)
                val s = view.screen(f)
                if (s != null && !icon.edge) list.add(Handle(HandleKind.Foot, i, s.x, s.y, f, floatArrayOf(icon.x, icon.y, s.x, s.y)))
            }
            if (l.type == LightType.Spot || l.type == LightType.Area) {
                view.screen(aim)?.let { s -> list.add(Handle(HandleKind.Aim, i, s.x, s.y, aim, floatArrayOf(icon.x, icon.y, s.x, s.y))) }
            }
            if (l.type == LightType.Spot) {
                val d = coneReach(l)
                val c = at + way * d
                val r = d * tan(Math.toRadians(l.angle / 2.0)).toFloat()
                val before = list.size
                ring(list, HandleKind.Cone, i, c, way, r)
                if (list.size > before) {
                    // The handle: the point of the edge furthest to the right.
                    val q = list.removeAt(list.size - 1)
                    val pts = q.line!!
                    var b = 0
                    for (k in 0..PIECES) if (pts[k * 2] > pts[b * 2]) b = k
                    list.add(Handle(HandleKind.Cone, i, pts[b * 2], pts[b * 2 + 1], c, pts, q.near, way))
                }
            }
            if (l.type == LightType.Area) {
                val side = way.across()
                val over = side.cross(way)
                val corners = arrayOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f, -1f to -1f).map { (a, b) -> at + side * (a * l.width / 2) + over * (b * l.height / 2) }
                val pts = corners.map { view.screen(it) }
                if (pts.all { it != null }) list.add(
                    Handle(HandleKind.Corner, i, pts[2]!!.x, pts[2]!!.y, corners[2], FloatArray(10) { k -> if (k % 2 == 0) pts[k / 2]!!.x else pts[k / 2]!!.y }, axis = way)
                )
            }
            val gap = 44f * dp
            val bx = icon.x.coerceIn(view.left + gap * 1.5f, max(view.left + gap * 1.5f, view.right - gap * 1.5f))
            val by = if (icon.y - 48f * dp > view.top + 20f * dp) icon.y - 48f * dp else icon.y + 48f * dp
            for ((k, kind) in LIGHT_BUTTONS.withIndex()) list.add(Handle(kind, i, bx + (k - 1) * gap, by, at))
        }
        list.add(icon)
    }

    // ---------------------------------------------------------------- touch

    /** What a touch at (x, y) takes hold of, or null. [onChosen]: the chosen object itself is under it. */
    fun hit(x: Float, y: Float, onChosen: Boolean): Handle? {
        var best: Handle? = null
        var low = 1f
        for (h in all) {
            val reach = when (h.kind) {
                HandleKind.Part -> if (choice.part?.ordinal == h.index) 16f else 24f
                HandleKind.Ring, HandleKind.Ground -> continue
                HandleKind.Stretch, HandleKind.Cone, HandleKind.Corner, HandleKind.Aim, HandleKind.Foot -> 22f
                else -> 23f
            } * dp
            var d = hypot(x - h.x, y - h.y) / reach
            if (d > 1f) continue
            // Buttons lie over the rest, and lights over the dots.
            d *= when (h.kind) { HandleKind.Part -> 1f; HandleKind.Light, HandleKind.Foot, HandleKind.Aim, HandleKind.Stretch -> 0.7f; else -> 0.45f }
            if (d < low) { low = d; best = h }
        }
        if (best != null) return best
        var far = Float.MAX_VALUE
        for (h in all) {
            if (h.kind != HandleKind.Ring && h.kind != HandleKind.Ground) continue
            val p = h.line ?: continue
            val reach = (if (onChosen && choice.part == null) 9f else 16f) * dp
            for (i in 0 until PIECES) {
                if (!h.near!![i]) continue
                val d = apart(x, y, p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3])
                if (d < reach && d < far) { far = d; best = h }
            }
        }
        return best
    }

    companion object {
        const val PIECES = 72
        /** A joint's rings (dp). */
        const val RING = 50f
        private val OBJECT_BUTTONS = arrayOf(HandleKind.Lift, HandleKind.Size, HandleKind.Copy, HandleKind.Delete)
        private val LIGHT_BUTTONS = arrayOf(HandleKind.OnOff, HandleKind.Copy, HandleKind.Delete)

        fun sunReach(view: SceneView) = min(view.right - view.left, view.bottom - view.top) * 0.42f

        /** How far down a spot's cone its edge is shown: at what it aims at, or nearer for a wide one. */
        fun coneReach(l: Light3D): Float {
            val d = (V3(l.tx, l.ty, l.tz) - V3(l.x, l.y, l.z)).length().coerceAtLeast(0.05f)
            return min(d, 1.1f / tan(Math.toRadians(l.angle / 2.0)).toFloat())
        }

        fun apart(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax; val dy = by - ay
            val l = dx * dx + dy * dy
            val t = if (l <= 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f)
            return hypot(px - ax - dx * t, py - ay - dy * t)
        }
    }
}
