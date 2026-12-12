package com.realshot.ai.engine

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Resampling bilinear murni Kotlin (dapat diuji di JVM). */
object Resample {

    fun mask(src: FloatArray, w: Int, h: Int, nw: Int, nh: Int): FloatArray {
        if (w == nw && h == nh) return src.copyOf()
        val out = FloatArray(nw * nh)
        parallelRows(nh) { y0, y1 ->
            for (y in y0 until y1) {
                val fy = (y + 0.5f) * h / nh - 0.5f
                val ya = floor(fy).toInt()
                val ty = fy - ya
                val yA = ya.coerceIn(0, h - 1)
                val yB = (ya + 1).coerceIn(0, h - 1)
                for (x in 0 until nw) {
                    val fx = (x + 0.5f) * w / nw - 0.5f
                    val xa = floor(fx).toInt()
                    val tx = fx - xa
                    val xA = xa.coerceIn(0, w - 1)
                    val xB = (xa + 1).coerceIn(0, w - 1)
                    val top = src[yA * w + xA] + (src[yA * w + xB] - src[yA * w + xA]) * tx
                    val bot = src[yB * w + xA] + (src[yB * w + xB] - src[yB * w + xA]) * tx
                    out[y * nw + x] = top + (bot - top) * ty
                }
            }
        }
        return out
    }

    fun argb(src: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        if (w == nw && h == nh) return src.copyOf()
        val out = IntArray(nw * nh)
        // downscale kuat: rata-rata kotak; upscale / ringan: bilinear
        val boxX = max(1, w / nw)
        val boxY = max(1, h / nh)
        parallelRows(nh) { y0, y1 ->
            for (y in y0 until y1) {
                val fy = (y + 0.5f) * h / nh - 0.5f
                val ya = floor(fy).toInt()
                val ty = fy - ya
                for (x in 0 until nw) {
                    val fx = (x + 0.5f) * w / nw - 0.5f
                    val xa = floor(fx).toInt()
                    val tx = fx - xa
                    if (boxX > 1 || boxY > 1) {
                        val cx = ((x + 0.5f) * w / nw).toInt()
                        val cy = ((y + 0.5f) * h / nh).toInt()
                        val sx0 = max(0, cx - boxX / 2)
                        val sy0 = max(0, cy - boxY / 2)
                        val sx1 = min(w, sx0 + boxX)
                        val sy1 = min(h, sy0 + boxY)
                        var a = 0; var r = 0; var g = 0; var b = 0; var c = 0
                        for (yy in sy0 until sy1) for (xx in sx0 until sx1) {
                            val p = src[yy * w + xx]
                            a += p ushr 24; r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255; c++
                        }
                        out[y * nw + x] = ((a / c) shl 24) or ((r / c) shl 16) or ((g / c) shl 8) or (b / c)
                    } else {
                        val xA = xa.coerceIn(0, w - 1)
                        val xB = (xa + 1).coerceIn(0, w - 1)
                        val yA = ya.coerceIn(0, h - 1)
                        val yB = (ya + 1).coerceIn(0, h - 1)
                        val p00 = src[yA * w + xA]; val p10 = src[yA * w + xB]
                        val p01 = src[yB * w + xA]; val p11 = src[yB * w + xB]
                        out[y * nw + x] = (bil(p00, p10, p01, p11, tx, ty, 24) shl 24) or
                            (bil(p00, p10, p01, p11, tx, ty, 16) shl 16) or
                            (bil(p00, p10, p01, p11, tx, ty, 8) shl 8) or
                            bil(p00, p10, p01, p11, tx, ty, 0)
                    }
                }
            }
        }
        return out
    }

    private fun bil(p00: Int, p10: Int, p01: Int, p11: Int, tx: Float, ty: Float, sh: Int): Int {
        val a = (p00 ushr sh) and 255
        val b = (p10 ushr sh) and 255
        val c = (p01 ushr sh) and 255
        val d = (p11 ushr sh) and 255
        val top = a + (b - a) * tx
        val bot = c + (d - c) * tx
        return (top + (bot - top) * ty + 0.5f).toInt().coerceIn(0, 255)
    }

    fun fitSize(w: Int, h: Int, maxLong: Int): Pair<Int, Int> {
        val long = max(w, h)
        if (long <= maxLong) return w to h
        val s = maxLong.toFloat() / long
        return max(1, (w * s).toInt()) to max(1, (h * s).toInt())
    }
}
