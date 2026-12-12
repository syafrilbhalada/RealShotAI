package com.realshot.ai.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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

/**
 * Tampilan pratinjau dengan perbandingan before/after. Semua mode berbagi satu transformasi zoom/geser
 * (cubit untuk zoom, seret untuk menggeser, ketuk dua kali untuk reset) sehingga detail kulit/cahaya
 * dapat dibandingkan pada posisi yang persis sama.
 */
@Composable
fun CompareView(before: Bitmap, after: Bitmap?, mode: CompareMode, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var frac by remember { mutableFloatStateOf(0.5f) }
    var boxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
    val afterBmp = after ?: before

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
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val ns = (scale * zoom).coerceIn(1f, 8f)
                    scale = ns
                    offset = if (ns <= 1.001f) Offset.Zero else clampOffset(offset + pan, ns)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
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
            CompareMode.After -> Layer(afterBmp)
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
            Tag("${"%.1f".format(scale)}×", Alignment.BottomEnd)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Tag(text: String, at: Alignment) {
    Text(
        text,
        fontSize = 11.sp,
        color = Color.White,
        modifier = Modifier
            .align(at)
            .padding(8.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
