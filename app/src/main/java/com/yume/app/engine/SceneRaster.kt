package com.yume.app.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** The camera: its eye, and right / up / forward unit vectors. */
internal class SceneCam(scene: Scene3D, val w: Int, val h: Int) {
    val ex: Float; val ey: Float; val ez: Float
    val rx: Float; val ry: Float; val rz: Float
    val ux: Float; val uy: Float; val uz: Float
    val fx: Float; val fy: Float; val fz: Float
    val focal: Float
    val cx = w / 2f
    val cy = h / 2f

    init {
        val yaw = Math.toRadians(scene.yaw.toDouble())
        val pitch = Math.toRadians(scene.pitch.toDouble().coerceIn(-89.0, 89.0))
        ex = scene.targetX + (scene.distance * sin(yaw) * cos(pitch)).toFloat()
        ey = scene.targetY + (scene.distance * sin(pitch)).toFloat()
        ez = scene.targetZ + (scene.distance * cos(yaw) * cos(pitch)).toFloat()
        val f = V3(scene.targetX - ex, scene.targetY - ey, scene.targetZ - ez).unit()
        val r = V3(-f.z, 0f, f.x).unit()
        val u = r.cross(f)
        fx = f.x; fy = f.y; fz = f.z
        rx = r.x; ry = r.y; rz = r.z
        ux = u.x; uy = u.y; uz = u.z
        focal = 0.5f * min(w, h) / tan(Math.toRadians(scene.fov / 2.0).toFloat())
    }

    val eye: V3 get() = V3(ex, ey, ez)
    val right: V3 get() = V3(rx, ry, rz)
    val up: V3 get() = V3(ux, uy, uz)
    val ahead: V3 get() = V3(fx, fy, fz)

    /** World to view: x right, y up, z ahead. */
    fun view(px: Float, py: Float, pz: Float, out: FloatArray, at: Int) {
        val dx = px - ex; val dy = py - ey; val dz = pz - ez
        out[at] = dx * rx + dy * ry + dz * rz
        out[at + 1] = dx * ux + dy * uy + dz * uz
        out[at + 2] = dx * fx + dy * fy + dz * fz
    }

    /** The direction (not of unit length: one unit deep) seen at picture point (px, py). */
    fun ray(px: Float, py: Float): V3 {
        val sx = (px - cx) / focal
        val sy = (cy - py) / focal
        return V3(fx + rx * sx + ux * sy, fy + ry * sx + uy * sy, fz + rz * sx + uz * sy)
    }

    /** Where a world point is on the picture, and how far ahead; null behind the camera. */
    fun project(p: V3): V3? {
        val d = p - eye
        val z = d.dot(ahead)
        if (z < NEAR) return null
        return V3(cx + d.dot(right) / z * focal, cy - d.dot(up) / z * focal, z)
    }

    companion object {
        const val NEAR = 0.05f
    }
}

/**
 * Big arrays kept from one picture to the next. A drag draws many pictures a
 * second, and making a few megabytes anew for each costs more than drawing
 * it. For one picture at a time: [done] when it is drawn.
 */
internal class SceneRoom {
    private class Pool<T : Any>(val size: (T) -> Int, val make: (Int) -> T) {
        val free = ArrayList<T>()
        val used = ArrayList<T>()

        fun take(n: Int): T {
            val i = free.indexOfFirst { size(it) == n }
            return (if (i >= 0) free.removeAt(i) else make(n)).also { used.add(it) }
        }

        fun done() { free.clear(); free.addAll(used); used.clear() }
    }

    private val floats = Pool({ it.size }, { FloatArray(it) })
    private val ints = Pool({ it.size }, { IntArray(it) })
    private val shorts = Pool({ it.size }, { ShortArray(it) })
    val bands = java.util.concurrent.ConcurrentLinkedQueue<Any>()

    private var before: Set<Any> = emptySet()
    private var now = HashSet<Any>()

    /** Whether the last picture had [pose] in it too. */
    @Synchronized fun seen(pose: Any): Boolean { now.add(pose); return pose in before }

    /** An array of [n]; what is in it is left over from before. */
    @Synchronized fun floats(n: Int): FloatArray = floats.take(n)
    @Synchronized fun ints(n: Int): IntArray = ints.take(n)
    @Synchronized fun shorts(n: Int): ShortArray = shorts.take(n)

    /** An array of [n] zeros. */
    fun zeros(n: Int): FloatArray = floats(n).also { java.util.Arrays.fill(it, 0f) }

    /** The picture is drawn: its arrays are free for the next (those it did not need go). */
    @Synchronized fun done() { floats.done(); ints.done(); shorts.done(); before = now; now = HashSet() }
}

/** One object ready to draw: its surface in the world, and its guide lines. */
internal class SceneSolid(
    val pos: FloatArray, val nrm: FloatArray, val ao: FloatArray?, val idx: IntArray,
    val lines: FloatArray, val lineKind: ByteArray?, val color: Int, val object3D: Object3D
) {
    /** The ball round it: middle and radius. */
    val middle: V3
    val radius: Float

    init {
        var ax = Float.MAX_VALUE; var ay = Float.MAX_VALUE; var az = Float.MAX_VALUE
        var bx = -Float.MAX_VALUE; var by = -Float.MAX_VALUE; var bz = -Float.MAX_VALUE
        var i = 0
        while (i < pos.size) {
            ax = min(ax, pos[i]); ay = min(ay, pos[i + 1]); az = min(az, pos[i + 2])
            bx = max(bx, pos[i]); by = max(by, pos[i + 1]); bz = max(bz, pos[i + 2])
            i += 3
        }
        middle = V3((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2)
        radius = V3(bx - ax, by - ay, bz - az).length() / 2
    }

    companion object {
        /** The object's placement in the world. */
        fun matrix(o: Object3D): M4 {
            val base = M4.translate(o.x, o.y, o.z).times(M4.rotY(o.turn)).times(M4.rotX(o.tip)).times(M4.rotZ(o.roll))
            return if (o.shape == Shape3D.Figure) {
                val k = o.sy / FigureRig.HEIGHT
                base.times(M4.scale(k, k, k))
            } else base.times(M4.scale(o.sx, o.sy, o.sz))
        }

        // The figures bent last, so turning the view or moving a light bends nothing again.
        private val posed = object : LinkedHashMap<Pair<FigureBody, List<Float>>, FigureMesh.Posed>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<FigureBody, List<Float>>, FigureMesh.Posed>?) = size > 6
        }

        private fun posed(o: Object3D, room: SceneRoom?): FigureMesh.Posed {
            val pose = o.pose ?: FloatArray(Joint.POSE_SIZE)
            val key = o.body to pose.toList()
            synchronized(posed) { posed[key] }?.let { return it }
            // In a drag: gone with the next frame, unless it was in the last one just so (a figure standing by).
            if (room != null && !room.seen(key)) return FigureMesh.of(o.body).deform(pose, room)
            val p = FigureMesh.of(o.body).deform(pose)
            synchronized(posed) { posed[key] = p }
            return p
        }

        /** [room]: for a picture of a moment, drawn at once. */
        fun of(o: Object3D, room: SceneRoom? = null): SceneSolid {
            val m = matrix(o)
            val figure = if (o.shape == Shape3D.Figure) FigureMesh.of(o.body) else null
            val skin = figure?.let { posed(o, room) }
            val mesh = if (figure == null) Meshes.of(o.shape) else null
            val from = skin?.pos ?: mesh!!.pos
            val fromN = skin?.nrm ?: mesh!!.nrm
            val n = from.size / 3
            val pos = room?.floats(from.size) ?: FloatArray(from.size)
            val nrm = room?.floats(from.size) ?: FloatArray(from.size)
            // Normals go through the inverse of the sizing.
            val k = if (figure != null) 1f else 0f
            val ix = if (k > 0f) 1f else 1f / (o.sx * o.sx)
            val iy = if (k > 0f) 1f else 1f / (o.sy * o.sy)
            val iz = if (k > 0f) 1f else 1f / (o.sz * o.sz)
            Par.ranges(n, 4000) { a, b ->
                for (v in a until b) {
                    m.point(from[v * 3], from[v * 3 + 1], from[v * 3 + 2], pos, v * 3)
                    m.dir(fromN[v * 3] * ix, fromN[v * 3 + 1] * iy, fromN[v * 3 + 2] * iz, nrm, v * 3)
                    val l = 1f / sqrt(nrm[v * 3] * nrm[v * 3] + nrm[v * 3 + 1] * nrm[v * 3 + 1] + nrm[v * 3 + 2] * nrm[v * 3 + 2]).coerceAtLeast(1e-12f)
                    nrm[v * 3] *= l; nrm[v * 3 + 1] *= l; nrm[v * 3 + 2] *= l
                }
            }
            val src = if (!o.guides) FloatArray(0) else skin?.lines ?: mesh!!.lines
            val lines = FloatArray(src.size)
            for (i in 0 until src.size / 3) m.point(src[i * 3], src[i * 3 + 1], src[i * 3 + 2], lines, i * 3)
            return SceneSolid(pos, nrm, figure?.ao, figure?.idx ?: mesh!!.idx, lines, figure?.guideKind, o.color, o)
        }
    }
}

/**
 * Draws solids lit by the scene's lights into an array of pixels, in bands
 * spread over the processor's cores. Each pixel is lit on its own (so light
 * rolls smoothly over curves), lights cast soft shadows on objects and on
 * the ground, and edges are smoothed when [fine] (it then looks at four
 * points of every pixel).
 */
internal class SceneRaster(
    private val scene: Scene3D, private val cam: SceneCam, private val solids: List<SceneSolid>,
    private val fine: Boolean, private val quick: Boolean,
    /** The object outlined in [accent], or -1. */
    private val selected: Int, private val accent: Int,
    private val room: SceneRoom = SceneRoom()
) {
    private val w = cam.w
    private val h = cam.h
    private val ss = if (fine) 2 else 1

    // ------------------------------------------------------------- lights

    /** A light with everything worked out that does not change from pixel to pixel. */
    private class Lamp(val l: Light3D, val shadow: ShadowMap?) {
        val r = lin((l.color shr 16) and 255)
        val g = lin((l.color shr 8) and 255)
        val b = lin(l.color and 255)
        val at = V3(l.x, l.y, l.z)
        /** The way it shines. */
        val aim = (V3(l.tx, l.ty, l.tz) - at).let { if (it.length() < 1e-4f) V3(0f, -1f, 0f) else it.unit() }
        val cosOut = cos(Math.toRadians(l.angle / 2.0)).toFloat()
        val cosIn = cos(Math.toRadians(l.angle / 2.0 * (1.0 - l.blend.toDouble().coerceAtLeast(0.02)))).toFloat()
        val side = aim.across()
        val top = side.cross(aim)
        // Four points of an area light's panel, standing for all of it.
        val parts: Array<V3> = if (l.type != LightType.Area) emptyArray() else Array(4) { k ->
            at + side * (l.width * 0.289f * (if (k and 1 == 0) -1f else 1f)) + top * (l.height * 0.289f * (if (k and 2 == 0) -1f else 1f))
        }
        /** How wide its shadows' edges are: the size of what shines (metres; for the sun, per metre of distance). */
        val size = when (l.type) {
            LightType.Sun -> l.soft * 0.22f
            LightType.Area -> sqrt(l.width * l.height) * 0.5f
            else -> l.soft * 0.35f
        }
    }

    private val lamps: Array<Lamp>
    /** The ball round everything that casts a shadow. */
    private val middle: V3
    private val reach: Float

    init {
        if (solids.isEmpty()) {
            middle = V3(0f, 0.5f, 0f)
            reach = 1f
        } else {
            var m = V3(0f, 0f, 0f)
            for (s in solids) m += s.middle
            middle = m * (1f / solids.size)
            reach = solids.maxOf { (it.middle - middle).length() + it.radius } + 0.02f
        }
        val lit = scene.lights.filter { it.on && it.strength > 0f }
        val maps = arrayOfNulls<ShadowMap>(lit.size)
        val res = if (quick) 512 else if (lit.size > 3) 1024 else 1536
        if (scene.shadows && solids.isNotEmpty()) {
            for (i in lit.indices) if (lit[i].shadows) maps[i] = ShadowMap(lit[i], middle, reach, res, room)
            ShadowMap.draw(maps.filterNotNull(), solids)
        }
        lamps = Array(lit.size) { i -> Lamp(lit[i], maps[i]) }
    }

    /**
     * What a light sees: how near the nearest surface is along each line
     * from it. One view for most lights; six (a cube) for a bulb among the
     * objects.
     */
    private class ShadowMap(val l: Light3D, middle: V3, reach: Float, want: Int, private val room: SceneRoom) {
        class Face(val x: V3, val y: V3, val z: V3, val depth: FloatArray) {
            /**
             * The nearest thing round each square of the map, for squares of
             * 8 points, 16, 32 and so on: most places have nothing in the way,
             * and one look here tells.
             */
            lateinit var tops: Array<FloatArray>
        }

        val sun = l.type == LightType.Sun
        private val span = reach
        val at: V3
        val res: Int
        val scale: Float // map points per unit (a sun: metres; else per unit of depth, at a depth of one)
        val faces: List<Face>

        init {
            val place = V3(l.x, l.y, l.z)
            val aim = (V3(l.tx, l.ty, l.tz) - place).let { if (it.length() < 1e-4f) V3(0f, -1f, 0f) else it.unit() }
            val far = (middle - place).length()
            if (sun) {
                at = middle - aim * (reach * 2f)
                res = want
                scale = res / (2f * reach)
                faces = listOf(face(aim))
            } else if (far > reach * 1.2f) {
                // Everything fits in one view from here.
                at = place
                res = want
                val t = reach / sqrt(far * far - reach * reach)
                scale = res / (2f * t * 1.02f)
                faces = listOf(face((middle - place).unit()))
            } else {
                at = place
                res = want / 2
                scale = res / 2f
                faces = listOf(V3(1f, 0f, 0f), V3(-1f, 0f, 0f), V3(0f, 1f, 0f), V3(0f, -1f, 0f), V3(0f, 0f, 1f), V3(0f, 0f, -1f)).map { face(it) }
            }
        }

        private fun face(z: V3): Face {
            val x = z.across()
            return Face(x, z.cross(x), z, room.zeros(res * res))
        }

        private fun tops(f: Face) {
            var from = f.depth
            var wide = res
            f.tops = Array(LEVELS) { level ->
                val by = if (level == 0) 8 else 2
                val n = (wide + by - 1) / by
                val t = room.zeros(n * n)
                for (y in 0 until wide) {
                    val o = (y / by) * n
                    for (x in 0 until wide) { val v = from[y * wide + x]; val i = o + x / by; if (v > t[i]) t[i] = v }
                }
                from = t
                wide = n
                // Each with its eight neighbours.
                val o = room.floats(n * n)
                for (y in 0 until n) for (x in 0 until n) {
                    var m = 0f
                    for (yy in max(0, y - 1)..min(n - 1, y + 1)) for (xx in max(0, x - 1)..min(n - 1, x + 1)) m = max(m, t[yy * n + xx])
                    o[y * n + x] = m
                }
                o
            }
        }

        /** One object as a side of the map sees it: where each vertex is, and how near. */
        private class Flat(val s: SceneSolid, val x: FloatArray, val y: FloatArray, val key: FloatArray)

        /** Whether any of [s] can be on side [f] (the six sides of a bulb's map each see a quarter turn). */
        private fun sees(f: Face, s: SceneSolid): Boolean {
            if (faces.size == 1) return true
            val d = s.middle - at
            val z = d.dot(f.z)
            val r = s.radius * 1.4143f
            return z > -s.radius && abs(d.dot(f.x)) - z < r && abs(d.dot(f.y)) - z < r
        }

        private fun flat(f: Face, s: SceneSolid): Flat {
            val n = s.pos.size / 3
            val sx = room.floats(n); val sy = room.floats(n); val key = room.floats(n)
            val half = res / 2f
            for (v in 0 until n) {
                val dx = s.pos[v * 3] - at.x; val dy = s.pos[v * 3 + 1] - at.y; val dz = s.pos[v * 3 + 2] - at.z
                val z = dx * f.z.x + dy * f.z.y + dz * f.z.z
                val k: Float
                if (sun) { k = scale; key[v] = FAR - z } else {
                    key[v] = if (z < 0.02f) -1f else 1f / z
                    k = scale * key[v]
                }
                sx[v] = half + (dx * f.x.x + dy * f.x.y + dz * f.x.z) * k
                sy[v] = half + (dx * f.y.x + dy * f.y.y + dz * f.y.z) * k
            }
            return Flat(s, sx, sy, key)
        }

        /** Draws rows [top] to [end] of a side. */
        private fun strip(f: Face, o: Flat, top: Int, end: Int) {
            val s = o.s; val sx = o.x; val sy = o.y; val key = o.key
            val d = f.depth
            var t = 0
            while (t < s.idx.size) {
                val a = s.idx[t]; val b = s.idx[t + 1]; val c = s.idx[t + 2]
                t += 3
                if (key[a] < 0f || key[b] < 0f || key[c] < 0f) continue
                val xa = sx[a]; val ya = sy[a]; val xb = sx[b]; val yb = sy[b]; val xc = sx[c]; val yc = sy[c]
                val low = min(ya, min(yb, yc)); val high = max(ya, max(yb, yc))
                if (high < top || low > end + 1) continue
                val area = (xb - xa) * (yc - ya) - (xc - xa) * (yb - ya)
                if (abs(area) < 1e-7f) continue
                val y0 = max(top, ceil(low - 0.5f).toInt()); val y1 = min(end, floor(high - 0.5f).toInt())
                if (y0 > y1) continue
                val x0 = max(0, ceil(min(xa, min(xb, xc)) - 0.5f).toInt()); val x1 = min(res - 1, floor(max(xa, max(xb, xc)) - 0.5f).toInt())
                if (x0 > x1) continue
                val inv = 1f / area
                val e0x = (yb - yc) * inv; val e1x = (yc - ya) * inv
                for (y in y0..y1) {
                    val py = y + 0.5f
                    var l0 = ((xb - x0 - 0.5f) * (yc - py) - (xc - x0 - 0.5f) * (yb - py)) * inv
                    var l1 = ((xc - x0 - 0.5f) * (ya - py) - (xa - x0 - 0.5f) * (yc - py)) * inv
                    var i = y * res + x0
                    for (x in x0..x1) {
                        val l2 = 1f - l0 - l1
                        if (l0 >= 0f && l1 >= 0f && l2 >= 0f) {
                            val z = l0 * key[a] + l1 * key[b] + l2 * key[c]
                            if (z > d[i]) d[i] = z
                        }
                        l0 += e0x; l1 += e1x; i++
                    }
                }
            }
        }

        /**
         * How much of the light reaches (px, py, pz), whose surface faces
         * (nx, ny, nz): 1 all of it, 0 none. [size] is how big the light is.
         */
        fun lit(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, size: Float, quick: Boolean): Float {
            var dx = px - at.x; var dy = py - at.y; var dz = pz - at.z
            var f = faces[0]
            if (faces.size > 1) {
                val ax = abs(dx); val ay = abs(dy); val az = abs(dz)
                f = faces[if (ax >= ay && ax >= az) (if (dx > 0) 0 else 1) else if (ay >= az) (if (dy > 0) 2 else 3) else (if (dz > 0) 4 else 5)]
            }
            var z = dx * f.z.x + dy * f.z.y + dz * f.z.z
            if (z < 0.02f) return 1f
            // A step out along the surface's own direction, so it does not shadow itself.
            val texel = if (sun) 1f / scale else z / scale
            val off = texel * 1.6f + 0.0015f
            dx += nx * off; dy += ny * off; dz += nz * off
            z = dx * f.z.x + dy * f.z.y + dz * f.z.z
            val k = if (sun) scale else scale / z
            val u = res / 2f + (dx * f.x.x + dy * f.x.y + dz * f.x.z) * k
            val v = res / 2f + (dx * f.y.x + dy * f.y.y + dz * f.y.z) * k
            if (u < 0f || v < 0f || u >= res || v >= res) return 1f
            val bias = 0.002f + texel
            // How far in front the things in the way are sets how soft their shadow's edge is.
            val spread = (if (sun) size * min(span, 1.5f) else size / z * 0.5f) * scale
            val look = spread.coerceIn(1.2f, res * 0.08f)
            // Nothing nearer anywhere round here?
            var level = 0
            while (level < LEVELS - 1 && (8 shl level) < look) level++
            val side = 8 shl level
            val top = f.tops[level][(v.toInt() / side) * ((res + side - 1) / side) + u.toInt() / side]
            if (top <= 0f || z - bias <= (if (sun) FAR - top else 1f / top)) return 1f
            var blockers = 0
            var sum = 0f
            val each = if (quick) 3 else 1
            for (i in 0 until LOOK step each) {
                val q = depthAt(f, u + DISC[i * 2] * look, v + DISC[i * 2 + 1] * look)
                if (q > 0f && z - bias > q) { blockers++; sum += q }
            }
            if (blockers == 0) return 1f
            val near = sum / blockers
            val blur = (if (sun) size * (z - near) * scale else size * (z - near) / near / z * scale).coerceIn(1.5f, res * 0.08f)
            if (blockers * each == LOOK && blur < look * 0.5f) return 0f
            val taps = if (quick) 12 else 40
            val slack = bias + blur * 0.3f * texel
            var hits = 0
            for (i in 0 until taps) {
                val q = depthAt(f, u + DISC[(i + LOOK) * 2] * blur, v + DISC[(i + LOOK) * 2 + 1] * blur)
                if (q > 0f && z - slack > q) hits++
            }
            return 1f - hits / taps.toFloat()
        }

        /** The distance stored at a map point, or 0 for nothing there. */
        private fun depthAt(f: Face, u: Float, v: Float): Float {
            val x = u.toInt(); val y = v.toInt()
            if (u < 0f || v < 0f || x >= res || y >= res) return 0f
            val d = f.depth[y * res + x]
            return if (d <= 0f) 0f else if (sun) FAR - d else 1f / d
        }

        companion object {
            const val FAR = 1000f
            private const val STRIPS = 4

            /** Draws all the lights' maps together, so that every core has work however many lights there are. */
            fun draw(maps: List<ShadowMap>, solids: List<SceneSolid>) {
                val sides = maps.flatMap { m -> m.faces.map { m to it } }
                val pairs = sides.flatMapIndexed { i, (m, f) -> solids.filter { m.sees(f, it) }.map { i to it } }
                val flats = arrayOfNulls<Flat>(pairs.size)
                Par.each(pairs.size) { k -> val (m, f) = sides[pairs[k].first]; flats[k] = m.flat(f, pairs[k].second) }
                val on = Array(sides.size) { i -> flats.filterIndexed { k, _ -> pairs[k].first == i }.map { it!! } }
                val busy = sides.indices.filter { on[it].isNotEmpty() }
                Par.each(busy.size * STRIPS) { k ->
                    val (m, f) = sides[busy[k / STRIPS]]
                    val i = k % STRIPS
                    for (o in on[busy[k / STRIPS]]) m.strip(f, o, m.res * i / STRIPS, m.res * (i + 1) / STRIPS - 1)
                }
                Par.each(sides.size) { k -> val (m, f) = sides[k]; m.tops(f) }
            }

            const val LOOK = 24
            const val LEVELS = 5
            /** Points spread evenly over a disc: first the ones to look with, then the ones to blur with. */
            val DISC: FloatArray = FloatArray((LOOK + 40) * 2).also { d ->
                fun spiral(from: Int, n: Int) {
                    for (i in 0 until n) {
                        val r = sqrt((i + 0.5f) / n)
                        val a = i * 2.3999632f
                        d[(from + i) * 2] = r * cos(a)
                        d[(from + i) * 2 + 1] = r * sin(a)
                    }
                }
                spiral(0, LOOK)
                spiral(LOOK, 40)
                // The quick blur takes the first few of the long list: shuffled, so they cover the disc too.
                val rnd = java.util.Random(7)
                for (i in 39 downTo 1) {
                    val j = rnd.nextInt(i + 1)
                    for (c in 0..1) {
                        val t = d[(LOOK + i) * 2 + c]; d[(LOOK + i) * 2 + c] = d[(LOOK + j) * 2 + c]; d[(LOOK + j) * 2 + c] = t
                    }
                }
            }
        }
    }

    /**
     * Adds up the light on a surface at (px, py, pz) facing (nx, ny, nz)
     * into [out] (linear red, green, blue). [open] is the light it would get
     * with nothing in the way ([out] 3 to 5) and what it gets from all but
     * the suns (6 to 8), for the ground.
     */
    private fun light(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, out: FloatArray, open: Boolean) {
        var r = 0f; var g = 0f; var b = 0f
        var ro = 0f; var go = 0f; var bo = 0f
        var rs = 0f; var gs = 0f; var bs = 0f
        for (p in lamps) {
            val l = p.l
            var e: Float
            when (l.type) {
                LightType.Sun -> e = -(nx * p.aim.x + ny * p.aim.y + nz * p.aim.z)
                LightType.Area -> {
                    e = 0f
                    for (q in p.parts) {
                        val dx = q.x - px; val dy = q.y - py; val dz = q.z - pz
                        val d2 = max(0.02f, dx * dx + dy * dy + dz * dz)
                        val id = 1f / sqrt(d2)
                        val c = (nx * dx + ny * dy + nz * dz) * id
                        val o = -(p.aim.x * dx + p.aim.y * dy + p.aim.z * dz) * id
                        if (c > 0f && o > 0f) e += c * o * 1.25f / (d2 + 1f)
                    }
                }
                else -> {
                    val dx = l.x - px; val dy = l.y - py; val dz = l.z - pz
                    val d2 = max(0.01f, dx * dx + dy * dy + dz * dz)
                    val id = 1f / sqrt(d2)
                    // Softer close by than a real lamp, so one near a figure does not burn it out.
                    e = (nx * dx + ny * dy + nz * dz) * id * 5f / (d2 + 1f)
                    if (e > 0f && l.type == LightType.Spot) {
                        val c = -(p.aim.x * dx + p.aim.y * dy + p.aim.z * dz) * id
                        if (c <= p.cosOut) e = 0f else if (c < p.cosIn) {
                            val t = (c - p.cosOut) / (p.cosIn - p.cosOut)
                            e *= t * t * (3f - 2f * t)
                        }
                    }
                }
            }
            if (e <= 0.0005f) continue
            e *= l.strength
            if (open) { ro += e * p.r; go += e * p.g; bo += e * p.b }
            if (p.shadow != null) {
                e *= p.shadow.lit(px, py, pz, nx, ny, nz, p.size, quick)
                if (e <= 0f) continue
            }
            r += e * p.r; g += e * p.g; b += e * p.b
            if (open && l.type != LightType.Sun) { rs += e * p.r; gs += e * p.g; bs += e * p.b }
        }
        out[0] = r; out[1] = g; out[2] = b
        if (open) { out[3] = ro; out[4] = go; out[5] = bo; out[6] = rs; out[7] = gs; out[8] = bs }
    }

    // ------------------------------------------------------------ drawing

    /** One object as the camera sees it. */
    private class Seen(val s: SceneSolid, val view: FloatArray, val yMin: ShortArray, val yMax: ShortArray, val xMin: ShortArray, val xMax: ShortArray) {
        /** The triangles each band has to draw, band after band. */
        var tris = IntArray(0)
        var start = IntArray(0)

        fun sort(rows: Int, bands: Int, room: SceneRoom) {
            start = IntArray(bands + 1)
            val fill = IntArray(bands)
            for (pass in 0..1) {
                for (t in yMin.indices) {
                    if (yMin[t] > yMax[t]) continue
                    val a = max(0, (yMin[t] - MARGIN) / rows); val b = min(bands - 1, (yMax[t] + MARGIN) / rows)
                    for (k in a..b) if (pass == 0) start[k + 1]++ else tris[fill[k]++] = t
                }
                if (pass == 0) {
                    for (k in 0 until bands) { start[k + 1] += start[k]; fill[k] = start[k] }
                    tris = if (start[bands] <= yMin.size) room.ints(yMin.size) else IntArray(start[bands])
                }
            }
        }
    }

    private val seen = ArrayList<Seen>()

    private fun look(s: SceneSolid): Seen {
        val n = s.pos.size / 3
        val v = room.floats(n * 3)
        Par.ranges(n, 4000) { a, b -> for (i in a until b) cam.view(s.pos[i * 3], s.pos[i * 3 + 1], s.pos[i * 3 + 2], v, i * 3) }
        val m = s.idx.size / 3
        val y0 = room.shorts(m); val y1 = room.shorts(m); val x0 = room.shorts(m); val x1 = room.shorts(m)
        val near = SceneCam.NEAR
        Par.ranges(m, 4000) { from, to ->
            for (t in from until to) {
                val a = s.idx[t * 3] * 3; val b = s.idx[t * 3 + 1] * 3; val c = s.idx[t * 3 + 2] * 3
                y0[t] = 1; y1[t] = 0
                // Facing away, or behind.
                val nx = (v[b + 1] * v[c + 2] - v[b + 2] * v[c + 1]); val ny = (v[b + 2] * v[c] - v[b] * v[c + 2]); val nz = (v[b] * v[c + 1] - v[b + 1] * v[c])
                if (v[a] * nx + v[a + 1] * ny + v[a + 2] * nz <= 0f) continue
                val za = v[a + 2]; val zb = v[b + 2]; val zc = v[c + 2]
                if (za < near && zb < near && zc < near) continue
                if (za < near || zb < near || zc < near) { x0[t] = 0; x1[t] = (w - 1).toShort(); y0[t] = 0; y1[t] = (h - 1).toShort(); continue }
                val f = cam.focal
                val xa = cam.cx + v[a] / za * f; val xb = cam.cx + v[b] / zb * f; val xc = cam.cx + v[c] / zc * f
                val ya = cam.cy - v[a + 1] / za * f; val yb = cam.cy - v[b + 1] / zb * f; val yc = cam.cy - v[c + 1] / zc * f
                val lx = min(xa, min(xb, xc)); val hx = max(xa, max(xb, xc)); val ly = min(ya, min(yb, yc)); val hy = max(ya, max(yb, yc))
                if (hx < 0f || hy < 0f || lx >= w || ly >= h) continue
                x0[t] = max(0, lx.toInt()).toShort(); x1[t] = min(w - 1, hx.toInt()).toShort()
                y0[t] = max(0, ly.toInt()).toShort(); y1[t] = min(h - 1, hy.toInt()).toShort()
            }
        }
        return Seen(s, v, y0, y1, x0, x1)
    }

    /** What the ground catches (at half size when quick): premultiplied pixels to lay under the objects. */
    private var ground: FloatArray? = null
    private val gs = if (fine) 1 else 2
    private val gw = w / gs + 2
    private val gh = h / gs + 2

    private fun shadeGround() {
        if (!scene.shadows && lamps.all { it.l.type == LightType.Sun }) return
        if (cam.ey <= 0f || lamps.isEmpty()) return
        val g = room.zeros(gw * gh * 4)
        val sky = scene.ambient * SKY
        val edge = max(3f, reach * 5f)
        // The coloured lamps' pools: their own light, besides the suns'.
        var lampsLit = false
        for (p in lamps) if (p.l.type != LightType.Sun && p.r + p.g + p.b > 0f) lampsLit = true
        val mx = middle.x; val mz = middle.z
        val right = cam.right; val up = cam.up; val ahead = cam.ahead
        Par.each(gh) { y ->
            val o = FloatArray(9)
            // (No objects made in here: it runs for every point of the ground.)
            val sy = (cam.cy - y * gs) / cam.focal
            val rx = ahead.x + up.x * sy; val ry = ahead.y + up.y * sy; val rz = ahead.z + up.z * sy
            for (x in 0 until gw) {
                val sx = (x * gs - cam.cx) / cam.focal
                val dy = ry + right.y * sx
                if (dy > -1e-4f) continue
                val t = -cam.ey / dy
                val px = cam.ex + (rx + right.x * sx) * t; val pz = cam.ez + (rz + right.z * sx) * t
                val far = (px - mx) * (px - mx) + (pz - mz) * (pz - mz)
                if (far >= edge * edge) continue
                val fade = 1f - far / (edge * edge)
                light(px, 0f, pz, 0f, 1f, 0f, o, true)
                // Dark: how much of the light is missing. Coloured: the pool of a lamp that is not the sun.
                val all = 0.3f * o[3] + 0.59f * o[4] + 0.11f * o[5] + sky
                val got = 0.3f * o[0] + 0.59f * o[1] + 0.11f * o[2] + sky
                val dark = if (all <= 1e-5f) 0f else (1f - got / all) * 0.62f * min(1f, all * 3f) * fade
                val pool = if (!lampsLit) 0f else {
                    val lum = 0.3f * o[6] + 0.59f * o[7] + 0.11f * o[8]
                    (1f - exp(-lum * 0.5f)) * 0.34f * fade
                }
                val i = (y * gw + x) * 4
                if (pool > 0.002f) {
                    val most = max(o[6], max(o[7], o[8])).coerceAtLeast(1e-5f)
                    g[i] = srgb(o[6] / most) * pool; g[i + 1] = srgb(o[7] / most) * pool; g[i + 2] = srgb(o[8] / most) * pool
                }
                // The shadow lies over the pool.
                g[i] *= 1f - dark; g[i + 1] *= 1f - dark; g[i + 2] *= 1f - dark
                g[i + 3] = dark + pool * (1f - dark)
            }
        }
        ground = g
    }

    /** Working space of one band. */
    private class Band(val w: Int, val rows: Int, val ss: Int) {
        val sw = w * ss
        val sh = (rows + 2 * MARGIN) * ss // some rows above and below, for outlines
        val depth = FloatArray(sw * sh)
        val tri = IntArray(sw * sh)
        val obj = ByteArray(sw * sh)
        val line = ByteArray(sw * sh)
        /** Outlines: 1 a dark one, 2 the selected object's. */
        val edge = ByteArray(sw * sh)
        val near = ByteArray(sw * sh)
        val out = FloatArray(6)
        val rgb = FloatArray(3)

        fun filled(i: Int) = obj[i].toInt() != 0 || edge[i].toInt() != 0
    }

    /** Draws everything over what [px] (plain ARGB) holds. */
    fun draw(px: IntArray) {
        for (s in solids) seen.add(look(s))
        shadeGround()
        val rows = if (fine) 32 else 24
        val bands = (h + rows - 1) / rows
        for (s in seen) s.sort(rows, bands, room)
        val spare = room.bands
        (spare.peek() as? Band)?.let { if (it.w != w || it.rows != rows || it.ss != ss) spare.clear() }
        Par.each(bands) { k ->
            val b = spare.poll() as? Band ?: Band(w, rows, ss)
            band(b, k, k * rows, min(h, (k + 1) * rows), px)
            spare.add(b)
        }
        room.done()
    }

    private fun band(b: Band, k: Int, top: Int, end: Int, px: IntArray) {
        java.util.Arrays.fill(b.depth, 0f)
        java.util.Arrays.fill(b.obj, 0)
        java.util.Arrays.fill(b.line, 0)
        val y0 = top - MARGIN
        val y1 = end + MARGIN - 1
        var any = false
        for ((oi, s) in seen.withIndex()) if (raster(b, s, k, oi + 1, y0, y1)) any = true
        if (any) for ((oi, s) in seen.withIndex()) if (s.s.lines.isNotEmpty()) guideLines(b, s.s, oi + 1, y0, y1)
        if (any) outlines(b)
        for (y in top until end) row(b, y, y - y0, px, any)
    }

    /** Which surface is nearest at every point of the band. True when there was one. */
    private fun raster(b: Band, o: Seen, k: Int, id: Int, y0: Int, y1: Int): Boolean {
        val v = o.view
        val idx = o.s.idx
        val sw = b.sw
        val inv = 1f / cam.focal
        val step = inv / ss
        var any = false
        val maxInv = 1f / SceneCam.NEAR
        for (n in o.start[k] until o.start[k + 1]) {
            val t = o.tris[n]
            val lo = o.yMin[t].toInt(); val hi = o.yMax[t].toInt()
            if (lo > y1 || hi < y0 || lo > hi) continue
            val a = idx[t * 3] * 3; val bb = idx[t * 3 + 1] * 3; val c = idx[t * 3 + 2] * 3
            val ax = v[a]; val ay = v[a + 1]; val az = v[a + 2]
            val bx = v[bb]; val by = v[bb + 1]; val bz = v[bb + 2]
            val cx = v[c]; val cy = v[c + 1]; val cz = v[c + 2]
            // Each corner's share at view point (X, Y, 1) is its edge's plane there; their sum gives the depth.
            // (From the edges, not the far corners: a small triangle far away would drown in rounding.)
            val ux = cx - bx; val uy = cy - by; val uz = cz - bz
            val vx = ax - cx; val vy = ay - cy; val vz = az - cz
            val wx = bx - ax; val wy = by - ay; val wz = bz - az
            val n0x = by * uz - bz * uy; val n0y = bz * ux - bx * uz; val n0z = bx * uy - by * ux
            val n1x = cy * vz - cz * vy; val n1y = cz * vx - cx * vz; val n1z = cx * vy - cy * vx
            val n2x = ay * wz - az * wy; val n2y = az * wx - ax * wz; val n2z = ax * wy - ay * wx
            val nx = wz * vy - wy * vz; val ny = wx * vz - wz * vx; val nz = wy * vx - wx * vy
            val det = ax * nx + ay * ny + az * nz
            if (det <= 1e-14f) continue
            val sx = nx / det; val sy = ny / det; val sz = nz / det
            // Neighbours overlap by a hair, so no gap shows between them.
            val hair = -det * 1e-4f
            val from = max(lo, y0); val to = min(hi, y1)
            val px0 = o.xMin[t] * ss; val px1 = o.xMax[t] * ss + ss - 1
            val x0 = (px0 + 0.5f) * step - cam.cx * inv
            for (yy in from * ss until (to + 1) * ss) {
                val yv = cam.cy * inv - (yy + 0.5f) * step
                var e0 = n0x * x0 + n0y * yv + n0z
                var e1 = n1x * x0 + n1y * yv + n1z
                var e2 = n2x * x0 + n2y * yv + n2z
                val d0 = n0x * step; val d1 = n1x * step; val d2 = n2x * step
                val base = sy * yv + sz
                var i = (yy - y0 * ss) * sw + px0
                for (x in px0..px1) {
                    if (e0 >= hair && e1 >= hair && e2 >= hair) {
                        val iz = sx * ((x + 0.5f) * step - cam.cx * inv) + base
                        if (iz > b.depth[i] && iz < maxInv) {
                            b.depth[i] = iz
                            b.tri[i] = t
                            b.obj[i] = id.toByte()
                            any = true
                        }
                    }
                    e0 += d0; e1 += d1; e2 += d2; i++
                }
            }
        }
        return any
    }

    /** Guide lines: how much of one covers each point, where the surface they lie on is the one seen. */
    private fun guideLines(b: Band, s: SceneSolid, id: Int, y0: Int, y1: Int) {
        val p = FloatArray(6)
        val l = s.lines
        val f = cam.focal
        val wide = max(0.55f, min(w, h) / 1000f * 0.95f)
        var i = 0
        var k = 0
        while (i < l.size) {
            cam.view(l[i], l[i + 1], l[i + 2], p, 0)
            cam.view(l[i + 3], l[i + 4], l[i + 5], p, 3)
            i += 6
            val kind = s.lineKind?.get(k)?.toInt() ?: 2
            k++
            if (p[2] < 0.1f || p[5] < 0.1f) continue
            val ax = (cam.cx + p[0] / p[2] * f) * ss; val ay = (cam.cy - p[1] / p[2] * f - y0) * ss
            val bx = (cam.cx + p[3] / p[5] * f) * ss; val by = (cam.cy - p[4] / p[5] * f - y0) * ss
            val half = (if (kind == 0) wide * 1.15f else wide) * ss
            val r = half + 1f
            val lo = max(0, floor(min(ay, by) - r).toInt()); val hi = min(b.sh - 1, ceil(max(ay, by) + r).toInt())
            if (lo > hi) continue
            val left = max(0, floor(min(ax, bx) - r).toInt()); val right = min(b.sw - 1, ceil(max(ax, bx) + r).toInt())
            val dx = bx - ax; val dy = by - ay
            val q = dx * dx + dy * dy
            val ia = 1f / p[2]; val ib = 1f / p[5]
            for (y in lo..hi) for (x in left..right) {
                val j = y * b.sw + x
                if (b.obj[j].toInt() != id) continue
                val qx = x + 0.5f - ax; val qy = y + 0.5f - ay
                val t = if (q < 1e-6f) 0f else ((qx * dx + qy * dy) / q).coerceIn(0f, 1f)
                val ex = qx - dx * t; val ey = qy - dy * t
                val d = sqrt(ex * ex + ey * ey)
                if (d > half + 0.5f) continue
                // On the far side of the body, or on a limb behind this one?
                val z = 1f / (ia + (ib - ia) * t)
                if (z > 1f / b.depth[j] + 0.008f) continue
                val cover = ((half + 0.5f - d).coerceIn(0f, 1f) * 255f).toInt()
                if (cover > (b.line[j].toInt() and 255)) b.line[j] = cover.toByte()
            }
        }
    }

    /** One row of finished pixels. */
    private fun row(b: Band, y: Int, by: Int, px: IntArray, any: Boolean) {
        val sw = b.sw
        val g = ground
        val n = ss * ss
        for (x in 0 until w) {
            val at = y * w + x
            var hits = 0
            val first = (by * ss) * sw + x * ss
            if (any) {
                if (b.filled(first)) hits++
                if (ss == 2) {
                    if (b.filled(first + 1)) hits++
                    if (b.filled(first + sw)) hits++
                    if (b.filled(first + sw + 1)) hits++
                }
            }
            // Under the objects: the ground's shadows and pools of light.
            if (hits < n && g != null) {
                val fx = (x + 0.5f) / gs; val fy = (y + 0.5f) / gs
                val ix = fx.toInt(); val iy = fy.toInt()
                val tx = fx - ix; val ty = fy - iy
                val q = (iy * gw + ix) * 4; val qd = q + gw * 4
                val a = lerp2(g, q, qd, 3, tx, ty)
                if (a > 0.002f) px[at] = over(px[at], lerp2(g, q, qd, 0, tx, ty), lerp2(g, q, qd, 1, tx, ty), lerp2(g, q, qd, 2, tx, ty), a)
            }
            if (hits == 0) continue
            var r = 0f; var gg = 0f; var bb = 0f
            val rgb = b.rgb
            if (ss == 1) {
                shade(b, first, x + 0.5f, y + 0.5f)
                r = rgb[0]; gg = rgb[1]; bb = rgb[2]
            } else {
                // All four points on the same stretch of surface: light it once.
                val i1 = first + 1; val i2 = first + sw; val i3 = i2 + 1
                val o = b.obj[first]
                val d0 = b.depth[first]
                val same = hits == 4 && b.obj[i1] == o && b.obj[i2] == o && b.obj[i3] == o &&
                    abs(b.depth[i1] - d0) < d0 * 0.004f && abs(b.depth[i2] - d0) < d0 * 0.004f && abs(b.depth[i3] - d0) < d0 * 0.004f &&
                    (b.line[first].toInt() or b.line[i1].toInt() or b.line[i2].toInt() or b.line[i3].toInt()) == 0 &&
                    (b.edge[first].toInt() or b.edge[i1].toInt() or b.edge[i2].toInt() or b.edge[i3].toInt()) == 0
                if (same) {
                    shade(b, first, x + 0.5f, y + 0.5f)
                    r = rgb[0]; gg = rgb[1]; bb = rgb[2]
                } else {
                    for (k in 0 until 4) {
                        val i = first + (k and 1) + (k shr 1) * sw
                        if (!b.filled(i)) continue
                        shade(b, i, x + 0.25f + 0.5f * (k and 1), y + 0.25f + 0.5f * (k shr 1))
                        r += rgb[0]; gg += rgb[1]; bb += rgb[2]
                    }
                    r /= hits; gg /= hits; bb /= hits
                }
            }
            val a = hits / n.toFloat()
            px[at] = over(px[at], r * a, gg * a, bb * a, a)
        }
    }

    /**
     * Marks the points outlines run through: thin and dark just inside
     * whatever ends in front of something else, and a wider one in the
     * accent colour right round the selected object.
     */
    private fun outlines(b: Band) {
        val sw = b.sw; val sh = b.sh
        java.util.Arrays.fill(b.edge, 0)
        for (y in 1 until sh - 1) for (i in y * sw + 1 until y * sw + sw - 1) {
            if (b.obj[i].toInt() == 0) continue
            val z = 1f / b.depth[i]
            if (behind(b, i + 1, i, z) || behind(b, i - 1, i, z) || behind(b, i + sw, i, z) || behind(b, i - sw, i, z)) b.edge[i] = 1
        }
        if (selected < 0) return
        val who = selected + 1
        val r = (min(w, h) / 700f).coerceIn(1f, MARGIN - 1f).times(ss).toInt().coerceAtLeast(1)
        // Spread the selected object's points sideways, then up and down.
        java.util.Arrays.fill(b.near, 0)
        var any = false
        for (y in 0 until sh) {
            var left = 0
            for (x in 0 until sw) {
                if (b.obj[y * sw + x].toInt() == who) { left = r + 1; any = true }
                if (left > 0) { b.near[y * sw + x] = 1; left-- }
            }
            left = 0
            for (x in sw - 1 downTo 0) {
                if (b.obj[y * sw + x].toInt() == who) left = r + 1
                if (left > 0) { b.near[y * sw + x] = 1; left-- }
            }
        }
        if (!any) return
        for (x in 0 until sw) {
            var since = r + 1
            for (y in 0 until sh) {
                val i = y * sw + x
                if (b.near[i].toInt() == 1) since = 0 else since++
                if (since <= r && b.obj[i].toInt() != who) b.edge[i] = 2
            }
            since = r + 1
            for (y in sh - 1 downTo 0) {
                val i = y * sw + x
                if (b.near[i].toInt() == 1) since = 0 else since++
                if (since <= r && b.obj[i].toInt() != who) b.edge[i] = 2
            }
        }
    }

    /** Whether point [j] shows something well behind what point [i] (at depth [z]) shows. */
    private fun behind(b: Band, j: Int, i: Int, z: Float): Boolean {
        if (b.obj[j].toInt() == 0) return true
        val q = 1f / b.depth[j]
        return q - z > (if (b.obj[j] == b.obj[i]) 0.045f else 0.004f)
    }

    /** Lights the surface seen at point [i] of the band, at picture point (x, y); the colour goes to rgb. */
    private fun shade(b: Band, i: Int, x: Float, y: Float) {
        if (b.edge[i].toInt() == 2) {
            b.rgb[0] = ((accent shr 16) and 255) / 255f; b.rgb[1] = ((accent shr 8) and 255) / 255f; b.rgb[2] = (accent and 255) / 255f
            return
        }
        val o = seen[b.obj[i] - 1]
        val s = o.s
        val t = b.tri[i] * 3
        val ia = s.idx[t]; val ib = s.idx[t + 1]; val ic = s.idx[t + 2]
        val v = o.view
        val a = ia * 3; val bb = ib * 3; val c = ic * 3
        val xv = (x - cam.cx) / cam.focal; val yv = (cam.cy - y) / cam.focal
        var l0 = (v[bb + 1] * v[c + 2] - v[bb + 2] * v[c + 1]) * xv + (v[bb + 2] * v[c] - v[bb] * v[c + 2]) * yv + (v[bb] * v[c + 1] - v[bb + 1] * v[c])
        var l1 = (v[c + 1] * v[a + 2] - v[c + 2] * v[a + 1]) * xv + (v[c + 2] * v[a] - v[c] * v[a + 2]) * yv + (v[c] * v[a + 1] - v[c + 1] * v[a])
        var l2 = (v[a + 1] * v[bb + 2] - v[a + 2] * v[bb + 1]) * xv + (v[a + 2] * v[bb] - v[a] * v[bb + 2]) * yv + (v[a] * v[bb + 1] - v[a + 1] * v[bb])
        if (l0 < 0f) l0 = 0f
        if (l1 < 0f) l1 = 0f
        if (l2 < 0f) l2 = 0f
        val sum = l0 + l1 + l2
        if (sum <= 0f) { l0 = 1f; l1 = 0f; l2 = 0f } else { l0 /= sum; l1 /= sum; l2 /= sum }
        val p = s.pos; val nn = s.nrm
        val px = l0 * p[a] + l1 * p[bb] + l2 * p[c]
        val py = l0 * p[a + 1] + l1 * p[bb + 1] + l2 * p[c + 1]
        val pz = l0 * p[a + 2] + l1 * p[bb + 2] + l2 * p[c + 2]
        var nx = l0 * nn[a] + l1 * nn[bb] + l2 * nn[c]
        var ny = l0 * nn[a + 1] + l1 * nn[bb + 1] + l2 * nn[c + 1]
        var nz = l0 * nn[a + 2] + l1 * nn[bb + 2] + l2 * nn[c + 2]
        val il = 1f / sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-9f)
        nx *= il; ny *= il; nz *= il
        val open = s.ao?.let { l0 * it[ia] + l1 * it[ib] + l2 * it[ic] } ?: 1f
        light(px, py, pz, nx, ny, nz, b.out, false)
        val sky = scene.ambient * SKY * (0.62f + 0.38f * ny) * open * open
        // Creases also keep out some of the lights' own light.
        val k = 0.35f + 0.65f * min(1f, open * 1.25f)
        val color = s.color
        var r = lin((color shr 16) and 255) * (b.out[0] * k + sky)
        var g = lin((color shr 8) and 255) * (b.out[1] * k + sky)
        var bl = lin(color and 255) * (b.out[2] * k + sky)
        r = srgb(shoulder(r)); g = srgb(shoulder(g)); bl = srgb(shoulder(bl))
        val line = (b.line[i].toInt() and 255) / 255f
        if (line > 0f) {
            val e = line * 0.72f
            r += (0.62f - r) * e; g += (0.17f - g) * e; bl += (0.13f - bl) * e
        }
        if (b.edge[i].toInt() == 1) {
            val e = if (ss == 2) 0.6f else 0.4f
            r += (0.15f - r) * e; g += (0.14f - g) * e; bl += (0.13f - bl) * e
        }
        b.rgb[0] = r; b.rgb[1] = g; b.rgb[2] = bl
    }

    companion object {
        /** How bright the sky is for an ambient of 1 (linear). */
        private const val SKY = 0.62f
        /** Rows a band also works out above and below itself, for the outlines. */
        private const val MARGIN = 4

        private val LIN = FloatArray(256) { i -> (i / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }.toFloat() }
        private val SRGB = FloatArray(4097) { i -> (i / 4096.0).let { if (it <= 0.0031308) it * 12.92 else 1.055 * it.pow(1 / 2.4) - 0.055 }.toFloat() }

        fun lin(v: Int): Float = LIN[v]
        fun srgb(v: Float): Float = SRGB[(v * 4096f).toInt().coerceIn(0, 4096)]

        /** Bright light rolls off towards white instead of being cut. */
        private fun shoulder(v: Float): Float = if (v <= 0.55f) v else 0.55f + 0.45f * (1f - 1f / (1f + (v - 0.55f) / 0.45f))

        private fun lerp2(g: FloatArray, a: Int, b: Int, c: Int, tx: Float, ty: Float): Float {
            val u = g[a + c] + (g[a + 4 + c] - g[a + c]) * tx
            val d = g[b + c] + (g[b + 4 + c] - g[b + c]) * tx
            return u + (d - u) * ty
        }

        /** A premultiplied colour (0..1) over a plain ARGB pixel. */
        private fun over(under: Int, r: Float, g: Float, b: Float, a: Float): Int {
            val ua = (under ushr 24) / 255f * (1f - a)
            val oa = a + ua
            if (oa <= 0f) return 0
            val k = 255f / oa
            val u = ua / 255f
            val rr = ((r + ((under shr 16) and 255) * u) * k + 0.5f).toInt().coerceIn(0, 255)
            val gg = ((g + ((under shr 8) and 255) * u) * k + 0.5f).toInt().coerceIn(0, 255)
            val bb = ((b + (under and 255) * u) * k + 0.5f).toInt().coerceIn(0, 255)
            return ((oa * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or (rr shl 16) or (gg shl 8) or bb
        }

        /** The nearest surface along a line from [from] towards [dir]: the object's number and how far, or null. */
        fun hit(solids: List<SceneSolid>, from: V3, dir: V3): Pair<Int, Float>? {
            var best = Float.MAX_VALUE
            var who = -1
            for ((oi, s) in solids.withIndex()) {
                // Past the ball round it?
                val m = s.middle - from
                val dl = dir.length()
                val off = m.without(dir * (1f / dl)).length()
                if (off > s.radius) continue
                var t = 0
                val p = s.pos
                while (t < s.idx.size) {
                    val a = s.idx[t] * 3; val b = s.idx[t + 1] * 3; val c = s.idx[t + 2] * 3
                    t += 3
                    val e1x = p[b] - p[a]; val e1y = p[b + 1] - p[a + 1]; val e1z = p[b + 2] - p[a + 2]
                    val e2x = p[c] - p[a]; val e2y = p[c + 1] - p[a + 1]; val e2z = p[c + 2] - p[a + 2]
                    val hx = dir.y * e2z - dir.z * e2y; val hy = dir.z * e2x - dir.x * e2z; val hz = dir.x * e2y - dir.y * e2x
                    val det = e1x * hx + e1y * hy + e1z * hz
                    if (det <= 1e-12f) continue // facing away
                    val sx = from.x - p[a]; val sy = from.y - p[a + 1]; val sz = from.z - p[a + 2]
                    val u = sx * hx + sy * hy + sz * hz
                    if (u < 0f || u > det) continue
                    val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x
                    val v = dir.x * qx + dir.y * qy + dir.z * qz
                    if (v < 0f || u + v > det) continue
                    val d = (e2x * qx + e2y * qy + e2z * qz) / det
                    if (d > 1e-4f && d < best) { best = d; who = oi }
                }
            }
            return if (who < 0) null else who to best
        }
    }
}
