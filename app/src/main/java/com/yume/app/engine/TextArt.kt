package com.yume.app.engine

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * A [TextSpec] laid out: where every letter and the balloon go, in the
 * text's own coordinates (centred on 0,0, not rotated). Drawing it gives the
 * same pixels on tiled and dense layers, since it only ever draws in
 * document coordinates.
 */
class TextArt(val spec: TextSpec) {

    /** Half the words' box: for text without a balloon, what is dragged and resized. */
    val textHw: Float
    val textHh: Float

    /** Half the frame the handles sit on: the balloon's body, or the words' box. */
    val hw: Float
    val hh: Float

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = TextFonts.typeface(spec.font, spec.bold, spec.italic)
        textSize = spec.size
        letterSpacing = if (spec.vertical) 0f else spec.letterSpacing
        // Hinting moves letters to whole pixels, which shows when a text is turned or resized.
        hinting = Paint.HINTING_OFF
        isLinearText = true
        // Kanji, hanzi and hanja share their codes but not their shapes, and
        // lines break by each language's own rules: the words say which it is.
        when (FontLang.of(spec.text)) {
            FontLang.Japanese -> textLocale = java.util.Locale.JAPAN
            FontLang.Korean -> textLocale = java.util.Locale.KOREA
            FontLang.ChineseSimplified -> textLocale = java.util.Locale.SIMPLIFIED_CHINESE
            FontLang.ChineseTraditional -> textLocale = java.util.Locale.TRADITIONAL_CHINESE
            else -> {}
        }
    }
    private val fm = paint.fontMetrics

    /** Draws the letters with [paint] as it is set (text-local coordinates). */
    private val letters: (Canvas) -> Unit

    /** The balloon's outline, body and tails joined; null without a balloon. */
    private val balloonPath: Path?

    /** Everything drawn, text-local. */
    private val extent = RectF()

    init {
        // An empty text still has a line to show where it goes.
        val shown = spec.text.ifEmpty { " " }.let { if (spec.caps) it.uppercase() else it }
        val placed = when {
            spec.vertical -> vertical(shown)
            abs(spec.arc) > 0.01f -> curved(shown)
            else -> straight(shown)
        }
        letters = placed.draw
        textHw = max(placed.w / 2f, spec.size * 0.2f)
        textHh = max(placed.h / 2f, spec.size * 0.4f)
        val b = spec.balloon
        if (b == null) {
            balloonPath = null
            hw = textHw
            hh = textHh
        } else {
            val k = bodyFit(b.shape)
            hw = textHw * k + b.padX * spec.size
            hh = textHh * k + b.padY * spec.size
            balloonPath = BalloonShapes.path(b, hw, hh, spec.size)
            balloonPath.computeBounds(extent, true)
            // Sharp points of a thick line reach further than half its width.
            val reach = b.lineWidth * spec.size * (if (b.shape == BalloonShape.Shout || b.tails.isNotEmpty()) 2f else 0.6f)
            extent.inset(-reach - 2f, -reach - 2f)
        }
        // Letters may lean, loop or stand out of their line: allow for it.
        val pad = spec.size * (0.45f + spec.outline) + 2f
        val t = RectF(-textHw - pad, -textHh - pad, textHw + pad, textHh + pad)
        if (extent.isEmpty) extent.set(t) else extent.union(t)
    }

    private class Placed(val w: Float, val h: Float, val draw: (Canvas) -> Unit)

    // ------------------------------------------------------------- lines

    private fun layoutOf(shown: String): StaticLayout {
        val natural = ceil(shown.split('\n').maxOf { Layout.getDesiredWidth(it, paint) }).toInt() + 1
        val width = if (spec.wrap > 0f) max(1, ceil(max(spec.wrap, spec.size * 0.5f)).toInt()) else natural
        return StaticLayout.Builder.obtain(shown, 0, shown.length, paint, width)
            .setAlignment(
                when (spec.align) {
                    1 -> Layout.Alignment.ALIGN_CENTER
                    2 -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                }
            )
            .setIncludePad(false)
            .setLineSpacing(0f, spec.lineSpacing)
            // Even lines suit a centred text; others fill their lines.
            .setBreakStrategy(
                if (spec.align == 1) android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED
                else android.graphics.text.LineBreaker.BREAK_STRATEGY_HIGH_QUALITY
            )
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private fun straight(shown: String): Placed {
        val l = layoutOf(shown)
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        for (i in 0 until l.lineCount) {
            x0 = min(x0, l.getLineLeft(i))
            x1 = max(x1, l.getLineRight(i))
        }
        // A wrapped text keeps its whole box; in a balloon only what the
        // words really take counts, so the balloon fits them.
        val fixedBox = spec.wrap > 0f && spec.balloon == null
        if (fixedBox || x1 <= x0) {
            x0 = min(if (x1 <= x0) 0f else x0, 0f)
            x1 = max(x1, l.width.toFloat())
        }
        val w = x1 - x0
        val h = l.height.toFloat()
        val dx = -(x0 + x1) / 2f
        return Placed(w, h) { c ->
            c.save()
            c.translate(dx, -h / 2f)
            l.draw(c)
            c.restore()
        }
    }

    /** Each line on its own circle about one centre, so the lines stay parallel. */
    private fun curved(shown: String): Placed {
        val l = layoutOf(shown)
        val n = l.lineCount
        val widths = FloatArray(n) { l.getLineWidth(it) }
        val widest = max(widths.max(), spec.size * 0.5f)
        val turn = abs(spec.arc) * 1.85f * PI.toFloat()
        val up = spec.arc > 0f
        // No line may turn further than this, the innermost included: at the
        // full bend its last letter just leaves room before its first.
        var radius = widest / turn
        for (i in 0 until n) {
            val b = l.getLineBaseline(i) - l.height / 2f
            radius = max(radius, widths[i] / turn + if (up) b else -b)
        }
        val box = RectF()
        val paths = ArrayList<Triple<String, Path, Float>>(n)
        for (i in 0 until n) {
            val line = shown.substring(l.getLineStart(i), l.getLineEnd(i)).trimEnd()
            if (line.isEmpty()) continue
            // Where the baseline is, from the block's middle.
            val b = l.getLineBaseline(i) - l.height / 2f
            val r = max(spec.size * 0.35f, if (up) radius - b else radius + b)
            val lw = widths[i]
            val half = min(lw / 2f / r, PI.toFloat() * 0.985f)
            // A shorter line starts where its alignment puts it on the widest one's arc.
            val slack = max(0f, (widest - lw) / 2f / r)
            val shift = when (spec.align) { 0 -> -slack; 2 -> slack; else -> 0f }
            val path = Path()
            val cy = if (up) radius else -radius
            val oval = RectF(-r, cy - r, r, cy + r)
            val deg = 180f / PI.toFloat()
            val extra = 1.06f // the path outruns the words: rounding never drops a letter
            if (up) path.addArc(oval, -90f + (shift - half) * deg, min(359f, 2f * half * extra * deg))
            else path.addArc(oval, 90f - (shift - half) * deg, -min(359f, 2f * half * extra * deg))
            paths.add(Triple(line, path, 0f))
            // The letters' own reach above and below the arc.
            val rOut = if (up) r - fm.ascent else r + fm.descent
            val rIn = max(0f, if (up) r - fm.descent else r + fm.ascent)
            val from = shift - half
            val to = shift + half
            for (k in 0..24) {
                val a = from + (to - from) * k / 24f
                for (q in floatArrayOf(rIn, rOut)) {
                    val x = sin(a) * q
                    val y = if (up) cy - cos(a) * q else cy + cos(a) * q
                    if (box.isEmpty && k == 0 && q == rIn && paths.size == 1) box.set(x, y, x, y) else box.union(x, y)
                }
            }
        }
        val dx = -box.centerX()
        val dy = -box.centerY()
        return Placed(box.width(), box.height()) { c ->
            c.save()
            c.translate(dx, dy)
            for ((line, path, off) in paths) c.drawTextOnPath(line, path, off, 0f, paint)
            c.restore()
        }
    }

    // ------------------------------------------------------------- columns

    private class Cell(val s: String, val turned: Boolean, val dx: Float, val dy: Float, val squeeze: Boolean)

    private fun cellsOf(line: String): List<Cell> {
        val out = ArrayList<Cell>()
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(line)
        var a = it.first()
        var b = it.next()
        val parts = ArrayList<String>()
        while (b != java.text.BreakIterator.DONE) {
            parts.add(line.substring(a, b))
            a = b
            b = it.next()
        }
        var i = 0
        while (i < parts.size) {
            val s = parts[i]
            // Two figures, or "!?", stand side by side in one place.
            if (i + 1 < parts.size) {
                val t = parts[i + 1]
                val digits = isDigit(s) && isDigit(t) && !(i > 0 && isDigit(parts[i - 1])) && !(i + 2 < parts.size && isDigit(parts[i + 2]))
                val marks = s in MARKS && t in MARKS
                if (digits || marks) {
                    out.add(Cell(s + t, false, 0f, 0f, true))
                    i += 2
                    continue
                }
            }
            out.add(
                when (s) {
                    in TURNED -> Cell(s, true, 0f, 0f, false)
                    // Full stops and commas sit at the top right of their place.
                    "。", "、", "，", "．" -> Cell(s, false, 0.55f, -0.55f, false)
                    in SMALL_KANA -> Cell(s, false, 0.1f, -0.1f, false)
                    else -> Cell(s, false, 0f, 0f, false)
                }
            )
            i++
        }
        return out
    }

    private fun isDigit(s: String) = s.length == 1 && s[0] in '0'..'9'

    private fun vertical(shown: String): Placed {
        val size = spec.size
        val step = size * (1.05f + spec.letterSpacing)
        val colW = size * 1.04f * spec.lineSpacing
        val perColumn = if (spec.wrap > 0f) max(1, floor(spec.wrap / step + 0.01f).toInt()) else Int.MAX_VALUE
        val columns = ArrayList<List<Cell>>()
        for (line in shown.split('\n')) {
            val cells = cellsOf(line)
            if (cells.isEmpty()) columns.add(emptyList()) else columns.addAll(cells.chunked(min(perColumn, cells.size)))
        }
        val tallest = max(1, columns.maxOf { it.size }) * step
        val w = columns.size * colW
        val centred = TextPaint(paint)
        // The middle of a letter's place, between its ascent and descent.
        val base = -(fm.ascent + fm.descent) / 2f
        return Placed(w, tallest) { c ->
            centred.set(paint)
            centred.textAlign = Paint.Align.CENTER
            for ((ci, col) in columns.withIndex()) {
                val x = w / 2f - colW * (ci + 0.5f)
                val free = tallest - col.size * step
                val top = -tallest / 2f + when (spec.align) { 1 -> free / 2f; 2 -> free; else -> 0f }
                for ((k, cell) in col.withIndex()) {
                    val y = top + (k + 0.5f) * step
                    if (cell.turned) {
                        c.save()
                        c.rotate(90f, x, y)
                        c.drawText(cell.s, x, y + base, centred)
                        c.restore()
                    } else if (cell.squeeze) {
                        val wide = centred.measureText(cell.s)
                        centred.textScaleX = min(1f, size * 1.02f / max(1f, wide))
                        c.drawText(cell.s, x, y + base, centred)
                        centred.textScaleX = 1f
                    } else {
                        c.drawText(cell.s, x + cell.dx * size, y + base + cell.dy * size, centred)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------- drawing

    /** Draws balloon and words in document coordinates. */
    fun draw(c: Canvas) {
        c.save()
        c.translate(spec.cx, spec.cy)
        if (spec.angle != 0f) c.rotate(spec.angle)
        val b = spec.balloon
        val path = balloonPath
        if (b != null && path != null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            if (b.fill ushr 24 != 0) {
                p.style = Paint.Style.FILL
                p.color = b.fill
                c.drawPath(path, p)
            }
            val lw = b.lineWidth * spec.size
            if (lw > 0.05f && b.line ushr 24 != 0) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = lw
                p.color = b.line
                p.strokeJoin = if (b.shape == BalloonShape.Shout || b.shape == BalloonShape.Box) Paint.Join.MITER else Paint.Join.ROUND
                p.strokeMiter = 4f
                if (b.shape == BalloonShape.Whisper) {
                    p.strokeCap = Paint.Cap.ROUND
                    p.pathEffect = DashPathEffect(floatArrayOf(lw * 2.6f + spec.size * 0.08f, lw * 2.2f + spec.size * 0.1f), 0f)
                }
                c.drawPath(path, p)
            }
        }
        if (spec.text.isNotEmpty()) {
            if (spec.outline > 0.001f) {
                // Under every letter first, so an outline never covers one.
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = spec.outline * spec.size * 2f
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = spec.outlineColor
                letters(c)
            }
            paint.style = Paint.Style.FILL
            paint.color = spec.color
            letters(c)
        }
        c.restore()
    }

    /** The document pixels [draw] may touch (not clipped to the canvas). */
    fun bounds(): Rect {
        val p = FloatArray(2)
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (k in 0..3) {
            spec.toDocument(if (k % 2 == 0) extent.left else extent.right, if (k < 2) extent.top else extent.bottom, p)
            l = min(l, p[0]); r = max(r, p[0]); t = min(t, p[1]); b = max(b, p[1])
        }
        return Rect(floor(l).toInt() - 1, floor(t).toInt() - 1, ceil(r).toInt() + 1, ceil(b).toInt() + 1)
    }

    /** True when the document point is on the text's frame (grown by [slack]). */
    fun contains(x: Float, y: Float, slack: Float = 0f): Boolean {
        val p = FloatArray(2)
        spec.toLocal(x, y, p)
        return abs(p[0]) <= hw + slack && abs(p[1]) <= hh + slack
    }

    companion object {
        private val MARKS = setOf("!", "?", "！", "？")
        private val TURNED = setOf(
            "ー", "〜", "～", "~", "—", "–", "―", "-", "…", "‥", "「", "」", "『", "』", "（", "）", "(", ")",
            "［", "］", "[", "]", "｛", "｝", "{", "}", "〈", "〉", "《", "》", "【", "】", "〔", "〕",
            "＜", "＞", "<", ">", "＝", "=", "：", ":", "；", ";", "→", "←"
        )
        private val SMALL_KANA = "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ".map { it.toString() }.toSet()

        /** How much bigger than the words' box the body must be to hold its corners. */
        internal fun bodyFit(s: BalloonShape): Float = when (s) {
            BalloonShape.Rounded, BalloonShape.Box -> 1f
            BalloonShape.Oval, BalloonShape.Whisper, BalloonShape.Shaky, BalloonShape.Thought -> 1.31f
            BalloonShape.Shout -> 1.36f
        }

        /** Clears what [old] covered and draws [art] in its place. */
        fun redraw(store: TileStore, old: Rect?, art: TextArt?) {
            val full = Rect(0, 0, store.width, store.height)
            if (old != null) {
                val r = Rect(old)
                if (r.intersect(full)) store.withWriteCanvas(r) { it.drawColor(0, BlendMode.CLEAR) }
            }
            if (art != null) {
                val r = art.bounds()
                if (r.intersect(full)) store.withWriteCanvas(r) { art.draw(it) }
            }
        }
    }
}

/** The outlines of the balloons, text-local. */
internal object BalloonShapes {
    /** The exponent of the balloon's squarish oval (2 would be an ellipse). */
    private const val N = 2.5f

    fun path(b: BalloonSpec, hw: Float, hh: Float, size: Float): Path {
        val body = when (b.shape) {
            BalloonShape.Oval, BalloonShape.Whisper -> oval(hw, hh)
            BalloonShape.Rounded -> Path().apply {
                val r = min(hw, hh) * 0.6f
                addRoundRect(RectF(-hw, -hh, hw, hh), r, r, Path.Direction.CW)
            }
            BalloonShape.Box -> Path().apply { addRect(-hw, -hh, hw, hh, Path.Direction.CW) }
            BalloonShape.Thought -> cloud(hw, hh, size)
            BalloonShape.Shout -> burst(hw, hh, size)
            BalloonShape.Shaky -> shaky(hw, hh, size)
        }
        for (t in b.tails) {
            val tail = (if (b.shape == BalloonShape.Thought) bubbles(b, t, hw, hh) else wedge(b, t, hw, hh)) ?: continue
            body.op(tail, Path.Op.UNION)
        }
        return body
    }

    private fun ovalPoint(a: Float, hw: Float, hh: Float, out: FloatArray) {
        val c = cos(a)
        val s = sin(a)
        val k = (abs(c).pow(N) + abs(s).pow(N)).pow(-1f / N)
        out[0] = c * k * hw
        out[1] = s * k * hh
    }

    private fun oval(hw: Float, hh: Float): Path = around(hw, hh) { 1f }

    /** The oval with its distance from the centre scaled by [f] at each angle. */
    private fun around(hw: Float, hh: Float, steps: Int = 288, f: (Float) -> Float): Path {
        val path = Path()
        val p = FloatArray(2)
        for (i in 0 until steps) {
            val a = (2.0 * PI * i / steps).toFloat()
            ovalPoint(a, hw, hh, p)
            val k = f(i / steps.toFloat())
            if (i == 0) path.moveTo(p[0] * k, p[1] * k) else path.lineTo(p[0] * k, p[1] * k)
        }
        path.close()
        return path
    }

    /** Points at even distances along the oval: (x, y) pairs. */
    private fun evenly(hw: Float, hh: Float, count: Int): FloatArray {
        val fine = 720
        val p = FloatArray(2)
        val xs = FloatArray(fine + 1)
        val ys = FloatArray(fine + 1)
        val at = FloatArray(fine + 1)
        for (i in 0..fine) {
            ovalPoint((2.0 * PI * i / fine).toFloat(), hw, hh, p)
            xs[i] = p[0]; ys[i] = p[1]
            if (i > 0) at[i] = at[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        }
        val out = FloatArray(count * 2)
        var j = 0
        for (k in 0 until count) {
            val d = at[fine] * k / count
            while (j < fine - 1 && at[j + 1] < d) j++
            val f = ((d - at[j]) / max(1e-4f, at[j + 1] - at[j])).coerceIn(0f, 1f)
            out[k * 2] = xs[j] + (xs[j + 1] - xs[j]) * f
            out[k * 2 + 1] = ys[j] + (ys[j + 1] - ys[j]) * f
        }
        return out
    }

    private fun around(hw: Float, hh: Float): Float = 2f * (hw + hh) * 0.86f

    /** The same "random" number for the same place every time, 0..1. */
    private fun noise(i: Int): Float {
        val x = sin(i * 12.9898 + 4.137) * 43758.5453
        return (x - floor(x)).toFloat()
    }

    private fun cloud(hw: Float, hh: Float, size: Float): Path {
        val bump = max(min(hw, hh) * 0.62f, size * 0.3f)
        val n = (around(hw, hh) / bump).toInt().coerceIn(9, 26)
        val pts = evenly(hw, hh, n)
        val path = Path()
        // From dent to dent, each time round the outside of the oval.
        for (i in 0 until n) {
            val x0 = pts[i * 2]; val y0 = pts[i * 2 + 1]
            val j = (i + 1) % n
            val x1 = pts[j * 2]; val y1 = pts[j * 2 + 1]
            if (i == 0) path.moveTo(x0, y0)
            val chord = hypot(x1 - x0, y1 - y0)
            val nx = (y1 - y0) / chord
            val ny = -(x1 - x0) / chord
            val out = chord * (0.5f + 0.16f * noise(i))
            path.cubicTo(x0 + nx * out, y0 + ny * out, x1 + nx * out, y1 + ny * out, x1, y1)
        }
        path.close()
        return path
    }

    private fun burst(hw: Float, hh: Float, size: Float): Path {
        val gap = max(min(hw, hh) * 0.5f, size * 0.28f)
        val n = (around(hw, hh) / gap).toInt().coerceIn(10, 30)
        val pts = evenly(hw, hh, n * 2)
        val path = Path()
        for (i in 0 until n * 2) {
            val x = pts[i * 2]
            val y = pts[i * 2 + 1]
            // Every second point is a spike, pushed straight out by about a gap.
            val out = if (i % 2 == 0) 0f else gap * (0.55f + 0.75f * noise(i))
            val len = max(1f, hypot(x, y))
            val px = x + x / len * out
            val py = y + y / len * out
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }

    private fun shaky(hw: Float, hh: Float, size: Float): Path {
        val n = (around(hw, hh) / (size * 0.42f)).toInt().coerceIn(14, 60)
        val amp = size * 0.07f / max(1f, min(hw, hh))
        return around(hw, hh, steps = 720) { f -> 1f + amp * sin((f * n * 2.0 * PI).toFloat()) }
    }

    /** Distance from the centre to the body's edge in the direction ([ux], [uy]). */
    private fun edge(shape: BalloonShape, ux: Float, uy: Float, hw: Float, hh: Float): Float =
        if (shape == BalloonShape.Rounded || shape == BalloonShape.Box) {
            min(if (abs(ux) < 1e-4f) Float.MAX_VALUE else hw / abs(ux), if (abs(uy) < 1e-4f) Float.MAX_VALUE else hh / abs(uy))
        } else {
            ((abs(ux) / hw).pow(N) + (abs(uy) / hh).pow(N)).pow(-1f / N)
        }

    /** The point the tail's curve bends towards. */
    fun tailControl(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float, out: FloatArray) {
        val len = max(1f, hypot(t.x, t.y))
        val ux = t.x / len
        val uy = t.y / len
        val root = min(len, edge(b.shape, ux, uy, hw, hh)) * 0.6f
        val mid = (root + len) / 2f
        val side = t.bend * (len - root) * 0.6f
        out[0] = ux * mid - uy * side
        out[1] = uy * mid + ux * side
    }

    /** The middle of the tail's curve: where its bend is dragged. */
    fun tailMiddle(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float, out: FloatArray) {
        tailControl(b, t, hw, hh, out)
        val len = max(1f, hypot(t.x, t.y))
        val root = min(len, edge(b.shape, t.x / len, t.y / len, hw, hh)) * 0.6f
        out[0] = t.x / len * root * 0.25f + out[0] * 0.5f + t.x * 0.25f
        out[1] = t.y / len * root * 0.25f + out[1] * 0.5f + t.y * 0.25f
    }

    /** The bend that brings the curve's middle to ([x], [y]). */
    fun bendFor(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float, x: Float, y: Float): Float {
        val len = max(1f, hypot(t.x, t.y))
        val ux = t.x / len
        val uy = t.y / len
        val root = min(len, edge(b.shape, ux, uy, hw, hh)) * 0.6f
        val span = (len - root) * 0.6f * 0.5f
        if (span < 1f) return 0f
        return ((-uy * x + ux * y) / span).coerceIn(-1f, 1f)
    }

    /** True when the tail's tip is outside the body, so there is a tail to see. */
    fun tailShows(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float): Boolean {
        val len = hypot(t.x, t.y)
        return len > 1f && len > edge(b.shape, t.x / len, t.y / len, hw, hh) * 1.02f
    }

    private fun wedge(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float): Path? {
        if (!tailShows(b, t, hw, hh)) return null
        val len = hypot(t.x, t.y)
        val ux = t.x / len
        val uy = t.y / len
        val root = edge(b.shape, ux, uy, hw, hh) * 0.6f
        val half = t.width * min(hw, hh) * 0.55f
        val ctrl = FloatArray(2)
        tailControl(b, t, hw, hh, ctrl)
        val bx = ux * root
        val by = uy * root
        // The sides close in on the curve towards the tip.
        val q = half * 0.42f
        return Path().apply {
            moveTo(bx - uy * half, by + ux * half)
            quadTo(ctrl[0] - uy * q, ctrl[1] + ux * q, t.x, t.y)
            quadTo(ctrl[0] + uy * q, ctrl[1] - ux * q, bx + uy * half, by - ux * half)
            close()
        }
    }

    /** A thought's tail: bubbles that get smaller towards the thinker. */
    private fun bubbles(b: BalloonSpec, t: BalloonTail, hw: Float, hh: Float): Path? {
        if (!tailShows(b, t, hw, hh)) return null
        val len = hypot(t.x, t.y)
        val ux = t.x / len
        val uy = t.y / len
        // Past the cloud's bumps.
        val edge = edge(b.shape, ux, uy, hw, hh)
        val big = min(min(hw, hh) * (0.14f + 0.28f * t.width), (len - edge) * 0.3f)
        val start = edge + min(min(hw, hh) * 0.3f, (len - edge) * 0.3f) + big * 0.6f
        val ctrl = FloatArray(2)
        tailControl(b, t, hw, hh, ctrl)
        val path = Path()
        for (k in 0..2) {
            val f = k / 2f
            val r = big * (1f - 0.32f * k)
            val u = 1f - f
            val sx = ux * start
            val sy = uy * start
            val ex = t.x - ux * r
            val ey = t.y - uy * r
            val cx = (sx + ex) / 2f + (ctrl[0] - (ux * (ctrl[0] * ux + ctrl[1] * uy)))
            val cy = (sy + ey) / 2f + (ctrl[1] - (uy * (ctrl[0] * ux + ctrl[1] * uy)))
            path.addOval(
                RectF(
                    u * u * sx + 2 * u * f * cx + f * f * ex - r, u * u * sy + 2 * u * f * cy + f * f * ey - r * 0.86f,
                    u * u * sx + 2 * u * f * cx + f * f * ex + r, u * u * sy + 2 * u * f * cy + f * f * ey + r * 0.86f
                ),
                Path.Direction.CW
            )
        }
        return path
    }
}
