package com.realshot.ai.data

import com.realshot.ai.engine.parallelRows
import java.nio.ByteBuffer

/**
 * Konversi YUV 4:2:0 (planar maupun semi-planar, dengan stride sembarang) <-> ARGB, rentang terbatas.
 * Dipakai untuk membaca frame dari decoder dan menulis frame ke encoder video.
 */
object Yuv {

    /**
     * @param x0,y0 offset area terlihat (crop rect decoder), w,h ukuran area terlihat.
     * @param hd true = BT.709 (video HD), false = BT.601.
     */
    fun toArgb(
        yb: ByteBuffer, yRow: Int,
        ub: ByteBuffer, vb: ByteBuffer, uvRow: Int, uvPix: Int,
        x0: Int, y0: Int, w: Int, h: Int, hd: Boolean,
    ): IntArray {
        val out = IntArray(w * h)
        val kvr = if (hd) 1.793f else 1.596f
        val kug = if (hd) 0.213f else 0.391f
        val kvg = if (hd) 0.533f else 0.813f
        val kub = if (hd) 2.112f else 2.018f
        parallelRows(h) { ya, yb2 ->
            for (y in ya until yb2) {
                val yBase = (y0 + y) * yRow + x0
                val cBase = ((y0 + y) shr 1) * uvRow
                for (x in 0 until w) {
                    val yy = 1.164f * ((yb.get(yBase + x).toInt() and 255) - 16)
                    val ci = cBase + ((x0 + x) shr 1) * uvPix
                    val u = (ub.get(ci).toInt() and 255) - 128
                    val v = (vb.get(ci).toInt() and 255) - 128
                    val r = (yy + kvr * v + 0.5f).toInt().coerceIn(0, 255)
                    val g = (yy - kug * u - kvg * v + 0.5f).toInt().coerceIn(0, 255)
                    val b = (yy + kub * u + 0.5f).toInt().coerceIn(0, 255)
                    out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return out
    }

    /** Tulis ARGB (w,h genap) ke plane Y/U/V encoder. Chroma = rata-rata blok 2×2. */
    fun fromArgb(
        argb: IntArray, w: Int, h: Int,
        yb: ByteBuffer, yRow: Int,
        ub: ByteBuffer, vb: ByteBuffer, uvRow: Int, uvPix: Int, hd: Boolean,
    ) {
        val cy = if (hd) floatArrayOf(0.183f, 0.614f, 0.062f) else floatArrayOf(0.257f, 0.504f, 0.098f)
        val cu = if (hd) floatArrayOf(-0.101f, -0.339f, 0.439f) else floatArrayOf(-0.148f, -0.291f, 0.439f)
        val cv = if (hd) floatArrayOf(0.439f, -0.399f, -0.040f) else floatArrayOf(0.439f, -0.368f, -0.071f)
        parallelRows(h / 2) { ra, rb ->
            for (by in ra until rb) {
                val y0 = by * 2
                for (bx in 0 until w / 2) {
                    val x0 = bx * 2
                    var sr = 0; var sg = 0; var sb = 0
                    for (dy in 0..1) for (dx in 0..1) {
                        val p = argb[(y0 + dy) * w + x0 + dx]
                        val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
                        sr += r; sg += g; sb += b
                        val yv = 16f + cy[0] * r + cy[1] * g + cy[2] * b
                        yb.put((y0 + dy) * yRow + x0 + dx, (yv + 0.5f).toInt().coerceIn(0, 255).toByte())
                    }
                    val r = sr / 4f; val g = sg / 4f; val b = sb / 4f
                    val u = 128f + cu[0] * r + cu[1] * g + cu[2] * b
                    val v = 128f + cv[0] * r + cv[1] * g + cv[2] * b
                    val ci = by * uvRow + bx * uvPix
                    ub.put(ci, (u + 0.5f).toInt().coerceIn(0, 255).toByte())
                    vb.put(ci, (v + 0.5f).toInt().coerceIn(0, 255).toByte())
                }
            }
        }
    }
}
