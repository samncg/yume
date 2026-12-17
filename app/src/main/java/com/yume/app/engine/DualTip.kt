package com.yume.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import org.json.JSONObject
import java.util.Random
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The second tip of a dual brush. It is stamped along the same stroke at its
 * own size and spacing, but lays no paint of its own: it decides where the
 * first tip's paint shows.
 */
data class DualTip(
    /** Imported or built-in stamp ([BrushAssets]); empty = round. */
    val shapeId: String = "",
    val hardness: Float = 0.8f,
    val grain: Float = 0f,
    val grainId: String = "",
    /** Diameter as a share of the brush's (0.05..2). */
    val size: Float = 0.5f,
    /** Stamp interval as a share of its own diameter. */
    val spacing: Float = 0.3f,
    /** How far stamps stray from the stroke, in brush radii (0..2). */
    val scatter: Float = 0.5f,
    /** Stamps laid each time (1..16). */
    val count: Int = 2,
    /** Random size change per stamp (0..1). */
    val sizeJitter: Float = 0.3f,
    /** 0 fixed, 1 follows the stroke, 2 follows pen tilt, 3 random. */
    val rotationMode: Int = 3,
    val rotation: Float = 0f,
    /** False: paint only where the second tip went. True: paint everywhere else. */
    val cutOut: Boolean = false,
    /** How completely the second tip decides (0..1). */
    val amount: Float = 1f
) {
    /** A brush with this tip, for [BrushDab]. */
    internal val tip: BrushPreset
        get() = BrushPreset(id = "dual", name = "", hardness = hardness, grain = grain, shapeId = shapeId, grainId = grainId)

    /** Equal keys make equal tips. */
    val tipKey: String get() = tip.dabKey

    fun toJson(): JSONObject = JSONObject().apply {
        put("shapeId", shapeId)
        put("hardness", hardness.toDouble())
        put("grain", grain.toDouble())
        put("grainId", grainId)
        put("size", size.toDouble())
        put("spacing", spacing.toDouble())
        put("scatter", scatter.toDouble())
        put("count", count)
        put("sizeJitter", sizeJitter.toDouble())
        put("rotationMode", rotationMode)
        put("rotation", rotation.toDouble())
        put("cutOut", cutOut)
        put("amount", amount.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject): DualTip {
            val d = DualTip()
            fun f(k: String, v: Float, lo: Float, hi: Float): Float =
                o.optDouble(k, v.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(lo, hi) else v }
            return DualTip(
                shapeId = o.optString("shapeId", ""),
                hardness = f("hardness", d.hardness, 0f, 1f),
                grain = f("grain", d.grain, 0f, 1f),
                grainId = o.optString("grainId", ""),
                size = f("size", d.size, 0.05f, 2f),
                spacing = f("spacing", d.spacing, 0.04f, 3f),
                scatter = f("scatter", d.scatter, 0f, 2f),
                count = o.optInt("count", d.count).coerceIn(1, 16),
                sizeJitter = f("sizeJitter", d.sizeJitter, 0f, 1f),
                rotationMode = o.optInt("rotationMode", d.rotationMode).coerceIn(0, 3),
                rotation = f("rotation", d.rotation, -360f, 360f),
                cutOut = o.optBoolean("cutOut", false),
                amount = f("amount", d.amount, 0f, 1f)
            )
        }

        /** The tip of [p], used as a second tip. */
        fun of(p: BrushPreset): DualTip = DualTip(
            shapeId = p.shapeId, hardness = p.hardness, grain = p.grain, grainId = p.grainId,
            spacing = p.spacing.coerceIn(0.1f, 3f), scatter = p.jitter.coerceIn(0f, 2f),
            rotationMode = p.rotationMode, rotation = p.rotation
        )
    }
}

/**
 * What the second tip has covered during one stroke, in document space: 256 px
 * tiles of coverage, made only where the tip went.
 */
class DualMask {
    private class Tile(val bmp: Bitmap, val canvas: Canvas)

    private val tiles = HashMap<Long, Tile>()
    private var dual = DualTip()
    private var levels: List<Bitmap> = emptyList()
    private var levelsKey = ""
    private val random = Random(0x2DA1)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private var started = false
    private var lastX = 0f
    private var lastY = 0f
    private var since = 0f
    private var px = IntArray(0)

    /** Share of the paint kept (0..256) for each coverage of the second tip. */
    val keep = IntArray(256)

    fun begin(d: DualTip) {
        release()
        dual = d
        started = false
        since = 0f
        val key = d.tipKey
        if (key != levelsKey || levels.any { it.isRecycled }) {
            // Halved copies: a 256 px stamp drawn at 10 px straight away
            // skips most of its pixels and flickers.
            val list = ArrayList<Bitmap>()
            var b = BrushDab.dab(d.tip)
            list.add(b)
            while (b.width > 8) {
                b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
                list.add(b)
            }
            levels = list
            levelsKey = key
        }
        for (m in 0..255) {
            val c = m / 255f
            val k = 1f - d.amount.coerceIn(0f, 1f) * (if (d.cutOut) c else 1f - c)
            keep[m] = (k * 256f).toInt().coerceIn(0, 256)
        }
    }

    fun release() {
        for (t in tiles.values) t.bmp.recycle()
        tiles.clear()
    }

    /**
     * The stroke reached ([x], [y]) at brush diameter [size]: calls [lay] for
     * every second-tip stamp due since the last call (centre, diameter, angle).
     */
    fun advance(x: Float, y: Float, size: Float, direction: Float, tilt: Float, lay: (Float, Float, Float, Float) -> Unit) {
        val d = max(1.5f, size * dual.size)
        val step = max(0.8f, d * dual.spacing)
        if (!started) {
            started = true
            lastX = x
            lastY = y
            since = 0f
            group(x, y, size, d, direction, tilt, lay)
            return
        }
        val dist = hypot(x - lastX, y - lastY)
        var at = step - since
        var guard = 0
        while (at <= dist && guard++ < 1024) {
            val f = at / max(dist, 1e-4f)
            group(lastX + (x - lastX) * f, lastY + (y - lastY) * f, size, d, direction, tilt, lay)
            since = 0f
            at += step
        }
        since = if (guard == 0) since + dist else (dist - (at - step)).coerceAtLeast(0f)
        lastX = x
        lastY = y
    }

    private fun group(
        x: Float, y: Float, size: Float, d: Float, direction: Float, tilt: Float,
        lay: (Float, Float, Float, Float) -> Unit
    ) {
        for (i in 0 until dual.count.coerceIn(1, 16)) {
            var sx = x
            var sy = y
            if (dual.scatter > 0f) {
                val a = random.nextFloat() * 6.2831855f
                val r = sqrt(random.nextFloat()) * dual.scatter * size * 0.5f
                sx += kotlin.math.cos(a) * r
                sy += kotlin.math.sin(a) * r
            }
            val sz = if (dual.sizeJitter > 0f) d * (1f - dual.sizeJitter * 0.8f * random.nextFloat()) else d
            val ang = when (dual.rotationMode) {
                1 -> direction
                2 -> tilt
                3 -> random.nextFloat() * 360f
                else -> 0f
            } + dual.rotation
            lay(sx, sy, max(1f, sz), ang)
        }
    }

    /** Stamps the second tip; [bounds] becomes the pixels it can reach. */
    fun stamp(x: Float, y: Float, size: Float, angle: Float, bounds: Rect) {
        val half = size * 0.5f
        val r = (if (angle % 360f != 0f) half * 1.4143f else half) + 1f
        bounds.set(floor(x - r).toInt(), floor(y - r).toInt(), ceil(x + r).toInt(), ceil(y + r).toInt())
        val src = levels.lastOrNull { it.width >= size } ?: levels.firstOrNull() ?: return
        dst.set(x - half, y - half, x + half, y + half)
        for (ty in Math.floorDiv(bounds.top, T)..Math.floorDiv(bounds.bottom - 1, T)) {
            for (tx in Math.floorDiv(bounds.left, T)..Math.floorDiv(bounds.right - 1, T)) {
                if (tx < 0 || ty < 0) continue
                val t = tiles.getOrPut(key(tx, ty)) {
                    val b = AllocTracker.bitmap("stroke.dual", T, T)
                    Tile(b, Canvas(b))
                }
                val s = t.canvas.save()
                t.canvas.translate(-(tx * T).toFloat(), -(ty * T).toFloat())
                if (angle % 360f != 0f) t.canvas.rotate(angle, x, y)
                t.canvas.drawBitmap(src, null, dst, paint)
                t.canvas.restoreToCount(s)
            }
        }
    }

    /**
     * Coverage over the [w] x [h] px at ([left], [top]), all inside one
     * 256 px tile: ARGB whose alpha is the coverage, or null when it is empty.
     */
    fun read(left: Int, top: Int, w: Int, h: Int): IntArray? {
        val tx = left / T
        val ty = top / T
        val t = tiles[key(tx, ty)] ?: return null
        if (px.size < w * h) px = IntArray(w * h)
        t.bmp.getPixels(px, 0, w, left - tx * T, top - ty * T, w, h)
        return px
    }

    /** Applies the second tip to a whole picture of a stroke (previews). */
    fun modulate(stroke: Bitmap) {
        val row = IntArray(T * T)
        for (ty in 0..(stroke.height - 1) / T) for (tx in 0..(stroke.width - 1) / T) {
            val w = min(T, stroke.width - tx * T)
            val h = min(T, stroke.height - ty * T)
            stroke.getPixels(row, 0, w, tx * T, ty * T, w, h)
            val m = read(tx * T, ty * T, w, h)
            for (i in 0 until w * h) {
                val c = row[i]
                val a = ((c ushr 24) * keep[if (m == null) 0 else m[i] ushr 24]) shr 8
                row[i] = (a shl 24) or (c and 0xFFFFFF)
            }
            stroke.setPixels(row, 0, w, tx * T, ty * T, w, h)
        }
    }

    private fun key(tx: Int, ty: Int) = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)

    private companion object {
        const val T = 256
    }
}
