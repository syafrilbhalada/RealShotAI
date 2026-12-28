package com.realshot.ai.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

enum class CompareMode(val label: String) {
    After("Hasil"),
    Slider("Slider"),
    Split("Split"),
    Side("Berdampingan"),
    Before("Asli"),
}

/** Gestur kanvas khusus (mis. Double Exposure): menggantikan zoom/geser saat aktif. Koordinat dalam fraksi gambar 0..1. */
class CanvasGesture(
    val paint: Boolean,
    val onTransform: (pan: Offset, zoom: Float, rotationDeg: Float) -> Unit,
    val onStrokeStart: () -> Unit,
    val onStroke: (x0: Float, y0: Float, x1: Float, y1: Float) -> Unit,
    val onStrokeEnd: () -> Unit,
)

/**
 * Tampilan pratinjau dengan perbandingan before/after. Semua mode berbagi satu transformasi zoom/geser
 * (cubit untuk zoom, seret untuk menggeser, ketuk dua kali untuk reset) sehingga detail kulit/cahaya
 * dapat dibandingkan pada posisi yang persis sama.
 */
@Composable
fun CompareView(before: Bitmap, after: Bitmap?, mode: CompareMode, modifier: Modifier = Modifier, canvasGesture: CanvasGesture? = null) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var frac by remember { mutableFloatStateOf(0.5f) }
    var boxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
    var holding by remember { mutableStateOf(false) }
    val afterBmp = after ?: before
    val gestureNow by rememberUpdatedState(canvasGesture)
    val gestureOn = canvasGesture != null
    val gesturePaint = canvasGesture?.paint == true
    val afterNow by rememberUpdatedState(afterBmp)
    // mode kuas boleh di-zoom; mode gestur lain (memindah Image 2) memakai gestur cubit untuk dirinya sendiri
    if (gestureOn && !gesturePaint && (scale != 1f || offset != Offset.Zero)) { scale = 1f; offset = Offset.Zero }

    fun fracOf(p0: Offset): Offset {
        // balikkan transformasi graphicsLayer (skala di tengah, lalu geser)
        val cx = boxSize.width / 2f; val cy = boxSize.height / 2f
        val p = Offset(cx + (p0.x - cx - offset.x) / scale, cy + (p0.y - cy - offset.y) / scale)
        val iw = afterNow.width.toFloat(); val ih = afterNow.height.toFloat()
        val k = minOf(boxSize.width / iw, boxSize.height / ih)
        val dw = iw * k; val dh = ih * k
        val l = (boxSize.width - dw) / 2f; val t = (boxSize.height - dh) / 2f
        return Offset(((p.x - l) / dw).coerceIn(0f, 1f), ((p.y - t) / dh).coerceIn(0f, 1f))
    }
    fun dispSize(): Offset {
        val iw = afterNow.width.toFloat(); val ih = afterNow.height.toFloat()
        val k = minOf(boxSize.width / iw, boxSize.height / ih)
        return Offset(iw * k, ih * k)
    }

    fun clampOffset(o: Offset, s: Float): Offset {
        val maxX = boxSize.width * (s - 1f) / 2f
        val maxY = boxSize.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier
            .background(Color.Black)
            .clipToBounds()
            .onSizeChanged { boxSize = it }
            .pointerInput(gestureOn, gesturePaint) {
                if (!gestureOn) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val ns = (scale * zoom).coerceIn(1f, 8f)
                        scale = ns
                        offset = if (ns <= 1.001f) Offset.Zero else clampOffset(offset + pan, ns)
                    }
                } else if (gesturePaint) {
                    // satu jari = melukis; dua jari = zoom / geser (goresan yang sedang berjalan dihentikan)
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var started = false
                        var multi = false
                        var prev = fracOf(down.position)
                        var last = down.position
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.count { it.pressed }
                            if (pressed == 0) {
                                // ketukan singkat tanpa geser = satu titik
                                if (!started && !multi) {
                                    gestureNow?.onStrokeStart()
                                    gestureNow?.onStroke(prev.x, prev.y, prev.x, prev.y)
                                    gestureNow?.onStrokeEnd()
                                } else if (started) gestureNow?.onStrokeEnd()
                                break
                            }
                            if (pressed >= 2) {
                                if (started) { gestureNow?.onStrokeEnd(); started = false }
                                multi = true
                                val z = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                val ns = (scale * z).coerceIn(1f, 8f)
                                scale = ns
                                offset = if (ns <= 1.001f) Offset.Zero else clampOffset(offset + pan, ns)
                                ev.changes.forEach { it.consume() }
                            } else if (!multi) {
                                val ch = ev.changes.first { it.pressed }
                                if (!started && (ch.position - down.position).getDistance() > slop) {
                                    started = true
                                    gestureNow?.onStrokeStart()
                                    gestureNow?.onStroke(prev.x, prev.y, prev.x, prev.y)
                                }
                                if (started) {
                                    val p = fracOf(ch.position)
                                    gestureNow?.onStroke(prev.x, prev.y, p.x, p.y)
                                    prev = p
                                    ch.consume()
                                }
                                last = ch.position
                            }
                        }
                    }
                } else {
                    detectTransformGestures { _, pan, zoom, rot ->
                        val d = dispSize()
                        gestureNow?.onTransform(Offset(pan.x / d.x, pan.y / d.y), zoom, rot)
                    }
                }
            }
            .pointerInput(gestureOn) {
                if (!gestureOn) detectTapGestures(
                    onDoubleTap = { if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                    onLongPress = { holding = true },
                    onPress = {
                        tryAwaitRelease()
                        holding = false
                    },
                )
            },
    ) {
        @Composable
        fun Layer(bmp: Bitmap) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                },
            ) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }

        when (mode) {
            CompareMode.After -> if (holding && !gestureOn) { Layer(before); Tag("Asli", Alignment.TopStart) } else Layer(afterBmp)
            CompareMode.Before -> Layer(before)
            CompareMode.Side -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) { Layer(before); Tag("Asli", Alignment.TopStart) }
                Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.5f)))
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) { Layer(afterBmp); Tag("Hasil", Alignment.TopEnd) }
            }
            CompareMode.Slider -> {
                Layer(afterBmp)
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        clipRect(right = this.size.width * frac) { this@drawWithContent.drawContent() }
                    },
                ) { Layer(before) }
                Tag("Asli", Alignment.TopStart)
                Tag("Hasil", Alignment.TopEnd)
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(40.dp)
                        .offset { IntOffset((frac * boxSize.width - 20.dp.toPx()).roundToInt(), 0) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                frac = (frac + drag.x / boxSize.width).coerceIn(0.02f, 0.98f)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White))
                    Box(Modifier.size(28.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        Text("↔", color = Color.Black, fontSize = 14.sp)
                    }
                }
            }
            CompareMode.Split -> {
                Layer(afterBmp)
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        clipRect(bottom = this.size.height * frac) { this@drawWithContent.drawContent() }
                    },
                ) { Layer(before) }
                Tag("Asli", Alignment.TopStart)
                Tag("Hasil", Alignment.BottomStart)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .offset { IntOffset(0, (frac * boxSize.height - 20.dp.toPx()).roundToInt()) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                frac = (frac + drag.y / boxSize.height).coerceIn(0.02f, 0.98f)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.height(2.dp).fillMaxWidth().background(Color.White))
                    Box(Modifier.size(28.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        Text("↕", color = Color.Black, fontSize = 14.sp)
                    }
                }
            }
        }
        if (scale > 1.05f) {
            Tag(
                if (gesturePaint) "${"%.1f".format(scale)}× · ketuk untuk reset" else "${"%.1f".format(scale)}×",
                Alignment.BottomEnd,
                if (gesturePaint) Modifier.clickable { scale = 1f; offset = Offset.Zero } else Modifier,
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Tag(text: String, at: Alignment, extra: Modifier = Modifier) {
    Text(
        text,
        fontSize = 11.sp,
        color = Color.White,
        modifier = Modifier
            .align(at)
            .then(extra)
            .padding(8.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
