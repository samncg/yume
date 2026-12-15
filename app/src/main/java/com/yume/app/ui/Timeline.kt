package com.yume.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.ONION_COLOURS
import com.yume.app.engine.TimelineTrack
import kotlin.math.abs

private val CELL_W = 38.dp
private val CELL_H = 40.dp
private val NAME_W = 168.dp
private val SOUND_H = 34.dp

/** Playback speeds offered, frames per second. */
private val FPS_STEPS = listOf(4, 6, 8, 10, 12, 15, 18, 24, 30)

private val PLAY_MODES = listOf("↻ Loop", "⇄ Ping-pong", "→ Once")

/** How a press on the timeline turned out. */
private enum class Press { Tap, Move, Long }

/**
 * Waits to see whether a press is a tap, a drag (it moved first) or a long
 * press; a drag's first movement is consumed when [claimMove] (so a scroll
 * around it does not take it).
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.classify(
    downId: androidx.compose.ui.input.pointer.PointerId,
    start: androidx.compose.ui.geometry.Offset,
    claimMove: Boolean
): Press {
    val r = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val ev = awaitPointerEvent()
            val c = ev.changes.firstOrNull { it.id == downId } ?: return@withTimeoutOrNull Press.Tap
            if (!c.pressed) return@withTimeoutOrNull Press.Tap
            if ((c.position - start).getDistance() > viewConfiguration.touchSlop) {
                if (claimMove) c.consume()
                return@withTimeoutOrNull Press.Move
            }
        }
        @Suppress("UNREACHABLE_CODE") Press.Tap
    }
    return r ?: Press.Long
}

/** Follows the press until it lifts, calling [onX] with each position (consumed). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.follow(
    downId: androidx.compose.ui.input.pointer.PointerId,
    onX: (Float) -> Unit
) {
    while (true) {
        val ev = awaitPointerEvent()
        val c = ev.changes.firstOrNull { it.id == downId } ?: return
        if (!c.pressed) return
        onX(c.position.x)
        c.consume()
    }
}

/**
 * The animation timeline along the bottom of the canvas: a row per animation
 * folder, a column per frame. A numbered block is a cel starting on that
 * frame, a line is the cel held on, a cross is a blank.
 *
 * - Tap a cell: go to that frame in that folder. Long-press a cell: cel and
 *   frame actions; long-press and drag a cel or a blank to retime it.
 * - Drag along the frame numbers to scrub; long-press them and drag to select
 *   frames (copy, paste, duplicate, delete, play only those).
 */
@Composable
fun TimelineBar(
    state: EditorUiState,
    session: DrawingSession,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** The animation's sound, when it has one. */
    sound: TimelineSound? = null,
    onAddSound: (() -> Unit)? = null,
    onRemoveSound: (() -> Unit)? = null
) {
    val frames = state.frameCount
    val stateNow0 = rememberUpdatedState(state)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf<Pair<TimelineTrack, Int>?>(null) }
    var onionSettings by remember { mutableStateOf(false) }
    // Selected frames (first, last), or null.
    var selection by remember { mutableStateOf<IntRange?>(null) }
    if (selection?.let { it.last >= frames } == true) selection = null
    // A cel being dragged: folder, from, to.
    var dragKey by remember { mutableStateOf<Triple<Long, Int, Int>?>(null) }
    // While playing: the frame on screen, followed by the ruler and the counter.
    var playFrame by remember { mutableStateOf(-1) }
    val soundNow = rememberUpdatedState(sound)
    LaunchedEffect(state.playing) {
        playFrame = -1
        try {
            while (state.playing) {
                playFrame = session.playbackIndex()
                val st = stateNow0.value
                soundNow.value?.follow(playFrame, st.fps, playFrame >= 0, st.audioMuted, st.playMode == 1)
                kotlinx.coroutines.delay(30)
            }
        } finally {
            // Stopped, or the timeline closed while playing: the sound stops too.
            playFrame = -1
            soundNow.value?.follow(0, state.fps, playing = false, muted = true, pingPong = false)
        }
    }
    // Stepping through frames plays the bit of sound under each (lip sync).
    var firstFrame by remember { mutableStateOf(true) }
    LaunchedEffect(state.currentFrame) {
        if (firstFrame) { firstFrame = false; return@LaunchedEffect }
        val s = soundNow.value ?: return@LaunchedEffect
        val st = stateNow0.value
        if (st.playing || st.audioMuted) return@LaunchedEffect
        if (s.startSnippet(st.currentFrame, st.fps)) {
            try { kotlinx.coroutines.delay(s.snippetMs(st.fps)) } finally { s.stopSnippet() }
        }
    }
    val shownFrame = if (playFrame >= 0) playFrame else state.currentFrame
    val thumbs = remember(state.layers) { state.layers.associate { it.id to it.thumb } }
    // Keep the current frame in view.
    LaunchedEffect(state.currentFrame, frames) {
        val cell = with(density) { CELL_W.toPx() }
        val x = state.currentFrame * cell
        if (x < scroll.value || x + cell > scroll.value + scroll.viewportSize) {
            scroll.animateScrollTo((x - scroll.viewportSize / 2f + cell / 2f).toInt().coerceAtLeast(0))
        }
    }
    val cellPx = with(density) { CELL_W.toPx() }
    fun frameAt(x: Float) = (x / cellPx).toInt().coerceIn(0, (frames - 1).coerceAtLeast(0))
    val stateNow = rememberUpdatedState(state)
    Column(
        modifier
            .glass(corner = 22f)
            .blockCanvasTouches()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Transport and timing (scrolls sideways on a narrow screen).
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            SmallButton(if (state.playing) "■ Stop" else "▶ Play", enabled = frames > 1) { session.togglePlayback() }
            Spacer(Modifier.width(8.dp))
            SmallButton("‹") { session.setFrame((state.currentFrame - 1 + frames) % frames) }
            Spacer(Modifier.width(4.dp))
            FlipStrip(shownFrame, frames) { session.setFrame(it) }
            Spacer(Modifier.width(4.dp))
            SmallButton("›") { session.setFrame((state.currentFrame + 1) % frames) }
            Spacer(Modifier.width(8.dp))
            SmallButton(PLAY_MODES[state.playMode.coerceIn(0, 2)]) { session.setPlayMode((state.playMode + 1) % 3) }
            if (state.rangeStart >= 0) {
                Spacer(Modifier.width(6.dp))
                ToggleChip("Plays ${state.rangeStart + 1}–${state.rangeEnd + 1}  ✕", true) { session.setPlayRange(-1, -1) }
            }
            Spacer(Modifier.width(16.dp))
            Spacer(Modifier.weight(1f))
            ToggleChip("Onion skin", state.onionSkin) { session.setOnionSkin(!state.onionSkin) }
            YumeIconButton(Glyph.Sliders, { onionSettings = true }, size = 32.dp, iconSize = 15.dp, tint = YumeColors.textDim, label = "Onion skin settings")
            Spacer(Modifier.width(8.dp))
            SmallButton("${state.fps} fps") {
                val i = FPS_STEPS.indexOf(state.fps)
                session.setFps(FPS_STEPS[(if (i < 0) FPS_STEPS.indexOfFirst { it > state.fps }.coerceAtLeast(0) else i + 1) % FPS_STEPS.size])
            }
            Spacer(Modifier.width(8.dp))
            Text("Length", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
            Spacer(Modifier.width(4.dp))
            SmallButton("−", enabled = frames > 1) { session.setFrameCount(frames - 1) }
            Spacer(Modifier.width(4.dp))
            SmallButton("+") { session.setFrameCount(frames + 1) }
            Spacer(Modifier.width(6.dp))
            YumeIconButton(Glyph.Close, onClose, size = 32.dp, iconSize = 15.dp, tint = YumeColors.textDim, label = "Close timeline")
        }
        // What to do with the selected frames.
        selection?.let { sel ->
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YumeColors.accentSoft)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    if (sel.first == sel.last) "Frame ${sel.first + 1}" else "Frames ${sel.first + 1}–${sel.last + 1}",
                    style = MaterialTheme.typography.labelMedium, color = YumeColors.accent
                )
                Spacer(Modifier.width(4.dp))
                SmallButton("Copy") { session.copyFrames(sel.first, sel.last) }
                SmallButton(if (state.framesCopied > 0) "Paste ${state.framesCopied} before" else "Paste", enabled = state.framesCopied > 0) {
                    session.pasteFrames(sel.first)
                    selection = null
                }
                SmallButton("Duplicate") {
                    session.duplicateFrames(sel.first, sel.last)
                    selection = null
                }
                SmallButton("Delete", enabled = sel.last - sel.first + 1 < frames) {
                    session.deleteFrames(sel.first, sel.last)
                    selection = null
                }
                SmallButton("Play only these", enabled = sel.last > sel.first) {
                    session.setPlayRange(sel.first, sel.last)
                    selection = null
                }
                YumeIconButton(Glyph.Close, { selection = null }, size = 30.dp, iconSize = 14.dp, tint = YumeColors.textDim, label = "Clear selection")
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            // Folder names, with show / hide and lock.
            Column(Modifier.width(NAME_W)) {
                Spacer(Modifier.height(22.dp))
                Column(Modifier.heightIn(max = CELL_H * 3).verticalScroll(rememberScrollState())) {
                    for (t in state.tracks) {
                        Row(
                            Modifier
                                .height(CELL_H)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (t.active) YumeColors.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { session.focusTrack(t.groupId, state.currentFrame) }
                                .padding(start = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                t.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (t.visible) YumeColors.text else YumeColors.textDim,
                                modifier = Modifier.weight(1f)
                            )
                            YumeIconButton(
                                if (t.visible) Glyph.Eye else Glyph.EyeOff, { session.toggleGroupVisibility(t.groupId) },
                                size = 28.dp, iconSize = 14.dp, tint = if (t.visible) YumeColors.textDim else YumeColors.accent,
                                label = if (t.visible) "Hide folder" else "Show folder"
                            )
                            YumeIconButton(
                                if (t.locked) Glyph.Lock else Glyph.Unlock, { session.toggleGroupLock(t.groupId) },
                                size = 28.dp, iconSize = 14.dp, tint = if (t.locked) YumeColors.accent else YumeColors.textDim,
                                label = if (t.locked) "Unlock folder" else "Lock folder"
                            )
                        }
                    }
                }
                if (sound != null && state.audioFile != null) {
                    Row(
                        Modifier.height(SOUND_H).fillMaxWidth().padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "♪ ${state.audioName ?: "Sound"}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.audioMuted) YumeColors.textDim else YumeColors.text,
                            modifier = Modifier.weight(1f)
                        )
                        SoundIcon(
                            if (state.audioMuted) androidx.compose.material.icons.Icons.Rounded.VolumeOff else androidx.compose.material.icons.Icons.Rounded.VolumeUp,
                            if (state.audioMuted) YumeColors.accent else YumeColors.textDim,
                            if (state.audioMuted) "Unmute sound" else "Mute sound"
                        ) { session.setAudioMuted(!state.audioMuted) }
                        if (onRemoveSound != null) {
                            YumeIconButton(Glyph.Close, onRemoveSound, size = 28.dp, iconSize = 13.dp, tint = YumeColors.textDim, label = "Remove sound")
                        }
                    }
                } else if (onAddSound != null) {
                    Box(Modifier.height(SOUND_H).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            "＋ Add sound",
                            style = MaterialTheme.typography.labelMedium,
                            color = YumeColors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onAddSound)
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }
            // Frames.
            Column(Modifier.weight(1f).horizontalScroll(scroll)) {
                // The ruler: tap to go, drag to scrub, long-press and drag to select.
                Row(
                    Modifier
                        .height(22.dp)
                        .pointerInput(frames) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val f0 = frameAt(down.position.x)
                                when (classify(down.id, down.position, claimMove = true)) {
                                    Press.Tap -> {
                                        selection = null
                                        session.setFrame(f0)
                                    }
                                    Press.Move -> {
                                        selection = null
                                        var last = -1
                                        follow(down.id) { x ->
                                            val f = frameAt(x)
                                            if (f != last) { last = f; session.setFrame(f) }
                                        }
                                    }
                                    Press.Long -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selection = f0..f0
                                        follow(down.id) { x ->
                                            val f = frameAt(x)
                                            selection = minOf(f0, f)..maxOf(f0, f)
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    for (f in 0 until frames) {
                        val here = f == shownFrame
                        val selected = selection?.contains(f) == true
                        val inRange = state.rangeStart >= 0 && f in state.rangeStart..state.rangeEnd
                        Box(
                            Modifier
                                .width(CELL_W)
                                .height(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        here -> YumeColors.accent
                                        selected -> YumeColors.accent.copy(alpha = 0.30f)
                                        inRange -> YumeColors.accent.copy(alpha = 0.10f)
                                        else -> Color.Transparent
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${f + 1}", textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (here) Color(0xFF1A1206) else if (selected || inRange) YumeColors.text else YumeColors.textDim
                            )
                        }
                    }
                }
                Column(Modifier.heightIn(max = CELL_H * 3).verticalScroll(rememberScrollState())) {
                    for (t in state.tracks) {
                        val drag = dragKey?.takeIf { it.first == t.groupId }
                        Row(
                            Modifier
                                .height(CELL_H)
                                .pointerInput(t.groupId, frames) {
                                    trackGestures(
                                        frameAt = ::frameAt,
                                        hasKey = { f -> stateNow.value.tracks.firstOrNull { it.groupId == t.groupId }?.keys?.any { it.frame == f } == true },
                                        onTap = { f -> selection = null; session.focusTrack(t.groupId, f) },
                                        onLong = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDrag = { from, to -> dragKey = Triple(t.groupId, from, to) },
                                        onDrop = { from, to ->
                                            dragKey = null
                                            if (to != from) {
                                                // A cel moves with its hold; a blank stretches the hold before it.
                                                val isCel = stateNow.value.tracks.firstOrNull { it.groupId == t.groupId }
                                                    ?.keys?.any { it.frame == from && it.celId != 0L } == true
                                                if (isCel) session.moveCel(t.groupId, from, to) else session.moveKey(t.groupId, from, to)
                                            }
                                        },
                                        onMenu = { f ->
                                            dragKey = null
                                            val track = stateNow.value.tracks.firstOrNull { it.groupId == t.groupId }
                                            if (track != null) menu = track to f
                                        }
                                    )
                                }
                        ) {
                            for (f in 0 until frames) {
                                TimelineCell(
                                    track = t,
                                    frame = f,
                                    current = f == state.currentFrame,
                                    selected = selection?.contains(f) == true,
                                    dragFrom = drag != null && drag.second == f,
                                    dragTo = drag != null && drag.third == f && drag.third != drag.second,
                                    thumbs = thumbs
                                )
                            }
                        }
                    }
                }
                if (sound != null && state.audioFile != null) {
                    Waveform(sound, frames, state.fps, state.audioMuted, shownFrame)
                } else if (onAddSound != null) {
                    Spacer(Modifier.height(SOUND_H))
                }
            }
        }
    }
    menu?.let { (track, frame) ->
        CelMenu(state, session, track, frame) { menu = null }
    }
    if (onionSettings) {
        OnionDialog(state, session) { onionSettings = false }
    }
}

/**
 * Taps go to a frame; a long press on a cel or a blank, then a drag, moves
 * it to another frame; a long press without a drag opens the menu. Other
 * drags are left to the timeline's scrolling.
 */
private suspend fun PointerInputScope.trackGestures(
    frameAt: (Float) -> Int,
    hasKey: (Int) -> Boolean,
    onTap: (Int) -> Unit,
    onLong: () -> Unit,
    onDrag: (Int, Int) -> Unit,
    onDrop: (Int, Int) -> Unit,
    onMenu: (Int) -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val f0 = frameAt(down.position.x)
        when (classify(down.id, down.position, claimMove = false)) {
            Press.Tap -> onTap(f0)
            Press.Move -> Unit
            Press.Long -> {
                onLong()
                if (!hasKey(f0)) {
                    follow(down.id) { }
                    onMenu(f0)
                    return@awaitEachGesture
                }
                var to = f0
                var moved = false
                onDrag(f0, f0)
                follow(down.id) { x ->
                    if (abs(x - down.position.x) > viewConfiguration.touchSlop) moved = true
                    val f = frameAt(x)
                    if (f != to) { to = f; onDrag(f0, to) }
                }
                if (!moved && to == f0) onMenu(f0) else onDrop(f0, to)
            }
        }
    }
}

/** The sound under the frames: its loudness, one bar per few pixels, faint past its end. */
@Composable
private fun Waveform(sound: TimelineSound, frames: Int, fps: Int, muted: Boolean, here: Int) {
    val peaks = sound.peaks
    // Decoded once, in the background.
    LaunchedEffect(sound) {
        if (sound.peaks == null) {
            sound.peaks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.yume.app.data.AnimationAudio.peaks(sound.file)
            } ?: FloatArray(0)
        }
    }
    val colour = if (muted) YumeColors.textDim.copy(alpha = 0.5f) else YumeColors.accent
    val dim = YumeColors.textDim.copy(alpha = 0.25f)
    androidx.compose.foundation.Canvas(
        Modifier
            .width(CELL_W * frames)
            .height(SOUND_H)
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(YumeColors.ink.copy(alpha = 0.05f))
    ) {
        val cell = size.width / frames.coerceAtLeast(1)
        // The frame being shown.
        drawRect(colour.copy(alpha = 0.15f), androidx.compose.ui.geometry.Offset(here * cell, 0f), androidx.compose.ui.geometry.Size(cell, size.height))
        if (peaks == null || peaks.isEmpty() || fps <= 0) return@Canvas
        val step = 2.dp.toPx()
        val mid = size.height / 2f
        var x = 0f
        while (x < size.width) {
            val ms = (x / cell) * 1000f / fps
            val i = (ms / com.yume.app.data.AnimationAudio.PEAK_MS).toInt()
            val j = (((x + step) / cell) * 1000f / fps / com.yume.app.data.AnimationAudio.PEAK_MS).toInt().coerceAtLeast(i + 1)
            if (i >= peaks.size) {
                drawLine(dim, androidx.compose.ui.geometry.Offset(x, mid), androidx.compose.ui.geometry.Offset(x + step, mid), 1.dp.toPx())
            } else {
                var p = 0f
                for (k in i until minOf(j, peaks.size)) p = maxOf(p, peaks[k])
                val hh = (p * (size.height / 2f - 1f)).coerceAtLeast(0.5f)
                drawLine(colour, androidx.compose.ui.geometry.Offset(x, mid - hh), androidx.compose.ui.geometry.Offset(x, mid + hh), step * 0.6f)
            }
            x += step
        }
    }
}

/** A small icon button for a Material icon. */
@Composable
private fun SoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
    }
}

/** "Frame 3 of 12": drag along it to flip through the frames. */
@Composable
private fun FlipStrip(frame: Int, frames: Int, onFrame: (Int) -> Unit) {
    val density = LocalDensity.current
    val step = with(density) { 22.dp.toPx() }
    val now = rememberUpdatedState(frame)
    val count = rememberUpdatedState(frames)
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(YumeColors.ink.copy(alpha = 0.07f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = now.value
                    follow(down.id) { x ->
                        val n = count.value
                        if (n > 0) {
                            val d = ((x - down.position.x) / step).toInt()
                            val f = ((start + d) % n + n) % n
                            if (f != now.value) onFrame(f)
                        }
                    }
                }
            }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            "Frame ${frame + 1} of $frames",
            style = MaterialTheme.typography.bodySmall, color = YumeColors.text
        )
    }
}

/** A small on/off pill. */
@Composable
private fun ToggleChip(label: String, on: Boolean, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .pressBounce(source)
            .clip(RoundedCornerShape(50))
            .background(if (on) YumeColors.accent else YumeColors.ink.copy(alpha = 0.10f))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Color(0xFF1A1206) else YumeColors.text)
    }
}

@Composable
private fun TimelineCell(
    track: TimelineTrack,
    frame: Int,
    current: Boolean,
    selected: Boolean,
    dragFrom: Boolean,
    dragTo: Boolean,
    thumbs: Map<Long, android.graphics.Bitmap?>
) {
    val key = track.keys.firstOrNull { it.frame == frame }
    val shown = track.celAt(frame)
    Box(
        Modifier
            .width(CELL_W)
            .height(CELL_H)
            .background(
                when {
                    dragTo -> YumeColors.accent.copy(alpha = 0.35f)
                    selected -> YumeColors.accent.copy(alpha = 0.20f)
                    current -> YumeColors.accent.copy(alpha = 0.12f)
                    else -> Color.Transparent
                }
            )
            .alpha(if (dragFrom) 0.4f else if (track.visible) 1f else 0.45f)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            key != null && key.celId != 0L -> {
                // A cel starts here: its thumbnail (or number).
                val thumb = thumbs[key.celId]
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White)
                        .border(if (current) 2.dp else 1.dp, YumeColors.accent, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumb != null) {
                        Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize().padding(2.dp), contentScale = ContentScale.Fit)
                    } else {
                        Text("${track.celNumbers[key.celId] ?: "?"}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF1A1206))
                    }
                }
            }
            key != null -> Text("×", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
            shown != 0L -> Box(
                // The cel before holds on.
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(YumeColors.accent.copy(alpha = 0.6f))
            )
            else -> Box(
                Modifier
                    .size(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(YumeColors.textDim.copy(alpha = 0.35f))
            )
        }
    }
}

/** Onion skin settings: how many frames, how strong, which colours, which folders. */
@Composable
private fun OnionDialog(state: EditorUiState, session: DrawingSession, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        PanelCard(Modifier.width(360.dp)) {
            PanelHeader("Onion skin", onClose = onDismiss)
            PanelSection("Show", androidx.compose.material.icons.Icons.Rounded.Layers) {
                ToggleRow(Glyph.Eye, "Show onion skins", state.onionSkin) { session.setOnionSkin(it) }
                ToggleRow(Glyph.Layers, "Every animation folder", state.onionAllFolders) { session.setOnionOptions(allFolders = it) }
                SectionLabel("Frames before")
                SegmentedRow(listOf("0", "1", "2", "3", "4", "5"), state.onionBefore.coerceIn(0, 5), { session.setOnionSkin(state.onionSkin, before = it) })
                SectionLabel("Frames after")
                SegmentedRow(listOf("0", "1", "2", "3", "4", "5"), state.onionAfter.coerceIn(0, 5), { session.setOnionSkin(state.onionSkin, after = it) })
            }
            PanelSection("Look", androidx.compose.material.icons.Icons.Rounded.Palette) {
                YumeSlider(
                    value = state.onionOpacity,
                    onChange = { session.setOnionSkin(state.onionSkin, opacity = it) },
                    label = "Opacity",
                    valueLabel = "${(state.onionOpacity * 100).toInt()}%",
                    min = 0.05f, max = 1f, resetTo = 0.35f
                )
                SectionLabel("Colours (before / after)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0..ONION_COLOURS.size) {
                        val on = state.onionColors == i
                        val pair = ONION_COLOURS.getOrNull(i)
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.06f))
                                .border(if (on) 2.dp else 0.dp, if (on) YumeColors.accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { session.setOnionOptions(colors = i) }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (pair != null) {
                                Box(Modifier.size(16.dp).clip(RoundedCornerShape(50)).background(Color(pair.first)))
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.size(16.dp).clip(RoundedCornerShape(50)).background(Color(pair.second)))
                            } else {
                                Text("Own", style = MaterialTheme.typography.labelMedium, color = YumeColors.text)
                            }
                        }
                    }
                }
                PanelTip("“Own” shows the drawings in their own colours, only fainter.")
            }
        }
    }
}

/** Cel and frame actions for one cell. */
@Composable
private fun CelMenu(state: EditorUiState, session: DrawingSession, track: TimelineTrack, frame: Int, onDismiss: () -> Unit) {
    val key = track.keys.firstOrNull { it.frame == frame }
    val hasEarlierCel = track.keys.any { it.frame <= frame && it.celId != 0L }
    var pickCel by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        PanelCard(Modifier.width(320.dp)) {
            PanelHeader("${track.name} · frame ${frame + 1}", onClose = onDismiss)
            if (!pickCel) {
                PanelSection("Cel", androidx.compose.material.icons.Icons.Rounded.Brush) {
                    MenuRow(Glyph.Plus, "New cel here") { onDismiss(); session.newCel(track.groupId, frame) }
                    MenuRow(Glyph.Copy, "Copy the cel before", enabled = hasEarlierCel) { onDismiss(); session.duplicateCel(track.groupId, frame) }
                    MenuRow(Glyph.Layers, "Show an existing cel…", enabled = track.celNumbers.isNotEmpty()) { pickCel = true }
                    MenuRow(Glyph.Clear, "Blank from here") { onDismiss(); session.blankFrame(track.groupId, frame) }
                    if (key != null) {
                        MenuRow(
                            Glyph.Trash,
                            if (key.celId == 0L) "Remove blank (the cel before holds)" else "Remove key (the cel before holds)"
                        ) { onDismiss(); session.removeKey(track.groupId, frame) }
                    }
                }
                PanelSection("Frame", androidx.compose.material.icons.Icons.Rounded.ViewWeek) {
                    MenuRow(Glyph.Copy, "Copy this frame") { onDismiss(); session.copyFrames(frame, frame) }
                    if (state.framesCopied > 0) {
                        MenuRow(Glyph.Plus, "Paste ${state.framesCopied} frame${if (state.framesCopied == 1) "" else "s"} before this one") {
                            onDismiss(); session.pasteFrames(frame)
                        }
                    }
                    MenuRow(Glyph.Copy, "Duplicate this frame") { onDismiss(); session.duplicateFrames(frame, frame) }
                    MenuRow(Glyph.Plus, "Insert a frame before") { onDismiss(); session.insertFrame(frame) }
                    MenuRow(Glyph.Trash, "Delete this frame", enabled = state.frameCount > 1, danger = true) { onDismiss(); session.deleteFrame(frame) }
                }
                PanelSection("Folders", androidx.compose.material.icons.Icons.Rounded.Folder) {
                    MenuRow(Glyph.Layers, "New animation folder") { onDismiss(); session.newAnimationFolder() }
                }
                PanelTip("Long-press a cel and drag it to move it; drag a × to make the cel before hold longer or shorter.")
            } else {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    for ((id, n) in track.celNumbers.entries.sortedBy { it.value }) {
                        MenuRow(Glyph.Layers, "Cel $n", trailing = if (track.celAt(frame) == id) "Shown" else null) {
                            onDismiss()
                            session.exposeCel(track.groupId, frame, id)
                        }
                    }
                }
            }
        }
    }
}
