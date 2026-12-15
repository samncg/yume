package com.yume.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Man
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Window
import androidx.compose.material.icons.rounded.Woman
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.FigureBody
import com.yume.app.engine.Grab
import com.yume.app.engine.HandShape
import com.yume.app.engine.Joint
import com.yume.app.engine.Light3D
import com.yume.app.engine.LightType
import com.yume.app.engine.Object3D
import com.yume.app.engine.Poses
import com.yume.app.engine.Scene3D
import com.yume.app.engine.Shape3D
import kotlin.math.roundToInt

private fun shapeIcon(s: Shape3D, body: FigureBody = FigureBody.Male): ImageVector = when (s) {
    Shape3D.Figure -> if (body == FigureBody.Female) Icons.Rounded.Woman else Icons.Rounded.Man
    Shape3D.Cube -> Icons.Rounded.ViewInAr
    Shape3D.Sphere -> Icons.Rounded.Circle
    Shape3D.Cylinder -> Icons.Rounded.Storage
    Shape3D.Cone -> Icons.Rounded.ChangeHistory
}

private fun lightIcon(t: LightType): ImageVector = when (t) {
    LightType.Point -> Icons.Rounded.Lightbulb
    LightType.Sun -> Icons.Rounded.WbSunny
    LightType.Spot -> Icons.Rounded.Highlight
    LightType.Area -> Icons.Rounded.Window
}

/** Tones for 3D objects: clay, stone, wood, skin, slate. */
private val SCENE_COLOURS = listOf(0xFFD8CFC4.toInt(), 0xFFC9D3DE.toInt(), 0xFFC8A27C.toInt(), 0xFFE8C4A8.toInt(), 0xFF8C96A6.toInt(), 0xFFF2F2F2.toInt())

/** Lights: white, candle, lamp, sky, and three for colour. */
private val LIGHT_COLOURS = listOf(
    0xFFFFFFFF.toInt(), 0xFFFFB066.toInt(), 0xFFFFE0B8.toInt(), 0xFFBFD8FF.toInt(), 0xFF5B8CFF.toInt(), 0xFFFF5F6D.toInt(), 0xFF5CD6A0.toInt()
)

private fun named(objects: List<Object3D>, i: Int): String {
    val o = objects[i]
    fun name(q: Object3D) = if (q.shape == Shape3D.Figure) q.body.label else q.shape.label
    return "${name(o)} ${objects.take(i + 1).count { name(it) == name(o) }}"
}

/**
 * The 3D reference scene: figures to pose, simple shapes, lights, and a
 * perspective grid, drawn over the canvas to draw from. Placing, posing and
 * aiming happen on the canvas itself; this panel adds things and holds the
 * settings that are numbers or colours.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Scene3DPanel(state: EditorUiState, session: DrawingSession, onClose: () -> Unit) {
    val scene = state.scene3d
    val accent = YumeColors.accent.toArgb()
    LaunchedEffect(accent) { session.sceneAccent = accent }
    // On a phone the panel covers the canvas: it steps aside to show what was added.
    val compact = isCompact()
    fun added() { if (compact) onClose() }
    PanelCard(Modifier.width(PANEL_WIDTH.dp), scrollable = true) {
        // The scene's own undo and redo, beside the title.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("3D", style = MaterialTheme.typography.titleMedium, color = YumeColors.text, modifier = Modifier.weight(1f))
            YumeIconButton(Glyph.Undo, { session.sceneUndo() }, size = 34.dp, iconSize = 17.dp, enabled = state.sceneCanUndo, label = "Undo (3D)")
            YumeIconButton(Glyph.Redo, { session.sceneRedo() }, size = 34.dp, iconSize = 17.dp, enabled = state.sceneCanRedo, label = "Redo (3D)")
            Spacer(Modifier.width(4.dp))
            YumeIconButton(Glyph.Close, onClick = onClose, size = 30.dp, iconSize = 15.dp)
        }
        Spacer(Modifier.height(10.dp))
        if (scene.objects.isEmpty()) {
            PanelTip("Add a figure or a shape to draw from. It sits over the canvas, lit and with a perspective grid, and is never part of the picture unless you place it on a layer.")
        }
        PanelSection("Add", Icons.Rounded.Add) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in FigureBody.entries) AddTile("${b.label} figure", shapeIcon(Shape3D.Figure, b), Modifier.weight(1f)) { session.addSceneObject(Shape3D.Figure, b); added() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in Shape3D.entries) if (s != Shape3D.Figure) AddTile(s.label, shapeIcon(s), Modifier.weight(1f)) { session.addSceneObject(s); added() }
            }
        }
        if (scene.objects.isNotEmpty()) {
            PanelSection("On the canvas", Icons.Rounded.TouchApp) {
                Text(
                    "Tap something to choose it, drag it to move it. Drag a figure's dots to pose it: the body follows. Tap a dot for rings that turn just that part. Drag empty space to look around.",
                    style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim
                )
                // Every object, to choose (or delete) from here too.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    scene.objects.forEachIndexed { i, _ ->
                        Chip(named(scene.objects, i), i == state.sceneSelected, onDelete = { session.removeSceneObject(i) }) {
                            session.selectSceneObject(if (i == state.sceneSelected) -1 else i)
                        }
                    }
                }
            }
        }
        val sel = scene.objects.getOrNull(state.sceneSelected)
        if (sel != null) ObjectSection(state, session, sel, state.sceneSelected)
        if (scene.objects.isNotEmpty() || scene.visible) {
            LightsSection(state, session, scene)
            PanelSection("Camera", Icons.Rounded.Videocam) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Round the chosen object, or the scene.
                    val turn = sel?.turn ?: 0f
                    for ((name, at) in listOf("Front" to (0f to 5f), "Three-quarter" to (40f to 10f), "Side" to (90f to 5f), "Back" to (180f to 5f), "Above" to (0f to 88f), "Low" to (25f to -12f))) {
                        Chip(name, false) { session.updateScene { it.copy(yaw = normDeg(turn + at.first), pitch = at.second) } }
                    }
                }
                YumeSlider(scene.fov, { v -> session.updateScene { it.copy(fov = v) } }, label = "Lens (long ↔ wide)", valueLabel = "${scene.fov.roundToInt()}°", min = 12f, max = 110f, resetTo = 40f)
                SmallButton("Frame the scene") { session.frameScene() }
            }
            PanelSection("Perspective grid", Icons.Rounded.GridOn) {
                ToggleRow(Glyph.Grid, "Ground grid", scene.grid) { on -> session.updateScene { it.copy(grid = on) } }
                ToggleRow(Glyph.Sliders, "Horizon line", scene.horizon) { on -> session.updateScene { it.copy(horizon = on) } }
                if (scene.grid) {
                    YumeSlider(scene.gridSize, { v -> session.updateScene { it.copy(gridSize = v) } }, label = "Grid spacing", valueLabel = "%.2f m".format(scene.gridSize), min = 0.1f, max = 2f, resetTo = 0.5f)
                }
                PanelTip("The grid turns with the camera, so its lines run to the scene's true vanishing points.")
            }
            PanelSection("Show", Icons.Rounded.Layers) {
                ToggleRow(Glyph.Eye, "Show the 3D scene", scene.visible) { on -> session.updateScene { it.copy(visible = on) } }
                YumeSlider(scene.opacity, { v -> session.updateScene { it.copy(opacity = v) } }, label = "Opacity", valueLabel = "${(scene.opacity * 100).roundToInt()}%", min = 0.05f, max = 1f, resetTo = 0.85f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Place on a new layer", enabled = scene.objects.isNotEmpty()) { session.placeSceneOnLayer() }
                    SmallButton("Clear the scene", enabled = scene.objects.isNotEmpty()) {
                        session.selectSceneObject(-1)
                        session.updateScene { it.copy(objects = emptyList(), visible = false) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ObjectSection(state: EditorUiState, session: DrawingSession, sel: Object3D, i: Int) {
    fun change(f: (Object3D) -> Object3D) = session.updateSceneObject(i, f)
    PanelSection(named(state.scene3d.objects, i), shapeIcon(sel.shape, sel.body)) {
        if (sel.shape == Shape3D.Figure) {
            SegmentedRow(FigureBody.entries.map { it.label }, sel.body.ordinal, { k ->
                val to = FigureBody.entries[k]
                // One still as tall as its body is takes the new body's height.
                change { o -> if (kotlin.math.abs(o.sy - o.body.tall) < 0.005f) o.copy(body = to, sx = to.tall, sy = to.tall, sz = to.tall) else o.copy(body = to) }
            })
            SectionLabel("Pose")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((name, _) in Poses.all) Chip(name, false) { change { it.copy(pose = Poses.named(name)) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Mirror the pose") { change { o -> o.copy(pose = o.pose?.let { Poses.mirrored(it) }) } }
                state.scenePart?.let { p -> SmallButton("Reset ${p.label.lowercase()}") { session.resetScenePart(i) } }
            }
            SectionLabel(when (state.scenePart) { Grab.HandL -> "Left hand"; Grab.HandR -> "Right hand"; else -> "Hands" })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (h in HandShape.entries) Chip(h.label, false) { change { withHand(it, h, state.scenePart) } }
            }
            YumeSlider(sel.sy, { v -> change { it.copy(sx = v, sy = v, sz = v) } },
                label = "Height", valueLabel = "%.2f m".format(sel.sy), min = 0.3f, max = 3f, resetTo = sel.body.tall)
        } else {
            YumeSlider(sel.sx, { v -> change { it.copy(sx = v) } }, label = "Width", valueLabel = "%.2f m".format(sel.sx), min = 0.05f, max = 4f)
            YumeSlider(sel.sy, { v -> change { it.copy(sy = v) } }, label = "Height", valueLabel = "%.2f m".format(sel.sy), min = 0.05f, max = 4f)
            YumeSlider(sel.sz, { v -> change { it.copy(sz = v) } }, label = "Depth", valueLabel = "%.2f m".format(sel.sz), min = 0.05f, max = 4f)
        }
        ToggleRow(Glyph.Guides, "Guide lines", sel.guides) { on -> change { it.copy(guides = on) } }
        if (sel.tip != 0f || sel.roll != 0f || sel.y != 0f) {
            SmallButton("Stand it upright on the ground") { change { it.copy(tip = 0f, roll = 0f, y = 0f) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (c in SCENE_COLOURS) ColorSwatch(c, sel.color == c, { change { it.copy(color = c) } }, size = 28.dp)
            ColorSwatch(state.color, sel.color == state.color && sel.color !in SCENE_COLOURS, { change { it.copy(color = state.color) } }, size = 28.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Duplicate") { session.duplicateSceneObject(i) }
            DangerButton("Delete") { session.removeSceneObject(i) }
        }
    }
}

/** [o] with its chosen hand (or both, when no hand is chosen) shaped as [h]. */
private fun withHand(o: Object3D, h: HandShape, part: Grab?): Object3D {
    val pose = (o.pose ?: return o).copyOf(Joint.POSE_SIZE)
    if (part != Grab.HandR) h.v.copyInto(pose, Joint.HANDS)
    if (part != Grab.HandL) h.v.copyInto(pose, Joint.HANDS + Joint.HAND_SIZE)
    return o.copy(pose = pose)
}

@Composable
private fun LightsSection(state: EditorUiState, session: DrawingSession, scene: Scene3D) {
    PanelSection("Lights", Icons.Rounded.Lightbulb) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in LightType.entries) AddTile("+ ${t.label}", lightIcon(t), Modifier.weight(1f)) { session.addSceneLight(t) }
        }
        scene.lights.forEachIndexed { i, l ->
            val on = i == state.sceneLight
            LightRow(
                "${l.type.label} ${scene.lights.take(i + 1).count { it.type == l.type }}", l, on,
                onToggle = { session.updateSceneLight(i) { it.copy(on = !it.on) } },
                onCopy = { session.duplicateSceneLight(i) },
                onDelete = { session.removeSceneLight(i) },
                onClick = { session.selectSceneLight(if (on) -1 else i) }
            )
            if (on) LightSettings(l, state.color) { f -> session.updateSceneLight(i, f) }
        }
        if (scene.lights.isEmpty()) PanelTip("No lights: only the light from all around is left.")
        else if (state.sceneLight < 0) PanelTip("Tap a light here or on the canvas. Drag it to place it, drag its crosshair to aim it.")
        YumeSlider(scene.ambient, { v -> session.updateScene { it.copy(ambient = v) } }, label = "Light from all around", valueLabel = "${(scene.ambient * 100).roundToInt()}%", min = 0f, max = 1f, resetTo = 0.3f)
        ToggleRow(Glyph.Layers, "Shadows", scene.shadows) { on -> session.updateScene { it.copy(shadows = on) } }
    }
}

@Composable
private fun LightRow(name: String, l: Light3D, chosen: Boolean, onToggle: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressBounce(source, 0.98f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (chosen) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.06f))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(lightIcon(l.type), null, tint = if (chosen) YumeColors.accent else YumeColors.text.copy(alpha = if (l.on) 1f else 0.4f), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(l.color)).border(1.dp, YumeColors.ink.copy(alpha = 0.3f), CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium, color = if (chosen) YumeColors.accent else YumeColors.text.copy(alpha = if (l.on) 1f else 0.5f), modifier = Modifier.weight(1f), maxLines = 1)
        YumeIconButton(if (l.on) Glyph.Eye else Glyph.EyeOff, onToggle, size = 36.dp, iconSize = 18.dp, label = if (l.on) "Turn off" else "Turn on")
        YumeIconButton(Glyph.Copy, onCopy, size = 36.dp, iconSize = 17.dp, label = "Duplicate")
        YumeIconButton(Glyph.Trash, onDelete, size = 36.dp, iconSize = 17.dp, label = "Delete", tint = YumeColors.danger)
    }
}

@Composable
private fun LightSettings(l: Light3D, brush: Int, change: ((Light3D) -> Light3D) -> Unit) {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SegmentedRow(LightType.entries.map { it.label }, l.type.ordinal, { k -> change { it.copy(type = LightType.entries[k]) } })
        Text(l.type.about, style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            for (c in LIGHT_COLOURS) ColorSwatch(c, l.color == c, { change { it.copy(color = c) } })
            // The colour being painted with, for any other.
            ColorSwatch(brush, l.color == brush && brush !in LIGHT_COLOURS, { change { it.copy(color = brush) } })
        }
        Text("The last one is your brush colour.", style = MaterialTheme.typography.labelSmall, color = YumeColors.textDim)
        YumeSlider(l.strength, { v -> change { it.copy(strength = v) } }, label = "Strength", valueLabel = "${(l.strength * 100).roundToInt()}%", min = 0f, max = Light3D.MAX_STRENGTH, resetTo = 1f)
        when (l.type) {
            LightType.Spot -> {
                YumeSlider(l.angle, { v -> change { it.copy(angle = v) } }, label = "Cone", valueLabel = "${l.angle.roundToInt()}°", min = Light3D.MIN_ANGLE, max = Light3D.MAX_ANGLE, resetTo = 45f)
                YumeSlider(l.blend, { v -> change { it.copy(blend = v) } }, label = "Soft edge", valueLabel = "${(l.blend * 100).roundToInt()}%", min = 0f, max = 1f, resetTo = 0.25f)
            }
            LightType.Area -> {
                YumeSlider(l.width, { v -> change { it.copy(width = v) } }, label = "Width", valueLabel = "%.2f m".format(l.width), min = Light3D.MIN_SIZE, max = Light3D.MAX_SIZE, resetTo = 1f)
                YumeSlider(l.height, { v -> change { it.copy(height = v) } }, label = "Height", valueLabel = "%.2f m".format(l.height), min = Light3D.MIN_SIZE, max = Light3D.MAX_SIZE, resetTo = 1f)
            }
            else -> {}
        }
        ToggleRow(Glyph.Layers, "Casts shadows", l.shadows) { on -> change { it.copy(shadows = on) } }
        if (l.shadows && l.type != LightType.Area) {
            YumeSlider(l.soft, { v -> change { it.copy(soft = v) } }, label = "Soft shadows", valueLabel = "${(l.soft * 100).roundToInt()}%", min = 0f, max = 1f, resetTo = if (l.type == LightType.Sun) 0.08f else 0.15f)
        }
    }
}

/**
 * Along the bottom while the 3D scene is worked on, so the panel can be
 * closed and the whole canvas used (on a phone above all): slide and zoom
 * the view by dragging the buttons, the settings, and done. What is chosen
 * shows its quick settings above it.
 */
@Composable
internal fun Scene3DBar(state: EditorUiState, session: DrawingSession, quick: Boolean, onSettings: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val accent = YumeColors.accent.toArgb()
    LaunchedEffect(accent) { session.sceneAccent = accent }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val figure = state.scene3d.objects.getOrNull(state.sceneSelected)?.takeIf { it.shape == Shape3D.Figure }
        val light = state.scene3d.lights.getOrNull(state.sceneLight)
        val part = state.scenePart
        // The open panel has these already.
        if (quick && figure != null) {
            BarStrip {
                val i = state.sceneSelected
                if (part == null) {
                    Text("Pose", style = MaterialTheme.typography.labelMedium, color = YumeColors.textDim)
                    for ((name, _) in Poses.all) Chip(name, false) { session.updateSceneObject(i) { it.copy(pose = Poses.named(name)) } }
                } else {
                    Text(part.label, style = MaterialTheme.typography.labelMedium, color = YumeColors.accent)
                    Chip("Reset", false) { session.resetScenePart(i) }
                    if (part == Grab.HandL || part == Grab.HandR) for (h in HandShape.entries) Chip(h.label, false) { session.updateSceneObject(i) { withHand(it, h, part) } }
                }
            }
        } else if (quick && light != null) {
            Box(Modifier.padding(bottom = 8.dp).widthIn(max = 340.dp).glass(corner = 20f, weight = GlassWeight.Heavy).blockCanvasTouches().padding(horizontal = 14.dp, vertical = 6.dp)) {
                YumeSlider(light.strength, { v -> session.updateSceneLight(state.sceneLight) { it.copy(strength = v) } },
                    label = "${light.type.label} strength", valueLabel = "${(light.strength * 100).roundToInt()}%", min = 0f, max = Light3D.MAX_STRENGTH, resetTo = 1f)
            }
        }
        Row(
            Modifier
                .glass(corner = 26f, weight = GlassWeight.Heavy)
                .blockCanvasTouches()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            YumeIconButton(Glyph.Sliders, onSettings, size = 42.dp, label = "3D settings")
            DragPad(Icons.Rounded.OpenWith, "Drag to slide the view") { dx, dy -> session.scenePan(dx, dy) }
            DragPad(Icons.Rounded.ZoomIn, "Drag to zoom the view") { dx, dy -> session.sceneZoom(kotlin.math.exp((dx - dy) / 420f)) }
            Box(
                Modifier.size(42.dp).clip(CircleShape).clickable { session.frameScene() }.semantics { contentDescription = "Frame the scene" },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.CenterFocusStrong, null, tint = YumeColors.text, modifier = Modifier.size(21.dp)) }
            SmallButton("Done", onClick = onDone)
        }
    }
}

@Composable
private fun BarStrip(content: @Composable () -> Unit) {
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
            .widthIn(max = 560.dp)
            .glass(corner = 20f, weight = GlassWeight.Heavy)
            .blockCanvasTouches()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) { content() }
}

/** A button to drag on: the view follows the finger from there. */
@Composable
private fun DragPad(icon: ImageVector, label: String, onDrag: (Float, Float) -> Unit) {
    var held by remember { androidx.compose.runtime.mutableStateOf(false) }
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (held) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.08f))
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { held = true }, onDragEnd = { held = false }, onDragCancel = { held = false }) { c, d -> c.consume(); drag(d.x, d.y) }
            },
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = if (held) YumeColors.accent else YumeColors.text, modifier = Modifier.size(21.dp)) }
}

private fun normDeg(v: Float): Float {
    var a = v % 360f
    if (a > 180f) a -= 360f
    if (a < -180f) a += 360f
    return a
}

@Composable
private fun AddTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier
            .pressBounce(source, 0.9f)
            .clip(RoundedCornerShape(12.dp))
            .background(YumeColors.ink.copy(alpha = 0.06f))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = YumeColors.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = YumeColors.text, maxLines = 1)
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onDelete: (() -> Unit)? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier
            .pressBounce(source)
            .clip(RoundedCornerShape(50))
            .background(if (on) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.08f))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(start = 12.dp, end = if (onDelete != null) 4.dp else 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) YumeColors.accent else YumeColors.text)
        if (onDelete != null) {
            Spacer(Modifier.width(4.dp))
            // Delete without choosing it first.
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Text("✕", style = MaterialTheme.typography.labelSmall, color = YumeColors.textDim)
            }
        }
    }
}

/** A button for removing something: red text, so it is not pressed by mistake for another. */
@Composable
private fun DangerButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = Color(0xFFE5484D),
        modifier = Modifier
            .pressBounce(source)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x22E5484D))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}
