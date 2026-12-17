package com.yume.app.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextShaper
import com.yume.app.engine.FontCatalogue
import com.yume.app.engine.FontDownloads
import com.yume.app.engine.FontLang
import com.yume.app.engine.FontOffer
import com.yume.app.engine.TextFonts
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * `fontlab` fetches every font of the catalogue the way the app does, checks
 * that it opens and has the letters of each language it is listed under, and
 * draws the pictures the font browser shows (`files/fontpreview/`; they ship
 * in `assets/fonts/`). Fonts already fetched are used again.
 */
object FontLab {
    private const val H = 84

    fun run(app: Context): String {
        val out = StringBuilder()
        var bad = 0
        val dir = File(app.filesDir, "fontpreview").apply { deleteRecursively(); mkdirs() }
        val sheets = HashMap<FontLang, ArrayList<Pair<FontOffer, Bitmap>>>()
        for (f in FontCatalogue.ALL) {
            try {
                val old = TextFonts.imported().firstOrNull { it.label == f.name }?.id
                val id = old ?: TextFonts.import(FontDownloads.fetch(f)!!, f.name + ".ttf")
                if (id == null || TextFonts.label(id) != f.name) {
                    bad++; out.append("font ${f.name}: FAIL not read or named ${id?.let { TextFonts.label(it) }}\n")
                    continue
                }
                val file = TextFonts.file(id)!!
                for (l in f.langs) {
                    val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = TextFonts.typeface(id); textSize = 100f; color = Color.WHITE }
                    // "夢を描く" needs kanji: fonts with kana alone show kana.
                    val sample = if (l == FontLang.Japanese && "kana only" in f.note) "ゆめをかく アイウ" else l.sample
                    val foreign = borrowed(sample, p, file)
                    if (foreign.isNotEmpty()) { bad++; out.append("font ${f.name} ${l.label}: FAIL has no $foreign\n") }
                    val pic = picture(sample, p)
                    File(dir, f.preview(l).substringAfter('/')).outputStream().use { pic.compress(Bitmap.CompressFormat.WEBP_LOSSY, 70, it) }
                    sheets.getOrPut(l) { ArrayList() }.add(f to pic)
                }
            } catch (t: Throwable) {
                bad++; out.append("font ${f.name}: FAIL ${t.javaClass.simpleName} ${t.message}\n")
            }
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; color = 0xFF99AACC.toInt() }
        for ((l, list) in sheets) {
            val rows = (list.size + 2) / 3
            val bmp = Bitmap.createBitmap(1800, rows * 124 + 10, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(0xFF202228.toInt())
            list.forEachIndexed { i, (f, pic) ->
                val x = 16f + i % 3 * 600f
                val y = 8f + i / 3 * 124f
                c.save(); c.clipRect(x, y, x + 580f, y + H); c.drawBitmap(pic, x, y, null); c.restore()
                c.drawText("${f.name} · ${f.note}", x, y + H + 24f, label)
            }
            File(dir, "sheet-${l.code}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // A variable font must not show its thinnest weight, and has a real bold.
        TextFonts.imported().firstOrNull { it.label == "Baloo 2" }?.let { b ->
            fun width(bold: Boolean) = Paint().apply { typeface = TextFonts.typeface(b.id, bold); textSize = 200f }.measureText("Hello सपने")
            val ok = width(true) > width(false) * 1.01f
            if (!ok) bad++
            out.append("font weights: ${if (ok) "PASS" else "FAIL"} ${width(false)} ${width(true)}\n")
        }
        out.append("fontlab: ${FontCatalogue.ALL.size} fonts, ${if (bad == 0) "ALL PASS" else "$bad FAILED"}\n")
        return out.toString()
    }

    /** The letters of [s] that would come from another font than [file]. */
    private fun borrowed(s: String, p: TextPaint, file: File): String {
        if (Build.VERSION.SDK_INT < 31) return ""
        val lost = StringBuilder()
        // Word by word: enough to name what is missing.
        for (word in s.split(' ')) TextShaper.shapeText(word, 0, word.length, TextDirectionHeuristics.FIRSTSTRONG_LTR, p) { _, _, glyphs, _ ->
            for (i in 0 until glyphs.glyphCount()) if (glyphs.getFont(i).file?.name != file.name || glyphs.getGlyphId(i) == 0) lost.append(word).append(' ').also { return@shapeText }
        }
        return lost.toString().trim()
    }

    private fun picture(s: String, p: TextPaint): Bitmap {
        val r = Rect()
        p.getTextBounds(s, 0, s.length, r)
        // As large as fits, but all at about the same letter size.
        val k = min((H - 6f) / max(1, r.height()), min(0.62f, 560f / max(1, r.width())))
        p.textSize *= k
        p.getTextBounds(s, 0, s.length, r)
        val bmp = Bitmap.createBitmap(ceil(r.width() + 8f).toInt(), H, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(s, 4f - r.left, (H - r.height()) / 2f - r.top, p)
        return bmp
    }
}
