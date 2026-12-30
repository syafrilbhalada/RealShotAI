package com.realshot.ai.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.data.DeSpec
import com.realshot.ai.engine.BlendMode
import com.realshot.ai.engine.BrushMask
import com.realshot.ai.engine.ExposureSettings
import com.realshot.ai.engine.GradientSpec
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class DeTool(val label: String) { Move("Pindah / Skala"), Erase("Erase"), Restore("Restore") }

class DeTemplate(
    val name: String,
    val hint: String,
    val settings: ExposureSettings,
    val gradient: GradientSpec?,
    val feather: Float,
)

val DE_TEMPLATES = listOf(
    DeTemplate(
        "Portrait + Nature", "Image 2: hutan, daun, atau bunga. Alam muncul di bagian atas foto.",
        ExposureSettings(BlendMode.Screen, 0.85f, 0f, 0.10f, 0f), GradientSpec(90f, 0.35f, 0.95f, true), 0.02f,
    ),
    DeTemplate(
        "Portrait + City", "Image 2: skyline atau kota malam. Kota didesaturasi lembut.",
        ExposureSettings(BlendMode.Screen, 0.80f, -0.05f, 0.15f, -0.3f), GradientSpec(90f, 0.2f, 0.9f, true), 0.02f,
    ),
    DeTemplate(
        "Portrait + Landscape", "Image 2: pemandangan luas. Menyatu lewat Overlay.",
        ExposureSettings(BlendMode.Overlay, 0.90f, 0f, 0f, 0.2f), null, 0.01f,
    ),
    DeTemplate(
        "Silhouette + Sunset", "Foto berupa siluet gelap berlatar terang; Image 2: langit senja. Layer tampak di dalam siluet.",
        ExposureSettings(BlendMode.Screen, 1.0f, 0f, 0.05f, 0f), null, 0.005f,
    ),
    DeTemplate(
        "Human + Architecture", "Image 2: bangunan atau arsitektur. Soft Light menjaga detail wajah.",
        ExposureSettings(BlendMode.SoftLight, 1.0f, 0f, 0.20f, 0f), null, 0.01f,
    ),
    DeTemplate(
        "Artistic", "Kombinasi bebas. Difference + color blend untuk hasil grafis.",
        ExposureSettings(BlendMode.Difference, 0.55f, 0f, 0f, 0.5f), null, 0.0f,
    ),
)

/** Pola bawaan (assets/patterns) yang bisa dipakai langsung sebagai Image 2. */
class DePattern(val name: String, val asset: String, val blend: BlendMode, val opacity: Float)

val DE_PATTERNS = listOf(
    DePattern("Bintik abu", "patterns/bintik_abu.png", BlendMode.SoftLight, 0.25f),
    DePattern("Garis abu", "patterns/garis_abu.png", BlendMode.SoftLight, 0.12f),
    DePattern("Bintik transparan", "patterns/bintik_transparan.png", BlendMode.Normal, 1.0f),
    DePattern("Garis transparan", "patterns/garis_transparan.png", BlendMode.Normal, 1.0f),
)

/** Kunci perubahan visual: dipakai untuk memicu render ulang, cache layer/mask, dan penyimpanan. */
data class DeKey(
    val overlayId: Int,
    val settings: ExposureSettings,
    val tx: Float, val ty: Float, val k: Float, val rot: Float,
    val feather: Float,
    val grad: GradientSpec?,
    val version: Int,
)

/**
 * Keadaan layer Double Exposure milik satu sesi/proyek. Image 1 adalah hasil edit foto yang sedang dibuka;
 * di sini hanya layer atas (Image 2), pengaturan blend, transformasi, dan mask.
 */
class DeState(val pw: Int, val ph: Int) {
    var overlay by mutableStateOf<Bitmap?>(null)
    var settings by mutableStateOf(ExposureSettings())
    var tx by mutableFloatStateOf(0f)
    var ty by mutableFloatStateOf(0f)
    var scaleK by mutableFloatStateOf(1f)
    var rot by mutableFloatStateOf(0f)
    var feather by mutableFloatStateOf(0.01f)
    var gradEnabled by mutableStateOf(false)
    var gradAngle by mutableFloatStateOf(90f)
    var gradStart by mutableFloatStateOf(0.3f)
    var gradEnd by mutableFloatStateOf(0.9f)
    var gradInvert by mutableStateOf(true)
    var tool by mutableStateOf(DeTool.Move)
    var brushSize by mutableFloatStateOf(0.08f)
    var brushHardness by mutableFloatStateOf(0.5f)
    var template by mutableStateOf<String?>(null)
    var version by mutableIntStateOf(0)

    private val lock = Any()
    private var brush = FloatArray(pw * ph) { 1f }
    private val undoMasks = ArrayDeque<FloatArray>()

    fun gradSpec(): GradientSpec? = if (gradEnabled) GradientSpec(gradAngle, gradStart, gradEnd, gradInvert) else null

    fun key() = DeKey(
        System.identityHashCode(overlay), settings, tx, ty, scaleK, rot, feather, gradSpec(), version,
    )

    fun brushCopy(): FloatArray = synchronized(lock) { brush.copyOf() }

    fun setBrush(src: FloatArray) = synchronized(lock) {
        if (src.size == pw * ph) brush = src.copyOf()
        version++
    }

    fun spec(file: File): DeSpec? {
        if (overlay == null) return null
        return DeSpec(file, settings, tx, ty, scaleK, rot, feather, gradSpec(), brushCopy(), pw, ph)
    }

    fun applyTemplate(t: DeTemplate) {
        settings = t.settings
        feather = t.feather
        val g = t.gradient
        gradEnabled = g != null
        if (g != null) { gradAngle = g.angleDeg; gradStart = g.start; gradEnd = g.end; gradInvert = g.invert }
        template = t.name
    }

    fun resetLayer() { tx = 0f; ty = 0f; scaleK = 1f; rot = 0f }

    fun resetMask() {
        synchronized(lock) {
            undoMasks.addLast(brush.copyOf())
            while (undoMasks.size > 8) undoMasks.removeFirst()
            java.util.Arrays.fill(brush, 1f)
            version++
        }
    }

    fun undoStroke() {
        synchronized(lock) {
            val prev = undoMasks.removeLastOrNull() ?: return
            brush = prev
            version++
        }
    }

    fun beginStroke() {
        synchronized(lock) {
            undoMasks.addLast(brush.copyOf())
            while (undoMasks.size > 8) undoMasks.removeFirst()
        }
    }

    /** Koordinat dalam fraksi 0..1 dari kanvas. */
    fun paint(fx0: Float, fy0: Float, fx1: Float, fy1: Float) {
        synchronized(lock) {
            val long = max(pw, ph).toFloat()
            BrushMask.stroke(
                brush, pw, ph, fx0 * pw, fy0 * ph, fx1 * pw, fy1 * ph,
                brushSize * long, brushHardness, tool == DeTool.Erase,
            )
            version++
        }
    }

    fun clear() {
        overlay = null
        settings = ExposureSettings()
        resetLayer()
        feather = 0.01f
        gradEnabled = false
        template = null
        synchronized(lock) {
            brush = FloatArray(pw * ph) { 1f }
            undoMasks.clear()
            version++
        }
    }
}

@Composable
fun DoubleExposurePanel(vm: AppViewModel) {
    val s = vm.session ?: return
    val de = s.de
    val pick = rememberImagePicker { vm.setDeOverlay(it) }

    if (de.overlay == null) {
        Text(
            "Foto yang sedang Anda edit otomatis menjadi Image 1 — semua penyesuaian edit tetap berlaku. Pilih Image 2 untuk digabungkan sebagai layer.",
            fontSize = 12.sp, color = Muted,
        )
        Button(onClick = pick) { Text("Pilih Image 2") }
        PatternRow(vm)
        Text("Template tersedia setelah Image 2 dipilih.", fontSize = 11.sp, color = Muted)
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = pick) { Text("Ganti Image 2", fontSize = 12.sp) }
        TextButton(onClick = { vm.clearDe() }) { Text("Hapus layer", fontSize = 12.sp) }
    }

    PatternRow(vm)

    SubLabel("Mode sentuh pada pratinjau")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(DeTool.values().toList()) { t ->
            RsChip(selected = de.tool == t, onClick = { de.tool = t }, label = { Text(t.label, fontSize = 12.sp) })
        }
    }
    Text(
        when (de.tool) {
            DeTool.Move -> "Seret untuk memindah layer · cubit untuk skala dan rotasi"
            DeTool.Erase -> "Gosok pada foto untuk menyembunyikan layer atas"
            DeTool.Restore -> "Gosok pada foto untuk memunculkan kembali layer atas"
        },
        fontSize = 11.sp, color = Muted,
    )
    if (de.tool != DeTool.Move) {
        DeSlider("Ukuran kuas", de.brushSize, 0.01f..0.25f, "${(de.brushSize * 100).roundToInt()}", 0f) { de.brushSize = it }
        DeSlider("Kekerasan", de.brushHardness, 0f..1f, "${(de.brushHardness * 100).roundToInt()}%", 0f) { de.brushHardness = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { de.undoStroke(); vm.persistDe() }) { Text("Undo goresan", fontSize = 12.sp) }
            OutlinedButton(onClick = { de.resetMask(); vm.persistDe() }) { Text("Reset mask", fontSize = 12.sp) }
        }
    }

    SubLabel("Template")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(DE_TEMPLATES) { t ->
            RsChip(selected = de.template == t.name, onClick = { de.applyTemplate(t) }, label = { Text(t.name, fontSize = 12.sp) })
        }
    }
    DE_TEMPLATES.firstOrNull { it.name == de.template }?.let { Text(it.hint, fontSize = 11.sp, color = Muted) }

    SubLabel("Blend")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(BlendMode.values().toList()) { m ->
            RsChip(
                selected = de.settings.blend == m,
                onClick = { de.settings = de.settings.copy(blend = m); de.template = null },
                label = { Text(m.label, fontSize = 12.sp) },
            )
        }
    }
    val st = de.settings
    DeSlider("Opacity", st.opacity, 0f..1f, "${(st.opacity * 100).roundToInt()}%", 0f) { de.settings = st.copy(opacity = it) }
    DeSlider("Brightness", st.brightness, -1f..1f, "${(st.brightness * 100).roundToInt()}", 0f) { de.settings = st.copy(brightness = it) }
    DeSlider("Contrast", st.contrast, -1f..1f, "${(st.contrast * 100).roundToInt()}", 0f) { de.settings = st.copy(contrast = it) }
    DeSlider("Color Blending", st.colorBlend, -1f..1f, colorBlendLabel(st.colorBlend), 0f) { de.settings = st.copy(colorBlend = it) }
    SwitchRow("Balik terang/gelap layer", st.invertOverlay) { de.settings = st.copy(invertOverlay = it) }

    SubLabel("Posisi layer")
    DeSlider("Posisi X", de.tx, -1f..1f, "${(de.tx * 100).roundToInt()}", 0f) { de.tx = it }
    DeSlider("Posisi Y", de.ty, -1f..1f, "${(de.ty * 100).roundToInt()}", 0f) { de.ty = it }
    DeSlider("Skala", de.scaleK, 0.2f..5f, "${"%.2f".format(de.scaleK)}×", 1f) { de.scaleK = it }
    DeSlider("Rotasi", de.rot, -180f..180f, "${de.rot.roundToInt()}°", 0f) { de.rot = it }
    TextButton(onClick = { de.resetLayer() }) { Text("Reset posisi layer", fontSize = 12.sp) }

    SubLabel("Mask")
    DeSlider("Feather", de.feather, 0f..0.06f, "${(de.feather * 1000).roundToInt()}", 0f) { de.feather = it }
    SwitchRow("Gradient mask", de.gradEnabled) { de.gradEnabled = it }
    if (de.gradEnabled) {
        DeSlider("Arah", de.gradAngle, 0f..360f, "${de.gradAngle.roundToInt()}°", 0f) { de.gradAngle = it }
        DeSlider("Awal", de.gradStart, 0f..1f, "${(de.gradStart * 100).roundToInt()}%", 0f) { de.gradStart = it }
        DeSlider("Akhir", de.gradEnd, 0f..1f, "${(de.gradEnd * 100).roundToInt()}%", 0f) { de.gradEnd = it }
        SwitchRow("Balik gradien", de.gradInvert) { de.gradInvert = it }
    }
    Text(
        "Layer ini ikut tersimpan pada proyek dan diterapkan saat Export. Slider edit lain (warna, kulit, dll) tetap memengaruhi foto dasar.",
        fontSize = 11.sp, color = Muted,
    )
}

@Composable
private fun PatternRow(vm: AppViewModel) {
    SubLabel("Pola bawaan (menggantikan Image 2)")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(DE_PATTERNS) { p ->
            RsChip(selected = false, onClick = { vm.setDePattern(p) }, label = { Text(p.name, fontSize = 12.sp) })
        }
    }
}

private fun colorBlendLabel(v: Float): String = when {
    v < -0.05f -> "mono ${(-v * 100).roundToInt()}%"
    v > 0.05f -> "warna dasar ${(v * 100).roundToInt()}%"
    else -> "0"
}

@Composable
private fun SubLabel(text: String) {
    Text(text, fontSize = 11.sp, color = Amber, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun DeSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, origin: Float,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp, color = Muted)
            Text(display, fontSize = 12.sp, color = Muted)
        }
        SlimSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            origin = origin,
        )
    }
}
