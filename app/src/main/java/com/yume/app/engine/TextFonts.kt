package com.yume.app.engine

import android.graphics.Typeface
import java.io.File
import java.security.MessageDigest

/**
 * The fonts a text can use: the system's families, and font files the user
 * imported. Imported files are kept under the app's files directory by a hash
 * of their contents; a document that uses one carries a copy (see
 * [copyInto] and [adoptFrom]), so its text stays editable on another device.
 */
object TextFonts {
    /** [id] is what [TextSpec.font] holds. */
    data class Entry(val id: String, val label: String, val imported: Boolean = false)

    const val FILE_PREFIX = "file:"

    @Volatile var root: File? = null

    /** The system families; their order is what Settings stores. */
    val SYSTEM: List<Entry> = listOf(
        Entry("sans-serif", "Sans"),
        Entry("serif", "Serif"),
        Entry("monospace", "Mono"),
        Entry("sans-serif-condensed", "Condensed"),
        Entry("casual", "Casual"),
        Entry("sans-serif-light", "Light"),
        Entry("sans-serif-black", "Heavy"),
        Entry("cursive", "Cursive"),
        Entry("sans-serif-smallcaps", "Small caps")
    )

    private val faces = HashMap<String, Typeface?>()

    private fun dir(): File? = root?.let { File(it, "fonts").apply { mkdirs() } }

    private fun fileOf(id: String): File? =
        dir()?.listFiles()?.firstOrNull { it.name.substringBefore('_') == id }

    /** The imported fonts, by name. Files are "<hash>_<name>.ttf". */
    fun imported(): List<Entry> = dir()?.listFiles().orEmpty()
        .filter { it.isFile && '_' in it.name }
        .map { Entry(FILE_PREFIX + it.name.substringBefore('_'), it.nameWithoutExtension.substringAfter('_'), true) }
        .sortedBy { it.label.lowercase() }

    fun label(id: String): String =
        SYSTEM.firstOrNull { it.id == id }?.label
            ?: imported().firstOrNull { it.id == id }?.label ?: "Missing font"

    /** False when [id] is an imported font whose file is not on this device. */
    fun available(id: String): Boolean = !id.startsWith(FILE_PREFIX) || fileOf(id.removePrefix(FILE_PREFIX)) != null

    /** Adds a font file. Returns its id, or null when it is not a font Android can read. */
    @Synchronized
    fun import(bytes: ByteArray, displayName: String): String? {
        val d = dir() ?: return null
        if (bytes.size < 12 || !looksLikeFont(bytes)) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        fileOf(hash)?.let { return FILE_PREFIX + hash }
        val name = displayName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} +\\-]"), " ").trim().take(40).ifEmpty { "Font" }
        val ext = if (bytes[0] == 'O'.code.toByte()) "otf" else "ttf"
        val tmp = File(d, "$hash.tmp")
        val ok = runCatching {
            tmp.writeBytes(bytes)
            // A file Android cannot read gives null here, not the default font.
            Typeface.Builder(tmp).build() != null
        }.getOrDefault(false)
        if (!ok) {
            tmp.delete()
            return null
        }
        val dest = File(d, "${hash}_$name.$ext")
        if (!tmp.renameTo(dest)) {
            tmp.delete()
            return null
        }
        faces.remove(hash)
        return FILE_PREFIX + hash
    }

    private fun looksLikeFont(b: ByteArray): Boolean {
        val tag = String(b, 0, 4, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" || tag == "ttcf" || tag == "\u0000\u0001\u0000\u0000"
    }

    @Synchronized
    fun remove(id: String) {
        val h = id.removePrefix(FILE_PREFIX)
        fileOf(h)?.delete()
        faces.remove(h)
    }

    @Synchronized
    private fun base(hash: String): Typeface? {
        if (faces.containsKey(hash)) return faces[hash]
        val t = fileOf(hash)?.let { f -> runCatching { Typeface.Builder(f).build() }.getOrNull() }
        // A missing file is looked for again: opening its document may bring it.
        if (t != null) faces[hash] = t
        return t
    }

    fun typeface(id: String, bold: Boolean = false, italic: Boolean = false): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        if (id.startsWith(FILE_PREFIX)) {
            return Typeface.create(base(id.removePrefix(FILE_PREFIX)) ?: Typeface.SANS_SERIF, style)
        }
        return Typeface.create(id, style)
    }

    /** Copies the imported fonts in [used] into a project's folder (those not there yet). */
    fun copyInto(projectDir: File, used: Collection<String>) {
        val ids = used.filter { it.startsWith(FILE_PREFIX) }.map { it.removePrefix(FILE_PREFIX) }.toSet()
        if (ids.isEmpty()) return
        val to = File(projectDir, "fonts").apply { mkdirs() }
        for (h in ids) {
            val f = fileOf(h) ?: continue
            val dest = File(to, f.name)
            if (!dest.exists()) runCatching { f.copyTo(dest) }
        }
    }

    /** Brings in fonts a project's folder carries that this device does not have. */
    fun adoptFrom(projectDir: File) {
        for (f in File(projectDir, "fonts").listFiles().orEmpty()) {
            // Read and checked like any imported file: the folder may come from a .yume.
            if (f.length() > MAX_FONT_BYTES || '_' !in f.name) continue
            if (fileOf(f.name.substringBefore('_')) != null) continue
            runCatching { import(f.readBytes(), f.name.substringAfter('_')) }
        }
    }

    const val MAX_FONT_BYTES = 40L * 1024 * 1024
}
