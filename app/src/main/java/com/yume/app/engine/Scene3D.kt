package com.yume.app.engine

import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/** What a 3D object is. */
enum class Shape3D(val label: String) {
    Figure("Figure"), Cube("Cube"), Sphere("Sphere"), Cylinder("Cylinder"), Cone("Cone")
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
    val pose: FloatArray? = null,
    /** Guide lines on the surface: a figure's centre, face and contour lines, a shape's middle lines. */
    val guides: Boolean = shape == Shape3D.Figure,
    /** Which body a figure has. */
    val body: FigureBody = FigureBody.Male
) {
    override fun equals(other: Any?): Boolean = other is Object3D && other.shape == shape && other.x == x && other.y == y && other.z == z &&
        other.turn == turn && other.tip == tip && other.roll == roll && other.sx == sx && other.sy == sy && other.sz == sz &&
        other.color == color && other.guides == guides && other.body == body && (other.pose?.contentEquals(pose) ?: (pose == null))

    override fun hashCode(): Int = shape.hashCode() * 31 + x.hashCode() * 17 + z.hashCode() + (pose?.contentHashCode() ?: 0)
}

/** What a light is, as in Blender. */
enum class LightType(val label: String, val about: String) {
    Point("Point", "Shines every way from one spot, like a bulb. Fades with distance."),
    Sun("Sun", "Even light from one direction. Only where it aims matters, not how far away it is."),
    Spot("Spot", "A cone of light, as wide and as soft at the edge as you set it."),
    Area("Area", "A glowing panel, like a window or a softbox: soft light and soft shadows.")
}

/** A light: where it is ([x], [y], [z]) and what it aims at ([tx], [ty], [tz]; a point light aims nowhere). */
data class Light3D(
    val type: LightType,
    val x: Float,
    val y: Float,
    val z: Float,
    val tx: Float = 0f,
    val ty: Float = 0.9f,
    val tz: Float = 0f,
    val color: Int = 0xFFFFFFFF.toInt(),
    /** 1 fully lights a surface facing it (a point, spot or area light: from 2 m). */
    val strength: Float = 1f,
    val on: Boolean = true,
    val shadows: Boolean = true,
    /** How soft its shadows are, 0 to 1: the size of the bulb, or of the sun in the sky. An area light goes by its own size. */
    val soft: Float = 0.15f,
    /** A spot's full angle (degrees), and how much of it fades out (0 a hard edge, 1 fading from the middle). */
    val angle: Float = 45f,
    val blend: Float = 0.25f,
    /** An area light's panel (metres). */
    val width: Float = 1f,
    val height: Float = 1f
) {
    val aims: Boolean get() = type != LightType.Point

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("x", x.toDouble()); put("y", y.toDouble()); put("z", z.toDouble())
        put("tx", tx.toDouble()); put("ty", ty.toDouble()); put("tz", tz.toDouble())
        put("color", color); put("strength", strength.toDouble()); put("on", on); put("shadows", shadows)
        put("soft", soft.toDouble()); put("angle", angle.toDouble()); put("blend", blend.toDouble())
        put("width", width.toDouble()); put("height", height.toDouble())
    }

    companion object {
        const val MAX_STRENGTH = 5f

        /** A new light of [type] aimed at ([tx], [ty], [tz]), to the side of a camera looking from [yaw]. */
        fun create(type: LightType, tx: Float = 0f, ty: Float = 0.9f, tz: Float = 0f, yaw: Float = 20f, side: Float = 35f): Light3D {
            val a = Math.toRadians((yaw + side).toDouble())
            val far = when (type) { LightType.Sun -> 1.5f; LightType.Point -> 0.9f; LightType.Spot -> 1.3f; LightType.Area -> 1.3f }
            val up = when (type) { LightType.Sun -> 1.5f; LightType.Point -> 0.7f; LightType.Spot -> 1.3f; LightType.Area -> 0.7f }
            return Light3D(
                type, tx + (sin(a) * far).toFloat(), ty + up, tz + (cos(a) * far).toFloat(), tx, ty, tz,
                soft = if (type == LightType.Sun) 0.08f else 0.15f
            )
        }

        /** The one light of a scene saved before there were several: a sun from [turn] degrees round and [height] degrees up. */
        fun fromAngles(turn: Float, height: Float, tx: Float = 0f, ty: Float = 0.9f, tz: Float = 0f): Light3D {
            val t = Math.toRadians(turn.toDouble())
            val h = Math.toRadians(height.toDouble())
            val d = 2.1
            return Light3D(
                LightType.Sun, tx + (sin(t) * cos(h) * d).toFloat(), ty + (sin(h) * d).toFloat(), tz + (cos(t) * cos(h) * d).toFloat(),
                tx, ty, tz, soft = 0.08f
            )
        }

        private fun JSONObject.f(key: String, def: Float) = optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def

        fun fromJson(j: JSONObject?): Light3D? {
            if (j == null) return null
            val type = runCatching { LightType.valueOf(j.optString("type")) }.getOrNull() ?: return null
            return Light3D(
                type, j.f("x", 1f), j.f("y", 2f), j.f("z", 1f), j.f("tx", 0f), j.f("ty", 0.9f), j.f("tz", 0f),
                j.optInt("color", 0xFFFFFFFF.toInt()), j.f("strength", 1f).coerceIn(0f, MAX_STRENGTH),
                j.optBoolean("on", true), j.optBoolean("shadows", true), j.f("soft", 0.15f).coerceIn(0f, 1f),
                j.f("angle", 45f).coerceIn(MIN_ANGLE, MAX_ANGLE), j.f("blend", 0.25f).coerceIn(0f, 1f),
                j.f("width", 1f).coerceIn(MIN_SIZE, MAX_SIZE), j.f("height", 1f).coerceIn(MIN_SIZE, MAX_SIZE)
            )
        }

        const val MIN_ANGLE = 5f
        const val MAX_ANGLE = 160f
        const val MIN_SIZE = 0.05f
        const val MAX_SIZE = 6f
    }
}

/**
 * A 3D reference scene drawn over the canvas: a camera orbiting a point,
 * lights, objects, and a perspective grid on the ground. Immutable: every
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
    val lights: List<Light3D> = listOf(Light3D.fromAngles(40f, 50f)),
    /** Light from all around (the sky), so shadows are never black. */
    val ambient: Float = 0.3f,
    val shadows: Boolean = true,
    val grid: Boolean = true,
    /** Grid spacing, metres. */
    val gridSize: Float = 0.5f,
    val horizon: Boolean = true,
    /** Drawn over the canvas (off until the 3D panel puts something in it). */
    val visible: Boolean = false,
    val opacity: Float = 0.85f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("yaw", yaw.toDouble()); put("pitch", pitch.toDouble()); put("distance", distance.toDouble()); put("fov", fov.toDouble())
        put("tx", targetX.toDouble()); put("ty", targetY.toDouble()); put("tz", targetZ.toDouble())
        put("lights", JSONArray().apply { for (l in lights) put(l.toJson()) })
        put("ambient", ambient.toDouble())
        put("shadows", shadows); put("grid", grid); put("gridSize", gridSize.toDouble()); put("horizon", horizon)
        put("visible", visible); put("opacity", opacity.toDouble())
        put("objects", JSONArray().apply {
            for (o in objects) put(JSONObject().apply {
                put("shape", o.shape.name)
                put("x", o.x.toDouble()); put("y", o.y.toDouble()); put("z", o.z.toDouble())
                put("turn", o.turn.toDouble()); put("tip", o.tip.toDouble()); put("roll", o.roll.toDouble())
                put("sx", o.sx.toDouble()); put("sy", o.sy.toDouble()); put("sz", o.sz.toDouble())
                put("color", o.color); put("guides", o.guides)
                if (o.shape == Shape3D.Figure) put("body", o.body.name)
                o.pose?.let { p -> put("pose", JSONArray().apply { for (v in p) put(v.toDouble()) }) }
            })
        })
    }

    companion object {
        const val MAX_OBJECTS = 24
        const val MAX_LIGHTS = 8

        fun fromJson(o: JSONObject?): Scene3D? {
            if (o == null) return null
            fun f(key: String, def: Float) = o.optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def
            val objs = ArrayList<Object3D>()
            val arr = o.optJSONArray("objects")
            if (arr != null) for (i in 0 until minOf(arr.length(), MAX_OBJECTS)) {
                val j = arr.optJSONObject(i) ?: continue
                val shape = runCatching { Shape3D.valueOf(j.optString("shape")) }.getOrNull() ?: continue
                fun g(key: String, def: Float) = j.optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def
                objs.add(
                    Object3D(
                        shape, g("x", 0f), g("y", 0f), g("z", 0f), g("turn", 0f), g("tip", 0f), g("roll", 0f),
                        g("sx", 1f).coerceIn(0.05f, 20f), g("sy", 1f).coerceIn(0.05f, 20f), g("sz", 1f).coerceIn(0.05f, 20f),
                        j.optInt("color", 0xFFD8CFC4.toInt()), if (shape == Shape3D.Figure) readPose(j.optJSONArray("pose")) else null,
                        j.optBoolean("guides", shape == Shape3D.Figure),
                        runCatching { FigureBody.valueOf(j.optString("body")) }.getOrDefault(FigureBody.Male)
                    )
                )
            }
            val tx = f("tx", 0f)
            val ty = f("ty", 0.9f)
            val tz = f("tz", 0f)
            val la = o.optJSONArray("lights")
            val lights = if (la == null) {
                // Saved with a single light, given by two angles: the same sun, the first in the list.
                listOf(Light3D.fromAngles(f("lightTurn", 40f), f("lightHeight", 50f).coerceIn(5f, 90f), tx, ty, tz))
            } else (0 until minOf(la.length(), MAX_LIGHTS)).mapNotNull { Light3D.fromJson(la.optJSONObject(it)) }
            return Scene3D(
                objs, f("yaw", 20f), f("pitch", 12f).coerceIn(-89f, 89f), f("distance", 4.2f).coerceIn(0.3f, 100f), f("fov", 40f).coerceIn(10f, 120f),
                tx, ty, tz, lights, f("ambient", 0.3f).coerceIn(0f, 2f),
                o.optBoolean("shadows", true), o.optBoolean("grid", true), f("gridSize", 0.5f).coerceIn(0.05f, 10f),
                o.optBoolean("horizon", true), o.optBoolean("visible", true), f("opacity", 0.85f).coerceIn(0.05f, 1f)
            )
        }

        private fun readPose(a: JSONArray?): FloatArray {
            val pose = FloatArray(Joint.POSE_SIZE) { k ->
                if (a != null && k < a.length()) a.optDouble(k, 0.0).toFloat().takeIf { it.isFinite() } ?: 0f else 0f
            }
            // From before there was a waist: the trunk's bend is shared between it and the chest.
            if (a != null && a.length() <= Joint.OLD_POSE_SIZE) for (k in 0 until Joint.PER) {
                val half = pose[Joint.Chest.at + k] / 2f
                pose[Joint.Chest.at + k] = half
                pose[Joint.Waist.at + k] = half
            }
            return pose
        }

        /** A new object of [shape], standing on the ground at ([x], [z]). */
        fun create(shape: Shape3D, x: Float = 0f, z: Float = 0f, body: FigureBody = FigureBody.Male): Object3D = when (shape) {
            Shape3D.Figure -> Object3D(shape, x, 0f, z, sx = body.tall, sy = body.tall, sz = body.tall, pose = Poses.named("Stand"), body = body)
            Shape3D.Cube -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.6f, sz = 0.6f, color = 0xFFC9D3DE.toInt())
            Shape3D.Sphere -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.6f, sz = 0.6f, color = 0xFFE2C9C2.toInt())
            Shape3D.Cylinder -> Object3D(shape, x, 0f, z, sx = 0.5f, sy = 0.9f, sz = 0.5f, color = 0xFFCFDCC8.toInt())
            Shape3D.Cone -> Object3D(shape, x, 0f, z, sx = 0.6f, sy = 0.8f, sz = 0.6f, color = 0xFFE3D7B5.toInt())
        }
    }
}
