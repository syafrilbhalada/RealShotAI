package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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

        SectionCard("Intensitas & cakupan") {
            Text("Intensitas: ${(vm.autoStrength * 100).roundToInt()}%", fontSize = 12.sp)
            Slider(
                value = vm.autoStrength,
                onValueChange = { vm.autoStrength = it },
                onValueChangeFinished = { if (vm.autoItems.isNotEmpty()) vm.runAuto() },
                valueRange = 0f..1.2f,
                colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber),
            )
            val pr = vm.autoProfile
            SwitchRow("Eksposur & kontras", pr.exposure > 0f) { vm.autoProfile = pr.copy(exposure = if (it) 1f else 0f) }
            SwitchRow("Warna & saturasi", pr.color > 0f) { vm.autoProfile = pr.copy(color = if (it) 1f else 0f) }
            SwitchRow("White balance", pr.wb > 0f) { vm.autoProfile = pr.copy(wb = if (it) 1f else 0f) }
            SwitchRow("Detail & noise", pr.detail > 0f) { vm.autoProfile = pr.copy(detail = if (it) 1f else 0f) }
            SwitchRow("Skin Realism", pr.skin > 0f) { vm.autoProfile = pr.copy(skin = if (it) 1f else 0f) }
            SwitchRow("Karakter kamera (noise, vignette, roll-off)", pr.camera > 0f) { vm.autoProfile = pr.copy(camera = if (it) 1f else 0f) }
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
