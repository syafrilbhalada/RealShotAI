package com.realshot.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.realshot.ai.Screen
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.Params

private enum class Tool(val label: String, val group: String?) {
    Light("Cahaya", Groups.LIGHT),
    Color("Warna", Groups.COLOR),
    Detail("Detail", Groups.DETAIL),
    Skin("Kulit", Groups.SKIN),
    Camera("Kamera", Groups.CAMERA),
    Effects("Efek", Groups.EFFECTS),
    Double("Double Exposure", null),
    Hair("Rambut", null),
    Select("Selektif", null),
    Hsl("HSL", null),
    Curve("Curve", null),
    Balance("Color Balance", Groups.BALANCE),
    Grading("Grading", Groups.GRADING),
    Histogram("Histogram", null),
}

@Composable
fun EditorScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val s = vm.session
    if (s == null) {
        EmptyEditor(vm, go)
        return
    }
    var modeName by rememberSaveable { mutableStateOf(CompareMode.After.name) }
    var showExport by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showFull by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val tool = Tool.values().firstOrNull { it.name == vm.editorTool } ?: Tool.Light
    val de = s.de
    val hs = s.hair
    val hairBrush = tool == Tool.Hair && hs.tool != HairTool.Off
    val deActive = (tool == Tool.Double && de.overlay != null) || hairBrush
    val mode = if (deActive) CompareMode.After else CompareMode.valueOf(modeName)

    val gesture = if (hairBrush) CanvasGesture(
        paint = true,
        onTransform = { _, _, _ -> },
        onStrokeStart = { hs.beginStroke() },
        onStroke = { x0, y0, x1, y1 -> hs.stroke(x0, y0, x1, y1) },
        onStrokeEnd = { vm.persistHair() },
    ) else if (deActive) CanvasGesture(
        paint = de.tool != DeTool.Move,
        onTransform = { pan, zoom, rot ->
            de.tx = (de.tx + pan.x).coerceIn(-1.5f, 1.5f)
            de.ty = (de.ty + pan.y).coerceIn(-1.5f, 1.5f)
            de.scaleK = (de.scaleK * zoom).coerceIn(0.2f, 5f)
            de.rot = (((de.rot + rot) + 180f) % 360f + 360f) % 360f - 180f
        },
        onStrokeStart = { de.beginStroke() },
        onStroke = { x0, y0, x1, y1 -> de.paint(x0, y0, x1, y1) },
        onStrokeEnd = { vm.persistDe() },
    ) else null

    Column(Modifier.fillMaxSize()) {
        // ---- bilah atas
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.meta.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                Text("${s.meta.width}×${s.meta.height} px", fontSize = 11.sp, color = Muted)
            }
            TopAction("↶", enabled = vm.undoCount > 0) { vm.undo() }
            TopAction("↷", enabled = vm.redoCount > 0) { vm.redo() }
            TopAction("⟲", enabled = !vm.params.isIdentity()) { confirmReset = true }
            Spacer(Modifier.width(6.dp))
            GradientPill("Export", onClick = { showExport = true })
        }

        // ---- mode perbandingan (segmented)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(PanelHi).padding(3.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (m in CompareMode.values()) {
                    val sel = mode == m
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) Amber else Color.Transparent)
                            .clickable(enabled = !deActive) { modeName = m.name }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(m.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (sel) Color(0xFF1A1200) else Muted)
                    }
                }
            }
            TopAction("⤢") { showFull = true }
            TopAction("ⓘ") { showInfo = true }
        }

        // ---- pratinjau
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
            CompareView(s.previewBmp, vm.rendered, mode, Modifier.fillMaxSize(), canvasGesture = gesture)
            if (vm.rendering) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).height(2.dp), color = Amber, trackColor = Color.Transparent)
            if (hairBrush) {
                Text(
                    (if (hs.tool == HairTool.Paint) "Lukis area rambut" else "Hapus dari area rambut") + " · cubit dua jari untuk zoom",
                    fontSize = 11.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            } else if (deActive) {
                Text(
                    if (de.tool == DeTool.Move) "Seret / cubit untuk memposisikan Image 2" else if (de.tool == DeTool.Erase) "Mode Erase" else "Mode Restore",
                    fontSize = 11.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        // ---- tab alat (garis bawah)
        Column(Modifier.fillMaxWidth().background(Panel)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            LazyRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(Tool.values().toList()) { t ->
                    val sel = tool == t
                    Column(
                        Modifier.clickable { vm.editorTool = t.name }.padding(horizontal = 10.dp).padding(top = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            t.label, fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) Amber else Muted,
                            modifier = Modifier.padding(bottom = 7.dp),
                        )
                        Box(Modifier.height(2.dp).width(24.dp).background(if (sel) Amber else Color.Transparent, RoundedCornerShape(2.dp)))
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ToolPanel(vm, tool)
            }
        }
    }

    HairCheckDialog(vm)
    if (showExport) ExportDialog(vm) { showExport = false }
    if (showInfo) ProvenanceDialog(vm) { showInfo = false }
    if (showFull) {
        Dialog(onDismissRequest = { showFull = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                var fm by remember { mutableStateOf(if (mode == CompareMode.After) CompareMode.Slider else mode) }
                CompareView(s.previewBmp, vm.rendered, fm, Modifier.fillMaxSize())
                Row(
                    Modifier.align(Alignment.TopCenter).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (m in CompareMode.values()) {
                        RsChip(selected = fm == m, onClick = { fm = m }, label = { Text(m.label, fontSize = 12.sp) })
                    }
                }
                Button(onClick = { showFull = false }, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)) { Text("Tutup") }
            }
        }
    }
    if (confirmReset) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset ke gambar asli?") },
            text = { Text("Semua penyesuaian dikembalikan ke nol. Gambar asli tidak pernah diubah dan langkah ini bisa di-undo.") },
            confirmButton = { TextButton(onClick = { vm.resetAll(); confirmReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun TopAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp, color = if (enabled) Color(0xFFECECEC) else Muted.copy(alpha = 0.4f))
    }
}

@Composable
private fun ToolPanel(vm: AppViewModel, tool: Tool) {
    val p = vm.params
    when (tool) {
        Tool.Histogram -> HistogramView(vm.histogram, Modifier.fillMaxWidth())
        Tool.Double -> DoubleExposurePanel(vm)
        Tool.Hair -> HairPanel(vm)
        Tool.Select -> SelectivePanel(vm)
        Tool.Curve -> CurveEditor(
            params = p,
            onLive = { ch, pts -> vm.setCurve(ch, pts) },
            onCommit = { vm.commit() },
            onDiscrete = { vm.applyDiscrete(it) },
        )
        Tool.Hsl -> HslPanel(p, vm::live, vm::commit, vm::applyDiscrete)
        else -> {
            if (tool == Tool.Skin) {
                val r = vm.report
                val note = when {
                    r == null -> "Menunggu analisis…"
                    r.skinCoverage < 0.01f -> "Tidak ada kulit terdeteksi pada gambar ini — kontrol kulit tidak akan berpengaruh."
                    else -> "Area kulit: ${AnalysisPct(r.skinCoverage)} · ${r.skinMethod}. Efek hanya diterapkan di dalam mask kulit; mata, bibir, dan alis dikecualikan."
                }
                Text(note, fontSize = 11.sp, color = Muted, modifier = Modifier.padding(bottom = 4.dp))
            }
            if (tool == Tool.Camera) {
                Text("Profil karakter kamera smartphone (hanya mengatur parameter kamera):", fontSize = 11.sp, color = Muted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    items(com.realshot.ai.analysis.CameraProfiles.all) { cp ->
                        RsChip(selected = false, onClick = { vm.applyCamera(cp.id) }, label = { Text(cp.name.removePrefix("Smartphone "), fontSize = 12.sp) })
                    }
                }
                Text("Meniru karakter visual umum kamera smartphone; tidak berarti foto berasal dari perangkat tertentu.", fontSize = 10.sp, color = Muted)
            }
            for (def in Params.group(tool.group!!)) {
                ParamSlider(def, p, vm::live, vm::commit, vm::applyDiscrete)
            }
        }
    }
}

private fun AnalysisPct(v: Float) = "${(v * 100f).toInt()}%"

@Composable
private fun EmptyEditor(vm: AppViewModel, go: (Screen) -> Unit) {
    val pick = rememberImagePicker { vm.importUri(it) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Belum ada gambar", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text("Import gambar untuk mulai mengedit, atau buka proyek dari Riwayat. Double Exposure tersedia di dalam editor memakai foto yang sedang Anda edit.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GradientPill("Import Image", onClick = pick)
            OutlinedButton(onClick = { go(Screen.History) }) { Text("Riwayat") }
        }
    }
}
