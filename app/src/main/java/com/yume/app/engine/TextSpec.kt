package com.yume.app.engine

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/** The outline a speech balloon has around its words. */
enum class BalloonShape(val label: String) {
    Oval("Speech"),
    Rounded("Rounded"),
    Box("Caption"),
    Thought("Thought"),
    Shout("Shout"),
    Whisper("Whisper"),
    Shaky("Shaky")
}

/**
 * One tail of a balloon. The tip is measured from the balloon's centre, in
 * document px, before the text's rotation. [bend] curves the tail to one
 * side (-1..1); [width] is its root's width (0..1 of the balloon).
 */
data class BalloonTail(
    val x: Float,
    val y: Float,
    val bend: Float = 0f,
    val width: Float = 0.4f
)

/** A speech balloon drawn around a text. Widths and padding are shares of the text size. */
data class BalloonSpec(
    val shape: BalloonShape = BalloonShape.Oval,
    val fill: Int = 0xFFFFFFFF.toInt(),
    val line: Int = 0xFF000000.toInt(),
    val lineWidth: Float = 0.06f,
    val padX: Float = 0.35f,
    val padY: Float = 0.3f,
    val tails: List<BalloonTail> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("shape", shape.name); put("fill", fill); put("line", line)
        put("lineWidth", lineWidth.toDouble()); put("padX", padX.toDouble()); put("padY", padY.toDouble())
        put("tails", JSONArray().apply {
            for (t in tails) put(JSONObject().apply {
                put("x", t.x.toDouble()); put("y", t.y.toDouble())
                put("bend", t.bend.toDouble()); put("width", t.width.toDouble())
            })
        })
    }

    companion object {
        const val MAX_TAILS = 4

        fun fromJson(o: JSONObject): BalloonSpec {
            val d = BalloonSpec()
            val ta = o.optJSONArray("tails")
            return BalloonSpec(
                shape = BalloonShape.entries.firstOrNull { it.name == o.optString("shape") } ?: d.shape,
                fill = o.optInt("fill", d.fill),
                line = o.optInt("line", d.line),
                lineWidth = o.num("lineWidth", d.lineWidth).coerceIn(0f, 0.4f),
                padX = o.num("padX", d.padX).coerceIn(0f, 4f),
                padY = o.num("padY", d.padY).coerceIn(0f, 4f),
                tails = (0 until (ta?.length() ?: 0)).mapNotNull { i ->
                    ta?.optJSONObject(i)?.let { t ->
                        BalloonTail(
                            t.num("x", 0f), t.num("y", 0f),
                            t.num("bend", 0f).coerceIn(-1f, 1f), t.num("width", 0.4f).coerceIn(0.05f, 1f)
                        )
                    }
                }.take(MAX_TAILS)
            )
        }
    }
}

/**
 * The words of a text layer and everything about how they look. The layer's
 * pixels are drawn from this, so a text can be changed at any time, also
 * after saving and opening the document again. Never changed in place.
 */
data class TextSpec(
    val text: String = "",
    /** A system font family name, or "file:<id>" for an imported font ([TextFonts]). */
    val font: String = "sans-serif",
    /** Letter size, document px. */
    val size: Float = 96f,
    val color: Int = 0xFF000000.toInt(),
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** 0 left (top), 1 centre, 2 right (bottom); the names in brackets for vertical text. */
    val align: Int = 0,
    /** Columns of characters, read top to bottom, right to left. */
    val vertical: Boolean = false,
    /** Shown in capitals; the text itself is kept as typed. */
    val caps: Boolean = false,
    /** Extra space between letters, a share of the size. */
    val letterSpacing: Float = 0f,
    /** Distance between lines (1 = the font's own). */
    val lineSpacing: Float = 1.1f,
    /** Outline width, a share of the size (0: none), drawn under the letters. */
    val outline: Float = 0f,
    val outlineColor: Int = 0xFFFFFFFF.toInt(),
    /** Bends the lines into an arc: > 0 arches up, < 0 hangs down (-1..1). */
    val arc: Float = 0f,
    /** Centre of the text (or its balloon), document px. */
    val cx: Float = 0f,
    val cy: Float = 0f,
    /** Degrees clockwise. */
    val angle: Float = 0f,
    /** Lines (or columns) break at this length, document px (0: only where typed). */
    val wrap: Float = 0f,
    val balloon: BalloonSpec? = null
) {
    val isBlank: Boolean get() = text.isBlank()

    /** What the layer list calls this text. */
    fun layerName(): String {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val kind = if (balloon != null) "Balloon" else "Text"
        return if (first.isEmpty()) kind else "$kind: ${first.take(24)}"
    }

    /** The look only: what a new text takes over from the one before it. */
    fun styleOnly(): TextSpec = copy(
        text = "", cx = 0f, cy = 0f, angle = 0f, wrap = 0f, balloon = balloon?.copy(tails = emptyList())
    )

    /** The same text with its canvas scaled by [s] and then moved. */
    fun transformed(s: Float, dx: Float, dy: Float): TextSpec = copy(
        size = size * s, cx = cx * s + dx, cy = cy * s + dy, wrap = wrap * s,
        balloon = balloon?.let { b -> b.copy(tails = b.tails.map { it.copy(x = it.x * s, y = it.y * s) }) }
    )

    /** Text-local (unrotated, from the centre) to document px. */
    fun toDocument(lx: Float, ly: Float, out: FloatArray) {
        val a = Math.toRadians(angle.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        out[0] = cx + lx * c - ly * s
        out[1] = cy + lx * s + ly * c
    }

    fun toLocal(x: Float, y: Float, out: FloatArray) {
        val a = Math.toRadians(-angle.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val dx = x - cx
        val dy = y - cy
        out[0] = dx * c - dy * s
        out[1] = dx * s + dy * c
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("text", text); put("font", font); put("size", size.toDouble()); put("color", color)
        if (bold) put("bold", true)
        if (italic) put("italic", true)
        put("align", align)
        if (vertical) put("vertical", true)
        if (caps) put("caps", true)
        put("letterSpacing", letterSpacing.toDouble()); put("lineSpacing", lineSpacing.toDouble())
        put("outline", outline.toDouble()); put("outlineColor", outlineColor)
        put("arc", arc.toDouble())
        put("cx", cx.toDouble()); put("cy", cy.toDouble()); put("angle", angle.toDouble())
        put("wrap", wrap.toDouble())
        balloon?.let { put("balloon", it.toJson()) }
    }

    companion object {
        const val MIN_SIZE = 4f
        const val MAX_SIZE = 4000f

        fun fromJson(o: JSONObject?): TextSpec? {
            if (o == null) return null
            val d = TextSpec()
            return TextSpec(
                text = o.optString("text", ""),
                font = o.optString("font", d.font),
                size = o.num("size", d.size).coerceIn(MIN_SIZE, MAX_SIZE),
                color = o.optInt("color", d.color),
                bold = o.optBoolean("bold", false),
                italic = o.optBoolean("italic", false),
                align = o.optInt("align", 0).coerceIn(0, 2),
                vertical = o.optBoolean("vertical", false),
                caps = o.optBoolean("caps", false),
                letterSpacing = o.num("letterSpacing", 0f).coerceIn(-0.5f, 3f),
                lineSpacing = o.num("lineSpacing", d.lineSpacing).coerceIn(0.4f, 4f),
                outline = o.num("outline", 0f).coerceIn(0f, 1f),
                outlineColor = o.optInt("outlineColor", d.outlineColor),
                arc = o.num("arc", 0f).coerceIn(-1f, 1f),
                cx = o.num("cx", 0f), cy = o.num("cy", 0f), angle = o.num("angle", 0f),
                wrap = o.num("wrap", 0f).coerceAtLeast(0f),
                balloon = o.optJSONObject("balloon")?.let { BalloonSpec.fromJson(it) }
            )
        }

        /** As stored in a JSON string (undo history), or null. */
        fun parse(s: String?): TextSpec? =
            if (s.isNullOrEmpty()) null else runCatching { fromJson(JSONObject(s)) }.getOrNull()
    }
}

private fun JSONObject.num(key: String, def: Float): Float {
    val v = optDouble(key, def.toDouble()).toFloat()
    return if (v.isFinite()) v else def
}
