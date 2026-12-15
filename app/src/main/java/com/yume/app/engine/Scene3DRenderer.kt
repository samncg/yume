package com.yume.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A [Scene3D] as a picture: the ground grid and horizon, and over them the
 * objects, lit and casting shadows ([SceneRaster]). Also where a point on
 * the picture meets the ground, and where a point of the scene lands on it.
 */
object Scene3DRenderer {

    /** The finished picture's pixels, kept between renders of one size (the canvas overlay is drawn often). */
    class Buffers {
        internal var px = IntArray(0)
        internal val room = SceneRoom()
    }

    /**
     * Draws the scene at [w] x [h]. [fine] smooths edges and shadows;
     * without it the picture is quick enough to follow a finger. [selected]
     * is outlined in [accent].
     */
    fun render(
        scene: Scene3D, w: Int, h: Int, selected: Int = -1, accent: Int = 0xFF6FA8E8.toInt(),
        fine: Boolean = true, reuse: Bitmap? = null, buffers: Buffers = Buffers()
    ): Bitmap {
        val bmp = if (reuse != null && reuse.width == w && reuse.height == h && reuse.isMutable) reuse.also { it.eraseColor(0) }
            else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cam = SceneCam(scene, w, h)
        drawGround(Canvas(bmp), scene, cam, min(w, h) / 1000f)
        if (scene.objects.isEmpty()) return bmp
        if (buffers.px.size != w * h) buffers.px = IntArray(w * h)
        val px = buffers.px
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val solids = scene.objects.map { SceneSolid.of(it, if (fine) null else buffers.room) }
        SceneRaster(scene, cam, solids, fine, !fine, selected, accent, buffers.room).draw(px)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun drawGround(c: Canvas, scene: Scene3D, cam: SceneCam, scale: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = max(1f, 1.6f * scale); style = Paint.Style.STROKE }
        if (scene.grid) {
            val g = scene.gridSize.coerceAtLeast(0.05f)
            val reach = (scene.distance * 3f).coerceIn(4f, 60f)
            val lines = min(160, ceil(reach / g).toInt())
            val p = FloatArray(6)
            fun seg(x0: Float, z0: Float, x1: Float, z1: Float, strong: Boolean) {
                // In pieces, so each fades with its own distance.
                val pieces = 12
                for (s in 0 until pieces) {
                    val t0 = s / pieces.toFloat(); val t1 = (s + 1) / pieces.toFloat()
                    val ax = x0 + (x1 - x0) * t0; val az = z0 + (z1 - z0) * t0
                    val bx = x0 + (x1 - x0) * t1; val bz = z0 + (z1 - z0) * t1
                    cam.view(ax, 0f, az, p, 0)
                    cam.view(bx, 0f, bz, p, 3)
                    if (p[2] < SceneCam.NEAR && p[5] < SceneCam.NEAR) continue
                    if (p[2] < SceneCam.NEAR || p[5] < SceneCam.NEAR) {
                        val t = (SceneCam.NEAR - p[2]) / (p[5] - p[2])
                        val k = if (p[2] < SceneCam.NEAR) 0 else 3
                        p[k] = p[0] + (p[3] - p[0]) * t; p[k + 1] = p[1] + (p[4] - p[1]) * t; p[k + 2] = SceneCam.NEAR
                    }
                    val mx = (ax + bx) / 2f - scene.targetX; val mz = (az + bz) / 2f - scene.targetZ
                    val fade = (1f - sqrt(mx * mx + mz * mz) / reach).coerceIn(0f, 1f)
                    if (fade <= 0f) continue
                    paint.color = if (strong) 0x6A6FA8E8 else 0x55808898
                    paint.alpha = ((paint.alpha) * fade).toInt()
                    c.drawLine(
                        cam.cx + p[0] / p[2] * cam.focal, cam.cy - p[1] / p[2] * cam.focal,
                        cam.cx + p[3] / p[5] * cam.focal, cam.cy - p[4] / p[5] * cam.focal, paint
                    )
                }
            }
            val ox = floor(scene.targetX / g) * g
            val oz = floor(scene.targetZ / g) * g
            for (k in -lines..lines) {
                val x = ox + k * g
                seg(x, oz - lines * g, x, oz + lines * g, abs(x) < g * 0.01f)
                val z = oz + k * g
                seg(ox - lines * g, z, ox + lines * g, z, abs(z) < g * 0.01f)
            }
        }
        if (scene.horizon) {
            // Where the ground meets the sky: the level direction ahead.
            val fl = sqrt(cam.fx * cam.fx + cam.fz * cam.fz)
            if (fl > 1e-4f) {
                val dx = cam.fx / fl; val dz = cam.fz / fl
                val vy = dx * cam.ux + dz * cam.uz
                val vz = dx * cam.fx + dz * cam.fz
                if (vz > 1e-4f) {
                    val y = cam.cy - vy / vz * cam.focal
                    paint.color = 0x996FA8E8.toInt()
                    paint.strokeWidth = max(1f, 2f * scale)
                    c.drawLine(0f, y, c.width.toFloat(), y, paint)
                }
            }
        }
    }

    /**
     * Where the point ([u], [v]) of a [w] x [h] picture (0..1 across and
     * down) meets the level plane at height [planeY]: x, z, or null when
     * the ray misses it.
     */
    fun groundAt(scene: Scene3D, u: Float, v: Float, w: Int, h: Int, planeY: Float = 0f): FloatArray? {
        val cam = SceneCam(scene, w, h)
        val sx = (u * w - cam.cx) / cam.focal
        val sy = -(v * h - cam.cy) / cam.focal
        val dx = cam.fx + cam.rx * sx + cam.ux * sy
        val dy = cam.fy + cam.ry * sx + cam.uy * sy
        val dz = cam.fz + cam.rz * sx + cam.uz * sy
        if (abs(dy) < 1e-6f) return null
        val t = (planeY - cam.ey) / dy
        if (t <= 0f) return null
        return floatArrayOf(cam.ex + dx * t, cam.ez + dz * t)
    }

    /** Where the world point lands on a [w] x [h] picture, or null when it is behind the camera. */
    fun project(scene: Scene3D, x: Float, y: Float, z: Float, w: Int, h: Int): FloatArray? {
        val cam = SceneCam(scene, w, h)
        val p = FloatArray(3)
        cam.view(x, y, z, p, 0)
        if (p[2] < SceneCam.NEAR) return null
        return floatArrayOf(cam.cx + p[0] / p[2] * cam.focal, cam.cy - p[1] / p[2] * cam.focal)
    }
}
