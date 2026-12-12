package com.realshot.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.Screen
import com.realshot.ai.analysis.Presets
import kotlin.math.roundToInt

@Composable
fun PresetsScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    if (vm.session == null) {
        val pick = rememberImagePicker { vm.importUri(it) }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Smart Auto Presets", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(
                "Setiap preset dihitung dari analisis gambar Anda, jadi hasilnya berbeda untuk tiap foto.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp),
            )
            Button(onClick = pick) { Text("Import Image") }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Smart Auto Presets", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text("Intensitas: ${(vm.presetIntensity * 100).roundToInt()}%", fontSize = 12.sp, color = Muted)
                Slider(
                    value = vm.presetIntensity,
                    onValueChange = { vm.presetIntensity = it },
                    onValueChangeFinished = { vm.activePresetId?.let { id -> vm.applyPreset(id) } },
                    valueRange = 0f..1.2f,
                    colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber),
                )
                if (vm.report == null) Text("Menunggu analisis gambar…", fontSize = 12.sp, color = Muted)
            }
        }
        item {
            PresetCard(
                title = "Asli", desc = "Tanpa penyesuaian",
                thumb = vm.presetOriginalThumb, selected = vm.params.isIdentity(),
            ) { vm.resetAll(); }
        }
        items(Presets.all, key = { it.id }) { p ->
            PresetCard(
                title = p.name, desc = p.description,
                thumb = vm.presetThumbs[p.id], selected = vm.activePresetId == p.id,
            ) {
                vm.applyPreset(p.id)
            }
        }
        item(span = { GridItemSpan(2) }) {
            Button(onClick = { go(Screen.Edit) }, modifier = Modifier.fillMaxWidth()) { Text("Sesuaikan di Editor") }
        }
    }
}

@Composable
private fun PresetCard(
    title: String, desc: String, thumb: android.graphics.Bitmap?, selected: Boolean, onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = if (selected) BorderStroke(2.dp, Amber) else null,
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text("…", color = Muted)
            }
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (selected) Amber else androidx.compose.ui.graphics.Color.Unspecified)
            Text(desc, fontSize = 11.sp, color = Muted, maxLines = 2)
        }
    }
}
