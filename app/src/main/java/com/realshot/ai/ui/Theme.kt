package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.ParamDef
import kotlin.math.abs
import kotlin.math.roundToInt

val Amber = Color(0xFFE8A84A)
val Ink = Color(0xFF0E0F12)
val Panel = Color(0xFF16181D)
val PanelHi = Color(0xFF1F2229)
val Muted = Color(0xFFA5A9B3)

private val RsScheme = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1A1200),
    secondary = Color(0xFF7FB3FF),
    onSecondary = Color(0xFF001B3D),
    background = Ink,
    onBackground = Color(0xFFECECEC),
    surface = Panel,
    onSurface = Color(0xFFECECEC),
    surfaceVariant = PanelHi,
    onSurfaceVariant = Muted,
    outline = Color(0xFF3A3E48),
    error = Color(0xFFFF6B6B),
)

@Composable
fun RealShotTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RsScheme, content = content)
}

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            content()
        }
    }
}

fun fmtValue(v: Float, def: ParamDef): String {
    val r = v.roundToInt()
    return if (def.min < 0f && r > 0) "+$r" else "$r"
}

/**
 * Slider satu parameter. Geser = pratinjau langsung; lepas = tercatat di undo; ketuk dua kali pada label = reset.
 */
@Composable
fun ParamSlider(
    def: ParamDef,
    params: EditParams,
    onLive: (EditParams) -> Unit,
    onCommit: () -> Unit,
    onReset: (EditParams) -> Unit,
    label: String = def.label,
) {
    val value = params[def.key]
    val paramsNow by rememberUpdatedState(params)
    val onResetNow by rememberUpdatedState(onReset)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                label,
                fontSize = 13.sp,
                color = if (abs(value - def.default) > 0.01f) Amber else Muted,
                modifier = Modifier.pointerInput(def.key) {
                    detectTapGestures(onDoubleTap = { onResetNow(paramsNow.with(def.key, def.default)) })
                },
            )
            Text(fmtValue(value, def), fontSize = 13.sp, color = if (abs(value - def.default) > 0.01f) Amber else Muted)
        }
        Slider(
            value = value.coerceIn(def.min, def.max),
            onValueChange = { onLive(params.with(def.key, it)) },
            onValueChangeFinished = onCommit,
            valueRange = def.min..def.max,
            colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber, inactiveTrackColor = Color(0xFF30343D)),
        )
    }
}

val ScreenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

@Composable
fun KeyValueRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(k, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(0.38f))
        Text(v, fontSize = 12.sp, modifier = Modifier.weight(0.62f))
    }
}
