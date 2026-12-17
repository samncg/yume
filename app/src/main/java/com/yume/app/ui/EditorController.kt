package com.yume.app.ui

import android.net.Uri
import com.yume.app.data.PresetStore
import com.yume.app.data.ProjectStore
import com.yume.app.engine.BrushLibrary
import kotlinx.coroutines.sync.withLock
import com.yume.app.engine.BrushPreset
import com.yume.app.engine.DrawingEngine
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.History
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Loads a project into a [DrawingSession] and takes care of persistence.
 *
 * Saving always happens off the main thread; the session hands back bitmap
 * references so compression never blocks the render thread for long.
 */
class EditorController(
    private val store: ProjectStore,
    private val presetStore: PresetStore,
    private val projectId: String
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var presetSaveJob: Job? = null

    private val _session = MutableStateFlow<DrawingSession?>(null)
    val session: StateFlow<DrawingSession?> = _session.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var loaded = false
    private var disposed = false
    @Volatile private var finalSaveDone = false
    /** An exit save was already launched, so dispose must not start a second one. */
    @Volatile private var exitSaveStarted = false

    fun load() {
        if (loaded) return
        loaded = true
        scope.launch {
            val project = store.loadProject(projectId)
                ?: store.createProject("Untitled", 2048, 2048, 0xFFFFFFFF.toInt())

            // Sparse documents get a tile cache: layer tiles beyond the budget
            // are evicted to a spill file in the cache directory.
            tileCache = if (com.yume.app.engine.TileStoreConfig.useSparseLayers) {
                com.yume.app.engine.TileCache.open(
                    store.cacheRoot(), project.id,
                    com.yume.app.engine.TileCache.defaultBudget(store.activityManager())
                )
            } else {
                null
            }
            val engine = DrawingEngine(project.width, project.height)
            engine.backgroundColor = project.background
            engine.symmetryX = project.symmetryX
            engine.symmetryY = project.symmetryY
            if (project.symmetryXPos > 0f) engine.symmetryXPos = project.symmetryXPos
            if (project.symmetryYPos > 0f) engine.symmetryYPos = project.symmetryYPos
            engine.loadExtras(project.extras)
            for (data in project.layers) {
                // Hidden layers may arrive without pixels; they reload on demand.
                val layer = engine.newLayer(
                    name = data.name,
                    bitmap = data.bitmap,
                    backingFile = data.file
                )
                layer.opacity = data.opacity
                layer.blend = data.blend
                layer.visible = data.visible
                layer.alphaLock = data.alphaLock
                layer.reference = data.reference
                layer.locked = data.locked
                layer.clipping = data.clipping
                layer.text = data.text
                layer.adoptMask(data.mask, data.maskFile)
                layer.maskEnabled = data.maskEnabled
            }
            // Group ids are reassigned on load, so rebuild them and remap the
            // membership recorded in the manifest.
            val groupIdMap = HashMap<Long, Long>()
            for (saved in project.groups) {
                val group = engine.newGroup(saved.name)
                group.opacity = saved.opacity
                group.blend = saved.blend
                group.visible = saved.visible
                group.locked = saved.locked
                group.expanded = saved.expanded
                groupIdMap[saved.id] = group.id
                // An animation folder: its keys name cels by their place in the layer list.
                if (saved.animated) {
                    group.animated = true
                    group.keys = saved.celKeys
                        .map { (f, i) -> com.yume.app.engine.CelKey(f, engine.layers.getOrNull(i)?.id ?: 0L) }
                        .sortedBy { it.frame }
                }
            }
            project.layers.forEachIndexed { index, data ->
                val layer = engine.layers[index]
                layer.groupId = groupIdMap[data.groupId] ?: 0L
                // Group children take their opacity from the group.
                if (layer.groupId != 0L) layer.opacity = 1f
            }
            // Each animation folder shows its cel for the saved frame.
            engine.applyFrame()
            if (engine.layers.isNotEmpty()) {
                val index = project.activeIndex.coerceIn(0, engine.layers.size - 1)
                engine.selectLayer(engine.layers[index].id)
            }
            // Bases of the journal: the PNG each layer was opened from.
            store.adoptBases(project.id, engine.layers.map { it.id }, project.layers)
            // Crash recovery: replay the journal written by the last autosave.
            var recovered = false
            project.recovery?.let { r ->
                recovered = true
                val ok = runCatching { r.apply(engine) }
                _message.value = if (ok.isSuccess) {
                    "Recovered your work from the last autosave"
                } else {
                    "Recovered your work partially: the autosave journal was damaged"
                }
            }
            engine.compositeAll()

            _session.value = DrawingSession(
                documentId = project.id,
                title = project.name,
                engine = engine,
                history = History()
            ).also { session ->
                val presets = runCatching { presetStore.load() }
                    .getOrDefault(BrushLibrary.defaults)
                session.presets = presets
                session.activePresetId = presets.firstOrNull { it.id == "studio-pen" }?.id
                    ?: presets.first().id
                // Tool settings: the last project's (when they carry over), or
                // the defaults chosen in Settings.
                val custom = com.yume.app.data.Customization
                val carried = custom.toolState
                if (custom.persistToolSettings && carried != null) {
                    session.applyToolState(carried)
                } else {
                    session.applyDefaults(
                        custom.defaultTool, custom.defaultBrush, custom.defaultEraser, custom.defaultSmudge,
                        custom.defaultColor, custom.defaultAssist, custom.defaultFillTolerance,
                        custom.defaultQuickShape
                    )
                }
                session.onPresetsChanged = { list -> schedulePresetSave(list) }
                session.onMessage = { text -> _message.value = text }
                project.recovery?.let { session.nextJournalSlot = it.maxSlot + 1 }
                // Older undo steps spill to the document's cache directory.
                tileCache?.let { c ->
                    session.history.spill = com.yume.app.engine.HistorySpill(java.io.File(c.dir, "history.spill"))
                }
            }

            if (!recovered) {
                _session.value?.engine?.let { e ->
                    store.markLoaded(projectId, e.layers.map { it.id to it.revision })
                }
            }
            // Re-attach the previous session's undo history. It is written with
            // every save and every autosave journal, stamped with the pixel
            // state it belongs to, so it comes back after a crash too.
            runCatching { store.loadHistory(projectId, store.historyStamp(projectId)) }
                .getOrNull()
                ?.takeIf { it.entries.isNotEmpty() }
                ?.let { h ->
                    // The ids the history was saved with -> this session's.
                    val layerIdMap = HashMap<Long, Long>()
                    _session.value?.engine?.layers?.forEachIndexed { i, l ->
                        project.layers.getOrNull(i)?.id?.takeIf { it != 0L }?.let { layerIdMap[it] = l.id }
                    }
                    _session.value?.restoreHistory(h, groupIdMap, layerIdMap)
                }
            // Allocate the dab scratch before the first gesture so the first
            // stroke does not pay for the allocation inside its first frame.
            _session.value?.warmup()
            runCatching { loadReference() }
            _session.value?.let { runCatching { loadPackedSelection(it) } }
        }
    }

    /** This document's tile cache (sparse documents only). */
    private var tileCache: com.yume.app.engine.TileCache? = null
    private var exitSave: kotlinx.coroutines.Deferred<Boolean>? = null

    /** Serialises saves and journal writes (they share the project folder). */
    private val saveMutex = kotlinx.coroutines.sync.Mutex()
    /** A journal write failed: the next autosave writes PNGs instead. */
    @Volatile private var journalBroken = false

    fun save() {
        val session = _session.value ?: return
        scope.launch { saveNow(session) }
    }

    /** Renames the open document and writes the new name right away. */
    fun rename(name: String) {
        val session = _session.value ?: return
        val clean = name.trim().ifEmpty { return }
        session.renameDocument(clean)
        scope.launch {
            runCatching { store.renameProject(projectId, clean) }
            saveNow(session)
        }
    }

    /**
     * Writes a cropped / resized copy of the document as a new project and
     * hands its id to [onDone] (null on failure). The original is not changed.
     */
    fun canvasCopy(newW: Int, newH: Int, scale: Boolean, anchorCenter: Boolean, onDone: (String?) -> Unit) {
        val session = _session.value ?: return
        scope.launch {
            var snap: com.yume.app.engine.DocumentSnapshot? = null
            if (!session.runOnOwner { snap = session.snapshotNow() }) {
                withContext(Dispatchers.Main) { onDone(null) }
                return@launch
            }
            val s = snap!!
            val ox = if (scale || !anchorCenter) 0 else (s.width - newW) / 2
            val oy = if (scale || !anchorCenter) 0 else (s.height - newH) / 2
            val label = if (scale) "resized" else "cropped"
            val id = runCatching {
                store.createCanvasCopy(s, "${s.title} ($label)", newW, newH, scale, ox, oy)
            }.getOrNull()
            withContext(Dispatchers.Main) { onDone(id) }
        }
    }

    /** An upscale in progress (or just finished): progress 0..1, then the new canvas or an error. */
    data class UpscaleProgress(
        val fraction: Float,
        val done: Boolean = false,
        val error: String? = null,
        val resultId: String? = null
    )

    private val _upscale = kotlinx.coroutines.flow.MutableStateFlow<UpscaleProgress?>(null)
    val upscale: kotlinx.coroutines.flow.StateFlow<UpscaleProgress?> = _upscale
    @Volatile private var upscaleCancelled = false

    /**
     * Saves an upscaled copy of the document as a new canvas (this one is
     * not changed). The layers are copied first, so painting on meanwhile
     * does not leak into the copy.
     */
    fun startUpscale(opts: com.yume.app.ai.UpscaleOptions) {
        val session = _session.value ?: return
        if (_upscale.value?.done == false) return
        val f = opts.factor.coerceIn(2, 4)
        upscaleCancelled = false
        _upscale.value = UpscaleProgress(0f)
        scope.launch {
            var snap: com.yume.app.engine.DocumentSnapshot? = null
            val copied = session.runOnOwner {
                val s = session.snapshotNow()
                fun copyOf(st: com.yume.app.engine.TileStore?, mask: Boolean): com.yume.app.engine.TileStore? {
                    st ?: return null
                    return if (st.isSparse) {
                        val dst = if (mask) com.yume.app.engine.TileStoreFactory.mask(s.width, s.height, null, null)
                        else com.yume.app.engine.TileStoreFactory.blank(s.width, s.height)
                        com.yume.app.engine.TileOps.copyTiles(st, dst)
                        dst
                    } else {
                        if (mask) com.yume.app.engine.TileStoreFactory.mask(s.width, s.height, st.copyAll(), null)
                        else com.yume.app.engine.TileStoreFactory.create(s.width, s.height, st.copyAll(), null)
                    }
                }
                snap = s.copy(layers = s.layers.map { it.copy(store = copyOf(it.store, false), maskStore = copyOf(it.maskStore, true)) })
            }
            val s = snap
            if (!copied || s == null) {
                _upscale.value = UpscaleProgress(0f, done = true, error = "The canvas was busy; try again")
                return@launch
            }
            val result = runCatching {
                val modelFile = opts.model?.let { m -> com.yume.app.ai.AiDownloads.storeOrNull()?.file(m) }
                val job = com.yume.app.ai.UpscaleJob(s, opts, modelFile, { upscaleCancelled }) { p ->
                    if (!upscaleCancelled) _upscale.value = UpscaleProgress(p)
                }
                store.createCanvasCopy(
                    s, "${s.title} (${f}x)", s.width * f, s.height * f, true, 0, 0,
                    bandRowsOverride = job.bandRows, fill = job::fill
                )
            }
            com.yume.app.ai.Onnx.closeIdle()
            val id = result.getOrNull()
            _upscale.value = when {
                upscaleCancelled -> null
                id == null -> UpscaleProgress(0f, done = true, error = result.exceptionOrNull()?.let {
                    if (it is OutOfMemoryError) "Not enough memory" else it.message
                } ?: "Upscaling failed")
                else -> UpscaleProgress(1f, done = true, resultId = id)
            }
        }
    }

    fun cancelUpscale() {
        upscaleCancelled = true
    }

    fun clearUpscale() {
        if (_upscale.value?.done != false) _upscale.value = null
    }

    /**
     * Periodic / idle autosave. Sparse documents append only the changed tiles
     * to the crash-recovery journal (Stage 3c); dense documents, or a journal
     * that failed, get a full PNG save as before.
     */
    fun autosave() {
        val session = _session.value ?: return
        scope.launch { runCatching { captureTimelapseFrame(session) } }
        if (!session.engine.compositeIsSparse || journalBroken) {
            save()
            return
        }
        scope.launch {
            saveMutex.withLock {
                var batch: com.yume.app.engine.JournalBatch? = null
                var bigger = false
                var hist: com.yume.app.engine.PersistedHistory? = null
                var protect: Set<Long> = emptySet()
                val saved = store.savedHistoryIds(projectId)
                val ran = session.runOnOwner {
                    batch = session.collectJournal(
                        isNew = { layerId, mask -> store.baseOf(projectId, layerId, mask) == null },
                        maxBytes = JOURNAL_MAX_BYTES
                    )
                    if (batch == null) bigger = true
                    // The undo history of exactly these pixels.
                    else {
                        hist = runCatching { session.historyForDiskNow(saved) }.getOrNull()
                        protect = runCatching { session.fileBackedHistoryIds() }.getOrDefault(emptySet())
                    }
                }
                val b = batch
                if (!ran || b == null) {
                    if (bigger) journalBroken = true
                    return@withLock
                }
                runCatching { store.writeJournal(projectId, b) }.onFailure {
                    // The changes left the stores' journal state: only a full
                    // save can persist them now.
                    journalBroken = true
                    _message.value = "Autosave journal failed (${it.message}); saving in full"
                }.onSuccess {
                    hist?.let { h -> runCatching { store.saveHistory(projectId, h, store.historyStamp(projectId), protect) } }
                }
                hist?.entries?.forEach { e -> e.tiles?.forEach { t -> t.before?.recycle(); t.after?.recycle() } }
            }
            if (journalBroken) saveNow(session)
        }
    }

    /**
     * Leaves the editor only after the document has been written.
     *
     * The render thread owns the engine state, so the snapshot must be taken
     * while it is still alive. Disposing the editor first (which shuts the
     * renderer down) used to make the final save time out and silently drop the
     * last property change (for example a visibility toggle).
     *
     * The save is bounded: if it has not finished after [EXIT_SAVE_TIMEOUT_MS],
     * the editor leaves anyway and [onWarning] is told that the last changes may
     * not have been saved. The write itself is left running on [SaveScope].
     */
    fun saveThen(onWarning: (String) -> Unit = {}, action: () -> Unit) {
        val session = _session.value
        if (session == null) {
            action()
            return
        }
        exitSaveStarted = true
        scope.launch {
            // The picture being written is what the exit waits for; the undo
            // history after it (a huge stroke's crops take seconds at 12K)
            // finishes in the background.
            val pictureSaved = kotlinx.coroutines.CompletableDeferred<Boolean>()
            val save = SaveScope.async {
                runCatching { saveNow(session, pictureSaved) }.isSuccess
                    .also { pictureSaved.complete(it) }
            }
            exitSave = save
            val completed = withTimeoutOrNull(EXIT_SAVE_TIMEOUT_MS) { pictureSaved.await() } ?: false
            finalSaveDone = completed
            withContext(Dispatchers.Main) {
                if (!completed) onWarning("Last changes may not have been saved")
                action()
            }
        }
    }

    private suspend fun saveNow(
        session: DrawingSession,
        pictureSaved: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    ) = saveMutex.withLock {
        saveNowLocked(session, pictureSaved)
    }

    /** Returns true when the whole document reached disk (and its history was written after it). */
    private fun saveNowLocked(
        session: DrawingSession,
        pictureSaved: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    ): Boolean {
        if (com.yume.app.data.Customization.persistToolSettings) {
            runCatching { com.yume.app.data.Customization.saveToolState(session.toolStateJson()) }
        }
        // Undo history is read from the render thread: take it before the
        // (possibly long, at 8K) layer writes, while the editor is certainly
        // alive; written after the document.
        var historyToSave: com.yume.app.engine.PersistedHistory? = null
        var protectIds: Set<Long> = emptySet()
        val savedIds = store.savedHistoryIds(projectId)
        // Take the pending journal changes in the same owner turn as the
        // snapshot: a change made after it stays pending for the next autosave.
        var snapshot: com.yume.app.engine.DocumentSnapshot? = null
        var taken: List<Pair<com.yume.app.engine.SparseTileStore, Pair<Set<Long>, Boolean>>> = emptyList()
        if (!session.runOnOwner {
                taken = session.journalTakeAll()
                snapshot = session.snapshotNow()
                // The undo history of exactly this snapshot.
                historyToSave = runCatching { session.historyForDiskNow(savedIds) }.getOrNull()
                protectIds = runCatching { session.fileBackedHistoryIds() }.getOrDefault(emptySet())
            }
        ) return false
        val snap = snapshot ?: return false
        val saved = runCatching { store.saveProject(projectId, snap) }.isSuccess
        pictureSaved?.complete(saved && store.lastSaveComplete)
        if (saved && store.lastSaveComplete) {
            journalBroken = false
        } else {
            // Some pixels did not reach a PNG: keep them pending.
            session.runOnOwner { for ((st, t) in taken) st.journalRestore(t) }
        }
        store.saveWarning?.let {
            store.saveWarning = null
            _message.value = it
        }
        tileCache?.lastError?.let {
            tileCache?.lastError = null
            _message.value = it
        }
        val complete = saved && store.lastSaveComplete
        var historySaved = historyToSave == null
        historyToSave?.let { history ->
            historySaved = runCatching { if (saved) store.saveHistory(projectId, history, store.historyStamp(projectId), protectIds) }.isSuccess && saved
            // The crops were copies for this write.
            history.entries.forEach { e -> e.tiles?.forEach { t -> t.before?.recycle(); t.after?.recycle() } }
        }
        // Keep memory bounded on big documents: flush hidden layers to disk once
        // the document is safely written. They reload if they become visible.
        val budget = Runtime.getRuntime().maxMemory() / 5
        runCatching {
            session.sweepMemoryBlocking(budget) { layer ->
                val pixels = layer.tiles.sharedBitmap() ?: return@sweepMemoryBlocking null
                runCatching {
                    store.writeLayerCache(projectId, layer.id, pixels)
                }.getOrNull()
            }
        }
        return complete && historySaved
    }

    /**
     * Writes the whole project as a `.yume` file: a full save first (pixels,
     * undo history, guides and symmetry reach the project folder and the
     * crash journal is folded in), then the folder is packed with the
     * selection, all under the save lock so no autosave changes a file while
     * it is read.
     */
    private suspend fun writeYume(session: DrawingSession, out: java.io.OutputStream): Boolean = saveMutex.withLock {
        if (!saveNowLocked(session)) return@withLock false
        var selection: android.graphics.Region? = null
        session.runOnOwner { selection = session.engine.selection?.let { android.graphics.Region(it) } }
        val extra = selection?.let { mapOf(com.yume.app.data.YumeFile.SELECTION to selectionJson(it).toByteArray()) } ?: emptyMap()
        store.backupProject(projectId, out, extra)
    }

    /** Restores the selection a `.yume` file carried (once: the file is removed). */
    private fun loadPackedSelection(session: DrawingSession) {
        val f = java.io.File(store.projectDir(projectId), com.yume.app.data.YumeFile.SELECTION)
        if (!f.exists()) return
        val region = runCatching { selectionFromJson(f.readText()) }.getOrNull()
        f.delete()
        if (region != null && !region.isEmpty) session.post {
            session.engine.setSelection(region)
            session.requestState()
        }
    }

    private fun schedulePresetSave(presets: List<BrushPreset>) {
        presetSaveJob?.cancel()
        presetSaveJob = scope.launch {
            delay(700)
            runCatching { presetStore.save(presets) }
        }
    }

    private val _share = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Uri, String>>(extraBufferCapacity = 1)
    /** A file ready for the share sheet: its URI and MIME type. */
    val shareRequests: kotlinx.coroutines.flow.SharedFlow<Pair<Uri, String>> = _share

    private val _busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** An export is running (the UI shows progress and disables the buttons). */
    val exporting: kotlinx.coroutines.flow.StateFlow<Boolean> = _busy

    private suspend fun writeFormat(session: com.yume.app.engine.DrawingSession, format: com.yume.app.data.ExportFormat, out: java.io.OutputStream): Boolean =
        when (format) {
            com.yume.app.data.ExportFormat.Yume -> writeYume(session, out)
            com.yume.app.data.ExportFormat.Png -> com.yume.app.data.Exporter.writePng(session, out)
            com.yume.app.data.ExportFormat.Jpeg, com.yume.app.data.ExportFormat.Webp ->
                com.yume.app.data.Exporter.writeRaster(session, format, out)
            com.yume.app.data.ExportFormat.Pdf -> com.yume.app.data.Exporter.writePdf(session, out)
            com.yume.app.data.ExportFormat.Psd -> {
                val scratch = java.io.File(store.cacheRoot(), "exports").apply { mkdirs() }
                com.yume.app.data.Psd.write(session, out, scratch)
            }
            com.yume.app.data.ExportFormat.Ora -> {
                // OpenRaster packs the saved layer files: save first.
                runCatching { saveNow(session) }
                val scratch = java.io.File(store.cacheRoot(), "exports").apply { mkdirs() }
                com.yume.app.data.Exporter.writeOra(session, store.projectDir(projectId), out, scratch)
            }
            com.yume.app.data.ExportFormat.AnimGif, com.yume.app.data.ExportFormat.AnimMp4,
            com.yume.app.data.ExportFormat.AnimWebp, com.yume.app.data.ExportFormat.AnimPngs,
            com.yume.app.data.ExportFormat.AnimApng, com.yume.app.data.ExportFormat.AnimSheet -> {
                val scratch = java.io.File(store.cacheRoot(), "exports").apply { mkdirs() }
                val engine = session.engine
                val range = if (exportRangeOnly.value && engine.hasPlayRange) engine.playRange() else null
                val sound = engine.audioFile?.takeIf { !engine.audioMuted }?.let { audioFile(it) }
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.yume.app.data.AnimationExport.write(session, format, out, scratch, range, sound)
                }
            }
            com.yume.app.data.ExportFormat.Timelapse -> {
                val tmp = java.io.File(store.cacheRoot(), "exports/timelapse-tmp.mp4").apply { parentFile?.mkdirs() }
                val ok = com.yume.app.data.Exporter.encodeTimelapse(timelapseDir(), tmp)
                if (ok) tmp.inputStream().use { it.copyTo(out) }
                tmp.delete()
                ok
            }
        }

    /** Animation exports cover only the play range (when one is set). */
    val exportRangeOnly = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** The document's sound file, by the name the document keeps. */
    fun audioFile(name: String): java.io.File = java.io.File(store.projectDir(projectId), name)

    /**
     * Copies the sound at [uri] into the document (replacing any it had) and
     * gives it to the animation; false when it cannot be read as sound.
     */
    suspend fun importAudio(uri: Uri): Boolean = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val session = _session.value ?: return@withContext false
        val display = store.displayName(uri) ?: "Sound"
        val ext = display.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 && it.all { ch -> ch.isLetterOrDigit() } } ?: "audio"
        val dir = store.projectDir(projectId)
        val name = "sound_${System.currentTimeMillis()}.$ext"
        val target = java.io.File(dir, name)
        val copied = runCatching { store.openInput(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } != null }.getOrDefault(false)
        if (!copied || com.yume.app.data.AnimationAudio.durationMs(target) <= 0L) {
            target.delete()
            return@withContext false
        }
        // The old sound goes once the new one is in place.
        val old = session.engine.audioFile
        session.setAudio(name, display.substringBeforeLast('.'))
        if (old != null && old != name) java.io.File(dir, old).delete()
        true
    }

    /** Takes the sound off the animation and deletes its file. */
    fun removeAudio() {
        val session = _session.value ?: return
        val old = session.engine.audioFile ?: return
        session.setAudio(null, null)
        java.io.File(store.projectDir(projectId), old).delete()
    }

    private fun exportName(format: com.yume.app.data.ExportFormat): String {
        val safe = (_session.value?.title ?: "Yume").replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Yume" }
        return "$safe.${format.ext}"
    }

    fun suggestedName(format: com.yume.app.data.ExportFormat): String = exportName(format)

    /** Writes the document in [format] to a file the user chose. */
    fun exportTo(format: com.yume.app.data.ExportFormat, uri: Uri) {
        val session = _session.value ?: return
        if (_busy.value) return
        com.yume.app.data.Exporter.progress = -1f
        _busy.value = true
        scope.launch {
            val ok = runCatching { store.openOutput(uri)?.use { writeFormat(session, format, it) } ?: false }.getOrDefault(false)
            _busy.value = false
            _message.value = if (ok) "Exported ${format.label}" else exportFailure(format)
        }
    }

    /** Writes the document in [format] to cache and hands it to the share sheet. */
    fun exportShare(format: com.yume.app.data.ExportFormat) {
        val session = _session.value ?: return
        if (_busy.value) return
        com.yume.app.data.Exporter.progress = -1f
        _busy.value = true
        scope.launch {
            val dir = java.io.File(store.cacheRoot(), "exports").apply { mkdirs() }
            // Old shares are no longer needed once a new one is made.
            dir.listFiles()?.forEach { if (it.name != "timelapse-tmp.mp4" && it.name != "animation-tmp.mp4") it.delete() }
            val file = java.io.File(dir, exportName(format))
            val ok = runCatching { java.io.FileOutputStream(file).use { writeFormat(session, format, it) } }.getOrDefault(false)
            _busy.value = false
            if (ok) _share.tryEmit(store.shareUri(file) to format.mime)
            else _message.value = exportFailure(format)
        }
    }

    private fun exportFailure(format: com.yume.app.data.ExportFormat): String =
        if (format == com.yume.app.data.ExportFormat.Timelapse && (timelapseDir().list()?.isEmpty() != false))
            "No timelapse yet: it records as you paint"
        else "Export failed"

    // ------------------------------------------------------------ timelapse

    private fun timelapseDir() = java.io.File(store.projectDir(projectId), "timelapse").apply { mkdirs() }
    private var lastTimelapseStrokes = -1L

    /**
     * Records one small frame (at most 1280 px) of the canvas for the
     * timelapse, after an edit has settled. Taken from the composite at
     * reduced size, so an 8K document costs the same as a small one. Frames
     * thin out as a document grows so the video stays watchable.
     */
    private fun captureTimelapseFrame(session: com.yume.app.engine.DrawingSession) {
        val strokes = session.engine.strokeCount
        if (strokes == lastTimelapseStrokes) return
        val dir = timelapseDir()
        val count = dir.list()?.size ?: 0
        val every = 1 + count / 900
        if (lastTimelapseStrokes >= 0 && strokes - lastTimelapseStrokes < every) return
        lastTimelapseStrokes = strokes
        var frame: android.graphics.Bitmap? = null
        session.runOnOwner { frame = session.engine.compositeThumb(1280) }
        val f = frame ?: return
        runCatching {
            java.io.File(dir, String.format(java.util.Locale.ROOT, "f%07d.jpg", count)).outputStream().use {
                f.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it)
            }
        }
        f.recycle()
    }

    fun export() {
        val session = _session.value ?: return
        if (_busy.value) return
        com.yume.app.data.Exporter.progress = -1f
        _busy.value = true
        scope.launch {
            try {
                exportToGallery(session)
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun exportToGallery(session: com.yume.app.engine.DrawingSession) {
        run {
            if (session.engine.compositeIsSparse) {
                // Stage 3c: no canvas-sized bitmap; rows stream from the tiles.
                val uri = runCatching {
                    store.exportPngStream(session.title) { out -> session.exportBandedTo(out) }
                }.getOrNull()
                _message.value = if (uri != null) "Exported to Pictures/Yume" else "Export failed"
                return
            }
            val flat = session.flattenBlocking()
            if (flat == null) {
                _message.value = "Export failed"
                return
            }
            val uri = runCatching { store.exportPng(flat, session.title) }.getOrNull()
            flat.recycle()
            _message.value = if (uri != null) {
                "Exported to Pictures/Yume"
            } else {
                "Export failed"
            }
        }
    }

    private val _reference = kotlinx.coroutines.flow.MutableStateFlow<android.graphics.Bitmap?>(null)
    /** The project's reference picture (floating window), or null. */
    val reference: kotlinx.coroutines.flow.StateFlow<android.graphics.Bitmap?> = _reference

    private fun referenceFile() = java.io.File(store.projectDir(projectId), "reference.png")

    private fun loadReference() {
        val f = referenceFile()
        if (f.exists()) _reference.value = store.decodeScaled(f.absolutePath, 2048)
    }

    /** Sets the reference picture from an image the user picked (kept with the project). */
    fun setReference(uri: Uri) {
        scope.launch {
            val full = store.decodeUri(uri)
            if (full == null) {
                _message.value = "Could not read that image"
                return@launch
            }
            val scale = minOf(1f, 2048f / maxOf(full.width, full.height))
            val bmp = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true
                ).also { if (it !== full) full.recycle() }
            } else full
            runCatching {
                val tmp = java.io.File(referenceFile().path + ".tmp")
                tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                tmp.renameTo(referenceFile())
            }
            _reference.value = bmp
        }
    }

    fun clearReference() {
        _reference.value = null
        scope.launch { runCatching { referenceFile().delete() } }
    }

    fun importImage(uri: Uri) {
        val session = _session.value ?: return
        scope.launch {
            val bitmap = store.decodeUri(uri)
            if (bitmap == null) {
                _message.value = "Could not read that image"
                return@launch
            }
            session.addImageLayer(bitmap, "Image")
            _message.value = "Image added as a new layer"
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        val session = _session.value
        val cache = tileCache
        tileCache = null
        if (session != null && !finalSaveDone && !exitSaveStarted) {
            // Detached from this controller's scope so the final save survives.
            // The tile cache is only deleted once that save has read every tile.
            SaveScope.launch {
                runCatching { saveNow(session) }
                cache?.close()
            }
        } else if (cache != null) {
            val pending = exitSave
            SaveScope.launch {
                runCatching { pending?.await() }
                cache.close()
            }
        }
        scope.cancel()
    }

    private companion object {
        /** Bound on the save performed while leaving, so exit cannot hang. */
        const val EXIT_SAVE_TIMEOUT_MS = 3_000L
        /** Larger journal batches (a big import) fall back to a full save. */
        const val JOURNAL_MAX_BYTES = 96L * 1024L * 1024L
        val SaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** A selection as the rectangles of its region: {"rects": [[l, t, r, b], …]}. */
internal fun selectionJson(region: android.graphics.Region): String {
    val rects = org.json.JSONArray()
    val it = android.graphics.RegionIterator(region)
    val r = android.graphics.Rect()
    while (it.next(r)) rects.put(org.json.JSONArray().put(r.left).put(r.top).put(r.right).put(r.bottom))
    return org.json.JSONObject().put("rects", rects).toString()
}

/** The region [selectionJson] wrote. */
internal fun selectionFromJson(json: String): android.graphics.Region {
    val region = android.graphics.Region()
    val rects = org.json.JSONObject(json).optJSONArray("rects") ?: return region
    for (i in 0 until rects.length()) {
        val a = rects.optJSONArray(i) ?: continue
        region.op(a.optInt(0), a.optInt(1), a.optInt(2), a.optInt(3), android.graphics.Region.Op.UNION)
    }
    return region
}
