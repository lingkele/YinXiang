package app.yinxiang.darkroom

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class Phase { Starting, Opening, Idle, Rendering, Exporting, Failed }

/** Transcode/placeholder names such as `28535.jpg` or `1000000246` that carry no real meaning. */
private val DEGRADED_NAME = Regex("^\\d+(\\.(jpe?g|png|webp|heic|heif))?$", RegexOption.IGNORE_CASE)

private fun isDegradedName(s: String?): Boolean = s.isNullOrBlank() || DEGRADED_NAME.matches(s)

data class ExportResult(
    val uri: Uri,
    val width: Int,
    val height: Int,
    val tier: String,
    val elapsedMs: Double,
    val degraded: Boolean,
)

data class EditorUi(
    val engine: String = "",
    val phase: Phase = Phase.Starting,
    val film: Stock = FILMS[1],
    val paper: Stock = PAPERS[1],
    val sourceLabel: String = "",
    val sourceDims: String = "",
    val preview: android.graphics.Bitmap? = null,
    val info: String = "",
    /** Shown in the preview area (not only in the debug overlay) when no frame can be produced. */
    val previewError: String = "",
    val progress: Float = 0f,
    val progressStage: String = "",
    val lastExport: ExportResult? = null,
    val notice: String = "",
    /** Engine schema once created; panel controls read ranges/defaults/live from it. */
    val schema: ParamSchema? = null,
    /** Current parameter values (optimistic on edit, reconciled from engine replies). */
    val params: Map<String, Any> = emptyMap(),
    /** Parameter keys the user changed away from their default (persisted). */
    val overridden: Set<String> = emptySet(),
    val showDebug: Boolean = false,
    val debug: String = "",
    /** Committed output geometry (crop / turns / flips / straighten). */
    val geometry: Geometry = Geometry(),
    /** True while the crop overlay is being edited (engine previews the full frame). */
    val cropMode: Boolean = false,
    /** In-progress crop geometry while [cropMode] is true. */
    val cropDraft: Geometry = Geometry(),
    /** Geometry that produced the current [preview] bitmap (null until first render). */
    val previewGeom: Geometry? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** True while the user holds the A/B compare button. */
    val compareActive: Boolean = false,
    /** Unprocessed source rendered with the current geometry, matching [preview] pixels. */
    val originalBmp: android.graphics.Bitmap? = null,
)

private sealed interface SourceSpec {
    data class Photo(val uri: Uri, val label: String) : SourceSpec
    data object Scene : SourceSpec
}

private sealed interface RenderOutcome {
    data class Ok(
        val tier: String,
        val bmp: android.graphics.Bitmap,
        val width: Int,
        val height: Int,
        val elapsedMs: Double,
        val reprint: Boolean,
        val totalMs: Double,
        val degraded: Boolean,
        val setMs: Double = 0.0,
    ) : RenderOutcome

    data class Failed(val message: String, val deviceLost: Boolean, val setMs: Double = 0.0) : RenderOutcome
    data object Cancelled : RenderOutcome
}

private data class LiveRequest(
    val gen: Int,
    val delta: Map<String, Any>,
    val retries: Int,
    val renderOnly: Boolean,
)

/**
 * Session base delta: sRGB-encoded input and output (engine defaults to
 * ProPhoto RGB), product defaults (Camera Exp. Comp. moves the finished
 * print), and the user's saved parameter overrides.
 */
fun baseDelta(
    film: Stock,
    paper: Stock,
    overrides: Map<String, Any> = emptyMap(),
    geometry: Geometry = Geometry(),
): String {
    val o = JSONObject()
    o.put("film_stock", film.id)
    o.put("print_stock", paper.id)
    // Slides are already positives: skip negative-to-paper printing (desktop policy).
    o.put("scan_film", isReversalFilm(film.id))
    o.put("product_defaults", true)
    o.put("input_color_space", "sRGB")
    o.put("input_cctf_decoding", true)
    o.put("output_color_space", "sRGB")
    o.put("output_cctf_encoding", true)
    o.put("auto_exposure", true)
    o.put("preview_long_edge", 1280)
    for ((k, v) in overrides) {
        when (v) {
            is Boolean, is Int, is Double, is String -> o.put(k, v)
            is Long -> o.put(k, v.toInt())
            is Float -> o.put(k, v.toDouble())
            else -> {}
        }
    }
    for ((k, v) in geometry.engineDelta()) o.put(k, v)
    return o.toString()
}

private fun fmtMs(v: Double): String = "%.0f".format(v)

private fun isCancelledError(err: String): Boolean =
    err.contains("(-7)") || err.contains("cancelled", ignoreCase = true)

private fun isDeviceLostError(err: String): Boolean =
    err.contains("device was lost", ignoreCase = true) || err.contains("DEVICE_LOST", ignoreCase = true)

private fun editable(phase: Phase): Boolean = phase == Phase.Idle || phase == Phase.Rendering

/** Snapshot of everything undo/redo restores: stocks, parameter overrides and geometry. */
private data class EditState(
    val filmId: String,
    val paperId: String,
    val overrides: Map<String, Any>,
    val geometry: Geometry,
)

/**
 * Owns the native engine, the editing session and the parameter state.
 *
 * Threading: every JNI call that touches a session (open / setParams / render /
 * close / create / destroy) runs on the dedicated single render thread
 * ([renderCtx]); decode and disk IO run on Dispatchers.IO; only progress
 * polling and nativeCancel are called from other threads.
 *
 * Live scheduling: UI edits land in a coalescing pending delta (latest value
 * per key wins). The pump applies one snapshot per live render; while a render
 * is in flight newer edits keep accumulating and are dispatched right after it
 * completes — the in-flight live render is NOT cancelled on every slider tick
 * (a ~100 ms render would otherwise never finish during a drag). Exports are
 * exclusive.
 */
class EditorController(private val app: Context) {
    private val prefs = EditPrefs(app)

    private val _ui = MutableStateFlow(
        EditorUi(
            film = FILMS.firstOrNull { it.id == prefs.loadFilm() } ?: FILMS[1],
            paper = PAPERS.firstOrNull { it.id == prefs.loadPaper() } ?: PAPERS[1],
            showDebug = prefs.showDebug,
            geometry = prefs.loadGeometry(),
            cropDraft = prefs.loadGeometry(),
        )
    )
    val ui: StateFlow<EditorUi> = _ui.asStateFlow()

    private val renderExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "spk-render").apply { isDaemon = true }
    }
    private val renderCtx = renderExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var sessionId = 0
    @Volatile private var resDir = ""
    @Volatile private var source: SourceSpec? = null
    @Volatile private var sourceRgba: Imaging.Decoded? = null
    @Volatile private var sourceThumb: Imaging.Thumb? = null
    @Volatile private var lastOpenMs = 0.0
    private var renderSeq = 0
    private val sourceGen = AtomicInteger(0)
    private var pumpJob: Job? = null
    private var started = false
    private var released = false
    private var pendingOpen: SourceSpec? = null

    // ---- parameter overrides (user intent, persisted) --------------------

    private val overrideLock = Any()
    @Volatile private var overrides: Map<String, Any> = emptyMap()

    // ---- undo / redo -----------------------------------------------------

    private val historyLock = Any()
    private val undoStack = ArrayDeque<EditState>()
    private val redoStack = ArrayDeque<EditState>()
    private var editBase: EditState? = null
    private var cropBaseState: EditState? = null
    private val MAX_HISTORY = 64

    // ---- A/B original cache ---------------------------------------------

    @Volatile private var origKey: String = ""
    @Volatile private var compareGen = 0

    // ---- live coalescing slot -------------------------------------------

    private val pendingLock = Any()
    private val pendingDelta = LinkedHashMap<String, Any>()
    private var pendingRenderOnly = false
    private var pendingRetries = 0
    private var pendingGen = 0
    private val liveWake = Channel<Unit>(Channel.CONFLATED)

    // ---- lifecycle -------------------------------------------------------

    fun start() {
        if (started) return
        started = true
        scope.launch {
            _ui.update { it.copy(engine = "正在准备引擎…") }
            var dir: String? = null
            withContext(Dispatchers.IO) {
                try {
                    val d = ensureResources(app)
                    val created = JSONObject(NativeEngine.nativeCreate(d))
                    if (!created.optBoolean("ok")) {
                        _ui.update {
                            it.copy(engine = "引擎启动失败：" + created.optString("error"), phase = Phase.Failed)
                        }
                        return@withContext
                    }
                    val caps = created.optJSONObject("capabilities")
                    val gpu = caps?.optJSONObject("backend")?.optString("gpu")
                        ?.takeIf { s -> s.isNotEmpty() } ?: "?"
                    val unsupported = ParamSchema.unsupportedFrom(caps)
                    val schema = try {
                        ParamSchema.parse(NativeEngine.nativeSchema(), unsupported)
                    } catch (t: Throwable) {
                        ParamSchema(emptyList(), unsupported.toSet())
                    }
                    val defaults = LinkedHashMap<String, Any>()
                    for (spec in schema.fields) defaults[spec.name] = spec.default
                    synchronized(overrideLock) { overrides = prefs.loadOverrides(schema) }
                    val ov = overrides
                    defaults.putAll(ov)
                    val liveCount = schema.fields.count { it.live && !it.name.startsWith("strip") }
                    _ui.update {
                        it.copy(
                            engine = "GPU: $gpu · schema ${schema.fields.size} 项 · 实时参数 $liveCount 项",
                            schema = schema,
                            params = defaults,
                            overridden = ov.keys.toSet(),
                        )
                    }
                    dir = d
                } catch (t: Throwable) {
                    _ui.update {
                        it.copy(engine = "引擎异常：" + (t.message ?: t.javaClass.simpleName), phase = Phase.Failed)
                    }
                }
            }
            val readyDir = dir ?: return@launch
            resDir = readyDir
            startLivePump()
            val queued = pendingOpen
            pendingOpen = null
            when {
                queued != null -> openSource(queued)
                else -> {
                    val saved = prefs.loadSource()
                    val uri = saved?.uri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    when {
                        saved == null -> openSource(SourceSpec.Scene, resetEdits = false)
                        saved.kind == "photo" && uri != null ->
                            openSource(
                                SourceSpec.Photo(uri, saved.label ?: "照片"),
                                fallbackScene = true, resetEdits = false
                            )
                        else -> openSource(SourceSpec.Scene, resetEdits = false)
                    }
                }
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        clearPending()
        scope.launch {
            withContext(renderCtx) {
                if (sessionId != 0) {
                    runCatching { NativeEngine.nativeClose(sessionId) }
                    sessionId = 0
                }
                runCatching { NativeEngine.nativeDestroy() }
            }
            scope.cancel()
            renderCtx.close()
        }
    }

    // ---- user intents: stock / params -----------------------------------

    fun selectFilm(stock: Stock) {
        val cur = _ui.value
        if (cur.film.id == stock.id) return
        if (!editable(cur.phase) || cur.cropMode) return
        val before = captureState()
        val paper = pairedPaper(stock.id, cur.paper)
        _ui.update { it.copy(film = stock, paper = paper, info = "渲染中…", notice = "") }
        prefs.saveFilmPaper(stock.id, paper.id)
        val delta = LinkedHashMap<String, Any>()
        delta["film_stock"] = stock.id
        delta["scan_film"] = isReversalFilm(stock.id)
        if (paper.id != cur.paper.id) delta["print_stock"] = paper.id
        enqueueLive(delta)
        pushSnapshot(before)
    }

    fun selectPaper(stock: Stock) {
        val cur = _ui.value
        if (cur.paper.id == stock.id) return
        if (!editable(cur.phase) || cur.cropMode) return
        val before = captureState()
        _ui.update { it.copy(paper = stock, info = "渲染中…", notice = "") }
        prefs.saveFilmPaper(cur.film.id, stock.id)
        enqueueLive(mapOf("print_stock" to stock.id))
        pushSnapshot(before)
    }

    /** Slider drag tick: optimistic value; LIVE params dispatch immediately (coalesced). */
    fun previewParam(name: String, raw: Any) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val schema = cur.schema ?: return
        val spec = schema.byName[name] ?: return
        if (!schema.isSupported(spec)) return
        val v = normalizeValue(spec, raw) ?: return
        recordOverride(spec, v)
        _ui.update { st ->
            val p = LinkedHashMap(st.params)
            p[name] = v
            st.copy(params = p, notice = "")
        }
        if (spec.live) enqueueLive(mapOf(name to v))
    }

    /** Committed change (toggle, slider release): non-LIVE params rebuild the pipeline. */
    fun commitParam(name: String, raw: Any) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val schema = cur.schema ?: return
        val spec = schema.byName[name] ?: return
        if (!schema.isSupported(spec)) return
        val v = normalizeValue(spec, raw) ?: return
        beginEdit()
        recordOverride(spec, v)
        _ui.update { st ->
            val p = LinkedHashMap(st.params)
            p[name] = v
            st.copy(params = p, notice = "")
        }
        persistOverrides()
        if (!spec.live) enqueueLive(mapOf(name to v))
        commitEdit()
    }

    /** Marks the start of one user gesture (slider drag) so undo snapshots the pre-drag state. */
    fun beginEdit() {
        if (editBase == null) editBase = captureState()
    }

    private fun commitEdit() {
        val base = editBase ?: return
        editBase = null
        if (base != captureState()) pushSnapshot(base)
    }

    /** Resets the given keys to their schema defaults (only those the user overrode). */
    fun resetParams(names: List<String>) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val schema = cur.schema ?: return
        val ov = overrides
        val delta = LinkedHashMap<String, Any>()
        for (n in names) {
            if (!ov.containsKey(n)) continue
            val spec = schema.byName[n] ?: continue
            delta[n] = spec.default
        }
        if (delta.isEmpty()) return
        val before = captureState()
        synchronized(overrideLock) {
            val m = LinkedHashMap(overrides)
            for (k in delta.keys) m.remove(k)
            overrides = m
            _ui.update { st ->
                val p = LinkedHashMap(st.params)
                for ((k, v) in delta) p[k] = v
                st.copy(params = p, overridden = m.keys.toSet(), notice = "")
            }
        }
        persistOverrides()
        enqueueLive(delta)
        pushSnapshot(before)
    }

    /** Back to default film/paper, default parameters and default geometry. */
    fun resetAll() {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val schema = cur.schema ?: return
        val before = captureState()
        val film = FILMS[1]
        val paper = PAPERS[1]
        val delta = LinkedHashMap<String, Any>()
        for (n in overrides.keys) {
            val spec = schema.byName[n] ?: continue
            delta[n] = spec.default
        }
        if (cur.film.id != film.id) {
            delta["film_stock"] = film.id
            delta["scan_film"] = false
        }
        if (cur.paper.id != paper.id) delta["print_stock"] = paper.id
        val resetGeom = cur.geometry != Geometry()
        if (resetGeom) delta.putAll(Geometry().engineDelta())
        synchronized(overrideLock) { overrides = emptyMap() }
        prefs.saveFilmPaper(film.id, paper.id)
        persistOverrides()
        if (resetGeom) prefs.saveGeometry(Geometry())
        _ui.update { st ->
            val p = LinkedHashMap(st.params)
            for ((k, v) in delta) if (!k.endsWith("_stock") && !k.startsWith("geometry_")) p[k] = v
            st.copy(
                film = film, paper = paper, params = p, overridden = emptySet(),
                geometry = Geometry(), notice = "",
            )
        }
        if (resetGeom) originalBmpInvalidated()
        if (delta.isNotEmpty()) enqueueLive(delta)
        if (before != captureState()) pushSnapshot(before)
    }

    fun setShowDebug(v: Boolean) {
        prefs.showDebug = v
        _ui.update { it.copy(showDebug = v) }
    }

    private fun recordOverride(spec: ParamSpec, v: Any) {
        synchronized(overrideLock) {
            val m = LinkedHashMap(overrides)
            if (valuesEqual(v, spec.default)) m.remove(spec.name) else m[spec.name] = v
            overrides = m
            _ui.update { it.copy(overridden = m.keys.toSet()) }
        }
    }

    private fun persistOverrides() {
        prefs.saveOverrides(overrides)
    }

    // ---- geometry: crop / quarter turns / flips / straighten -------------

    private fun previewGeom(st: EditorUi = _ui.value): Geometry =
        if (st.cropMode) {
            st.cropDraft.copy(cropX = 0.0, cropY = 0.0, cropW = 1.0, cropH = 1.0, rotationDeg = 0.0).clamped()
        } else st.geometry

    fun enterCrop() {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode || cur.preview == null) return
        clearCompare()
        cropBaseState = captureState()
        val draft = cur.geometry.clamped()
        _ui.update {
            it.copy(
                cropMode = true, cropDraft = draft, info = "裁剪中…", notice = "", debug = ""
            )
        }
        enqueueLive(previewGeom(_ui.value).engineDelta())
    }

    /** Updates the draft crop rect; source-normalized coordinates, overlay only (no render). */
    fun cropSetRect(r: CropRect) {
        val cur = _ui.value
        if (!cur.cropMode) return
        val g = cur.cropDraft.withCrop(r)
        if (g == cur.cropDraft) return
        _ui.update { if (it.cropMode) it.copy(cropDraft = g) else it }
    }

    /** Applies an aspect-ratio preset to the draft crop, centered in the displayed frame. */
    fun cropSetAspect(aspect: Double?) {
        val cur = _ui.value
        if (!cur.cropMode || aspect == null) return
        val bmp = cur.preview ?: return
        if (cur.previewGeom?.matchesCropPreview(cur.cropDraft) != true) return
        val g = cur.cropDraft.withDisplayAspect(aspect, bmp.width.toDouble(), bmp.height.toDouble())
        if (g == cur.cropDraft) return
        _ui.update { if (it.cropMode) it.copy(cropDraft = g) else it }
    }

    fun cropRotate(delta: Int) {
        val cur = _ui.value
        if (!cur.cropMode) return
        val d = cur.cropDraft.copy(quarterTurns = cur.cropDraft.quarterTurns + delta).clamped()
        _ui.update { if (it.cropMode) it.copy(cropDraft = d) else it }
        originalBmpInvalidated()
        enqueueLive(previewGeom(_ui.value).engineDelta())
    }

    fun cropFlip(horizontal: Boolean) {
        val cur = _ui.value
        if (!cur.cropMode) return
        val d = if (horizontal) cur.cropDraft.copy(flipH = !cur.cropDraft.flipH)
        else cur.cropDraft.copy(flipV = !cur.cropDraft.flipV)
        _ui.update { if (it.cropMode) it.copy(cropDraft = d) else it }
        originalBmpInvalidated()
        enqueueLive(previewGeom(_ui.value).engineDelta())
    }

    fun cropApply() {
        val cur = _ui.value
        if (!cur.cropMode) return
        val draft = cur.cropDraft.clamped()
        val base = cropBaseState ?: captureState()
        cropBaseState = null
        val changed = draft != cur.geometry
        _ui.update {
            it.copy(
                cropMode = false, cropDraft = draft,
                geometry = if (changed) draft else it.geometry,
                info = "渲染中…", notice = "", debug = "",
            )
        }
        if (changed) {
            prefs.saveGeometry(draft)
            pushSnapshot(base)
        }
        originalBmpInvalidated()
        enqueueLive(draft.engineDelta())
    }

    fun cropCancel() {
        val cur = _ui.value
        if (!cur.cropMode) return
        cropBaseState = null
        _ui.update { it.copy(cropMode = false, cropDraft = cur.geometry, info = "渲染中…", debug = "") }
        originalBmpInvalidated()
        enqueueLive(cur.geometry.engineDelta())
    }

    fun rotateQuarter(delta: Int) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        applyGeometry(cur.geometry.copy(quarterTurns = cur.geometry.quarterTurns + delta).clamped())
    }

    fun toggleFlip(horizontal: Boolean) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val g = if (horizontal) cur.geometry.copy(flipH = !cur.geometry.flipH)
        else cur.geometry.copy(flipV = !cur.geometry.flipV)
        applyGeometry(g)
    }

    /** Straighten drag tick (UI clockwise-positive degrees); commit renders. */
    fun previewStraighten(uiDeg: Double) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        if (editBase == null) editBase = captureState()
        val g = cur.geometry.copy(rotationDeg = -uiDeg).clamped()
        _ui.update { it.copy(geometry = g, notice = "") }
    }

    fun commitStraighten(uiDeg: Double) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        beginEdit()
        val g = cur.geometry.copy(rotationDeg = -uiDeg).clamped()
        _ui.update { it.copy(geometry = g, notice = "", info = "渲染中…", debug = "") }
        prefs.saveGeometry(g)
        originalBmpInvalidated()
        enqueueLive(g.engineDelta())
        commitEdit()
    }

    fun resetGeometry() {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        if (cur.geometry == Geometry()) return
        applyGeometry(Geometry())
    }

    private fun applyGeometry(g: Geometry) {
        val cur = _ui.value
        if (g == cur.geometry) return
        val before = captureState()
        _ui.update { it.copy(geometry = g, notice = "", info = "渲染中…", debug = "") }
        prefs.saveGeometry(g)
        originalBmpInvalidated()
        enqueueLive(g.engineDelta())
        pushSnapshot(before)
    }

    // ---- undo / redo -----------------------------------------------------

    private fun captureState(): EditState =
        EditState(_ui.value.film.id, _ui.value.paper.id, overrides, _ui.value.geometry)

    private fun pushSnapshot(before: EditState) {
        synchronized(historyLock) {
            undoStack.addLast(before)
            while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
            redoStack.clear()
        }
        updateHistoryFlags()
    }

    private fun updateHistoryFlags() {
        val (u, r) = synchronized(historyLock) { undoStack.isNotEmpty() to redoStack.isNotEmpty() }
        _ui.update { if (it.canUndo == u && it.canRedo == r) it else it.copy(canUndo = u, canRedo = r) }
    }

    private fun clearHistory() {
        synchronized(historyLock) {
            undoStack.clear()
            redoStack.clear()
        }
        editBase = null
        updateHistoryFlags()
    }

    fun undo() = stepHistory(true)

    fun redo() = stepHistory(false)

    private fun stepHistory(undo: Boolean) {
        val cur = _ui.value
        if (!editable(cur.phase) || cur.cropMode) return
        val target: EditState = synchronized(historyLock) {
            val from = if (undo) undoStack else redoStack
            val to = if (undo) redoStack else undoStack
            val t = from.removeLastOrNull() ?: return
            to.addLast(captureState())
            t
        }
        updateHistoryFlags()
        applyState(target)
    }

    /** Moves the editor (UI + engine + prefs) to [target] with a single coalesced delta. */
    private fun applyState(target: EditState) {
        val cur = _ui.value
        val schema = cur.schema
        val delta = LinkedHashMap<String, Any>()
        val film = FILMS.firstOrNull { it.id == target.filmId } ?: FILMS[1]
        val paper = PAPERS.firstOrNull { it.id == target.paperId } ?: PAPERS[1]
        if (film.id != cur.film.id) {
            delta["film_stock"] = film.id
            delta["scan_film"] = isReversalFilm(film.id)
        }
        if (paper.id != cur.paper.id) delta["print_stock"] = paper.id
        if (film.id != cur.film.id || paper.id != cur.paper.id) {
            prefs.saveFilmPaper(film.id, paper.id)
        }
        val curOv = overrides
        val newParams = LinkedHashMap(cur.params)
        val keys = LinkedHashSet<String>().apply {
            addAll(curOv.keys)
            addAll(target.overrides.keys)
        }
        for (k in keys) {
            val spec = schema?.byName[k]
            val def = spec?.default
            val curV = curOv[k] ?: def
            val tgtV = target.overrides[k] ?: def
            if (tgtV != null && !valuesEqual(curV, tgtV)) {
                delta[k] = tgtV
                newParams[k] = tgtV
            }
        }
        if (curOv != target.overrides) {
            synchronized(overrideLock) { overrides = target.overrides }
            persistOverrides()
        }
        val geom = target.geometry
        if (geom != cur.geometry) {
            delta.putAll(geom.engineDelta())
            prefs.saveGeometry(geom)
            originalBmpInvalidated()
        }
        val ovKeys = target.overrides.keys.toSet()
        _ui.update {
            it.copy(
                film = film, paper = paper,
                overridden = ovKeys,
                params = newParams,
                geometry = geom,
                cropMode = false,
                cropDraft = geom,
                notice = "",
                info = if (delta.isNotEmpty()) "渲染中…" else it.info,
                debug = if (delta.isNotEmpty()) "" else it.debug,
            )
        }
        if (delta.isNotEmpty()) enqueueLive(delta)
    }

    /** Restores a saved export's edit state on top of the current source, then reopens it. */
    fun reopenRecord(rec: ExportStore.ExportRecord) {
        val cur = _ui.value
        if (cur.phase == Phase.Opening || cur.phase == Phase.Starting || cur.phase == Phase.Exporting) return
        if (cur.cropMode) return
        val schema = cur.schema
        val parsed = runCatching { rec.stateJson?.let { JSONObject(it) } }.getOrNull()
        val film = parsed?.optString("film")?.let { id -> FILMS.firstOrNull { it.id == id } }
            ?: FILMS.firstOrNull { it.id == rec.film } ?: FILMS[1]
        val paper = parsed?.optString("paper")?.let { id -> PAPERS.firstOrNull { it.id == id } }
            ?: PAPERS.firstOrNull { it.id == rec.paper } ?: PAPERS[1]
        val ov = LinkedHashMap<String, Any>()
        val ovObj = parsed?.optJSONObject("overrides")
        if (ovObj != null && schema != null) {
            for (k in ovObj.keys()) {
                if (k.startsWith("geometry_")) continue
                val spec = schema.byName[k] ?: continue
                if (!schema.isSupported(spec)) continue
                val v = normalizeValue(spec, ovObj.opt(k)) ?: continue
                ov[k] = v
            }
        }
        val geom = Geometry.fromJson(parsed?.optJSONObject("geometry")) ?: Geometry()
        val before = captureState()
        applyState(EditState(film.id, paper.id, ov, geom))
        clearHistory()
        val spec = when {
            rec.sourceKind == "photo" && rec.sourceUri != null ->
                SourceSpec.Photo(Uri.parse(rec.sourceUri), rec.sourceLabel.ifEmpty { "照片" })
            rec.sourceKind == "scene" -> SourceSpec.Scene
            rec.sourceUri != null ->
                SourceSpec.Photo(Uri.parse(rec.sourceUri), rec.sourceLabel.ifEmpty { "照片" })
            else -> SourceSpec.Scene
        }
        openSource(spec, fallbackScene = false, resetEdits = false, restoreOnFail = before)
    }

    // ---- A/B original compare --------------------------------------------

    private fun clearCompare() {
        compareGen++
        _ui.update { if (it.compareActive) it.copy(compareActive = false) else it }
    }

    private fun originalBmpInvalidated() {
        origKey = ""
        compareGen++
        _ui.update { if (it.originalBmp == null && !it.compareActive) it else it.copy(originalBmp = null, compareActive = false) }
    }

    /** Hold-to-compare: true shows the unprocessed source aligned with the current geometry. */
    fun setCompare(active: Boolean) {
        val cur = _ui.value
        if (active) {
            if (cur.cropMode || cur.preview == null || cur.previewGeom == null) return
            if (!editable(cur.phase)) return
            val bmp = cur.preview ?: return
            val geom = cur.previewGeom ?: return
            val key = "$geom|${bmp.width}x${bmp.height}|${sourceGen.get()}"
            if (origKey == key && cur.originalBmp != null) {
                _ui.update { it.copy(compareActive = true) }
                return
            }
            val gen = ++compareGen
            _ui.update { it.copy(compareActive = true) }
            scope.launch {
                val thumb = sourceThumb ?: return@launch
                val orig = withContext(Dispatchers.Default) {
                    runCatching { Imaging.renderOriginal(thumb, bmp.width, bmp.height, geom) }.getOrNull()
                } ?: return@launch
                val now = _ui.value
                val nowKey = now.preview?.let { "${now.previewGeom}|${it.width}x${it.height}|${sourceGen.get()}" } ?: ""
                if (gen != compareGen || nowKey != key) {
                    orig.recycle()
                    return@launch
                }
                origKey = key
                _ui.update { it.copy(originalBmp = orig) }
            }
        } else {
            _ui.update { it.copy(compareActive = false) }
        }
    }

    // ---- user intents: source / export ----------------------------------

    fun openUri(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val rawName = ExportStore.queryDisplayName(app, uri)
        // Photo Picker on some OEMs hands back a transcoded cache entry whose
        // display name is just a numeric id (e.g. "28535.jpg" or "1000000246");
        // show a friendly label instead of leaking that into 素材.
        val label = rawName?.takeIf { !isDegradedName(it) }
            ?: uri.lastPathSegment?.takeIf { !isDegradedName(it) }
            ?: "相册照片"
        Log.i(TAG, "openUri uri=$uri displayName=$rawName label=$label")
        openSource(SourceSpec.Photo(uri, label))
    }

    fun openScene() = openSource(SourceSpec.Scene)

    /** Exports the current session at "preview" (3400 px) or "full" (source resolution). */
    fun export(tier: String) {
        if (resDir.isEmpty() || sessionId == 0) return
        if (hasPending()) return
        var claimed: EditorUi? = null
        while (claimed == null) {
            val st = _ui.value
            if (st.phase != Phase.Idle || st.cropMode) return
            val next = st.copy(
                phase = Phase.Exporting, progress = 0f, progressStage = ProgressStage.label("queued"),
                notice = "", lastExport = null
            )
            if (_ui.compareAndSet(st, next)) claimed = next
        }
        val film = claimed.film
        val paper = claimed.paper
        val label = claimed.sourceLabel
        val srcUri = (source as? SourceSpec.Photo)?.uri?.toString()
        val stateJson = JSONObject().apply {
            put("film", film.id)
            put("paper", paper.id)
            put("overrides", JSONObject().apply { for ((k, v) in overrides) put(k, v) })
            put("geometry", claimed.geometry.toJson())
            put("source_kind", if (source is SourceSpec.Photo) "photo" else "scene")
            if (srcUri != null) put("source_uri", srcUri)
            put("source_label", label)
        }
        clearPending()
        scope.launch {
            val poller = launch {
                while (isActive) {
                    val pj = runCatching { JSONObject(NativeEngine.nativeProgress(sessionId)) }.getOrNull()
                    if (pj != null && !pj.has("error")) {
                        val pct = (pj.optDouble("pct", 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                        val stage = ProgressStage.label(pj.optString("stage"))
                        _ui.update { it.copy(progress = pct, progressStage = stage) }
                    }
                    delay(120)
                }
            }
            val outcome = withContext(renderCtx) { renderTier(tier) }
            poller.cancel()
            when (outcome) {
                is RenderOutcome.Ok -> {
                    val tSave = System.nanoTime()
                    val saved = try {
                        withContext(Dispatchers.IO) {
                            ExportStore.saveJpeg(
                                app, outcome.bmp, film, paper, outcome.tier, label, srcUri, stateJson
                            )
                        }
                    } catch (t: Throwable) {
                        outcome.bmp.recycle()
                        _ui.update {
                            it.copy(
                                phase = Phase.Idle, progress = 0f, progressStage = "",
                                info = "导出失败：" + (t.message ?: t.javaClass.simpleName)
                            )
                        }
                        return@launch
                    }
                    Log.i(
                        TAG,
                        "export tier=${outcome.tier} ${outcome.width}x${outcome.height} " +
                            "render=${fmtMs(outcome.elapsedMs)}ms save=${(System.nanoTime() - tSave) / 1_000_000}ms" +
                            (if (outcome.degraded) " (degraded)" else "")
                    )
                    outcome.bmp.recycle()
                    _ui.update {
                        it.copy(
                            phase = Phase.Idle,
                            progress = 1f,
                            progressStage = "",
                            lastExport = ExportResult(
                                saved.uri, outcome.width, outcome.height, outcome.tier,
                                outcome.elapsedMs, outcome.degraded
                            ),
                            info = "已保存 ${saved.name} · ${outcome.width}×${outcome.height} · ${fmtMs(outcome.elapsedMs)} ms",
                            notice = if (outcome.degraded) "GPU 设备丢失，已自动降级为标准导出（长边 3400）" else "",
                        )
                    }
                }
                RenderOutcome.Cancelled -> _ui.update {
                    it.copy(phase = Phase.Idle, progress = 0f, progressStage = "", info = "已取消导出")
                }
                is RenderOutcome.Failed -> _ui.update {
                    it.copy(
                        phase = Phase.Idle, progress = 0f, progressStage = "",
                        info = "导出失败：" + outcome.message
                    )
                }
            }
        }
    }

    fun cancelExport() {
        if (_ui.value.phase != Phase.Exporting) return
        val sid = sessionId
        if (sid != 0) NativeEngine.nativeCancel(sid)
        _ui.update { it.copy(progressStage = "正在取消…") }
    }

    // ---- source opening --------------------------------------------------

    private fun openSource(
        spec: SourceSpec,
        fallbackScene: Boolean = false,
        resetEdits: Boolean = true,
        restoreOnFail: EditState? = null,
    ) {
        if (resDir.isEmpty()) {
            pendingOpen = spec
            return
        }
        val gen = sourceGen.incrementAndGet()
        clearPending()
        clearCompare()
        if (_ui.value.phase == Phase.Rendering) {
            val sid = sessionId
            if (sid != 0) NativeEngine.nativeCancel(sid)
        }
        if (resetEdits) {
            // A freshly picked image starts with a neutral frame and empty history;
            // stocks and parameter overrides carry over across photos.
            clearHistory()
            val g0 = Geometry()
            prefs.saveGeometry(g0)
            originalBmpInvalidated()
            _ui.update {
                it.copy(
                    geometry = g0, cropDraft = g0, cropMode = false, previewGeom = null, originalBmp = null
                )
            }
        }
        val label = when (spec) {
            is SourceSpec.Photo -> spec.label
            SourceSpec.Scene -> "示例场景"
        }
        _ui.update {
            it.copy(
                phase = Phase.Opening, preview = null, previewGeom = null, sourceLabel = label, sourceDims = "",
                info = "解码中…", previewError = "", lastExport = null, notice = "", progress = 0f, progressStage = "",
                cropMode = false, debug = "",
            )
        }
        scope.launch {
            val tStart = System.nanoTime()
            val decodedRes = withContext(Dispatchers.IO) { runCatching { loadSource(spec) } }
            if (gen != sourceGen.get()) return@launch
            val decoded = decodedRes.getOrNull()
            if (decoded == null) {
                val msg = decodedRes.exceptionOrNull()?.message ?: decodedRes.exceptionOrNull()?.javaClass?.simpleName ?: "未知错误"
                _ui.update { it.copy(phase = Phase.Idle) }
                if (restoreOnFail != null) {
                    applyState(restoreOnFail)
                    _ui.update { it.copy(notice = "无法打开记录的原图：$msg") }
                } else if (spec is SourceSpec.Photo && fallbackScene) {
                    openSource(SourceSpec.Scene)
                    _ui.update { it.copy(notice = "无法打开上次的照片，已切换到示例场景") }
                } else {
                    _ui.update {
                        it.copy(info = "解码失败：$msg", previewError = "无法打开这张图片：$msg")
                    }
                }
                return@launch
            }
            val tDecoded = System.nanoTime()
            val thumb = withContext(Dispatchers.Default) {
                runCatching { Imaging.makeOriginalThumb(decoded, 1280) }.getOrNull()
            }
            if (gen != sourceGen.get()) return@launch
            sourceThumb = thumb
            origKey = ""
            var openedDims = ""
            withContext(renderCtx) {
                if (gen != sourceGen.get()) return@withContext
                if (sessionId != 0) {
                    runCatching { NativeEngine.nativeClose(sessionId) }
                    sessionId = 0
                }
                sourceRgba = decoded
                val state = _ui.value
                val reply = try {
                    JSONObject(
                        NativeEngine.nativeOpen(
                            decoded.pixels, decoded.width, decoded.height,
                            baseDelta(state.film, state.paper, overrides, state.geometry)
                        )
                    )
                } catch (t: Throwable) {
                    null
                }
                if (reply == null || !reply.optBoolean("ok")) {
                    source = null
                    val msg = reply?.optString("error")?.takeIf { it.isNotEmpty() }
                        ?: NativeEngine.nativeLastError()
                    _ui.update {
                        it.copy(
                            phase = Phase.Idle, sourceDims = "", info = "打开会话失败：$msg",
                            previewError = "无法打开这张图片：$msg",
                        )
                    }
                    return@withContext
                }
                sessionId = reply.getInt("session")
                source = spec
                lastOpenMs = (System.nanoTime() - tStart) / 1e6
                val openParams = parseParams(reply.optJSONObject("open")?.optJSONObject("params"), state.schema)
                if (openParams.isNotEmpty()) {
                    _ui.update { st ->
                        val p = LinkedHashMap(st.params)
                        p.putAll(openParams)
                        st.copy(params = p)
                    }
                }
                openedDims = dimsLabel(decoded)
                val tOpen = System.nanoTime()
                Log.i(
                    TAG,
                    "open ${decoded.width}x${decoded.height} decode=${(tDecoded - tStart) / 1_000_000}ms " +
                        "open=${(tOpen - tDecoded) / 1_000_000}ms total=${(tOpen - tStart) / 1_000_000}ms" +
                        (if (state.geometry != Geometry()) " geom=${state.geometry.toJson()}" else "")
                )
                _ui.update { it.copy(sourceDims = openedDims) }
            }
            if (gen != sourceGen.get()) return@launch
            if (openedDims.isNotEmpty()) {
                val kind = if (spec is SourceSpec.Photo) "photo" else "scene"
                prefs.saveSource(kind, (spec as? SourceSpec.Photo)?.uri?.toString(), label)
                _ui.update { it.copy(phase = Phase.Idle) }
                requestRender(gen)
            } else if (spec is SourceSpec.Photo && fallbackScene) {
                openSource(SourceSpec.Scene)
                _ui.update { it.copy(notice = "无法打开上次的照片，已切换到示例场景") }
            }
        }
    }

    private fun dimsLabel(d: Imaging.Decoded): String = buildString {
        append(" · ").append(d.width).append('×').append(d.height)
        if (d.origWidth > 0 && (d.origWidth != d.width || d.origHeight != d.height)) {
            append("（原图 ").append(d.origWidth).append('×').append(d.origHeight).append("）")
        }
    }

    private fun loadSource(spec: SourceSpec): Imaging.Decoded = when (spec) {
        is SourceSpec.Photo -> Imaging.decodeUri(app, spec.uri)
        SourceSpec.Scene -> Imaging.makeScene(960, 600)
    }

    // ---- live scheduling -------------------------------------------------

    private fun startLivePump() {
        pumpJob = scope.launch {
            for (wake in liveWake) {
                while (true) {
                    val req = drainPending() ?: break
                    if (req.gen != sourceGen.get()) continue
                    if (sessionId == 0) continue
                    runLive(req)
                }
            }
        }
    }

    private fun clearPending() {
        synchronized(pendingLock) {
            pendingDelta.clear()
            pendingRenderOnly = false
            pendingRetries = 0
        }
    }

    private fun hasPending(): Boolean = synchronized(pendingLock) {
        pendingDelta.isNotEmpty() || pendingRenderOnly
    }

    private fun enqueueLive(delta: Map<String, Any>, gen: Int = sourceGen.get(), retries: Int = 0) {
        synchronized(pendingLock) {
            for ((k, v) in delta) pendingDelta[k] = v
            pendingGen = gen
            if (retries > 0) pendingRetries = retries
        }
        liveWake.trySend(Unit)
    }

    private fun requestRender(gen: Int) {
        synchronized(pendingLock) {
            pendingRenderOnly = true
            pendingGen = gen
        }
        liveWake.trySend(Unit)
    }

    private fun drainPending(): LiveRequest? = synchronized(pendingLock) {
        if (pendingDelta.isEmpty() && !pendingRenderOnly) return null
        val delta = LinkedHashMap(pendingDelta)
        pendingDelta.clear()
        val renderOnly = pendingRenderOnly
        pendingRenderOnly = false
        val retries = pendingRetries
        pendingRetries = 0
        LiveRequest(pendingGen, delta, retries, renderOnly)
    }

    private suspend fun runLive(req: LiveRequest) {
        if (req.gen != sourceGen.get() || sessionId == 0) return
        if (req.gen != sourceGen.get() || sessionId == 0) return
        if (!claimRendering()) return

        var geomUsed: Geometry? = null
        val outcome = withContext(renderCtx) {
            if (req.gen != sourceGen.get()) return@withContext RenderOutcome.Cancelled
            val sid = sessionId
            if (sid == 0) {
                RenderOutcome.Failed("会话未就绪", false)
            } else {
                geomUsed = previewGeom()
                var setMs = 0.0
                var setError: String? = null
                if (req.delta.isNotEmpty()) {
                    val t0 = System.nanoTime()
                    val set = try {
                        JSONObject(NativeEngine.nativeSetParams(sid, deltaJson(req.delta)))
                    } catch (t: Throwable) {
                        null
                    }
                    setMs = (System.nanoTime() - t0) / 1e6
                    if (set == null || !set.optBoolean("ok")) {
                        setError = NativeEngine.nativeLastError().ifEmpty { "setParams failed" }
                    } else {
                        val resolved = parseParams(
                            set.optJSONObject("reply")?.optJSONObject("params"),
                            _ui.value.schema
                        )
                        mergeResolved(resolved, req.delta.keys)
                    }
                }
                val err = setError
                if (err != null) RenderOutcome.Failed(err, isDeviceLostError(err), setMs)
                else renderTier("live", setMs)
            }
        }

        if (req.gen != sourceGen.get()) {
            settleIdleIfRendering()
            return
        }

        when (outcome) {
            is RenderOutcome.Ok -> {
                val mode = liveModeLabel(req.delta, _ui.value.schema, req.renderOnly)
                renderSeq++
                Log.i(
                    TAG,
                    "live #$renderSeq mode=$mode ${outcome.width}x${outcome.height} " +
                        "set=${fmtMs(outcome.setMs)}ms engine=${fmtMs(outcome.elapsedMs)}ms " +
                        "total=${fmtMs(outcome.totalMs)}ms ${if (outcome.reprint) "reprint" else "fresh"}"
                )
                val debug = buildString {
                    append("tier ").append(outcome.tier).append(" · ")
                    append(outcome.width).append('×').append(outcome.height)
                    append(" · 引擎 ").append(fmtMs(outcome.elapsedMs)).append(" ms")
                    append(" · 总 ").append(fmtMs(outcome.totalMs)).append(" ms")
                    append(" · set ").append(fmtMs(outcome.setMs)).append(" ms")
                    append("\n").append(mode).append(" · ")
                    append(if (outcome.reprint) "reprint" else "fresh")
                    append(" · open ").append(fmtMs(lastOpenMs)).append(" ms · #").append(renderSeq)
                    if (outcome.degraded) append(" · degraded")
                }
                val g = geomUsed
                _ui.update {
                    val geomChanged = g != null && it.previewGeom != g
                    it.copy(
                        phase = if (hasPending()) Phase.Rendering else Phase.Idle,
                        preview = outcome.bmp,
                        previewGeom = g ?: it.previewGeom,
                        previewError = "",
                        originalBmp = if (geomChanged) null else it.originalBmp,
                        compareActive = if (geomChanged) false else it.compareActive,
                        info = "${outcome.width}×${outcome.height} · ${fmtMs(outcome.elapsedMs)} ms · $mode · " +
                            (if (outcome.reprint) "reprint" else "fresh") +
                            " · 总 ${fmtMs(outcome.totalMs)} ms",
                        debug = debug,
                    )
                }
            }
            RenderOutcome.Cancelled -> {
                _ui.update { if (it.phase == Phase.Rendering && !hasPending()) it.copy(phase = Phase.Idle) else it }
            }
            is RenderOutcome.Failed -> {
                if (outcome.deviceLost && req.retries == 0 && req.gen == sourceGen.get()) {
                    val recovered = withContext(renderCtx) { recoverEngine() }
                    if (recovered) {
                        _ui.update { it.copy(notice = "GPU 设备丢失，已重建引擎") }
                        enqueueLive(req.delta, req.gen, retries = 1)
                        return
                    }
                }
                _ui.update {
                    if (it.phase == Phase.Rendering) {
                        it.copy(
                            phase = Phase.Idle, info = "渲染失败：" + outcome.message,
                            previewError = if (it.preview == null) "渲染失败：" + outcome.message else "",
                        )
                    } else it
                }
            }
        }
    }

    /** Atomically moves Idle → Rendering (or keeps Rendering, when a previous result left it there). */
    private fun claimRendering(): Boolean {
        while (true) {
            val st = _ui.value
            if (st.phase == Phase.Rendering) return true
            if (st.phase != Phase.Idle) return false
            if (_ui.compareAndSet(st, st.copy(phase = Phase.Rendering, info = "渲染中…"))) return true
        }
    }

    private fun settleIdleIfRendering() {
        _ui.update { if (it.phase == Phase.Rendering && !hasPending()) it.copy(phase = Phase.Idle) else it }
    }

    private fun liveModeLabel(delta: Map<String, Any>, schema: ParamSchema?, renderOnly: Boolean): String {
        if (delta.isEmpty()) return "首帧"
        if (delta.containsKey("film_stock") || delta.containsKey("print_stock")) return "换片/换纸"
        if (delta.keys.any { it.startsWith("geometry_") }) return "裁剪/旋转"
        if (schema == null) return "调参"
        val allLive = delta.keys.all { schema.byName[it]?.live == true }
        return if (allLive) "实时" else "重建管线"
    }

    /**
     * Reconcile engine-resolved values into UI state. Keys the user is still
     * editing (in [applied] or waiting in the pending slot) are skipped so an
     * older in-flight reply cannot pull a slider back.
     */
    private fun mergeResolved(resolved: Map<String, Any>, applied: Set<String> = emptySet()) {
        if (resolved.isEmpty()) return
        val pendingKeys = synchronized(pendingLock) { pendingDelta.keys.toSet() }
        val dirty = applied + pendingKeys
        _ui.update { st ->
            val m = LinkedHashMap(st.params)
            var changed = false
            for ((k, v) in resolved) {
                if (k in dirty) continue
                if (!valuesEqual(m[k], v)) {
                    m[k] = v
                    changed = true
                }
            }
            if (changed) st.copy(params = m) else st
        }
    }

    private fun parseParams(obj: JSONObject?, schema: ParamSchema?): Map<String, Any> {
        if (obj == null || schema == null) return emptyMap()
        val out = LinkedHashMap<String, Any>()
        for (spec in schema.fields) {
            if (!obj.has(spec.name)) continue
            val v = coerceValue(spec.type, obj.opt(spec.name)) ?: continue
            out[spec.name] = clampValue(spec, v)
        }
        return out
    }

    // ---- engine calls (render thread only) -------------------------------

    private fun renderTier(tier: String, setMs: Double = 0.0): RenderOutcome {
        var useTier = tier
        var degraded = false
        var attempt = 0
        while (true) {
            val sid = sessionId
            if (sid == 0) return RenderOutcome.Failed("会话未就绪", false, setMs)
            val t0 = System.nanoTime()
            val bytes = NativeEngine.nativeRender(sid, useTier)
            if (bytes != null) {
                val meta = try {
                    JSONObject(NativeEngine.nativeLastResult(sid))
                } catch (t: Throwable) {
                    JSONObject()
                }
                val w = meta.optInt("width")
                val h = meta.optInt("height")
                if (w <= 0 || h <= 0) return RenderOutcome.Failed("渲染结果尺寸无效", false, setMs)
                val bmp = Imaging.rgba8ToBitmap(bytes, w, h)
                val total = (System.nanoTime() - t0) / 1e6
                return RenderOutcome.Ok(
                    useTier, bmp, w, h, meta.optDouble("elapsed_ms"),
                    meta.optInt("reprint") != 0, total, degraded, setMs
                )
            }
            val err = NativeEngine.nativeLastError()
            if (isCancelledError(err)) return RenderOutcome.Cancelled
            val lost = isDeviceLostError(err)
            if (attempt == 0 && (lost || useTier == "full")) {
                attempt++
                if (lost && !recoverEngine()) return RenderOutcome.Failed(err, true, setMs)
                if (useTier == "full") {
                    useTier = "preview"
                    degraded = true
                }
                continue
            }
            return RenderOutcome.Failed(err, lost, setMs)
        }
    }

    /**
     * A lost Vulkan device is latched by the engine: every later call fails.
     * Rebuild engine + session (from the retained RGBA8 source, current stocks
     * and saved overrides) so the app can keep going and downgrade the tier.
     */
    private fun recoverEngine(): Boolean {
        if (sessionId != 0) {
            runCatching { NativeEngine.nativeClose(sessionId) }
            sessionId = 0
        }
        runCatching { NativeEngine.nativeDestroy() }
        val created = try {
            JSONObject(NativeEngine.nativeCreate(resDir))
        } catch (t: Throwable) {
            return false
        }
        if (!created.optBoolean("ok")) return false
        val rg = sourceRgba ?: return false
        val state = _ui.value
        val reply = try {
            JSONObject(
                NativeEngine.nativeOpen(
                    rg.pixels, rg.width, rg.height,
                    baseDelta(state.film, state.paper, overrides, previewGeom(state))
                )
            )
        } catch (t: Throwable) {
            return false
        }
        if (!reply.optBoolean("ok")) return false
        sessionId = reply.getInt("session")
        val openParams = parseParams(reply.optJSONObject("open")?.optJSONObject("params"), state.schema)
        mergeResolved(openParams, emptySet())
        Log.i(TAG, "engine rebuilt after device lost, session=$sessionId")
        return true
    }
}

private const val TAG = "YinXiang"

// ---- engine resource unpacking -------------------------------------------

private const val ASSET_VERSION = "spk-res-1"

private fun copyAsset(ctx: Context, assetPath: String, dest: File) {
    val children = ctx.assets.list(assetPath)
    if (children.isNullOrEmpty()) {
        dest.parentFile?.mkdirs()
        ctx.assets.open(assetPath).use { input ->
            dest.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        return
    }
    dest.mkdirs()
    for (child in children) copyAsset(ctx, "$assetPath/$child", File(dest, child))
}

/** Unpack assets/engine into filesDir/engine once; the engine wants a real directory. */
private fun ensureResources(ctx: Context): String {
    val engineDir = File(ctx.filesDir, "engine")
    val stamp = File(engineDir, ".stamp")
    val ok = stamp.exists() && stamp.readText() == ASSET_VERSION && File(engineDir, "vulkan").isDirectory
    if (!ok) {
        if (engineDir.exists()) engineDir.deleteRecursively()
        copyAsset(ctx, "engine", engineDir)
        stamp.writeText(ASSET_VERSION)
    }
    return engineDir.absolutePath
}
