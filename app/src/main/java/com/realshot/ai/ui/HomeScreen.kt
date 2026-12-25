package com.realshot.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    val importVideo = rememberVideoPicker { uri ->
        vm.importVideoUri(uri)
        go(Screen.Edit)
    }

    val importForDouble = rememberImagePicker { uri ->
        vm.importUri(uri)
        vm.openTool("Double")
        go(Screen.Edit)
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // ---- hero
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2A1D0C), Color(0xFF15171C), Color(0xFF0E1218))))
                .border(1.dp, Line, RoundedCornerShape(24.dp))
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("REALSHOT", fontSize = 11.sp, letterSpacing = 3.sp, color = Amber, fontWeight = FontWeight.SemiBold)
                Text("Gambar AI jadi tampak seperti foto kamera", fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                Text(
                    "Analisis nyata pada gambar, penyesuaian otomatis, dan semuanya diproses di perangkat Anda.",
                    color = Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                GradientPill("Import Image", onClick = importForEdit, modifier = Modifier.fillMaxWidth())
                androidx.compose.material3.OutlinedButton(onClick = importVideo, modifier = Modifier.fillMaxWidth()) {
                    Text("Import Video")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard("Auto Realism", "Analisis gambar lalu terapkan otomatis", "A", Modifier.weight(1f)) { quickStart() }
            ActionCard("Double Exposure", "Gabungkan Image 2 ke foto yang sedang diedit", "◐", Modifier.weight(1f)) {
                if (vm.session != null) go(Screen.Double) else importForDouble()
            }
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

        Text("Proyek terbaru", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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

        Text("Koleksi preset", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
                    border = BorderStroke(1.dp, Line),
                    shape = RoundedCornerShape(16.dp),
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
private fun ActionCard(title: String, subtitle: String, glyph: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = BorderStroke(1.dp, Line),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Amber.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Text(glyph, color = Amber, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(subtitle, fontSize = 12.sp, color = Muted)
        }
    }
}
