package com.realshot.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.engine.CurveChannel
import com.realshot.ai.engine.CurvePoint
import com.realshot.ai.engine.Curves
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.HSL_BANDS
import com.realshot.ai.engine.HSL_BAND_HUES
import com.realshot.ai.engine.HSL_BAND_LABELS
import com.realshot.ai.engine.HistogramData
import com.realshot.ai.engine.Params
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------- histogram

@Composable
fun HistogramView(data: HistogramData?, modifier: Modifier = Modifier) {
    var showRgb by remember { mutableStateOf(true) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = showRgb, onClick = { showRgb = true }, label = { Text("RGB") })
            FilterChip(selected = !showRgb, onClick = { showRgb = false }, label = { Text("Luminance") })
        }
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).background(Color(0xFF0B0C0F), RoundedCornerShape(10.dp)),
        ) {
            val d = data ?: return@Canvas
            val w = size.width
            val h = size.height
            // skala log lembut agar puncak tunggal tidak menekan bagian lain
            fun plot(bins: IntArray, color: Color) {
                val path = Path()
                path.moveTo(0f, h)
                val mx = max(1f, sqrt(d.maxCount.toFloat()))
                for (i in 0 until 256) {
                    val v = sqrt(bins[i].toFloat()) / mx
                    path.lineTo(i / 255f * w, h - v * h * 0.95f)
                }
                path.lineTo(w, h)
                path.close()
                drawPath(path, color)
            }
            if (showRgb) {
                plot(d.r, Color(0x66FF4040))
                plot(d.g, Color(0x6640FF40))
                plot(d.b, Color(0x664080FF))
            } else {
                plot(d.lum, Color(0xAAE0E0E0))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- tone curve

@Composable
fun CurveEditor(
    params: EditParams,
    onLive: (Int, List<CurvePoint>) -> Unit,
    onCommit: () -> Unit,
    onDiscrete: (EditParams) -> Unit,
) {
    var channel by remember { mutableIntStateOf(CurveChannel.MASTER) }
    val pts = params.curves[channel]
    val ptsState = rememberUpdatedState(pts)
    val paramsState = rememberUpdatedState(params)
    val onDiscreteState = rememberUpdatedState(onDiscrete)
    val chColor = when (channel) {
        CurveChannel.RED -> Color(0xFFFF5A5A)
        CurveChannel.GREEN -> Color(0xFF5AFF7A)
        CurveChannel.BLUE -> Color(0xFF5A9AFF)
        else -> Color(0xFFE8E8E8)
    }
    var box by remember { mutableStateOf(IntSize(1, 1)) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in 0 until 4) {
                FilterChip(selected = channel == c, onClick = { channel = c }, label = { Text(CurveChannel.labels[c]) })
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(Color(0xFF0B0C0F), RoundedCornerShape(10.dp))
                .onSizeChanged { box = it }
                .pointerInput(channel) {
                    var idx = -1
                    detectDragGestures(
                        onDragStart = { o ->
                            val list = ptsState.value
                            val r = 28.dp.toPx()
                            var best = -1
                            var bd = Float.MAX_VALUE
                            for (i in list.indices) {
                                val dx = list[i].x * box.width - o.x
                                val dy = (1f - list[i].y) * box.height - o.y
                                val d = sqrt(dx * dx + dy * dy)
                                if (d < bd) { bd = d; best = i }
                            }
                            if (best >= 0 && bd <= r) {
                                idx = best
                            } else {
                                val nx = (o.x / box.width).coerceIn(0.02f, 0.98f)
                                val ny = (1f - o.y / box.height).coerceIn(0f, 1f)
                                val nl = (list + CurvePoint(nx, ny)).sortedBy { it.x }
                                idx = nl.indexOfFirst { it.x == nx && it.y == ny }
                                onLive(channel, nl)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val list = ptsState.value
                            if (idx in list.indices) {
                                val last = list.size - 1
                                val px = change.position.x / box.width
                                val py = (1f - change.position.y / box.height).coerceIn(0f, 1f)
                                val nx = when (idx) {
                                    0 -> 0f
                                    last -> 1f
                                    else -> px.coerceIn(list[idx - 1].x + 0.01f, list[idx + 1].x - 0.01f)
                                }
                                val nl = list.toMutableList()
                                nl[idx] = CurvePoint(nx, py)
                                onLive(channel, nl)
                            }
                        },
                        onDragEnd = { idx = -1; onCommit() },
                        onDragCancel = { idx = -1; onCommit() },
                    )
                }
                .pointerInput(channel) {
                    detectTapGestures(onDoubleTap = { o ->
                        val list = ptsState.value
                        val r = 28.dp.toPx()
                        val hit = (1 until list.size - 1).firstOrNull { i ->
                            val dx = list[i].x * box.width - o.x
                            val dy = (1f - list[i].y) * box.height - o.y
                            sqrt(dx * dx + dy * dy) <= r
                        }
                        if (hit != null) {
                            val nl = list.toMutableList()
                            nl.removeAt(hit)
                            onDiscreteState.value(paramsState.value.withCurve(channel, nl))
                        }
                    })
                },
        ) {
            val w = size.width
            val h = size.height
            for (i in 1..3) {
                val f = i / 4f
                drawLine(Color(0xFF262A32), Offset(w * f, 0f), Offset(w * f, h), 1f)
                drawLine(Color(0xFF262A32), Offset(0f, h * f), Offset(w, h * f), 1f)
            }
            drawLine(Color(0xFF3A3E48), Offset(0f, h), Offset(w, 0f), 1f)
            val lut = Curves.buildLut(pts, 128)
            val path = Path()
            for (i in 0 until 128) {
                val x = i / 127f * w
                val y = (1f - lut[i]) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, chColor, style = Stroke(width = 3f))
            for (p in pts) {
                drawCircle(Color.Black, 9f, Offset(p.x * w, (1f - p.y) * h))
                drawCircle(chColor, 7f, Offset(p.x * w, (1f - p.y) * h))
            }
        }
        Text(
            "Seret titik untuk membentuk kurva · sentuh area kosong untuk menambah titik · ketuk dua kali titik untuk menghapus",
            fontSize = 11.sp, color = Muted,
        )
        androidx.compose.material3.TextButton(
            onClick = { onDiscrete(params.withCurve(channel, listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f)))) },
            enabled = !params.curveIsIdentity(channel),
        ) { Text("Reset kurva ${CurveChannel.labels[channel]}") }
    }
}

// ---------------------------------------------------------------------------------------- HSL

private fun bandColor(i: Int): Color {
    val h = HSL_BAND_HUES[i]
    val c = android.graphics.Color.HSVToColor(floatArrayOf(h, 0.75f, 0.95f))
    return Color(c)
}

@Composable
fun HslPanel(
    params: EditParams,
    onLive: (EditParams) -> Unit,
    onCommit: () -> Unit,
    onReset: (EditParams) -> Unit,
) {
    var band by remember { mutableIntStateOf(0) }
    val key = HSL_BANDS[band]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in HSL_BANDS.indices) {
                val changed = params["hsl_${HSL_BANDS[i]}_h"] != 0f || params["hsl_${HSL_BANDS[i]}_s"] != 0f || params["hsl_${HSL_BANDS[i]}_l"] != 0f
                Box(
                    Modifier
                        .size(34.dp)
                        .background(bandColor(i), CircleShape)
                        .then(if (band == i || changed) Modifier.border(if (band == i) 3.dp else 1.5.dp, if (band == i) Color.White else Amber, CircleShape) else Modifier)
                        .clickable { band = i },
                )
            }
        }
        Text(HSL_BAND_LABELS[band], fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 13.sp)
        ParamSlider(Params.def("hsl_${key}_h"), params, onLive, onCommit, onReset, label = "Hue")
        ParamSlider(Params.def("hsl_${key}_s"), params, onLive, onCommit, onReset, label = "Saturation")
        ParamSlider(Params.def("hsl_${key}_l"), params, onLive, onCommit, onReset, label = "Luminance")
    }
}
