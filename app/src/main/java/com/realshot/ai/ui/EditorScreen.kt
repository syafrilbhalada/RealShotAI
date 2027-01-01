package com.realshot.ai.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.realshot.ai.Screen
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.Params

private enum class Tool(val label: String, val group: String?, val icon: ImageVector) {
    Video("Video", null, RsIcons.Video),
    Crop("Crop", null, RsIcons.Crop),
    Light("Cahaya", Groups.LIGHT, RsIcons.Light),
    Color("Warna", Groups.COLOR, RsIcons.Color_),
    Detail("Detail", Groups.DETAIL, RsIcons.Detail),
    Skin("Kulit", Groups.SKIN, RsIcons.Skin),
    Camera("Kamera", Groups.CAMERA, RsIcons.Camera),
    Effects("Efek", Groups.EFFECTS, RsIcons.Effects),
    Double("Double", null, RsIcons.Double),
    Hair("Rambut", null, RsIcons.Hair),
    Select("Selektif", null, RsIcons.Select),
    Hsl("HSL", null, RsIcons.Hsl),
    Curve("Curve", null, RsIcons.Curve),
    Balance("Balance", Groups.BALANCE, RsIcons.Balance),
    Grading("Grading", Groups.GRADING, RsIcons.Grading),
    Histogram("Histogram", null, RsIcons.Histogram),
}

/** True bila alat ini sedang mengubah hasil (untuk titik penanda dan tombol reset per alat). */
private fun isModified(vm: AppViewModel, t: Tool): Boolean {
    val p = vm.params
    return when (t) {
        Tool.Crop -> !vm.crop.isIdentity
        Tool.Double -> vm.session?.de?.overlay != null
        Tool.Hair -> Params.group(Groups.HAIR).any { p[it.key] != it.default }
        Tool.Select -> com.realshot.ai.engine.SelectiveEngine.isActive(p)
        else -> t.group != null && Params.group(t.group).any { p[it.key] != it.default }
    }
}

@Composable
fun EditorScreen(vm: AppViewModel, go: (Screen) -> Unit, sheetOpen: Boolean = false) {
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
        onTransform = { _, _, _, _ -> },
        onStrokeStart = { vm.strokeStarted(); hs.beginStroke() },
        onStroke = { x0, y0, x1, y1 -> hs.stroke(x0, y0, x1, y1) },
        onStrokeEnd = { vm.strokeEnded(); vm.persistHair() },
        brushRadius = { hs.brushSize },
        erasing = { hs.tool == HairTool.Erase },
    ) else if (deActive) CanvasGesture(
        paint = de.tool != DeTool.Move,
        onTransform = { q, pan, zoom, rot ->
            // skala dan putaran berpusat di antara kedua jari, bukan di tengah gambar
            val newScale = (de.scaleK * zoom).coerceIn(0.2f, 5f)
            val k = newScale / de.scaleK
            val w = de.pw.toFloat(); val h = de.ph.toFloat()
            val vx = (0.5f + de.tx - q.x) * w; val vy = (0.5f + de.ty - q.y) * h
            val a = Math.toRadians(rot.toDouble())
            val cos = kotlin.math.cos(a).toFloat(); val sin = kotlin.math.sin(a).toFloat()
            val cx = q.x + (vx * cos - vy * sin) * k / w + pan.x
            val cy = q.y + (vx * sin + vy * cos) * k / h + pan.y
            de.tx = (cx - 0.5f).coerceIn(-1.5f, 1.5f)
            de.ty = (cy - 0.5f).coerceIn(-1.5f, 1.5f)
            de.scaleK = newScale
            de.rot = (((de.rot + rot) + 180f) % 360f + 360f) % 360f - 180f
        },
        onStrokeStart = { vm.strokeStarted(); de.beginStroke() },
        onStroke = { x0, y0, x1, y1 -> de.paint(x0, y0, x1, y1) },
        onStrokeEnd = { vm.strokeEnded(); vm.persistDe() },
        brushRadius = { de.brushSize },
        erasing = { de.tool == DeTool.Erase },
    ) else null

    var panelOpen by rememberSaveable { mutableStateOf(true) }
    var compareOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = panelOpen && !sheetOpen) { panelOpen = false }
    LaunchedEffect(vm.editorTool) { panelOpen = true; vm.refreshShown() }
    val cropTool = tool == Tool.Crop
    val gestureFinal = if (cropTool) CanvasGesture(
        paint = false, onTransform = { _, _, _, _ -> }, onStrokeStart = {}, onStroke = { _, _, _, _ -> }, onStrokeEnd = {},
    ) else gesture
    val after = vm.shownAfter ?: vm.rendered
    val before = vm.shownBefore ?: s.previewBmp

    Column(Modifier.fillMaxSize()) {
        // ---- bilah atas: hanya judul proyek dan export
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.meta.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Text(
                    "${s.meta.width}×${s.meta.height} px" + if (!vm.crop.isIdentity) " · crop aktif" else "",
                    fontSize = 10.sp, color = Muted,
                )
            }
            GradientPill(if (s.meta.isVideo) "Export video" else "Export", onClick = { showExport = true })
        }

        // ---- kanvas selebar mungkin; semua kontrol melayang di atas gambar
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CompareView(before, after, mode, Modifier.fillMaxSize(), canvasGesture = gestureFinal)
            if (cropTool && after != null) CropOverlay(vm, after.width, after.height, Modifier.fillMaxSize())
            if (vm.rendering) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).height(2.dp), color = Amber, trackColor = Color.Transparent)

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
                if (compareOpen) {
                    Row(
                        Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(50)).background(Panel.copy(alpha = 0.85f)).padding(3.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (m in CompareMode.values()) {
                            val sel = mode == m
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Amber else Color.Transparent)
                                    .clickable(enabled = !deActive && !cropTool) { modeName = m.name; compareOpen = false }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(m.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (sel) Color(0xFF1A1200) else Color(0xFFD8D8D8))
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ActionGroup {
                        ActionIcon(RsIcons.Undo, "Undo", enabled = vm.undoCount > 0) { vm.undo() }
                        ActionIcon(RsIcons.Redo, "Redo", enabled = vm.redoCount > 0) { vm.redo() }
                        ActionIcon(RsIcons.Reset, "Reset semua", enabled = !vm.params.isIdentity()) { confirmReset = true }
                    }
                    ActionGroup {
                        ActionIcon(RsIcons.Compare, "Bandingkan", enabled = !deActive && !cropTool, active = mode != CompareMode.After) { compareOpen = !compareOpen }
                        ActionIcon(RsIcons.Fullscreen, "Layar penuh") { showFull = true }
                        ActionIcon(RsIcons.Info, "Asal gambar") { showInfo = true }
                    }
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
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PanelHeader(vm, tool) { panelOpen = false }
                        ToolPanel(vm, tool)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                // tab alat berikon; ketuk tab aktif untuk menutup/membuka popup
                Box(Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.88f))) {
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(Tool.values().filter { it != Tool.Video || s.meta.isVideo }) { t ->
                            val sel = tool == t
                            val modified = isModified(vm, t)
                            Column(
                                Modifier
                                    .width(60.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel && panelOpen) Amber.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable {
                                        if (sel) panelOpen = !panelOpen else { vm.editorTool = t.name; panelOpen = true }
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box {
                                    Icon(t.icon, contentDescription = t.label, tint = if (sel) Amber else Color(0xFFCFCFD4), modifier = Modifier.size(20.dp))
                                    if (modified) Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(Amber, CircleShape))
                                }
                                Text(
                                    t.label, fontSize = 10.sp, maxLines = 1,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) Amber else Muted,
                                )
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
private fun ActionGroup(content: @Composable () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Panel.copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(50)).padding(horizontal = 4.dp),
    ) { content() }
}

@Composable
private fun ActionIcon(icon: ImageVector, label: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = label, modifier = Modifier.size(20.dp),
            tint = if (!enabled) Muted.copy(alpha = 0.35f) else if (active) Amber else Color(0xFFECECEC),
        )
    }
}

/** Judul popup alat: nama, reset khusus alat ini, dan tutup. */
@Composable
private fun PanelHeader(vm: AppViewModel, tool: Tool, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tool.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        val canReset = (tool.group != null || tool == Tool.Hair) && isModified(vm, tool)
        if (canReset) {
            Text(
                "Reset", fontSize = 12.sp, color = Amber,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                    val group = if (tool == Tool.Hair) Groups.HAIR else tool.group!!
                    vm.applyDiscrete(vm.params.withAll(Params.group(group).associate { it.key to it.default }))
                }.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Box(Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(RsIcons.Close, contentDescription = "Tutup panel", tint = Muted, modifier = Modifier.size(16.dp))
        }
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
    val pickVideo = rememberVideoPicker { vm.importVideoUri(it) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("REALSHOT", fontSize = 12.sp, letterSpacing = 4.sp, color = Amber, fontWeight = FontWeight.SemiBold)
        Text("Mulai dari foto atau video", fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Semua diproses di perangkat Anda. Tahan gambar di editor untuk melihat versi asli.",
            color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 10.dp),
        )
        GradientPill("Import Image", onClick = pick, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = pickVideo, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Import Video") }
        TextButton(onClick = { go(Screen.History) }) { Text("Buka dari Riwayat") }
    }
}
