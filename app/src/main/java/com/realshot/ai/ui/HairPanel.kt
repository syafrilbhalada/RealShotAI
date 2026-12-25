package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.analysis.DiagLevel
import com.realshot.ai.analysis.HairMetrics
import com.realshot.ai.analysis.HairStyles
import com.realshot.ai.engine.BrushMask
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.Params
import kotlin.math.max
import kotlin.math.roundToInt

enum class HairTool(val label: String) { Off("Navigasi"), Paint("Kuas rambut"), Erase("Penghapus") }

/**
 * Koreksi manual mask rambut. Mask akhir = max(auto × keep, add):
 *  add  = area yang dipaksa menjadi rambut (kuas),  keep = area otomatis yang dibuang (penghapus).
 */
class HairState(val pw: Int, val ph: Int) {
    var tool by mutableStateOf(HairTool.Off)
    var brushSize by mutableFloatStateOf(0.05f)
    var brushHardness by mutableFloatStateOf(0.5f)
    var showMask by mutableStateOf(false)
    var version by mutableIntStateOf(0)

    private val lock = Any()
    private var add = FloatArray(pw * ph)
    private var keep = FloatArray(pw * ph) { 1f }
    private val undo = ArrayDeque<Pair<FloatArray, FloatArray>>()

    fun hasManual(): Boolean = synchronized(lock) { add.any { it > 0.01f } || keep.any { it < 0.99f } }

    fun beginStroke() = synchronized(lock) {
        undo.addLast(add.copyOf() to keep.copyOf())
        while (undo.size > 6) undo.removeFirst()
    }

    fun stroke(fx0: Float, fy0: Float, fx1: Float, fy1: Float) {
        synchronized(lock) {
            val r = brushSize * max(pw, ph)
            val x0 = fx0 * pw; val y0 = fy0 * ph; val x1 = fx1 * pw; val y1 = fy1 * ph
            if (tool == HairTool.Paint) {
                BrushMask.stroke(add, pw, ph, x0, y0, x1, y1, r, brushHardness, false)
            } else if (tool == HairTool.Erase) {
                BrushMask.stroke(add, pw, ph, x0, y0, x1, y1, r, brushHardness, true)
                BrushMask.stroke(keep, pw, ph, x0, y0, x1, y1, r, brushHardness, true)
            }
            version++
        }
    }

    fun undoStroke() = synchronized(lock) {
        val p = undo.removeLastOrNull() ?: return@synchronized
        add = p.first; keep = p.second; version++
    }

    fun resetManual() = synchronized(lock) {
        undo.addLast(add.copyOf() to keep.copyOf())
        java.util.Arrays.fill(add, 0f); java.util.Arrays.fill(keep, 1f); version++
    }

    /** Gabungan mask otomatis + koreksi manual; null bila tidak ada rambut sama sekali. */
    fun finalMask(auto: FloatArray?): FloatArray? = synchronized(lock) {
        var any = false
        val out = FloatArray(pw * ph)
        for (i in out.indices) {
            val a = if (auto != null) auto[i] * keep[i] else 0f
            val v = max(a, add[i])
            out[i] = v
            if (v > 0.02f) any = true
        }
        if (any) out else null
    }

    fun toBytes(): ByteArray = synchronized(lock) {
        val n = pw * ph
        ByteArray(2 * n) { i ->
            val v = if (i < n) add[i] else keep[i - n]
            (v * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    fun load(add2: FloatArray, keep2: FloatArray) = synchronized(lock) {
        if (add2.size == pw * ph && keep2.size == pw * ph) { add = add2; keep = keep2; version++ }
    }
}

@Composable
fun HairPanel(vm: AppViewModel) {
    val s = vm.session ?: return
    val hs = s.hair
    val hr = vm.hairSourceReport
    val auto = s.hairAuto

    Text(
        when {
            auto == null && hr == null -> "Mask rambut belum ada: tidak ada wajah terdeteksi atau kepala terpotong. Lukis mask dengan Kuas rambut."
            hr == null -> "Mask rambut terlalu kecil untuk dianalisis."
            else -> "Rambut ${(hr.coverage * 100).roundToInt()}% gambar · arah helai ${HairMetrics.directionLabel(hr)} · " +
                "pantulan ${(hr.shine * 100).roundToInt()}% · gelap tanpa detail ${(hr.blackCrush * 100).roundToInt()}%"
        },
        fontSize = 11.sp, color = Muted,
    )
    if (auto != null) {
        Text(
            auto.note + if (auto.confidence < 0.5f) " Keyakinan rendah: periksa dan rapikan dengan kuas." else "",
            fontSize = 10.sp, color = if (auto.confidence < 0.5f) Color(0xFFFF8A80) else Muted,
        )
        Text("Mask dibuat dengan heuristik warna dan posisi wajah, bukan model segmentasi rambut; hasil bisa tidak sempurna.", fontSize = 10.sp, color = Muted)
    }

    Label("Gaya rambut (hanya parameter rambut)")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(HairStyles.all) { st ->
            RsChip(selected = st.id != "off" && HairStyles.matches(vm.params, st), onClick = { vm.applyHairStyle(st.id) }, label = { Text(st.name, fontSize = 12.sp) })
        }
    }
    Text("Tidak mengubah panjang, model, atau warna dasar rambut; hanya struktur, detail, dan cahaya.", fontSize = 10.sp, color = Muted)

    Label("Mask rambut")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(HairTool.values().toList()) { t ->
            RsChip(selected = hs.tool == t, onClick = { hs.tool = t }, label = { Text(t.label, fontSize = 12.sp) })
        }
        item { RsChip(selected = hs.showMask, onClick = { hs.showMask = !hs.showMask }, label = { Text("Tampilkan mask", fontSize = 12.sp) }) }
    }
    if (hs.tool != HairTool.Off) {
        HairSlider("Ukuran kuas", hs.brushSize, 0.01f..0.2f, "${(hs.brushSize * 100).roundToInt()}") { hs.brushSize = it }
        HairSlider("Kekerasan", hs.brushHardness, 0f..1f, "${(hs.brushHardness * 100).roundToInt()}%") { hs.brushHardness = it }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { hs.undoStroke(); vm.persistHair() }) { Text("Undo goresan", fontSize = 12.sp) }
        OutlinedButton(onClick = { hs.resetManual(); vm.persistHair() }) { Text("Reset koreksi", fontSize = 12.sp) }
    }

    Label("Pengaturan rambut")
    for (def in Params.group(Groups.HAIR)) {
        ParamSlider(def, vm.params, vm::live, vm::commit, vm::applyDiscrete)
    }
    Button(onClick = { vm.runHairCheck() }, enabled = vm.rendered != null) { Text("Periksa kualitas rambut") }
}

@Composable
private fun Label(t: String) = Text(t, fontSize = 11.sp, color = Amber, modifier = Modifier.fillMaxWidth())

@Composable
private fun HairSlider(label: String, v: Float, r: ClosedFloatingPointRange<Float>, disp: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp, color = Muted); Text(disp, fontSize = 12.sp, color = Muted)
        }
        SlimSlider(value = v.coerceIn(r.start, r.endInclusive), onValueChange = onChange, valueRange = r, origin = r.start)
    }
}

@Composable
fun HairCheckDialog(vm: AppViewModel) {
    val items = vm.hairCheck ?: return
    AlertDialog(
        onDismissRequest = { vm.hairCheck = null },
        title = { Text("Hair Realism Check") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Diukur pada hasil edit saat ini (mask rambut yang aktif).", fontSize = 11.sp, color = Muted)
                for (it in items) {
                    val c = when (it.level) { DiagLevel.GOOD -> Color(0xFF7FD6A0); DiagLevel.NOTE -> Amber; DiagLevel.FIX -> Color(0xFFFF8A80) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(it.question, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(it.level.label, fontSize = 11.sp, color = c)
                        }
                        Text(it.finding, fontSize = 11.sp, color = Muted)
                    }
                }
            }
        },
        confirmButton = {
            val fixable = items.any { it.fix.isNotEmpty() && it.level != DiagLevel.GOOD }
            if (fixable) TextButton(onClick = { vm.applyHairFixes() }) { Text("Koreksi selektif") }
            else TextButton(onClick = { vm.hairCheck = null }) { Text("Tutup") }
        },
        dismissButton = { if (items.any { it.fix.isNotEmpty() && it.level != DiagLevel.GOOD }) TextButton(onClick = { vm.hairCheck = null }) { Text("Tutup") } },
    )
}
