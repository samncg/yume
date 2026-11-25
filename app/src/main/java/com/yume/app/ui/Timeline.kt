package com.yume.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.TimelineTrack

private val CELL_W = 38.dp
private val CELL_H = 40.dp
private val NAME_W = 112.dp

/** Playback speeds offered, frames per second. */
private val FPS_STEPS = listOf(4, 6, 8, 10, 12, 15, 18, 24, 30)

/**
 * The animation timeline along the bottom of the canvas: a row per animation
 * folder, a column per frame. A numbered block is a cel starting on that
 * frame, a line is the cel held on, a cross is a blank. Tap a cell to go to
 * that frame in that folder (drawing then goes to its cel, or starts one on
 * an empty frame); long-press for cel and frame actions.
 */
@Composable
fun TimelineBar(state: EditorUiState, session: DrawingSession, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val frames = state.frameCount
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var menu by remember { mutableStateOf<Pair<TimelineTrack, Int>?>(null) }
    var onionSettings by remember { mutableStateOf(false) }
    // While playing: the frame on screen, followed by the ruler and the counter.
    var playFrame by remember { mutableStateOf(-1) }
    LaunchedEffect(state.playing) {
        playFrame = -1
        while (state.playing) {
            playFrame = session.playbackIndex()
            kotlinx.coroutines.delay(30)
        }
        playFrame = -1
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
    Column(
        modifier
            .glass(corner = 22f)
            .blockCanvasTouches()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Transport and timing.
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallButton(if (state.playing) "■ Stop" else "▶ Play", enabled = frames > 1) { session.togglePlayback() }
            Spacer(Modifier.width(8.dp))
            SmallButton("‹") { session.setFrame((state.currentFrame - 1 + frames) % frames) }
            Spacer(Modifier.width(4.dp))
            SmallButton("›") { session.setFrame((state.currentFrame + 1) % frames) }
            Spacer(Modifier.width(10.dp))
            Text(
                "Frame ${shownFrame + 1} of $frames",
                style = MaterialTheme.typography.bodySmall, color = YumeColors.text
            )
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
        Spacer(Modifier.height(6.dp))
        Row {
            // Folder names.
            Column(Modifier.width(NAME_W)) {
                Spacer(Modifier.height(22.dp))
                Column(Modifier.heightIn(max = CELL_H * 3).verticalScroll(rememberScrollState())) {
                    for (t in state.tracks) {
                        Box(
                            Modifier
                                .height(CELL_H)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (t.active) YumeColors.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .combinedClickable(onClick = { session.focusTrack(t.groupId, state.currentFrame) })
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                t.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (t.visible) YumeColors.text else YumeColors.textDim
                            )
                        }
                    }
                }
            }
            // Frames.
            Column(Modifier.weight(1f).horizontalScroll(scroll)) {
                Row(Modifier.height(22.dp)) {
                    for (f in 0 until frames) {
                        val here = f == shownFrame
                        Box(
                            Modifier
                                .width(CELL_W)
                                .height(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (here) YumeColors.accent else Color.Transparent)
                                .combinedClickable(onClick = { session.setFrame(f) }),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${f + 1}", textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (here) Color(0xFF1A1206) else YumeColors.textDim
                            )
                        }
                    }
                }
                Column(Modifier.heightIn(max = CELL_H * 3).verticalScroll(rememberScrollState())) {
                    for (t in state.tracks) {
                        Row(Modifier.height(CELL_H)) {
                            for (f in 0 until frames) {
                                TimelineCell(
                                    track = t,
                                    frame = f,
                                    current = f == state.currentFrame,
                                    thumbs = thumbs,
                                    onTap = { session.focusTrack(t.groupId, f) },
                                    onLongPress = { menu = t to f }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    menu?.let { (track, frame) ->
        CelMenu(state, session, track, frame) { menu = null }
    }
    if (onionSettings) {
        Dialog(onDismissRequest = { onionSettings = false }) {
            PanelCard(Modifier.width(320.dp)) {
                PanelHeader("Onion skin", onClose = { onionSettings = false })
                ToggleRow(Glyph.Eye, "Show onion skins", state.onionSkin) { session.setOnionSkin(it) }
                Text("Earlier frames show red, later ones green.", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
                Spacer(Modifier.height(8.dp))
                Text("Frames before", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
                SegmentedRow(listOf("0", "1", "2", "3"), state.onionBefore.coerceIn(0, 3), { session.setOnionSkin(state.onionSkin, before = it) })
                Spacer(Modifier.height(6.dp))
                Text("Frames after", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
                SegmentedRow(listOf("0", "1", "2", "3"), state.onionAfter.coerceIn(0, 3), { session.setOnionSkin(state.onionSkin, after = it) })
                Spacer(Modifier.height(6.dp))
                YumeSlider(
                    value = state.onionOpacity,
                    onChange = { session.setOnionSkin(state.onionSkin, opacity = it) },
                    label = "Opacity",
                    valueLabel = "${(state.onionOpacity * 100).toInt()}%",
                    min = 0.05f, max = 1f, resetTo = 0.35f
                )
            }
        }
    }
}

/** A small on/off pill. */
@Composable
private fun ToggleChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) YumeColors.accent else YumeColors.ink.copy(alpha = 0.10f))
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Color(0xFF1A1206) else YumeColors.text)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineCell(
    track: TimelineTrack,
    frame: Int,
    current: Boolean,
    thumbs: Map<Long, android.graphics.Bitmap?>,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val key = track.keys.firstOrNull { it.frame == frame }
    val shown = track.celAt(frame)
    Box(
        Modifier
            .width(CELL_W)
            .height(CELL_H)
            .background(if (current) YumeColors.accent.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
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

/** Cel and frame actions for one cell. */
@Composable
private fun CelMenu(state: EditorUiState, session: DrawingSession, track: TimelineTrack, frame: Int, onDismiss: () -> Unit) {
    val key = track.keys.firstOrNull { it.frame == frame }
    val hasEarlierCel = track.keys.any { it.frame <= frame && it.celId != 0L }
    var pickCel by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        PanelCard(Modifier.width(300.dp)) {
            PanelHeader("${track.name} · frame ${frame + 1}", onClose = onDismiss)
            if (!pickCel) {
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
                DividerLine()
                MenuRow(Glyph.Plus, "Insert a frame before") { onDismiss(); session.insertFrame(frame) }
                MenuRow(Glyph.Trash, "Delete this frame", enabled = state.frameCount > 1, danger = true) { onDismiss(); session.deleteFrame(frame) }
                DividerLine()
                MenuRow(Glyph.Layers, "New animation folder") { onDismiss(); session.newAnimationFolder() }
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
