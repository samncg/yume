package com.yume.app.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The places a figure can be taken hold of: each shows as a dot on it. */
enum class Grab(val label: String, val joint: Joint) {
    Head("Head", Joint.Head), Chest("Chest", Joint.Chest), Hips("Hips", Joint.Pelvis),
    ElbowL("Left arm", Joint.ElbowL), ElbowR("Right arm", Joint.ElbowR), KneeL("Left leg", Joint.KneeL), KneeR("Right leg", Joint.KneeR),
    HandL("Left hand", Joint.HandL), HandR("Right hand", Joint.HandR), FootL("Left foot", Joint.FootL), FootR("Right foot", Joint.FootR);

    /** The joint the rings turn: at an elbow or a knee, the whole limb from the shoulder or hip. */
    val rings: Joint
        get() = when (this) {
            ElbowL -> Joint.ShoulderL; ElbowR -> Joint.ShoulderR; KneeL -> Joint.HipL; KneeR -> Joint.HipR
            else -> joint
        }

    /** Where the dot is, in the figure's own space. */
    internal fun at(joints: Array<M4>): V3 = joints[joint.ordinal].point(
        when (this) {
            Head -> V3(0f, 0.085f, 0.02f)
            Chest -> V3(0f, 0.17f, 0.02f)
            HandL, HandR -> V3(0f, -0.075f, 0f)
            FootL, FootR -> V3(0f, -0.045f, 0.06f)
            else -> V3(0f, 0f, 0f)
        }
    )
}

/**
 * Poses a figure by dragging parts of it: the rest of the body follows, and
 * joints stay within what a body can do. Made when a drag starts; every
 * [drag] works from that first pose, so going back to where the finger
 * started brings the pose back. Everything is in the figure's own space (it
 * stands 1.75 m tall, its feet at y = 0).
 */
internal class FigureIk(start: FloatArray, private val body: FigureBody, private val floor: Float?) {
    private val first = start.copyOf(Joint.POSE_SIZE)
    private val j0 = FigureRig.joints(first, body)

    /** Feet that stand on the ground stay where they are while the body moves. */
    private val planted = BooleanArray(2) { s -> floor != null && j0[foot(s).ordinal].origin.y < floor + FigureRig.ANKLE + 0.045f }

    private class Limb(
        /** From the shoulder or hip to the wrist or ankle, and the way the elbow or knee points: in the trunk's space. */
        val along: V3, val pole: V3,
        /** How the hand sits on a forearm solved by this class; a foot's turning in the figure's space. */
        val end: M4
    )

    private val arms = Array(2) { s ->
        val sh = j0[shoulder(s).ordinal]; val el = j0[elbow(s).ordinal].origin; val ha = j0[hand(s).ordinal]
        val back = j0[Joint.Chest.ordinal].rotation().rigidInverse()
        val d = ha.origin - sh.origin
        val n = d.unit()
        val off = (el - sh.origin).without(n)
        val pole = if (off.length() > 0.012f) off.unit() else (-axisZ(sh)).without(n).unit()
        val u = (el - sh.origin).unit()
        val upper = frame(u, -pole)
        val fore = upper.times(M4.rotX(-angle(u, ha.origin - el)))
        Limb(back.dir(d), back.dir(pole), fore.rigidInverse().times(ha.rotation()))
    }
    private val legs = Array(2) { s ->
        val hi = j0[hip(s).ordinal]; val kn = j0[knee(s).ordinal].origin; val fo = j0[foot(s).ordinal]
        val back = j0[Joint.Pelvis.ordinal].rotation().rigidInverse()
        val d = fo.origin - hi.origin
        val n = d.unit()
        val off = (kn - hi.origin).without(n)
        val pole = if (off.length() > 0.012f) off.unit() else axisZ(hi).without(n).unit()
        Limb(back.dir(d), back.dir(pole), fo.rotation())
    }

    /**
     * The pose with the part [g] moved by [by] from where it was. [viewer]
     * points at whoever is looking: a hand dragged across the body goes round
     * it on that side.
     */
    fun drag(g: Grab, by: V3, viewer: V3): FloatArray {
        if (g == Grab.HandL || g == Grab.HandR) return palm(g, by, viewer)
        val p = first.copyOf()
        when (g) {
            Grab.HandL, Grab.HandR -> {}
            Grab.FootL, Grab.FootR -> step(p, if (g == Grab.FootL) 0 else 1, by)
            Grab.ElbowL, Grab.ElbowR -> aimArm(p, if (g == Grab.ElbowL) 0 else 1, by, viewer)
            Grab.KneeL, Grab.KneeR -> aimLeg(p, if (g == Grab.KneeL) 0 else 1, by, viewer)
            Grab.Hips -> { shift(p, by); plant(p) }
            Grab.Chest -> bendTo(p, by)
            Grab.Head -> {}
        }
        return p
    }

    /** Looks round: the head turned [across] degrees about the body's up and [down] degrees about [right] (the viewer's right), shared with the neck. */
    fun look(across: Float, down: Float, right: V3): FloatArray {
        val p = first.copyOf()
        val up = j0[Joint.Chest.ordinal].dir(V3(0f, 1f, 0f)).unit()
        val side = right.without(up).unit()
        fun turned(j: Joint, part: Float) {
            val r = M4.about(up, Math.toRadians((across * part).toDouble()).toFloat()).times(M4.about(side, Math.toRadians((down * part).toDouble()).toFloat()))
            rotate(p, j, r)
        }
        turned(Joint.Neck, 0.4f)
        turned(Joint.Head, 0.6f)
        return p
    }

    /** Joint [j] turned [deg] degrees about its own axis [axis] (0 x: bend, 1 y: twist, 2 z: swing). */
    fun turn(j: Joint, axis: Int, deg: Float): FloatArray {
        val p = first.copyOf()
        val a = when (axis) { 0 -> V3(1f, 0f, 0f); 1 -> V3(0f, 1f, 0f); else -> V3(0f, 0f, 1f) }
        put(p, j, FigureRig.local(first, j).times(M4.about(a, Math.toRadians(deg.toDouble()).toFloat())))
        if (j == Joint.HipL || j == Joint.HipR || j == Joint.ShoulderL || j == Joint.ShoulderR) {
            // A thigh or an upper arm stops where a body's would.
            val m = if (j == Joint.HipL || j == Joint.ShoulderL) 1f else -1f
            val leg = j == Joint.HipL || j == Joint.HipR
            val r = FigureRig.local(p, j)
            val u = r.dir(V3(0f, -1f, 0f))
            val c = within(u, m, leg, FigureRig.local(first, j).dir(V3(0f, -1f, 0f)))
            if (c != u) FigureRig.store(p, j, M4.between(u, c).times(r))
        }
        return p
    }

    // ------------------------------------------------------------- dragging

    /** A hand is held by its palm, which swings round as the arm does: the wrist is sent to where the palm comes out right. */
    private fun palm(g: Grab, by: V3, viewer: V3): FloatArray {
        val want = g.at(j0) + by
        val start = g.at(j0).y
        val s = if (g == Grab.HandL) 0 else 1
        var side = 0f
        var best = first
        var low = Float.MAX_VALUE
        var off = V3(0f, 0f, 0f)
        for (i in 0 until 5) {
            val p = first.copyOf()
            reach(p, s, by + off, viewer)
            val w = FigureRig.joints(p, body)
            val at = g.at(w)
            // Fingers stop at the ground.
            val tip = at.y - w[g.joint.ordinal].point(V3(0f, -0.17f, 0.01f)).y
            val miss = (if (floor == null) want else V3(want.x, max(want.y, floor + max(0.03f, min(tip, start - floor))), want.z)) - at
            val l = miss.length()
            if (l >= low) break
            low = l
            best = p
            side = swerve
            if (l < 0.004f) break
            off += miss
            if (off.length() > 0.17f) off = off.unit() * 0.17f
        }
        turned[s] = side
        return best
    }

    /**
     * The way from [c] to an elbow or knee dragged [by] from [at], when it can
     * only swing round [c]: nearer to the viewer or further away, so that it
     * stays under the finger. A limb seen side on comes forward.
     */
    private fun swung(c: V3, at: V3, by: V3, viewer: V3, trunk: M4, m: Float): V3 {
        val v = viewer.unit()
        val r = (at - c).length()
        val d = at + by - c
        val along = d.dot(v)
        val flat = d - v * along
        val deep = r * r - flat.length() * flat.length()
        if (deep <= 0f) return flat.unit()
        val h = sqrt(deep)
        val was = (at - c).dot(v)
        val side = if (was >= 0f) 1f else -1f
        val front = axisZ(trunk).dot(v)
        val nicer = when {
            abs(was) > 0.4f * r -> side
            abs(front) > 0.25f -> if (front > 0f) 1f else -1f
            else -> if (trunk.dir(V3(m, 0f, 0f)).dot(v) > 0f) 1f else -1f
        }
        val a = (flat + v * (h * side)).unit()
        if (nicer == side) return a
        val k = min(1f, by.length() / 0.12f)
        return (a * (1f - k) + (flat + v * (h * nicer)).unit() * k).unit()
    }

    private fun reach(p: FloatArray, s: Int, by: V3, viewer: V3) {
        var to = j0[hand(s).ordinal].origin + by
        floor?.let { to = V3(to.x, max(to.y, it + 0.03f), to.z) }
        // Not into the body: out of it towards the viewer.
        val first = inside(j0, j0[hand(s).ordinal].origin)
        val out = viewer.unit()
        var k = 0
        while (k < 50 && inside(j0, to) > first + 0.002f) { to += out * 0.01f; k++ }
        val long = (FigureRig.UPPER_ARM + FigureRig.FOREARM) * STRETCH
        for (i in 0 until 14) {
            var miss = missing(p, s, to, long)
            if (miss.length() < 0.003f) break
            for ((j, part) in LEAN) {
                val w = FigureRig.joints(p, body)
                val a = w[shoulder(s).ordinal].origin - w[j.ordinal].origin
                lean(p, j, a, a + miss * part, 0.14f)
                miss = missing(p, s, to, long)
                if (miss.length() < 0.003f) break
            }
            // And the knees give a little.
            shift(p, miss * 0.15f)
        }
        plant(p)
        val left = missing(p, s, to, long)
        if (left.length() > 0.003f) { shift(p, left * min(1f, 0.6f / left.length())); plant(p) }
        arm(p, s, to, null)
    }

    /** How far the shoulder has to come nearer for the hand to reach [to]. */
    private fun missing(p: FloatArray, s: Int, to: V3, long: Float): V3 {
        val d = to - FigureRig.joints(p, body)[shoulder(s).ordinal].origin
        val l = d.length()
        return if (l <= long) V3(0f, 0f, 0f) else d * ((l - long) / l)
    }

    private fun step(p: FloatArray, s: Int, by: V3) {
        val at = onFloor(j0[foot(s).ordinal].origin + by, s)
        val h = j0[hip(s).ordinal].origin
        val d = at - h
        val over = d.length() - LEG
        // Further than the leg is long: the hips go along.
        if (over > 0f) shift(p, d.unit() * min(over, 0.5f), s)
        plant(p, s)
        leg(p, s, at, legs[s].end, null)
    }

    private fun aimArm(p: FloatArray, s: Int, by: V3, viewer: V3) {
        val sh = j0[shoulder(s).ordinal].origin
        val el = j0[elbow(s).ordinal].origin
        val u = swung(sh, el, by, viewer, j0[Joint.Chest.ordinal].rotation(), if (s == 0) 1f else -1f)
        val fore = j0[hand(s).ordinal].origin - el
        arm(p, s, sh + u * FigureRig.UPPER_ARM + fore, u)
    }

    private fun aimLeg(p: FloatArray, s: Int, by: V3, viewer: V3) {
        val hi = j0[hip(s).ordinal].origin
        val kn = j0[knee(s).ordinal].origin
        val trunk = j0[Joint.Pelvis.ordinal].rotation()
        val m = if (s == 0) 1f else -1f
        val u = trunk.dir(within(trunk.rigidInverse().dir(swung(hi, kn, by, viewer, trunk, m)), m, true, null))
        val k = hi + u * FigureRig.THIGH_LEN
        var shin = j0[foot(s).ordinal].origin - kn
        // A knee does not bend the other way: the shin comes along in line.
        if ((k - hi).without((k + shin - hi).unit()).dot(axisZ(trunk)) < 0f && u.dot(axisZ(trunk)) < 0f) shin = u * FigureRig.SHIN_LEN
        leg(p, s, onFloor(k + shin, s), legs[s].end, u)
    }

    /** The trunk bent so that the chest comes to where it is dragged. */
    private fun bendTo(p: FloatArray, by: V3) {
        val to = Grab.Chest.at(j0) + by
        for (i in 0 until 16) {
            for ((j, part) in BEND) {
                val w = FigureRig.joints(p, body)
                val at = Grab.Chest.at(w)
                if ((to - at).length() < 0.004f) break
                val c = w[j.ordinal].origin
                val a = at - c
                lean(p, j, a, a + (to - at) * part, 0.12f)
            }
        }
        shift(p, V3(0f, 0f, 0f))
        plant(p)
        val left = to - Grab.Chest.at(FigureRig.joints(p, body))
        if (left.length() > 0.006f) { shift(p, left); plant(p) }
    }

    /** Moves the hips by [by], as far as the planted feet (but foot [free]) and the ground let them. */
    private fun shift(p: FloatArray, by: V3, free: Int = -1) {
        val w = FigureRig.joints(p, body)
        val at = w[Joint.Pelvis.ordinal].origin
        val low = (floor ?: -100f) + 0.11f
        var to = at + by
        for (i in 0 until 12) {
            for (s in 0..1) if (planted[s] && s != free) {
                val h = w[hip(s).ordinal].origin - at + to
                val v = h - j0[foot(s).ordinal].origin
                val l = v.length()
                if (l > LEG) to -= v * ((l - LEG) / l)
            }
            if (to.y < low) to = V3(to.x, low, to.z)
        }
        p[Joint.ROOT_X] += to.x - at.x
        p[Joint.ROOT_Y] += to.y - at.y
        p[Joint.ROOT_Z] += to.z - at.z
    }

    /** Puts the feet that stood on the ground (but foot [free]) back where they stood. */
    private fun plant(p: FloatArray, free: Int = -1) {
        for (s in 0..1) if (planted[s] && s != free) {
            val at = j0[foot(s).ordinal].origin
            val ball = at + legs[s].end.dir(BALL)
            leg(p, s, at, legs[s].end, null)
            // The shin leans further than the ankle bends: the heel comes up and the ball of the foot stays.
            for (i in 0 until 5) {
                val now = FigureRig.joints(p, body)[foot(s).ordinal]
                val off = ball - now.point(BALL)
                if (off.length() < 0.004f) break
                leg(p, s, now.origin + off, now.rotation(), null)
            }
        }
    }

    /** An ankle's place lifted so that the foot is not in the ground. */
    private fun onFloor(at: V3, s: Int): V3 {
        val r = legs[s].end
        val low = min(r.dir(V3(0f, -FigureRig.ANKLE, -0.05f)).y, r.dir(V3(0f, -FigureRig.ANKLE, 0.15f)).y)
        // (One that started a little in the ground may stay so.)
        val f = min(floor ?: return at, j0[foot(s).ordinal].origin.y + low)
        return if (at.y + low < f) V3(at.x, f - low, at.z) else at
    }

    // ---------------------------------------------------------------- limbs

    /** Sets shoulder, elbow and hand so the wrist comes to [to]; [toward] says where the elbow should point. */
    private fun arm(p: FloatArray, s: Int, to: V3, toward: V3?) {
        val m = if (s == 0) 1f else -1f
        val w = FigureRig.joints(p, body)
        val trunk = w[Joint.Chest.ordinal]
        val back = trunk.rigidInverse()
        val goal = back.point(to)
        val a = FigureRig.UPPER_ARM
        val b = FigureRig.FOREARM
        var u = back.dir(w[elbow(s).ordinal].origin - w[shoulder(s).ordinal].origin).unit()
        var sh = V3(0f, 0f, 0f)
        var pole = V3(0f, 0f, -1f)
        for (i in 0 until 4) {
            // The collar bone comes along with the arm, so the shoulder moves a little each time.
            sh = FigureRig.shoulderAt(u, m, body)
            val d = goal - sh
            val n = d.unit()
            val l = d.length().coerceIn(side(a, b, ELBOW), (a + b) * 0.999998f)
            val up = n.y * 0.5f + 0.5f
            val rest = V3(m * (0.45f + 0.5f * up), -0.8f + 0.7f * up, -0.55f + 0.35f * up)
            val base = pole(arms[s], n, rest, toward?.let { back.dir(it) })
            pole = swivel(n, base, turned[s]) { q ->
                val e = sh + elbowAt(n, q, l, a, b)
                val mid = (e + sh + n * l) * 0.5f
                val uu = (e - sh).unit()
                max(0f, inBody(e) + 0.02f) * 25f + inBody(mid) * 20f + over(uu, m, false) * 4f
            }
            u = elbowAt(n, pole, l, a, b).unit()
        }
        val held = within(u, m, false, back.rotation().dir(j0[elbow(s).ordinal].origin - j0[shoulder(s).ordinal].origin).unit())
        val e = sh + held * a
        val f = (goal - e).unit()
        val z = if (held === u) -pole else f
        FigureRig.store(p, shoulder(s), frame(held, z))
        val q = elbow(s).at
        p[q] = angle(held, f).coerceIn(0f, ELBOW); p[q + 1] = 0f; p[q + 2] = 0f
        FigureRig.store(p, hand(s), arms[s].end)
    }

    /** Sets hip, knee and foot so the ankle comes to [to], the foot turned as [foot] in the figure's space. */
    private fun leg(p: FloatArray, s: Int, to: V3, foot: M4, toward: V3?) {
        val m = if (s == 0) 1f else -1f
        val w = FigureRig.joints(p, body)
        val trunk = w[Joint.Pelvis.ordinal]
        val back = trunk.rigidInverse()
        val hi = V3(body.hipX * m, hip(s).oy, hip(s).oz)
        val a = FigureRig.THIGH_LEN
        val b = FigureRig.SHIN_LEN
        val goal = back.point(to)
        val d = goal - hi
        val n = d.unit()
        val l = d.length().coerceIn(side(a, b, KNEE), (a + b) * 0.999998f)
        // Knees point where the foot does, and a little out.
        val toes = back.rotation().times(foot).dir(V3(0f, 0f, 1f))
        val rest = V3(m * 0.12f + toes.x * 0.7f, 0.15f, 1f + toes.z * 0.5f)
        val base = pole(legs[s], n, rest, toward?.let { back.dir(it) })
        val pole = swivel(n, base) { q -> over(elbowAt(n, q, l, a, b).unit(), m, true) * 4f }
        val u = elbowAt(n, pole, l, a, b).unit()
        val held = within(u, m, true, back.rotation().dir(j0[knee(s).ordinal].origin - j0[hip(s).ordinal].origin).unit())
        val f = (goal - hi - held * a).unit()
        FigureRig.store(p, hip(s), frame(held, if (held === u) pole else -f))
        val q = knee(s).at
        p[q] = -angle(held, f).coerceIn(0f, KNEE); p[q + 1] = 0f; p[q + 2] = 0f
        val shin = trunk.rotation().times(FigureRig.local(p, hip(s))).times(FigureRig.local(p, knee(s)))
        put(p, foot(s), shin.rigidInverse().times(foot))
    }

    /**
     * Which way an elbow or knee points: as it did at the start, carried
     * along with the limb; the further the limb has swung, the more it comes
     * to where it naturally points ([rest]).
     */
    private fun pole(l: Limb, n: V3, rest: V3, toward: V3?): V3 {
        val was = l.along.unit()
        val carried = M4.between(was, n).dir(l.pole)
        if (toward != null) {
            val t = toward.without(n)
            if (t.length() > 0.03f) return t.unit()
        }
        val far = acos(was.dot(n).coerceIn(-1f, 1f)) / 1.75f
        val k = min(1f, far).let { it * it * (3f - 2f * it) } * 0.85f
        return (carried * (1f - k) + rest.without(n) * k).without(n).unit()
    }

    /** [base] turned about [n] by as little as it takes to get out of trouble ([cost]), and not far from the way it was turned a moment ago ([from]). */
    private fun swivel(n: V3, base: V3, from: Float = 0f, cost: (V3) -> Float): V3 {
        swerve = 0f
        val side = n.cross(base)
        fun at(deg: Float): V3 { val r = Math.toRadians(deg.toDouble()).toFloat(); return base * cos(r) + side * kotlin.math.sin(r) }
        var best = 0f
        var low = cost(base)
        if (low <= 0f) return base
        low += effort(0f, from)
        var k = 1
        while (k <= 12) {
            for (sign in SIGNS) {
                val deg = k * 10f * sign
                val c = cost(at(deg)) + effort(deg, from)
                if (c < low) { low = c; best = deg }
            }
            k++
        }
        var step = 5f
        while (step > 0.3f) {
            for (sign in SIGNS) {
                val deg = best + step * sign
                val c = cost(at(deg)) + effort(deg, from)
                if (c < low) { low = c; best = deg }
            }
            step *= 0.5f
        }
        swerve = best
        return at(best)
    }

    private fun effort(deg: Float, from: Float): Float = (deg / 90f) * (deg / 90f) * 0.6f + ((deg - from) / 90f) * ((deg - from) / 90f) * 1.2f

    /** How far each elbow was turned out of the way by the last [drag], so that it does not flip from one side to the other; and by the last try. */
    private val turned = FloatArray(2)
    private var swerve = 0f

    // --------------------------------------------------------------- limits

    /**
     * Turns joint [j] so that [a] swings towards [b], at most [most]
     * radians. The hips mostly bow: twisting and leaning sideways is left
     * to the spine, or the legs would cross.
     */
    private fun lean(p: FloatArray, j: Joint, a: V3, b: V3, most: Float) {
        val c = a.cross(b)
        val l = c.length()
        if (l < 1e-7f) return
        var turn = c * (kotlin.math.atan2(l, a.dot(b)).coerceAtMost(most) / l)
        if (j == Joint.Pelvis) {
            val x = j0[Joint.Pelvis.ordinal].dir(V3(1f, 0f, 0f)).unit()
            val bow = x * turn.dot(x)
            turn = bow + (turn - bow) * 0.2f
        }
        val r = turn.length()
        if (r > 1e-7f) rotate(p, j, M4.about(turn * (1f / r), r))
    }

    /** Turns joint [j] by [by] (given in the figure's space), within its limits. */
    private fun rotate(p: FloatArray, j: Joint, by: M4) {
        val w = FigureRig.joints(p, body)
        val up = if (j.parent < 0) M4() else w[j.parent].rotation()
        put(p, j, up.rigidInverse().times(by).times(w[j.ordinal].rotation()))
    }

    private fun put(p: FloatArray, j: Joint, local: M4) {
        FigureRig.store(p, j, local)
        val l = LIMITS[j] ?: return
        for (k in 0 until 3) p[j.at + k] = p[j.at + k].coerceIn(min(l[k * 2], first[j.at + k]), max(l[k * 2 + 1], first[j.at + k]))
    }

    /** How far past what a hip ([leg]) or shoulder can do the direction [u] (in the trunk's space) is, in radians. */
    private fun over(u: V3, m: Float, leg: Boolean): Float = max(0f, acos((-u.y).coerceIn(-1f, 1f)) - limit(u, m, leg))

    private fun limit(u: V3, m: Float, leg: Boolean): Float {
        val x = u.x * m
        val r = sqrt(x * x + u.z * u.z)
        if (r < 1e-4f) return 7f
        val cx = x / r; val cz = u.z / r
        val lx = if (cx > 0f) (if (leg) 1.45f else 3.2f) else (if (leg) 0.70f else 1.15f)
        val lz = if (cz > 0f) (if (leg) 2.25f else 3.2f) else (if (leg) 0.70f else 1.20f)
        return 1f / sqrt((cx / lx) * (cx / lx) + (cz / lz) * (cz / lz))
    }

    /** [u] brought back to what the hip or shoulder can do (a limb that was beyond it at the start, [was], may stay). */
    private fun within(u: V3, m: Float, leg: Boolean, was: V3?): V3 {
        val o = over(u, m, leg) - (was?.let { over(it, m, leg) } ?: 0f)
        if (o <= 0.0005f) return u
        return M4.between(u, V3(0f, -1f, 0f), o).dir(u).unit()
    }

    /** How deep [q] (in the chest's space) is inside the trunk or the head. */
    private fun inBody(q: V3): Float {
        val y = q.y.coerceIn(-0.16f, 0.22f)
        val dx = q.x / 1.15f; val dy = q.y - y; val dz = q.z
        val trunk = 0.135f - sqrt(dx * dx + dy * dy + dz * dz)
        val head = 0.10f - (q - V3(0f, 0.50f, 0.02f)).length()
        return max(0f, max(trunk, head))
    }

    private fun inside(w: Array<M4>, q: V3): Float {
        val c = inBody(w[Joint.Chest.ordinal].rigidInverse().point(q))
        val h = w[Joint.Pelvis.ordinal].rigidInverse().point(q)
        return max(c, 0.14f - V3(h.x / 1.2f, h.y - h.y.coerceIn(-0.02f, 0.1f), h.z).length())
    }

    companion object {
        private const val STRETCH = 0.99999f
        private const val LEG = (FigureRig.THIGH_LEN + FigureRig.SHIN_LEN) * 0.99999f
        private const val ELBOW = 148f
        private const val KNEE = 150f
        /** The ball of the foot, from the ankle. */
        private val BALL = V3(0f, -FigureRig.ANKLE, 0.11f)
        private val SIGNS = floatArrayOf(1f, -1f)
        private val LEAN = listOf(Joint.Chest to 0.45f, Joint.Waist to 0.45f, Joint.Pelvis to 0.35f)
        private val BEND = listOf(Joint.Waist to 0.5f, Joint.Chest to 0.4f, Joint.Pelvis to 0.15f)

        /** Bend, turn and tilt, from and to (degrees). The hips are free; shoulders and hips have limits of their own. */
        private val LIMITS: Map<Joint, FloatArray> = buildMap {
            put(Joint.Waist, floatArrayOf(-28f, 48f, -32f, 32f, -28f, 28f))
            put(Joint.Chest, floatArrayOf(-24f, 36f, -30f, 30f, -22f, 22f))
            put(Joint.Neck, floatArrayOf(-34f, 36f, -42f, 42f, -28f, 28f))
            put(Joint.Head, floatArrayOf(-32f, 32f, -46f, 46f, -26f, 26f))
            for (j in listOf(Joint.ElbowL, Joint.ElbowR)) put(j, floatArrayOf(0f, ELBOW, 0f, 0f, 0f, 0f))
            for (j in listOf(Joint.KneeL, Joint.KneeR)) put(j, floatArrayOf(-KNEE, 0f, 0f, 0f, 0f, 0f))
            for (j in listOf(Joint.HandL, Joint.HandR)) put(j, floatArrayOf(-75f, 80f, -95f, 95f, -40f, 40f))
            for (j in listOf(Joint.FootL, Joint.FootR)) put(j, floatArrayOf(-58f, 42f, -38f, 38f, -32f, 32f))
        }

        private fun shoulder(s: Int) = if (s == 0) Joint.ShoulderL else Joint.ShoulderR
        private fun elbow(s: Int) = if (s == 0) Joint.ElbowL else Joint.ElbowR
        private fun hand(s: Int) = if (s == 0) Joint.HandL else Joint.HandR
        private fun hip(s: Int) = if (s == 0) Joint.HipL else Joint.HipR
        private fun knee(s: Int) = if (s == 0) Joint.KneeL else Joint.KneeR
        private fun foot(s: Int) = if (s == 0) Joint.FootL else Joint.FootR

        private fun axisZ(m: M4) = V3(m.m[8], m.m[9], m.m[10]).unit()

        /** Degrees between two directions. */
        private fun angle(a: V3, b: V3) = Math.toDegrees(kotlin.math.atan2(a.cross(b).length(), a.dot(b)).toDouble()).toFloat()

        /** The turning of a limb that hangs along [u], its front towards [z]. */
        private fun frame(u: V3, z: V3): M4 {
            val y = -u
            val f = z.without(u).let { if (it.length() < 1e-5f) u.across() else it.unit() }
            return M4.axes(y.cross(f), y, f)
        }

        /** From one end of a two-bone limb to the other when its middle joint is bent [deg] degrees. */
        private fun side(a: Float, b: Float, deg: Float) =
            sqrt(a * a + b * b + 2f * a * b * cos(Math.toRadians(deg.toDouble())).toFloat())

        /** The middle joint of a limb that spans [l] along [n], on the side [pole]. */
        private fun elbowAt(n: V3, pole: V3, l: Float, a: Float, b: Float): V3 {
            val x = (l * l + a * a - b * b) / (2f * l)
            val h = sqrt(max(0f, a * a - x * x))
            return n * x + pole * h
        }

        /** How far apart two poses are, the biggest difference of any value (for tests). */
        fun apart(a: FloatArray, b: FloatArray): Float {
            var d = 0f
            for (i in a.indices) d = max(d, abs(a[i] - b[i]))
            return d
        }
    }
}
