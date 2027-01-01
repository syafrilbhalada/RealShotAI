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
import com.realshot.ai.analysis.HairCheckItem
import com.realshot.ai.analysis.HairMaskBuilder
import com.realshot.ai.analysis.HairMetrics
import com.realshot.ai.analysis.HairQuality
import com.realshot.ai.analysis.HairReport
import com.realshot.ai.analysis.HairStyles
import com.realshot.ai.engine.HairEngine
import com.realshot.ai.engine.SelectiveEngine
import com.realshot.ai.analysis.RegionBuilder
import com.realshot.ai.data.PersonSegment
import com.realshot.ai.analysis.AutoStrength
import com.realshot.ai.analysis.CameraProfiles
import com.realshot.ai.data.UserPreset
import com.realshot.ai.data.UserPresetStore
import com.realshot.ai.analysis.ImageAnalyzer
import com.realshot.ai.analysis.Presets
import com.realshot.ai.data.AppSettings
import com.realshot.ai.data.FaceDetect
import com.realshot.ai.data.ImageIO
import com.realshot.ai.data.Prefs
import com.realshot.ai.data.ProjectMeta
import com.realshot.ai.data.ProjectStore
import com.realshot.ai.data.DeCompose
import com.realshot.ai.engine.BlendMode
import com.realshot.ai.engine.BrushMask
import com.realshot.ai.engine.DoubleExposureEngine
import com.realshot.ai.engine.ExposureSettings
import com.realshot.ai.engine.GradientSpec
import com.realshot.ai.engine.CurvePoint
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt
import com.realshot.ai.engine.CropOps
import com.realshot.ai.engine.CropSpec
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

    /** Layer Double Exposure untuk foto yang sedang diedit (Image 1 = hasil edit saat ini). */
    val de = DeState(pw, ph)

    /** Hair Realism Engine: mask otomatis (heuristik) + koreksi manual. */
    val hair = HairState(pw, ph)
    @Volatile var hairAuto: com.realshot.ai.analysis.HairMaskResult? = null
    @Volatile var hairFinal: FloatArray? = null
    @Volatile var hairFinalKey: Any? = null

    /** Mask per area untuk Selective Editing (kecuali "hair", yang dinamis). */
    @Volatile var regions: com.realshot.ai.analysis.RegionSet? = null
}

class VideoExportUi(
    val running: Boolean = false,
    val progress: Float = 0f,
    val message: String = "",
    val result: com.realshot.ai.export.VideoResult? = null,
    val error: String? = null,
)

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
    private val presetStore = UserPresetStore(app)
    var userPresets by mutableStateOf(presetStore.list()); private set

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
    var autoStrength by mutableStateOf(AutoStrength.NATURAL.factor)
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

    /** Tab alat di editor ("Light", "Double", …). Dipakai agar menu lain bisa membuka tab tertentu. */
    var editorTool by mutableStateOf("Light")
    var hairSourceReport by mutableStateOf<HairReport?>(null); private set
    var hairCheck by mutableStateOf<List<HairCheckItem>?>(null)
    private var hairPersistJob: Job? = null

    // ---- crop non-destruktif
    var crop by mutableStateOf(CropSpec()); private set
    var cropAspect by mutableStateOf<Float?>(null)
    var shownAfter by mutableStateOf<Bitmap?>(null); private set
    var shownBefore by mutableStateOf<Bitmap?>(null); private set
    private var cropPersistJob: Job? = null
    private var shownBeforeKey: Pair<CropSpec, Int>? = null

    var selRegion by mutableStateOf("skin")
    var selShow by mutableStateOf(false)
    private var deJob: Job? = null
    private var dePersistJob: Job? = null
    private var hairWatch: Job? = null
    private var layerKey: List<Any>? = null
    private var layerCache: IntArray? = null
    private var maskKey: List<Any?>? = null
    private var maskCache: FloatArray? = null
    private var baseKey: List<Any?>? = null
    private var baseCache: IntArray? = null

    /** Selama jari masih menggores, render penuh ditunda supaya kuas tetap lancar. */
    @Volatile private var brushing = false
    fun strokeStarted() { brushing = true }
    fun strokeEnded() { brushing = false; requestRender() }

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
            withContext(Dispatchers.IO) { loadDe(s); loadHair(s) }
            val savedCrop = withContext(Dispatchers.IO) { store.loadCrop(meta.id) }
            crop = savedCrop; cropAspect = null; shownAfter = null; shownBefore = null; shownBeforeKey = null
            hairSourceReport = null
            session = s
            params = saved
            startDeWatch(s)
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
                val hm = try { HairMaskBuilder.build(s.previewPx, s.pw, s.ph, det.faces, if (r.skin.coverage > 0.005f) r.skin.mask else null) } catch (_: Throwable) { null }
                try {
                    val person = PersonSegment.segment(s.previewBmp)
                    s.regions = RegionBuilder.build(s.pw, s.ph, det.faces, if (r.skin.coverage > 0.005f) r.skin.mask else null, person, hm?.mask)
                } catch (_: Throwable) {
                }
                Triple(r, det.error, hm)
            }
            if (session !== s) return
            val (res, err, hm) = result
            s.hairAuto = hm
            s.mask = if (res.skin.coverage > 0.005f) res.skin.mask else null
            s.faceWidthPx = res.skin.faceWidthFrac * s.pw
            report = res.report
            faceError = err
            requestRender()
            refreshHairReport(s)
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
        deJob?.cancel(); dePersistJob?.cancel(); hairWatch?.cancel(); hairPersistJob?.cancel()
        hairSourceReport = null; hairCheck = null
        brushing = false; baseKey = null; baseCache = null; session = null; rendered = null; report = null; histogram = null
        shownAfter = null; shownBefore = null; shownBeforeKey = null; crop = CropSpec(); cropAspect = null; cropPersistJob?.cancel()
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
        val res = AutoParams.generate(r, autoStrength, autoProfile, hairSourceReport)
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

    // ------------------------------------------------------------------ Double Exposure (terpadu di editor)

    /** Buka editor pada tab tertentu; dipakai menu Double dan kartu di Home. */
    fun openTool(name: String) { editorTool = name }

    fun setDeOverlay(uri: Uri) {
        val s = session ?: return
        viewModelScope.launch {
            busy = "Memuat Image 2…"
            try {
                val bmp = withContext(Dispatchers.IO) {
                    store.copyDeOverlay(s.meta.id, uri)
                    ImageIO.decode(store.deOverlayFile(s.meta.id), 1600)
                }
                if (session !== s) return@launch
                val first = s.de.overlay == null
                s.de.overlay = bmp
                if (first) s.de.resetLayer()
                s.de.version++
                busy = null
                persistDe()
            } catch (e: Throwable) {
                busy = null
                message = "Gagal membuka Image 2: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun clearDe() {
        val s = session ?: return
        s.de.clear()
        layerKey = null; layerCache = null; maskKey = null; maskCache = null
        viewModelScope.launch(Dispatchers.IO) { store.clearDe(s.meta.id) }
        requestRender()
    }

    private fun startDeWatch(s: Session) {
        deJob?.cancel()
        hairWatch?.cancel()
        hairWatch = viewModelScope.launch {
            snapshotFlow { s.hair.version to s.hair.showMask }.collect { if (!brushing) requestRender() }
        }
        deJob = viewModelScope.launch {
            snapshotFlow { s.de.key() }.collect {
                if (!brushing) requestRender()
                if (s.de.overlay != null) persistDe()
            }
        }
    }

    /** Simpan layer DE (debounce) agar ikut tersimpan pada proyek. */
    fun persistDe() {
        val s = session ?: return
        if (!settings.autoSaveHistory) return
        dePersistJob?.cancel()
        dePersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(700)
            val de = s.de
            if (de.overlay == null) return@launch
            try {
                val st = de.settings
                val j = JSONObject()
                    .put("blend", st.blend.name).put("opacity", st.opacity.toDouble())
                    .put("brightness", st.brightness.toDouble()).put("contrast", st.contrast.toDouble())
                    .put("colorBlend", st.colorBlend.toDouble()).put("invert", st.invertOverlay)
                    .put("tx", de.tx.toDouble()).put("ty", de.ty.toDouble())
                    .put("k", de.scaleK.toDouble()).put("rot", de.rot.toDouble())
                    .put("feather", de.feather.toDouble())
                    .put("gradOn", de.gradEnabled).put("gradAngle", de.gradAngle.toDouble())
                    .put("gradStart", de.gradStart.toDouble()).put("gradEnd", de.gradEnd.toDouble())
                    .put("gradInvert", de.gradInvert)
                    .put("template", de.template ?: "")
                    .put("mw", s.pw).put("mh", s.ph)
                val b = de.brushCopy()
                val bytes = ByteArray(b.size) { (b[it] * 255f).roundToInt().coerceIn(0, 255).toByte() }
                store.saveDe(s.meta.id, j.toString(), bytes)
            } catch (_: Exception) {
            }
        }
    }

    private fun loadDe(s: Session) {
        val j = store.loadDeJson(s.meta.id) ?: return
        try {
            val bmp = ImageIO.decode(store.deOverlayFile(s.meta.id), 1600)
            val de = s.de
            de.settings = ExposureSettings(
                blend = try { BlendMode.valueOf(j.optString("blend", "Screen")) } catch (_: Exception) { BlendMode.Screen },
                opacity = j.optDouble("opacity", 0.8).toFloat(),
                brightness = j.optDouble("brightness", 0.0).toFloat(),
                contrast = j.optDouble("contrast", 0.0).toFloat(),
                colorBlend = j.optDouble("colorBlend", 0.0).toFloat(),
                invertOverlay = j.optBoolean("invert", false),
            )
            de.tx = j.optDouble("tx", 0.0).toFloat(); de.ty = j.optDouble("ty", 0.0).toFloat()
            de.scaleK = j.optDouble("k", 1.0).toFloat(); de.rot = j.optDouble("rot", 0.0).toFloat()
            de.feather = j.optDouble("feather", 0.01).toFloat()
            de.gradEnabled = j.optBoolean("gradOn", false)
            de.gradAngle = j.optDouble("gradAngle", 90.0).toFloat()
            de.gradStart = j.optDouble("gradStart", 0.3).toFloat()
            de.gradEnd = j.optDouble("gradEnd", 0.9).toFloat()
            de.gradInvert = j.optBoolean("gradInvert", true)
            de.template = j.optString("template", "").ifEmpty { null }
            val mb = store.loadDeMask(s.meta.id)
            val mw = j.optInt("mw", 0); val mh = j.optInt("mh", 0)
            if (mb != null && mw > 0 && mh > 0 && mb.size == mw * mh) {
                val f = FloatArray(mb.size) { (mb[it].toInt() and 0xFF) / 255f }
                de.setBrush(if (mw == s.pw && mh == s.ph) f else Resample.mask(f, mw, mh, s.pw, s.ph))
            }
            de.overlay = bmp
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ preset pengguna & profil kamera

    fun applyCamera(id: String) {
        val prof = CameraProfiles.byId(id) ?: return
        applyDiscrete(CameraProfiles.apply(params, prof))
    }

    /** Simpan parameter edit saat ini sebagai preset (bukan gambar). */
    fun savePreset(name: String) {
        presetStore.add(name, params, "manual")
        userPresets = presetStore.list()
        message = "Preset tersimpan"
    }

    /** Smart Preset Generator: hitung preset bawaan dari analisis gambar ini lalu simpan parameternya. */
    fun generatePreset(builtinId: String, name: String) {
        val r = report ?: run { message = "Analisis belum selesai"; return }
        val b = Presets.byId(builtinId) ?: return
        presetStore.add(name, Presets.apply(b, r, 1f), "generated:$builtinId")
        userPresets = presetStore.list()
        message = "Preset dibuat dari analisis gambar ini"
    }

    fun renamePreset(id: String, name: String) { presetStore.rename(id, name); userPresets = presetStore.list() }
    fun deletePreset(id: String) { presetStore.delete(id); userPresets = presetStore.list() }

    fun applyUserPreset(p: UserPreset, intensity: Float) {
        applyDiscrete(p.params.scaled(intensity.coerceIn(0f, 1.2f)))
        activePresetId = null
    }

    fun presetShareText(p: UserPreset): String = UserPresetStore.toShareText(p)

    fun importPresetText(text: String): Boolean {
        val r = UserPresetStore.parseShareText(text)
        if (r == null) { message = "Teks bukan konfigurasi preset RealShot yang valid"; return false }
        presetStore.add(r.first, r.second, "imported")
        userPresets = presetStore.list()
        message = "Preset diimpor: ${r.first}"
        return true
    }

    fun duplicateProject(meta: ProjectMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                store.duplicate(meta)
                refreshProjects()
                withContext(Dispatchers.Main) { message = "Proyek diduplikasi" }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { message = "Gagal menduplikasi: ${e.message}" }
            }
        }
    }

    // ------------------------------------------------------------------ Hair Realism Engine

    /** Mask rambut aktif (otomatis + koreksi manual) pada resolusi preview; di-cache per versi. */
    private fun hairMaskFor(s: Session): FloatArray? {
        val key = listOf<Any?>(s.hair.version, System.identityHashCode(s.hairAuto))
        if (key == s.hairFinalKey) return s.hairFinal
        val m = s.hair.finalMask(s.hairAuto?.mask)
        s.hairFinal = m; s.hairFinalKey = key
        return m
    }

    private fun refreshHairReport(s: Session) {
        viewModelScope.launch(Dispatchers.Default) {
            val m = hairMaskFor(s)
            val r = if (m != null) HairMetrics.measure(s.previewPx, s.pw, s.ph, m, s.mask, s.hairAuto?.confidence ?: 1f) else null
            if (session === s) hairSourceReport = r
        }
    }

    fun persistHair() {
        val s = session ?: return
        refreshHairReport(s)
        if (!settings.autoSaveHistory) return
        hairPersistJob?.cancel()
        hairPersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(700)
            try { store.saveHair(s.meta.id, s.pw, s.ph, s.hair.toBytes()) } catch (_: Exception) {}
        }
    }

    private fun loadHair(s: Session) {
        val t = store.loadHair(s.meta.id) ?: return
        try {
            val (w, h, b) = t
            if (b.size != 2 * w * h) return
            val a = FloatArray(w * h) { (b[it].toInt() and 0xFF) / 255f }
            val k = FloatArray(w * h) { (b[w * h + it].toInt() and 0xFF) / 255f }
            if (w == s.pw && h == s.ph) s.hair.load(a, k)
            else s.hair.load(Resample.mask(a, w, h, s.pw, s.ph), Resample.mask(k, w, h, s.pw, s.ph))
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ Selective Editing

    fun regionMask(s: Session, key: String): FloatArray? =
        if (key == "hair") hairMaskFor(s) else s.regions?.masks?.get(key)

    fun chooseRegion(k: String) { selRegion = k; if (selShow) requestRender() }
    fun showRegionMask(b: Boolean) { if (selShow != b) { selShow = b; requestRender() } }

    fun resetRegion(k: String) {
        val reset = com.realshot.ai.engine.Params.group(com.realshot.ai.engine.Groups.selective(k)).associate { it.key to it.default }
        applyDiscrete(params.withAll(reset))
    }

    fun applyHairStyle(id: String) {
        val st = HairStyles.all.firstOrNull { it.id == id } ?: return
        val s = session ?: return
        applyDiscrete(HairStyles.apply(params, st))
        if (st.id == "off") { message = "Pengaturan rambut dikembalikan ke nol"; return }
        viewModelScope.launch(Dispatchers.Default) {
            val m = hairMaskFor(s)
            withContext(Dispatchers.Main) {
                if (m == null) {
                    message = "Gaya ${st.name} belum berpengaruh: mask rambut kosong. Pilih Kuas rambut lalu lukis area rambut."
                } else {
                    message = "Gaya ${st.name} diterapkan pada area rambut (disorot sebentar)"
                    // sorot area yang terpengaruh sebentar agar terlihat di mana efeknya bekerja
                    s.hair.showMask = true
                    kotlinx.coroutines.delay(1400)
                    s.hair.showMask = false
                }
            }
        }
    }

    fun runHairCheck() {
        val s = session ?: return
        val bmp = rendered ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val m = hairMaskFor(s)
            if (m == null) { message = "Tidak ada mask rambut untuk diperiksa"; return@launch }
            val px = ImageIO.pixels(bmp)
            val hr = HairMetrics.measure(px, bmp.width, bmp.height, m, s.mask, s.hairAuto?.confidence ?: 1f)
            if (hr == null) { message = "Area rambut terlalu kecil untuk diperiksa"; return@launch }
            hairCheck = HairQuality.check(hr, report?.lightBalanceLR)
        }
    }

    /** Terapkan koreksi selektif dari Hair Realism Check (menambah ke nilai saat ini). */
    fun applyHairFixes() {
        val items = hairCheck ?: return
        val delta = HashMap<String, Float>()
        for (i in items) if (i.level != com.realshot.ai.analysis.DiagLevel.GOOD) for ((k, v) in i.fix) delta[k] = (delta[k] ?: 0f) + v
        if (delta.isNotEmpty()) applyDiscrete(params.withAll(delta.mapValues { (k, v) -> params[k] + v }))
        hairCheck = null
    }

    // ------------------------------------------------------------------ render

    private fun requestRender() {
        renderRequests.trySend(Unit)
    }

    /** Hasil pengaturan global; dipakai ulang bila hanya rambut/selektif/double exposure yang berubah. */
    private fun renderBase(s: Session, p: EditParams): IntArray {
        val values = ArrayList<Float>()
        for ((i, d) in com.realshot.ai.engine.Params.defs.withIndex()) {
            if (d.group == com.realshot.ai.engine.Groups.HAIR || d.key.startsWith("sel_")) continue
            values.add(p.values[i])
        }
        val key = listOf<Any?>(System.identityHashCode(s), System.identityHashCode(s.mask), s.faceWidthPx, values, p.curves)
        val cached = baseCache
        if (key == baseKey && cached != null) return cached
        return ImageProcessor.render(s.previewPx, s.pw, s.ph, p, RenderContext(s.mask, s.faceWidthPx))
            .also { baseKey = key; baseCache = it }
    }

    private fun renderOnce() {
        val s = session ?: return
        val p = params
        rendering = true
        try {
            var out = renderBase(s, p)
            if (HairEngine.isActive(p)) {
                val hm = hairMaskFor(s)
                if (hm != null) out = HairEngine.apply(out, s.pw, s.ph, p, hm, s.mask)
            }
            if (SelectiveEngine.isActive(p)) {
                val mm = HashMap<String, FloatArray>()
                for (k in SelectiveEngine.activeRegions(p)) regionMask(s, k)?.let { mm[k] = it }
                if (mm.isNotEmpty()) out = SelectiveEngine.apply(out, s.pw, s.ph, p, mm)
            }
            val de = s.de
            val ov = de.overlay
            if (ov != null) {
                val lk = listOf<Any>(System.identityHashCode(ov), de.tx, de.ty, de.scaleK, de.rot)
                val layer = if (lk == layerKey && layerCache != null) layerCache!! else {
                    DeCompose.layerPixels(ov, s.pw, s.ph, de.tx, de.ty, de.scaleK, de.rot).also { layerKey = lk; layerCache = it }
                }
                val g = de.gradSpec()
                val mk = listOf<Any?>(de.feather, g, de.version, System.identityHashCode(s))
                val m = if (mk == maskKey && maskCache != null) maskCache!! else {
                    BrushMask.combine(de.brushCopy(), s.pw, s.ph, de.feather * max(s.pw, s.ph), g)
                        .also { maskKey = mk; maskCache = it }
                }
                out = DoubleExposureEngine.compose(out, layer, m, s.pw, s.ph, de.settings)
            }
            val h = Histogram.compute(out)
            val overlayMask = if (selShow) regionMask(s, selRegion) else if (s.hair.showMask) hairMaskFor(s) else null
            run {
                val hm = overlayMask
                if (hm != null) {
                    out = out.copyOf()
                    for (i in out.indices) {
                        val a = hm[i] * 0.55f
                        if (a < 0.01f) continue
                        val c = out[i]
                        val r = (((c shr 16) and 255) * (1f - a) + 255f * a).toInt()
                        val g = (((c shr 8) and 255) * (1f - a) + 60f * a).toInt()
                        val b = ((c and 255) * (1f - a) + 80f * a).toInt()
                        out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            val bmp = ImageIO.toBitmap(out, s.pw, s.ph)
            if (session === s) {
                rendered = bmp
                histogram = h
                computeShown(s, bmp)
            }
        } catch (e: Throwable) {
            message = "Render gagal: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            rendering = false
        }
    }

    // ------------------------------------------------------------------ crop

    /** 0 = hasil akhir (sudah dicrop), 1 = hanya transformasi (saat mengedit crop), 2 = bingkai asli (kuas/mask memakai koordinat sumber). */
    private fun viewKind(): Int = when (editorTool) {
        "Crop" -> 1
        "Hair", "Select", "Double" -> 2
        else -> 0
    }

    private fun computeShown(s: Session, after: Bitmap) {
        val kind = viewKind()
        val spec = crop
        if (kind == 2 || spec.isIdentity || (kind == 1 && !spec.hasTransform)) {
            shownAfter = after; shownBefore = s.previewBmp; shownBeforeKey = null
            return
        }
        fun conv(b: Bitmap): Bitmap {
            val px = ImageIO.pixels(b)
            val r = if (kind == 1) CropOps.transform(px, b.width, b.height, spec) else CropOps.apply(px, b.width, b.height, spec)
            return if (r.px === px) b else ImageIO.toBitmap(r.px, r.w, r.h)
        }
        val a = conv(after)
        val key = spec to kind
        if (shownBeforeKey != key || shownBefore == null) {
            shownBefore = conv(s.previewBmp); shownBeforeKey = key
        }
        shownAfter = a
    }

    /** Hitung ulang tampilan (dipanggil saat tab alat atau crop berubah). */
    fun refreshShown() {
        if (brushing) { brushing = false; requestRender() }
        val s = session ?: return
        val r = rendered ?: return
        viewModelScope.launch(Dispatchers.Default) { computeShown(s, r) }
    }

    fun updateCrop(spec: CropSpec) {
        crop = spec
        refreshShown()
        cropPersistJob?.cancel()
        val s = session ?: return
        cropPersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(400)
            store.saveCrop(s.meta.id, spec)
        }
    }

    fun resetCrop() { cropAspect = null; updateCrop(CropSpec()) }

    /** Ukuran kanvas (setelah putar/flip, sebelum potong) dalam piksel preview. */
    fun cropCanvas(): Pair<Int, Int>? {
        val s = session ?: return null
        return CropOps.canvasSize(s.pw, s.ph, crop)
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
        val hm = if (HairEngine.isActive(p)) hairMaskFor(s) else null
        val hairSrc = hm?.let { MaskSource(it, s.pw, s.ph, 0f) }
        val selSrc = HashMap<String, MaskSource>()
        for (k in SelectiveEngine.activeRegions(p)) regionMask(s, k)?.let { selSrc[k] = MaskSource(it, s.pw, s.ph, 0f) }
        val deSpec = s.de.spec(store.deOverlayFile(s.meta.id))
        if (deSpec != null && !deSpec.overlayFile.exists()) {
            exportUi = ExportUi(error = "File Image 2 tidak ditemukan. Pilih ulang Image 2.")
            return
        }
        exportUi = ExportUi(running = true, message = "Memulai…")
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val res = Exporter.export(getApplication(), store, s.meta, p, maskSrc, hairSrc, selSrc, deSpec, crop, o) { prog, msg ->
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

    // ------------------------------------------------------------------ video

    var videoUi by mutableStateOf(VideoExportUi()); private set
    private var videoJob: Job? = null
    @Volatile private var videoCancel = false

    fun importVideoUri(uri: Uri) {
        viewModelScope.launch {
            busy = "Mengimpor video…"
            try {
                val meta = withContext(Dispatchers.IO) { store.importVideo(uri) }
                pendingAfterLoad = null
                load(meta)
            } catch (e: Throwable) {
                busy = null
                message = "Gagal membuka video: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Ganti frame acuan (gambar yang dipakai untuk mengedit). Pengaturan edit tetap, koreksi kuas rambut manual dihapus. */
    fun setVideoFrame(posMs: Long) {
        val s = session ?: return
        if (!s.meta.isVideo) return
        viewModelScope.launch {
            busy = "Mengambil frame…"
            try {
                val p = params
                val m = withContext(Dispatchers.IO) { store.setVideoFrame(store.saveParams(s.meta, p), posMs) }
                load(m)
            } catch (e: Throwable) {
                busy = null
                message = "Gagal mengambil frame: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun exportVideo(o: com.realshot.ai.export.VideoOptions) {
        val s = session ?: return
        if (!s.meta.isVideo || videoUi.running) return
        val p = params
        val c = crop
        val deSpec = s.de.spec(store.deOverlayFile(s.meta.id))
        videoCancel = false
        videoUi = VideoExportUi(running = true, message = "Memulai…")
        videoJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val res = com.realshot.ai.export.VideoExporter.export(
                    getApplication(), store, s.meta, p, c, deSpec, o,
                    onProgress = { prog, msg -> videoUi = VideoExportUi(running = true, progress = prog, message = msg) },
                    cancelled = { videoCancel },
                )
                videoUi = VideoExportUi(result = res, progress = 1f, message = "Tersimpan di Galeri › Movies/RealShotAI")
            } catch (e: com.realshot.ai.export.VideoCancelled) {
                videoUi = VideoExportUi(error = "Export dibatalkan.")
            } catch (e: OutOfMemoryError) {
                videoUi = VideoExportUi(error = "Memori tidak cukup. Pilih resolusi lebih kecil (mis. 720p).")
            } catch (e: Throwable) {
                videoUi = VideoExportUi(error = "Export video gagal: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun cancelVideo() { videoCancel = true }

    /** Tulis segera yang masih tertunda (dipanggil sebelum aplikasi ditutup). File kecil, aman di thread utama. */
    fun flushPending() {
        val s = session ?: return
        try {
            cropPersistJob?.cancel()
            store.saveCrop(s.meta.id, crop)
            if (settings.autoSaveHistory) synchronized(s) { s.meta = store.saveParams(s.meta, params, null) }
        } catch (_: Exception) {
        }
    }

    fun dismissVideoExport() {
        if (!videoUi.running) videoUi = VideoExportUi()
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
