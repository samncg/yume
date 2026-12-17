package com.yume.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yume.app.engine.BalloonShape
import com.yume.app.engine.BalloonSpec
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.TextColorTarget
import com.yume.app.engine.TextFonts
import com.yume.app.engine.TextSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** The text tool's font names, for Settings. */
internal val TEXT_FONT_LABELS: List<String> get() = TextFonts.SYSTEM.map { it.label }

/** The system fonts as rows of three choices (one selection across all rows). */
@Composable
internal fun FontPicker(selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TEXT_FONT_LABELS.chunked(3).forEachIndexed { row, chunk ->
            val start = row * 3
            SegmentedRow(
                options = chunk,
                selectedIndex = if (selected in start until start + chunk.size) selected - start else -1,
                onSelect = { onSelect(start + it) }
            )
        }
    }
}

/** The last tap on the words the keyboard came up for (a panel opened again must not ask twice). */
private var answeredFocus: Pair<Int, Int> = 0 to 0

/**
 * The text tool's panel. With a text open it edits that text, live on the
 * canvas; with none it sets how the next one will look.
 */
@Composable
fun TextPanel(
    state: EditorUiState,
    session: DrawingSession,
    onClose: () -> Unit,
    /** Opens the colour panel, for one of the text's colours. */
    onColors: () -> Unit
) {
    val edit = state.textEdit
    val s = edit?.spec ?: state.textStyle
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { session.setTextColorTarget(TextColorTarget.Text) }

    val compact = isCompact()
    // On a phone the panel leaves the upper half of the canvas in sight.
    val tall = LocalConfiguration.current.screenHeightDp / (com.yume.app.data.AppSettings.uiScale * UI_SCALE_BASE)
    val size = if (compact) Modifier.heightIn(max = (tall * 0.46f).dp) else Modifier
    // While typing on a phone only the words show: the canvas needs the room.
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    val typing = compact && edit != null && imeBottom > 0
    var place by remember { mutableStateOf<android.graphics.RectF?>(null) }
    val windowHeight = LocalView.current.rootView.height.toFloat()
    LaunchedEffect(edit?.session, edit?.focus, place, imeBottom) {
        if (edit == null || imeBottom == 0) return@LaunchedEffect
        // Once the panel and the keyboard have come to rest.
        kotlinx.coroutines.delay(260)
        place?.let { session.showText(it, windowHeight - imeBottom, below = compact) }
    }
    PanelCard(
        Modifier.width(PANEL_WIDTH.dp).then(size).onGloballyPositioned {
            val b = it.boundsInRoot()
            val r = android.graphics.RectF(b.left, b.top, b.right, b.bottom)
            if (r != place) place = r
        },
        scrollable = true
    ) {
        if (!typing) PanelHeader(if (edit == null) "New text" else if (s.balloon != null) "Speech balloon" else "Text", onClose)
        if (edit != null) {
            Words(state, session, typing)
            if (edit.fontMissing && !typing) PanelTip("This text's font is not on this device. Get it again under Font to have its look back.")
        } else {
            PanelTip("Tap the canvas to add text, or tap a text to change it. These settings are for the next one.")
        }
        if (typing) return@PanelCard
        Spacer(Modifier.height(8.dp))
        SegmentedRow(listOf("Font", "Layout", "Balloon"), tab, { tab = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        when (tab) {
            0 -> FontTab(s, state, session, onColors)
            1 -> LayoutTab(s, edit != null, session)
            else -> BalloonTab(s, edit != null, state, session, onColors)
        }
    }
}

/** The words themselves, with Done and the rest. */
@Composable
private fun Words(state: EditorUiState, session: DrawingSession, typing: Boolean = false) {
    val edit = state.textEdit ?: return
    val s = edit.spec
    var field by remember(edit.session) { mutableStateOf(TextFieldValue(s.text, TextRange(s.text.length))) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(edit.session, edit.focus) {
        val ask = System.identityHashCode(session) to edit.focus
        if (edit.focus > 0 && ask != answeredFocus) {
            answeredFocus = ask
            // The panel is still springing open on the first frames.
            kotlinx.coroutines.delay(120)
            runCatching { requester.requestFocus() }
            keyboard?.show()
        }
    }
    val family = remember(s.font, s.bold, s.italic) { FontFamily(TextFonts.typeface(s.font, s.bold, s.italic)) }
    OutlinedTextField(
        value = field,
        onValueChange = { v ->
            val changed = v.text != field.text
            field = v
            if (changed) session.updateText { it.copy(text = v.text) }
        },
        placeholder = { Text("Type here") },
        textStyle = TextStyle(fontFamily = family, fontSize = 19.sp, color = YumeColors.text),
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 150.dp).focusRequester(requester)
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Done") { keyboard?.hide(); session.commitText() }
        SmallButton(if (edit.isNew) "Cancel" else "Undo changes") { keyboard?.hide(); session.cancelText() }
        if (typing) SmallButton("Style…") { keyboard?.hide() }
        else if (!edit.isNew) SmallButton("Delete") { keyboard?.hide(); session.deleteText() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontTab(s: TextSpec, state: EditorUiState, session: DrawingSession, onColors: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imported by remember { mutableStateOf(TextFonts.imported()) }
    val arrived by com.yume.app.engine.FontDownloads.installed.collectAsState()
    LaunchedEffect(arrived) { imported = TextFonts.imported() }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var allFonts by rememberSaveable { mutableStateOf(false) }
    if (browsing) FontBrowser(
        words = s.text, current = s.font,
        onPick = { id -> session.updateText { it.copy(font = id) } },
        onClose = { browsing = false; imported = TextFonts.imported() }
    )
    var note by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val ids = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val name = context.contentResolver.query(
                            uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
                        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "Font"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                if (out.size() > TextFonts.MAX_FONT_BYTES) return@use null
                            }
                            out.toByteArray()
                        }
                        bytes?.let { TextFonts.import(it, name) }
                    }.getOrNull()
                }
            }
            imported = TextFonts.imported()
            note = when {
                ids.isEmpty() -> "That file is not a font Android can read (.ttf or .otf)."
                ids.size < uris.size -> "Added ${ids.size} of ${uris.size}; the rest are not .ttf or .otf fonts."
                else -> null
            }
            ids.lastOrNull()?.let { id -> session.updateText { it.copy(font = id) } }
        }
    }
    PanelSection("Font") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("More fonts…") { browsing = true }
            SmallButton("Import…") { note = null; picker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // A long list is folded: the newest few, and the one in use.
            val few = if (allFonts || imported.size <= 9) imported else {
                val newest = imported.sortedByDescending { it.added }.take(6).toSet()
                imported.filter { it in newest || it.id == s.font }
            }
            for (f in TextFonts.SYSTEM + few) {
                val family = remember(f.id) { FontFamily(TextFonts.typeface(f.id)) }
                ChoiceChip(f.label, s.font == f.id, family) { session.updateText { it.copy(font = f.id) } }
            }
            if (imported.size > 9) SmallButton(if (allFonts) "Show fewer" else "Show all ${imported.size}") { allFonts = !allFonts }
        }
        if (s.font.startsWith(TextFonts.FILE_PREFIX) && imported.any { it.id == s.font }) Row {
            SmallButton("Remove ${TextFonts.label(s.font)}") {
                val id = s.font
                session.updateText { it.copy(font = TextFonts.SYSTEM[0].id) }
                TextFonts.remove(id)
                imported = TextFonts.imported()
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim) }
    }
    PanelSection("Look") {
        SizeSlider(s.size, state) { v -> session.updateText { it.copy(size = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip("Bold", s.bold) { session.updateText { it.copy(bold = !it.bold) } }
            ChoiceChip("Italic", s.italic) { session.updateText { it.copy(italic = !it.italic) } }
            ChoiceChip("Capitals", s.caps) { session.updateText { it.copy(caps = !it.caps) } }
        }
        ColorRow("Colour", s.color, state, { v -> session.updateText { it.copy(color = v) } }) {
            session.setTextColorTarget(TextColorTarget.Text)
            session.chooseColor(s.color)
            onColors()
        }
        YumeSlider(
            value = s.outline,
            onChange = { v -> session.updateText { it.copy(outline = if (v < 0.004f) 0f else v) } },
            label = "Outline",
            valueLabel = if (s.outline < 0.004f) "None" else "${max(1, (s.outline * s.size).roundToInt())} px",
            min = 0f, max = 0.25f
        )
        if (s.outline >= 0.004f) {
            ColorRow("Outline colour", s.outlineColor, state, { v -> session.updateText { it.copy(outlineColor = v) } }) {
                session.setTextColorTarget(TextColorTarget.Outline)
                session.chooseColor(s.outlineColor)
                onColors()
            }
        }
    }
}

/** Sizes run from tiny to poster: the slider's steps grow with the size. */
@Composable
private fun SizeSlider(size: Float, state: EditorUiState, onChange: (Float) -> Unit) {
    val lo = 8f
    val hi = max(600f, max(state.width, state.height) * 0.6f)
    val span = ln(hi / lo)
    YumeSlider(
        value = (ln(size.coerceIn(lo, hi) / lo) / span),
        onChange = { t -> onChange((lo * (hi / lo).pow(t)).let { if (it < 40f) (it * 2f).roundToInt() / 2f else it.roundToInt().toFloat() }) },
        label = "Size",
        valueLabel = "${size.roundToInt()} px"
    )
}

@Composable
private fun LayoutTab(s: TextSpec, open: Boolean, session: DrawingSession) {
    PanelSection("Lines") {
        SegmentedRow(
            if (s.vertical) listOf("Top", "Middle", "Bottom") else listOf("Left", "Centre", "Right"),
            s.align, { a -> session.updateText { it.copy(align = a) } }, Modifier.fillMaxWidth()
        )
        YumeSlider(
            value = s.letterSpacing,
            onChange = { v -> session.updateText { it.copy(letterSpacing = if (abs(v) < 0.01f) 0f else v) } },
            label = "Letter spacing", valueLabel = "${(s.letterSpacing * 100).roundToInt()}%",
            min = -0.15f, max = 1f
        )
        YumeSlider(
            value = s.lineSpacing,
            onChange = { v -> session.updateText { it.copy(lineSpacing = v) } },
            label = if (s.vertical) "Column spacing" else "Line spacing", valueLabel = "${(s.lineSpacing * 100).roundToInt()}%",
            min = 0.6f, max = 2.5f
        )
        if (open) {
            if (s.wrap > 0f) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Lines break at ${s.wrap.roundToInt()} px",
                    style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim, modifier = Modifier.weight(1f)
                )
                SmallButton("Only where I press Enter") { session.updateText { it.copy(wrap = 0f) } }
            } else PanelTip(
                if (s.vertical) "Drag the handle at the bottom to make long columns break by themselves."
                else "Drag the handle at the side to make long lines break by themselves."
            )
        }
    }
    PanelSection("Direction") {
        ToggleRow(Glyph.Text, "Vertical (top to bottom, right to left)", s.vertical) { on ->
            session.updateText { it.copy(vertical = on, arc = 0f, wrap = 0f) }
        }
        if (!s.vertical) YumeSlider(
            value = s.arc,
            onChange = { v -> session.updateText { it.copy(arc = if (abs(v) < 0.02f) 0f else v) } },
            label = "Bend",
            valueLabel = if (s.arc == 0f) "Straight" else "${if (s.arc > 0f) "Up" else "Down"} ${(abs(s.arc) * 100).roundToInt()}%",
            min = -1f, max = 1f, resetTo = 0f
        )
        if (open) YumeSlider(
            value = s.angle,
            onChange = { v -> session.updateText { it.copy(angle = v.roundToInt().toFloat()) } },
            label = "Turn", valueLabel = "${s.angle.roundToInt()}°",
            min = -180f, max = 180f, resetTo = 0f
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BalloonTab(s: TextSpec, open: Boolean, state: EditorUiState, session: DrawingSession, onColors: () -> Unit) {
    val b = s.balloon
    fun upd(f: (BalloonSpec) -> BalloonSpec) = session.updateText { t -> t.copy(balloon = t.balloon?.let(f)) }
    PanelSection("Balloon") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip("None", b == null) { session.setBalloon(null) }
            for (shape in BalloonShape.entries) ChoiceChip(shape.label, b?.shape == shape) { session.setBalloon(shape) }
        }
    }
    if (b == null) {
        PanelTip("A balloon fits itself around the words and follows them as you type.")
        return
    }
    if (open) PanelSection("Tails") {
        if (b.tails.isEmpty()) Text("No tail.", style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
        b.tails.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    YumeSlider(
                        value = t.width,
                        onChange = { v -> upd { it.copy(tails = it.tails.mapIndexed { k, o -> if (k == i) o.copy(width = v) else o }) } },
                        label = if (b.tails.size == 1) "Width" else "Width, tail ${i + 1}",
                        valueLabel = "${(t.width * 100).roundToInt()}%",
                        min = 0.05f, max = 1f
                    )
                }
                Spacer(Modifier.width(6.dp))
                YumeIconButton(
                    Glyph.Trash, { upd { it.copy(tails = it.tails.filterIndexed { k, _ -> k != i }) } },
                    size = 34.dp, iconSize = 16.dp, label = "Remove this tail"
                )
            }
        }
        if (b.tails.size < BalloonSpec.MAX_TAILS) Row { SmallButton("Add a tail") { session.addBalloonTail() } }
        if (b.tails.isNotEmpty()) PanelTip("On the canvas, drag a tail's tip to point it, and the small dot halfway to bend it.")
    }
    PanelSection("Look") {
        ColorRow("Inside", b.fill or 0xFF000000.toInt(), state, { v -> upd { it.copy(fill = (v and 0xFFFFFF) or (it.fill and 0xFF000000.toInt())) } }) {
            session.setTextColorTarget(TextColorTarget.Fill)
            session.chooseColor(b.fill or 0xFF000000.toInt())
            onColors()
        }
        val solid = (b.fill ushr 24) / 255f
        YumeSlider(
            value = solid,
            onChange = { v -> upd { it.copy(fill = (it.fill and 0xFFFFFF) or ((v * 255f).roundToInt().coerceIn(0, 255) shl 24)) } },
            label = "Inside opacity", valueLabel = if (solid < 0.004f) "See-through" else "${(solid * 100).roundToInt()}%"
        )
        ColorRow("Line", b.line, state, { v -> upd { it.copy(line = v) } }) {
            session.setTextColorTarget(TextColorTarget.Line)
            session.chooseColor(b.line)
            onColors()
        }
        YumeSlider(
            value = b.lineWidth,
            onChange = { v -> upd { it.copy(lineWidth = if (v < 0.003f) 0f else v) } },
            label = "Line width", valueLabel = if (b.lineWidth < 0.003f) "None" else "%.1f px".format(b.lineWidth * s.size),
            min = 0f, max = 0.25f
        )
        YumeSlider(
            value = b.padX, onChange = { v -> upd { it.copy(padX = v) } },
            label = "Room at the sides", valueLabel = "${(b.padX * s.size).roundToInt()} px", min = 0f, max = 2.5f
        )
        YumeSlider(
            value = b.padY, onChange = { v -> upd { it.copy(padY = v) } },
            label = "Room above and below", valueLabel = "${(b.padY * s.size).roundToInt()} px", min = 0f, max = 2.5f
        )
    }
}

/** A colour of the text: quick swatches, and the colour panel for any other. */
@Composable
private fun ColorRow(label: String, color: Int, state: EditorUiState, onPick: (Int) -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim, modifier = Modifier.weight(1f))
        val quick = (listOf(color, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()) + state.recentColors).distinct().take(5)
        for (c in quick) ColorSwatch(c, c == color, { onPick(c) })
        SmallButton("More…", onClick = onMore)
    }
}

/** A choice that can be on or off, in a wrapping row. */
@Composable
internal fun ChoiceChip(label: String, on: Boolean, family: FontFamily? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (on) YumeColors.accentSoft else YumeColors.panelAlt)
            .border(1.dp, if (on) YumeColors.accent else YumeColors.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium.let { if (family != null) it.copy(fontFamily = family) else it },
            color = YumeColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 20.dp)
        )
    }
}

/** In the colour panel while a text is open: whose colour it is, and the way back. */
@Composable
internal fun TextColorNote(state: EditorUiState, onBack: () -> Unit) {
    if (state.textEdit == null) return
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            when (state.textColorTarget) {
                TextColorTarget.Text -> "Colouring the text"
                TextColorTarget.Outline -> "Colouring the text's outline"
                TextColorTarget.Fill -> "Colouring the inside of the balloon"
                TextColorTarget.Line -> "Colouring the balloon's line"
            },
            style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim, modifier = Modifier.weight(1f)
        )
        SmallButton("Back to text", onClick = onBack)
    }
}
