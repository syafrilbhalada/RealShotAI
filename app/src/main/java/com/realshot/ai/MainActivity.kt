package com.realshot.ai

import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import com.realshot.ai.ui.RealShotTheme
import com.realshot.ai.ui.SettingsScreen

enum class Screen(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Edit("Edit", Icons.Filled.Edit),
    Auto("Auto", Icons.Filled.Star),
    Double("Double", Icons.Filled.AddCircle),
    Presets("Preset", Icons.Filled.Favorite),
    History("Riwayat", Icons.Filled.DateRange),
    Settings("Atur", Icons.Filled.Settings),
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
    var screenName by rememberSaveable { mutableStateOf(Screen.Home.name) }
    val screen = Screen.valueOf(screenName)
    val go: (Screen) -> Unit = { target ->
        when {
            // Double Exposure kini bagian dari editor: foto yang sedang diedit otomatis menjadi Image 1.
            target == Screen.Double -> { vm.openTool("Double"); screenName = Screen.Edit.name }
            target == Screen.Edit && screen == Screen.Edit && vm.editorTool == "Double" -> { vm.openTool("Light") }
            else -> screenName = target.name
        }
    }
    val highlighted = if (screen == Screen.Edit && vm.editorTool == "Double") Screen.Double else screen
    val snack = remember { SnackbarHostState() }

    LaunchedEffect(vm.message) {
        val m = vm.message
        if (m != null) {
            snack.showSnackbar(m)
            vm.message = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    Screen.Home -> HomeScreen(vm, go)
                    Screen.Edit -> EditorScreen(vm, go)
                    Screen.Auto -> AutoScreen(vm, go)
                    Screen.Double -> EditorScreen(vm, go)
                    Screen.Presets -> PresetsScreen(vm, go)
                    Screen.History -> HistoryScreen(vm, go)
                    Screen.Settings -> SettingsScreen(vm)
                }
                if (vm.analyzing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Amber)
                }
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
            }
            val immersive = (screen == Screen.Edit || screen == Screen.Double) && vm.session != null
            if (!immersive) BottomBar(highlighted, go)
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
}

@Composable
private fun BottomBar(current: Screen, go: (Screen) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            for (s in Screen.values()) {
                val sel = s == current
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { go(s) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) Amber.copy(alpha = 0.16f) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 3.dp),
                    ) {
                        Icon(s.icon, contentDescription = s.label, tint = if (sel) Amber else Muted, modifier = Modifier.size(22.dp))
                    }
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
