package com.realshot.ai.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.realshot.ai.analysis.AnalysisReport
import com.realshot.ai.analysis.AppliedItem
import com.realshot.ai.analysis.AutoParams
import com.realshot.ai.analysis.AutoProfile
import com.realshot.ai.analysis.ImageAnalyzer
import com.realshot.ai.analysis.Presets
import com.realshot.ai.data.AppSettings
import com.realshot.ai.data.FaceDetect
import com.realshot.ai.data.ImageIO
import com.realshot.ai.data.Prefs
import com.realshot.ai.data.ProjectMeta
import com.realshot.ai.data.ProjectStore
import com.realshot.ai.engine.CurvePoint
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Histogram
import com.realshot.ai.engine.HistogramData
import com.realshot.ai.engine.ImageProcessor
import com.realshot.ai.engine.RenderContext
import com.realshot.ai.engine.Resample
import com.realshot.ai.export.ExportOptions
import com.realshot.ai.export.ExportResult
import com.realshot.ai.export.Exporter
import com.realshot.ai.export.MaskSource
import com.realshot.ai.provenance.ProvenanceReader
import com.realshot.ai.provenance.ProvenanceReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sesi editing satu gambar. Buffer preview tidak pernah dimodifikasi (non-destruktif). */
class Session(
    var meta: ProjectMeta,
    val previewBmp: Bitmap,
    val previewPx: IntArray,
    val pw: Int,
    val ph: Int,
) {
    var mask: FloatArray? = null
    var faceWidthPx: Float = 0f
}

class ExportUi(
    val running: Boolean = false,
    val progress: Float = 0f,
    val message: String = "",
    val result: ExportResult? = null,
    val error: String? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ProjectStore(app)
    private val prefs = Prefs(app)

    var settings by mutableStateOf(prefs.load()); private set
    var projects by mutableStateOf<List<ProjectMeta>>(emptyList()); private set

    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)

    var session by mutableStateOf<Session?>(null); private set
    var params by mutableStateOf(EditParams()); private set
    var rendered by mutableStateOf<Bitmap?>(null); private set
    var rendering by mutableStateOf(false); private set
    var histogram by mutableStateOf<HistogramData?>(null); private set

    var report by mutableStateOf<AnalysisReport?>(null); private set
    var analyzing by mutableStateOf(false); private set
    var faceError by mutableStateOf<String?>(null); private set
    var autoItems by mutableStateOf<List<AppliedItem>>(emptyList()); private set
    var autoStrength by mutableStateOf(1f)
    var autoProfile by mutableStateOf(AutoProfile())

    var undoCount by mutableStateOf(0); private set
    var redoCount by mutableStateOf(0); private set

    var presetThumbs by mutableStateOf<Map<String, Bitmap>>(emptyMap()); private set
    var presetOriginalThumb by mutableStateOf<Bitmap?>(null); private set
    var activePresetId by mutableStateOf<String?>(null); private set
    var presetIntensity by mutableStateOf(1f)

    var exportUi by mutableStateOf(ExportUi()); private set
    var provenance by mutableStateOf<ProvenanceReport?>(null); private set

    private val undo = ArrayDeque<EditParams>()
    private val redo = ArrayDeque<EditParams>()
    private var gestureBase: EditParams? = null
    private val renderRequests = Channel<Unit>(Channel.CONFLATED)
    private var pendingAfterLoad: ((AppViewModel) -> Unit)? = null

    init {
        refreshProjects()
        viewModelScope.launch(Dispatchers.Default) {
            for (u in renderRequests) renderOnce()
        }
    }

    // ------------------------------------------------------------------ proyek

    fun refreshProjects() {
        viewModelScope.launch(Dispatchers.IO) {
            val l = store.list()
            withContext(Dispatchers.Main) { projects = l }
        }
    }

    /** Impor gambar dari picker; [then] dijalankan setelah analisis selesai (mis. Auto Realism otomatis). */
    fun importUri(uri: Uri, then: ((AppViewModel) -> Unit)? = null) {
        viewModelScope.launch {
            busy = "Mengimpor gambar…"
            try {
                val meta = withContext(Dispatchers.IO) { store.import(uri) }
                pendingAfterLoad = then
                load(meta)
            } catch (e: Throwable) {
                busy = null
                message = "Gagal membuka gambar: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun openProject(meta: ProjectMeta) {
        viewModelScope.launch { pendingAfterLoad = null; load(meta) }
    }

    fun openBitmapAsProject(bmp: Bitmap, name: String) {
        viewModelScope.launch {
            busy = "Membuat proyek…"
            try {
                val meta = withContext(Dispatchers.IO) { store.importBitmap(bmp, name) }
                pendingAfterLoad = null
                load(meta)
            } catch (e: Throwable) {
                busy = null
                message = "Gagal membuat proyek: ${e.message}"
            }
        }
    }

    private suspend fun load(meta: ProjectMeta) {
        busy = "Memuat gambar…"
        try {
            val s = withContext(Dispatchers.Default) {
                val bmp = ImageIO.decode(store.originalFile(meta), settings.previewLongSide)
                Session(meta, bmp, ImageIO.pixels(bmp), bmp.width, bmp.height)
            }
            val saved = withContext(Dispatchers.IO) { store.loadParams(meta.id) }
            session = s
            params = saved
            undo.clear(); redo.clear(); syncUndo()
            report = null; autoItems = emptyList(); faceError = null
            presetThumbs = emptyMap(); presetOriginalThumb = null; activePresetId = null
            rendered = null; histogram = null; provenance = null
            requestRender()
            busy = null
            analyze(s)
            refreshProjects()
        } catch (e: Throwable) {
            busy = null
            message = if (e is OutOfMemoryError) "Memori tidak cukup untuk gambar ini." else "Gagal memuat: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun analyze(s: Session) {
        analyzing = true
        try {
            val result = withContext(Dispatchers.Default) {
                val det = FaceDetect.detect(s.previewBmp)
                val r = ImageAnalyzer.analyze(s.previewPx, s.pw, s.ph, det.faces, maxOf(s.meta.width, s.meta.height))
                Triple(r, det.error, det.faces.size)
            }
            if (session !== s) return
            val (res, err, _) = result
            s.mask = if (res.skin.coverage > 0.005f) res.skin.mask else null
            s.faceWidthPx = res.skin.faceWidthFrac * s.pw
            report = res.report
            faceError = err
            requestRender()
            buildPresetThumbs(s)
            val after = pendingAfterLoad
            pendingAfterLoad = null
            after?.invoke(this)
        } catch (e: Throwable) {
            message = "Analisis gagal: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            analyzing = false
        }
    }

    private suspend fun buildPresetThumbs(s: Session) {
        val r = report ?: return
        val (sw, sh) = Resample.fitSize(s.pw, s.ph, 220)
        val small = withContext(Dispatchers.Default) { Resample.argb(s.previewPx, s.pw, s.ph, sw, sh) }
        val smallMask = s.mask?.let { m -> withContext(Dispatchers.Default) { Resample.mask(m, s.pw, s.ph, sw, sh) } }
        val faceW = s.faceWidthPx * sw / s.pw
        presetOriginalThumb = ImageIO.toBitmap(small, sw, sh)
        val acc = LinkedHashMap<String, Bitmap>()
        for (p in Presets.all) {
            if (session !== s) return
            val bmp = withContext(Dispatchers.Default) {
                val params = Presets.apply(p, r, 1f)
                ImageIO.toBitmap(ImageProcessor.render(small, sw, sh, params, RenderContext(smallMask, faceW)), sw, sh)
            }
            acc[p.id] = bmp
            presetThumbs = LinkedHashMap(acc)
        }
    }

    fun closeProject() {
        session = null; rendered = null; report = null; histogram = null
        params = EditParams(); undo.clear(); redo.clear(); syncUndo()
        autoItems = emptyList(); presetThumbs = emptyMap(); activePresetId = null
        refreshProjects()
    }

    fun renameProject(meta: ProjectMeta, name: String) {
        viewModelScope.launch(Dispatchers.IO) { store.rename(meta, name); refreshProjects() }
    }

    fun deleteProject(meta: ProjectMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            store.delete(meta.id)
            withContext(Dispatchers.Main) { if (session?.meta?.id == meta.id) closeProject() }
            refreshProjects()
        }
    }

    fun deleteAllProjects() {
        viewModelScope.launch(Dispatchers.IO) {
            store.deleteAll()
            store.clearTemp()
            withContext(Dispatchers.Main) { closeProject(); message = "Riwayat proyek dan file sementara dihapus" }
        }
    }

    fun thumbPath(id: String): java.io.File = store.thumbFile(id)

    // ------------------------------------------------------------------ edit

    /** Perubahan langsung saat slider digeser (belum masuk riwayat undo). */
    fun live(p: EditParams) {
        if (gestureBase == null) gestureBase = params
        params = p
        activePresetId = null
        requestRender()
    }

    fun commit() {
        val base = gestureBase ?: return
        gestureBase = null
        if (!base.sameAs(params)) {
            pushUndo(base)
            persist()
        }
    }

    /** Perubahan diskret (auto, preset, reset, double-tap). Langsung tercatat di undo. */
    fun applyDiscrete(p: EditParams) {
        if (p.sameAs(params)) return
        pushUndo(params)
        params = p
        requestRender()
        persist()
    }

    fun setCurve(channel: Int, pts: List<CurvePoint>) = live(params.withCurve(channel, pts))

    fun undo() {
        if (undo.isEmpty()) return
        redo.addLast(params)
        params = undo.removeLast()
        syncUndo(); activePresetId = null
        requestRender(); persist()
    }

    fun redo() {
        if (redo.isEmpty()) return
        undo.addLast(params)
        params = redo.removeLast()
        syncUndo(); activePresetId = null
        requestRender(); persist()
    }

    fun resetAll() = applyDiscrete(EditParams())

    private fun pushUndo(p: EditParams) {
        undo.addLast(p)
        while (undo.size > 100) undo.removeFirst()
        redo.clear()
        syncUndo()
    }

    private fun syncUndo() {
        undoCount = undo.size
        redoCount = redo.size
    }

    private fun persist(autoApplied: Boolean? = null) {
        val s = session ?: return
        if (!settings.autoSaveHistory) return
        val p = params
        val r = rendered
        viewModelScope.launch(Dispatchers.IO) {
            try {
                synchronized(s) { s.meta = store.saveParams(s.meta, p, autoApplied) }
                if (r != null) store.saveThumb(s.meta.id, r)
            } catch (_: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ Auto Realism & preset

    /** Jalankan Auto Realism Engine memakai hasil analisis gambar ini. */
    fun runAuto() {
        val r = report ?: run { message = "Analisis belum selesai"; return }
        val res = AutoParams.generate(r, autoStrength, autoProfile)
        autoItems = res.items
        applyDiscrete(res.params)
        activePresetId = null
        persist(autoApplied = true)
    }

    fun applyPreset(id: String, intensity: Float = presetIntensity) {
        val r = report ?: run { message = "Analisis belum selesai"; return }
        val preset = Presets.byId(id) ?: return
        val p = Presets.apply(preset, r, intensity)
        applyDiscrete(p)
        activePresetId = id
        autoItems = emptyList()
    }

    // ------------------------------------------------------------------ render

    private fun requestRender() {
        renderRequests.trySend(Unit)
    }

    private fun renderOnce() {
        val s = session ?: return
        val p = params
        rendering = true
        try {
            val out = ImageProcessor.render(s.previewPx, s.pw, s.ph, p, RenderContext(s.mask, s.faceWidthPx))
            val bmp = ImageIO.toBitmap(out, s.pw, s.ph)
            val h = Histogram.compute(out)
            if (session === s) {
                rendered = bmp
                histogram = h
            }
        } catch (e: Throwable) {
            message = "Render gagal: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            rendering = false
        }
    }

    // ------------------------------------------------------------------ export & provenance

    fun defaultExportOptions() = ExportOptions(
        format = settings.exportFormat,
        quality = settings.jpegQuality,
        resolution = com.realshot.ai.export.ResolutionMode.ORIGINAL,
        customLongSide = 2048,
        keepMetadata = settings.keepMetadata,
        stripGps = settings.stripGps,
    )

    fun export(o: ExportOptions) {
        val s = session ?: return
        if (exportUi.running) return
        val p = params
        val maskSrc = s.mask?.let { MaskSource(it, s.pw, s.ph, s.faceWidthPx) }
        exportUi = ExportUi(running = true, message = "Memulai…")
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val res = Exporter.export(getApplication(), store, s.meta, p, maskSrc, o) { prog, msg ->
                    exportUi = ExportUi(running = true, progress = prog, message = msg)
                }
                exportUi = ExportUi(result = res, progress = 1f, message = "Tersimpan di Galeri › Pictures/RealShotAI")
            } catch (e: OutOfMemoryError) {
                exportUi = ExportUi(error = "Memori tidak cukup untuk resolusi ini. Pilih resolusi lebih kecil (mis. High Quality 4096 px).")
            } catch (e: Throwable) {
                exportUi = ExportUi(error = "Export gagal: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun dismissExport() {
        if (!exportUi.running) exportUi = ExportUi()
    }

    fun loadProvenance() {
        val s = session ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val r = try { ProvenanceReader.read(store.originalFile(s.meta)) } catch (_: Exception) { null }
            withContext(Dispatchers.Main) { provenance = r }
        }
    }

    // ------------------------------------------------------------------ pengaturan

    fun updateSettings(s: AppSettings) {
        settings = s
        prefs.save(s)
    }
}
