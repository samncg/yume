package com.yume.app.engine

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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

    fun point(p: V3): V3 = V3(
        m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12], m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13], m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
    )

    fun dir(p: V3): V3 = V3(m[0] * p.x + m[4] * p.y + m[8] * p.z, m[1] * p.x + m[5] * p.y + m[9] * p.z, m[2] * p.x + m[6] * p.y + m[10] * p.z)

    val origin: V3 get() = V3(m[12], m[13], m[14])

    /** Only the turning. */
    fun rotation(): M4 = M4(m.copyOf()).also { it.m[12] = 0f; it.m[13] = 0f; it.m[14] = 0f }

    /** The inverse of a matrix that only turns, moves and evenly scales. */
    fun rigidInverse(): M4 {
        val s2 = m[0] * m[0] + m[1] * m[1] + m[2] * m[2]
        val r = M4()
        for (c in 0 until 3) for (rr in 0 until 3) r.m[c * 4 + rr] = m[rr * 4 + c] / s2
        for (rr in 0 until 3) r.m[12 + rr] = -(r.m[rr] * m[12] + r.m[4 + rr] * m[13] + r.m[8 + rr] * m[14])
        return r
    }

    /** The turning as three angles (degrees): about y, then x, then z, as rotY(a) rotX(b) rotZ(c). */
    fun eulerYXZ(): FloatArray {
        val sp = (-m[9]).coerceIn(-1f, 1f)
        val b = asin(sp)
        val a: Float
        val c: Float
        if (abs(sp) < 0.99995f) {
            a = atan2(m[8], m[10])
            c = atan2(m[1], m[5])
        } else {
            // Straight up or down: turn and roll are the same thing; call it turn.
            a = atan2(-m[2], m[0])
            c = 0f
        }
        val d = (180.0 / Math.PI).toFloat()
        return floatArrayOf(a * d, b * d, c * d)
    }

    companion object {
        fun translate(x: Float, y: Float, z: Float) = M4().also { it.m[12] = x; it.m[13] = y; it.m[14] = z }
        fun translate(p: V3) = translate(p.x, p.y, p.z)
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

        /** A turn of [rad] about the unit vector [a]. */
        fun about(a: V3, rad: Float): M4 {
            val c = cos(rad); val s = sin(rad); val t = 1f - c
            return M4().also {
                it.m[0] = t * a.x * a.x + c; it.m[1] = t * a.x * a.y + s * a.z; it.m[2] = t * a.x * a.z - s * a.y
                it.m[4] = t * a.x * a.y - s * a.z; it.m[5] = t * a.y * a.y + c; it.m[6] = t * a.y * a.z + s * a.x
                it.m[8] = t * a.x * a.z + s * a.y; it.m[9] = t * a.y * a.z - s * a.x; it.m[10] = t * a.z * a.z + c
            }
        }

        /** The shortest turn taking direction [a] to direction [b], at most [max] radians of it. */
        fun between(a: V3, b: V3, max: Float = 7f): M4 {
            val u = a.unit(); val v = b.unit()
            val c = u.cross(v)
            val l = c.length()
            val ang = atan2(l, u.dot(v))
            if (ang < 1e-5f) return M4()
            val axis = if (l > 1e-5f) c * (1f / l) else u.across()
            return about(axis, ang.coerceAtMost(max))
        }

        fun axes(x: V3, y: V3, z: V3) = M4().also {
            it.m[0] = x.x; it.m[1] = x.y; it.m[2] = x.z
            it.m[4] = y.x; it.m[5] = y.y; it.m[6] = y.z
            it.m[8] = z.x; it.m[9] = z.y; it.m[10] = z.z
        }
    }
}

/** A point or direction. */
internal data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = V3(x * k, y * k, z * k)
    operator fun unaryMinus() = V3(-x, -y, -z)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(dot(this))
    fun unit(): V3 { val l = length(); return if (l < 1e-9f) V3(0f, 1f, 0f) else this * (1f / l) }
    /** What is left of this after taking out its part along the unit vector [n]. */
    fun without(n: V3) = this - n * dot(n)
    /** Some unit vector square to this one. */
    fun across(): V3 = (if (abs(y) < 0.8f) V3(-z, 0f, x) else V3(0f, z, -y)).unit()
}

/**
 * A triangle mesh in its own space: positions and normals, three floats each
 * per vertex, and index triples, all facing out. [lines] are guide lines on
 * it, as pairs of points (six floats a piece).
 */
internal class Mesh(val pos: FloatArray, val nrm: FloatArray, val idx: IntArray, val lines: FloatArray = FloatArray(0)) {
    init {
        // Every triangle counter-clockwise from outside, whichever way it was listed.
        for (t in idx.indices step 3) {
            val a = idx[t] * 3; val b = idx[t + 1] * 3; val c = idx[t + 2] * 3
            val ux = pos[b] - pos[a]; val uy = pos[b + 1] - pos[a + 1]; val uz = pos[b + 2] - pos[a + 2]
            val vx = pos[c] - pos[a]; val vy = pos[c + 1] - pos[a + 1]; val vz = pos[c + 2] - pos[a + 2]
            val d = (uy * vz - uz * vy) * (nrm[a] + nrm[b] + nrm[c]) + (uz * vx - ux * vz) * (nrm[a + 1] + nrm[b + 1] + nrm[c + 1]) +
                (ux * vy - uy * vx) * (nrm[a + 2] + nrm[b + 2] + nrm[c + 2])
            if (d < 0f) { val q = idx[t + 1]; idx[t + 1] = idx[t + 2]; idx[t + 2] = q }
        }
    }
}

/** The simple shapes, each a metre across and standing on y = 0. */
internal object Meshes {
    private const val SEGS = 56

    /** A line through [n] + 1 points, as loose pieces. */
    private fun run(n: Int, at: (Float) -> FloatArray): FloatArray {
        val out = FloatArray(n * 6)
        for (i in 0 until n) {
            at(i / n.toFloat()).copyInto(out, i * 6)
            at((i + 1) / n.toFloat()).copyInto(out, i * 6 + 3)
        }
        return out
    }

    private fun sn(t: Float) = sin(2 * Math.PI * t).toFloat()
    private fun cs(t: Float) = cos(2 * Math.PI * t).toFloat()

    val ball: Mesh by lazy {
        val rings = 32
        val n = (rings + 1) * (SEGS + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3); val idx = IntArray(rings * SEGS * 6)
        var v = 0
        for (r in 0..rings) {
            val phi = Math.PI * r / rings
            for (s in 0..SEGS) {
                val t = s / SEGS.toFloat()
                val x = sin(phi).toFloat() * sn(t); val y = cos(phi).toFloat(); val z = sin(phi).toFloat() * cs(t)
                nrm[v] = x; nrm[v + 1] = y; nrm[v + 2] = z
                pos[v] = x * 0.5f; pos[v + 1] = y * 0.5f + 0.5f; pos[v + 2] = z * 0.5f
                v += 3
            }
        }
        var t = 0
        for (r in 0 until rings) for (s in 0 until SEGS) {
            val a = r * (SEGS + 1) + s
            val b = a + SEGS + 1
            idx[t++] = a; idx[t++] = b; idx[t++] = a + 1
            idx[t++] = a + 1; idx[t++] = b; idx[t++] = b + 1
        }
        // The equator, and two circles through the poles.
        Mesh(
            pos, nrm, idx,
            run(SEGS) { q -> floatArrayOf(sn(q) * 0.5f, 0.5f, cs(q) * 0.5f) } +
                run(SEGS) { q -> floatArrayOf(sn(q) * 0.5f, 0.5f + cs(q) * 0.5f, 0f) } +
                run(SEGS) { q -> floatArrayOf(0f, 0.5f + cs(q) * 0.5f, sn(q) * 0.5f) }
        )
    }

    val cube: Mesh by lazy {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        val faces = arrayOf(V3(1f, 0f, 0f), V3(-1f, 0f, 0f), V3(0f, 1f, 0f), V3(0f, -1f, 0f), V3(0f, 0f, 1f), V3(0f, 0f, -1f))
        for (n in faces) {
            // Two axes across the face.
            val u = if (abs(n.y) > 0.5f) V3(1f, 0f, 0f) else V3(0f, 1f, 0f)
            val v = n.cross(u)
            val base = pos.size / 3
            for ((a, b) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
                val p = (n + u * a + v * b) * 0.5f
                pos.add(p.x); pos.add(p.y + 0.5f); pos.add(p.z)
                nrm.add(n.x); nrm.add(n.y); nrm.add(n.z)
            }
            idx.add(base); idx.add(base + 1); idx.add(base + 2)
            idx.add(base); idx.add(base + 2); idx.add(base + 3)
        }
        // Round the middle, the three ways.
        val corners = arrayOf(-0.5f to -0.5f, 0.5f to -0.5f, 0.5f to 0.5f, -0.5f to 0.5f)
        fun loop(place: (Float, Float) -> FloatArray): FloatArray {
            var out = FloatArray(0)
            for (k in 0 until 4) {
                val (a0, b0) = corners[k]; val (a1, b1) = corners[(k + 1) % 4]
                out += run(8) { q -> place(a0 + (a1 - a0) * q, b0 + (b1 - b0) * q) }
            }
            return out
        }
        Mesh(
            pos.toFloatArray(), nrm.toFloatArray(), idx.toIntArray(),
            loop { a, b -> floatArrayOf(a, 0.5f, b) } + loop { a, b -> floatArrayOf(a, b + 0.5f, 0f) } + loop { a, b -> floatArrayOf(0f, a + 0.5f, b) }
        )
    }

    /** A cylinder (or, with [top] 0, a cone) of radius 0.5 from y = 0 to 1. */
    private fun lathe(top: Float): Mesh {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        val slope = 0.5f - top // radius lost over the height
        val nl = sqrt(1f + slope * slope)
        val rows = 8
        for (r in 0..rows) for (s in 0..SEGS) {
            val cx = sn(s / SEGS.toFloat()); val cz = cs(s / SEGS.toFloat())
            val y = r / rows.toFloat()
            val rad = 0.5f - slope * y
            pos.add(cx * rad); pos.add(y); pos.add(cz * rad)
            nrm.add(cx / nl); nrm.add(slope / nl); nrm.add(cz / nl)
        }
        for (r in 0 until rows) for (s in 0 until SEGS) {
            val a = r * (SEGS + 1) + s
            val b = a + SEGS + 1
            idx.add(a); idx.add(a + 1); idx.add(b)
            if (top > 0f || r < rows - 1) { idx.add(a + 1); idx.add(b + 1); idx.add(b) }
        }
        // The flat ends.
        fun cap(y: Float, r: Float, ny: Float) {
            if (r <= 0f) return
            val c = pos.size / 3
            pos.add(0f); pos.add(y); pos.add(0f); nrm.add(0f); nrm.add(ny); nrm.add(0f)
            for (s in 0..SEGS) {
                pos.add(sn(s / SEGS.toFloat()) * r); pos.add(y); pos.add(cs(s / SEGS.toFloat()) * r)
                nrm.add(0f); nrm.add(ny); nrm.add(0f)
            }
            for (s in 0 until SEGS) { idx.add(c); idx.add(c + 1 + s); idx.add(c + 2 + s) }
        }
        cap(0f, 0.5f, -1f)
        cap(1f, top, 1f)
        // Round the middle, four lines up the side, and a cross on each end.
        val mid = 0.5f - slope * 0.5f
        fun side(dx: Float, dz: Float) = run(8) { q -> floatArrayOf(dx * (0.5f - slope * q), q, dz * (0.5f - slope * q)) }
        var lines = run(SEGS) { q -> floatArrayOf(sn(q) * mid, 0.5f, cs(q) * mid) } + side(1f, 0f) + side(-1f, 0f) + side(0f, 1f) + side(0f, -1f)
        for ((y, r) in if (top > 0f) listOf(0f to 0.5f, 1f to top) else listOf(0f to 0.5f)) {
            lines += run(4) { q -> floatArrayOf(-r + 2 * r * q, y, 0f) } + run(4) { q -> floatArrayOf(0f, y, -r + 2 * r * q) }
        }
        return Mesh(pos.toFloatArray(), nrm.toFloatArray(), idx.toIntArray(), lines)
    }

    val cylinder: Mesh by lazy { lathe(0.5f) }
    val cone: Mesh by lazy { lathe(0f) }

    fun of(s: Shape3D): Mesh = when (s) {
        Shape3D.Cube -> cube
        Shape3D.Cylinder -> cylinder
        Shape3D.Cone -> cone
        else -> ball
    }
}
