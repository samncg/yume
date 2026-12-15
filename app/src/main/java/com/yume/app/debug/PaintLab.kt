package com.yume.app.debug

import android.graphics.Bitmap
import android.util.Log
import com.yume.app.YumeApp
import com.yume.app.engine.BrushCategory
import com.yume.app.engine.BrushLibrary
import com.yume.app.engine.BrushPreset
import com.yume.app.engine.DrawingEngine
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.History
import com.yume.app.engine.InputEvent
import com.yume.app.engine.TileStoreConfig
import com.yume.app.engine.Tool
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Debug-only: paints a sheet of test strokes with the real-paint brushes and
 * writes it to `files/paintlab.png`, for judging how paint drags, mixes and
 * runs dry. Run with
 *
 *     adb shell am start -n com.yume.app/.MainActivity --ez yume_harness true --es yume_harness_only paintlab
 *     adb exec-out run-as com.yume.app cat files/paintlab.png > paintlab.png
 */
object PaintLab {
    private const val TAG = "PaintLab"
    private const val W = 2400
    private const val H = 1900

    private class Lab(val session: DrawingSession, val engine: DrawingEngine) {
        fun use(p: BrushPreset) {
            session.presets = session.presets.filter { it.id != p.id } + p
            session.category = p.category
            session.activePresetId = p.id
            session.tool = when (p.category) {
                BrushCategory.Brush -> Tool.Brush
                BrushCategory.Eraser -> Tool.Eraser
                BrushCategory.Smudge -> Tool.Smudge
            }
            session.runCommands()
        }

        fun lib(id: String, size: Float, tweak: (BrushPreset) -> BrushPreset = { it }) =
            use(tweak(BrushLibrary.defaults.first { it.id == id }.copy(size = size)))

        /** A straight-ish stroke with a gentle wave and a pressure swell. */
        fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, wave: Float = 6f, p0: Float = 0.5f, p1: Float = 1f) {
            val n = (kotlin.math.hypot(x1 - x0, y1 - y0) / 5f).toInt().coerceAtLeast(2)
            for (i in 0..n) {
                val t = i / n.toFloat()
                val x = x0 + (x1 - x0) * t
                val y = y0 + (y1 - y0) * t + sin(t * PI * 2).toFloat() * wave
                val p = p0 + (p1 - p0) * sin(t * PI).toFloat()
                if (i == 0) session.pushInput(InputEvent.Down(0, x, y, p, 0f, true, false))
                else session.pushInput(InputEvent.Move(0, floatArrayOf(x), floatArrayOf(y), floatArrayOf(p), 0f))
                session.runInput()
            }
            session.pushInput(InputEvent.Up(0))
            session.runInput()
        }

        /**
         * A hand-like stroke along a curve: the pen lands with a few px of
         * wobble at low pressure, presses in, and eases off before lifting.
         */
        fun handStroke(x0: Float, y0: Float, x1: Float, y1: Float, bend: Float, rnd: java.util.Random) {
            val len = kotlin.math.hypot(x1 - x0, y1 - y0)
            val n = (len / 6f).toInt().coerceAtLeast(8)
            val nx = -(y1 - y0) / len
            val ny = (x1 - x0) / len
            for (i in 0..n) {
                val t = i / n.toFloat()
                val b = sin(t * PI).toFloat() * bend
                var x = x0 + (x1 - x0) * t + nx * b
                var y = y0 + (y1 - y0) * t + ny * b
                if (i < 4) { x += (rnd.nextFloat() - 0.5f) * 6f; y += (rnd.nextFloat() - 0.5f) * 6f }
                val p = when {
                    t < 0.12f -> 0.25f + 0.65f * (t / 0.12f)
                    t > 0.82f -> 0.9f - 0.8f * ((t - 0.82f) / 0.18f)
                    else -> 0.9f
                } + (rnd.nextFloat() - 0.5f) * 0.04f
                if (i == 0) session.pushInput(InputEvent.Down(0, x, y, p, 0f, true, false))
                else session.pushInput(InputEvent.Move(0, floatArrayOf(x), floatArrayOf(y), floatArrayOf(p), 0f))
                session.runInput()
            }
            session.pushInput(InputEvent.Up(0))
            session.runInput()
        }

        fun block(x: Float, y: Float, w: Float, h: Float, colour: Int) {
            lib("gouache-opaque", 46f) { it.copy(realPaint = false, wetMix = 0f, pressureSize = 0f, pressureOpacity = 0f, grain = 0f) }
            session.color = colour
            var yy = y
            while (yy < y + h) {
                stroke(x, yy, x + w, yy, wave = 0f, p0 = 1f, p1 = 1f)
                yy += 18f
            }
        }
    }

    /** Four hand-like strokes with each of a dozen non-pen presets: start, lift and variety. */
    fun strokes(app: YumeApp): String {
        val oldS = TileStoreConfig.useSparseLayers
        TileStoreConfig.useSparseLayers = true
        val t0 = System.nanoTime()
        return try {
            val engine = DrawingEngine(W, H)
            engine.backgroundColor = 0xFFF7F4EE.toInt()
            val session = DrawingSession("lab", "Stroke lab", engine, History())
            session.view.setViewport(W, H)
            session.view.pan(W / 2f, H / 2f)
            session.presets = BrushLibrary.defaults
            session.assist = 0f
            session.quickShapeEnabled = false
            val lab = Lab(session, engine)
            engine.selectLayer(engine.layers.first().id)
            val ids = listOf(
                "flat-brush", "acr-flat", "rp-oil-flat", "oil-paint",
                "round-brush", "gouache", "acrylic", "acr-dry",
                "watercolor", "wc-round", "charcoal", "soft-brush"
            )
            val rnd = java.util.Random(7)
            val cw = W / 4f
            val ch = H / 3f
            for ((k, id) in ids.withIndex()) {
                val cx = (k % 4) * cw
                val cy = (k / 4) * ch
                lab.lib(id, 60f)
                session.color = 0xFF3A4048.toInt()
                for (j in 0 until 4) {
                    val x = cx + 90f + j * 120f
                    lab.handStroke(x, cy + 70f, x + 60f, cy + ch - 70f, -70f, rnd)
                }
                Log.i(TAG, "strokes $id done")
            }
            session.runCommands()
            engine.compositeAll()
            val flat = engine.flatten()
            File(app.filesDir, "strokelab.png").outputStream().use { flat.compress(Bitmap.CompressFormat.PNG, 100, it) }
            flat.recycle()
            "strokelab: ${ids.size} brushes in ${(System.nanoTime() - t0) / 1_000_000} ms\n"
        } catch (t: Throwable) {
            Log.e(TAG, "strokelab failed", t)
            "strokelab: FAIL ${t.javaClass.simpleName}: ${t.message}\n"
        } finally {
            TileStoreConfig.useSparseLayers = oldS
        }
    }

    fun run(app: YumeApp): String {
        val oldS = TileStoreConfig.useSparseLayers
        TileStoreConfig.useSparseLayers = true
        val t0 = System.nanoTime()
        return try {
            val engine = DrawingEngine(W, H)
            engine.backgroundColor = 0xFFF3EEE4.toInt()
            val session = DrawingSession("lab", "Paint lab", engine, History())
            session.view.setViewport(W, H)
            session.view.pan(W / 2f, H / 2f)
            session.presets = BrushLibrary.defaults
            session.assist = 0f
            session.quickShapeEnabled = false
            val lab = Lab(session, engine)
            engine.selectLayer(engine.layers.first().id)

            // Ground: bands of colour every row drags across.
            val bands = intArrayOf(
                0xFFC8102E.toInt(), 0xFFF2C14E.toInt(), 0xFF1F4E9C.toInt(),
                0xFFF7F4EE.toInt(), 0xFF2A2A30.toInt(), 0xFF3C8D5A.toInt()
            )
            val rows = listOf(
                "legacy oil" to { l: Lab -> l.lib("oil-paint", 64f) { it.copy(realPaint = false) } },
                "Wet Oil Round" to { l: Lab -> l.lib("rp-oil-round", 64f) },
                "Wet Oil Flat" to { l: Lab -> l.lib("rp-oil-flat", 80f) },
                "Wet Knife" to { l: Lab -> l.lib("rp-knife", 64f) },
                "Bristle Blender" to { l: Lab -> l.lib("rp-blender-bristle", 70f) },
                "Wet Smear" to { l: Lab -> l.lib("rp-smear", 70f) },
                "Dry Brush" to { l: Lab -> l.lib("rp-dry", 70f) },
                "Acrylic" to { l: Lab -> l.lib("acrylic", 64f) }
            )
            val left = 120f
            val bandW = 300f
            val top = 80f
            val rowH = 190f
            for ((i, c) in bands.withIndex()) lab.block(left + i * bandW, top, bandW, rows.size * rowH, c)
            for ((r, row) in rows.withIndex()) {
                row.second(lab)
                session.color = 0xFFE07A2E.toInt()
                val y = top + r * rowH + rowH * 0.5f
                lab.stroke(left - 60f, y, left + bands.size * bandW + 60f, y, wave = 10f)
                Log.i(TAG, "row ${row.first} done")
            }

            // Pigment: blue then yellow, overlapped, with and without pigment mixing.
            val py = top + rows.size * rowH + 90f
            for ((k, pig) in listOf(false, true).withIndex()) {
                val x = left + k * 1100f
                lab.lib("rp-oil-round", 90f) { it.copy(pigment = pig, dryout = 0f, bristles = 0f) }
                session.color = 0xFF1E3F9E.toInt()
                lab.stroke(x, py, x + 900f, py, wave = 0f, p0 = 1f, p1 = 1f)
                session.color = 0xFFF4D23C.toInt()
                lab.stroke(x, py + 40f, x + 900f, py + 40f, wave = 0f, p0 = 1f, p1 = 1f)
                lab.stroke(x, py + 20f, x + 900f, py + 20f, wave = 0f, p0 = 1f, p1 = 1f)
            }

            session.runCommands()
            engine.compositeAll()
            val flat = engine.flatten()
            File(app.filesDir, "paintlab.png").outputStream().use { flat.compress(Bitmap.CompressFormat.PNG, 100, it) }
            flat.recycle()
            "paintlab: ${rows.size} rows in ${(System.nanoTime() - t0) / 1_000_000} ms\n"
        } catch (t: Throwable) {
            Log.e(TAG, "paintlab failed", t)
            "paintlab: FAIL ${t.javaClass.simpleName}: ${t.message}\n"
        } finally {
            TileStoreConfig.useSparseLayers = oldS
        }
    }
}
