package com.realshot.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Brush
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

val Amber = Color(0xFFF2B560)
val AmberDeep = Color(0xFFD9822B)
val Ink = Color(0xFF0A0B0E)
val Panel = Color(0xFF13151A)
val PanelHi = Color(0xFF1B1E25)
val Line = Color(0xFF272B34)
val Muted = Color(0xFF9AA0AC)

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
    outline = Line,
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
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = BorderStroke(1.dp, Line),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.2.sp)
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
        SlimSlider(
            value = value.coerceIn(def.min, def.max),
            onValueChange = { onLive(params.with(def.key, it)) },
            onValueChangeFinished = onCommit,
            valueRange = def.min..def.max,
            origin = if (def.min < 0f && def.max > 0f) 0f else def.min,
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

/**
 * Slider tipis: jalur 2 dp, ibu jari kecil. Untuk nilai bipolar, jalur aktif diisi dari titik [origin]
 * (mis. 0) sehingga arah perubahan langsung terlihat. Geser = onValueChange; lepas = onValueChangeFinished.
 */
@Composable
fun SlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    origin: Float? = null,
) {
    val changeNow by rememberUpdatedState(onValueChange)
    val finishNow by rememberUpdatedState(onValueChangeFinished)
    var widthPx by remember { mutableIntStateOf(1) }
    val padPx = with(LocalDensity.current) { 7.dp.toPx() }
    val start = valueRange.start
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val o = (origin ?: if (start < 0f && valueRange.endInclusive > 0f) 0f else start).coerceIn(start, valueRange.endInclusive)

    fun toValue(x: Float): Float {
        val usable = (widthPx - 2f * padPx).coerceAtLeast(1f)
        return start + ((x - padPx) / usable).coerceIn(0f, 1f) * span
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(start, span) {
                detectTapGestures(onTap = { changeNow(toValue(it.x)); finishNow?.invoke() })
            }
            .pointerInput(start, span) {
                detectHorizontalDragGestures(
                    onDragStart = { changeNow(toValue(it.x)) },
                    onDragEnd = { finishNow?.invoke() },
                    onDragCancel = { finishNow?.invoke() },
                    onHorizontalDrag = { ch, _ -> ch.consume(); changeNow(toValue(ch.position.x)) },
                )
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val usable = size.width - 2f * padPx
            val cy = size.height / 2f
            fun xOf(v: Float) = padPx + ((v - start) / span).coerceIn(0f, 1f) * usable
            val track = 2.dp.toPx()
            drawLine(Line, Offset(padPx, cy), Offset(padPx + usable, cy), strokeWidth = track, cap = StrokeCap.Round)
            val xv = xOf(value)
            val xo = xOf(o)
            drawLine(Amber, Offset(minOf(xv, xo), cy), Offset(maxOf(xv, xo), cy), strokeWidth = track, cap = StrokeCap.Round)
            if (start < o && o < valueRange.endInclusive) {
                drawLine(Muted.copy(alpha = 0.6f), Offset(xo, cy - 4.dp.toPx()), Offset(xo, cy + 4.dp.toPx()), strokeWidth = 1.dp.toPx())
            }
            drawCircle(Color(0xFF0A0B0E), radius = 7.dp.toPx(), center = Offset(xv, cy))
            drawCircle(Amber, radius = 5.5.dp.toPx(), center = Offset(xv, cy))
        }
    }
}

/** Chip berbentuk pil: pengganti FilterChip dengan tampilan lebih bersih. */
@Composable
fun RsChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    val shape = RoundedCornerShape(50)
    val fg = if (selected) Amber else Muted
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) Amber.copy(alpha = 0.14f) else Color.Transparent, shape)
            .border(1.dp, if (selected) Amber.copy(alpha = 0.7f) else Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) { label() }
    }
}

/** Pil aksi utama (mis. Export). */
@Composable
fun GradientPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Amber, AmberDeep)), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Text(text, color = Color(0xFF1A1200), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}
