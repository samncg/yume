package com.yume.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yume.app.data.ExportFormat
import com.yume.app.data.Exporter
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers

/** Export in any format, to the share sheet or to a file the user picks. */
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
    val rangeOnly by controller.exportRangeOnly.collectAsStateWithLifecycle()
    val n = if (range != null && rangeOnly) range.last - range.first + 1 else frames
    val busy by controller.exporting.collectAsStateWithLifecycle()
    val savers = ExportFormat.entries.map { f ->
        f to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.pickerMime)) { uri ->
            if (uri != null) controller.exportTo(f, uri)
        }
    }
    val big = width.toLong() * height > Exporter.MAX_RASTER_PIXELS
    Dialog(onDismissRequest = onDismiss) {
        PanelCard(Modifier.width(440.dp), scrollable = true) {
            PanelHeader("Export", onClose = onDismiss)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Save PNG to Gallery", enabled = !busy) {
                    controller.export()
                }
            }
            Spacer(Modifier.height(4.dp))
            val groups = listOf(
                Triple("Picture", androidx.compose.material.icons.Icons.Rounded.Image, listOf(ExportFormat.Png, ExportFormat.Jpeg, ExportFormat.Webp, ExportFormat.Pdf)),
                Triple("Layers", androidx.compose.material.icons.Icons.Rounded.Layers, listOf(ExportFormat.Psd, ExportFormat.Ora)),
                Triple("Animation", androidx.compose.material.icons.Icons.Rounded.Animation, ExportFormat.entries.filter { it.animation }),
                Triple("Replay", androidx.compose.material.icons.Icons.Rounded.History, listOf(ExportFormat.Timelapse))
            )
            for ((title, icon, formats) in groups) {
                if (formats.all { it.animation } && frames < 2) continue
                PanelSection(title, icon) {
                if (title == "Animation" && range != null) {
                    ToggleRow(Glyph.Sliders, "Only the play range (frames ${range.first + 1}–${range.last + 1})", rangeOnly) {
                        controller.exportRangeOnly.value = it
                    }
                }
                for (format in formats) {
                    val saver = savers.first { it.first == format }.second
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(format.label, style = MaterialTheme.typography.bodyMedium, color = YumeColors.text)
                            val note = when (format) {
                                ExportFormat.Yume -> "Everything, to open again in Yume Lab: layers, undo history, guides, selection"
                                ExportFormat.Png -> "Full size, lossless"
                                ExportFormat.Jpeg, ExportFormat.Webp ->
                                    if (big) "Scaled to 16 MP (use PNG for full size)" else "Full size"
                                ExportFormat.Pdf -> "One page, full size"
                                ExportFormat.Psd -> "Layers, groups and masks, for Photoshop and others"
                                ExportFormat.Ora -> "Every layer, for other paint apps"
                                ExportFormat.Timelapse -> "Replay of your painting"
                                ExportFormat.AnimGif -> "$n frames at $fps fps, loops; 256 colours, up to 800 px"
                                ExportFormat.AnimMp4 -> "$n frames at $fps fps; up to 1920 px, on white" + if (hasSound) ", with its sound" else ""
                                ExportFormat.AnimWebp -> "$n frames at $fps fps, loops; full colour with transparency"
                                ExportFormat.AnimPngs -> "One PNG per frame, up to 4096 px"
                                ExportFormat.AnimApng -> "$n frames at $fps fps, loops; full colour with transparency"
                                ExportFormat.AnimSheet -> "Every frame in one picture, in rows, for games"
                            }
                            Text(note, style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
                        }
                        SmallButton("Share", enabled = !busy) { controller.exportShare(format) }
                        Spacer(Modifier.width(6.dp))
                        SmallButton("Save…", enabled = !busy) { saver.launch(controller.suggestedName(format)) }
                    }
                }
                }
            }
            if (busy) {
                // The exporter's progress, polled while it runs.
                var p by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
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
