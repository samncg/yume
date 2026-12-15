package com.yume.app.engine

/**
 * The figure's joints, parent first (but for [Waist], added later, between
 * the hips and the chest). [ox], [oy], [oz] is where the joint sits on its
 * parent (metres, figure facing +z, its left at +x, 1.75 m tall); [down]
 * marks limbs that hang down from their joint (so "bend" always swings the
 * far end forwards). The numbers match tools/figure/Sculpt.java.
 */
enum class Joint(val label: String, val parent: Int, val ox: Float, val oy: Float, val oz: Float, val down: Boolean) {
    Pelvis("Hips", -1, 0f, 0.96f, 0f, false),
    Chest("Chest", 16, 0f, 0.13f, -0.004f, false),
    Neck("Neck", 1, 0f, 0.298f, -0.012f, false),
    Head("Head", 2, 0f, 0.107f, 0.022f, false),
    ShoulderL("Left upper arm", 1, 0.176f, 0.222f, 0.004f, true),
    ElbowL("Left forearm", 4, 0f, -0.295f, 0f, true),
    HandL("Left hand", 5, 0f, -0.255f, 0f, true),
    ShoulderR("Right upper arm", 1, -0.176f, 0.222f, 0.004f, true),
    ElbowR("Right forearm", 7, 0f, -0.295f, 0f, true),
    HandR("Right hand", 8, 0f, -0.255f, 0f, true),
    HipL("Left thigh", 0, 0.088f, -0.042f, 0f, true),
    KneeL("Left shin", 10, 0f, -0.432f, 0f, true),
    FootL("Left foot", 11, 0f, -0.408f, 0f, true),
    HipR("Right thigh", 0, -0.088f, -0.042f, 0f, true),
    KneeR("Right shin", 13, 0f, -0.432f, 0f, true),
    FootR("Right foot", 14, 0f, -0.408f, 0f, true),
    Waist("Waist", 0, 0f, 0.08f, -0.012f, false);

    /** Where this joint's three values start in a pose. */
    val at: Int get() = if (ordinal < 16) ordinal * PER else WAIST

    companion object {
        /** Pose values per joint: bend, turn, tilt (degrees). */
        const val PER = 3

        /**
         * The first 49 values are as they were when the figure was made of
         * separate parts (16 joints, then how far the hips are raised), so
         * those poses open as they are, and an older Yume still reads new
         * ones.
         */
        const val ROOT_Y = 48
        const val OLD_POSE_SIZE = 49
        const val ROOT_X = 49
        const val ROOT_Z = 50
        private const val WAIST = 51

        /**
         * Fingers of the left, then the right hand: index to little finger,
         * thumb, and how far they spread (-1 straight, 0 at ease, 1 closed).
         */
        const val HANDS = 54
        const val HAND_SIZE = 6
        const val POSE_SIZE = HANDS + 2 * HAND_SIZE

        /** Joints in an order where every parent comes before its children. */
        val order: List<Joint> by lazy { listOf(Pelvis, Waist) + entries.filter { it != Pelvis && it != Waist } }
    }
}

/**
 * The figure's bodies. Both have the same joints, so a pose fits either;
 * they differ in their surface, how far apart the shoulders and hips are,
 * and how tall a new one is (metres).
 */
enum class FigureBody(val label: String, internal val mesh: String, val shoulderX: Float, val hipX: Float, val tall: Float) {
    Male("Male", "yume/figure_male.bin", 0.176f, 0.088f, 1.78f),
    Female("Female", "yume/figure_female.bin", 0.154f, 0.090f, 1.66f)
}

/** Ready-made hands: how far each finger is closed (index to little finger, thumb), and the spread. */
enum class HandShape(val label: String, val v: FloatArray) {
    Relaxed("Relaxed", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f)),
    Open("Open", floatArrayOf(-1f, -1f, -1f, -1f, -1f, 0.9f)),
    Flat("Flat", floatArrayOf(-1f, -1f, -1f, -1f, -0.2f, -0.7f)),
    Fist("Fist", floatArrayOf(1f, 1f, 1f, 1f, 1f, -0.6f)),
    Grip("Grip", floatArrayOf(0.52f, 0.54f, 0.56f, 0.60f, 0.45f, -0.3f)),
    Point("Point", floatArrayOf(-1f, 0.95f, 1f, 1f, 0.9f, -0.2f)),
    Peace("Peace", floatArrayOf(-1f, -1f, 1f, 1f, 1f, 0.6f)),
    Pinch("Pinch", floatArrayOf(0.48f, 0.15f, 0.02f, -0.1f, 0.5f, 0f))
}

/** Named poses for the figure. */
object Poses {
    private fun pose(
        vararg values: Pair<Joint, Triple<Float, Float, Float>>, rootY: Float = 0f,
        left: HandShape = HandShape.Relaxed, right: HandShape = HandShape.Relaxed
    ): FloatArray {
        val p = FloatArray(Joint.POSE_SIZE)
        for ((j, v) in values) {
            p[j.at] = v.first
            p[j.at + 1] = v.second
            p[j.at + 2] = v.third
        }
        p[Joint.ROOT_Y] = rootY
        left.v.copyInto(p, Joint.HANDS)
        right.v.copyInto(p, Joint.HANDS + Joint.HAND_SIZE)
        return p
    }

    private fun b(bend: Float, turn: Float = 0f, tilt: Float = 0f) = Triple(bend, turn, tilt)

    val all: List<Pair<String, FloatArray>> = listOf(
        "Stand" to pose(
            Joint.ShoulderL to b(2f, 0f, 11f), Joint.ShoulderR to b(2f, 0f, -11f), Joint.ElbowL to b(12f), Joint.ElbowR to b(12f),
            Joint.HipL to b(0f, 4f, 3f), Joint.HipR to b(0f, -4f, -3f), Joint.FootL to b(0f, 0f, -3f), Joint.FootR to b(0f, 0f, 3f)
        ),
        "Hip shot" to pose(
            Joint.Pelvis to b(0f, -4f, -7f), Joint.Waist to b(-3f, 2f, 8f), Joint.Chest to b(3f, 4f, 6f), Joint.Neck to b(2f, 4f, -3f), Joint.Head to b(4f, 12f, -5f),
            Joint.HipL to b(22f, 14f, 10f), Joint.KneeL to b(-34f), Joint.FootL to b(12f, 0f, -2f),
            Joint.HipR to b(-2f, -6f, 4f), Joint.KneeR to b(-2f), Joint.FootR to b(4f, 0f, 3f),
            Joint.ShoulderL to b(-6f, 0f, 14f), Joint.ElbowL to b(20f), Joint.ShoulderR to b(-14f, -38f, -32f), Joint.ElbowR to b(92f), Joint.HandR to b(10f, 40f, 0f),
            rootY = -0.008f
        ),
        "T-pose" to pose(
            Joint.ShoulderL to b(0f, 0f, 88f), Joint.ShoulderR to b(0f, 0f, -88f), left = HandShape.Flat, right = HandShape.Flat
        ),
        "A-pose" to pose(
            Joint.ShoulderL to b(0f, 0f, 45f), Joint.ShoulderR to b(0f, 0f, -45f), Joint.HipL to b(0f, 0f, 6f), Joint.HipR to b(0f, 0f, -6f),
            Joint.FootL to b(0f, 0f, -6f), Joint.FootR to b(0f, 0f, 6f), left = HandShape.Flat, right = HandShape.Flat, rootY = -0.005f
        ),
        "Walk" to pose(
            Joint.Pelvis to b(2f, -6f), Joint.Waist to b(1f, 5f), Joint.Chest to b(3f, 8f), Joint.Head to b(-3f, -5f),
            Joint.HipL to b(24f, 4f), Joint.KneeL to b(-6f), Joint.FootL to b(4f),
            Joint.HipR to b(-16f, 4f), Joint.KneeR to b(-30f), Joint.FootR to b(14f),
            Joint.ShoulderL to b(-24f, 0f, 8f), Joint.ElbowL to b(14f), Joint.ShoulderR to b(22f, 0f, -8f), Joint.ElbowR to b(28f),
            rootY = -0.045f
        ),
        "Run" to pose(
            Joint.Pelvis to b(12f, -8f), Joint.Waist to b(5f, 6f), Joint.Chest to b(7f, 12f), Joint.Neck to b(-8f), Joint.Head to b(-10f, -8f),
            Joint.HipL to b(72f, 4f), Joint.KneeL to b(-78f), Joint.FootL to b(6f),
            Joint.HipR to b(-12f, 4f), Joint.KneeR to b(-78f), Joint.FootR to b(-30f),
            Joint.ShoulderL to b(-48f, 0f, 12f), Joint.ElbowL to b(88f), Joint.ShoulderR to b(48f, 0f, -10f), Joint.ElbowR to b(92f),
            rootY = 0.05f, left = HandShape.Grip, right = HandShape.Grip
        ),
        "Sit" to pose(
            Joint.Waist to b(4f), Joint.Chest to b(4f), Joint.Head to b(-4f),
            Joint.HipL to b(86f, 4f, 6f), Joint.KneeL to b(-86f), Joint.HipR to b(86f, -4f, -6f), Joint.KneeR to b(-86f),
            Joint.ShoulderL to b(26f, 10f, 8f), Joint.ElbowL to b(48f), Joint.ShoulderR to b(26f, -10f, -8f), Joint.ElbowR to b(48f),
            rootY = -0.43f
        ),
        "Crouch" to pose(
            Joint.Pelvis to b(22f), Joint.Waist to b(16f), Joint.Chest to b(14f), Joint.Neck to b(-14f), Joint.Head to b(-22f),
            Joint.HipL to b(112f, 14f, 14f), Joint.KneeL to b(-128f), Joint.FootL to b(38f),
            Joint.HipR to b(112f, -14f, -14f), Joint.KneeR to b(-128f), Joint.FootR to b(38f),
            Joint.ShoulderL to b(50f, 0f, 10f), Joint.ElbowL to b(50f), Joint.ShoulderR to b(50f, 0f, -10f), Joint.ElbowR to b(50f),
            rootY = -0.50f
        ),
        "Kneel" to pose(
            Joint.Head to b(4f),
            Joint.HipL to b(88f, 4f, 2f), Joint.KneeL to b(-88f), Joint.HipR to b(0f), Joint.KneeR to b(-88f), Joint.FootR to b(-56f),
            Joint.ShoulderL to b(30f, 14f, 8f), Joint.ElbowL to b(52f), Joint.ShoulderR to b(6f, 0f, -12f), Joint.ElbowR to b(18f),
            rootY = -0.42f
        ),
        "Jump" to pose(
            Joint.Waist to b(-6f), Joint.Chest to b(-8f), Joint.Head to b(-10f),
            Joint.HipL to b(68f), Joint.KneeL to b(-104f), Joint.FootL to b(-24f), Joint.HipR to b(8f), Joint.KneeR to b(-46f), Joint.FootR to b(-40f),
            Joint.ShoulderL to b(0f, 0f, 150f), Joint.ElbowL to b(16f), Joint.ShoulderR to b(0f, 0f, -150f), Joint.ElbowR to b(16f),
            rootY = 0.30f, left = HandShape.Open, right = HandShape.Open
        ),
        "Reach" to pose(
            Joint.Waist to b(0f, 0f, 5f), Joint.Chest to b(-3f, 4f, 7f), Joint.Neck to b(-8f), Joint.Head to b(-14f, 10f),
            Joint.ShoulderR to b(165f, 0f, -5f), Joint.ElbowR to b(8f), Joint.ShoulderL to b(0f, 0f, 14f), Joint.ElbowL to b(18f),
            Joint.HipL to b(0f, 4f, 3f), Joint.HipR to b(0f, -4f, -3f), right = HandShape.Open
        ),
        "Think" to pose(
            Joint.Waist to b(3f), Joint.Chest to b(6f), Joint.Neck to b(6f), Joint.Head to b(8f, 0f, 6f),
            Joint.ShoulderR to b(40f, 22f, -6f), Joint.ElbowR to b(136f), Joint.HandR to b(-12f, 30f),
            Joint.ShoulderL to b(24f, -44f, 14f), Joint.ElbowL to b(94f), Joint.HipL to b(2f, 6f, 4f), Joint.HipR to b(-2f, -6f, -2f),
            right = HandShape.Grip
        )
    )

    fun named(name: String): FloatArray = (all.firstOrNull { it.first == name } ?: all.first()).second.copyOf()

    /** The pose seen in a mirror: left and right swapped. */
    fun mirrored(p: FloatArray): FloatArray {
        val q = p.copyOf(Joint.POSE_SIZE)
        val half = Joint.HANDS + Joint.HAND_SIZE
        fun put(from: Joint, to: Joint) {
            q[to.at] = p[from.at]
            q[to.at + 1] = -p[from.at + 1]
            q[to.at + 2] = -p[from.at + 2]
        }
        for (j in Joint.entries) {
            val other = when {
                j.name.endsWith("L") -> Joint.valueOf(j.name.dropLast(1) + "R")
                j.name.endsWith("R") -> Joint.valueOf(j.name.dropLast(1) + "L")
                else -> j
            }
            put(j, other)
        }
        q[Joint.ROOT_X] = -p[Joint.ROOT_X]
        for (k in 0 until Joint.HAND_SIZE) {
            q[Joint.HANDS + k] = p[half + k]
            q[half + k] = p[Joint.HANDS + k]
        }
        return q
    }
}
