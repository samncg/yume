package com.yume.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yume.app.data.ExportFormat
import com.yume.app.data.Exporter

/** The export dialog's kinds of export, each with its formats. */
private enum class ExportKind(val label: String, val icon: ImageVector, val formats: List<ExportFormat>) {
    Picture("Picture", Icons.Rounded.Image, listOf(ExportFormat.Png, ExportFormat.Jpeg, ExportFormat.Webp, ExportFormat.Pdf)),
    Layers("Layers", Icons.Rounded.Layers, listOf(ExportFormat.Psd, ExportFormat.Ora, ExportFormat.Yume)),
    Animation("Animation", Icons.Rounded.Animation, ExportFormat.entries.filter { it.animation }),
    Replay("Replay", Icons.Rounded.History, listOf(ExportFormat.Timelapse))
}

/** The format chosen last, per kind, so the dialog opens where it was left. */
private val lastFormat = HashMap<ExportKind, ExportFormat>()
private var lastKind = ExportKind.Picture

/**
 * Export: a tab per kind of export (picture, layers, animation, replay), a
 * menu of that kind's formats with a line on what each gives, and one Share
 * and one Save button.
 */
@Composable
fun ExportDialog(
    controller: EditorController,
    width: Int,
    height: Int,
    onDismiss: () -> Unit,
    /** Frames in the animation (1: a still picture, no animation formats). */
    frames: Int = 1,
    fps: Int = 12,
    /** The play range, when one is set (animation exports can keep to it). */
    range: IntRange? = null,
    /** The animation has a sound (MP4 exports carry it). */
    hasSound: Boolean = false
) {
    val busy by controller.exporting.collectAsStateWithLifecycle()
    val rangeOnly by controller.exportRangeOnly.collectAsStateWithLifecycle()
    val n = if (range != null && rangeOnly) range.last - range.first + 1 else frames
    val savers = ExportFormat.entries.associateWith { f ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.pickerMime)) { uri ->
            if (uri != null) controller.exportTo(f, uri)
        }
    }
    val big = width.toLong() * height > Exporter.MAX_RASTER_PIXELS
    val kinds = ExportKind.entries.filter { it != ExportKind.Animation || frames >= 2 }
    var kind by remember { mutableStateOf(lastKind.takeIf { it in kinds } ?: ExportKind.Picture) }
    var format by remember(kind) { mutableStateOf(lastFormat[kind] ?: kind.formats.first()) }
    fun note(f: ExportFormat): String = when (f) {
        ExportFormat.Yume -> "Everything, to open again in Yume Lab: layers, undo history, guides, selection"
        ExportFormat.Png -> "Full size, lossless"
        ExportFormat.Jpeg, ExportFormat.Webp -> if (big) "Scaled to 16 MP (use PNG for full size)" else "Full size, smaller files"
        ExportFormat.Pdf -> "One page, full size"
        ExportFormat.Psd -> "Layers, groups and masks, for Photoshop and others"
        ExportFormat.Ora -> "Every layer, for Krita and other paint apps"
        ExportFormat.Timelapse -> "A video replay of your painting"
        ExportFormat.AnimGif -> "$n frames at $fps fps, loops; 256 colours, up to 800 px"
        ExportFormat.AnimMp4 -> "$n frames at $fps fps; up to 1920 px, on white" + if (hasSound) ", with its sound" else ""
        ExportFormat.AnimWebp -> "$n frames at $fps fps, loops; full colour with transparency"
        ExportFormat.AnimApng -> "$n frames at $fps fps, loops; full colour with transparency"
        ExportFormat.AnimSheet -> "Every frame in one picture, in rows, for games"
        ExportFormat.AnimPngs -> "One PNG per frame in a zip, up to 4096 px"
    }
    Dialog(onDismissRequest = onDismiss) {
        PanelCard(Modifier.width(460.dp)) {
            PanelHeader("Export", onClose = onDismiss)
            // Kinds of export, as tabs.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in kinds) {
                    val on = k == kind
                    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        Modifier
                            .weight(1f)
                            .pressBounce(source, 0.93f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.06f))
                            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current) {
                                kind = k
                                lastKind = k
                            }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(k.icon, null, tint = if (on) YumeColors.accent else YumeColors.text, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(k.label, style = MaterialTheme.typography.labelMedium, color = if (on) YumeColors.accent else YumeColors.text, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionLabel("Format")
            Spacer(Modifier.height(6.dp))
            FormatMenu(format, kind.formats, ::note) {
                format = it
                lastFormat[kind] = it
            }
            if (kind == ExportKind.Animation && range != null) {
                Spacer(Modifier.height(4.dp))
                ToggleRow(Glyph.Sliders, "Only the play range (frames ${range.first + 1}–${range.last + 1})", rangeOnly) {
                    controller.exportRangeOnly.value = it
                }
            }
            Spacer(Modifier.height(14.dp))
            // One Share and one Save, for the format chosen.
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExportButton("Share", Icons.Rounded.Share, !busy, Modifier.weight(1f)) { controller.exportShare(format) }
                ExportButton("Save…", Icons.Rounded.Save, !busy, Modifier.weight(1f), primary = true) {
                    savers.getValue(format).launch(controller.suggestedName(format))
                }
            }
            if (kind == ExportKind.Picture) {
                Text(
                    "Or save a PNG straight to the Gallery",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (busy) YumeColors.textDim else YumeColors.accent,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = !busy) { controller.export() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            if (busy) {
                // The exporter's progress, polled while it runs.
                var p by remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    while (true) {
                        p = Exporter.progress
                        kotlinx.coroutines.delay(100)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (p >= 0f) "Exporting… ${(p * 100).toInt().coerceIn(0, 100)}%" else "Exporting…",
                    style = MaterialTheme.typography.bodySmall, color = YumeColors.accent
                )
                Spacer(Modifier.height(6.dp))
                if (p >= 0f) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        color = YumeColors.accent,
                        trackColor = YumeColors.track,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    androidx.compose.material3.LinearProgressIndicator(
                        color = YumeColors.accent,
                        trackColor = YumeColors.track,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** The chosen format, opening a menu of the others (each with its note). */
@Composable
private fun FormatMenu(selected: ExportFormat, formats: List<ExportFormat>, note: (ExportFormat) -> String, onPick: (ExportFormat) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(YumeColors.ink.copy(alpha = 0.07f))
                .clickable(enabled = formats.size > 1) { open = true }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(selected.label, style = MaterialTheme.typography.bodyMedium, color = YumeColors.text)
                Text(note(selected), style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
            }
            if (formats.size > 1) Icon(Icons.Rounded.ExpandMore, "Choose a format", tint = YumeColors.textDim)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = YumeColors.panelAlt,
            shape = RoundedCornerShape(14.dp)
        ) {
            for (f in formats) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(f.label, style = MaterialTheme.typography.bodyMedium, color = YumeColors.text)
                            Text(note(f), style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
                        }
                    },
                    trailingIcon = if (f == selected) ({ Icon(Icons.Rounded.Check, null, tint = YumeColors.accent) }) else null,
                    onClick = {
                        open = false
                        onPick(f)
                    }
                )
            }
        }
    }
}

@Composable
private fun ExportButton(label: String, icon: ImageVector, enabled: Boolean, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier
            .pressBounce(source)
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) YumeColors.accent.copy(alpha = if (enabled) 1f else 0.4f) else YumeColors.ink.copy(alpha = 0.08f))
            .clickable(enabled = enabled, interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = if (primary) androidx.compose.ui.graphics.Color(0xFF1A1206) else if (enabled) YumeColors.text else YumeColors.textDim
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}
