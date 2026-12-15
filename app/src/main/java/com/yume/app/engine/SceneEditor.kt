package com.yume.app.engine

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Works the 3D scene with one finger or the pen: tap to choose, drag to
 * move, pose, turn, size, or to place and aim lights; empty space looks
 * around. There are no modes: what a drag does follows from what it starts
 * on. Each drag works from the scene as it was when it began, so it never
 * drifts, and [cancel] puts that scene back.
 */
internal class SceneEditor(
    private val view: () -> SceneView,
    private val get: () -> Scene3D,
    private val set: (Scene3D) -> Unit,
    /** Called once for each finished change, with the scene before it. */
    private val record: (Scene3D) -> Unit
) {
    @Volatile var choice = SceneChoice()

    /** What is being dragged (drawn brighter; the other handles step back). */
    @Volatile var active: Handle? = null
        private set

    /** A drag is changing the picture. */
    @Volatile var dragging = false
        private set

    private enum class Act { None, Look, Object, Handle }

    private var act = Act.None
    private var before: Scene3D? = null
    private var v0: SceneView? = null
    private var downX = 0f
    private var downY = 0f
    private var ik: FigureIk? = null
    private var tapped = false
    /** Where a dragged object was touched. */
    private var held: V3? = null
    /** The sun's side of its ball: 1 towards the viewer; and whether the finger has gone past the rim. */
    private var sunSide = 1f
    private var pastRim = false

    val busy: Boolean get() = act != Act.None

    fun handles(): SceneHandles = SceneHandles(get(), tidy(), view())

    /** The choice, if what it names is still there. */
    fun tidy(): SceneChoice {
        val s = get()
        val c = choice
        if (c.obj >= s.objects.size || c.light >= s.lights.size) choice = SceneChoice()
        else if (c.part != null && s.objects.getOrNull(c.obj)?.shape != Shape3D.Figure) choice = c.copy(part = null)
        return choice
    }

    /** The object under a screen point (with a little reach, so thin limbs are easy to catch), or -1. */
    fun pick(x: Float, y: Float): Int {
        val s = get()
        val v = view()
        val solids = s.objects.map { SceneSolid.of(it) }
        for ((dx, dy) in REACH) {
            val h = SceneRaster.hit(solids, v.cam.eye, v.ray(x + dx * v.dp, y + dy * v.dp))
            if (h != null) return h.first
        }
        return -1
    }

    fun down(x: Float, y: Float) {
        val s = get()
        before = s
        v0 = view()
        downX = x; downY = y
        tapped = true
        dragging = false
        ik = null
        held = null
        val h = handles()
        val on = pick(x, y)
        val hit = h.hit(x, y, on >= 0 && on == choice.obj)
        if (hit != null) {
            act = Act.Handle
            active = hit
            if (hit.kind == HandleKind.Light) { sunSide = if (hit.behind) -1f else 1f; pastRim = false }
            return
        }
        if (on >= 0) {
            act = Act.Object
            if (choice.obj != on) choice = SceneChoice(on)
            return
        }
        act = Act.Look
    }

    fun move(x: Float, y: Float) {
        val s0 = before ?: return
        val v = v0 ?: return
        if (tapped && hypot(x - downX, y - downY) < 5f * v.dp) return
        if (tapped) {
            tapped = false
            dragging = true
            // A light dragged without a tap first is chosen too.
            val h = active
            if (h != null && h.kind == HandleKind.Light && choice.light != h.index) choice = SceneChoice(light = h.index)
        }
        when (act) {
            Act.Look -> {
                val d = v.seen(x - downX, y - downY)
                set(s0.copy(yaw = wrap(s0.yaw - d.x / v.dp * 0.45f), pitch = (s0.pitch - d.y / v.dp * 0.38f).coerceIn(-85f, 89f)))
            }
            Act.Object -> s0.objects.getOrNull(choice.obj)?.let { put(s0, choice.obj, slide(it, v, x, y)) }
            Act.Handle -> handle(s0, v, active ?: return, x, y)
            Act.None -> {}
        }
    }

    fun up() {
        val s0 = before
        if (tapped) tap()
        val s = get()
        if (s0 != null && s != s0) record(s0)
        end()
    }

    /** The touch became something else (two fingers): as if it never was. */
    fun cancel() {
        before?.let { if (it != get()) set(it) }
        end()
    }

    private fun end() {
        act = Act.None
        active = null
        dragging = false
        before = null
        v0 = null
        ik = null
    }

    private fun tap() {
        val h = active
        when {
            act == Act.Look -> choice = SceneChoice()
            act == Act.Object -> choice = choice.copy(part = null)
            h == null -> {}
            h.kind == HandleKind.Part -> {
                val g = Grab.entries[h.index]
                choice = choice.copy(part = if (choice.part == g) null else g)
            }
            h.kind == HandleKind.Light -> choice = if (choice.light == h.index) SceneChoice() else SceneChoice(light = h.index)
            h.kind == HandleKind.Copy -> if (choice.light >= 0) copyLight(choice.light) else copyObject(choice.obj)
            h.kind == HandleKind.Delete -> if (choice.light >= 0) removeLight(choice.light) else removeObject(choice.obj)
            h.kind == HandleKind.OnOff -> get().lights.getOrNull(h.index)?.let { putLight(get(), h.index, it.copy(on = !it.on)) }
        }
    }

    // ------------------------------------------------- changes to the lists

    fun copyObject(i: Int): Boolean {
        val s = get()
        val o = s.objects.getOrNull(i) ?: return false
        if (s.objects.size >= Scene3D.MAX_OBJECTS) return false
        // Beside it, as the viewer sees it.
        val r = SceneCam(s, 100, 100).right
        val gap = if (o.shape == Shape3D.Figure) 0.7f * o.sy / FigureRig.HEIGHT else max(o.sx, o.sz) * 1.15f
        set(s.copy(objects = s.objects + o.copy(x = o.x + r.x * gap, z = o.z + r.z * gap, pose = o.pose?.copyOf())))
        choice = SceneChoice(s.objects.size)
        return true
    }

    fun removeObject(i: Int) {
        val s = get()
        if (i !in s.objects.indices) return
        set(s.copy(objects = s.objects.filterIndexed { k, _ -> k != i }))
        choice = SceneChoice()
    }

    fun copyLight(i: Int): Boolean {
        val s = get()
        val l = s.lights.getOrNull(i) ?: return false
        if (s.lights.size >= Scene3D.MAX_LIGHTS) return false
        // A step to the side: for a sun, a little way round what it lights.
        val a = Math.toRadians(if (l.type == LightType.Sun) 40.0 else 25.0).toFloat()
        val t = V3(l.tx, 0f, l.tz)
        val d = M4.about(V3(0f, 1f, 0f), a).dir(V3(l.x, 0f, l.z) - t)
        set(s.copy(lights = s.lights + (if (d.length() > 0.05f) l.copy(x = l.tx + d.x, z = l.tz + d.z) else l.copy(x = l.x + 0.4f))))
        choice = SceneChoice(light = s.lights.size)
        return true
    }

    fun removeLight(i: Int) {
        val s = get()
        if (i !in s.lights.indices) return
        set(s.copy(lights = s.lights.filterIndexed { k, _ -> k != i }))
        choice = SceneChoice()
    }

    private fun put(s: Scene3D, i: Int, o: Object3D) = set(s.copy(objects = s.objects.toMutableList().also { it[i] = o }))

    private fun putLight(s: Scene3D, i: Int, l: Light3D) = set(s.copy(lights = s.lights.toMutableList().also { it[i] = l }))

    // ---------------------------------------------------------------- drags

    /** The object slid over the level it stands on, staying under the finger. */
    private fun slide(o: Object3D, v: SceneView, x: Float, y: Float): Object3D {
        val base = V3(o.x, o.y, o.z)
        // Held by where it was touched, at that height: it does not jump.
        val held = held ?: (SceneRaster.hit(listOf(SceneSolid.of(o)), v.cam.eye, v.ray(downX, downY))
            ?.let { v.cam.eye + v.ray(downX, downY) * it.second } ?: base).also { held = it }
        val a = v.ground(downX, downY, held.y)
        val b = v.ground(x, y, held.y)
        val slope = abs(v.ray(downX, downY).let { it.y / it.length() })
        val by = if (a != null && b != null && slope > 0.22f && (b - v.cam.eye).length() < 6f * (a - v.cam.eye).length()) b - a else {
            // Seen almost level: sideways follows the finger, up and down go further and nearer.
            val d = v.seen(x - downX, y - downY) * (1f / v.scaleAt(held))
            val ahead = V3(v.cam.fx, 0f, v.cam.fz).unit()
            v.cam.right * d.x + ahead * (d.y * 3f)
        }
        val nx = o.x + by.x
        val nz = o.z + by.z
        val far = hypot(nx, nz)
        return if (far > FAR) o.copy(x = nx / far * FAR, z = nz / far * FAR) else o.copy(x = nx, z = nz)
    }

    private fun handle(s: Scene3D, v: SceneView, h: Handle, x: Float, y: Float) {
        val i = choice.obj
        val o = s.objects.getOrNull(i)
        val l = if (h.kind >= HandleKind.Light) s.lights.getOrNull(h.index) else null
        when (h.kind) {
            HandleKind.Part -> if (o != null) pose(s, i, o, v, h, x, y)
            HandleKind.Ring -> if (o != null) {
                val deg = turned(v, h, x, y)
                val part = choice.part
                if (part != null) put(s, i, o.copy(pose = solver(o).turn(part.rings, h.index, deg)))
                else put(s, i, spin(o, h.index, deg))
            }
            HandleKind.Ground -> if (o != null) put(s, i, o.copy(turn = wrap(o.turn + turned(v, h, x, y))))
            HandleKind.Stretch -> if (o != null) {
                // Along the way that side faces, as it runs on the screen.
                val a = v.screen(h.world) ?: return
                val b = v.screen(h.world + h.axis * 0.1f) ?: return
                val dx = (b.x - a.x) * 10f; val dy = (b.y - a.y) * 10f
                val d = ((x - downX) * dx + (y - downY) * dy) / max(1f, dx * dx + dy * dy)
                fun size(from: Float, k: Float) = (from + d * k).coerceIn(MIN_SIZE, MAX_SIZE)
                put(s, i, when (h.index) { 0 -> o.copy(sx = size(o.sx, 2f)); 1 -> o.copy(sy = size(o.sy, 1f)); else -> o.copy(sz = size(o.sz, 2f)) })
            }
            HandleKind.Lift -> if (o != null) {
                val d = v.seen(x - downX, y - downY).y / v.scaleAt(h.world)
                var to = (o.y + d).coerceIn(-3f, 20f)
                // It settles on the ground.
                if (abs(to) < 7f * v.dp / v.scaleAt(h.world)) to = 0f
                put(s, i, o.copy(y = to))
            }
            HandleKind.Size -> if (o != null) {
                val d = v.seen(x - downX, y - downY)
                val k = exp((d.x + d.y) / v.dp / 170f)
                if (o.shape == Shape3D.Figure) { val t = (o.sy * k).coerceIn(0.3f, 4f); put(s, i, o.copy(sx = t, sy = t, sz = t)) }
                else {
                    val q = k.coerceIn(MIN_SIZE / minOf(o.sx, o.sy, o.sz), MAX_SIZE / maxOf(o.sx, o.sy, o.sz))
                    put(s, i, o.copy(sx = o.sx * q, sy = o.sy * q, sz = o.sz * q))
                }
            }
            HandleKind.Light -> if (l != null) putLight(s, h.index, if (l.type == LightType.Sun) rollSun(l, v, x, y) else {
                val p = v.screen(h.world)
                val to = if (h.edge || p == null) v.at(x, y, (h.world - v.cam.eye).dot(v.cam.ahead).coerceIn(s.distance * 0.5f, s.distance * 1.5f))
                    else v.at(p.x + x - downX, p.y + y - downY, p.z)
                val q = near(to, s)
                l.copy(x = q.x, y = q.y, z = q.z)
            })
            HandleKind.Foot -> if (l != null) {
                val p = v.screen(h.world) ?: return
                val g = v.ground(p.x + x - downX, p.y + y - downY, 0f)?.let { near(it, s) } ?: return
                putLight(s, h.index, l.copy(x = g.x, z = g.z))
            }
            HandleKind.Aim -> if (l != null) {
                // Onto whatever is under the finger: an object, the ground, or else straight across.
                val hit = SceneRaster.hit(s.objects.map { SceneSolid.of(it) }, v.cam.eye, v.ray(x, y))
                val g = if (hit != null) v.cam.eye + v.ray(x, y) * hit.second else {
                    val f = v.ground(x, y, 0f)
                    if (f != null && (f - v.cam.eye).length() < s.distance * 2.5f) f
                    else v.at(x, y, (h.world - v.cam.eye).dot(v.cam.ahead).coerceAtLeast(0.3f))
                }
                putLight(s, h.index, l.copy(tx = g.x, ty = g.y, tz = g.z))
            }
            HandleKind.Cone -> if (l != null) {
                val c = v.screen(h.world) ?: return
                val r0 = SceneHandles.coneReach(l) * kotlin.math.tan(Math.toRadians(l.angle / 2.0)).toFloat()
                val k = hypot(h.x + x - downX - c.x, h.y + y - downY - c.y) / max(4f, hypot(h.x - c.x, h.y - c.y))
                val a = 2f * Math.toDegrees(atan(r0 * k / SceneHandles.coneReach(l)).toDouble()).toFloat()
                putLight(s, h.index, l.copy(angle = a.coerceIn(Light3D.MIN_ANGLE, Light3D.MAX_ANGLE)))
            }
            HandleKind.Corner -> if (l != null) {
                val at = V3(l.x, l.y, l.z)
                val ray = v.ray(h.x + x - downX, h.y + y - downY)
                val f = ray.dot(h.axis)
                if (abs(f) / ray.length() > 0.12f) {
                    val q = v.cam.eye + ray * ((at - v.cam.eye).dot(h.axis) / f) - at
                    val side = h.axis.across()
                    fun size(t: Float) = (abs(t) * 2f).coerceIn(Light3D.MIN_SIZE, Light3D.MAX_SIZE)
                    putLight(s, h.index, l.copy(width = size(q.dot(side)), height = size(q.dot(side.cross(h.axis)))))
                } else {
                    // Edge on: only its overall size can be told.
                    val c = v.screen(at) ?: return
                    val k = hypot(h.x + x - downX - c.x, h.y + y - downY - c.y) / max(4f, hypot(h.x - c.x, h.y - c.y))
                    putLight(s, h.index, l.copy(width = (l.width * k).coerceIn(Light3D.MIN_SIZE, Light3D.MAX_SIZE), height = (l.height * k).coerceIn(Light3D.MIN_SIZE, Light3D.MAX_SIZE)))
                }
            }
            HandleKind.Copy, HandleKind.Delete, HandleKind.OnOff -> {}
        }
    }

    private fun solver(o: Object3D): FigureIk = ik ?: run {
        // Standing upright, its ground is where its feet are.
        val upright = abs(o.tip) < 1f && abs(o.roll) < 1f
        FigureIk(o.pose ?: FloatArray(Joint.POSE_SIZE), o.body, if (upright) 0f else null).also { ik = it }
    }

    private fun pose(s: Scene3D, i: Int, o: Object3D, v: SceneView, h: Handle, x: Float, y: Float) {
        val g = Grab.entries[h.index]
        val back = SceneSolid.matrix(o).rigidInverse()
        val p = if (g == Grab.Head) {
            // The face turns like a ball under the finger.
            val d = v.seen(x - downX, y - downY) * (1f / (v.scaleAt(h.world) * 0.26f * o.sy / FigureRig.HEIGHT))
            solver(o).look(deg(d.x), deg(-d.y), back.dir(v.cam.right).unit())
        } else {
            val z = (h.world - v.cam.eye).dot(v.cam.ahead)
            val by = v.at(x, y, z) - v.at(downX, downY, z)
            solver(o).drag(g, back.dir(by), back.dir(v.cam.eye - h.world))
        }
        put(s, i, o.copy(pose = p))
    }

    /** A shape turned about its own middle. */
    private fun spin(o: Object3D, axis: Int, deg: Float): Object3D {
        val mid = V3(0f, 0.5f, 0f)
        val c = SceneSolid.matrix(o).point(mid)
        val r = M4.rotY(o.turn).times(M4.rotX(o.tip)).times(M4.rotZ(o.roll))
        val a = when (axis) { 0 -> V3(1f, 0f, 0f); 1 -> V3(0f, 1f, 0f); else -> V3(0f, 0f, 1f) }
        val e = r.times(M4.about(a, Math.toRadians(deg.toDouble()).toFloat())).eulerYXZ()
        val n = o.copy(turn = e[0], tip = e[1], roll = e[2])
        val off = c - SceneSolid.matrix(n).point(mid)
        return n.copy(x = n.x + off.x, y = n.y + off.y, z = n.z + off.z)
    }

    /**
     * How far (degrees) a ring has been turned by a drag from where it was
     * touched to (x, y): round the ring's middle when it is seen open,
     * along it when it is seen nearly edge on.
     */
    private fun turned(v: SceneView, h: Handle, x: Float, y: Float): Float {
        val eye = (v.cam.eye - h.world).unit()
        val open = eye.dot(h.axis)
        if (abs(open) > 0.30f) {
            // Where the two touches meet the ring's own plane.
            fun on(sx: Float, sy: Float): V3? {
                val d = v.ray(sx, sy)
                val f = d.dot(h.axis)
                if (abs(f) < 1e-4f) return null
                val t = (h.world - v.cam.eye).dot(h.axis) / f
                return if (t <= 0f) null else v.cam.eye + d * t - h.world
            }
            val a = on(downX, downY)
            val b = on(x, y)
            if (a != null && b != null && a.length() > 1e-5f && b.length() > 1e-5f) return deg(atan2(a.cross(b).dot(h.axis), a.dot(b)))
        }
        // The ring's direction where it was touched.
        val p = h.line ?: return 0f
        var k = 0
        var low = Float.MAX_VALUE
        for (i in 0 until SceneHandles.PIECES) {
            if (h.near?.get(i) == false) continue
            val d = SceneHandles.apart(downX, downY, p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3])
            if (d < low) { low = d; k = i }
        }
        val dx = p[k * 2 + 2] - p[k * 2]; val dy = p[k * 2 + 3] - p[k * 2 + 1]
        val l = max(1e-3f, hypot(dx, dy))
        val along = ((x - downX) * dx + (y - downY) * dy) / l
        // The ring's radius on the screen: its furthest point from its middle.
        var r = 1f
        for (i in 0 until SceneHandles.PIECES) r = max(r, hypot(p[i * 2] - h.x, p[i * 2 + 1] - h.y))
        return deg(along / r)
    }

    /** The sun rolled over its ball to under the finger; past the rim and back, it goes round behind. */
    private fun rollSun(l: Light3D, v: SceneView, x: Float, y: Float): Light3D {
        val t = V3(l.tx, l.ty, l.tz)
        val c = v.screen(t) ?: return l
        val d = v.seen(x - c.x, y - c.y) * (1f / SceneHandles.sunReach(v))
        val r = hypot(d.x, d.y)
        if (r > 1.06f) pastRim = true else if (r < 0.97f && pastRim) { pastRim = false; sunSide = -sunSide }
        val way = if (r >= 1f) v.cam.right * (d.x / r) + v.cam.up * (d.y / r)
            else v.cam.right * d.x + v.cam.up * d.y - v.cam.ahead * (sqrt(1f - r * r) * sunSide)
        val p = t + way.unit() * 2.1f
        return l.copy(x = p.x, y = p.y, z = p.z)
    }

    /** Lights stay within reach of the scene. */
    private fun near(p: V3, s: Scene3D): V3 {
        val t = V3(s.targetX, s.targetY, s.targetZ)
        val d = p - t
        val l = d.length()
        return if (l > FAR) t + d * (FAR / l) else p
    }

    // --------------------------------------------------------------- camera

    /** Slides the view by a step on the screen (pixels). */
    fun pan(dx: Float, dy: Float) {
        val s = get()
        val v = view()
        val t = V3(s.targetX, s.targetY, s.targetZ)
        val d = v.seen(dx, dy) * (1f / v.scaleAt(t))
        val n = t - v.cam.right * d.x - v.cam.up * d.y
        set(s.copy(targetX = n.x.coerceIn(-FAR, FAR), targetY = n.y.coerceIn(-3f, 20f), targetZ = n.z.coerceIn(-FAR, FAR)))
    }

    /** Comes nearer (above 1) or goes further away. */
    fun zoom(by: Float) {
        val s = get()
        set(s.copy(distance = (s.distance / by).coerceIn(0.5f, 60f)))
    }

    fun orbit(dx: Float, dy: Float) {
        val s = get()
        val dp = view().dp
        set(s.copy(yaw = wrap(s.yaw - dx / dp * 0.45f), pitch = (s.pitch + dy / dp * 0.38f).coerceIn(-85f, 89f)))
    }

    companion object {
        const val MIN_SIZE = 0.05f
        const val MAX_SIZE = 20f
        private const val FAR = 60f

        /** Where a touch looks for an object: right there first, then a little round it (dp). */
        private val REACH = arrayOf(0f to 0f, 7f to 0f, -7f to 0f, 0f to 7f, 0f to -7f)

        /** Where new lights go, as seen from the camera: across and up, in halves of the view. */
        private val PLACES = listOf(0.64f to 0.55f, -0.64f to 0.55f, 0.72f to 0.05f, -0.72f to 0.05f, 0f to 0.72f, 0.55f to -0.35f, -0.55f to -0.35f)

        fun wrap(v: Float): Float {
            var a = v % 360f
            if (a > 180f) a -= 360f
            if (a < -180f) a += 360f
            return a
        }

        private fun deg(rad: Float) = Math.toDegrees(rad.toDouble()).toFloat()

        /** The corners of a box round [objects], or null with none. */
        fun bounds(objects: List<Object3D>): Pair<V3, V3>? {
            if (objects.isEmpty()) return null
            var lo = V3(1e9f, 1e9f, 1e9f); var hi = V3(-1e9f, -1e9f, -1e9f)
            for (o in objects) {
                val p = SceneSolid.of(o).pos
                var i = 0
                while (i + 2 < p.size) {
                    lo = V3(min(lo.x, p[i]), min(lo.y, p[i + 1]), min(lo.z, p[i + 2]))
                    hi = V3(max(hi.x, p[i]), max(hi.y, p[i + 1]), max(hi.z, p[i + 2]))
                    i += if (p.size > 3000) 21 else 3
                }
            }
            return lo to hi
        }

        /** A new light of [type] where the camera sees it: above and beside what is looked at. */
        fun newLight(type: LightType, s: Scene3D): Light3D {
            val cam = SceneCam(s, 100, 100)
            val t = V3(s.targetX, s.targetY, s.targetZ)
            val h = s.distance * sin(Math.toRadians(s.fov / 2.0)).toFloat()
            // The first of these places that no other light is at.
            fun place(q: Pair<Float, Float>) = t + cam.right * (h * q.first) + cam.up * (h * q.second) - cam.ahead * (h * 0.65f)
            val taken = s.lights.map { val v = V3(it.x, it.y, it.z) - t; v * (1f / max(1e-3f, v.length())) }
            val p = place(PLACES.firstOrNull { q -> val d = (place(q) - t).unit(); taken.none { it.dot(d) > 0.94f } } ?: PLACES[s.lights.size % PLACES.size])
            // Beside lights that are on already, a gentler one: together they should not burn the scene out.
            val l = Light3D.create(type, t.x, t.y, t.z).let { if (s.lights.any { q -> q.on }) it.copy(strength = 0.6f) else it }
            return if (type == LightType.Sun) (p - t).unit().let { l.copy(x = t.x + it.x * 2.1f, y = t.y + it.y * 2.1f, z = t.z + it.z * 2.1f) }
            else l.copy(x = p.x, y = max(0.15f, p.y), z = p.z)
        }
    }
}
