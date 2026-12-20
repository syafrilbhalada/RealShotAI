package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.Screen
import com.realshot.ai.data.ExportFormat
import com.realshot.ai.data.ProjectMeta
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    var confirmAll by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleting by remember { mutableStateOf<ProjectMeta?>(null) }

    Column(Modifier.fillMaxSize().padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Riwayat proyek", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            TextButton(onClick = { confirmAll = true }, enabled = vm.projects.isNotEmpty()) { Text("Hapus semua") }
        }
        Text("Gambar asli disimpan utuh; hanya parameter edit yang disimpan terpisah.", fontSize = 12.sp, color = Muted)
        if (vm.projects.isEmpty()) {
            Text("Belum ada proyek.", color = Muted, modifier = Modifier.padding(top = 16.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.projects, key = { it.id }) { p ->
                SectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FileThumb(vm.thumbPath(p.id), Modifier.size(72.dp), p.updatedAt)
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("${p.width}×${p.height} · ${formatDate(p.updatedAt)}", fontSize = 11.sp, color = Muted)
                            if (p.autoApplied) Text("Auto Realism diterapkan", fontSize = 11.sp, color = Amber)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { vm.openProject(p); go(Screen.Edit) }) { Text("Buka") }
                        OutlinedButton(onClick = { renaming = p }) { Text("Nama") }
                        OutlinedButton(onClick = { vm.duplicateProject(p) }) { Text("Duplikat") }
                        TextButton(onClick = { deleting = p }) { Text("Hapus") }
                    }
                }
            }
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Hapus semua riwayat?") },
            text = { Text("Semua proyek, salinan gambar asli di aplikasi, parameter edit, dan file sementara akan dihapus permanen. Foto yang sudah Anda export ke Galeri tidak ikut terhapus.") },
            confirmButton = { TextButton(onClick = { vm.deleteAllProjects(); confirmAll = false }) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Batal") } },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus proyek?") },
            text = { Text("\"${p.name}\" dan parameter editnya akan dihapus dari aplikasi.") },
            confirmButton = { TextButton(onClick = { vm.deleteProject(p); deleting = null }) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } },
        )
    }
    renaming?.let { p ->
        var name by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Ganti nama") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameProject(p, name); renaming = null }) { Text("Simpan") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Batal") } },
        )
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val st = vm.settings
    var confirm by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Pengaturan", fontWeight = FontWeight.Bold, fontSize = 22.sp)

        SectionCard("Pratinjau") {
            Text("Resolusi pratinjau editor (sisi terpanjang): ${st.previewLongSide} px", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (v in listOf(1024, 1280, 1600, 2048)) {
                    RsChip(selected = st.previewLongSide == v, onClick = { vm.updateSettings(st.copy(previewLongSide = v)) }, label = { Text("$v") })
                }
            }
            Text("Berlaku untuk gambar yang dibuka berikutnya. Export selalu memakai file asli pada resolusi penuh.", fontSize = 11.sp, color = Muted)
        }

        SectionCard("Export bawaan") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in ExportFormat.values()) {
                    RsChip(selected = st.exportFormat == f, onClick = { vm.updateSettings(st.copy(exportFormat = f)) }, label = { Text(f.label) })
                }
            }
            Text("Kualitas JPG/WebP: ${st.jpegQuality}", fontSize = 13.sp)
            SlimSlider(
                value = st.jpegQuality.toFloat(),
                onValueChange = { vm.updateSettings(st.copy(jpegQuality = it.roundToInt())) },
                valueRange = 50f..100f,
            )
            SwitchRow("Pertahankan EXIF/metadata (JPG)", st.keepMetadata) { vm.updateSettings(st.copy(keepMetadata = it)) }
            SwitchRow("Hapus lokasi GPS saat export", st.stripGps) { vm.updateSettings(st.copy(stripGps = it)) }
        }

        SectionCard("Privasi & data") {
            SwitchRow("Simpan parameter edit ke riwayat", st.autoSaveHistory) { vm.updateSettings(st.copy(autoSaveHistory = it)) }
            Text(
                "• Semua pemrosesan terjadi di perangkat. Aplikasi ini tidak meminta izin internet dan tidak mengunggah gambar apa pun.\n" +
                    "• Impor memakai Photo Picker sistem — tidak perlu izin akses seluruh galeri.\n" +
                    "• Gambar tidak dipakai untuk melatih model apa pun.",
                fontSize = 12.sp, color = Muted,
            )
            OutlinedButton(onClick = { confirm = true }) { Text("Hapus riwayat & file sementara") }
        }

        SectionCard("Tentang") {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val ver = remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" } }
            Text("RealShot $ver", fontWeight = FontWeight.SemiBold)
            Text(
                "Mesin pemrosesan: pipeline CPU multi-thread non-destruktif (Kotlin).\n" +
                    "Analisis: statistik piksel + ML Kit Face Detection (on-device).\n" +
                    "Aplikasi ini tidak menyatakan bahwa hasil edit berasal dari kamera sungguhan, dan tidak menghapus watermark atau penanda asal gambar.",
                fontSize = 12.sp, color = Muted,
            )
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Hapus riwayat & file sementara?") },
            text = { Text("Semua proyek di aplikasi akan dihapus permanen. Foto yang sudah di-export ke Galeri tidak terpengaruh.") },
            confirmButton = { TextButton(onClick = { vm.deleteAllProjects(); confirm = false }) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}
