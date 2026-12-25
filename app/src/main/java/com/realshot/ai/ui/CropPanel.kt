package com.realshot.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.engine.CropOps
import com.realshot.ai.engine.CropSpec
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private class AspectOpt(val label: String, val ratio: Float?, val original: Boolean = false)

private val ASPECTS = listOf(
    AspectOpt("Bebas", null),
    AspectOpt("Asli", null, original = true),
    AspectOpt("1:1", 1f),
    AspectOpt("4:5", 4f / 5f),
    AspectOpt("3:4", 3f / 4f),
    AspectOpt("2:3", 2f / 3f),
    AspectOpt("9:16", 9f / 16f),
    AspectOpt("16:9", 16f / 9f),
    AspectOpt("3:2", 3f / 2f),
    AspectOpt("4:3", 4f / 3f),
    AspectOpt("5:4", 5f / 4f),
)

/** Panel crop: rasio, putar, flip, luruskan. Kotak crop digeser langsung di atas gambar (lihat [CropOverlay]). */
@Composable
fun CropPanel(vm: AppViewModel) {
    val c = vm.crop
    val cv = vm.cropCanvas()

    Text(
        "Seret sudut atau tepi kotak di atas gambar. File asli tidak diubah; crop ikut diterapkan saat export.",
        fontSize = 11.sp, color = Muted,
    )
    Text("Rasio", fontSize = 11.sp, color = Amber, modifier = Modifier.fillMaxWidth())
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ASPECTS) { a ->
            val sel = if (a.original) vm.cropAspect != null && cv != null && abs(vm.cropAspect!! - cv.first.toFloat() / cv.second) < 0.002f
            else if (a.ratio == null) vm.cropAspect == null
            else vm.cropAspect != null && (abs(vm.cropAspect!! - a.ratio) < 0.002f || abs(vm.cropAspect!! - 1f / a.ratio) < 0.002f && a.ratio != 1f)
            RsChip(selected = sel, onClick = {
                if (cv == null) return@RsChip
                val ratio = if (a.original) cv.first.toFloat() / cv.second else a.ratio
                vm.cropAspect = ratio
                if (ratio != null) {
                    val cx = (c.l + c.r) / 2f; val cy = (c.t + c.b) / 2f
                    val box = CropOps.fitAspect(ratio, cv.first, cv.second, cx, cy)
                    vm.updateCrop(c.copy(l = box[0], t = box[1], r = box[2], b = box[3]))
                }
            }, label = { Text(a.label, fontSize = 12.sp) })
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { rotate(vm, -1) }) { Text("⟲ 90°", fontSize = 12.sp) }
        OutlinedButton(onClick = { rotate(vm, 1) }) { Text("⟳ 90°", fontSize = 12.sp) }
        OutlinedButton(onClick = { vm.updateCrop(c.copy(flipH = !c.flipH, l = 1f - c.r, r = 1f - c.l)) }) { Text("⇋ Flip", fontSize = 12.sp) }
        OutlinedButton(onClick = { vm.updateCrop(c.copy(flipV = !c.flipV, t = 1f - c.b, b = 1f - c.t)) }) { Text("⇅ Flip", fontSize = 12.sp) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = {
            val a = vm.cropAspect
            if (a != null && cv != null) {
                val na = 1f / a
                vm.cropAspect = na
                val box = CropOps.fitAspect(na, cv.first, cv.second, (c.l + c.r) / 2f, (c.t + c.b) / 2f)
                vm.updateCrop(c.copy(l = box[0], t = box[1], r = box[2], b = box[3]))
            }
        }, enabled = vm.cropAspect != null) { Text("Tukar potret/lanskap", fontSize = 12.sp) }
        OutlinedButton(onClick = { vm.resetCrop() }, enabled = !c.isIdentity) { Text("Reset crop", fontSize = 12.sp) }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Luruskan", fontSize = 12.sp, color = Muted)
            Text("${"%.1f".format(c.straighten)}°", fontSize = 12.sp, color = Muted)
        }
        SlimSlider(
            value = c.straighten, onValueChange = { vm.updateCrop(vm.crop.copy(straighten = (it * 2f).roundToInt() / 2f)) },
            valueRange = -30f..30f, origin = 0f,
        )
    }
    if (cv != null) {
        val (ow, oh) = CropOps.outputSize(vm.session?.pw ?: 1, vm.session?.ph ?: 1, c)
        val m = vm.session?.meta
        if (m != null) {
            val k = m.width.toFloat() / (vm.session?.pw ?: 1)
            Text("Hasil export ≈ ${(ow * k).roundToInt()}×${(oh * k).roundToInt()} px", fontSize = 10.sp, color = Muted)
        }
    }
}

private fun rotate(vm: AppViewModel, dir: Int) {
    val c = vm.crop
    // bingkai berubah: kotak crop kembali ke seluruh gambar
    vm.cropAspect = null
    vm.updateCrop(c.copy(rot90 = ((c.rot90 + dir) % 4 + 4) % 4, l = 0f, t = 0f, r = 1f, b = 1f))
}

/**
 * Kotak crop interaktif di atas gambar. [iw]×[ih] = ukuran gambar yang sedang ditampilkan (hasil transformasi, belum dipotong).
 * Koordinat kotak disimpan sebagai pecahan 0..1 di [CropSpec].
 */
@Composable
fun CropOverlay(vm: AppViewModel, iw: Int, ih: Int, modifier: Modifier = Modifier) {
    val spec by rememberUpdatedState(vm.crop)
    val aspect by rememberUpdatedState(vm.cropAspect)

    Canvas(
        modifier.pointerInput(iw, ih) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val k = min(size.width / iw.toFloat(), size.height / ih.toFloat())
                val dw = iw * k; val dh = ih * k
                val l0 = (size.width - dw) / 2f; val t0 = (size.height - dh) / 2f
                val c = spec
                val px0 = l0 + c.l * dw; val py0 = t0 + c.t * dh
                val px1 = l0 + c.r * dw; val py1 = t0 + c.b * dh
                val hit = 40.dp.toPx()
                val p = down.position
                fun d(x: Float, y: Float) = sqrt((p.x - x) * (p.x - x) + (p.y - y) * (p.y - y))
                val corners = listOf(Offset(px0, py0), Offset(px1, py0), Offset(px0, py1), Offset(px1, py1))
                var handle = -1
                var best = hit
                for (i in 0..3) { val dd = d(corners[i].x, corners[i].y); if (dd < best) { best = dd; handle = i } }
                if (handle < 0 && aspect == null) {
                    val e = hit * 0.7f
                    val inX = p.x in px0..px1; val inY = p.y in py0..py1
                    if (inY && abs(p.x - px0) < e) handle = 4
                    else if (inY && abs(p.x - px1) < e) handle = 6
                    else if (inX && abs(p.y - py0) < e) handle = 5
                    else if (inX && abs(p.y - py1) < e) handle = 7
                }
                if (handle < 0 && p.x in px0..px1 && p.y in py0..py1) handle = 8
                if (handle < 0) return@awaitEachGesture
                down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val dx = (ch.position.x - ch.previousPosition.x) / dw
                    val dy = (ch.position.y - ch.previousPosition.y) / dh
                    ch.consume()
                    val cur = spec
                    val ka = aspect?.let { it * ih / iw }   // rasio piksel -> rasio pecahan
                    val r = CropOps.dragRect(floatArrayOf(cur.l, cur.t, cur.r, cur.b), handle, dx, dy, ka)
                    vm.updateCrop(cur.copy(l = r[0], t = r[1], r = r[2], b = r[3]))
                }
            }
        },
    ) {
        val k = min(size.width / iw.toFloat(), size.height / ih.toFloat())
        val dw = iw * k; val dh = ih * k
        val l0 = (size.width - dw) / 2f; val t0 = (size.height - dh) / 2f
        val c = spec
        val x0 = l0 + c.l * dw; val y0 = t0 + c.t * dh
        val x1 = l0 + c.r * dw; val y1 = t0 + c.b * dh
        val dim = Color.Black.copy(alpha = 0.58f)
        // area di luar kotak diredupkan
        drawRect(dim, Offset(l0, t0), Size(dw, y0 - t0))
        drawRect(dim, Offset(l0, y1), Size(dw, t0 + dh - y1))
        drawRect(dim, Offset(l0, y0), Size(x0 - l0, y1 - y0))
        drawRect(dim, Offset(x1, y0), Size(l0 + dw - x1, y1 - y0))
        drawRect(Color.White, Offset(x0, y0), Size(x1 - x0, y1 - y0), style = Stroke(1.5.dp.toPx()))
        val grid = Color.White.copy(alpha = 0.35f)
        for (i in 1..2) {
            val gx = x0 + (x1 - x0) * i / 3f; val gy = y0 + (y1 - y0) * i / 3f
            drawLine(grid, Offset(gx, y0), Offset(gx, y1), 0.7.dp.toPx())
            drawLine(grid, Offset(x0, gy), Offset(x1, gy), 0.7.dp.toPx())
        }
        val a = 18.dp.toPx(); val sw = 3.5.dp.toPx()
        fun corner(x: Float, y: Float, sx: Float, sy: Float) {
            drawLine(Amber, Offset(x, y), Offset(x + sx * a, y), sw)
            drawLine(Amber, Offset(x, y), Offset(x, y + sy * a), sw)
        }
        corner(x0, y0, 1f, 1f); corner(x1, y0, -1f, 1f); corner(x0, y1, 1f, -1f); corner(x1, y1, -1f, -1f)
    }
}
