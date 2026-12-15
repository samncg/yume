package com.yume.app.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Spreads a loop over the processor's cores (3D drawing only; low priority threads of its own). */
internal object Par {
    val threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
    private val pool by lazy {
        Executors.newFixedThreadPool(max(1, threads - 1)) { r -> Thread(r, "yume-3d").apply { isDaemon = true } }
    }

    /** Set on threads already inside a spread loop: one within it just runs (waiting there for more threads could wait for ever). */
    private val inside = ThreadLocal<Boolean>()

    /** Runs [job] for 0 until [n], as many at once as there are cores; returns when all are done. */
    fun each(n: Int, job: (Int) -> Unit) {
        if (n <= 1 || threads == 1 || inside.get() == true) {
            for (i in 0 until n) job(i)
            return
        }
        val next = AtomicInteger(0)
        val helpers = min(threads - 1, n - 1)
        val done = CountDownLatch(helpers)
        var failed: Throwable? = null
        val work = {
            inside.set(true)
            while (true) {
                val i = next.getAndIncrement()
                if (i >= n) break
                try { job(i) } catch (t: Throwable) { failed = t }
            }
            inside.set(false)
        }
        for (h in 0 until helpers) pool.execute { try { work() } finally { done.countDown() } }
        work()
        done.await()
        failed?.let { throw it }
    }

    /** Runs [job] over [n] items in runs of at least [grain]. */
    fun ranges(n: Int, grain: Int, job: (Int, Int) -> Unit) {
        val parts = (n / max(1, grain)).coerceIn(1, threads * 2)
        each(parts) { k -> job((n.toLong() * k / parts).toInt(), (n.toLong() * (k + 1) / parts).toInt()) }
    }
}

/**
 * The figure's skeleton: where every joint is for a pose, and the bones the
 * skin follows. There are more bones than joints: the collar bones lift
 * with the arms by themselves, twisting an arm or a thigh is spread along it
 * (each is two bones), and the fingers have three bones each. Bone numbers
 * and places match tools/figure (Rig.java, Sculpt.java).
 */
internal object FigureRig {
    const val HEIGHT = 1.75f
    const val BONES = 57
    private const val LEFT = 5
    private const val SIDE = 26
    private const val CLAV = 0
    private const val ARM = 1
    private const val FORE = 3
    private const val HAND = 5
    private const val FINGER = 6
    private const val THUMB = 18
    private const val THIGH = 21
    private const val SHIN = 23
    private const val FOOT = 24
    private const val TOES = 25

    const val ARM_OUT = 48f
    const val LEG_OUT = 9f
    const val UPPER_ARM = 0.295f
    const val FOREARM = 0.255f
    const val THIGH_LEN = 0.432f
    const val SHIN_LEN = 0.408f
    /** The ankle's height over the sole. */
    const val ANKLE = 0.078f

    private val CLAV_AT = V3(0.022f, 0.255f, 0.028f)

    // x, y, z, spread, then the lengths of the first two bones (see Sculpt.FINGERS).
    private val FINGERS = arrayOf(
        floatArrayOf(0.001f, -0.0915f, 0.0305f, 4.5f, 0.042f, 0.0245f),
        floatArrayOf(0.002f, -0.0960f, 0.0095f, 1.0f, 0.046f, 0.0280f),
        floatArrayOf(0.001f, -0.0925f, -0.0110f, -2.5f, 0.0425f, 0.0265f),
        floatArrayOf(-0.001f, -0.0835f, -0.0300f, -7.0f, 0.0335f, 0.0195f)
    )
    private val SPREAD = floatArrayOf(1f, 0.25f, -0.4f, -1f)
    private val THUMB_AT = arrayOf(V3(-0.006f, -0.020f, 0.022f), V3(-0.0185f, -0.0565f, 0.0475f), V3(-0.0235f, -0.0850f, 0.0635f))
    private val THUMB_AXIS = (THUMB_AT[1] - THUMB_AT[0]).cross(V3(-0.80f, 0f, -0.60f)).unit()

    /** How far each finger bone bends straight, at ease and in a fist (degrees). */
    private val STRAIGHT = floatArrayOf(-4f, 2f, 0f)
    private val EASE = arrayOf(floatArrayOf(14f, 22f, 10f), floatArrayOf(18f, 26f, 12f), floatArrayOf(21f, 29f, 13f), floatArrayOf(24f, 30f, 14f))
    private val FIST = floatArrayOf(84f, 104f, 62f)
    private val THUMB_STRAIGHT = floatArrayOf(-12f, -4f, -6f)
    private val THUMB_EASE = floatArrayOf(4f, 10f, 10f)
    private val THUMB_FIST = floatArrayOf(26f, 44f, 58f)

    private fun val3(from: FloatArray, ease: FloatArray, to: FloatArray, c: Float, k: Int) =
        if (c < 0f) ease[k] + (from[k] - ease[k]) * -c else ease[k] + (to[k] - ease[k]) * c

    /** One joint's own turning: turn, then bend, then tilt. */
    fun local(pose: FloatArray?, j: Joint): M4 {
        val bend = pose?.getOrNull(j.at) ?: 0f
        val turn = pose?.getOrNull(j.at + 1) ?: 0f
        val tilt = pose?.getOrNull(j.at + 2) ?: 0f
        // "Bend" swings the far end forwards and "tilt" towards the figure's left, up or down the limb.
        return M4.rotY(turn).times(M4.rotX(if (j.down) -bend else bend)).times(M4.rotZ(if (j.down) tilt else -tilt))
    }

    /** Writes the turning [r] into [pose] as joint [j]'s three values. */
    fun store(pose: FloatArray, j: Joint, r: M4) {
        val e = r.eulerYXZ()
        pose[j.at] = if (j.down) -e[1] else e[1]
        pose[j.at + 1] = e[0]
        pose[j.at + 2] = if (j.down) e[2] else -e[2]
    }

    /**
     * How the collar bone sits for an arm pointing along [u] (in the chest's
     * space): it comes up with the arm, and forwards or back with it.
     */
    private fun collar(u: V3, m: Float): M4 {
        val up = Math.toDegrees(acos((-u.y).coerceIn(-1f, 1f)).toDouble()).toFloat()
        val lift = if (up < ARM_OUT) (up - ARM_OUT) * 0.10f else (up - ARM_OUT) * 0.22f
        val fwd = u.z * (if (u.z > 0f) 12f else 8f)
        return M4.rotY(-fwd * m).times(M4.rotZ(lift * m))
    }

    /** Where the shoulder joint is in the chest's space for an arm pointing along [u] ([m] 1 left, -1 right). */
    fun shoulderAt(u: V3, m: Float, body: FigureBody): V3 {
        val j = Joint.ShoulderL
        val c = V3(CLAV_AT.x * m, CLAV_AT.y, CLAV_AT.z)
        return c + collar(u, m).dir(V3(body.shoulderX * m, j.oy, j.oz) - c)
    }

    /** Each joint's place in the figure's own space (standing 1.75 m tall), posed. By [Joint] number. */
    fun joints(pose: FloatArray?, body: FigureBody): Array<M4> {
        val out = arrayOfNulls<M4>(Joint.entries.size)
        for (j in Joint.order) {
            val r = local(pose, j)
            val at = when (j) {
                Joint.Pelvis -> V3(pose?.getOrNull(Joint.ROOT_X) ?: 0f, j.oy + (pose?.getOrNull(Joint.ROOT_Y) ?: 0f), pose?.getOrNull(Joint.ROOT_Z) ?: 0f)
                Joint.ShoulderL -> shoulderAt(r.dir(V3(0f, -1f, 0f)), 1f, body)
                Joint.ShoulderR -> shoulderAt(r.dir(V3(0f, -1f, 0f)), -1f, body)
                Joint.HipL -> V3(body.hipX, j.oy, j.oz)
                Joint.HipR -> V3(-body.hipX, j.oy, j.oz)
                else -> V3(j.ox, j.oy, j.oz)
            }
            val place = M4.translate(at).times(r)
            out[j.ordinal] = if (j.parent < 0) place else out[j.parent]!!.times(place)
        }
        @Suppress("UNCHECKED_CAST")
        return out as Array<M4>
    }

    /** The turn about the unit vector [axis] inside the turning [r] (radians). */
    fun twist(r: M4, axis: V3): Float {
        val q = quat(r)
        var a = 2f * atan2(q[0] * axis.x + q[1] * axis.y + q[2] * axis.z, q[3])
        if (a > Math.PI) a -= (2 * Math.PI).toFloat()
        if (a < -Math.PI) a += (2 * Math.PI).toFloat()
        return a
    }

    /** [r] with only [share] of its turn about [axis]. */
    private fun easeTwist(r: M4, axis: V3, share: Float): M4 = r.times(M4.about(axis, twist(r, axis) * (share - 1f)))

    private fun quat(r: M4): FloatArray {
        val m = r.m
        val t = m[0] + m[5] + m[10]
        val q = FloatArray(4)
        if (t > 0f) {
            val s = sqrt(t + 1f) * 2f
            q[3] = s / 4f; q[0] = (m[6] - m[9]) / s; q[1] = (m[8] - m[2]) / s; q[2] = (m[1] - m[4]) / s
        } else if (m[0] > m[5] && m[0] > m[10]) {
            val s = sqrt(1f + m[0] - m[5] - m[10]) * 2f
            q[3] = (m[6] - m[9]) / s; q[0] = s / 4f; q[1] = (m[4] + m[1]) / s; q[2] = (m[8] + m[2]) / s
        } else if (m[5] > m[10]) {
            val s = sqrt(1f + m[5] - m[0] - m[10]) * 2f
            q[3] = (m[8] - m[2]) / s; q[0] = (m[4] + m[1]) / s; q[1] = s / 4f; q[2] = (m[9] + m[6]) / s
        } else {
            val s = sqrt(1f + m[10] - m[0] - m[5]) * 2f
            q[3] = (m[1] - m[4]) / s; q[0] = (m[8] + m[2]) / s; q[1] = (m[9] + m[6]) / s; q[2] = s / 4f
        }
        return q
    }

    private fun mirror(a: M4): M4 = M4(a.m.copyOf()).also { for (i in intArrayOf(1, 2, 4, 8, 12)) it.m[i] = -it.m[i] }

    private val Y = V3(0f, 1f, 0f)

    /** Every bone's place for [pose]; with [bind], fingers straight as they were sculpted. */
    private fun bones(pose: FloatArray, bind: Boolean, body: FigureBody): Array<M4> {
        val j = joints(pose, body)
        val out = Array(BONES) { M4() }
        out[0] = j[Joint.Pelvis.ordinal]
        out[1] = j[Joint.Waist.ordinal]
        out[2] = j[Joint.Chest.ordinal]
        out[3] = j[Joint.Neck.ordinal]
        out[4] = j[Joint.Head.ordinal]
        for (side in 0..1) {
            val m = if (side == 0) 1f else -1f
            val b = LEFT + side * SIDE
            val chest = j[Joint.Chest.ordinal]
            val shoulder = if (side == 0) Joint.ShoulderL else Joint.ShoulderR
            val elbow = if (side == 0) Joint.ElbowL else Joint.ElbowR
            val hand = if (side == 0) Joint.HandL else Joint.HandR
            val hip = if (side == 0) Joint.HipL else Joint.HipR
            val arm = local(pose, shoulder)
            out[b + CLAV] = chest.times(M4.translate(CLAV_AT.x * m, CLAV_AT.y, CLAV_AT.z)).times(collar(arm.dir(V3(0f, -1f, 0f)), m))
            // The upper arm: near the shoulder most of the twist is left out.
            val rest = M4.rotZ(ARM_OUT * m)
            val upper = chest.rotation().times(easeTwist(arm.times(rest.rigidInverse()), rest.dir(Y), 0.25f)).times(rest)
            out[b + ARM] = M4.translate(j[shoulder.ordinal].origin).times(upper)
            out[b + ARM + 1] = j[shoulder.ordinal]
            // The forearm: the hand's twist starts half way down it.
            val fore = local(pose, elbow)
            val wrist = local(pose, hand)
            out[b + FORE] = M4.translate(j[elbow.ordinal].origin).times(j[shoulder.ordinal].rotation()).times(easeTwist(fore, Y, 0.3f))
            out[b + FORE + 1] = j[elbow.ordinal].times(M4.about(Y, twist(wrist, Y) * 0.7f))
            val h = j[hand.ordinal]
            out[b + HAND] = h
            for (f in 0 until 4) {
                val g = FINGERS[f]
                val c = if (bind) 0f else pose[Joint.HANDS + side * Joint.HAND_SIZE + f].coerceIn(-1f, 1f)
                val s = if (bind) 0f else pose[Joint.HANDS + side * Joint.HAND_SIZE + 5].coerceIn(-1f, 1f)
                fun bend(k: Int) = if (bind) 0f else val3(STRAIGHT, EASE[f], FIST, c, k)
                // Closing fingers come together.
                val spread = g[3] * (1f - max(0f, c)) + SPREAD[f] * s * 8f * (1f - max(0f, c))
                var at = M4.translate(g[0], g[1], g[2]).times(M4.rotX(-spread)).times(M4.rotZ(-bend(0)))
                for (k in 0 until 3) {
                    out[b + FINGER + f * 3 + k] = h.times(if (side == 0) at else mirror(at))
                    if (k < 2) at = at.times(M4.translate(0f, -g[4 + k], 0f)).times(M4.rotZ(-bend(k + 1)))
                }
            }
            val c = if (bind) 0f else pose[Joint.HANDS + side * Joint.HAND_SIZE + 4].coerceIn(-1f, 1f)
            var at = M4()
            for (k in 0 until 3) {
                val bend = if (bind) 0f else Math.toRadians(val3(THUMB_STRAIGHT, THUMB_EASE, THUMB_FIST, c, k).toDouble()).toFloat()
                at = at.times(M4.translate(if (k == 0) THUMB_AT[0] else THUMB_AT[k] - THUMB_AT[k - 1])).times(M4.about(THUMB_AXIS, bend))
                out[b + THUMB + k] = h.times(if (side == 0) at else mirror(at))
            }
            // The thigh, like the upper arm.
            val legRest = M4.rotZ(LEG_OUT * m)
            val leg = local(pose, hip)
            val thigh = j[Joint.Pelvis.ordinal].rotation().times(easeTwist(leg.times(legRest.rigidInverse()), legRest.dir(Y), 0.35f)).times(legRest)
            out[b + THIGH] = M4.translate(j[hip.ordinal].origin).times(thigh)
            out[b + THIGH + 1] = j[hip.ordinal]
            out[b + SHIN] = j[hip.ordinal + 1]
            val foot = j[hip.ordinal + 2]
            out[b + FOOT] = foot
            out[b + TOES] = foot
        }
        return out
    }

    /** How the figure stood while it was sculpted. */
    private val bindPose: FloatArray = FloatArray(Joint.POSE_SIZE).also {
        it[Joint.ShoulderL.at + 2] = ARM_OUT; it[Joint.ShoulderR.at + 2] = -ARM_OUT
        it[Joint.HipL.at + 2] = LEG_OUT; it[Joint.HipR.at + 2] = -LEG_OUT
    }
    private val unbind: Map<FigureBody, Array<M4>> by lazy {
        FigureBody.entries.associateWith { body -> bones(bindPose, true, body).let { b -> Array(BONES) { b[it].rigidInverse() } } }
    }

    /** What each bone does to the sculpted figure, as dual quaternions (eight floats a bone). */
    fun skinning(pose: FloatArray, body: FigureBody): FloatArray {
        val b = bones(pose, false, body)
        val unbind = unbind.getValue(body)
        val out = FloatArray(BONES * 8)
        for (i in 0 until BONES) {
            val k = b[i].times(unbind[i])
            val q = quat(k)
            val l = 1f / sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
            val x = q[0] * l; val y = q[1] * l; val z = q[2] * l; val w = q[3] * l
            val tx = k.m[12] * 0.5f; val ty = k.m[13] * 0.5f; val tz = k.m[14] * 0.5f
            val o = i * 8
            out[o] = x; out[o + 1] = y; out[o + 2] = z; out[o + 3] = w
            // Half the move times the turn.
            out[o + 4] = tx * w + ty * z - tz * y
            out[o + 5] = ty * w + tz * x - tx * z
            out[o + 6] = tz * w + tx * y - ty * x
            out[o + 7] = -tx * x - ty * y - tz * z
        }
        return out
    }
}

/**
 * The figure's skin: one smooth mesh, made by tools/figure and kept packed
 * in the app. [deform] bends it to a pose.
 */
internal class FigureMesh private constructor(
    private val body: FigureBody,
    private val rest: FloatArray,
    /** How open to the sky each vertex is (0..1): creases are darker. */
    val ao: FloatArray,
    private val boneAt: IntArray,
    private val share: FloatArray,
    val idx: IntArray,
    private val guideA: IntArray,
    private val guideB: IntArray,
    private val guideT: FloatArray,
    /** Guide lines as pairs of guide points, and what each is: 0 down the middle, 1 on the face, 2 round the body. */
    private val guideSegs: IntArray,
    val guideKind: ByteArray
) {
    val count = rest.size / 3
    val guideCount = guideSegs.size / 2

    /** The skin in one pose, in the figure's own space: positions, normals, and guide lines (six floats a piece). */
    class Posed(val pos: FloatArray, val nrm: FloatArray, val lines: FloatArray)

    /** For each vertex, the triangles it is part of (to light it after bending). */
    private val corner: IntArray
    private val cornerStart: IntArray

    init {
        cornerStart = IntArray(count + 1)
        for (v in idx) cornerStart[v + 1]++
        for (i in 0 until count) cornerStart[i + 1] += cornerStart[i]
        val fill = cornerStart.copyOf()
        corner = IntArray(idx.size)
        for (i in idx.indices) corner[fill[idx[i]]++] = i / 3
    }

    /** Each vertex's neighbours (where their three numbers start). */
    private val near: IntArray
    private val nearStart: IntArray

    // Where each vertex is from the evened-out skin: along a neighbour's direction, across it, and outwards.
    private val detail: FloatArray

    init {
        // Both others of each triangle round a vertex, in order and each once.
        nearStart = IntArray(count + 1)
        val all = IntArray(idx.size * 2)
        var n = 0
        for (v in 0 until count) {
            val from = n
            for (c in cornerStart[v] until cornerStart[v + 1]) {
                val t = corner[c] * 3
                for (k in 0 until 3) if (idx[t + k] != v) all[n++] = idx[t + k] * 3
            }
            java.util.Arrays.sort(all, from, n)
            var to = from
            for (i in from until n) if (i == from || all[i] != all[i - 1]) all[to++] = all[i]
            n = to
            nearStart[v + 1] = n
        }
        near = all.copyOf(n)
        val room = Room()
        val even = even(rest, room)
        normals(even, room.faces, room.nrm)
        detail = FloatArray(count * 3)
        val f = FloatArray(6)
        for (v in 0 until count) {
            frame(even, room.nrm, v, f)
            val i = v * 3
            val dx = rest[i] - even[i]; val dy = rest[i + 1] - even[i + 1]; val dz = rest[i + 2] - even[i + 2]
            detail[i] = dx * f[0] + dy * f[1] + dz * f[2]
            detail[i + 1] = dx * f[3] + dy * f[4] + dz * f[5]
            detail[i + 2] = dx * room.nrm[i] + dy * room.nrm[i + 1] + dz * room.nrm[i + 2]
        }
    }

    /** Working space for [deform], kept by each thread that bends figures: a drag does it for every frame. */
    private inner class Room {
        val a = FloatArray(count * 3)
        val b = FloatArray(count * 3)
        val faces = FloatArray(idx.size)
        val nrm = FloatArray(count * 3)
    }

    /** The skin with its small shapes evened out (in one of [room]'s arrays). */
    private fun even(from: FloatArray, room: Room): FloatArray {
        var a = from
        for (r in 0 until EVEN) {
            val p = a
            val q = if (a === room.a) room.b else room.a
            Par.ranges(count, 1500) { lo, hi ->
                val near = near
                val start = nearStart
                for (v in lo until hi) {
                    var x = 0f; var y = 0f; var z = 0f
                    val s = start[v]; val e = start[v + 1]
                    for (k in s until e) { val n = near[k]; x += p[n]; y += p[n + 1]; z += p[n + 2] }
                    val i = 0.8f / (e - s)
                    val o = v * 3
                    q[o] = p[o] * 0.2f + x * i; q[o + 1] = p[o + 1] * 0.2f + y * i; q[o + 2] = p[o + 2] * 0.2f + z * i
                }
            }
            a = q
        }
        return a
    }

    /** Two directions along the skin at vertex [v]: towards a neighbour, and across that (into [f]). */
    private fun frame(pos: FloatArray, nrm: FloatArray, v: Int, f: FloatArray) {
        val i = v * 3
        val a = near[nearStart[v]]
        val nx = nrm[i]; val ny = nrm[i + 1]; val nz = nrm[i + 2]
        var x = pos[a] - pos[i]; var y = pos[a + 1] - pos[i + 1]; var z = pos[a + 2] - pos[i + 2]
        val d = x * nx + y * ny + z * nz
        x -= nx * d; y -= ny * d; z -= nz * d
        val l = 1f / sqrt(x * x + y * y + z * z).coerceAtLeast(1e-12f)
        x *= l; y *= l; z *= l
        f[0] = x; f[1] = y; f[2] = z
        f[3] = ny * z - nz * y; f[4] = nz * x - nx * z; f[5] = nx * y - ny * x
    }

    private val rooms = ThreadLocal<Room>()

    /** The skin bent to [pose], in arrays of its own or, for a picture of a moment, in [from]'s. */
    fun deform(pose: FloatArray, from: SceneRoom? = null): Posed {
        val dq = FigureRig.skinning(pose.copyOf(Joint.POSE_SIZE), body)
        fun array(n: Int) = from?.floats(n) ?: FloatArray(n)
        val pos = array(count * 3)
        Par.ranges(count, 1500) { lo, hi ->
            for (v in lo until hi) {
                val b0 = boneAt[v * 4] * 8
                val x0 = dq[b0]; val y0 = dq[b0 + 1]; val z0 = dq[b0 + 2]; val w0 = dq[b0 + 3]
                var rx = 0f; var ry = 0f; var rz = 0f; var rw = 0f
                var tx = 0f; var ty = 0f; var tz = 0f; var tw = 0f
                for (k in 0 until 4) {
                    var s = share[v * 4 + k]
                    if (s <= 0f) break
                    val b = boneAt[v * 4 + k] * 8
                    if (dq[b] * x0 + dq[b + 1] * y0 + dq[b + 2] * z0 + dq[b + 3] * w0 < 0f) s = -s
                    rx += s * dq[b]; ry += s * dq[b + 1]; rz += s * dq[b + 2]; rw += s * dq[b + 3]
                    tx += s * dq[b + 4]; ty += s * dq[b + 5]; tz += s * dq[b + 6]; tw += s * dq[b + 7]
                }
                val l = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
                rx *= l; ry *= l; rz *= l; rw *= l; tx *= l; ty *= l; tz *= l; tw *= l
                val px = rest[v * 3]; val py = rest[v * 3 + 1]; val pz = rest[v * 3 + 2]
                // Turned: p + 2 r x (r x p + w p); moved: 2 (w t - tw r + r x t).
                val cx = ry * pz - rz * py + rw * px
                val cy = rz * px - rx * pz + rw * py
                val cz = rx * py - ry * px + rw * pz
                pos[v * 3] = px + 2f * (ry * cz - rz * cy) + 2f * (rw * tx - tw * rx + ry * tz - rz * ty)
                pos[v * 3 + 1] = py + 2f * (rz * cx - rx * cz) + 2f * (rw * ty - tw * ry + rz * tx - rx * tz)
                pos[v * 3 + 2] = pz + 2f * (rx * cy - ry * cx) + 2f * (rw * tz - tw * rz + rx * ty - ry * tx)
            }
        }
        // Bending crumples the skin a little: even it out, then put the body's own shapes back on.
        val room = rooms.get() ?: Room().also { rooms.set(it) }
        val even = even(pos, room)
        normals(even, room.faces, room.nrm)
        Par.ranges(count, 1500) { lo, hi ->
            val f = FloatArray(6)
            for (v in lo until hi) {
                frame(even, room.nrm, v, f)
                val i = v * 3
                val x = detail[i]; val y = detail[i + 1]; val z = detail[i + 2]
                pos[i] = even[i] + f[0] * x + f[3] * y + room.nrm[i] * z
                pos[i + 1] = even[i + 1] + f[1] * x + f[4] * y + room.nrm[i + 1] * z
                pos[i + 2] = even[i + 2] + f[2] * x + f[5] * y + room.nrm[i + 2] * z
            }
        }
        val nrm = array(count * 3)
        normals(pos, room.faces, nrm)
        val lines = array(guideCount * 6)
        for (i in 0 until guideCount * 2) {
            val g = guideSegs[i]
            val a = guideA[g] * 3; val b = guideB[g] * 3; val t = guideT[g]
            for (c in 0 until 3) lines[i * 3 + c] = pos[a + c] + (pos[b + c] - pos[a + c]) * t
        }
        return Posed(pos, nrm, lines)
    }

    /** Each vertex's direction outwards into [nrm]; [fn] has room for one of each triangle. */
    private fun normals(pos: FloatArray, fn: FloatArray, nrm: FloatArray) {
        val faces = idx.size / 3
        Par.ranges(faces, 3000) { from, to ->
            for (t in from until to) {
                val a = idx[t * 3] * 3; val b = idx[t * 3 + 1] * 3; val c = idx[t * 3 + 2] * 3
                val ux = pos[b] - pos[a]; val uy = pos[b + 1] - pos[a + 1]; val uz = pos[b + 2] - pos[a + 2]
                val vx = pos[c] - pos[a]; val vy = pos[c + 1] - pos[a + 1]; val vz = pos[c + 2] - pos[a + 2]
                fn[t * 3] = uy * vz - uz * vy; fn[t * 3 + 1] = uz * vx - ux * vz; fn[t * 3 + 2] = ux * vy - uy * vx
            }
        }
        Par.ranges(count, 2000) { from, to ->
            for (v in from until to) {
                var x = 0f; var y = 0f; var z = 0f
                for (k in cornerStart[v] until cornerStart[v + 1]) { val t = corner[k] * 3; x += fn[t]; y += fn[t + 1]; z += fn[t + 2] }
                val l = 1f / sqrt(x * x + y * y + z * z).coerceAtLeast(1e-12f)
                nrm[v * 3] = x * l; nrm[v * 3 + 1] = y * l; nrm[v * 3 + 2] = z * l
            }
        }
    }

    companion object {
        /** How many times the bent skin is evened out. */
        private const val EVEN = 10

        private val meshes = HashMap<FigureBody, FigureMesh>()

        /** The mesh of [body], read once. */
        fun of(body: FigureBody): FigureMesh = synchronized(meshes) { meshes.getOrPut(body) { read(body) } }

        private fun read(body: FigureBody): FigureMesh {
            val stream = FigureMesh::class.java.classLoader?.getResourceAsStream(body.mesh) ?: error("The figure's mesh is missing.")
            val d = java.nio.ByteBuffer.wrap(GZIPInputStream(stream, 1 shl 15).use { it.readBytes() })
            fun short() = d.short.toInt() and 0xFFFF
            fun byte() = d.get().toInt() and 0xFF
            check(d.int == 0x59464947 && d.int == 1) { "Not a figure mesh." }
            val n = d.int
            val faces = d.int
            val points = d.int
            val segs = d.int
            val rest = FloatArray(n * 3)
            for (c in 0 until 3) for (i in 0 until n) rest[i * 3 + c] = d.short / 10000f
            val ao = FloatArray(n) { byte() / 255f }
            val bone = IntArray(n * 4)
            for (k in 0 until 4) for (i in 0 until n) bone[i * 4 + k] = byte()
            val share = FloatArray(n * 4)
            for (k in 0 until 4) for (i in 0 until n) share[i * 4 + k] = byte() / 255f
            val idx = IntArray(faces * 3) { short() }
            val a = IntArray(points); val b = IntArray(points); val t = FloatArray(points)
            for (i in 0 until points) { a[i] = short(); b[i] = short(); t[i] = byte() / 255f }
            val seg = IntArray(segs * 2); val kind = ByteArray(segs)
            for (i in 0 until segs) { seg[i * 2] = short(); seg[i * 2 + 1] = short(); kind[i] = d.get() }
            return FigureMesh(body, rest, ao, bone, share, idx, a, b, t, seg, kind)
        }
    }
}
