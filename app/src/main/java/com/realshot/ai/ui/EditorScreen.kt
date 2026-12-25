package com.realshot.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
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
    Video("Video", null),
    Crop("Crop", null),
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
    val tool = Tool.values().firstOrNull { it.name == vm.editorTool && (it != Tool.Video || s.meta.isVideo) } ?: Tool.Light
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

    var panelOpen by rememberSaveable { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.editorTool) { panelOpen = true; vm.refreshShown() }
    val cropTool = tool == Tool.Crop
    val gestureFinal = if (cropTool) CanvasGesture(
        paint = false, onTransform = { _, _, _ -> }, onStrokeStart = {}, onStroke = { _, _, _, _ -> }, onStrokeEnd = {},
    ) else gesture
    val after = vm.shownAfter ?: vm.rendered
    val before = vm.shownBefore ?: s.previewBmp

    Column(Modifier.fillMaxSize()) {
        // ---- bilah atas (ramping)
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box {
                TopAction("☰") { menuOpen = true }
                androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    for (sc in Screen.values()) {
                        if (sc == Screen.Double) continue
                        androidx.compose.material3.DropdownMenuItem(text = { Text(sc.label) }, onClick = { menuOpen = false; go(sc) })
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(s.meta.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Text(
                    "${s.meta.width}×${s.meta.height} px" + if (!vm.crop.isIdentity) " · crop aktif" else "",
                    fontSize = 10.sp, color = Muted,
                )
            }
            TopAction("↶", enabled = vm.undoCount > 0) { vm.undo() }
            TopAction("↷", enabled = vm.redoCount > 0) { vm.redo() }
            TopAction("⟲", enabled = !vm.params.isIdentity()) { confirmReset = true }
            Spacer(Modifier.width(6.dp))
            GradientPill(if (s.meta.isVideo) "Export video" else "Export", onClick = { showExport = true })
        }

        // ---- kanvas selebar mungkin; semua kontrol melayang di atas gambar
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CompareView(before, after, mode, Modifier.fillMaxSize(), canvasGesture = gestureFinal)
            if (cropTool && after != null) CropOverlay(vm, after.width, after.height, Modifier.fillMaxSize())
            if (vm.rendering) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).height(2.dp), color = Amber, trackColor = Color.Transparent)

            // mode perbandingan (melayang, transparan)
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(50)).background(Panel.copy(alpha = 0.55f)).padding(3.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (m in CompareMode.values()) {
                        val sel = mode == m
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) Amber else Color.Transparent)
                                .clickable(enabled = !deActive && !cropTool) { modeName = m.name }
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                        ) {
                            Text(m.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (sel) Color(0xFF1A1200) else Color(0xFFD8D8D8))
                        }
                    }
                }
                FloatChip("⤢") { showFull = true }
                FloatChip("ⓘ") { showInfo = true }
            }

            // bawah: petunjuk, popup transparan, tab alat
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val hint = when {
                    hairBrush -> (if (hs.tool == HairTool.Paint) "Lukis area rambut" else "Hapus dari area rambut") + " · cubit dua jari untuk zoom"
                    deActive -> if (de.tool == DeTool.Move) "Seret / cubit untuk memposisikan Image 2" else if (de.tool == DeTool.Erase) "Mode Erase" else "Mode Restore"
                    else -> null
                }
                if (hint != null) {
                    Text(
                        hint, fontSize = 11.sp, color = Color.White,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                if (panelOpen) {
                    val shape = RoundedCornerShape(18.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .clip(shape)
                            .background(Panel.copy(alpha = 0.62f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ToolPanel(vm, tool)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                // tab alat (garis bawah); ketuk tab aktif untuk menutup/membuka popup
                Box(Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.78f))) {
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(Tool.values().filter { it != Tool.Video || s.meta.isVideo }) { t ->
                            val sel = tool == t
                            Column(
                                Modifier.clickable {
                                    if (sel) panelOpen = !panelOpen else { vm.editorTool = t.name; panelOpen = true }
                                }.padding(horizontal = 10.dp).padding(top = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    t.label, fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) Amber else Color(0xFFBDBDBD),
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                                Box(Modifier.height(2.dp).width(24.dp).background(if (sel && panelOpen) Amber else Color.Transparent, RoundedCornerShape(2.dp)))
                            }
                        }
                    }
                }
            }
        }
    }

    HairCheckDialog(vm)
    if (showExport) { if (s.meta.isVideo) VideoExportDialog(vm) { showExport = false } else ExportDialog(vm) { showExport = false } }
    if (showInfo) ProvenanceDialog(vm) { showInfo = false }
    if (showFull) {
        Dialog(onDismissRequest = { showFull = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                var fm by remember { mutableStateOf(if (mode == CompareMode.After) CompareMode.Slider else mode) }
                CompareView(before, after, fm, Modifier.fillMaxSize())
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
private fun FloatChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(Panel.copy(alpha = 0.55f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 15.sp, color = Color(0xFFECECEC)) }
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
        Tool.Video -> VideoPanel(vm)
        Tool.Crop -> CropPanel(vm)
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
