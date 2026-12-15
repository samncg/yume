package com.yume.app.engine

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** What a 3D object is. */
enum class Shape3D(val label: String) {
    Figure("Figure"), Cube("Cube"), Sphere("Sphere"), Cylinder("Cylinder"), Cone("Cone")
}

/**
 * The figure's joints, parent first. [offset] is where the joint sits on its
 * parent (metres, figure facing +z, its left at +x); [down] marks limbs that
 * hang down from their joint (so "bend" always swings the far end forwards).
 */
enum class Joint(val label: String, val parent: Int, val ox: Float, val oy: Float, val oz: Float, val down: Boolean) {
    Pelvis("Hips", -1, 0f, 0.95f, 0f, false),
    Chest("Body", 0, 0f, 0.10f, 0f, false),
    Neck("Neck", 1, 0f, 0.40f, 0f, false),
    Head("Head", 2, 0f, 0.08f, 0f, false),
    ShoulderL("Left upper arm", 1, 0.185f, 0.36f, 0f, true),
    ElbowL("Left forearm", 4, 0f, -0.29f, 0f, true),
    HandL("Left hand", 5, 0f, -0.25f, 0f, true),
    ShoulderR("Right upper arm", 1, -0.185f, 0.36f, 0f, true),
    ElbowR("Right forearm", 7, 0f, -0.29f, 0f, true),
    HandR("Right hand", 8, 0f, -0.25f, 0f, true),
    HipL("Left thigh", 0, 0.09f, -0.05f, 0f, true),
    KneeL("Left shin", 10, 0f, -0.43f, 0f, true),
    FootL("Left foot", 11, 0f, -0.40f, 0f, true),
    HipR("Right thigh", 0, -0.09f, -0.05f, 0f, true),
    KneeR("Right shin", 13, 0f, -0.43f, 0f, true),
    FootR("Right foot", 14, 0f, -0.40f, 0f, true);

    companion object {
        /** Pose values per joint: bend, turn, tilt (degrees). */
        const val PER = 3
        /** After the joints: how far the hips are raised or lowered (metres). */
        val ROOT_Y = entries.size * PER
        val POSE_SIZE = ROOT_Y + 1
    }
}

/** Named poses for the figure. */
object Poses {
    private fun pose(vararg values: Pair<Joint, Triple<Float, Float, Float>>, rootY: Float = 0f): FloatArray {
        val p = FloatArray(Joint.POSE_SIZE)
        for ((j, v) in values) {
            p[j.ordinal * Joint.PER] = v.first
            p[j.ordinal * Joint.PER + 1] = v.second
            p[j.ordinal * Joint.PER + 2] = v.third
        }
        p[Joint.ROOT_Y] = rootY
        return p
    }

    private fun b(bend: Float, turn: Float = 0f, tilt: Float = 0f) = Triple(bend, turn, tilt)

    val all: List<Pair<String, FloatArray>> = listOf(
        "Stand" to pose(
            Joint.ShoulderL to b(0f, 0f, 9f), Joint.ShoulderR to b(0f, 0f, -9f),
            Joint.ElbowL to b(10f), Joint.ElbowR to b(10f)
        ),
        "T-pose" to pose(Joint.ShoulderL to b(0f, 0f, 88f), Joint.ShoulderR to b(0f, 0f, -88f)),
        "Walk" to pose(
            Joint.Chest to b(3f, 6f), Joint.HipL to b(24f), Joint.KneeL to b(-8f), Joint.FootL to b(-8f),
            Joint.HipR to b(-18f), Joint.KneeR to b(-28f), Joint.FootR to b(10f),
            Joint.ShoulderL to b(-20f, 0f, 6f), Joint.ElbowL to b(12f), Joint.ShoulderR to b(22f, 0f, -6f), Joint.ElbowR to b(25f),
            rootY = -0.02f
        ),
        "Run" to pose(
            Joint.Pelvis to b(10f), Joint.Chest to b(12f, 8f), Joint.Head to b(-14f),
            Joint.HipL to b(60f), Joint.KneeL to b(-70f), Joint.FootL to b(10f),
            Joint.HipR to b(-28f), Joint.KneeR to b(-95f), Joint.FootR to b(20f),
            Joint.ShoulderL to b(-45f, 0f, 8f), Joint.ElbowL to b(95f), Joint.ShoulderR to b(55f, 0f, -8f), Joint.ElbowR to b(95f),
            rootY = -0.06f
        ),
        "Sit" to pose(
            Joint.HipL to b(88f, 0f, 4f), Joint.KneeL to b(-88f), Joint.HipR to b(88f, 0f, -4f), Joint.KneeR to b(-88f),
            Joint.ShoulderL to b(22f, 0f, 6f), Joint.ElbowL to b(45f), Joint.ShoulderR to b(22f, 0f, -6f), Joint.ElbowR to b(45f),
            rootY = -0.42f
        ),
        "Jump" to pose(
            Joint.Chest to b(-6f), Joint.Head to b(-10f),
            Joint.HipL to b(70f), Joint.KneeL to b(-110f), Joint.HipR to b(25f), Joint.KneeR to b(-60f), Joint.FootR to b(-20f),
            Joint.ShoulderL to b(0f, 0f, 155f), Joint.ElbowL to b(10f), Joint.ShoulderR to b(0f, 0f, -155f), Joint.ElbowR to b(10f),
            rootY = 0.28f
        ),
        "Reach" to pose(
            Joint.Chest to b(0f, 0f, 8f), Joint.Head to b(-18f),
            Joint.ShoulderR to b(165f, 0f, -5f), Joint.ElbowR to b(8f), Joint.ShoulderL to b(0f, 0f, 12f), Joint.ElbowL to b(15f)
        ),
        "Kneel" to pose(
            Joint.HipL to b(88f), Joint.KneeL to b(-88f), Joint.HipR to b(0f), Joint.KneeR to b(-88f), Joint.FootR to b(-50f),
            Joint.ShoulderL to b(15f, 0f, 8f), Joint.ElbowL to b(40f), Joint.ShoulderR to b(10f, 0f, -8f), Joint.ElbowR to b(20f),
            rootY = -0.41f
        ),
        "Think" to pose(
            Joint.Head to b(12f, 0f, 8f), Joint.Chest to b(4f),
            Joint.ShoulderR to b(40f, 0f, -12f), Joint.ElbowR to b(140f, 0f, 0f), Joint.HandR to b(-20f),
            Joint.ShoulderL to b(20f, 0f, 20f), Joint.ElbowL to b(100f, 40f), Joint.HipL to b(4f), Joint.HipR to b(-4f)
        )
    )

    fun named(name: String): FloatArray = (all.firstOrNull { it.first == name } ?: all.first()).second.copyOf()
}

/** One thing in the scene: where it stands, how it is turned and sized, its colour, and (a figure) its pose. */
data class Object3D(
    val shape: Shape3D,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    /** Turned about the vertical, then tipped forwards, then rolled (degrees). */
    val turn: Float = 0f,
    val tip: Float = 0f,
    val roll: Float = 0f,
    /** Size: the figure's height in metres, a shape's width / height / depth. */
    val sx: Float = 1f,
    val sy: Float = 1f,
    val sz: Float = 1f,
    val color: Int = 0xFFD8CFC4.toInt(),
    val pose: FloatArray? = null
) {
    override fun equals(other: Any?): Boolean = other is Object3D && other.shape == shape && other.x == x && other.y == y && other.z == z &&
        other.turn == turn && other.tip == tip && other.roll == roll && other.sx == sx && other.sy == sy && other.sz == sz &&
        other.color == color && (other.pose?.contentEquals(pose) ?: (pose == null))

    override fun hashCode(): Int = shape.hashCode() * 31 + x.hashCode() * 17 + z.hashCode() + (pose?.contentHashCode() ?: 0)
}

/**
 * A 3D reference scene drawn over the canvas: a camera orbiting a point,
 * a light, objects, and a perspective grid on the ground. Immutable: every
 * change makes a new scene.
 */
data class Scene3D(
    val objects: List<Object3D> = emptyList(),
    /** Camera: degrees around the target and above the ground, distance (m), lens angle (degrees, vertical). */
    val yaw: Float = 20f,
    val pitch: Float = 12f,
    val distance: Float = 4.2f,
    val fov: Float = 40f,
    val targetX: Float = 0f,
    val targetY: Float = 0.9f,
    val targetZ: Float = 0f,
    /** Light: degrees around and above. */
    val lightTurn: Float = 40f,
    val lightHeight: Float = 50f,
    val shadows: Boolean = true,
    val grid: Boolean = true,
    /** Grid spacing, metres. */
    val gridSize: Float = 0.5f,
    val horizon: Boolean = true,
    /** Drawn over the canvas (off until the 3D panel puts something in it). */
    val visible: Boolean = false,
    val opacity: Float = 0.85f
) {
    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("yaw", yaw.toDouble()); put("pitch", pitch.toDouble()); put("distance", distance.toDouble()); put("fov", fov.toDouble())
        put("tx", targetX.toDouble()); put("ty", targetY.toDouble()); put("tz", targetZ.toDouble())
        put("lightTurn", lightTurn.toDouble()); put("lightHeight", lightHeight.toDouble())
        put("shadows", shadows); put("grid", grid); put("gridSize", gridSize.toDouble()); put("horizon", horizon)
        put("visible", visible); put("opacity", opacity.toDouble())
        put("objects", org.json.JSONArray().apply {
            for (o in objects) put(org.json.JSONObject().apply {
                put("shape", o.shape.name)
                put("x", o.x.toDouble()); put("y", o.y.toDouble()); put("z", o.z.toDouble())
                put("turn", o.turn.toDouble()); put("tip", o.tip.toDouble()); put("roll", o.roll.toDouble())
                put("sx", o.sx.toDouble()); put("sy", o.sy.toDouble()); put("sz", o.sz.toDouble())
                put("color", o.color)
                o.pose?.let { p -> put("pose", org.json.JSONArray().apply { for (v in p) put(v.toDouble()) }) }
            })
        })
    }

    companion object {
        fun fromJson(o: org.json.JSONObject?): Scene3D? {
            if (o == null) return null
            fun f(key: String, def: Float) = o.optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def
            val objs = ArrayList<Object3D>()
            val arr = o.optJSONArray("objects")
            if (arr != null) for (i in 0 until minOf(arr.length(), MAX_OBJECTS)) {
                val j = arr.optJSONObject(i) ?: continue
                val shape = runCatching { Shape3D.valueOf(j.optString("shape")) }.getOrNull() ?: continue
                fun g(key: String, def: Float) = j.optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def
                val pa = j.optJSONArray("pose")
                val pose = if (shape == Shape3D.Figure) FloatArray(Joint.POSE_SIZE) { k ->
                    if (pa != null && k < pa.length()) pa.optDouble(k, 0.0).toFloat().takeIf { it.isFinite() } ?: 0f else 0f
                } else null
                objs.add(
                    Object3D(
                        shape, g("x", 0f), g("y", 0f), g("z", 0f), g("turn", 0f), g("tip", 0f), g("roll", 0f),
                        g("sx", 1f).coerceIn(0.05f, 20f), g("sy", 1f).coerceIn(0.05f, 20f), g("sz", 1f).coerceIn(0.05f, 20f),
                        j.optInt("color", 0xFFD8CFC4.toInt()), pose
                    )
                )
            }
            return Scene3D(
                objs, f("yaw", 20f), f("pitch", 12f).coerceIn(-89f, 89f), f("distance", 4.2f).coerceIn(0.3f, 100f), f("fov", 40f).coerceIn(10f, 120f),
                f("tx", 0f), f("ty", 0.9f), f("tz", 0f), f("lightTurn", 40f), f("lightHeight", 50f).coerceIn(5f, 90f),
                o.optBoolean("shadows", true), o.optBoolean("grid", true), f("gridSize", 0.5f).coerceIn(0.05f, 10f),
                o.optBoolean("horizon", true), o.optBoolean("visible", true), f("opacity", 0.85f).coerceIn(0.05f, 1f)
            )
        }

        const val MAX_OBJECTS = 24

        /** A new object of [shape], standing on the ground at ([x], [z]). */
        fun create(shape: Shape3D, x: Float = 0f, z: Float = 0f): Object3D = when (shape) {
            Shape3D.Figure -> Object3D(shape, x, 0f, z, sx = 1.75f, sy = 1.75f, sz = 1.75f, pose = Poses.named("Stand"))
            Shape3D.Cube -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.6f, sz = 0.6f, color = 0xFFC9D3DE.toInt())
            Shape3D.Sphere -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.6f, sz = 0.6f, color = 0xFFE2C9C2.toInt())
            Shape3D.Cylinder -> Object3D(shape, x, 0f, z, sx = 0.5f, sy = 0.9f, sz = 0.5f, color = 0xFFCFDCC8.toInt())
            Shape3D.Cone -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.8f, sz = 0.6f, color = 0xFFE3D7B5.toInt())
        }
    }
}

/** A 4 x 4 matrix, column-major like OpenGL, for the few transforms a scene needs. */
internal class M4(val m: FloatArray = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }) {
    fun times(o: M4): M4 {
        val r = FloatArray(16)
        for (c in 0 until 4) for (rr in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += m[k * 4 + rr] * o.m[c * 4 + k]
            r[c * 4 + rr] = s
        }
        return M4(r)
    }

    fun point(x: Float, y: Float, z: Float, out: FloatArray, at: Int = 0) {
        out[at] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[at + 1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[at + 2] = m[2] * x + m[6] * y + m[10] * z + m[14]
    }

    /** A direction (no translation), not normalised. */
    fun dir(x: Float, y: Float, z: Float, out: FloatArray, at: Int = 0) {
        out[at] = m[0] * x + m[4] * y + m[8] * z
        out[at + 1] = m[1] * x + m[5] * y + m[9] * z
        out[at + 2] = m[2] * x + m[6] * y + m[10] * z
    }

    companion object {
        fun translate(x: Float, y: Float, z: Float) = M4().also { it.m[12] = x; it.m[13] = y; it.m[14] = z }
        fun scale(x: Float, y: Float, z: Float) = M4().also { it.m[0] = x; it.m[5] = y; it.m[10] = z }
        fun rotX(deg: Float): M4 {
            val r = Math.toRadians(deg.toDouble()); val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return M4().also { it.m[5] = c; it.m[6] = s; it.m[9] = -s; it.m[10] = c }
        }
        fun rotY(deg: Float): M4 {
            val r = Math.toRadians(deg.toDouble()); val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return M4().also { it.m[0] = c; it.m[2] = -s; it.m[8] = s; it.m[10] = c }
        }
        fun rotZ(deg: Float): M4 {
            val r = Math.toRadians(deg.toDouble()); val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return M4().also { it.m[0] = c; it.m[1] = s; it.m[4] = -s; it.m[5] = c }
        }
    }
}

/** A triangle mesh in its own space: positions and normals, three floats each per vertex, and index triples. */
internal class Mesh(val pos: FloatArray, val nrm: FloatArray, val idx: IntArray)

internal object Meshes {
    /** A unit sphere (radius 1) as latitude rings. */
    val sphere: Mesh by lazy { sphere(14, 20) }

    fun sphere(rings: Int, segs: Int): Mesh {
        val pos = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (r in 0..rings) {
            val phi = Math.PI * r / rings
            for (s in 0..segs) {
                val th = 2 * Math.PI * s / segs
                pos.add((sin(phi) * sin(th)).toFloat()); pos.add(cos(phi).toFloat()); pos.add((sin(phi) * cos(th)).toFloat())
            }
        }
        for (r in 0 until rings) for (s in 0 until segs) {
            val a = r * (segs + 1) + s
            val b = a + segs + 1
            idx.add(a); idx.add(b); idx.add(a + 1)
            idx.add(a + 1); idx.add(b); idx.add(b + 1)
        }
        val p = pos.toFloatArray()
        return Mesh(p, p.copyOf(), idx.toIntArray())
    }

    /** A cube from -0.5 to 0.5, standing on y = 0 (so it rests on the ground). */
    val cube: Mesh by lazy {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        val faces = arrayOf(
            floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f)
        )
        for (n in faces) {
            // Two axes across the face.
            val u = if (abs(n[1]) > 0.5f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
            val v = floatArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
            val base = pos.size / 3
            for ((a, b) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
                pos.add(0.5f * (n[0] + a * u[0] + b * v[0])); pos.add(0.5f * (n[1] + a * u[1] + b * v[1]) + 0.5f); pos.add(0.5f * (n[2] + a * u[2] + b * v[2]))
                nrm.add(n[0]); nrm.add(n[1]); nrm.add(n[2])
            }
            idx.add(base); idx.add(base + 1); idx.add(base + 2)
            idx.add(base); idx.add(base + 2); idx.add(base + 3)
        }
        Mesh(pos.toFloatArray(), nrm.toFloatArray(), idx.toIntArray())
    }

    /** A cylinder (or, with [top] 0, a cone) of radius 0.5 from y = 0 to 1. */
    fun lathe(top: Float, segs: Int = 24): Mesh {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        val slope = 0.5f - top // radius lost over the height
        val nl = sqrt(1f + slope * slope)
        for (s in 0..segs) {
            val th = 2 * Math.PI * s / segs
            val cx = sin(th).toFloat(); val cz = cos(th).toFloat()
            pos.add(cx * 0.5f); pos.add(0f); pos.add(cz * 0.5f)
            nrm.add(cx / nl); nrm.add(slope / nl); nrm.add(cz / nl)
            pos.add(cx * top); pos.add(1f); pos.add(cz * top)
            nrm.add(cx / nl); nrm.add(slope / nl); nrm.add(cz / nl)
        }
        for (s in 0 until segs) {
            val a = s * 2
            idx.add(a); idx.add(a + 2); idx.add(a + 1)
            idx.add(a + 1); idx.add(a + 2); idx.add(a + 3)
        }
        // Caps.
        fun cap(y: Float, r: Float, ny: Float) {
            if (r <= 0f) return
            val c = pos.size / 3
            pos.add(0f); pos.add(y); pos.add(0f); nrm.add(0f); nrm.add(ny); nrm.add(0f)
            for (s in 0..segs) {
                val th = 2 * Math.PI * s / segs
                pos.add(sin(th).toFloat() * r); pos.add(y); pos.add(cos(th).toFloat() * r)
                nrm.add(0f); nrm.add(ny); nrm.add(0f)
            }
            for (s in 0 until segs) {
                if (ny > 0) { idx.add(c); idx.add(c + 1 + s); idx.add(c + 2 + s) } else { idx.add(c); idx.add(c + 2 + s); idx.add(c + 1 + s) }
            }
        }
        cap(0f, 0.5f, -1f)
        cap(1f, top, 1f)
        return Mesh(pos.toFloatArray(), nrm.toFloatArray(), idx.toIntArray())
    }

    /** A small sphere for body parts (scaled into ellipsoids). */
    val partSphere: Mesh by lazy { sphere(10, 16) }

    private val capsules = HashMap<Triple<Float, Float, Float>, Mesh>()

    /**
     * A tapered capsule hanging down from y = 0: radius [r1] at the top,
     * [r2] at y = -[len], rounded at both ends. For limbs.
     */
    fun capsule(r1: Float, r2: Float, len: Float): Mesh = synchronized(capsules) {
        capsules.getOrPut(Triple(r1, r2, len)) {
            val segs = 14
            // The profile, top to bottom: (radius, y, normal x, normal y).
            val prof = ArrayList<FloatArray>()
            val slope = (r1 - r2) / len.coerceAtLeast(1e-4f)
            val side = kotlin.math.atan(slope.toDouble())
            for (i in 0..4) {
                val a = Math.PI / 2 * i / 4 // 0 at the top pole, 90 degrees at the side
                val aa = a.coerceAtMost(Math.PI / 2 - side)
                prof.add(floatArrayOf((r1 * sin(aa)).toFloat(), (r1 * cos(aa)).toFloat(), sin(aa).toFloat(), cos(aa).toFloat()))
            }
            for (i in 0..4) {
                val a = Math.PI / 2 - side + (Math.PI / 2 + side) * i / 4 // down to the bottom pole
                prof.add(floatArrayOf((r2 * sin(a)).toFloat(), (-len + r2 * cos(a)).toFloat(), sin(a).toFloat(), cos(a).toFloat()))
            }
            val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
            for (pr in prof) for (sg in 0..segs) {
                val th = 2 * Math.PI * sg / segs
                val cx = sin(th).toFloat(); val cz = cos(th).toFloat()
                pos.add(pr[0] * cx); pos.add(pr[1]); pos.add(pr[0] * cz)
                nrm.add(pr[2] * cx); nrm.add(pr[3]); nrm.add(pr[2] * cz)
            }
            for (r in 0 until prof.size - 1) for (sg in 0 until segs) {
                val a0 = r * (segs + 1) + sg
                val b0 = a0 + segs + 1
                idx.add(a0); idx.add(b0); idx.add(a0 + 1)
                idx.add(a0 + 1); idx.add(b0); idx.add(b0 + 1)
            }
            Mesh(pos.toFloatArray(), nrm.toFloatArray(), idx.toIntArray())
        }
    }

    val cylinder: Mesh by lazy { lathe(0.5f) }
    val cone: Mesh by lazy { lathe(0f) }
    /** Spheres sit on the ground too: centre at y = 0.5. */
    val ball: Mesh by lazy {
        val s = sphere(18, 28)
        val p = s.pos.copyOf()
        for (i in p.indices step 3) { p[i] *= 0.5f; p[i + 1] = p[i + 1] * 0.5f + 0.5f; p[i + 2] *= 0.5f }
        Mesh(p, s.nrm, s.idx)
    }
}

/**
 * The figure's body parts: which joint each follows, its mesh, and where it
 * sits in that joint's space. Proportions about 7.5 heads tall; the face
 * (nose, jaw, ears) shows which way the head turns, the hands have a palm,
 * fingers and a thumb, the feet a heel and toes.
 */
internal object Body {
    class Part(val joint: Int, val mesh: Mesh, val local: M4, val sx: Float, val sy: Float, val sz: Float)

    private fun ell(j: Joint, cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, rotX: Float = 0f, rotZ: Float = 0f) =
        Part(j.ordinal, Meshes.partSphere, M4.translate(cx, cy, cz).times(M4.rotX(rotX)).times(M4.rotZ(rotZ)).times(M4.scale(rx, ry, rz)), rx, ry, rz)

    private fun cap(j: Joint, r1: Float, r2: Float, len: Float, ox: Float = 0f, oy: Float = 0f, oz: Float = 0f, rotX: Float = 0f, rotZ: Float = 0f) =
        Part(j.ordinal, Meshes.capsule(r1, r2, len), M4.translate(ox, oy, oz).times(M4.rotX(rotX)).times(M4.rotZ(rotZ)), 1f, 1f, 1f)

    /** One side's limb parts; [m] is 1 for the figure's left (+x), -1 for its right. */
    private fun side(m: Float, shoulder: Joint, elbow: Joint, hand: Joint, hip: Joint, knee: Joint, foot: Joint): List<Part> = listOf(
        // Arm.
        ell(shoulder, 0f, -0.015f, 0f, 0.056f, 0.064f, 0.058f),
        cap(shoulder, 0.048f, 0.040f, 0.26f, oy = -0.02f),
        ell(shoulder, 0f, -0.13f, -0.005f, 0.052f, 0.10f, 0.048f),
        ell(elbow, 0f, 0f, 0f, 0.040f, 0.040f, 0.040f),
        cap(elbow, 0.042f, 0.029f, 0.22f, oy = -0.01f),
        ell(elbow, 0f, -0.07f, 0.006f, 0.046f, 0.085f, 0.042f),
        // Hand: palm towards the body, thumb forwards.
        ell(hand, 0f, -0.05f, 0.002f, 0.020f, 0.055f, 0.043f),
        ell(hand, 0f, -0.125f, 0.004f, 0.016f, 0.048f, 0.039f),
        cap(hand, 0.012f, 0.010f, 0.052f, ox = -0.004f * m, oy = -0.022f, oz = 0.03f, rotX = -38f),
        // Leg.
        cap(hip, 0.086f, 0.056f, 0.40f, oy = 0.01f),
        ell(hip, 0f, -0.15f, 0.022f, 0.074f, 0.15f, 0.068f),
        ell(knee, 0f, 0f, 0.036f, 0.036f, 0.042f, 0.026f),
        cap(knee, 0.052f, 0.034f, 0.36f, oy = -0.01f),
        ell(knee, 0f, -0.13f, -0.026f, 0.050f, 0.105f, 0.050f),
        // Foot: ankle, heel, foot and toes.
        ell(foot, 0f, 0f, 0f, 0.034f, 0.034f, 0.034f),
        ell(foot, 0f, -0.04f, -0.018f, 0.036f, 0.034f, 0.045f),
        ell(foot, 0f, -0.048f, 0.06f, 0.043f, 0.028f, 0.10f),
        ell(foot, 0f, -0.057f, 0.145f, 0.040f, 0.019f, 0.042f)
    )

    val parts: List<Part> = listOf(
        // Hips and seat.
        ell(Joint.Pelvis, 0f, -0.005f, 0f, 0.15f, 0.105f, 0.105f),
        ell(Joint.Pelvis, 0f, -0.05f, -0.04f, 0.14f, 0.085f, 0.075f),
        // Waist, ribcage, chest and the top of the back.
        ell(Joint.Chest, 0f, 0.09f, 0f, 0.137f, 0.128f, 0.098f),
        ell(Joint.Chest, 0f, 0.26f, 0.004f, 0.158f, 0.155f, 0.106f),
        ell(Joint.Chest, 0f, 0.295f, 0.034f, 0.145f, 0.08f, 0.083f),
        ell(Joint.Chest, 0f, 0.35f, -0.02f, 0.16f, 0.055f, 0.078f),
        // Neck and head: skull, jaw, nose, ears.
        cap(Joint.Neck, 0.048f, 0.055f, 0.10f, oy = 0.10f),
        ell(Joint.Head, 0f, 0.125f, -0.006f, 0.084f, 0.104f, 0.10f),
        ell(Joint.Head, 0f, 0.058f, 0.03f, 0.066f, 0.068f, 0.072f),
        ell(Joint.Head, 0f, 0.088f, 0.094f, 0.011f, 0.019f, 0.016f, rotX = -12f),
        ell(Joint.Head, 0.085f, 0.10f, -0.004f, 0.012f, 0.03f, 0.02f),
        ell(Joint.Head, -0.085f, 0.10f, -0.004f, 0.012f, 0.03f, 0.02f)
    ) + side(1f, Joint.ShoulderL, Joint.ElbowL, Joint.HandL, Joint.HipL, Joint.KneeL, Joint.FootL) +
        side(-1f, Joint.ShoulderR, Joint.ElbowR, Joint.HandR, Joint.HipR, Joint.KneeR, Joint.FootR)

    /** Each joint's place in the figure's own space (standing 1.75 m tall), posed. */
    fun jointMatrices(pose: FloatArray?): Array<M4> {
        val out = arrayOfNulls<M4>(Joint.entries.size)
        val rootY = pose?.getOrNull(Joint.ROOT_Y) ?: 0f
        for (j in Joint.entries) {
            val i = j.ordinal
            val bend = pose?.getOrNull(i * Joint.PER) ?: 0f
            val turn = pose?.getOrNull(i * Joint.PER + 1) ?: 0f
            val tilt = pose?.getOrNull(i * Joint.PER + 2) ?: 0f
            // "Bend" swings the far end forwards and "tilt" towards the figure's left, up or down the limb.
            val local = M4.rotY(turn).times(M4.rotX(if (j.down) -bend else bend)).times(M4.rotZ(if (j.down) tilt else -tilt))
            val place = M4.translate(j.ox, j.oy + if (j.parent < 0) rootY else 0f, j.oz).times(local)
            out[i] = if (j.parent < 0) place else out[j.parent]!!.times(place)
        }
        @Suppress("UNCHECKED_CAST")
        return out as Array<M4>
    }
}
