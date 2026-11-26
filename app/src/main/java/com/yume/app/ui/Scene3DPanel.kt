package com.yume.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.Joint
import com.yume.app.engine.Poses
import com.yume.app.engine.Shape3D
import kotlin.math.roundToInt

private fun shapeIcon(s: Shape3D): ImageVector = when (s) {
    Shape3D.Figure -> Icons.Rounded.Accessibility
    Shape3D.Cube -> Icons.Rounded.ViewInAr
    Shape3D.Sphere -> Icons.Rounded.Circle
    Shape3D.Cylinder -> Icons.Rounded.Storage
    Shape3D.Cone -> Icons.Rounded.ChangeHistory
}

/** Tones for 3D objects: clay, stone, wood, skin, slate. */
private val SCENE_COLOURS = listOf(0xFFD8CFC4.toInt(), 0xFFC9D3DE.toInt(), 0xFFC8A27C.toInt(), 0xFFE8C4A8.toInt(), 0xFF8C96A6.toInt(), 0xFFF2F2F2.toInt())

/**
 * The 3D reference scene: posable figures and simple shapes, lit, with a
 * perspective grid, drawn over the canvas to draw from. While this panel is
 * open one finger works the scene; two still move the canvas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Scene3DPanel(state: EditorUiState, session: DrawingSession, onClose: () -> Unit) {
    val scene = state.scene3d
    val accent = YumeColors.accent.toArgb()
    LaunchedEffect(accent) { session.sceneAccent = accent }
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
                for (s in Shape3D.entries) {
                    AddTile(s.label, shapeIcon(s), Modifier.weight(1f)) { session.addSceneObject(s) }
                }
            }
        }
        if (scene.objects.isNotEmpty()) {
            val hasFigure = scene.objects.any { it.shape == Shape3D.Figure }
            PanelSection("Touches", Icons.Rounded.PanTool) {
                SegmentedRow(
                    options = if (hasFigure) listOf("Move", "Pose") else listOf("Move"),
                    selectedIndex = if (state.scenePoseMode && hasFigure) 1 else 0,
                    onSelect = { session.setScenePoseMode(it == 1) }
                )
                Text(
                    if (state.scenePoseMode) "Tap a body part, then drag its coloured rings to bend, twist or swing it. The hips have an arrow to raise or lower the figure."
                    else "Drag an object to move it. Its coloured rings turn it, the yellow arrow lifts it, the red ✕ deletes it. Drag empty space to look around.",
                    style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim
                )
                // Every object, to choose (or delete) from here too.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    scene.objects.forEachIndexed { i, o ->
                        Chip(
                            "${o.shape.label} ${scene.objects.take(i + 1).count { it.shape == o.shape }}", i == state.sceneSelected,
                            onDelete = { session.removeSceneObject(i) }
                        ) {
                            session.selectSceneObject(if (i == state.sceneSelected) -1 else i)
                        }
                    }
                }
            }
        }
        val sel = scene.objects.getOrNull(state.sceneSelected)
        if (sel != null) {
            val i = state.sceneSelected
            PanelSection(sel.shape.label, shapeIcon(sel.shape)) {
                if (sel.shape == Shape3D.Figure) {
                    SectionLabel("Pose")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((name, _) in Poses.all) {
                            Chip(name, false) { session.updateSceneObject(i) { it.copy(pose = Poses.named(name)) } }
                        }
                    }
                    val joint = Joint.entries.getOrNull(state.sceneJoint)
                    if (joint != null && state.scenePoseMode) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(joint.label, style = MaterialTheme.typography.bodyMedium, color = YumeColors.accent, modifier = Modifier.weight(1f))
                            SmallButton("Reset this part") { session.resetSceneJoint(i, joint.ordinal) }
                        }
                    } else if (state.scenePoseMode) {
                        PanelTip("Tap a body part on the canvas to pose it with its rings.")
                    }
                    YumeSlider(sel.sy, { v -> session.updateSceneObject(i) { it.copy(sx = v, sy = v, sz = v) } },
                        label = "Height", valueLabel = "%.2f m".format(sel.sy), min = 0.3f, max = 3f, resetTo = 1.75f)
                } else {
                    YumeSlider(sel.sx, { v -> session.updateSceneObject(i) { it.copy(sx = v) } }, label = "Width", valueLabel = "%.2f m".format(sel.sx), min = 0.1f, max = 4f)
                    YumeSlider(sel.sy, { v -> session.updateSceneObject(i) { it.copy(sy = v) } }, label = "Height", valueLabel = "%.2f m".format(sel.sy), min = 0.1f, max = 4f)
                    YumeSlider(sel.sz, { v -> session.updateSceneObject(i) { it.copy(sz = v) } }, label = "Depth", valueLabel = "%.2f m".format(sel.sz), min = 0.1f, max = 4f)
                }
                if (sel.turn != 0f || sel.tip != 0f || sel.roll != 0f || sel.y != 0f) {
                    SmallButton("Stand it upright on the ground") { session.updateSceneObject(i) { it.copy(turn = 0f, tip = 0f, roll = 0f, y = 0f) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (c in SCENE_COLOURS) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(if (sel.color == c) 3.dp else 1.dp, if (sel.color == c) YumeColors.accent else YumeColors.ink.copy(alpha = 0.25f), CircleShape)
                                .clickable { session.updateSceneObject(i) { it.copy(color = c) } }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Duplicate") { session.duplicateSceneObject(i) }
                    DangerButton("Delete ${sel.shape.label.lowercase()}") { session.removeSceneObject(i) }
                }
            }
        }
        if (scene.objects.isNotEmpty() || scene.visible) {
            PanelSection("Camera", Icons.Rounded.Videocam) {
                YumeSlider(normDeg(scene.yaw), { v -> session.updateScene { it.copy(yaw = v) } }, label = "Look from", valueLabel = "${normDeg(scene.yaw).roundToInt()}°", min = -180f, max = 180f, resetTo = 20f)
                YumeSlider(scene.pitch, { v -> session.updateScene { it.copy(pitch = v) } }, label = "Height (angle)", valueLabel = "${scene.pitch.roundToInt()}°", min = -30f, max = 85f, resetTo = 12f)
                YumeSlider(scene.distance, { v -> session.updateScene { it.copy(distance = v) } }, label = "Distance", valueLabel = "%.1f m".format(scene.distance), min = 0.6f, max = 30f)
                YumeSlider(scene.fov, { v -> session.updateScene { it.copy(fov = v) } }, label = "Lens (wide ↔ long)", valueLabel = "${scene.fov.roundToInt()}°", min = 12f, max = 110f, resetTo = 40f)
                SmallButton("Frame the scene") { session.frameScene() }
            }
            PanelSection("Light", Icons.Rounded.LightMode) {
                YumeSlider(normDeg(scene.lightTurn), { v -> session.updateScene { it.copy(lightTurn = v) } }, label = "Light from", valueLabel = "${normDeg(scene.lightTurn).roundToInt()}°", min = -180f, max = 180f, resetTo = 40f)
                YumeSlider(scene.lightHeight, { v -> session.updateScene { it.copy(lightHeight = v) } }, label = "Light height", valueLabel = "${scene.lightHeight.roundToInt()}°", min = 5f, max = 90f, resetTo = 50f)
                ToggleRow(Glyph.Layers, "Shadows on the ground", scene.shadows) { on -> session.updateScene { it.copy(shadows = on) } }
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
