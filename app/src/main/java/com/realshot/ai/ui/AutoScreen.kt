package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.Screen
import kotlin.math.roundToInt

@Composable
fun AutoScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val s = vm.session
    if (s == null) {
        val pick = rememberImagePicker { uri -> vm.importUri(uri) { it.runAuto() } }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Auto Realism Engine", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(
                "Menganalisis wajah, kulit, cahaya, warna, detail, dan noise gambar Anda, lalu menyusun parameter yang berbeda untuk setiap gambar.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp),
            )
            Button(onClick = pick) { Text("Pilih gambar & jalankan") }
        }
        return
    }

    val r = vm.report
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Auto Realism Engine", fontWeight = FontWeight.Bold, fontSize = 22.sp)

        CompareView(s.previewBmp, vm.rendered, CompareMode.Slider, Modifier.fillMaxWidth().height(300.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.runAuto() }, enabled = r != null && !vm.analyzing) {
                Text(if (vm.autoItems.isEmpty()) "Terapkan Auto Realism" else "Terapkan ulang")
            }
            OutlinedButton(onClick = { go(Screen.Edit) }) { Text("Buka di Editor") }
        }

        if (r != null) {
            SectionCard("Photo Diagnostic") {
                Text(com.realshot.ai.analysis.Diagnostic.sceneTags(r).joinToString(" · "), fontSize = 12.sp, color = Amber)
                val items = remember(r) { com.realshot.ai.analysis.Diagnostic.items(r) }
                Text(com.realshot.ai.analysis.Diagnostic.summary(items), fontSize = 12.sp, color = Muted)
                for (it in items) {
                    val c = when (it.level) {
                        com.realshot.ai.analysis.DiagLevel.GOOD -> Color(0xFF7FD6A0)
                        com.realshot.ai.analysis.DiagLevel.NOTE -> Amber
                        com.realshot.ai.analysis.DiagLevel.FIX -> Color(0xFFFF8A80)
                    }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(it.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(it.level.label, fontSize = 11.sp, color = c)
                        }
                        Text(it.finding, fontSize = 12.sp, color = Muted)
                        if (it.level != com.realshot.ai.analysis.DiagLevel.GOOD) Text("→ ${it.advice}", fontSize = 11.sp, color = Muted)
                    }
                }
                val hr = vm.hairSourceReport
                if (hr != null) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Rambut", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            val bad = hr.clumpiness > 0.6f || hr.shine > 0.08f || hr.blackCrush > 0.25f
                            Text(if (bad) "Perlu perbaikan" else "Baik", fontSize = 11.sp, color = if (bad) Color(0xFFFF8A80) else Color(0xFF7FD6A0))
                        }
                        Text(
                            "helai ${if (hr.clumpiness > 0.6f) "menggumpal" else "cukup terpisah"} · pantulan ${(hr.shine * 100).toInt()}% · gelap tanpa detail ${(hr.blackCrush * 100).toInt()}% · arah ${com.realshot.ai.analysis.HairMetrics.directionLabel(hr)}",
                            fontSize = 12.sp, color = Muted,
                        )
                        if (hr.confidence < 0.5f) Text("Mask rambut kurang pasti; Auto Hair tidak diterapkan sampai Anda merapikan mask di tab Rambut.", fontSize = 11.sp, color = Muted)
                    }
                }
                Text(
                    "Indikator ini panduan koreksi visual dari metrik gambar. Bukan penilaian objektif apakah foto asli atau buatan AI.",
                    fontSize = 11.sp, color = Muted,
                )
                Button(onClick = { vm.runAuto() }, enabled = !vm.analyzing) { Text("Apply Recommended Settings") }
            }
        }

        SectionCard("Intensitas & cakupan") {
            Text("Auto Adjustment Strength", fontSize = 12.sp, color = Muted)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(com.realshot.ai.analysis.AutoStrength.values().toList()) { st ->
                    RsChip(
                        selected = com.realshot.ai.analysis.AutoStrength.closest(vm.autoStrength) == st && kotlin.math.abs(vm.autoStrength - st.factor) < 0.02f,
                        onClick = { vm.autoStrength = st.factor; if (vm.autoItems.isNotEmpty()) vm.runAuto() },
                        label = { Text(st.label, fontSize = 12.sp) },
                    )
                }
            }
            Text("Natural direkomendasikan: koreksi secukupnya tanpa efek berlebihan.", fontSize = 11.sp, color = Muted)
            Text("Intensitas: ${(vm.autoStrength * 100).roundToInt()}%", fontSize = 12.sp)
            SlimSlider(
                value = vm.autoStrength,
                onValueChange = { vm.autoStrength = it },
                onValueChangeFinished = { if (vm.autoItems.isNotEmpty()) vm.runAuto() },
                valueRange = 0f..1.2f,
            )
            val pr = vm.autoProfile
            SwitchRow("Eksposur & kontras", pr.exposure > 0f) { vm.autoProfile = pr.copy(exposure = if (it) 1f else 0f) }
            SwitchRow("Warna & saturasi", pr.color > 0f) { vm.autoProfile = pr.copy(color = if (it) 1f else 0f) }
            SwitchRow("White balance", pr.wb > 0f) { vm.autoProfile = pr.copy(wb = if (it) 1f else 0f) }
            SwitchRow("Detail & noise", pr.detail > 0f) { vm.autoProfile = pr.copy(detail = if (it) 1f else 0f) }
            SwitchRow("Skin Realism", pr.skin > 0f) { vm.autoProfile = pr.copy(skin = if (it) 1f else 0f) }
            SwitchRow("Karakter kamera (noise, vignette, roll-off)", pr.camera > 0f) { vm.autoProfile = pr.copy(camera = if (it) 1f else 0f) }
            SwitchRow("Hair Realism (bila rambut terdeteksi)", pr.hair > 0f) { vm.autoProfile = pr.copy(hair = if (it) 1f else 0f) }
            Text("Ubah pilihan lalu tekan \"Terapkan ulang\".", fontSize = 11.sp, color = Muted)
        }

        if (vm.analyzing && r == null) {
            Text("Menganalisis gambar…", color = Muted)
        }
        if (r != null) {
            SectionCard("Hasil analisis") {
                for ((k, v) in r.summaryLines()) KeyValueRow(k, v)
            }
            SectionCard("Bagian yang terlihat artificial") {
                for (n in r.notes) Text("• $n", fontSize = 12.sp)
            }
        }
        vm.faceError?.let {
            Text("Deteksi wajah tidak berjalan ($it). Kulit dideteksi dengan klasifikasi warna saja.", fontSize = 11.sp, color = Muted)
        }

        SectionCard("Parameter yang diterapkan") {
            if (vm.autoItems.isEmpty()) {
                Text(
                    if (vm.params.isIdentity()) "Belum diterapkan. Tekan \"Terapkan Auto Realism\"." else "Parameter saat ini diatur dari preset atau manual.",
                    fontSize = 12.sp, color = Muted,
                )
            } else {
                for (item in vm.autoItems) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text((if (item.value > 0) "+" else "") + item.value.roundToInt(), color = Amber, fontSize = 13.sp)
                        }
                        Text(item.reason, fontSize = 11.sp, color = Muted)
                    }
                }
            }
        }

        SectionCard("Cara kerja & batasan") {
            Text(
                "• Analisis memakai algoritma nyata: histogram, statistik warna, varians Laplacian, estimasi noise, dan geometri wajah dari ML Kit Face Detection (model dibundel, berjalan offline di perangkat).\n" +
                    "• Mask kulit dibuat dari kontur wajah + chroma kulit yang diukur dari wajah itu sendiri.\n" +
                    "• Tidak ada model generatif; aplikasi tidak menambah/mengubah bentuk wajah. Pori-pori disimulasikan hanya sebagai variasi mikro-luminance di dalam mask kulit.\n" +
                    "• \"Indeks terlalu bersih\" adalah ukuran heuristik, bukan detektor gambar AI.",
                fontSize = 11.sp, color = Muted,
            )
        }
    }
}
