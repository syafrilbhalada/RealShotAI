package com.realshot.ai

import android.app.Activity
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.realshot.ai.ui.AppViewModel
import com.realshot.ai.ui.AutoScreen
import com.realshot.ai.ui.Amber
import com.realshot.ai.ui.Line
import com.realshot.ai.ui.EditorScreen
import com.realshot.ai.ui.HistoryScreen
import com.realshot.ai.ui.HomeScreen
import com.realshot.ai.ui.Ink
import com.realshot.ai.ui.Muted
import com.realshot.ai.ui.Panel
import com.realshot.ai.ui.PresetsScreen
import com.realshot.ai.ui.MenuSheet
import com.realshot.ai.ui.RsIcons
import com.realshot.ai.ui.RealShotTheme
import com.realshot.ai.ui.SettingsScreen

/** Editor adalah satu-satunya layar; menu lain muncul sebagai lembar dari bawah. */
enum class Screen(val label: String, val title: String, val icon: ImageVector) {
    Home("Buka", "Buka & mulai", RsIcons.Open),
    Edit("Editor", "Editor", RsIcons.Editor),
    Auto("Auto", "Auto Realism", RsIcons.Auto),
    Double("Double", "Double Exposure", RsIcons.Double),
    Presets("Preset", "Preset", RsIcons.Preset),
    History("Riwayat", "Riwayat proyek", RsIcons.History),
    Settings("Atur", "Pengaturan", RsIcons.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        setContent {
            RealShotTheme {
                RealShotApp()
            }
        }
    }
}

@Composable
fun RealShotApp(vm: AppViewModel = viewModel()) {
    var sheetName by rememberSaveable { mutableStateOf<String?>(null) }
    val sheet = sheetName?.let { Screen.valueOf(it) }
    var confirmExit by remember { mutableStateOf(false) }
    val activity = LocalContext.current as? Activity
    val go: (Screen) -> Unit = { target ->
        when (target) {
            Screen.Edit -> sheetName = null
            // Double Exposure adalah bagian dari editor: foto yang sedang diedit otomatis menjadi Image 1.
            Screen.Double -> { vm.openTool("Double"); sheetName = null }
            else -> sheetName = target.name
        }
    }
    val snack = remember { SnackbarHostState() }

    LaunchedEffect(vm.message) {
        val m = vm.message
        if (m != null) {
            snack.showSnackbar(m)
            vm.message = null
        }
    }

    // Tombol kembali: tutup lembar/panel dulu (ditangani lebih dalam), lalu konfirmasi keluar.
    BackHandler { confirmExit = true }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EditorScreen(vm, go, sheetOpen = sheet != null)
                if (sheet != null) {
                    BackHandler { sheetName = null }
                    MenuSheet(sheet.title, onClose = { sheetName = null }) {
                        when (sheet) {
                            Screen.Home -> HomeScreen(vm, go)
                            Screen.Auto -> AutoScreen(vm, go)
                            Screen.Presets -> PresetsScreen(vm, go)
                            Screen.History -> HistoryScreen(vm, go)
                            Screen.Settings -> SettingsScreen(vm)
                            Screen.Edit, Screen.Double -> Unit
                        }
                    }
                }
                if (vm.analyzing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Amber)
                }
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
            }
            BottomBar(sheet ?: Screen.Edit) { target ->
                // ketuk menu yang sedang terbuka untuk menutupnya
                if (target == sheet) sheetName = null else go(target)
            }
        }
        val b = vm.busy
        if (b != null) {
            Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.72f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Amber)
                    Text(b)
                }
            }
        }
    }

    if (confirmExit) {
        val exporting = vm.exportUi.running || vm.videoUi.running
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Keluar dari RealShot?") },
            text = {
                Text(
                    when {
                        exporting -> "Export masih berjalan dan akan dibatalkan jika Anda keluar."
                        vm.session == null -> "Aplikasi akan ditutup."
                        vm.settings.autoSaveHistory -> "Proyek Anda tersimpan di Riwayat dan bisa dilanjutkan nanti."
                        else -> "Simpan otomatis dimatikan, jadi penyesuaian yang belum diexport akan hilang."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    vm.cancelVideo()
                    vm.flushPending()
                    activity?.finish()
                }) { Text("Keluar") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun BottomBar(current: Screen, onTap: (Screen) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            for (s in Screen.values()) {
                if (s == Screen.Double) continue
                val sel = s == current
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onTap(s) }
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(s.icon, contentDescription = s.label, tint = if (sel) Amber else Muted, modifier = Modifier.size(22.dp))
                    Text(
                        s.label, fontSize = 10.sp, maxLines = 1,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) Amber else Muted,
                    )
                }
            }
        }
    }
}
