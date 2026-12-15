package com.yume.app.ui

import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yume.app.data.AnimationAudio
import java.io.File
import kotlin.math.abs

/**
 * The animation's sound in the editor: its waveform (decoded in the
 * background) and a player that keeps time with playback, or plays a short
 * snippet when the frame changes (for lip sync).
 */
class TimelineSound(val file: File) {
    /** Loudest sample per [AnimationAudio.PEAK_MS], once decoded. */
    var peaks by mutableStateOf<FloatArray?>(null)
        internal set

    private val player: MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
        }
    }.getOrNull()

    /** Milliseconds of sound (0: it cannot be played). */
    val durationMs: Int = player?.duration?.coerceAtLeast(0) ?: 0

    private var lastFrame = -1

    /**
     * Playback is showing [frame] (or stopped): the sound plays from that
     * frame's time, jumping when the animation loops; it pauses when
     * stopped, muted, or while a ping-pong runs backwards.
     */
    fun follow(frame: Int, fps: Int, playing: Boolean, muted: Boolean, pingPong: Boolean) {
        val p = player ?: return
        val back = pingPong && lastFrame >= 0 && frame < lastFrame
        lastFrame = if (playing) frame else -1
        runCatching {
            if (!playing || muted || back || fps <= 0) {
                if (p.isPlaying) p.pause()
                return
            }
            val want = (frame * 1000L / fps).toInt()
            if (want >= durationMs) {
                if (p.isPlaying) p.pause()
                return
            }
            if (!p.isPlaying) {
                p.seekTo(want)
                p.start()
            } else if (abs(p.currentPosition - want) > 180) {
                p.seekTo(want)
            }
        }
    }

    /** Starts the bit of sound under [frame]; call [stopSnippet] after [snippetMs]. */
    fun startSnippet(frame: Int, fps: Int): Boolean {
        val p = player ?: return false
        if (fps <= 0) return false
        val at = (frame * 1000L / fps).toInt()
        if (at >= durationMs) return false
        return runCatching {
            p.seekTo(at)
            p.start()
            true
        }.getOrDefault(false)
    }

    fun stopSnippet() {
        runCatching { if (player?.isPlaying == true) player.pause() }
    }

    /** How long a frame's snippet plays: one frame, but long enough to hear. */
    fun snippetMs(fps: Int): Long = maxOf(140L, 1000L / fps.coerceAtLeast(1))

    fun release() {
        runCatching { player?.release() }
    }
}
