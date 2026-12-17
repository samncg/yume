package com.yume.app.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Fetches fonts of the [FontCatalogue] in the background, one after another;
 * the panel that asked can close and they carry on. A fetched font becomes an
 * imported one ([TextFonts.import]).
 */
object FontDownloads {
    /** [part] is 0..1 while it is being fetched; waiting fonts have null. */
    data class Status(val part: Float? = null, val error: String? = null)

    private val _status = MutableStateFlow<Map<String, Status>>(emptyMap())
    /** By font name: those waiting, being fetched, or failed. */
    val status: StateFlow<Map<String, Status>> = _status

    private val _installed = MutableStateFlow(0)
    /** Goes up each time a font has arrived. */
    val installed: StateFlow<Int> = _installed

    private val queue = ArrayDeque<FontOffer>()
    private var worker: Thread? = null
    @Volatile private var stop = false

    /** Asks for [fonts]; those already here or asked for are skipped. */
    @Synchronized
    fun start(fonts: List<FontOffer>) {
        val here = TextFonts.imported().mapTo(HashSet()) { it.label }
        for (f in fonts) {
            if (f.name in here || _status.value[f.name]?.error == null && f.name in _status.value) continue
            queue.addLast(f)
            _status.update { it + (f.name to Status()) }
        }
        if (worker == null && queue.isNotEmpty()) {
            stop = false
            worker = Thread({ run() }, "yume-fonts").apply { isDaemon = true; start() }
        }
    }

    /** Gives up what is waiting and what is being fetched. */
    @Synchronized
    fun cancel() {
        stop = true
        queue.clear()
        _status.update { m -> m.filterValues { it.error != null } }
    }

    private fun run() {
        while (true) {
            val f = synchronized(this) {
                val next = queue.removeFirstOrNull()
                if (next == null) worker = null else stop = false
                next
            } ?: return
            val error = try {
                val bytes = fetch(f) { p -> if (!stop) _status.update { it + (f.name to Status(p)) } }
                when {
                    bytes == null -> null // cancelled
                    TextFonts.import(bytes, f.name + ".ttf") == null -> "This device cannot read the font"
                    else -> null
                }
            } catch (_: java.net.UnknownHostException) {
                "No internet connection"
            } catch (_: java.net.SocketTimeoutException) {
                "The connection timed out"
            } catch (e: Exception) {
                e.message ?: "The download failed"
            }
            synchronized(this) {
                // Asked for again right after a cancel: it waits its turn.
                val again = queue.any { it.name == f.name }
                if (!again) _status.update { if (error != null && !stop) it + (f.name to Status(error = error)) else it - f.name }
            }
            _installed.update { it + 1 }
        }
    }

    /** The checked file; null when cancelled. */
    internal fun fetch(f: FontOffer, progress: (Float) -> Unit = {}): ByteArray? {
        var attempt = 0
        while (true) {
            try {
                return fetchOnce(f, progress)
            } catch (e: java.net.UnknownHostException) {
                throw e
            } catch (e: IOException) {
                if (stop) return null
                if (++attempt >= 3) throw e
                Thread.sleep(1200L * attempt)
            }
        }
    }

    private fun fetchOnce(f: FontOffer, progress: (Float) -> Unit): ByteArray? {
        val conn = (URL(f.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Yume")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("The server answered ${conn.responseCode}")
            val out = ByteArray(f.bytes)
            var n = 0
            progress(0f)
            conn.inputStream.use { input ->
                while (n < out.size) {
                    if (stop) return null
                    val k = input.read(out, n, minOf(out.size - n, 1 shl 16))
                    if (k < 0) break
                    val was = n * 50L / out.size
                    n += k
                    if (n * 50L / out.size != was) progress(n / out.size.toFloat())
                }
            }
            if (n != out.size) throw IOException("The download ended early")
            if (blobId(out) != f.sha1) throw IOException("The download did not match the published file")
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** The name git gives a file with this content. */
    private fun blobId(b: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update("blob ${b.size}\u0000".toByteArray())
        return md.digest(b).joinToString("") { "%02x".format(it) }
    }
}
