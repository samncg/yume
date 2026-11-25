package com.yume.app.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.LineWeight
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.ui.composed
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.delay

/**
 * Toolbar button. [label] names it: shown in a small tooltip on long press and
 * read by accessibility services, so an icon is never the only explanation.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YumeIconButton(
    glyph: Glyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 42.dp,
    iconSize: Dp = 21.dp,
    tint: Color = YumeColors.text,
    selectedTint: Color = YumeColors.accent,
    label: String? = null,
    selectedBg: Color = YumeColors.accentSoft
) {
    val bg = when {
        selected -> selectedBg
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> tint.copy(alpha = 0.28f)
        selected -> selectedTint
        else -> tint
    }
    var hint by remember { mutableStateOf(false) }
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressBounce(source)
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .semantics { if (label != null) contentDescription = label }
            .combinedClickable(
                interactionSource = source,
                indication = androidx.compose.foundation.LocalIndication.current,
                enabled = enabled,
                onClick = onClick,
                onLongClick = if (label != null) ({ hint = true }) else null
            ),
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(glyph, fg, size = iconSize)
        if (hint && label != null) {
            Tooltip(label, offsetY = size)
            LaunchedEffect(Unit) {
                delay(1400)
                hint = false
            }
        }
    }
}

/** A small label under its anchor, used by long-press hints. */
@Composable
fun Tooltip(text: String, offsetY: Dp) {
    val dy = with(androidx.compose.ui.platform.LocalDensity.current) { (offsetY + 6.dp).roundToPx() }
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, dy)
    ) {
        Text(
            text = text,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = YumeColors.text,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(YumeColors.panelAlt)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // A panel springs open from its button (the editor animates it); any
    // other card (a dialog) pops in on the same spring. Cards opened from
    // inside this one pop in again.
    val opened = LocalPanelOpened.current
    val pop = remember { androidx.compose.animation.core.Animatable(if (opened) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!opened) pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 420f))
    }
    // Heavy glass: the painting shows through, frosted and veiled enough
    // that text and controls on top stay readable.
    val base = modifier
        .graphicsLayer {
            val s = 0.88f + 0.12f * pop.value
            scaleX = s
            scaleY = s
            alpha = (pop.value * 2f).coerceIn(0f, 1f)
        }
        .glass(corner = 24f, weight = GlassWeight.Heavy)
        .clip(RoundedCornerShape(24.dp))
    androidx.compose.runtime.CompositionLocalProvider(LocalPanelOpened provides false) {
        if (scrollable) {
            GutteredColumn(base.padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 4.dp), content = content)
        } else {
            Column(modifier = base.padding(16.dp), content = content)
        }
    }
}

/** True around a panel the editor opens with its own animation (no pop-in). */
val LocalPanelOpened = androidx.compose.runtime.compositionLocalOf { false }

/**
 * Squashes a little while pressed and springs back (slightly past, then
 * settling) when let go: every tap answers at once.
 */
fun Modifier.pressBounce(source: androidx.compose.foundation.interaction.InteractionSource, pressedScale: Float = 0.93f): Modifier =
    composed {
        val pressed by source.collectIsPressedAsState()
        val s by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (pressed) pressedScale else 1f,
            animationSpec = if (pressed) androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 1400f)
                else androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 520f),
            label = "press"
        )
        graphicsLayer { scaleX = s; scaleY = s }
    }

/** A panel's explanation: a small info icon and the text, quiet. */
@Composable
fun PanelTip(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 2.dp)) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Rounded.Info, null,
            tint = YumeColors.textDim.copy(alpha = 0.8f),
            modifier = Modifier.size(16.dp).padding(top = 1.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = YumeColors.textDim)
    }
}

/**
 * A group of a panel's controls on its own card, under an icon and a
 * title: panels read as a few clear sections instead of one long list.
 */
@Composable
fun PanelSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(YumeColors.ink.copy(alpha = 0.055f))
            .border(1.dp, YumeColors.ink.copy(alpha = 0.06f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(YumeColors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(icon, null, tint = YumeColors.accent, modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = title,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = YumeColors.text,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/**
 * A scrolling column with a scrollbar strip on its right (see
 * [ScrollGutter]): a drag there scrolls and never touches a control.
 */
@Composable
fun GutteredColumn(
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.ScrollState = rememberScrollState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier) {
        Column(
            Modifier.padding(end = 26.dp).verticalScroll(state),
            verticalArrangement = verticalArrangement,
            content = content
        )
        ScrollGutter(
            state,
            Modifier.matchParentSize().wrapContentWidth(Alignment.End).width(22.dp)
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
        color = YumeColors.text.copy(alpha = 0.72f),
        modifier = modifier.padding(top = 2.dp)
    )
}

@Composable
fun PanelHeader(title: String, onClose: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            color = YumeColors.text
        )
        Spacer(Modifier.weight(1f))
        if (onClose != null) {
            YumeIconButton(Glyph.Close, onClick = onClose, size = 30.dp, iconSize = 15.dp)
        }
    }
    Spacer(Modifier.height(10.dp))
}

/**
 * A labelled slider: an icon (chosen from the label when none is given),
 * the name, a value pill and an optional Reset; a thick track with a knob
 * that swells while dragged. [steps] snaps it to that many equal steps
 * (drawn as ticks); [commitOnRelease] shows the value while dragging and
 * only calls [onChange] when the finger lifts (for settings that resize the
 * very slider being dragged). [valueText] labels a value as it moves.
 */
@Composable
fun YumeSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    valueLabel: String? = null,
    min: Float = 0f,
    max: Float = 1f,
    accent: Color = YumeColors.accent,
    /** Called once when the gesture ends, to commit a single undo step. */
    onChangeFinished: (() -> Unit)? = null,
    /**
     * A colour track instead of the plain one: the colours along it, left to
     * right (colour sliders show what each value gives).
     */
    trackColors: List<Color>? = null,
    /** The knob's centre on a colour track: the colour at the current value. */
    knobColor: Color? = null,
    /** When set, a "Reset" button shows while the value is elsewhere and puts it back. */
    resetTo: Float? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = sliderIcon(label),
    steps: Int = 0,
    commitOnRelease: Boolean = false,
    valueText: ((Float) -> String)? = null
) {
    val finished = rememberUpdatedState(onChangeFinished)
    // The gesture handler outlives recompositions: it must call the latest
    // onChange, not the one from when it started (that one can write to
    // state the caller has since replaced, and the slider seems stuck).
    val change = rememberUpdatedState(onChange)
    var draft by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val shown = draft ?: value
    val knobScale by androidx.compose.animation.core.animateFloatAsState(
        if (dragging) 1.28f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 650f),
        label = "knob"
    )
    fun snap(v: Float): Float {
        if (steps <= 0 || max <= min) return v
        val f = ((v - min) / (max - min)).coerceIn(0f, 1f)
        return min + (f * steps).roundToInt() / steps.toFloat() * (max - min)
    }
    Column(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        if (label != null || valueLabel != null || valueText != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    androidx.compose.material3.Icon(icon, null, tint = accent.copy(alpha = 0.9f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = label.orEmpty(),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = YumeColors.text,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (resetTo != null && kotlin.math.abs(shown - resetTo) > (max - min) * 0.001f) {
                    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Text(
                        text = "Reset",
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                        color = accent,
                        modifier = Modifier
                            .pressBounce(source)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current) {
                                change.value(resetTo)
                                finished.value?.invoke()
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                val text = valueText?.invoke(shown) ?: valueLabel
                if (!text.isNullOrEmpty()) {
                    Text(
                        text = text,
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                        color = if (dragging) YumeColors.accent else YumeColors.text,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .background(if (dragging) YumeColors.accentSoft else YumeColors.ink.copy(alpha = 0.08f))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
        }
        val knobRadius = 10.dp
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(min, max, steps, commitOnRelease) {
                    val slop = viewConfiguration.touchSlop
                    val pad = knobRadius.toPx() * 1.3f
                    fun update(px: Float) {
                        val track = (size.width - pad * 2f).coerceAtLeast(1f)
                        val frac = ((px - pad) / track).coerceIn(0f, 1f)
                        val v = snap(min + frac * (max - min))
                        if (commitOnRelease) draft = v else change.value(v)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startY = down.position.y
                        var horizontal = false
                        var vertical = false
                        var edited = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) {
                                    // A plain tap sets the value; a completed
                                    // horizontal drag already did.
                                    if (!vertical) {
                                        update(c.position.x)
                                        edited = true
                                    }
                                    break
                                }
                                if (!horizontal && !vertical) {
                                    val dx = kotlin.math.abs(c.position.x - startX)
                                    val dy = kotlin.math.abs(c.position.y - startY)
                                    if (dx > slop || dy > slop) {
                                        if (dx >= dy) {
                                            horizontal = true
                                            dragging = true
                                        } else vertical = true
                                    }
                                }
                                if (horizontal) {
                                    update(c.position.x)
                                    edited = true
                                    c.consume()
                                } else if (vertical) {
                                    // Leave the gesture to the scroll container.
                                    break
                                }
                            }
                        } finally {
                            dragging = false
                            val d = draft
                            if (commitOnRelease && d != null) {
                                draft = null
                                change.value(d)
                            }
                        }
                        if (edited) finished.value?.invoke()
                    }
                }
        ) {
            val cy = size.height / 2f
            val r = knobRadius.toPx()
            val pad = r * 1.3f
            val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
            val frac = ((shown - min) / (max - min)).coerceIn(0f, 1f)
            val knobX = pad + trackW * frac
            val colours = trackColors
            if (colours != null && colours.size >= 2) {
                val trackH = 14.dp.toPx()
                drawRoundRect(
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(colours, startX = pad, endX = pad + trackW),
                    topLeft = Offset(pad, cy - trackH / 2f),
                    size = Size(trackW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
                val kr = r * 1.1f * knobScale
                drawCircle(Color(0x55000000), kr * 1.1f, Offset(knobX, cy + 2f))
                drawCircle(Color.White, kr, Offset(knobX, cy))
                drawCircle(knobColor ?: accent, kr * 0.68f, Offset(knobX, cy))
                return@Canvas
            }
            val trackH = 8.dp.toPx()
            drawRoundRect(
                color = YumeColors.track,
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )
            // A range either side of zero (hue, grow / shrink) fills from the
            // middle, so "no change" reads as an empty track.
            val zeroFrac = if (min < 0f && max > 0f) -min / (max - min) else 0f
            val fillA = pad + trackW * minOf(zeroFrac, frac)
            val fillB = pad + trackW * maxOf(zeroFrac, frac)
            drawRoundRect(
                color = accent,
                topLeft = Offset(fillA, cy - trackH / 2f),
                size = Size(fillB - fillA, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )
            if (zeroFrac > 0f) {
                val zx = pad + trackW * zeroFrac
                drawLine(YumeColors.textDim.copy(alpha = 0.7f), Offset(zx, cy - trackH), Offset(zx, cy + trackH), 2.dp.toPx())
            }
            // Snap points.
            if (steps in 1..40) {
                for (i in 0..steps) {
                    val x = pad + trackW * i / steps
                    val on = x in fillA..fillB
                    drawCircle(if (on) Color(0xAA1A1206) else YumeColors.textDim.copy(alpha = 0.55f), 2.dp.toPx(), Offset(x, cy))
                }
            }
            val kr = r * knobScale
            drawCircle(Color(0x40000000), kr * 1.12f, Offset(knobX, cy + 2f))
            drawCircle(Color.White, kr, Offset(knobX, cy))
            drawCircle(accent, kr * 0.42f, Offset(knobX, cy))
        }
    }
}

/**
 * An icon for a slider from the words in its label, so every slider shows
 * what it changes at a glance (null when nothing fits).
 */
fun sliderIcon(label: String?): androidx.compose.ui.graphics.vector.ImageVector? {
    val l = label?.lowercase() ?: return null
    val I = androidx.compose.material.icons.Icons.Rounded
    fun has(vararg w: String) = w.any { l.contains(it) }
    return when {
        has("interface") -> I.FormatSize
        has("hue") -> I.Palette
        has("saturat", "vibran", "colourful", "colorful") -> I.InvertColors
        has("bright", "exposure", "lightness", "light") -> I.LightMode
        has("contrast", "shadow") -> I.Contrast
        has("highlight", "glow", "bloom") -> I.WbSunny
        has("temperature", "warm") -> I.Thermostat
        has("tint", "colour", "color") -> I.Colorize
        has("opacity", "alpha", "transparen") -> I.Opacity
        has("flow", "wet", "ink") -> I.WaterDrop
        has("blur", "soft", "feather", "smooth", "bleed") -> I.BlurOn
        has("spacing", "gap", "distance", "length") -> I.Straighten
        has("angle", "rotat", "twist", "turn", "direction") -> I.RotateRight
        has("jitter", "scatter", "noise", "grain", "texture", "density", "dots") -> I.Grain
        has("threshold", "tolerance", "cut-off", "cutoff", "levels", "posteri") -> I.Tune
        has("grow", "shrink", "expand", "spread", "zoom", "scale") -> I.ZoomOutMap
        has("speed", "pressure", "filtering", "stabil", "assist") -> I.Speed
        has("specks", "clean") -> I.AutoFixHigh
        has("variation", "random", "seed") -> I.Shuffle
        has("clear", "centre", "center", "focus") -> I.CenterFocusStrong
        has("hard", "edge") -> I.Adjust
        has("sides", "points", "count", "segments", "lines", "rays", "columns", "rows") -> I.Category
        has("strength", "amount", "intensity", "effect", "mix", "detail", "sharp") -> I.Tune
        has("size", "radius", "width", "thickness", "weight", "border", "frame") -> I.LineWeight
        else -> I.Tune
    }
}

/**
 * The canvas-edge slider (brush size, opacity), in the manner of Procreate's
 * sidebar: a dark rounded track with a small light handle, no fill.
 *
 * - Dragging is relative: grabbing anywhere moves the handle from where it
 *   is, so touching the track never makes the value jump. A tap (no drag)
 *   jumps to the tapped spot.
 * - Precision: the further the finger moves sideways away from the track
 *   while dragging, the slower the value follows (1 / (1 + distance / 70 dp)).
 * - While dragging, a bubble beside the rail (on the side facing the canvas)
 *   shows the name and value.
 *
 * [fraction] is 0..1 (bottom..top); [toValue] turns it into the label.
 */
@Composable
fun RailSlider(
    fraction: Float,
    onFraction: (Float) -> Unit,
    label: String,
    valueText: String,
    modifier: Modifier = Modifier,
    bubbleOnRight: Boolean = true,
    onDragEnd: () -> Unit = {},
    /** Shown in the value bubble while dragging (an example stroke). */
    sample: (@Composable () -> Unit)? = null
) {
    val current = androidx.compose.runtime.rememberUpdatedState(fraction)
    val change = androidx.compose.runtime.rememberUpdatedState(onFraction)
    val end = androidx.compose.runtime.rememberUpdatedState(onDragEnd)
    var dragging by remember { mutableStateOf(false) }
    val thumbH = 15.dp
    Box(modifier.width(32.dp)) {
        Canvas(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    val pad = thumbH.toPx() / 2f + 2.dp.toPx()
                    val precisionPx = 70.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val track = (size.height - pad * 2f).coerceAtLeast(1f)
                        var f = current.value
                        var moved = false
                        var lastY = down.position.y
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) {
                                if (!moved) {
                                    // A tap: jump there.
                                    change.value(((size.height - pad - down.position.y) / track).coerceIn(0f, 1f))
                                }
                                break
                            }
                            if (!moved && kotlin.math.abs(c.position.y - down.position.y) > slop / 2f) {
                                moved = true
                                dragging = true
                                lastY = c.position.y
                            }
                            if (moved) {
                                val dx = kotlin.math.abs(c.position.x - size.width / 2f) - size.width / 2f
                                val gain = 1f / (1f + dx.coerceAtLeast(0f) / precisionPx)
                                f = (f - (c.position.y - lastY) / track * gain).coerceIn(0f, 1f)
                                lastY = c.position.y
                                change.value(f)
                            }
                            c.consume()
                        }
                        dragging = false
                        end.value()
                    }
                }
        ) {
            val w = size.width
            val pad = thumbH.toPx() / 2f + 2.dp.toPx()
            val r = 9.dp.toPx()
            drawRoundRect(
                color = Color(0x40000000),
                size = size,
                cornerRadius = CornerRadius(r, r)
            )
            drawRoundRect(
                color = YumeColors.ink.copy(alpha = 0x1F / 255f),
                size = size,
                cornerRadius = CornerRadius(r, r),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
            )
            val track = (size.height - pad * 2f).coerceAtLeast(1f)
            val cy = size.height - pad - fraction.coerceIn(0f, 1f) * track
            val tw = w - 7.dp.toPx()
            val th = thumbH.toPx()
            drawRoundRect(
                color = Color(0x55000000),
                topLeft = Offset((w - tw) / 2f, cy - th / 2f + 1.dp.toPx()),
                size = Size(tw, th),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
            )
            drawRoundRect(
                color = if (dragging) Color.White else Color(0xFFD9D9DE),
                topLeft = Offset((w - tw) / 2f, cy - th / 2f),
                size = Size(tw, th),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
            )
        }
        if (dragging) {
            // The value, beside the rail on the canvas side.
            androidx.compose.ui.window.Popup(
                alignment = if (bubbleOnRight) Alignment.CenterStart else Alignment.CenterEnd,
                offset = with(androidx.compose.ui.platform.LocalDensity.current) {
                    IntOffset(if (bubbleOnRight) 52.dp.roundToPx() else (-52).dp.roundToPx(), 0)
                }
            ) {
                Column(
                    Modifier
                        .glass(corner = 16f, weight = GlassWeight.Heavy)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = YumeColors.textDim)
                    Text(valueText, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = YumeColors.text)
                    if (sample != null) {
                        Spacer(Modifier.height(6.dp))
                        sample()
                    }
                }
            }
        }
    }
}

/** Tall slider used for brush size and opacity on the canvas edge. */
@Composable
fun YumeVerticalSlider(
    value: Float,
    onChange: (Float) -> Unit,
    label: String,
    valueLabel: String,
    modifier: Modifier = Modifier,
    min: Float = 0f,
    max: Float = 1f,
    accent: Color = YumeColors.accent
) {
    val change = rememberUpdatedState(onChange)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = valueLabel,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = YumeColors.text
        )
        Spacer(Modifier.height(4.dp))
        val knobRadius = 8.dp
        Canvas(
            Modifier
                .width(30.dp)
                .weight(1f)
                .pointerInput(min, max) {
                    val pad = knobRadius.toPx()
                    fun update(py: Float) {
                        val track = (size.height - pad * 2f).coerceAtLeast(1f)
                        val frac = 1f - ((py - pad) / track).coerceIn(0f, 1f)
                        change.value(min + frac * (max - min))
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        update(down.position.y)
                        down.consume()
                        drag(down.id) { change ->
                            update(change.position.y)
                            change.consume()
                        }
                    }
                }
        ) {
            val cx = size.width / 2f
            val pad = knobRadius.toPx()
            val trackH = (size.height - pad * 2f).coerceAtLeast(1f)
            val trackW = 6.dp.toPx()
            val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)

            drawRoundRect(
                color = YumeColors.track,
                topLeft = Offset(cx - trackW / 2f, pad),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
            )
            val fillH = trackH * frac
            drawRoundRect(
                color = accent,
                topLeft = Offset(cx - trackW / 2f, pad + trackH - fillH),
                size = Size(trackW, fillH),
                cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
            )
            val knobY = pad + trackH - fillH
            drawCircle(Color(0x33000000), pad * 1.15f, Offset(cx + 1.5f, knobY))
            drawCircle(Color.White, pad, Offset(cx, knobY))
            drawCircle(accent, pad * 0.45f, Offset(cx, knobY))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            color = YumeColors.textDim
        )
    }
}

@Composable
fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(YumeColors.panelAlt)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val bg by androidx.compose.animation.animateColorAsState(
                if (selected) YumeColors.accentSoft else Color.Transparent, androidx.compose.animation.core.tween(160), label = "seg"
            )
            val fg by androidx.compose.animation.animateColorAsState(
                if (selected) YumeColors.accent else YumeColors.textDim, androidx.compose.animation.core.tween(160), label = "segText"
            )
            Box(
                Modifier
                    .weight(1f)
                    .pressBounce(source, 0.9f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current) { onSelect(index) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = fg
                )
            }
        }
    }
}

@Composable
fun ColorSwatch(
    color: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp
) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier
            .pressBounce(source, 0.85f)
            .size(size)
            .clip(CircleShape)
            .background(Color(color))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) YumeColors.accent else YumeColors.ink.copy(alpha = 0x33 / 255f),
                shape = CircleShape
            )
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
    )
}

@Composable
fun MenuRow(
    glyph: Glyph,
    label: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> YumeColors.textDim.copy(alpha = 0.5f)
        danger -> YumeColors.danger
        else -> YumeColors.text
    }
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .pressBounce(source, 0.97f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(glyph, tint, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = tint
        )
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Text(
                text = trailing,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = YumeColors.textDim
            )
        }
    }
}

@Composable
fun ToggleRow(
    glyph: Glyph,
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressBounce(source, 0.97f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current) { onChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(glyph, YumeColors.text, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = YumeColors.text,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        // The knob slides across on a spring, the track fades to the accent.
        val knob by androidx.compose.animation.core.animateDpAsState(
            if (checked) 21.dp else 3.dp,
            androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 600f), label = "toggle"
        )
        val track by androidx.compose.animation.animateColorAsState(
            if (checked) YumeColors.accent else YumeColors.track, androidx.compose.animation.core.tween(180), label = "toggleTrack"
        )
        Box(
            Modifier
                .size(width = 42.dp, height = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(track)
        ) {
            Box(
                Modifier
                    .padding(start = knob, top = 3.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (checked) Color(0xFF1A1206) else YumeColors.textDim)
            )
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .height(1.dp)
            .background(YumeColors.hairline)
    )
}

@Composable
fun ValueBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(YumeColors.panelAlt)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = YumeColors.text
        )
    }
}

fun formatPercent(value: Float): String = "${(value * 100f).roundToInt()}%"

/**
 * Swallows pointer input so floating chrome never lets a stroke fall through to
 * the canvas underneath. Children of the same subtree still receive events
 * first, so buttons keep working.
 */
fun Modifier.blockCanvasTouches(): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        while (true) {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}

/**
 * Claims pointer input for a floating panel so the canvas SurfaceView behind it
 * never receives the gesture, but deliberately consumes nothing: scroll
 * containers, sliders and buttons inside the panel keep working normally.
 *
 * [blockCanvasTouches] cannot be used on scrollable panels — consuming every
 * change cancels the scroll container's own drag detection.
 */
fun Modifier.claimCanvasTouches(): Modifier = this.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            // Consume in the Final pass: descendants (scroll containers,
            // sliders, buttons) have already handled the event in Main, but
            // the change is still marked handled, so the canvas interop view
            // behind the panel never receives it and cannot start a stroke.
            // Listening is enough: a pointer handler covering the panel makes
            // it the hit target, so the canvas below is never hit. Consuming
            // here (an ancestor's Final pass runs before its descendants')
            // made every scroll container inside cancel its own drag: it
            // checks the Final pass for a parent that took the gesture.
            awaitPointerEvent(PointerEventPass.Final)
        }
    }
}

/** Claims touches inside a panel so they never reach the canvas. */
fun Modifier.claimCanvasTouchesInside(): Modifier = claimCanvasTouches()

// ------------------------------------------------------------- list helpers

/**
 * A progressive blur at the top and bottom edges of a scrolling list: rows
 * passing out of view grow steadily softer and fade away instead of being
 * cut off. An edge blurs only while there is more content past it. Android
 * 13+ (GPU: three blur strengths, each kept by an AGSL mask only in its own
 * band of the edge, cross-faded with its neighbours); older versions are
 * left sharp.
 */
fun Modifier.edgeBlur(state: androidx.compose.foundation.ScrollState, edge: androidx.compose.ui.unit.Dp = 36.dp): Modifier {
    if (android.os.Build.VERSION.SDK_INT < 33) return this
    return this.graphicsLayer {
        val e = edge.toPx()
        val top = if (state.value > 0) e else 0f
        val bottom = if (state.value < state.maxValue) e else 0f
        renderEffect = if (top == 0f && bottom == 0f) null else EdgeBlur.effect(top, bottom, size.height, density)
    }
}

private object EdgeBlur {
    // d: how deep p lies in an edge band, 0 inside the list, 1 at its edge.
    // Level 0 is the sharp layer, 1..3 ever stronger blurs; each keeps only
    // its share of the band, the shares summing to one, and everything
    // fades out over the outermost part.
    private const val BAND = """
        uniform shader content;
        uniform float top;
        uniform float bottom;
        uniform float h;
        uniform float level;
        half4 main(float2 p) {
            float d = 0.0;
            if (top > 0.0) d = max(d, 1.0 - p.y / top);
            if (bottom > 0.0) d = max(d, (p.y - (h - bottom)) / bottom);
            d = clamp(d, 0.0, 1.0);
            float s1 = smoothstep(0.0, 0.3, d);
            float s2 = smoothstep(0.3, 0.6, d);
            float s3 = smoothstep(0.6, 0.9, d);
            float w;
            if (level < 0.5) w = 1.0 - s1;
            else if (level < 1.5) w = s1 - s2;
            else if (level < 2.5) w = s2 - s3;
            else w = s3;
            if (w <= 0.0) return half4(0.0);
            float fade = 1.0 - smoothstep(0.55, 1.0, d);
            return content.eval(p) * (w * fade);
        }
    """
    private val cache = HashMap<List<Float>, androidx.compose.ui.graphics.RenderEffect>()

    @androidx.annotation.RequiresApi(33)
    fun effect(top: Float, bottom: Float, h: Float, density: Float): androidx.compose.ui.graphics.RenderEffect {
        val key = listOf(top, bottom, h, density)
        cache[key]?.let { return it }
        if (cache.size > 16) cache.clear()
        fun band(level: Int) = android.graphics.RenderEffect.createRuntimeShaderEffect(
            android.graphics.RuntimeShader(BAND).apply {
                setFloatUniform("top", top)
                setFloatUniform("bottom", bottom)
                setFloatUniform("h", h)
                setFloatUniform("level", level.toFloat())
            }, "content"
        )
        // Outside the list counts as empty (DECAL), so nothing smears in.
        fun blurred(level: Int, dp: Float): android.graphics.RenderEffect {
            val r = dp * density
            return android.graphics.RenderEffect.createChainEffect(band(level), android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL))
        }
        val plus = android.graphics.BlendMode.PLUS
        val out = android.graphics.RenderEffect.createBlendModeEffect(
            android.graphics.RenderEffect.createBlendModeEffect(band(0), blurred(1, 1.5f), plus),
            android.graphics.RenderEffect.createBlendModeEffect(blurred(2, 3.5f), blurred(3, 7f), plus),
            plus
        ).asComposeRenderEffect()
        cache[key] = out
        return out
    }
}

/**
 * A blank strip beside a scrolling column with its scrollbar, which works
 * as a slider: the thumb follows the finger, and touching the track jumps
 * there. Nothing in the strip can move a setting by accident.
 */
@Composable
fun ScrollGutter(state: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var viewport by remember { mutableStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    // Track geometry in px: top inset, track length, thumb length.
    fun geometry(height: Float): Triple<Float, Float, Float> {
        val inset = with(density) { 6.dp.toPx() }
        val track = height - inset * 2f
        val content = (viewport + state.maxValue).coerceAtLeast(1)
        val thumb = (track * viewport / content).coerceIn(with(density) { 36.dp.toPx() }, track)
        return Triple(inset, track, thumb)
    }
    Canvas(
        modifier
            .onSizeChanged { viewport = it.height }
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    if (state.maxValue <= 0) return@awaitEachGesture
                    val (inset, track, thumb) = geometry(size.height.toFloat())
                    val room = (track - thumb).coerceAtLeast(1f)
                    fun valueAtThumbTop(top: Float) = ((top - inset) / room * state.maxValue).coerceIn(0f, state.maxValue.toFloat())
                    val thumbTop = inset + room * state.value / state.maxValue
                    // Grab the thumb where it was touched; off the thumb, it
                    // jumps so its middle sits under the finger.
                    val grab = if (down.position.y in thumbTop..(thumbTop + thumb)) down.position.y - thumbTop
                    else thumb / 2f
                    dragging = true
                    var target = valueAtThumbTop(down.position.y - grab)
                    scope.launch { state.scrollTo(target.roundToInt()) }
                    drag(down.id) { change ->
                        change.consume()
                        target = valueAtThumbTop(change.position.y - grab)
                        scope.launch { state.scrollTo(target.roundToInt()) }
                    }
                    dragging = false
                }
            }
    ) {
        if (state.maxValue <= 0 || viewport <= 0) return@Canvas
        val (inset, track, thumbH) = geometry(size.height)
        val y = inset + (track - thumbH) * state.value / state.maxValue
        val w = (if (dragging) 8.dp else 5.dp).toPx()
        val x = size.width / 2f - w / 2f
        drawRoundRect(YumeColors.ink.copy(alpha = 0x1A / 255f), Offset(x, inset), Size(w, track), CornerRadius(w / 2f, w / 2f))
        drawRoundRect(
            if (dragging || state.isScrollInProgress) YumeColors.ink.copy(alpha = 0xCC / 255f) else YumeColors.ink.copy(alpha = 0x73 / 255f),
            Offset(x, y), Size(w, thumbH), CornerRadius(w / 2f, w / 2f)
        )
    }
}

/**
 * A column whose rows can be dragged into a new order, like the layers list:
 * long-press a row (or drag its handle at once, through [row]'s handle
 * modifier) and move it; the others make room as it passes them.
 */
@Composable
fun <T> ReorderColumn(
    items: List<T>,
    key: (T) -> Any,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (item: T, handle: Modifier) -> Unit
) {
    val current = androidx.compose.runtime.rememberUpdatedState(items)
    val move = androidx.compose.runtime.rememberUpdatedState(onMove)
    var dragging by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableStateOf(0f) }
    var rowH by remember { mutableStateOf(1f) }
    Column(modifier) {
        items.forEach { item ->
            val k = key(item)
            androidx.compose.runtime.key(k) {
                fun start() { dragging = k; offset = 0f }
                fun by(dy: Float) {
                    offset += dy
                    val list = current.value
                    var i = list.indexOfFirst { key(it) == k }
                    while (offset > rowH / 2f && i in 0 until list.size - 1) {
                        move.value(i, i + 1)
                        offset -= rowH
                        i++
                    }
                    while (offset < -rowH / 2f && i > 0) {
                        move.value(i, i - 1)
                        offset += rowH
                        i--
                    }
                }
                fun end() { dragging = null; offset = 0f }
                val lifted = dragging == k
                val handle = Modifier.pointerInput(k) {
                    detectDragGestures(
                        onDragStart = { start() },
                        onDrag = { c, d -> c.consume(); by(d.y) },
                        onDragEnd = { end() },
                        onDragCancel = { end() }
                    )
                }
                Box(
                    Modifier
                        .onSizeChanged { if (it.height > 0) rowH = it.height.toFloat() }
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) offset else 0f
                            scaleX = if (lifted) 1.02f else 1f
                            scaleY = if (lifted) 1.02f else 1f
                            shadowElevation = if (lifted) 12f else 0f
                        }
                        .pointerInput(k) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { start() },
                                onDrag = { c, d -> c.consume(); by(d.y) },
                                onDragEnd = { end() },
                                onDragCancel = { end() }
                            )
                        }
                ) { row(item, handle) }
            }
        }
    }
}

/**
 * True on a phone-sized window: narrower than 600 dp in the interface's own
 * scale. Layouts stack, panels go full width and dialogs fit the screen.
 */
@Composable
fun isCompact(): Boolean = compactWidthDp() < 600f

/** The window width in the interface's own dp (Interface size included). */
@Composable
fun compactWidthDp(): Float {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    return w / (com.yume.app.data.AppSettings.uiScale * UI_SCALE_BASE)
}
