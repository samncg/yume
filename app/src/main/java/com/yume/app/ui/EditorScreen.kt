package com.yume.app.ui

import androidx.compose.foundation.gestures.awaitFirstDown

import androidx.compose.foundation.gestures.awaitEachGesture

import androidx.compose.ui.layout.positionInRoot

import androidx.compose.ui.layout.layout

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.animation.togetherWith
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yume.app.engine.CanvasView
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.EditorUiState
import com.yume.app.engine.Tool
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import kotlin.math.sin

private const val TOP_BAR_HEIGHT = 54

/** Panels that belong to a tool: they open on a second tap of that tool. */
private val TOOL_PANELS = setOf(
    PanelId.Brush, PanelId.Fill, PanelId.Gradient, PanelId.Selection, PanelId.Shape, PanelId.Liquify,
    PanelId.Clone, PanelId.Text
)

@Composable
fun EditorScreen(
    controller: EditorController,
    onExit: () -> Unit,
    onOpenProject: (String) -> Unit = {},
    /** False while the opening fade runs: the canvas surface would ignore its alpha. */
    showCanvas: Boolean = true
) {
    val sessionState by controller.session.collectAsStateWithLifecycle()
    val session = sessionState
    val message by controller.message.collectAsStateWithLifecycle()

    if (session == null || !showCanvas) {
        // The project curtain covers this; keep it plain.
        Box(Modifier.fillMaxSize().background(YumeColors.bg))
        return
    }

    val state by session.uiState.collectAsStateWithLifecycle()
    var panel by remember { mutableStateOf<PanelId?>(null) }
    /** Toolbar tools that do not fit its width: they wait under More. */
    var overflowTools by remember { mutableStateOf<List<Tool>>(emptyList()) }
    var renaming by remember { mutableStateOf(false) }
    // Window x of the button that opened the current panel: panels grow out of
    // their own button and return to it.
    var panelAnchorX by remember { mutableStateOf<Float?>(null) }
    var rootWidth by remember { mutableStateOf(1f) }
    var rootHeight by remember { mutableStateOf(1f) }
    // Vertical geometry for the collapse point: the toolbar's centre line,
    // relative to the panel area below it.
    var barCenterY by remember { mutableStateOf(0f) }
    var barBottom by remember { mutableStateOf(0f) }
    var areaTop by remember { mutableStateOf(0f) }
    var areaHeight by remember { mutableStateOf(1f) }
    // Each panel remembers the button it came from, so it closes back into that
    // button even when another button was tapped since.
    val panelAnchors = remember { androidx.compose.runtime.snapshots.SnapshotStateMap<PanelId, Float>() }
    fun showPanel(id: PanelId?) {
        if (id != null && id != panel) panelAnchors[id] = panelAnchorX ?: rootWidth
        panel = id
    }
    // Guide handles are draggable only while the Guides panel is open.
    LaunchedEffect(panel == PanelId.Guides) { session.setGuideEditing(panel == PanelId.Guides) }
    // Opening the 3D panel starts work on the scene: one-finger touches are
    // the scene's, also with the panel closed, until Done or another tool.
    var scene3DOn by remember { mutableStateOf(false) }
    LaunchedEffect(panel == PanelId.Scene3D) { if (panel == PanelId.Scene3D) scene3DOn = true }
    LaunchedEffect(scene3DOn) { session.setSceneEditing(scene3DOn) }
    // Squeeze menu position (window px), or null when closed.
    var penMenuAt by remember { mutableStateOf<Offset?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) controller.importImage(uri) }
    val referenceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) controller.setReference(uri) }
    val reference by controller.reference.collectAsStateWithLifecycle()
    // The animation's sound: picked, copied into the document, played with the timeline.
    val soundScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val soundLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) soundScope.launch {
            if (!controller.importAudio(uri)) {
                android.widget.Toast.makeText(context, "That file could not be read as sound.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val sound = remember(state.audioFile) { state.audioFile?.let { TimelineSound(controller.audioFile(it)) } }
    androidx.compose.runtime.DisposableEffect(sound) { onDispose { sound?.release() } }
    var exportOpen by remember { mutableStateOf(false) }
    // The animation timeline along the bottom (opened from Actions).
    var timelineOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Window px from the timeline's top edge to the bottom (the rail keeps clear of it).
    var timelineTop by remember { mutableStateOf(0f) }
    // An animated document opens with its timeline showing.
    var timelineAuto by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.tracks.isNotEmpty()) {
        if (state.tracks.isNotEmpty() && !timelineAuto) {
            timelineAuto = true
            timelineOpen = true
        }
    }
    val shareContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(controller) {
        controller.shareRequests.collect { (uri, mime) ->
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mime
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { shareContext.startActivity(android.content.Intent.createChooser(send, "Share")) }
        }
    }

    // Periodic autosave keeps work safe without ever blocking the render thread.
    LaunchedEffect(session) {
        while (true) {
            delay(25_000)
            controller.autosave()
        }
    }

    // Debounced autosave: every edit lands on disk shortly after it happens.
    LaunchedEffect(state.documentVersion) {
        if (state.documentVersion == 0) return@LaunchedEffect
        delay(1200)
        controller.autosave()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) controller.save()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Leaving the transform tool by picking another tool commits the transform.
    BackHandler { onExit() }

    // Where the canvas sits in the window: ColorDrop maps through it, and the
    // glass backdrop aligns the canvas proxy with it.
    val canvasOriginState = remember { mutableStateOf(Offset.Zero) }
    // ColorDrop in progress: the floating colour dot and the live threshold.
    var dropDot by remember { mutableStateOf<Offset?>(null) }
    var dropTolerance by remember { mutableStateOf<Int?>(null) }
    var canvasOrigin by canvasOriginState
    val glassVersion = com.yume.app.engine.CanvasGlass.version.collectAsStateWithLifecycle()
    val glassBackdrop = remember { CanvasProxyBackdrop(glassVersion, canvasOriginState) }
    androidx.compose.runtime.CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
    Box(
        Modifier
            .fillMaxSize()
            .background(YumeColors.bg)
            .onGloballyPositioned {
                rootWidth = it.size.width.toFloat()
                rootHeight = it.positionInWindow().y + it.size.height
            }
    ) {
        AndroidView(
            factory = { context -> CanvasView(context, session) },
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { canvasOrigin = it.positionInWindow() }
        )

        // Under the toolbar and panels, so a panel (History) opens over it.
        if (state.chromeVisible) {
            SideRail(state, session, topInset = barBottom, bottomInset = if (timelineOpen && state.tracks.isNotEmpty()) timelineTop else 0f)
        }
        val ref = reference
        if (ref != null && state.chromeVisible) {
            ReferenceWindow(
                bitmap = ref,
                onPickColor = { session.chooseColor(it) },
                onClose = { controller.clearReference() },
                topInset = barBottom
            )
        }

        if (timelineOpen && state.chromeVisible && state.tracks.isNotEmpty()) {
            TimelineBar(
                state = state,
                session = session,
                onClose = { timelineOpen = false },
                sound = sound,
                onAddSound = { soundLauncher.launch("audio/*") },
                onRemoveSound = { controller.removeAudio() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onGloballyPositioned { c ->
                        timelineTop = (rootHeight - c.positionInWindow().y).coerceAtLeast(0f)
                    }
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = if (isCompact()) 76.dp else 12.dp)
                    .fillMaxWidth()
                    .widthIn(max = 1100.dp)
            )
        }

        // Phones: the tools row lives at the bottom, in thumb reach.
        // On a phone in portrait the tools go to a bar at the bottom; wider
        // screens keep one row at the top (the tools shrink to fit it).
        val phoneBar = isCompact()
        Column(Modifier.fillMaxSize()) {
            if (state.chromeVisible) {
                Box(Modifier.onGloballyPositioned {
                    barCenterY = it.positionInRoot().y + it.size.height / 2f
                    barBottom = it.positionInRoot().y + it.size.height
                }) {
                EditorTopBar(
                    part = if (phoneBar) BarPart.Top else BarPart.All,
                    state = state,
                    activePanel = panel,
                    onExit = onExit,
                    onRename = { renaming = true },
                    onOverflow = { overflowTools = it },
                    onTool = { tool, panelId ->
                        // First tap selects the tool; a tap on the tool that is
                        // already selected opens (or closes) its settings.
                        val sameTool = state.tool == tool
                        scene3DOn = false
                        session.chooseTool(tool)
                        showPanel(
                            when {
                                sameTool && panelId != null -> if (panel == panelId) null else panelId
                                // A tool's settings are open: the new tool's
                                // settings take their place (none for a tool
                                // without settings).
                                panel in TOOL_PANELS -> panelId
                                else -> panel
                            }
                        )
                    },
                    onPanel = { id -> showPanel(if (panel == id) null else id) },
                    onAnchor = { x -> panelAnchorX = x },
                    onColorDrop = object : ColorDropHandler {
                        override fun dragging(window: Offset?, tolerance: Int?) {
                            dropDot = window
                            dropTolerance = tolerance
                        }
                        override fun drop(window: Offset) =
                            session.colorDropAt(window.x - canvasOrigin.x, window.y - canvasOrigin.y)
                        override fun begin(window: Offset) =
                            session.colorDropBegin(window.x - canvasOrigin.x, window.y - canvasOrigin.y)
                        override fun startTolerance(): Int = state.fillTolerance
                        override fun adjust(tolerance: Int) = session.colorDropAdjust(tolerance)
                        override fun end() = session.colorDropEnd()
                    }
                )
                }
            }
            // weight(1f), not fillMaxSize(): a non-weighted child of a Column is
            // measured against the full column height, which let a tall panel card
            // overflow below the screen so its scroll range stayed at zero.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned {
                        areaTop = it.positionInRoot().y
                        areaHeight = it.size.height.toFloat().coerceAtLeast(1f)
                    }
            ) {
                // Panels grow out of the button that opened them and return to
                // it, on Apple's sheet spring (damping 0.8, response 0.3): a
                // small overshoot, interruptible at any moment.
                androidx.compose.animation.AnimatedContent(
                    targetState = if (state.chromeVisible) panel else null,
                    transitionSpec = {
                        // The button's centre: x from the tapped button, y on the
                        // toolbar line above the panel area (a negative fraction).
                        fun originOf(id: PanelId?) = androidx.compose.ui.graphics.TransformOrigin(
                            ((id?.let { panelAnchors[it] } ?: rootWidth) / rootWidth.coerceAtLeast(1f))
                                .coerceIn(0f, 1f),
                            // Phone tool panels grow up out of the bottom bar.
                            if (phoneBar && id in TOOL_PANELS) 1.05f
                            else ((barCenterY - areaTop) / areaHeight).coerceIn(-0.5f, 0f)
                        )
                        // No size animation: by default the container shrinks toward
                        // the empty state and clips the closing panel to that box,
                        // which dragged every panel off to the side as it closed.
                        (
                            androidx.compose.animation.scaleIn(AppleSpring.sheet(), 0.12f, originOf(targetState)) +
                                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120))
                            ) togetherWith (
                            // Collapses all the way into the button, fading only
                            // at the end so the motion stays readable.
                            androidx.compose.animation.scaleOut(AppleSpring.fade(), 0.08f, originOf(initialState)) +
                                androidx.compose.animation.fadeOut(
                                    androidx.compose.animation.core.tween(140, delayMillis = 110)
                                )
                            ) using androidx.compose.animation.SizeTransform(clip = false)
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "panel"
                ) { shown ->
                    if (shown == null) {
                        // Same size as a panel page, so nothing resizes on close.
                        Box(Modifier.fillMaxSize())
                    } else {
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                            val margin = with(LocalDensity.current) { 12.dp.toPx() }
                            val areaW = constraints.maxWidth
                            val anchor = panelAnchors[shown] ?: areaW.toFloat()
                            // On a phone a tool's panel sits just above the
                            // bottom bar, next to the tool that opened it.
                            val atBottom = phoneBar && shown in TOOL_PANELS
                            // The keyboard never covers the words being typed:
                            // as much of it as reaches into this area is kept free.
                            val keyboard = if (shown == PanelId.Text) {
                                androidx.compose.foundation.layout.WindowInsets.ime.getBottom(LocalDensity.current) -
                                    (rootHeight - areaTop - areaHeight)
                            } else 0f
                            val keyboardDp = with(LocalDensity.current) { keyboard.coerceAtLeast(0f).toDp() }
                            Box(
                                Modifier
                                    .layout { measurable, c ->
                                        val p = measurable.measure(c.copy(minWidth = 0, minHeight = 0))
                                        // Centred under its button, kept on screen.
                                        val x = (anchor - p.width / 2f)
                                            .coerceIn(margin, (areaW - p.width - margin).coerceAtLeast(margin))
                                        if (atBottom && c.hasBoundedHeight) {
                                            layout(c.maxWidth, c.maxHeight) { p.place(x.roundToInt(), c.maxHeight - p.height) }
                                        } else {
                                            layout(c.maxWidth, p.height) { p.place(x.roundToInt(), 0) }
                                        }
                                    }
                                    // Clear of the gesture bar, so a tall
                                    // panel's last row (Apply / Cancel) can
                                    // always be scrolled into view.
                                    .navigationBarsPadding()
                                    .padding(bottom = keyboardDp)
                                    .padding(top = 8.dp, bottom = 12.dp)
                                    .claimCanvasTouchesInside()
                            ) {
                                PanelHost(
                                    panel = shown,
                                    state = state,
                                    session = session,
                                    controller = controller,
                                    onClose = { panel = null },
                                    onOpenProject = onOpenProject,
                                    onImport = { importLauncher.launch("image/*") },
                                    onReference = { referenceLauncher.launch("image/*") },
                                    onExportDialog = {
                                        exportOpen = true
                                        panel = null
                                    },
                                    hasReference = reference != null,
                                    overflowTools = overflowTools,
                                    onTimeline = {
                                        if (state.tracks.isEmpty()) session.newAnimationFolder()
                                        timelineOpen = true
                                        panel = null
                                    },
                                    onScene3D = { showPanel(PanelId.Scene3D) },
                                    onPanel = { showPanel(it) },
                                    onPickTool = { t ->
                                        // Like the toolbar: a hidden tool is chosen with
                                        // one tap, and a second tap opens its settings.
                                        val same = state.tool == t
                                        scene3DOn = false
                                        session.chooseTool(t)
                                        showPanel(if (same) toolChrome(t).third else null)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (phoneBar && state.chromeVisible) {
                    EditorTopBar(
                        part = BarPart.Tools,
                        state = state,
                        activePanel = panel,
                        onExit = onExit,
                        onRename = { renaming = true },
                        onOverflow = { overflowTools = it },
                        onTool = { tool, panelId ->
                            // First tap selects the tool; a tap on the tool that is
                            // already selected opens (or closes) its settings.
                            val sameTool = state.tool == tool
                            scene3DOn = false
                            session.chooseTool(tool)
                            showPanel(
                                when {
                                    sameTool && panelId != null -> if (panel == panelId) null else panelId
                                    // A tool's settings are open: the new tool's
                                    // settings take their place (none for a tool
                                    // without settings).
                                    panel in TOOL_PANELS -> panelId
                                    else -> panel
                                }
                            )
                        },
                        onPanel = { id -> showPanel(if (panel == id) null else id) },
                        onAnchor = { x -> panelAnchorX = x },
                        onColorDrop = object : ColorDropHandler {
                            override fun dragging(window: Offset?, tolerance: Int?) {
                                dropDot = window
                                dropTolerance = tolerance
                            }
                            override fun drop(window: Offset) =
                                session.colorDropAt(window.x - canvasOrigin.x, window.y - canvasOrigin.y)
                            override fun begin(window: Offset) =
                                session.colorDropBegin(window.x - canvasOrigin.x, window.y - canvasOrigin.y)
                            override fun startTolerance(): Int = state.fillTolerance
                            override fun adjust(tolerance: Int) = session.colorDropAdjust(tolerance)
                            override fun end() = session.colorDropEnd()
                        }
                    )
            }
        }

        val penState by androidx.compose.runtime.rememberUpdatedState(state)
        var penPrevTool by remember { mutableStateOf(Tool.Brush) }
        DisposableEffect(session) {
            com.yume.app.input.PenGestures.listener = { _, action ->
                when (action) {
                    com.yume.app.input.PenGestures.Action.Menu -> {
                        penMenuAt = if (penMenuAt != null) null else {
                            val px = com.yume.app.input.PenGestures.lastX
                            val py = com.yume.app.input.PenGestures.lastY
                            if (px < 0f) Offset(rootWidth / 2f, 600f)
                            else Offset(px + canvasOrigin.x, py + canvasOrigin.y)
                        }
                    }
                    com.yume.app.input.PenGestures.Action.Eraser -> {
                        // Like Mi Canvas: toggle the eraser, then back to the tool before it.
                        if (penState.tool == Tool.Eraser) {
                            session.chooseTool(penPrevTool)
                        } else {
                            penPrevTool = penState.tool
                            session.chooseTool(Tool.Eraser)
                        }
                    }
                    com.yume.app.input.PenGestures.Action.Undo -> session.undo()
                    com.yume.app.input.PenGestures.Action.Off -> Unit
                }
            }
            com.yume.app.input.PenGestures.onMenuAt = { x, y ->
                com.yume.app.input.PenGestures.ringOrigin = canvasOrigin
                penMenuAt = Offset(x + canvasOrigin.x, y + canvasOrigin.y)
            }
            // Gestures, keyboard shortcuts and the pen button all run here.
            com.yume.app.data.Customization.dispatcher = { action ->
                fun openPanel(id: PanelId) {
                    panelAnchorX = null
                    showPanel(if (panel == id) null else id)
                }
                fun brushSize(f: Float) {
                    penState.presets.firstOrNull { it.id == penState.activePresetId }?.let {
                        session.setBrushSize((it.size * f).coerceIn(1f, 300f))
                    }
                }
                fun brushOpacity(d: Float) {
                    penState.presets.firstOrNull { it.id == penState.activePresetId }?.let {
                        session.setBrushOpacity((it.opacity + d).coerceIn(0.02f, 1f))
                    }
                }
                when (action) {
                    com.yume.app.data.Customization.Action.None -> Unit
                    com.yume.app.data.Customization.Action.Undo -> session.undo()
                    com.yume.app.data.Customization.Action.Redo -> session.redo()
                    com.yume.app.data.Customization.Action.ToggleUi -> session.toggleChrome()
                    com.yume.app.data.Customization.Action.ShortcutMenu -> {
                        penMenuAt = if (penMenuAt != null) null else {
                            val px = com.yume.app.input.PenGestures.lastX
                            val py = com.yume.app.input.PenGestures.lastY
                            if (px < 0f) Offset(rootWidth / 2f, 600f)
                            else Offset(px + canvasOrigin.x, py + canvasOrigin.y)
                        }
                    }
                    com.yume.app.data.Customization.Action.Brush -> session.chooseTool(Tool.Brush)
                    com.yume.app.data.Customization.Action.Eraser -> session.chooseTool(Tool.Eraser)
                    com.yume.app.data.Customization.Action.Smudge -> session.chooseTool(Tool.Smudge)
                    com.yume.app.data.Customization.Action.ToggleEraser -> {
                        if (penState.tool == Tool.Eraser) {
                            session.chooseTool(penPrevTool)
                        } else {
                            penPrevTool = penState.tool
                            session.chooseTool(Tool.Eraser)
                        }
                    }
                    com.yume.app.data.Customization.Action.Fill -> session.chooseTool(Tool.Fill)
                    com.yume.app.data.Customization.Action.Selection -> session.chooseTool(Tool.Selection)
                    com.yume.app.data.Customization.Action.Transform -> session.chooseTool(Tool.Transform)
                    com.yume.app.data.Customization.Action.Eyedropper -> {
                        // Picks the colour under the pen (where it last hovered).
                        val px = com.yume.app.input.PenGestures.lastX
                        val py = com.yume.app.input.PenGestures.lastY
                        if (px >= 0f) {
                            session.pushInput(com.yume.app.engine.InputEvent.PickStart(px, py))
                            session.pushInput(com.yume.app.engine.InputEvent.PickEnd)
                        }
                    }
                    com.yume.app.data.Customization.Action.SwapColour -> session.swapColor()
                    com.yume.app.data.Customization.Action.BrushStudio -> openPanel(PanelId.Brush)
                    com.yume.app.data.Customization.Action.Layers -> openPanel(PanelId.Layers)
                    com.yume.app.data.Customization.Action.Colours -> openPanel(PanelId.Color)
                    com.yume.app.data.Customization.Action.Adjustments -> openPanel(PanelId.Adjust)
                    com.yume.app.data.Customization.Action.NewLayer -> session.addLayer()
                    com.yume.app.data.Customization.Action.ClearLayer -> session.clearLayer()
                    com.yume.app.data.Customization.Action.SelectAll -> session.selectAll()
                    com.yume.app.data.Customization.Action.Deselect -> session.clearSelection()
                    com.yume.app.data.Customization.Action.Copy -> session.copy()
                    com.yume.app.data.Customization.Action.CopyMerged -> session.copyMerged()
                    com.yume.app.data.Customization.Action.Cut -> session.cut()
                    com.yume.app.data.Customization.Action.Paste -> session.pasteToPlace()
                    com.yume.app.data.Customization.Action.FitToScreen -> session.fitToScreen()
                    com.yume.app.data.Customization.Action.ActualSize -> session.zoomActualSize()
                    com.yume.app.data.Customization.Action.FlipView -> session.toggleMirrorView()
                    com.yume.app.data.Customization.Action.SizeUp -> brushSize(1.15f)
                    com.yume.app.data.Customization.Action.SizeDown -> brushSize(1f / 1.15f)
                    com.yume.app.data.Customization.Action.OpacityUp -> brushOpacity(0.1f)
                    com.yume.app.data.Customization.Action.OpacityDown -> brushOpacity(-0.1f)
                }
            }
            onDispose {
                com.yume.app.input.PenGestures.listener = null
                com.yume.app.input.PenGestures.onMenuAt = null
                com.yume.app.data.Customization.dispatcher = null
            }
        }
        penMenuAt?.let { at ->
            PenShortcutMenu(
                at = at,
                state = state,
                session = session,
                onColor = {
                    panelAnchorX = at.x
                    showPanel(PanelId.Color)
                },
                onDismiss = { penMenuAt = null }
            )
        }

        // ColorDrop: the dragged colour follows the finger (lifted above it so
        // it stays visible), with the live threshold while adjusting.
        var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { overlayOrigin = it.positionInWindow() }
        ) {
            dropDot?.let { p ->
                Column(
                    Modifier.offset {
                        IntOffset(
                            (p.x - overlayOrigin.x - 60.dp.toPx()).roundToInt(),
                            (p.y - overlayOrigin.y - 104.dp.toPx()).roundToInt()
                        )
                    }.width(120.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val t = dropTolerance
                    Text(
                        text = if (t != null) "Threshold ${com.yume.app.engine.tolerancePercent(t)}%" else " ",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (t != null) Color(0xB3000000) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(state.color))
                            .border(2.5.dp, Color.White, CircleShape)
                    )
                }
            }
        }

        // Long operations (a big undo, an adjustment on an 8K layer…) show a
        // small working card after a moment, so the app never looks frozen.
        // Any command or tool action on the render thread that runs past a
        // quarter second (fill, auto-select, shapes, undo, adjustments…).
        var showBusy by remember { mutableStateOf(false) }
        var canCancel by remember { mutableStateOf(false) }
        var cancelling by remember { mutableStateOf(false) }
        // What the card says under "Working…" (progress / time left).
        var etaText by remember { mutableStateOf("") }
        LaunchedEffect(session) {
            while (true) {
                val b = session.workingMillis() >= 250L
                if (b != showBusy) showBusy = b
                val c = com.yume.app.engine.OpCancel.armed
                if (c != canCancel) canCancel = c
                val text = if (!b) "" else {
                    val elapsed = session.workingMillis()
                    val p = com.yume.app.engine.OpCancel.progress
                    val eta = session.workEtaMs
                    when {
                        // Measured progress beats the estimate.
                        p >= 0.999f -> "Finishing…"
                        p >= 0.03f && elapsed >= 1000L -> {
                            val left = elapsed * (1f - p) / p / 1000f
                            "${(p * 100).toInt()}% · " +
                                if (left < 1.5f) "almost done" else "about ${formatDuration(left)} left"
                        }
                        p >= 0f -> "${(p * 100).toInt()}%"
                        eta >= 1500L -> {
                            val left = (eta - elapsed) / 1000f
                            if (left < 1.5f) "Almost done" else "About ${formatDuration(left)} left"
                        }
                        else -> ""
                    }
                }
                if (text != etaText) etaText = text
                if (!b) cancelling = false
                delay(if (b) 50L else 90L)
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showBusy,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .claimCanvasTouches(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .glass(corner = 22f, weight = GlassWeight.Heavy)
                        .padding(horizontal = 28.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (cancelling) "Cancelling…" else "Working…",
                        style = MaterialTheme.typography.titleSmall,
                        color = YumeColors.text
                    )
                    if (etaText.isNotEmpty() && !cancelling) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            etaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = YumeColors.textDim
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    ProgressLine()
                    if (canCancel && !cancelling) {
                        Spacer(Modifier.height(14.dp))
                        // Stops the operation; everything it changed is put back.
                        SmallButton("Cancel") {
                            cancelling = true
                            com.yume.app.engine.OpCancel.requested = true
                        }
                    }
                }
            }
        }

        if (exportOpen) {
            ExportDialog(
                controller, state.width, state.height, onDismiss = { exportOpen = false },
                frames = if (state.tracks.isEmpty()) 1 else state.frameCount, fps = state.fps,
                range = if (state.rangeStart >= 0) state.rangeStart..state.rangeEnd else null,
                hasSound = state.audioFile != null && !state.audioMuted
            )
        }

        // Back closes an open text before it leaves the artwork.
        BackHandler(enabled = state.textEdit != null) { session.commitText() }
        // A text that opens brings its panel; when it closes the panel goes with it.
        val textSession = state.textEdit?.session
        var hadText by remember { mutableStateOf(false) }
        LaunchedEffect(textSession) {
            if (textSession != null) {
                hadText = true
                if (panel != PanelId.Text) showPanel(PanelId.Text)
            } else if (hadText) {
                hadText = false
                session.textClosed()
                if (panel == PanelId.Text) panel = null
            }
        }

        if (renaming) {
            RenameDialog(
                current = state.title,
                onDismiss = { renaming = false },
                onRename = { name ->
                    renaming = false
                    controller.rename(name)
                }
            )
        }

        if (state.transforming) {
            TransformBar(
                mode = state.transformMode,
                tilt = state.transformTilt,
                onTilt = { a, b, c, d -> session.setTransform3D(a, b, c, d) },
                onMode = { session.chooseTransformMode(it) },
                onCommit = { session.commitTransform() },
                onCancel = { session.cancelTransform() },
                onFlipH = { session.flipTransform(true) },
                onFlipV = { session.flipTransform(false) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(
                        // Above the timeline when it is open, so neither covers the other.
                        if (timelineOpen && state.chromeVisible && state.tracks.isNotEmpty() && timelineTop > 0f) {
                            Modifier.padding(bottom = with(LocalDensity.current) { timelineTop.toDp() } + 10.dp)
                        } else {
                            Modifier.navigationBarsPadding().padding(bottom = 26.dp)
                        }
                    )
            )
        }

        // (On a phone an open panel covers that part of the screen.)
        if (scene3DOn && !state.transforming && state.chromeVisible && state.scene3d.visible && !(isCompact() && panel != null)) {
            val low = isCompact()
            Scene3DBar(
                state, session, quick = panel != PanelId.Scene3D,
                onSettings = { showPanel(if (panel == PanelId.Scene3D) null else PanelId.Scene3D) },
                onDone = {
                    scene3DOn = false
                    if (panel == PanelId.Scene3D) panel = null
                },
                modifier = Modifier
                    // (The open panel is on the left: the bar keeps out of its way.)
                    .align(if (panel == PanelId.Scene3D) Alignment.BottomEnd else Alignment.BottomCenter)
                    .padding(end = if (panel == PanelId.Scene3D) 20.dp else 0.dp)
                    .then(
                        if (timelineOpen && state.tracks.isNotEmpty() && timelineTop > 0f) {
                            Modifier.padding(bottom = with(LocalDensity.current) { timelineTop.toDp() } + 10.dp)
                        } else {
                            // On a phone, above the tools along the bottom.
                            Modifier.navigationBarsPadding().padding(bottom = if (low) 78.dp else 22.dp)
                        }
                    )
            )
        }

        if (message != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp)
                    .glass(corner = 20f, weight = GlassWeight.Heavy)
                    .padding(horizontal = 18.dp, vertical = 11.dp)
            ) {
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = YumeColors.text
                )
            }
            LaunchedEffect(message) {
                delay(2600)
                controller.clearMessage()
            }
        }
    }
    }
}

@Composable
private fun PanelHost(
    panel: PanelId?,
    state: EditorUiState,
    session: DrawingSession,
    controller: EditorController,
    onClose: () -> Unit,
    onImport: () -> Unit,
    onOpenProject: (String) -> Unit = {},
    onReference: () -> Unit = {},
    hasReference: Boolean = false,
    onExportDialog: () -> Unit = {},
    overflowTools: List<Tool> = emptyList(),
    onTimeline: () -> Unit = {},
    onScene3D: () -> Unit = {},
    onPickTool: (Tool) -> Unit = {},
    onPanel: (PanelId) -> Unit = {}
) = androidx.compose.runtime.CompositionLocalProvider(LocalPanelOpened provides true) {
    when (panel) {
        PanelId.MoreTools -> MoreToolsPanel(state, overflowTools, onPickTool, onClose)
        PanelId.Layers -> LayersPanel(state, session, onClose)
        PanelId.Brush -> BrushPanel(state, session, onClose)
        PanelId.Color -> ColorPanel(state, session, onClose, onText = { onPanel(PanelId.Text) })
        PanelId.Text -> TextPanel(state, session, onClose, onColors = { onPanel(PanelId.Color) })
        // Adjustments, effects, manga lines, frames and materials. Closing
        // keeps a preview pending (not applied): reopening the panel shows it
        // again with Apply and Cancel.
        PanelId.Adjust -> EffectsPanel(state = state, session = session, onClose = onClose, controller = controller, onOpenProject = onOpenProject)
        PanelId.Selection -> SelectionPanel(state, session, onClose)
        PanelId.Fill -> FillPanel(state, session, onClose)
        PanelId.Gradient -> GradientPanel(state, session, onClose)
        PanelId.Shape -> ShapePanel(state, session, onClose)
        PanelId.Guides -> GuidesPanel(state, session, onClose)
        PanelId.Liquify -> LiquifyPanel(state, session, onClose)
        PanelId.Clone -> ClonePanel(state, session, onClose)
        PanelId.Actions -> ActionsPanel(
            state = state,
            session = session,
            onClose = onClose,
            onImport = onImport,
            onReference = onReference,
            onRemoveReference = if (hasReference) ({ controller.clearReference() }) else null,
            onSettings = { SettingsHost.open = true },
            onExport = onExportDialog,
            onSave = { controller.save() },
            onTimeline = onTimeline,
            onScene3D = onScene3D,
            onCanvasCopy = { w, h, scale, center ->
                controller.canvasCopy(w, h, scale, center) { id ->
                    if (id != null) onOpenProject(id)
                }
            }
        )
        PanelId.History -> HistoryPanel(state, session, onClose)
        PanelId.Scene3D -> Scene3DPanel(state, session, onClose)
        null -> Unit
    }
}

@Composable
private fun EditorTopBar(
    state: EditorUiState,
    activePanel: PanelId?,
    onExit: () -> Unit,
    onRename: () -> Unit,
    /** The tools that do not fit the bar's width right now (shown under More). */
    onOverflow: (List<Tool>) -> Unit = {},
    onTool: (Tool, PanelId?) -> Unit,
    onPanel: (PanelId) -> Unit,
    onAnchor: (Float) -> Unit = {},
    onColorDrop: ColorDropHandler? = null,
    /** Which part to draw: on a phone the tools row sits at the bottom of the screen. */
    part: BarPart = BarPart.All
) {
    // Floating glass capsules, grouped by intent: the document, then tools
    // that change what is there, then tools that put paint down, then layers
    // and colour. The painting stays visible between and through them.
    // Floating glass capsules. One row when the screen is wide enough; on a
    // narrow (portrait) screen the tools pill moves to a second row of its
    // own instead of being squeezed between the others.
    // A tight row (a tablet in portrait, a phone in landscape) leaves the
    // name out, so the tools keep their size.
    var tightBar by remember { mutableStateOf(false) }
    val titleCapsule: @Composable () -> Unit = {
            Capsule {
                YumeIconButton(Glyph.Gallery, onExit, size = 44.dp, iconSize = 20.dp, label = "Gallery")
                // Tap the name to rename the document.
                if (!tightBar) Text(
                    text = state.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = YumeColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onRename)
                        .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                )
            }
    }
    val leftPill: @Composable () -> Unit = {
            GlassToolCapsule(
                listOf(
                    CapsuleItem(Glyph.History, "History", active = activePanel == PanelId.History) {
                        onPanel(PanelId.History)
                    },
                    CapsuleItem(Glyph.Wrench, "Actions", active = activePanel == PanelId.Actions) {
                        onPanel(PanelId.Actions)
                    },
                    CapsuleItem(Glyph.Guides, "Guides", active = activePanel == PanelId.Guides) {
                        onPanel(PanelId.Guides)
                    }
                ),
                onAnchor = onAnchor
            )
    }
    // The width the tools pill may take, measured as the bar lays out (null:
    // no limit, the tools keep their full size).
    var toolRoom by remember { mutableStateOf<androidx.compose.ui.unit.Dp?>(null) }
    val toolsPill: @Composable (Modifier) -> Unit = { modifier ->
            // The order and the hidden tools are the user's (Settings, Layout).
            val room = toolRoom
            val hidden = com.yume.app.data.Customization.hiddenTools
            val visible = com.yume.app.data.Customization.visibleTools
            // Tools that do not fit even at the smallest button size move
            // into More, from the end of the user's order.
            val capacity = room?.let { capsuleCapacity(it) } ?: Int.MAX_VALUE
            val fits = visible.size + (if (hidden.isEmpty()) 0 else 1) <= capacity
            val shownTools = if (fits) visible else visible.take((capacity - 1).coerceAtLeast(1))
            val overflow = visible.drop(shownTools.size)
            androidx.compose.runtime.SideEffect { onOverflow(overflow) }
            // Hidden and overflowing tools stay one tap away behind More,
            // which wears that tool's icon while it is in use.
            val behindMore = hidden + overflow
            val more = if (behindMore.isEmpty()) emptyList() else {
                val inUse = state.tool in behindMore
                listOf(
                    CapsuleItem(
                        if (inUse) toolChrome(state.tool).first else Glyph.More,
                        if (inUse) "More tools (${toolChrome(state.tool).second})" else "More tools",
                        selected = inUse,
                        active = activePanel == PanelId.MoreTools
                    ) { onPanel(PanelId.MoreTools) }
                )
            }
            GlassToolCapsule(
                shownTools.map { t ->
                    val (glyph, label, toolPanel) = toolChrome(t)
                    CapsuleItem(glyph, label, selected = state.tool == t) { onTool(t, toolPanel) }
                } + more,
                onAnchor = onAnchor,
                modifier = modifier,
                button = room?.let { capsuleButtonFor(it, shownTools.size + more.size) } ?: 44.dp
            )
    }
    val rightPill: @Composable () -> Unit = {
            GlassToolCapsule(
                listOf(
                    CapsuleItem(Glyph.Sliders, "Effects", active = activePanel == PanelId.Adjust) {
                        onPanel(PanelId.Adjust)
                    },
                    CapsuleItem(Glyph.Layers, "Layers", active = activePanel == PanelId.Layers) {
                        onPanel(PanelId.Layers)
                    }
                ),
                onAnchor = onAnchor,
                trailing = {
                    var chipX by remember { mutableStateOf(0f) }
                    Box(Modifier.onGloballyPositioned { chipX = it.positionInRoot().x + it.size.width / 2f }) {
                        ColorChip(
                            color = state.color,
                            selected = activePanel == PanelId.Color,
                            onClick = {
                                onAnchor(chipX)
                                onPanel(PanelId.Color)
                            },
                            dropHandler = onColorDrop
                        )
                    }
                }
            )
    }
    // Where each pill sits, its order, and which are hidden: the user's
    // (Settings, Layout, Top bar).
    @Composable
    fun pill(p: com.yume.app.data.Customization.Pill) {
        when (p) {
            com.yume.app.data.Customization.Pill.Document -> titleCapsule()
            com.yume.app.data.Customization.Pill.Edit -> leftPill()
            com.yume.app.data.Customization.Pill.Tools -> toolsPill(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()))
            com.yume.app.data.Customization.Pill.Panels -> rightPill()
        }
    }
    val left = com.yume.app.data.Customization.pillsIn(com.yume.app.data.Customization.PillSlot.Left)
    val center = com.yume.app.data.Customization.pillsIn(com.yume.app.data.Customization.PillSlot.Center)
    val right = com.yume.app.data.Customization.pillsIn(com.yume.app.data.Customization.PillSlot.Right)
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .then(if (part == BarPart.Tools) Modifier.navigationBarsPadding() else Modifier.statusBarsPadding())
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val barWidth = maxWidth
        val toolsShown = (com.yume.app.data.Customization.pillSlots[com.yume.app.data.Customization.Pill.Tools]
            ?: com.yume.app.data.Customization.PillSlot.Right) != com.yume.app.data.Customization.PillSlot.Hidden
        if (part == BarPart.Tools) {
            // Phone: the tools alone, fitted to the width, at the bottom.
            if (toolsShown) {
                toolRoom = barWidth
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    pill(com.yume.app.data.Customization.Pill.Tools)
                }
            }
        } else if (part == BarPart.All) {
            // One row. Where it is tight (a tablet in portrait, a phone in
            // landscape) the tool buttons shrink to the room the other pills
            // leave, measured as they lay out.
            tightBar = maxWidth < TOOLBAR_ONE_ROW_MIN
            val density = LocalDensity.current
            val others = remember { androidx.compose.runtime.mutableStateMapOf<com.yume.app.data.Customization.Pill, Int>() }
            val shown = left + center + right
            // The room is measured on wide screens too: a long tool list
            // shrinks its buttons, then sends the rest to More.
            toolRoom = if (!toolsShown) null else {
                val othersDp = with(density) { others.filterKeys { it != com.yume.app.data.Customization.Pill.Tools && it in shown }.values.sum().toDp() }
                val gaps = 10.dp * (shown.size - 1).coerceAtLeast(0)
                barWidth - othersDp - gaps - 16.dp
            }
            @Composable
            fun measured(p: com.yume.app.data.Customization.Pill) {
                if (p == com.yume.app.data.Customization.Pill.Tools) pill(p)
                else Box(Modifier.onSizeChanged { others[p] = it.width }) { pill(p) }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                left.forEach { measured(it) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        center.forEach { measured(it) }
                    }
                }
                right.forEach { measured(it) }
            }
        } else {
            // Narrow: the tools get a row of their own under the others.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    left.filter { it != com.yume.app.data.Customization.Pill.Tools }.forEach { pill(it) }
                    Spacer(Modifier.weight(1f))
                    center.filter { it != com.yume.app.data.Customization.Pill.Tools }.forEach { pill(it) }
                    Spacer(Modifier.weight(1f))
                    right.filter { it != com.yume.app.data.Customization.Pill.Tools }.forEach { pill(it) }
                }
                if (part == BarPart.All && toolsShown) {
                    // On its own row the tools shrink to fit the width, so
                    // none is cut off at the edge; what does not fit even
                    // then moves into More.
                    toolRoom = barWidth
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        pill(com.yume.app.data.Customization.Pill.Tools)
                    }
                } else toolRoom = null
            }
        }
    }
}

/** A glass pill holding a group of toolbar buttons. Blocks canvas touches. */
@Composable
private fun Capsule(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier
            .glass(corner = 26f)
            .blockCanvasTouches()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content
    )
}

@Composable
private fun CapsuleDivider() {
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(22.dp)
            .background(YumeColors.hairline)
    )
}

/** What the colour chip tells the editor while it is dragged (ColorDrop). */
interface ColorDropHandler {
    /** The chip is being dragged to [window] (null: drag over); [tolerance] while adjusting. */
    fun dragging(window: Offset?, tolerance: Int?)
    /** Released without holding: a plain fill at [window]. */
    fun drop(window: Offset)
    /** Held still at [window]: fill now, then follow [adjust] until [end]. */
    fun begin(window: Offset)
    fun startTolerance(): Int
    fun adjust(tolerance: Int)
    fun end()
}

@Composable
private fun ColorChip(
    color: Int,
    selected: Boolean,
    onClick: () -> Unit,
    dropHandler: ColorDropHandler? = null
) {
    // ColorDrop: drag the chip onto the canvas and release to fill the region
    // under the finger. Hold still before releasing to fill right away, then
    // slide sideways to change the threshold live; lift to keep it. A tap
    // still opens the colour panel.
    var origin by remember { mutableStateOf(Offset.Zero) }
    val handler = androidx.compose.runtime.rememberUpdatedState(dropHandler)
    val tap = androidx.compose.runtime.rememberUpdatedState(onClick)
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .onGloballyPositioned { origin = it.positionInWindow() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = origin + down.position
                    var pos = start
                    var dragging = false
                    var holding = false
                    var stillAt = start
                    var stillSince = down.uptimeMillis
                    var holdX = 0f
                    var tol0 = 0
                    var tol = 0
                    val slop = viewConfiguration.touchSlop
                    val stillRadius = 10.dp.toPx()
                    val perFull = 260.dp.toPx()
                    while (true) {
                        val ev = withTimeoutOrNull(60L) { awaitPointerEvent() }
                        if (ev == null) {
                            // Resting: after a moment the drop happens here.
                            val h = handler.value
                            if (dragging && !holding && h != null &&
                                android.os.SystemClock.uptimeMillis() - stillSince > COLOR_DROP_HOLD_MS
                            ) {
                                holding = true
                                holdX = pos.x
                                tol0 = h.startTolerance()
                                tol = tol0
                                h.begin(pos)
                                h.dragging(pos, tol)
                            }
                            continue
                        }
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.first()
                        if (!ch.pressed) break
                        val p = origin + ch.position
                        if (!dragging && (p - start).getDistance() > slop) dragging = true
                        if (dragging) {
                            ch.consume()
                            pos = p
                            if (holding) {
                                tol = (tol0 + (p.x - holdX) / perFull * 255f).roundToInt().coerceIn(1, 255)
                                handler.value?.adjust(tol)
                            } else if ((p - stillAt).getDistance() > stillRadius) {
                                stillAt = p
                                stillSince = ch.uptimeMillis
                            }
                            handler.value?.dragging(pos, if (holding) tol else null)
                        }
                    }
                    val h = handler.value
                    when {
                        !dragging -> tap.value()
                        holding -> h?.end()
                        else -> h?.drop(pos)
                    }
                    h?.dragging(null, null)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color(color))
                .border(
                    width = if (selected) 2.dp else 1.5.dp,
                    color = if (selected) YumeColors.accent else YumeColors.ink.copy(alpha = 0x66 / 255f),
                    shape = CircleShape
                )
        )
    }
}

/** How long the dragged colour must rest before the drop happens in place. */
private const val COLOR_DROP_HOLD_MS = 380L

@Composable
private fun TransformBar(
    mode: com.yume.app.engine.TransformMode,
    tilt: FloatArray,
    onTilt: (Float, Float, Float, Float) -> Unit,
    onMode: (com.yume.app.engine.TransformMode) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    modifier: Modifier = Modifier
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    // 3D: exact angles above the bar.
    androidx.compose.animation.AnimatedVisibility(
        visible = mode == com.yume.app.engine.TransformMode.Tilt3D,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
    ) {
        Row(
            Modifier
                .padding(bottom = 8.dp)
                .widthIn(max = 640.dp)
                .glass(corner = 22f, weight = GlassWeight.Heavy)
                .blockCanvasTouches()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
          Column(Modifier.weight(1f)) {
            YumeSlider(tilt[0], { onTilt(it, tilt[1], tilt[2], tilt[3]) }, label = "Tip back / forwards", valueLabel = "${tilt[0].roundToInt()}°", min = -85f, max = 85f, resetTo = 0f,
                icon = androidx.compose.material.icons.Icons.Rounded.SwapVert)
            YumeSlider(tilt[1], { onTilt(tilt[0], it, tilt[2], tilt[3]) }, label = "Turn left / right", valueLabel = "${tilt[1].roundToInt()}°", min = -85f, max = 85f, resetTo = 0f,
                icon = androidx.compose.material.icons.Icons.Rounded.SwapHoriz)
          }
          Column(Modifier.weight(1f)) {
            YumeSlider(tilt[2], { onTilt(tilt[0], tilt[1], it, tilt[3]) }, label = "Spin", valueLabel = "${tilt[2].roundToInt()}°", min = -180f, max = 180f, resetTo = 0f)
            YumeSlider(tilt[3], { onTilt(tilt[0], tilt[1], tilt[2], it) }, label = "Perspective", valueLabel = "${(tilt[3] * 100).roundToInt()}%", min = 0f, max = 1f, resetTo = 0.6f,
                icon = androidx.compose.material.icons.Icons.Rounded.ViewInAr)
          }
        }
    }
    Row(
        Modifier
            .glass(corner = 26f, weight = GlassWeight.Heavy)
            .blockCanvasTouches()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        YumeIconButton(Glyph.Close, onCancel, size = 40.dp)
        YumeIconButton(Glyph.FlipH, onFlipH, size = 40.dp)
        YumeIconButton(Glyph.FlipV, onFlipV, size = 40.dp)
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SegmentedRow(
                options = com.yume.app.engine.TransformMode.entries.map { it.label },
                selectedIndex = mode.ordinal,
                onSelect = { onMode(com.yume.app.engine.TransformMode.entries[it]) },
                modifier = Modifier.width(300.dp)
            )
            Text(
                text = when (mode) {
                    com.yume.app.engine.TransformMode.Free -> "Drag to move · pinch to scale & rotate"
                    com.yume.app.engine.TransformMode.Distort -> "Drag a corner · drag inside to move"
                    com.yume.app.engine.TransformMode.Warp -> "Drag the points to bend · inside to move"
                    com.yume.app.engine.TransformMode.Tilt3D -> "Drag to turn it in 3D · pinch to scale"
                },
                style = MaterialTheme.typography.bodySmall,
                color = YumeColors.textDim,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        YumeIconButton(Glyph.Check, onCommit, size = 40.dp, tint = YumeColors.accent)
    }
}

/** The tools hidden from the toolbar (Settings, Layout), one tap away. */
@Composable
private fun MoreToolsPanel(state: EditorUiState, overflow: List<Tool>, onPick: (Tool) -> Unit, onClose: () -> Unit) {
    PanelCard(Modifier.width(280.dp)) {
        PanelHeader("More tools", onClose)
        // The tools that do not fit the bar, then the ones hidden in Settings.
        val hidden = com.yume.app.data.Customization.hiddenTools
        val tools = overflow.filter { it !in hidden } +
            com.yume.app.data.Customization.toolOrder.filter { it in hidden }
        for (t in tools) {
            val (glyph, label, toolPanel) = toolChrome(t)
            val inUse = state.tool == t
            MenuRow(
                glyph, label,
                trailing = when {
                    inUse && toolPanel != null -> "Settings"
                    inUse -> "In use"
                    else -> null
                }
            ) { onPick(t) }
        }
        PanelTip(
            if (overflow.isNotEmpty()) "Tools that do not fit the bar wait here. Show or hide tools in Settings, Layout."
            else "Show or hide tools in Settings, Layout."
        )
    }
}

/** The parts of the editor's bar (a phone splits it between top and bottom). */
private enum class BarPart { All, Top, Tools }

/** Narrower than this, the toolbar wraps the tools pill onto its own row. */
private val TOOLBAR_ONE_ROW_MIN = 1000.dp

/** Icon, name and settings panel of a tool, for the toolbar and Settings. */
internal fun toolChrome(t: Tool): Triple<Glyph, String, PanelId?> = when (t) {
    Tool.Selection -> Triple(Glyph.Select, "Select", PanelId.Selection)
    Tool.Transform -> Triple(Glyph.Transform, "Transform", null)
    Tool.Brush -> Triple(Glyph.Brush, "Paint", PanelId.Brush)
    Tool.Smudge -> Triple(Glyph.Smudge, "Smudge", PanelId.Brush)
    Tool.Eraser -> Triple(Glyph.Eraser, "Erase", PanelId.Brush)
    Tool.Fill -> Triple(Glyph.Bucket, "Fill", PanelId.Fill)
    Tool.Gradient -> Triple(Glyph.Gradient, "Gradient", PanelId.Gradient)
    Tool.Shape -> Triple(Glyph.Shape, "Shape", PanelId.Shape)
    Tool.Liquify -> Triple(Glyph.Liquify, "Liquify", PanelId.Liquify)
    Tool.Clone -> Triple(Glyph.Clone, "Clone", PanelId.Clone)
    Tool.Text -> Triple(Glyph.Text, "Text", PanelId.Text)
    Tool.Picker -> Triple(Glyph.Droplet, "Colour picker", null)
}
