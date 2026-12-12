package com.realshot.ai.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.realshot.ai.Screen
import com.realshot.ai.data.ExportFormat
import com.realshot.ai.data.ImageIO
import com.realshot.ai.engine.BlendMode
import com.realshot.ai.engine.BrushMask
import com.realshot.ai.engine.DoubleExposureEngine
import com.realshot.ai.engine.ExposureSettings
import com.realshot.ai.engine.GradientSpec
import com.realshot.ai.engine.Resample
import com.realshot.ai.export.Exporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class DeTool(val label: String) { Move("Pindah / Skala"), Erase("Erase Brush"), Restore("Restore Brush") }

class DeTemplate(
    val name: String,
    val hint: String,
    val settings: ExposureSettings,
    val gradient: GradientSpec?,
    val feather: Float,
)

val DE_TEMPLATES = listOf(
    DeTemplate(
        "Portrait + Nature", "Image 1: potret · Image 2: hutan/daun/bunga. Alam muncul di area atas potret.",
        ExposureSettings(BlendMode.Screen, 0.85f, 0f, 0.10f, 0f), GradientSpec(90f, 0.35f, 0.95f, true), 0.02f,
    ),
    DeTemplate(
        "Portrait + City", "Image 1: potret · Image 2: skyline/malam kota. Kota didesaturasi lembut.",
        ExposureSettings(BlendMode.Screen, 0.80f, -0.05f, 0.15f, -0.3f), GradientSpec(90f, 0.2f, 0.9f, true), 0.02f,
    ),
    DeTemplate(
        "Portrait + Landscape", "Image 1: potret · Image 2: pemandangan luas. Menyatu lewat Overlay.",
        ExposureSettings(BlendMode.Overlay, 0.90f, 0f, 0f, 0.2f), null, 0.01f,
    ),
    DeTemplate(
        "Silhouette + Sunset", "Image 1: siluet (gelap) dengan latar terang · Image 2: langit senja. Layer tampak di dalam siluet.",
        ExposureSettings(BlendMode.Screen, 1.0f, 0f, 0.05f, 0f), null, 0.005f,
    ),
    DeTemplate(
        "Human + Architecture", "Image 1: sosok manusia · Image 2: bangunan/arsitektur. Soft Light menjaga detail wajah.",
        ExposureSettings(BlendMode.SoftLight, 1.0f, 0f, 0.20f, 0f), null, 0.01f,
    ),
    DeTemplate(
        "Artistic Double Exposure", "Kombinasi bebas. Difference + color blend untuk hasil grafis.",
        ExposureSettings(BlendMode.Difference, 0.55f, 0f, 0f, 0.5f), null, 0.0f,
    ),
)

internal data class DeSnapshot(
    val s: ExposureSettings, val tx: Float, val ty: Float, val k: Float, val rot: Float,
    val feather: Float, val grad: GradientSpec?, val version: Int, val hasBase: Boolean, val hasOverlay: Boolean,
)

class DoubleExposureViewModel(private val app: Application) : AndroidViewModel(app) {
    var baseBmp by mutableStateOf<Bitmap?>(null); private set
    var overlayBmp by mutableStateOf<Bitmap?>(null); private set
    var result by mutableStateOf<Bitmap?>(null); private set
    var rendering by mutableStateOf(false); private set
    var status by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false); private set

    var settings by mutableStateOf(ExposureSettings())
    var tx by mutableFloatStateOf(0f)
    var ty by mutableFloatStateOf(0f)
    var scaleK by mutableFloatStateOf(1f)
    var rot by mutableFloatStateOf(0f)
    var feather by mutableFloatStateOf(0.01f) // fraksi sisi terpanjang (sigma blur)
    var gradEnabled by mutableStateOf(false)
    var gradAngle by mutableFloatStateOf(90f)
    var gradStart by mutableFloatStateOf(0.3f)
    var gradEnd by mutableFloatStateOf(0.9f)
    var gradInvert by mutableStateOf(true)
    var tool by mutableStateOf(DeTool.Move)
    var brushSize by mutableFloatStateOf(0.08f)   // radius, fraksi sisi terpanjang
    var brushHardness by mutableFloatStateOf(0.5f)
    var brushVersion by mutableIntStateOf(0); private set
    var templateName by mutableStateOf<String?>(null)

    private var basePx: IntArray? = null
    private var cw = 0
    private var ch = 0
    private var brushMask: FloatArray? = null
    private val maskLock = Any()
    private val undoMasks = ArrayDeque<FloatArray>()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val baseFile = File(app.cacheDir, "de_base.bin")
    private val overlayFile = File(app.cacheDir, "de_overlay.bin")

    init {
        viewModelScope.launch(Dispatchers.Default) { for (u in requests) renderOnce() }
        viewModelScope.launch {
            snapshotFlow { snapshot() }.collect { requests.trySend(Unit) }
        }
    }

    private fun gradSpec(): GradientSpec? = if (gradEnabled) GradientSpec(gradAngle, gradStart, gradEnd, gradInvert) else null

    private fun snapshot() = DeSnapshot(
        settings, tx, ty, scaleK, rot, feather, gradSpec(), brushVersion, baseBmp != null, overlayBmp != null,
    )

    fun setBase(uri: Uri) = viewModelScope.launch {
        try {
            val bmp = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { i -> baseFile.outputStream().use { i.copyTo(it) } }
                ImageIO.decode(baseFile, 1024)
            }
            val px = withContext(Dispatchers.Default) { ImageIO.pixels(bmp) }
            synchronized(maskLock) {
                cw = bmp.width; ch = bmp.height
                basePx = px
                brushMask = FloatArray(cw * ch) { 1f }
                undoMasks.clear()
            }
            baseBmp = bmp
            brushVersion++
        } catch (e: Throwable) {
            status = "Gagal membuka Image 1: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun setOverlay(uri: Uri) = viewModelScope.launch {
        try {
            val bmp = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { i -> overlayFile.outputStream().use { i.copyTo(it) } }
                ImageIO.decode(overlayFile, 1600)
            }
            overlayBmp = bmp
            brushVersion++
        } catch (e: Throwable) {
            status = "Gagal membuka Image 2: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun applyTemplate(t: DeTemplate) {
        settings = t.settings
        feather = t.feather
        val g = t.gradient
        gradEnabled = g != null
        if (g != null) { gradAngle = g.angleDeg; gradStart = g.start; gradEnd = g.end; gradInvert = g.invert }
        templateName = t.name
    }

    fun resetLayer() {
        tx = 0f; ty = 0f; scaleK = 1f; rot = 0f
    }

    fun resetMask() {
        synchronized(maskLock) {
            val m = brushMask ?: return
            undoMasks.addLast(m.copyOf())
            while (undoMasks.size > 8) undoMasks.removeFirst()
            java.util.Arrays.fill(m, 1f)
        }
        brushVersion++
    }

    fun undoStroke() {
        synchronized(maskLock) {
            val prev = undoMasks.removeLastOrNull() ?: return
            brushMask = prev
        }
        brushVersion++
    }

    fun beginStroke() {
        synchronized(maskLock) {
            val m = brushMask ?: return
            undoMasks.addLast(m.copyOf())
            while (undoMasks.size > 8) undoMasks.removeFirst()
        }
    }

    /** Koordinat dalam fraksi 0..1 dari kanvas. */
    fun paint(fx0: Float, fy0: Float, fx1: Float, fy1: Float) {
        synchronized(maskLock) {
            val m = brushMask ?: return
            val long = max(cw, ch).toFloat()
            BrushMask.stroke(
                m, cw, ch, fx0 * cw, fy0 * ch, fx1 * cw, fy1 * ch,
                brushSize * long, brushHardness, tool == DeTool.Erase,
            )
        }
        brushVersion++
    }

    val canvasAspect: Float get() = if (ch > 0) cw.toFloat() / ch else 1f

    // ------------------------------------------------------------------ render

    private fun layerPixels(overlay: Bitmap, w: Int, h: Int): IntArray {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = ACanvas(out)
        val ow = overlay.width.toFloat()
        val oh = overlay.height.toFloat()
        val s0 = max(w / ow, h / oh)
        val m = Matrix()
        m.postTranslate(-ow / 2f, -oh / 2f)
        m.postScale(s0 * scaleK, s0 * scaleK)
        m.postRotate(rot)
        m.postTranslate(w / 2f + tx * w, h / 2f + ty * h)
        c.drawBitmap(overlay, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val px = ImageIO.pixels(out)
        out.recycle()
        return px
    }

    private fun renderOnce() {
        val ov = overlayBmp
        val base: IntArray?
        val ww: Int
        val hh: Int
        val brushCopy: FloatArray?
        synchronized(maskLock) {
            base = basePx; ww = cw; hh = ch; brushCopy = brushMask?.copyOf()
        }
        if (base == null || ww == 0) return
        rendering = true
        try {
            if (ov == null) {
                result = baseBmp
                return
            }
            val brush = brushCopy ?: return
            val sigma = feather * max(ww, hh)
            val mask = BrushMask.combine(brush, ww, hh, sigma, gradSpec())
            val layer = layerPixels(ov, ww, hh)
            val out = DoubleExposureEngine.compose(base, layer, mask, ww, hh, settings)
            result = ImageIO.toBitmap(out, ww, hh)
        } catch (e: Throwable) {
            status = "Render gagal: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            rendering = false
        }
    }

    /** Render ulang pada resolusi lebih tinggi dari file sumber. */
    private fun renderFinal(longSide: Int): Bitmap {
        val ovFileBmp = ImageIO.decode(overlayFile, longSide)
        val baseHi = ImageIO.decode(baseFile, longSide)
        val w = baseHi.width
        val h = baseHi.height
        val basePxHi = ImageIO.pixels(baseHi)
        baseHi.recycle()
        val brush = synchronized(maskLock) { brushMask?.copyOf() } ?: FloatArray(cw * ch) { 1f }
        val brushHi = Resample.mask(brush, cw, ch, w, h)
        val mask = BrushMask.combine(brushHi, w, h, feather * max(w, h), gradSpec())
        val layer = layerPixels(ovFileBmp, w, h)
        ovFileBmp.recycle()
        return ImageIO.toBitmap(DoubleExposureEngine.compose(basePxHi, layer, mask, w, h, settings), w, h)
    }

    fun saveToGallery(format: ExportFormat, quality: Int) {
        if (baseBmp == null || overlayBmp == null || saving) return
        saving = true
        status = "Merender resolusi tinggi…"
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val bmp = renderFinal(3000)
                Exporter.saveBitmap(app, bmp, format, quality, "DoubleExposure")
                status = "Tersimpan (${bmp.width}×${bmp.height}) di Pictures/RealShotAI"
                bmp.recycle()
            } catch (e: OutOfMemoryError) {
                status = "Memori tidak cukup untuk resolusi ini."
            } catch (e: Throwable) {
                status = "Gagal menyimpan: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                saving = false
            }
        }
    }

    fun sendToEditor(main: AppViewModel, go: () -> Unit) {
        if (baseBmp == null || overlayBmp == null || saving) return
        saving = true
        status = "Menyiapkan proyek…"
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val bmp = renderFinal(2048)
                withContext(Dispatchers.Main) {
                    main.openBitmapAsProject(bmp, "Double Exposure")
                    go()
                }
                status = null
            } catch (e: Throwable) {
                status = "Gagal: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                saving = false
            }
        }
    }
}

@Composable
fun DoubleExposureScreen(app: AppViewModel, go: (Screen) -> Unit, vm: DoubleExposureViewModel = viewModel()) {
    val pick1 = rememberImagePicker { vm.setBase(it) }
    val pick2 = rememberImagePicker { vm.setOverlay(it) }
    var canvasPx by remember { mutableStateOf(IntSize(1, 1)) }
    val ready = vm.baseBmp != null && vm.overlayBmp != null

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Double Exposure Studio", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = pick1) { Text(if (vm.baseBmp == null) "Upload Image 1" else "Ganti Image 1") }
            Button(onClick = pick2) { Text(if (vm.overlayBmp == null) "Upload Image 2" else "Ganti Image 2") }
        }
        vm.status?.let { Text(it, fontSize = 12.sp, color = Amber) }

        // ---- kanvas
        val bmp = vm.result ?: vm.baseBmp
        if (bmp == null) {
            Text("Pilih Image 1 (dasar) dan Image 2 (layer atas) untuk mulai.", color = Muted, fontSize = 13.sp)
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(vm.canvasAspect)
                    .background(Color.Black)
                    .onSizeChanged { canvasPx = it }
                    .pointerInput(vm.tool, ready) {
                        if (!ready) return@pointerInput
                        if (vm.tool == DeTool.Move) {
                            detectTransformGestures { _, pan, zoom, rotation ->
                                vm.tx += pan.x / canvasPx.width
                                vm.ty += pan.y / canvasPx.height
                                vm.scaleK = (vm.scaleK * zoom).coerceIn(0.2f, 5f)
                                vm.rot += rotation
                            }
                        } else {
                            var last = androidx.compose.ui.geometry.Offset.Zero
                            detectDragGestures(
                                onDragStart = { o ->
                                    vm.beginStroke()
                                    last = o
                                    vm.paint(o.x / canvasPx.width, o.y / canvasPx.height, o.x / canvasPx.width, o.y / canvasPx.height)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val p = change.position
                                    vm.paint(last.x / canvasPx.width, last.y / canvasPx.height, p.x / canvasPx.width, p.y / canvasPx.height)
                                    last = p
                                },
                            )
                        }
                    },
            ) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                if (vm.rendering || vm.saving) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Amber)
            }
        }

        if (ready) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(DeTool.values().toList()) { t ->
                    FilterChip(selected = vm.tool == t, onClick = { vm.tool = t }, label = { Text(t.label, fontSize = 12.sp) })
                }
            }
            Text(
                when (vm.tool) {
                    DeTool.Move -> "Seret untuk memindah layer · cubit untuk skala & rotasi"
                    DeTool.Erase -> "Gosok pada kanvas untuk menyembunyikan layer atas"
                    DeTool.Restore -> "Gosok pada kanvas untuk memunculkan kembali layer atas"
                },
                fontSize = 11.sp, color = Muted,
            )
            if (vm.tool != DeTool.Move) {
                SectionCard("Kuas") {
                    DeSlider("Ukuran", vm.brushSize, 0.01f..0.25f, "${(vm.brushSize * 100).roundToInt()}") { vm.brushSize = it }
                    DeSlider("Kekerasan", vm.brushHardness, 0f..1f, "${(vm.brushHardness * 100).roundToInt()}%") { vm.brushHardness = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.undoStroke() }) { Text("Undo goresan") }
                        OutlinedButton(onClick = { vm.resetMask() }) { Text("Reset mask") }
                    }
                }
            }

            SectionCard("Template") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DE_TEMPLATES) { t ->
                        FilterChip(selected = vm.templateName == t.name, onClick = { vm.applyTemplate(t) }, label = { Text(t.name, fontSize = 12.sp) })
                    }
                }
                val t = DE_TEMPLATES.firstOrNull { it.name == vm.templateName }
                if (t != null) Text(t.hint, fontSize = 11.sp, color = Muted)
            }

            SectionCard("Blend") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(BlendMode.values().toList()) { m ->
                        FilterChip(
                            selected = vm.settings.blend == m,
                            onClick = { vm.settings = vm.settings.copy(blend = m); vm.templateName = null },
                            label = { Text(m.label, fontSize = 12.sp) },
                        )
                    }
                }
                DeSlider("Opacity", vm.settings.opacity, 0f..1f, "${(vm.settings.opacity * 100).roundToInt()}%") { vm.settings = vm.settings.copy(opacity = it) }
                DeSlider("Brightness", vm.settings.brightness, -1f..1f, "${(vm.settings.brightness * 100).roundToInt()}") { vm.settings = vm.settings.copy(brightness = it) }
                DeSlider("Contrast", vm.settings.contrast, -1f..1f, "${(vm.settings.contrast * 100).roundToInt()}") { vm.settings = vm.settings.copy(contrast = it) }
                DeSlider("Color Blending", vm.settings.colorBlend, -1f..1f, colorBlendLabel(vm.settings.colorBlend)) { vm.settings = vm.settings.copy(colorBlend = it) }
                SwitchRow("Balik terang/gelap layer atas", vm.settings.invertOverlay) { vm.settings = vm.settings.copy(invertOverlay = it) }
            }

            SectionCard("Posisi layer") {
                DeSlider("Posisi X", vm.tx, -1f..1f, "${(vm.tx * 100).roundToInt()}") { vm.tx = it }
                DeSlider("Posisi Y", vm.ty, -1f..1f, "${(vm.ty * 100).roundToInt()}") { vm.ty = it }
                DeSlider("Skala", vm.scaleK, 0.2f..5f, "${"%.2f".format(vm.scaleK)}×") { vm.scaleK = it }
                DeSlider("Rotasi", vm.rot, -180f..180f, "${vm.rot.roundToInt()}°") { vm.rot = it }
                TextButton(onClick = { vm.resetLayer() }) { Text("Reset posisi layer") }
            }

            SectionCard("Mask") {
                DeSlider("Feather", vm.feather, 0f..0.06f, "${(vm.feather * 1000).roundToInt()}") { vm.feather = it }
                SwitchRow("Gradient Mask", vm.gradEnabled) { vm.gradEnabled = it }
                if (vm.gradEnabled) {
                    DeSlider("Arah", vm.gradAngle, 0f..360f, "${vm.gradAngle.roundToInt()}°") { vm.gradAngle = it }
                    DeSlider("Awal", vm.gradStart, 0f..1f, "${(vm.gradStart * 100).roundToInt()}%") { vm.gradStart = it }
                    DeSlider("Akhir", vm.gradEnd, 0f..1f, "${(vm.gradEnd * 100).roundToInt()}%") { vm.gradEnd = it }
                    SwitchRow("Balik gradien", vm.gradInvert) { vm.gradInvert = it }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { app.settings.let { vm.saveToGallery(it.exportFormat, it.jpegQuality) } }, enabled = !vm.saving) { Text("Save to Gallery") }
                OutlinedButton(onClick = { vm.sendToEditor(app) { go(Screen.Edit) } }, enabled = !vm.saving) { Text("Kirim ke Editor") }
            }
            Text(
                "Hasil disimpan pada resolusi hingga 3000 px (sisi terpanjang). Kirim ke Editor memakai 2048 px untuk koreksi warna lanjutan.",
                fontSize = 11.sp, color = Muted,
            )
        }
    }
}

private fun colorBlendLabel(v: Float): String = when {
    v < -0.05f -> "mono ${(-v * 100).roundToInt()}%"
    v > 0.05f -> "warna dasar ${(v * 100).roundToInt()}%"
    else -> "0"
}

@Composable
private fun DeSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp, color = Muted)
            Text(display, fontSize = 13.sp, color = Muted)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber, inactiveTrackColor = Color(0xFF30343D)),
        )
    }
}
