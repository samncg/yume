package com.yume.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yume.app.engine.BrushAssets
import com.yume.app.engine.BrushCategory
import com.yume.app.engine.BrushPreset
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.DualTip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private class TipChoice(val label: String, val shapeId: String, val hardness: Float, val grain: Float = 0f, val grainId: String = "")

private val TIPS = listOf(
    TipChoice("Round", "", 0.95f),
    TipChoice("Soft", "", 0.15f),
    TipChoice("Chalk", "yume-chalk", 1f),
    TipChoice("Splatter", "yume-splatter", 1f),
    TipChoice("Dry hairs", "yume-dry", 1f),
    TipChoice("Lines", "yume-hatch", 1f),
    TipChoice("Leaves", "yume-foliage", 1f),
    TipChoice("Stars", "yume-star", 1f),
    TipChoice("Paper", "", 0.6f, 1f, "yume-paper"),
    TipChoice("Sponge", "", 0.6f, 1f, "yume-sponge"),
    TipChoice("Canvas", "", 0.6f, 1f, "yume-canvas")
)

/** The second tip of a dual brush: on or off, which tip, and how it is laid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DualBrushControls(preset: BrushPreset, session: DrawingSession) {
    if (preset.category == BrushCategory.Smudge) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember(preset.id) { mutableStateOf(false) }
    var note by remember(preset.id) { mutableStateOf<String?>(null) }
    fun upd(f: (DualTip) -> DualTip) = session.updatePreset { p -> p.copy(dual = p.dual?.let(f)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }
                    .getOrNull()?.let { BrushAssets.importShape(it) }
            }
            if (id != null) { note = null; upd { it.copy(shapeId = id, grain = 0f, grainId = "") } }
            else note = "That image could not be read."
        }
    }
    val d = preset.dual
    ToggleRow(Glyph.Brush, "Second tip", d != null) { on ->
        session.updatePreset { it.copy(dual = if (on) DualTip(shapeId = "yume-chalk", hardness = 1f) else null) }
    }
    if (d == null) {
        PanelTip("A dual brush paints with one tip through the pattern of a second one, for dry, speckled and textured strokes.")
        return
    }
    if (preset.activeDual == null) {
        PanelTip("The second tip is resting: it does not work together with Wet paint or Wet bleed. Turn those off below to use it.")
    }
    SegmentedRow(
        listOf("Paint inside", "Cut out"), if (d.cutOut) 1 else 0,
        { i -> upd { it.copy(cutOut = i == 1) } }, Modifier.fillMaxWidth().padding(top = 4.dp)
    )
    Text("Tip", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
    val current = TIPS.firstOrNull { it.shapeId == d.shapeId && it.grainId == d.grainId && (it.shapeId.isNotEmpty() || it.hardness == d.hardness) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (t in TIPS) ChoiceChip(t.label, t === current) {
            upd { it.copy(shapeId = t.shapeId, hardness = t.hardness, grain = t.grain, grainId = t.grainId) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton(if (choosing) "Hide brushes" else "From a brush…") { choosing = !choosing }
        SmallButton("From an image…") { picker.launch("image/*") }
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim) }
    if (choosing) {
        // One of each tip: many brushes share the round one.
        val brushes = remember(preset.id) {
            session.presets.filter { it.id != preset.id && it.category == BrushCategory.Brush }.distinctBy { it.dabKey }
        }
        Column {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in brushes) ChoiceChip(b.name, d.tipKey == DualTip.of(b).tipKey) {
                    val tip = DualTip.of(b)
                    upd { tip.copy(size = it.size, amount = it.amount, cutOut = it.cutOut, count = it.count, sizeJitter = it.sizeJitter) }
                }
            }
        }
    }
    YumeSlider(
        value = d.amount, onChange = { v -> upd { it.copy(amount = v) } },
        label = "Strength", valueLabel = "${(d.amount * 100).roundToInt()}%"
    )
    YumeSlider(
        value = d.size, onChange = { v -> upd { it.copy(size = v) } },
        label = "Tip size", valueLabel = "${(d.size * 100).roundToInt()}% of the brush", min = 0.05f, max = 2f
    )
    YumeSlider(
        value = d.spacing, onChange = { v -> upd { it.copy(spacing = v) } },
        label = "Tip spacing", valueLabel = "${(d.spacing * 100).roundToInt()}%", min = 0.04f, max = 2f
    )
    YumeSlider(
        value = d.count.toFloat(), onChange = { v -> upd { it.copy(count = v.roundToInt().coerceIn(1, 16)) } },
        label = "Tips each time", valueLabel = "${d.count}", min = 1f, max = 16f
    )
    YumeSlider(
        value = d.scatter, onChange = { v -> upd { it.copy(scatter = if (v < 0.02f) 0f else v) } },
        label = "Scatter", valueLabel = if (d.scatter < 0.02f) "Off" else "${(d.scatter * 100).roundToInt()}%", min = 0f, max = 2f
    )
    YumeSlider(
        value = d.sizeJitter, onChange = { v -> upd { it.copy(sizeJitter = v) } },
        label = "Size variation", valueLabel = "${(d.sizeJitter * 100).roundToInt()}%"
    )
    Text("Tip direction", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
    SegmentedRow(
        listOf("Fixed", "Stroke", "Tilt", "Random"), d.rotationMode,
        { m -> upd { it.copy(rotationMode = m) } }, Modifier.fillMaxWidth()
    )
    if (d.rotationMode != 3) YumeSlider(
        value = (d.rotation % 360f + 360f) % 360f, onChange = { v -> upd { it.copy(rotation = v) } },
        label = "Angle", valueLabel = "${d.rotation.roundToInt()}°", min = 0f, max = 359f
    )
}
