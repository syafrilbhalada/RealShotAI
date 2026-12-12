package com.realshot.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.Screen
import com.realshot.ai.analysis.Presets

@Composable
fun HomeScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val importForEdit = rememberImagePicker { uri ->
        vm.importUri(uri)
        go(Screen.Edit)
    }
    val quickStart = rememberImagePicker { uri ->
        vm.importUri(uri) { it.runAuto() }
        go(Screen.Auto)
    }
    var pendingPreset by rememberSaveable { mutableStateOf<String?>(null) }
    val presetPicker = rememberImagePicker { uri ->
        val id = pendingPreset
        vm.importUri(uri) { v -> if (id != null) v.applyPreset(id) }
        go(Screen.Edit)
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("RealShot AI", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Ubah gambar AI menjadi tampilan foto kamera smartphone", color = Muted, fontSize = 13.sp)
        }

        Button(onClick = importForEdit, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
            Text("Import Image", fontWeight = FontWeight.SemiBold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard("Auto Realism", "Analisis gambar lalu terapkan otomatis", Modifier.weight(1f)) { quickStart() }
            ActionCard("Double Exposure", "Gabungkan dua foto menjadi satu komposisi", Modifier.weight(1f)) { go(Screen.Double) }
        }

        val s = vm.session
        if (s != null) {
            SectionCard("Sedang dibuka") {
                Text(s.meta.name, fontWeight = FontWeight.Medium)
                Text("${s.meta.width}×${s.meta.height} px", color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { go(Screen.Edit) }) { Text("Lanjut edit") }
                    OutlinedButton(onClick = { go(Screen.Auto) }) { Text("Auto Realism") }
                }
            }
        }

        Text("Proyek terbaru", fontWeight = FontWeight.SemiBold)
        if (vm.projects.isEmpty()) {
            Text("Belum ada proyek. Import gambar untuk memulai.", color = Muted, fontSize = 13.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(vm.projects.take(12), key = { it.id }) { p ->
                    Column(
                        Modifier.width(120.dp).clickable { vm.openProject(p); go(Screen.Edit) },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FileThumb(vm.thumbPath(p.id), Modifier.size(120.dp), p.updatedAt)
                        Text(p.name, fontSize = 12.sp, maxLines = 1)
                        Text(formatDate(p.updatedAt), fontSize = 10.sp, color = Muted, maxLines = 1)
                    }
                }
            }
        }

        Text("Koleksi preset", fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Presets.all, key = { it.id }) { p ->
                Card(
                    modifier = Modifier.width(170.dp).clickable {
                        if (vm.session != null && vm.report != null) {
                            vm.applyPreset(p.id); go(Screen.Edit)
                        } else {
                            pendingPreset = p.id
                            presetPicker()
                        }
                    },
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(p.description, color = Muted, fontSize = 11.sp, maxLines = 3)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = PanelHi),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = Amber)
            Text(subtitle, fontSize = 12.sp, color = Muted)
        }
    }
}
