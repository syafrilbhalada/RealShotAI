package com.realshot.ai.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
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
    var toolName by rememberSaveable { mutableStateOf(Tool.Light.name) }
    var showExport by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showFull by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val mode = CompareMode.valueOf(modeName)
    val tool = Tool.valueOf(toolName)

    Column(Modifier.fillMaxSize()) {
        // ---- toolbar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(s.meta.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Text("${s.meta.width}×${s.meta.height}", fontSize = 11.sp, color = Muted)
            }
            TextButton(onClick = { vm.undo() }, enabled = vm.undoCount > 0) { Text("↶ Undo") }
            TextButton(onClick = { vm.redo() }, enabled = vm.redoCount > 0) { Text("↷ Redo") }
            TextButton(onClick = { confirmReset = true }, enabled = !vm.params.isIdentity()) { Text("Reset") }
            Button(onClick = { showExport = true }) { Text("Export") }
        }
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(CompareMode.values().toList()) { m ->
                FilterChip(selected = mode == m, onClick = { modeName = m.name }, label = { Text(m.label, fontSize = 12.sp) })
            }
            item { OutlinedButton(onClick = { showFull = true }) { Text("Layar penuh", fontSize = 12.sp) } }
            item { OutlinedButton(onClick = { showInfo = true }) { Text("Info asal", fontSize = 12.sp) } }
        }

        // ---- preview
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
            CompareView(s.previewBmp, vm.rendered, mode, Modifier.fillMaxSize())
            if (vm.rendering) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Amber)
        }

        // ---- tools
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(Tool.values().toList()) { t ->
                FilterChip(selected = tool == t, onClick = { toolName = t.name }, label = { Text(t.label, fontSize = 12.sp) })
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 270.dp)
                .background(Panel)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ToolPanel(vm, tool)
        }
    }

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
                        FilterChip(selected = fm == m, onClick = { fm = m }, label = { Text(m.label, fontSize = 12.sp) })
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
private fun ToolPanel(vm: AppViewModel, tool: Tool) {
    val p = vm.params
    when (tool) {
        Tool.Histogram -> HistogramView(vm.histogram, Modifier.fillMaxWidth())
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
        Text("Import gambar untuk mulai mengedit, atau buka proyek dari Riwayat.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = pick) { Text("Import Image") }
            OutlinedButton(onClick = { go(Screen.History) }) { Text("Riwayat") }
        }
    }
}
