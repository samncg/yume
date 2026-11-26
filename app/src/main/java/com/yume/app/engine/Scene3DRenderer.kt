package com.yume.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Draws a [Scene3D] into a picture with a small software rasteriser: a depth
 * buffer, smooth (Gouraud) light, shadows cast straight down the light onto
 * the ground, a thin outline where things meet, and the ground grid and
 * horizon under it all. Also answers which object (and body part) is under
 * a point, and where a point on the picture lands on the ground.
 */
object Scene3DRenderer {

    /** Working buffers kept between renders of one size (the canvas overlay re-renders often). */
    class Buffers {
        internal var n = 0
        internal var color = IntArray(0)
        internal var depth = FloatArray(0)
        internal var shadow = BooleanArray(0)
        internal var px = IntArray(0)

        internal fun ensure(size: Int) {
            if (size == n) {
                java.util.Arrays.fill(color, 0)
                java.util.Arrays.fill(depth, 0f)
                java.util.Arrays.fill(shadow, false)
                return
            }
            n = size
            color = IntArray(size); depth = FloatArray(size); shadow = BooleanArray(size); px = IntArray(size)
        }
    }

    /** A rendered scene: the picture, and which object / part each pixel shows (0 = none). */
    class Result(val bitmap: Bitmap, val ids: IntArray, val width: Int, val height: Int)

    private const val NEAR = 0.05f

    /** The camera: its eye, and right / up / forward unit vectors. */
    internal class Cam(scene: Scene3D, val w: Int, val h: Int) {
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
            var x = scene.targetX - ex; var y = scene.targetY - ey; var z = scene.targetZ - ez
            var l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
            fx = x / l; fy = y / l; fz = z / l
            // right = forward x up
            x = -fz; y = 0f; z = fx
            l = sqrt(x * x + z * z).coerceAtLeast(1e-6f)
            rx = x / l; ry = y; rz = z / l
            // up = right x forward
            ux = ry * fz - rz * fy; uy = rz * fx - rx * fz; uz = rx * fy - ry * fx
            focal = 0.5f * min(w, h) / tan(Math.toRadians(scene.fov / 2.0).toFloat())
        }

        /** World to view: x right, y up, z ahead. */
        fun view(px: Float, py: Float, pz: Float, out: FloatArray, at: Int) {
            val dx = px - ex; val dy = py - ey; val dz = pz - ez
            out[at] = dx * rx + dy * ry + dz * rz
            out[at + 1] = dx * ux + dy * uy + dz * uz
            out[at + 2] = dx * fx + dy * fy + dz * fz
        }
    }

    /** The light's direction (towards the light). */
    private fun light(scene: Scene3D): FloatArray {
        val t = Math.toRadians(scene.lightTurn.toDouble())
        val h = Math.toRadians(scene.lightHeight.toDouble())
        return floatArrayOf((sin(t) * cos(h)).toFloat(), sin(h).toFloat(), (cos(t) * cos(h)).toFloat())
    }

    /** The object's placement in the world. */
    internal fun objectMatrix(o: Object3D): M4 {
        val base = M4.translate(o.x, o.y, o.z).times(M4.rotY(o.turn)).times(M4.rotX(o.tip)).times(M4.rotZ(o.roll))
        return if (o.shape == Shape3D.Figure) {
            val k = o.sy / 1.75f
            base.times(M4.scale(k, k, k))
        } else base.times(M4.scale(o.sx, o.sy, o.sz))
    }

    private val partSphere by lazy { Meshes.sphere(10, 16) }

    /**
     * Calls [emit] for each piece of [o]: its world matrix, the mesh, the
     * scale inside the matrix (to light it right), and the body part (joint)
     * it belongs to, or -1.
     */
    private inline fun pieces(o: Object3D, emit: (M4, Mesh, Float, Float, Float, Int) -> Unit) {
        val om = objectMatrix(o)
        when (o.shape) {
            Shape3D.Figure -> {
                val joints = Body.jointMatrices(o.pose)
                for (p in Body.parts) {
                    val m = om.times(joints[p.joint]).times(M4.translate(p.cx, p.cy, p.cz)).times(M4.scale(p.rx, p.ry, p.rz))
                    emit(m, partSphere, p.rx, p.ry, p.rz, p.joint)
                }
            }
            Shape3D.Cube -> emit(om, Meshes.cube, o.sx, o.sy, o.sz, -1)
            Shape3D.Sphere -> emit(om, Meshes.ball, o.sx, o.sy, o.sz, -1)
            Shape3D.Cylinder -> emit(om, Meshes.cylinder, o.sx, o.sy, o.sz, -1)
            Shape3D.Cone -> emit(om, Meshes.cone, o.sx, o.sy, o.sz, -1)
        }
    }

    /**
     * The scene as a [w] x [h] picture. [selected] (object index) and
     * [selectedJoint] are tinted with [accent].
     */
    fun render(
        scene: Scene3D, w: Int, h: Int, selected: Int = -1, selectedJoint: Int = -1, accent: Int = 0xFF6FA8E8.toInt(),
        reuse: Bitmap? = null, buffers: Buffers? = null
    ): Result {
        val bmp = reuse?.takeIf { it.width == w && it.height == h && it.isMutable }?.also { it.eraseColor(0) }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cam = Cam(scene, w, h)
        val scale = min(w, h) / 1000f
        // Ground grid and horizon first, by Android's own line drawing.
        if (scene.grid || scene.horizon) drawGround(Canvas(bmp), scene, cam, scale)
        val n = w * h
        val buf = buffers ?: Buffers()
        buf.ensure(n)
        val color = buf.color
        val depth = buf.depth
        val ids = IntArray(n)
        val shadow = buf.shadow
        val l = light(scene)
        val tri = FloatArray(9)
        val vw = FloatArray(12 * 3)
        val inten = FloatArray(12)
        val world = FloatArray(3)
        val nrm = FloatArray(3)
        for ((oi, o) in scene.objects.withIndex()) {
            val base = o.color
            val br = (base shr 16) and 255; val bg = (base shr 8) and 255; val bb = base and 255
            pieces(o) { m, mesh, sx, sy, sz, joint ->
                val chosen = oi == selected && (selectedJoint < 0 || joint == selectedJoint)
                val r0 = if (chosen) (br * 0.55f + ((accent shr 16) and 255) * 0.45f) else br.toFloat()
                val g0 = if (chosen) (bg * 0.55f + ((accent shr 8) and 255) * 0.45f) else bg.toFloat()
                val b0 = if (chosen) (bb * 0.55f + (accent and 255) * 0.45f) else bb.toFloat()
                val id = ((oi + 1) shl 8) or (joint + 1)
                val vc = mesh.pos.size / 3
                // Every vertex to the world (and its light) and to the view.
                val wp = FloatArray(vc * 3)
                val vp = FloatArray(vc * 3)
                val li = FloatArray(vc)
                for (v in 0 until vc) {
                    m.point(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2], world, 0)
                    wp[v * 3] = world[0]; wp[v * 3 + 1] = world[1]; wp[v * 3 + 2] = world[2]
                    cam.view(world[0], world[1], world[2], vp, v * 3)
                    // Normals through the inverse transpose of the inner scale.
                    m.dir(mesh.nrm[v * 3] / (sx * sx), mesh.nrm[v * 3 + 1] / (sy * sy), mesh.nrm[v * 3 + 2] / (sz * sz), nrm, 0)
                    val nl = sqrt(nrm[0] * nrm[0] + nrm[1] * nrm[1] + nrm[2] * nrm[2]).coerceAtLeast(1e-9f)
                    val d = (nrm[0] * l[0] + nrm[1] * l[1] + nrm[2] * l[2]) / nl
                    val sky = (nrm[1] / nl) * 0.5f + 0.5f
                    li[v] = (0.26f + 0.62f * max(0f, d) + 0.14f * sky).coerceAtMost(1.05f)
                }
                val idx = mesh.idx
                var t = 0
                while (t < idx.size) {
                    val a = idx[t]; val b = idx[t + 1]; val c = idx[t + 2]
                    t += 3
                    // The shadow: the triangle pressed flat onto the ground along the light.
                    if (scene.shadows && l[1] > 0.05f) {
                        for ((k, v) in intArrayOf(a, b, c).withIndex()) {
                            val py = wp[v * 3 + 1]
                            if (py < -0.001f) { tri[0] = Float.NaN; break }
                            val gx = wp[v * 3] - l[0] * py / l[1]
                            val gz = wp[v * 3 + 2] - l[2] * py / l[1]
                            cam.view(gx, 0f, gz, tri, k * 3)
                        }
                        if (!tri[0].isNaN()) rasterShadow(cam, tri, shadow, w, h)
                    }
                    for ((k, v) in intArrayOf(a, b, c).withIndex()) {
                        vw[k * 3] = vp[v * 3]; vw[k * 3 + 1] = vp[v * 3 + 1]; vw[k * 3 + 2] = vp[v * 3 + 2]
                        inten[k] = li[v]
                    }
                    val count = clipNear(vw, inten, 3)
                    for (k in 1 until count - 1) {
                        rasterTri(cam, vw, inten, 0, k, k + 1, r0, g0, b0, id, color, depth, ids, w, h)
                    }
                }
            }
        }
        // Compose: ground and grid, shadows on them, the objects over all, outlined.
        val px = buf.px
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        for (i in 0 until n) {
            if (ids[i] != 0) {
                var c = color[i]
                val right = if ((i % w) + 1 < w) ids[i + 1] else 0
                val below = if (i + w < n) ids[i + w] else 0
                if (right != ids[i] || below != ids[i]) {
                    // An edge: a darker line, like a drawn outline.
                    c = (0xFF shl 24) or ((((c shr 16) and 255) * 0.45f).toInt() shl 16) or ((((c shr 8) and 255) * 0.45f).toInt() shl 8) or (((c and 255) * 0.45f).toInt())
                }
                px[i] = c
            } else if (shadow[i]) {
                // 35% black over whatever is there.
                val p = px[i]
                val a = (p ushr 24) / 255f
                val outA = a + 0.35f * (1f - a)
                val k = if (outA > 0f) a * 0.65f / outA else 0f
                px[i] = ((outA * 255f).toInt() shl 24) or
                    ((((p shr 16) and 255) * k).toInt() shl 16) or ((((p shr 8) and 255) * k).toInt() shl 8) or (((p and 255) * k).toInt())
            }
        }
        // Outlines also where an object meets nothing on its left / top.
        for (i in 0 until n) {
            if (ids[i] == 0) {
                val right = if ((i % w) + 1 < w) ids[i + 1] else 0
                val below = if (i + w < n) ids[i + w] else 0
                if (right != 0 || below != 0) {
                    val c = color[if (right != 0) i + 1 else i + w]
                    px[i] = (0xFF shl 24) or ((((c shr 16) and 255) * 0.45f).toInt() shl 16) or ((((c shr 8) and 255) * 0.45f).toInt() shl 8) or (((c and 255) * 0.45f).toInt())
                }
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return Result(bmp, ids, w, h)
    }

    /** Clips a polygon (view space, [count] vertices) against the near plane; returns the new count. */
    private fun clipNear(v: FloatArray, inten: FloatArray, count: Int): Int {
        var allIn = true
        for (k in 0 until count) if (v[k * 3 + 2] < NEAR) { allIn = false; break }
        if (allIn) return count
        val ov = FloatArray(v.size)
        val oi = FloatArray(inten.size)
        var n = 0
        for (k in 0 until count) {
            val j = (k + 1) % count
            val zk = v[k * 3 + 2]; val zj = v[j * 3 + 2]
            val inK = zk >= NEAR; val inJ = zj >= NEAR
            if (inK) {
                ov[n * 3] = v[k * 3]; ov[n * 3 + 1] = v[k * 3 + 1]; ov[n * 3 + 2] = zk; oi[n] = inten[k]; n++
            }
            if (inK != inJ) {
                val t = (NEAR - zk) / (zj - zk)
                ov[n * 3] = v[k * 3] + (v[j * 3] - v[k * 3]) * t
                ov[n * 3 + 1] = v[k * 3 + 1] + (v[j * 3 + 1] - v[k * 3 + 1]) * t
                ov[n * 3 + 2] = NEAR
                oi[n] = inten[k] + (inten[j] - inten[k]) * t
                n++
            }
        }
        System.arraycopy(ov, 0, v, 0, n * 3)
        System.arraycopy(oi, 0, inten, 0, n)
        return n
    }

    private fun rasterTri(
        cam: Cam, v: FloatArray, inten: FloatArray, a: Int, b: Int, c: Int,
        r0: Float, g0: Float, b0: Float, id: Int,
        color: IntArray, depth: FloatArray, ids: IntArray, w: Int, h: Int
    ) {
        val za = v[a * 3 + 2]; val zb = v[b * 3 + 2]; val zc = v[c * 3 + 2]
        if (za < NEAR * 0.999f || zb < NEAR * 0.999f || zc < NEAR * 0.999f) return
        val xa = cam.cx + v[a * 3] / za * cam.focal; val ya = cam.cy - v[a * 3 + 1] / za * cam.focal
        val xb = cam.cx + v[b * 3] / zb * cam.focal; val yb = cam.cy - v[b * 3 + 1] / zb * cam.focal
        val xc = cam.cx + v[c * 3] / zc * cam.focal; val yc = cam.cy - v[c * 3 + 1] / zc * cam.focal
        val area = (xb - xa) * (yc - ya) - (xc - xa) * (yb - ya)
        if (abs(area) < 1e-6f) return
        val minX = max(0, floor(min(xa, min(xb, xc))).toInt())
        val maxX = min(w - 1, ceil(max(xa, max(xb, xc))).toInt())
        val minY = max(0, floor(min(ya, min(yb, yc))).toInt())
        val maxY = min(h - 1, ceil(max(ya, max(yb, yc))).toInt())
        if (minX > maxX || minY > maxY) return
        val wa = 1f / za; val wb = 1f / zb; val wc = 1f / zc
        val inv = 1f / area
        for (y in minY..maxY) {
            val py = y + 0.5f
            for (x in minX..maxX) {
                val pxf = x + 0.5f
                var l0 = ((xb - pxf) * (yc - py) - (xc - pxf) * (yb - py)) * inv
                var l1 = ((xc - pxf) * (ya - py) - (xa - pxf) * (yc - py)) * inv
                var l2 = 1f - l0 - l1
                if (l0 < 0f || l1 < 0f || l2 < 0f) continue
                val iw = l0 * wa + l1 * wb + l2 * wc
                val i = y * w + x
                if (iw <= depth[i]) continue
                depth[i] = iw
                // Light, perspective-correct.
                l0 *= wa / iw; l1 *= wb / iw; l2 *= wc / iw
                val k = (l0 * inten[a] + l1 * inten[b] + l2 * inten[c]).coerceIn(0f, 1.1f)
                val r = (r0 * k).toInt().coerceIn(0, 255)
                val g = (g0 * k).toInt().coerceIn(0, 255)
                val bl = (b0 * k).toInt().coerceIn(0, 255)
                color[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                ids[i] = id
            }
        }
    }

    private fun rasterShadow(cam: Cam, v: FloatArray, shadow: BooleanArray, w: Int, h: Int) {
        val za = v[2]; val zb = v[5]; val zc = v[8]
        if (za < NEAR || zb < NEAR || zc < NEAR) return
        val xa = cam.cx + v[0] / za * cam.focal; val ya = cam.cy - v[1] / za * cam.focal
        val xb = cam.cx + v[3] / zb * cam.focal; val yb = cam.cy - v[4] / zb * cam.focal
        val xc = cam.cx + v[6] / zc * cam.focal; val yc = cam.cy - v[7] / zc * cam.focal
        val area = (xb - xa) * (yc - ya) - (xc - xa) * (yb - ya)
        if (abs(area) < 1e-6f) return
        val minX = max(0, floor(min(xa, min(xb, xc))).toInt())
        val maxX = min(w - 1, ceil(max(xa, max(xb, xc))).toInt())
        val minY = max(0, floor(min(ya, min(yb, yc))).toInt())
        val maxY = min(h - 1, ceil(max(ya, max(yb, yc))).toInt())
        if (minX > maxX || minY > maxY) return
        val inv = 1f / area
        for (y in minY..maxY) {
            val py = y + 0.5f
            for (x in minX..maxX) {
                val pxf = x + 0.5f
                val l0 = ((xb - pxf) * (yc - py) - (xc - pxf) * (yb - py)) * inv
                val l1 = ((xc - pxf) * (ya - py) - (xa - pxf) * (yc - py)) * inv
                if (l0 < 0f || l1 < 0f || l0 + l1 > 1f) continue
                shadow[y * w + x] = true
            }
        }
    }

    /** The ground grid (fading with distance) and the horizon line. */
    private fun drawGround(c: Canvas, scene: Scene3D, cam: Cam, scale: Float) {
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
                    if (p[2] < NEAR && p[5] < NEAR) continue
                    if (p[2] < NEAR || p[5] < NEAR) {
                        val t = (NEAR - p[2]) / (p[5] - p[2])
                        val k = if (p[2] < NEAR) 0 else 3
                        p[k] = p[0] + (p[3] - p[0]) * t; p[k + 1] = p[1] + (p[4] - p[1]) * t; p[k + 2] = NEAR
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
        val cam = Cam(scene, w, h)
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
        val cam = Cam(scene, w, h)
        val p = FloatArray(3)
        cam.view(x, y, z, p, 0)
        if (p[2] < NEAR) return null
        return floatArrayOf(cam.cx + p[0] / p[2] * cam.focal, cam.cy - p[1] / p[2] * cam.focal)
    }
}
