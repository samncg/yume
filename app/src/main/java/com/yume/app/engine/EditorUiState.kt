package com.yume.app.engine

import android.graphics.Bitmap

/** One row in the layers panel. Groups are rows too, with [isGroup] set. */
data class LayerUi(
    val id: Long,
    val name: String,
    val visible: Boolean,
    val opacity: Float,
    val blend: LayerBlend,
    val alphaLock: Boolean,
    val reference: Boolean = false,
    val thumb: Bitmap?,
    val isGroup: Boolean = false,
    val locked: Boolean = false,
    val clipping: Boolean = false,
    val hasMask: Boolean = false,
    val maskEnabled: Boolean = true,
    val editingMask: Boolean = false,
    /** A text layer: its words can be edited. */
    val isText: Boolean = false,
    val maskThumb: Bitmap? = null,
    val expanded: Boolean = true,
    /** 1 when the row sits inside a group. */
    val depth: Int = 0
)

/** Everything the Compose UI needs to draw the editor chrome. */
data class EditorUiState(
    val loaded: Boolean = false,
    val title: String = "Untitled",
    val width: Int = 0,
    val height: Int = 0,
    val layers: List<LayerUi> = emptyList(),
    val activeLayerId: Long = -1L,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val tool: Tool = Tool.Brush,
    val category: BrushCategory = BrushCategory.Brush,
    val presets: List<BrushPreset> = emptyList(),
    val activePresetId: String = "",
    val brushSize: Float = 20f,
    val brushOpacity: Float = 1f,
    val color: Int = 0xFF000000.toInt(),
    val recentColors: List<Int> = emptyList(),
    val palette: List<Int> = defaultPalette,
    val selectionShape: SelectionShape = SelectionShape.Lasso,
    val selectionOp: SelectionOp = SelectionOp.Replace,
    val hasSelection: Boolean = false,
    /** Something is on Yume's clipboard to paste. */
    val canPaste: Boolean = false,
    val transforming: Boolean = false,
    val transformMode: TransformMode = TransformMode.Free,
    /** The 3D tilt of the content being transformed: tip, turn, spin (degrees) and depth (0..1). */
    val transformTilt: FloatArray = floatArrayOf(0f, 0f, 0f, 0.6f),
    val symmetryX: Boolean = false,
    val symmetryY: Boolean = false,
    val symmetryXPos: Float = 0.5f,
    val symmetryYPos: Float = 0.5f,
    val symmetryRadial: Int = 0,
    val symmetryMirror: Boolean = false,
    val guideMode: GuideMode = GuideMode.Off,
    val guideAssist: Boolean = true,
    val gridSize: Float = 128f,
    val vanishingPoints: Int = 2,
    /** Animation: frames (1 = a still picture), speed, the frame shown, and the folders' timelines (top first). */
    val frameCount: Int = 1,
    val fps: Int = 12,
    val currentFrame: Int = 0,
    val tracks: List<TimelineTrack> = emptyList(),
    val onionSkin: Boolean = false,
    val onionBefore: Int = 1,
    val onionAfter: Int = 1,
    val onionOpacity: Float = 0.35f,
    /** The animation is playing (from its prepared frames). */
    val playing: Boolean = false,
    /** Onion skin colours (see ONION_COLOURS; its size = the cels' own colours) and whether every folder shows. */
    val onionColors: Int = 0,
    val onionAllFolders: Boolean = false,
    /** Playback: 0 loop, 1 ping-pong, 2 once; the play range (-1: every frame). */
    val playMode: Int = 0,
    val rangeStart: Int = -1,
    val rangeEnd: Int = -1,
    /** Frames have been copied and can be pasted. */
    val framesCopied: Int = 0,
    /** The 3D scene, whether it is being worked on, and the object (and part of a figure) or light selected in it. */
    val scene3d: Scene3D = Scene3D(),
    val sceneSelected: Int = -1,
    val scenePart: Grab? = null,
    val sceneLight: Int = -1,
    val sceneEditing: Boolean = false,
    /** The 3D scene's own undo and redo (used while it is being worked on). */
    val sceneCanUndo: Boolean = false,
    val sceneCanRedo: Boolean = false,
    /** The animation's sound file (in the document's folder), its name, and whether it is muted. */
    val audioFile: String? = null,
    val audioName: String? = null,
    val audioMuted: Boolean = false,
    val fisheyePoints: Int = 4,
    /** Pattern mode: 0 off, 1 tile, 2 brick, 3 half drop. */
    val patternMode: Int = 0,
    val symmetryLocked: Boolean = false,
    val soloLayerId: Long = -1L,
    val assist: Float = 0.3f,
    val quickShape: Boolean = true,
    val shapeKind: ShapeKind = ShapeKind.Ellipse,
    val liquifyMode: LiquifyMode = LiquifyMode.Push,
    val strokeCount: Long = 0L,
    val liquifySize: Float = 160f,
    val liquifyStrength: Float = 0.5f,
    val shapePerfect: Boolean = false,
    val shapeSides: Int = 5,
    val history: List<HistoryEntry> = emptyList(),
    val adjusting: Boolean = false,
    /** The adjustment being previewed and not yet applied, and its amount. */
    val pendingAdjust: AdjustmentKind? = null,
    val pendingAdjustAmount: Float = 0f,
    /** Manga lines, comic frames or a material previewed and not yet added. */
    val pendingInsert: InsertKind? = null,
    val manga: MangaParams = MangaParams(),
    val material: MaterialParams = MaterialParams(),
    val frames: FramesLayout = FramesLayout(),
    val colorMode: ColorMode = ColorMode.Wheel,
    val harmony: Harmony = Harmony.Complementary,
    /** Bumped whenever the document changes; drives debounced autosave. */
    val documentVersion: Int = 0,
    val backgroundColor: Int = 0xFFFFFFFF.toInt(),
    val zoom: Float = 1f,
    val rotation: Float = 0f,
    val fingerPaint: Boolean = true,
    val chromeVisible: Boolean = true,
    val eyedropperActive: Boolean = false,
    val eyedropperLayerOnly: Boolean = false,
    /** Colour tolerance used by the automatic (magic wand) selection. */
    val wandTolerance: Int = 30,
    /** Paint bucket: colour tolerance (1-100). */
    val fillTolerance: Int = 30,
    /** Paint bucket: find the region on the current layer instead of the composite. */
    val fillLayerOnly: Boolean = false,
    /** Paint bucket: a tap inside the selection fills the whole selection. */
    val fillSelection: Boolean = true,
    /** Paint bucket: grow the region by this many px under anti-aliased edges. */
    val fillExpand: Int = 1,
    /** Fill gap closing, document px (0: off). */
    val fillGap: Int = 0,
    val cloneSourceSet: Boolean = false,
    val cloneAllLayers: Boolean = false,
    /** The reference layer's name (fills follow its lines), or null. */
    val referenceLayer: String? = null,
    /** Gradient tool: linear or radial, from the current colour to [gradientSecond]. */
    val gradientKind: Gradients.Kind = Gradients.Kind.Linear,
    val gradientSecond: Int = 0x00FFFFFF,
    /** Motion blur direction in degrees. */
    val motionAngle: Float = 0f,
    /** Adjustments apply to all layers instead of the active one. */
    val adjustAllLayers: Boolean = false,
    /**
     * Debug: whether documents opened from now on use sparse tile layers.
     * Only surfaced in debuggable builds (Actions panel).
     */
    val sparseLayers: Boolean = false,
    /** The shape being edited (placed, not stamped yet), or null. */
    val shapeEditing: ShapeKind? = null,
    val shapeRoundness: Float = 0f,
    /** The text being edited, or null. */
    val textEdit: TextEditUi? = null,
    /** How the next new text will look. */
    val textStyle: TextSpec = TextSpec(),
    val textColorTarget: TextColorTarget = TextColorTarget.Text,
    /** AI background removal: where the tool is (None when closed). */
    val cutOutPhase: DrawingSession.CutOutPhase = DrawingSession.CutOutPhase.None,
    val cutOutModel: com.yume.app.ai.AiModel? = null,
    val cutOutError: String? = null,
    val cutOutNote: String? = null,
    val cutOutSettings: com.yume.app.ai.BgSettings = com.yume.app.ai.BgSettings(),
    val cutOutBrush: Int = 0,
    val cutOutBrushSize: Float = 28f,
    val cutOutMarks: Int = 0
) {
    /** The selected row: a layer or a group. */
    val activeNode: LayerUi? get() = layers.firstOrNull { it.id == activeLayerId }

    val activeLayer: LayerUi? get() = activeNode?.takeIf { !it.isGroup }

    companion object {
        val defaultPalette: List<Int> = listOf(
            0xFF000000.toInt(), 0xFF3F3F46.toInt(), 0xFF7A7A85.toInt(), 0xFFBFBFC7.toInt(),
            0xFFFFFFFF.toInt(), 0xFFF4E3C8.toInt(), 0xFFE9A13B.toInt(), 0xFFD9694A.toInt(),
            0xFFC63A3A.toInt(), 0xFF9B3A6B.toInt(), 0xFF6A4BA8.toInt(), 0xFF3D5AA8.toInt(),
            0xFF2E7FB8.toInt(), 0xFF2FA3A3.toInt(), 0xFF2E9B62.toInt(), 0xFF6FA83C.toInt(),
            0xFFB7B23A.toInt(), 0xFFE0A96D.toInt(), 0xFFB07A56.toInt(), 0xFF6B4B3A.toInt(),
            0xFF1B2A3A.toInt(), 0xFF243B2F.toInt(), 0xFF3B2A3A.toInt(), 0xFF121214.toInt()
        )
    }
}

/**
 * One animation folder on the timeline: its keys (from a frame on, which cel
 * shows; 0 = blank), and its cels, numbered 1.. from the bottom.
 */
data class TimelineTrack(
    val groupId: Long,
    val name: String,
    val keys: List<CelKey>,
    val celNumbers: Map<Long, Int>,
    val visible: Boolean,
    val locked: Boolean,
    /** The selected layer is one of its cels. */
    val active: Boolean = false
) {
    /** The cel shown on [frame] (0 = none). */
    fun celAt(frame: Int): Long {
        var id = 0L
        for (k in keys) {
            if (k.frame > frame) break
            id = k.celId
        }
        return id
    }
}
