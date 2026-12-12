package com.realshot.ai.engine

import java.util.stream.IntStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Jalankan [body] untuk rentang baris [y0,y1) secara paralel dalam beberapa band. */
inline fun parallelRows(height: Int, crossinline body: (Int, Int) -> Unit) {
    val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
    val bands = if (height < 64) 1 else cores * 3
    val per = (height + bands - 1) / bands
    if (bands == 1) {
        body(0, height)
        return
    }
    IntStream.range(0, bands).parallel().forEach { b ->
        val y0 = b * per
        val y1 = min(height, y0 + per)
        if (y0 < y1) body(y0, y1)
    }
}

fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp01((x - e0) / (e1 - e0))
    return t * t * (3f - 2f * t)
}

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Hash integer deterministik -> float [0,1). Dipakai untuk noise yang konsisten antar band/resolusi. */
fun hash01(x: Int, y: Int, seed: Int): Float {
    var h = x * 374761393 + y * 668265263 + seed * 1274126177
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

/** Value noise bilinear, output [-1,1]. */
fun valueNoise(x: Float, y: Float, seed: Int): Float {
    val xi = floor(x).toInt()
    val yi = floor(y).toInt()
    val fx = x - xi
    val fy = y - yi
    val a = hash01(xi, yi, seed)
    val b = hash01(xi + 1, yi, seed)
    val c = hash01(xi, yi + 1, seed)
    val d = hash01(xi + 1, yi + 1, seed)
    val top = a + (b - a) * fx
    val bot = c + (d - c) * fx
    return (top + (bot - top) * fy) * 2f - 1f
}

/** Blur gaussian-aproksimasi (3x box blur, running sum). O(n) tidak bergantung radius. */
fun gaussBlur(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
    if (sigma < 0.3f) return src.copyOf()
    val boxes = boxSizesForGauss(sigma, 3)
    var a = src.copyOf()
    var b = FloatArray(src.size)
    for (bx in boxes) {
        val r = (bx - 1) / 2
        boxH(a, b, w, h, r)
        boxV(b, a, w, h, r)
    }
    return a
}

private fun boxSizesForGauss(sigma: Float, n: Int): IntArray {
    val wIdeal = sqrt(12f * sigma * sigma / n + 1f)
    var wl = floor(wIdeal).toInt()
    if (wl % 2 == 0) wl--
    val wu = wl + 2
    val mIdeal = (12f * sigma * sigma - n * wl * wl - 4f * n * wl - 3f * n) / (-4f * wl - 4f)
    val m = Math.round(mIdeal)
    return IntArray(n) { if (it < m) max(1, wl) else max(1, wu) }
}

private fun boxH(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
    if (r <= 0) { System.arraycopy(src, 0, dst, 0, src.size); return }
    val inv = 1f / (2 * r + 1)
    parallelRows(h) { y0, y1 ->
        for (y in y0 until y1) {
            val row = y * w
            var acc = 0f
            for (i in -r..r) acc += src[row + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[row + x] = acc * inv
                val add = min(w - 1, x + r + 1)
                val sub = max(0, x - r)
                acc += src[row + add] - src[row + sub]
            }
        }
    }
}

private fun boxV(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
    if (r <= 0) { System.arraycopy(src, 0, dst, 0, src.size); return }
    val inv = 1f / (2 * r + 1)
    // proses per blok kolom agar akses cache-friendly dan bisa paralel
    val cols = w
    val blocks = (cols + 31) / 32
    IntStream.range(0, blocks).parallel().forEach { bi ->
        val x0 = bi * 32
        val x1 = min(cols, x0 + 32)
        for (x in x0 until x1) {
            var acc = 0f
            for (i in -r..r) acc += src[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                dst[y * w + x] = acc * inv
                val add = min(h - 1, y + r + 1)
                val sub = max(0, y - r)
                acc += src[add * w + x] - src[sub * w + x]
            }
        }
    }
}

/** Downscale box-average sebuah bidang ARGB ke ukuran (lw x lh); mengembalikan luminance & min-channel. */
class LowRes(val w: Int, val h: Int, val lum: FloatArray, val minCh: FloatArray)

fun buildLowRes(src: IntArray, w: Int, h: Int, factor: Int): LowRes {
    val lw = max(1, w / factor)
    val lh = max(1, h / factor)
    val lum = FloatArray(lw * lh)
    val minC = FloatArray(lw * lh)
    for (ly in 0 until lh) {
        val ys = ly * h / lh
        val ye = max(ys + 1, (ly + 1) * h / lh)
        for (lx in 0 until lw) {
            val xs = lx * w / lw
            val xe = max(xs + 1, (lx + 1) * w / lw)
            var sl = 0f
            var sm = 0f
            var cnt = 0
            val stepY = max(1, (ye - ys) / 4)
            val stepX = max(1, (xe - xs) / 4)
            var yy = ys
            while (yy < ye) {
                var xx = xs
                while (xx < xe) {
                    val p = src[yy * w + xx]
                    val r = ((p shr 16) and 255) / 255f
                    val g = ((p shr 8) and 255) / 255f
                    val b = (p and 255) / 255f
                    sl += 0.2126f * r + 0.7152f * g + 0.0722f * b
                    sm += min(r, min(g, b))
                    cnt++
                    xx += stepX
                }
                yy += stepY
            }
            lum[ly * lw + lx] = sl / cnt
            minC[ly * lw + lx] = sm / cnt
        }
    }
    return LowRes(lw, lh, lum, minC)
}

/** Sampling bilinear pada bidang low-res dengan koordinat piksel global. */
fun sampleLow(plane: FloatArray, lw: Int, lh: Int, gx: Float, gy: Float, fullW: Int, fullH: Int): Float {
    val fx = (gx + 0.5f) / fullW * lw - 0.5f
    val fy = (gy + 0.5f) / fullH * lh - 0.5f
    val x0 = floor(fx).toInt()
    val y0 = floor(fy).toInt()
    val tx = fx - x0
    val ty = fy - y0
    val xa = x0.coerceIn(0, lw - 1)
    val xb = (x0 + 1).coerceIn(0, lw - 1)
    val ya = y0.coerceIn(0, lh - 1)
    val yb = (y0 + 1).coerceIn(0, lh - 1)
    val a = plane[ya * lw + xa]
    val b = plane[ya * lw + xb]
    val c = plane[yb * lw + xa]
    val d = plane[yb * lw + xb]
    val top = a + (b - a) * tx
    val bot = c + (d - c) * tx
    return top + (bot - top) * ty
}
