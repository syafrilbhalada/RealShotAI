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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.realshot.ai.data.ExportFormat
import com.realshot.ai.export.ExportOptions
import com.realshot.ai.export.Exporter
import com.realshot.ai.export.ResolutionMode
import com.realshot.ai.provenance.CheckStatus
import com.realshot.ai.provenance.ProvenanceReader
import kotlin.math.roundToInt

@Composable
fun ExportDialog(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val s = vm.session
    var opts by remember { mutableStateOf(vm.defaultExportOptions()) }
    val ui = vm.exportUi

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.export(opts) else vm.message = "Izin penyimpanan diperlukan untuk menyimpan ke galeri (Android 9 ke bawah)"
    }
    fun startExport() {
        val need = Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (need) permLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.export(opts)
    }

    AlertDialog(
        onDismissRequest = { if (!ui.running) { vm.dismissExport(); onClose() } },
        title = { Text("Export") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val res = ui.result
                when {
                    ui.running -> {
                        LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth(), color = Amber)
                        Text(ui.message, fontSize = 13.sp)
                        Text("Merender dari file asli pada resolusi penuh…", fontSize = 11.sp, color = Muted)
                    }
                    res != null -> {
                        Text("Berhasil disimpan", fontWeight = FontWeight.SemiBold, color = Amber)
                        Text("${res.width}×${res.height} px · ${res.bytes / 1024} KB", fontSize = 13.sp)
                        Text(ui.message, fontSize = 12.sp, color = Muted)
                        Text(res.metadataNote, fontSize = 12.sp, color = Muted)
                        Button(onClick = {
                            val type = ctx.contentResolver.getType(res.uri) ?: "image/*"
                            val i = Intent(Intent.ACTION_SEND).apply {
                                this.type = type
                                putExtra(Intent.EXTRA_STREAM, res.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(i, "Bagikan gambar"))
                        }) { Text("Share Image") }
                    }
                    ui.error != null -> Text(ui.error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    else -> {
                        Text("Format", fontSize = 12.sp, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (f in ExportFormat.values()) {
                                FilterChip(selected = opts.format == f, onClick = { opts = opts.copy(format = f) }, label = { Text(f.label) })
                            }
                        }
                        Text("Resolusi", fontSize = 12.sp, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = opts.resolution == ResolutionMode.ORIGINAL, onClick = { opts = opts.copy(resolution = ResolutionMode.ORIGINAL) }, label = { Text("Asli") })
                            FilterChip(selected = opts.resolution == ResolutionMode.HIGH, onClick = { opts = opts.copy(resolution = ResolutionMode.HIGH) }, label = { Text("High 4096") })
                            FilterChip(selected = opts.resolution == ResolutionMode.CUSTOM, onClick = { opts = opts.copy(resolution = ResolutionMode.CUSTOM) }, label = { Text("Custom") })
                        }
                        if (opts.resolution == ResolutionMode.CUSTOM) {
                            Text("Sisi terpanjang: ${opts.customLongSide} px", fontSize = 12.sp)
                            Slider(
                                value = opts.customLongSide.toFloat(),
                                onValueChange = { opts = opts.copy(customLongSide = ((it / 64f).roundToInt() * 64).coerceIn(256, 8192)) },
                                valueRange = 256f..8192f,
                                colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber),
                            )
                        }
                        if (s != null) {
                            val (tw, th) = Exporter.targetSize(s.meta.width, s.meta.height, opts)
                            Text("Hasil: $tw×$th px (asli ${s.meta.width}×${s.meta.height})", fontSize = 12.sp, color = Muted)
                        }
                        if (opts.format != ExportFormat.PNG) {
                            Text("Kualitas: ${opts.quality}", fontSize = 12.sp)
                            Slider(
                                value = opts.quality.toFloat(),
                                onValueChange = { opts = opts.copy(quality = it.roundToInt()) },
                                valueRange = 50f..100f,
                                colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber),
                            )
                        }
                        if (opts.format == ExportFormat.JPG) {
                            SwitchRow("Pertahankan EXIF/metadata", opts.keepMetadata) { opts = opts.copy(keepMetadata = it) }
                            SwitchRow("Hapus lokasi GPS", opts.stripGps) { opts = opts.copy(stripGps = it) }
                        } else {
                            Text("PNG/WebP dari aplikasi ini tidak membawa EXIF. Pilih JPG untuk mempertahankan metadata.", fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!ui.running && ui.result == null) {
                Button(onClick = { startExport() }) { Text(if (ui.error != null) "Coba lagi" else "Save to Gallery") }
            } else if (ui.result != null) {
                TextButton(onClick = { vm.dismissExport(); onClose() }) { Text("Selesai") }
            }
        },
        dismissButton = {
            if (!ui.running && ui.result == null) {
                TextButton(onClick = {
                    if (ui.error != null) vm.dismissExport() else onClose()
                }) { Text(if (ui.error != null) "Ubah opsi" else "Batal") }
            }
        },
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ProvenanceDialog(vm: AppViewModel, onClose: () -> Unit) {
    LaunchedEffect(vm.session?.meta?.id) { vm.loadProvenance() }
    val r = vm.provenance
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Info asal gambar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r == null) {
                    Text("Membaca metadata…", color = Muted)
                } else {
                    for (item in r.items) {
                        val (label, color) = when (item.status) {
                            CheckStatus.FOUND -> "Ditemukan" to Amber
                            CheckStatus.NOT_FOUND_IN_SCANNED -> "Tidak ditemukan pada bagian yang dipindai" to Muted
                            CheckStatus.UNVERIFIABLE -> "Tidak dapat diverifikasi" to Color(0xFFFFB86B)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(item.detail, fontSize = 11.sp, color = Muted)
                        }
                    }
                    if (r.metadata.isNotEmpty()) {
                        Text("Metadata pada file", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        for ((k, v) in r.metadata) KeyValueRow(k, v)
                    } else {
                        Text("File ini tidak memiliki metadata EXIF yang dapat dibaca.", fontSize = 12.sp, color = Muted)
                    }
                    Text(ProvenanceReader.integrityNote, fontSize = 11.sp, color = Muted)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Tutup") } },
    )
}
