package com.realshot.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.realshot.ai.export.VideoOptions
import kotlin.math.max
import kotlin.math.roundToInt

private fun clock(ms: Long): String {
    val t = ms / 1000
    return "%d:%02d.%d".format(t / 60, t % 60, (ms % 1000) / 100)
}

/** Panel proyek video: pilih frame acuan. Pengaturan di tab lain diedit pada frame ini lalu diterapkan ke seluruh frame saat export. */
@Composable
fun VideoPanel(vm: AppViewModel) {
    val s = vm.session ?: return
    val m = s.meta
    var pos by remember(m.id, m.framePosMs) { mutableFloatStateOf(m.framePosMs.toFloat()) }
    Text("Proyek video · ${clock(m.durationMs)} · ${m.width}×${m.height}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Text(
        "Semua tab edit (Cahaya, Warna, Kulit, Rambut, Selektif, Double Exposure, Crop, dll.) diatur pada satu frame acuan. " +
            "Saat export, pengaturan yang sama diterapkan ke setiap frame.",
        fontSize = 11.sp, color = Muted,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Frame acuan", fontSize = 12.sp, color = Muted)
        Text(clock(pos.toLong()), fontSize = 12.sp, color = Muted)
    }
    SlimSlider(value = pos, onValueChange = { pos = it }, valueRange = 0f..max(1f, m.durationMs.toFloat()), origin = 0f)
    OutlinedButton(onClick = { vm.setVideoFrame(pos.toLong()) }, enabled = pos.toLong() != m.framePosMs) { Text("Gunakan frame ini", fontSize = 12.sp) }
    Text("Mengganti frame menghapus koreksi kuas rambut manual (posisinya khusus satu frame). Pengaturan slider tetap.", fontSize = 10.sp, color = Muted)
}

@Composable
fun VideoExportDialog(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val s = vm.session ?: return
    val ui = vm.videoUi
    var maxLong by remember { mutableStateOf(1280) }
    var high by remember { mutableStateOf(false) }
    val duration = max(1L, s.meta.durationMs)
    var start by remember(s.meta.id) { mutableFloatStateOf(0f) }
    var end by remember(s.meta.id) { mutableFloatStateOf(duration.toFloat()) }
    val view = LocalView.current
    DisposableEffect(ui.running) {
        view.keepScreenOn = ui.running   // layar tetap menyala selama pemrosesan
        onDispose { view.keepScreenOn = false }
    }
    fun opts() = VideoOptions(
        maxLong = maxLong, bitsPerPixel = if (high) 0.16f else 0.09f,
        startMs = start.toLong(), endMs = if (end.toLong() >= duration) 0L else end.toLong(),
    )
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.exportVideo(opts()) else vm.message = "Izin penyimpanan diperlukan untuk menyimpan ke galeri (Android 9 ke bawah)"
    }
    fun start() {
        val need = Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (need) perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.exportVideo(opts())
    }

    AlertDialog(
        onDismissRequest = { if (!ui.running) { vm.dismissVideoExport(); onClose() } },
        title = { Text("Export video") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val res = ui.result
                when {
                    ui.running -> {
                        LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth(), color = Amber)
                        Text("${(ui.progress * 100).roundToInt()}% · ${ui.message}", fontSize = 13.sp)
                        Text("Setiap frame diproses di perangkat. Biarkan aplikasi tetap terbuka sampai selesai.", fontSize = 11.sp, color = Muted)
                    }
                    res != null -> {
                        Text("Berhasil disimpan", fontWeight = FontWeight.SemiBold, color = Amber)
                        Text("${res.width}×${res.height} · ${res.frames} frame · ${"%.1f".format(res.seconds)} dtk · ${res.bytes / 1024} KB", fontSize = 13.sp)
                        Text(ui.message, fontSize = 12.sp, color = Muted)
                        Text(res.note, fontSize = 12.sp, color = Muted)
                        Button(onClick = {
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, res.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(i, "Bagikan video"))
                        }) { Text("Share Video") }
                    }
                    ui.error != null -> Text(ui.error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    else -> {
                        Text("Durasi ${clock(s.meta.durationMs)}. Pengaturan foto yang sama diterapkan ke setiap frame.", fontSize = 12.sp)
                        Text("Potong durasi: ${clock(start.toLong())} – ${clock(end.toLong())}", fontSize = 12.sp, color = Muted)
                        SlimSlider(value = start, onValueChange = { start = it.coerceAtMost(max(0f, end - 500f)) }, valueRange = 0f..duration.toFloat(), origin = 0f)
                        SlimSlider(value = end, onValueChange = { end = it.coerceAtLeast(minOf(duration.toFloat(), start + 500f)) }, valueRange = 0f..duration.toFloat(), origin = 0f)
                        Text("Resolusi (sisi terpanjang)", fontSize = 12.sp, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((label, v) in listOf("480p" to 854, "720p" to 1280, "1080p" to 1920, "Asli" to 0)) {
                                RsChip(selected = maxLong == v, onClick = { maxLong = v }, label = { Text(label) })
                            }
                        }
                        Text("Kualitas", fontSize = 12.sp, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RsChip(selected = !high, onClick = { high = false }, label = { Text("Normal") })
                            RsChip(selected = high, onClick = { high = true }, label = { Text("Tinggi") })
                        }
                        Text(
                            "Pemrosesan memakai CPU, jadi bisa memakan beberapa menit untuk klip beberapa detik, terutama di 1080p dan ke atas. " +
                                "Mulai dengan 720p. Audio disalin tanpa diubah.",
                            fontSize = 11.sp, color = Muted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                ui.running -> TextButton(onClick = { vm.cancelVideo() }) { Text("Batalkan") }
                ui.result != null || ui.error != null -> TextButton(onClick = { vm.dismissVideoExport(); onClose() }) { Text("Tutup") }
                else -> Button(onClick = { start() }) { Text("Mulai export") }
            }
        },
        dismissButton = {
            if (!ui.running && ui.result == null && ui.error == null) TextButton(onClick = { vm.dismissVideoExport(); onClose() }) { Text("Batal") }
        },
    )
}
