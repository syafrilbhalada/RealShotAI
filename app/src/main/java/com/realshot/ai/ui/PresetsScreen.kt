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
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
                SlimSlider(
                    value = vm.presetIntensity,
                    onValueChange = { vm.presetIntensity = it },
                    onValueChangeFinished = { vm.activePresetId?.let { id -> vm.applyPreset(id) } },
                    valueRange = 0f..1.2f,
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
            UserPresetsSection(vm)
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

@Composable
private fun NameDialog(title: String, initial: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    var name by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(initial) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { androidx.compose.material3.OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onOk(name) }) { Text("Simpan") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun UserPresetsSection(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var dialog by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) } // "save" | "gen:<id>" | "ren:<id>"
    var intensity by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(1f) }
    SectionCard("Preset saya") {
        Text("Preset menyimpan parameter edit, bukan gambar yang sudah dirender, sehingga bisa dipakai pada gambar lain.", fontSize = 11.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { dialog = "save" }) { Text("Simpan pengaturan saat ini") }
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                vm.importPresetText(t)
            }) { Text("Impor dari clipboard") }
        }
        Text("Smart Preset Generator — buat dari analisis gambar ini:", fontSize = 12.sp)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Presets.all) { b ->
                RsChip(selected = false, onClick = { dialog = "gen:${b.id}" }, label = { Text(b.name, fontSize = 12.sp) })
            }
        }
        if (vm.userPresets.isNotEmpty()) {
            Text("Intensitas saat memakai: ${(intensity * 100).roundToInt()}%", fontSize = 12.sp, color = Muted)
            SlimSlider(value = intensity, onValueChange = { intensity = it }, valueRange = 0f..1.2f)
        }
        for (up in vm.userPresets) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(up.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    androidx.compose.material3.TextButton(onClick = { vm.applyUserPreset(up, intensity) }) { Text("Pakai") }
                    androidx.compose.material3.TextButton(onClick = { dialog = "ren:${up.id}" }) { Text("Nama") }
                    androidx.compose.material3.TextButton(onClick = {
                        val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, vm.presetShareText(up))
                        }
                        ctx.startActivity(android.content.Intent.createChooser(i, "Bagikan preset"))
                    }) { Text("Bagikan") }
                    androidx.compose.material3.TextButton(onClick = { vm.deletePreset(up.id) }) { Text("Hapus") }
                }
            }
        }
    }
    val d = dialog
    if (d != null) {
        val onDismiss = { dialog = null }
        when {
            d == "save" -> NameDialog("Nama preset", "Preset saya", { vm.savePreset(it); dialog = null }, onDismiss)
            d.startsWith("gen:") -> {
                val id = d.removePrefix("gen:")
                NameDialog("Nama preset", (Presets.byId(id)?.name ?: "Preset") + " – analisis", { vm.generatePreset(id, it); dialog = null }, onDismiss)
            }
            d.startsWith("ren:") -> {
                val id = d.removePrefix("ren:")
                NameDialog("Ubah nama", vm.userPresets.firstOrNull { it.id == id }?.name ?: "", { vm.renamePreset(id, it); dialog = null }, onDismiss)
            }
        }
    }
}
