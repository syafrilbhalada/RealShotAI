package com.realshot.ai.engine

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Crop non-destruktif. Urutan operasi: putar 90° → flip → luruskan (rotasi kecil, otomatis diperbesar agar
 * tidak ada sudut kosong) → potong sesuai kotak [l,t,r,b] (pecahan 0..1 pada bingkai hasil transformasi).
 * File asli tidak pernah diubah.
 */
data class CropSpec(
    val rot90: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val straighten: Float = 0f,
    val l: Float = 0f,
    val t: Float = 0f,
    val r: Float = 1f,
    val b: Float = 1f,
) {
    val hasTransform: Boolean get() = (rot90 and 3) != 0 || flipH || flipV || abs(straighten) > 0.01f
    val hasRect: Boolean get() = l > 0.0005f || t > 0.0005f || r < 0.9995f || b < 0.9995f
    val isIdentity: Boolean get() = !hasTransform && !hasRect

    fun toJson(): String = JSONObject()
        .put("rot90", rot90 and 3).put("flipH", flipH).put("flipV", flipV)
        .put("straighten", straighten.toDouble())
        .put("l", l.toDouble()).put("t", t.toDouble()).put("r", r.toDouble()).put("b", b.toDouble())
        .toString()

    companion object {
        fun fromJson(s: String): CropSpec = try {
            val o = JSONObject(s)
            CropSpec(
                o.optInt("rot90", 0) and 3, o.optBoolean("flipH"), o.optBoolean("flipV"),
                o.optDouble("straighten", 0.0).toFloat().coerceIn(-45f, 45f),
                o.optDouble("l", 0.0).toFloat().coerceIn(0f, 0.95f), o.optDouble("t", 0.0).toFloat().coerceIn(0f, 0.95f),
                o.optDouble("r", 1.0).toFloat().coerceIn(0.05f, 1f), o.optDouble("b", 1.0).toFloat().coerceIn(0.05f, 1f),
            )
        } catch (_: Exception) {
            CropSpec()
        }
    }
}

class PixelImage(val px: IntArray, val w: Int, val h: Int)

object CropOps {

    /** Ukuran kanvas setelah putar 90° (tanpa crop). */
    fun canvasSize(w: Int, h: Int, spec: CropSpec): Pair<Int, Int> = if (spec.rot90 and 1 == 1) h to w else w to h

    /** Ukuran akhir setelah transformasi dan crop. */
    fun outputSize(w: Int, h: Int, spec: CropSpec): Pair<Int, Int> {
        val (cw, ch) = canvasSize(w, h, spec)
        val x0 = (spec.l * cw).toInt().coerceIn(0, cw - 1)
        val y0 = (spec.t * ch).toInt().coerceIn(0, ch - 1)
        val x1 = (spec.r * cw).toInt().coerceIn(x0 + 1, cw)
        val y1 = (spec.b * ch).toInt().coerceIn(y0 + 1, ch)
        return (x1 - x0) to (y1 - y0)
    }

    /** Faktor perbesar agar gambar yang diluruskan menutupi seluruh kanvas. */
    fun straightenScale(cw: Int, ch: Int, deg: Float): Float {
        val a = abs(deg) * Math.PI.toFloat() / 180f
        val ratio = max(cw.toFloat() / ch, ch.toFloat() / cw)
        return (cos(a) + sin(a) * ratio).coerceAtLeast(1f)
    }

    /** Hanya transformasi (putar/flip/luruskan), tanpa potong. Dipakai untuk pratinjau saat mengedit crop. */
    fun transform(src: IntArray, w: Int, h: Int, spec: CropSpec): PixelImage {
        if (!spec.hasTransform) return PixelImage(src, w, h)
        val (cw, ch) = canvasSize(w, h, spec)
        return render(src, w, h, spec, cw, ch, 0, 0, cw, ch)
    }

    /** Transformasi lalu potong. */
    fun apply(src: IntArray, w: Int, h: Int, spec: CropSpec): PixelImage {
        if (spec.isIdentity) return PixelImage(src, w, h)
        val (cw, ch) = canvasSize(w, h, spec)
        val x0 = (spec.l * cw).toInt().coerceIn(0, cw - 1)
        val y0 = (spec.t * ch).toInt().coerceIn(0, ch - 1)
        val x1 = (spec.r * cw).toInt().coerceIn(x0 + 1, cw)
        val y1 = (spec.b * ch).toInt().coerceIn(y0 + 1, ch)
        return render(src, w, h, spec, cw, ch, x0, y0, x1, y1)
    }

    private fun render(src: IntArray, w: Int, h: Int, spec: CropSpec, cw: Int, ch: Int, x0: Int, y0: Int, x1: Int, y1: Int): PixelImage {
        val ow = x1 - x0
        val oh = y1 - y0
        val out = IntArray(ow * oh)
        val k = spec.rot90 and 3
        val ang = spec.straighten * Math.PI.toFloat() / 180f
        val ca = cos(ang); val sa = sin(ang)
        val sc = if (abs(spec.straighten) > 0.01f) straightenScale(cw, ch, spec.straighten) else 1f
        val straight = abs(spec.straighten) > 0.01f
        val cx = cw / 2f; val cy = ch / 2f

        parallelRows(oh) { ya, yb ->
            for (oy in ya until yb) {
                for (ox in 0 until ow) {
                    var fx = (x0 + ox) + 0.5f
                    var fy = (y0 + oy) + 0.5f
                    if (straight) {
                        // balikkan: geser ke pusat, skala 1/sc, putar -ang
                        val dx = (fx - cx) / sc
                        val dy = (fy - cy) / sc
                        fx = cx + dx * ca + dy * sa
                        fy = cy - dx * sa + dy * ca
                    }
                    // balikkan flip (pada kanvas cw×ch)
                    if (spec.flipH) fx = cw - fx
                    if (spec.flipV) fy = ch - fy
                    // balikkan putar 90° searah jarum jam k kali: kanvas (cw×ch) -> sumber (w×h)
                    val sx: Float
                    val sy: Float
                    when (k) {
                        0 -> { sx = fx; sy = fy }
                        1 -> { sx = fy; sy = cw - fx }                           // 90° CW: (x,y)_src -> (h - y, x)
                        2 -> { sx = cw - fx; sy = ch - fy }
                        else -> { sx = ch - fy; sy = fx }                        // 270° CW
                    }
                    out[oy * ow + ox] = bilinear(src, w, h, sx - 0.5f, sy - 0.5f)
                }
            }
        }
        return PixelImage(out, ow, oh)
    }

    private fun bilinear(src: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
        val xf = x.coerceIn(0f, (w - 1).toFloat())
        val yf = y.coerceIn(0f, (h - 1).toFloat())
        val xi = min(floor(xf).toInt(), w - 1)
        val yi = min(floor(yf).toInt(), h - 1)
        val xn = min(xi + 1, w - 1)
        val yn = min(yi + 1, h - 1)
        val fx = xf - xi
        val fy = yf - yi
        if (fx < 0.001f && fy < 0.001f) return src[yi * w + xi]
        val c00 = src[yi * w + xi]; val c10 = src[yi * w + xn]
        val c01 = src[yn * w + xi]; val c11 = src[yn * w + xn]
        fun ch(shift: Int): Int {
            val a = (c00 shr shift) and 255; val b = (c10 shr shift) and 255
            val c = (c01 shr shift) and 255; val d = (c11 shr shift) and 255
            val top = a + (b - a) * fx
            val bot = c + (d - c) * fx
            return (top + (bot - top) * fy + 0.5f).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Kotak terbesar dengan rasio piksel [aspect] (lebar/tinggi) yang berpusat di (cx,cy), dalam pecahan bingkai cw×ch. */
    fun fitAspect(aspect: Float, cw: Int, ch: Int, cx: Float = 0.5f, cy: Float = 0.5f): FloatArray {
        val ka = aspect * ch / cw          // (r-l)/(b-t)
        var ww = 1f; var hh = 1f
        if (ka < 1f) ww = ka else hh = 1f / ka
        val l = (cx - ww / 2f).coerceIn(0f, 1f - ww)
        val t = (cy - hh / 2f).coerceIn(0f, 1f - hh)
        return floatArrayOf(l, t, l + ww, t + hh)
    }

    /**
     * Geser/ubah ukuran kotak crop. handle: 0=kiri-atas 1=kanan-atas 2=kiri-bawah 3=kanan-bawah,
     * 4=tepi kiri 5=atas 6=kanan 7=bawah (hanya rasio bebas), 8=pindah. [ka] = rasio pecahan (lebar/tinggi kotak) atau null.
     */
    fun dragRect(r: FloatArray, handle: Int, dx: Float, dy: Float, ka: Float?, minSize: Float = 0.08f): FloatArray {
        var l = r[0]; var t = r[1]; var rr = r[2]; var b = r[3]
        when (handle) {
            8 -> {
                val w = rr - l; val h = b - t
                l = (l + dx).coerceIn(0f, 1f - w); t = (t + dy).coerceIn(0f, 1f - h)
                rr = l + w; b = t + h
            }
            in 0..3 -> {
                val left = handle == 0 || handle == 2
                val top = handle == 0 || handle == 1
                val ox = if (left) rr else l
                val oy = if (top) b else t
                val mx = ((if (left) l else rr) + dx).coerceIn(0f, 1f)
                val my = ((if (top) t else b) + dy).coerceIn(0f, 1f)
                var w = abs(mx - ox)
                var h = abs(my - oy)
                if (ka != null) {
                    if (w / ka > h) h = w / ka else w = h * ka
                    val maxW = if (left) ox else 1f - ox
                    val maxH = if (top) oy else 1f - oy
                    if (w > maxW) { w = maxW; h = w / ka }
                    if (h > maxH) { h = maxH; w = h * ka }
                    if (w < minSize) { w = minSize; h = w / ka }
                } else {
                    w = max(w, minSize); h = max(h, minSize)
                }
                if (left) { l = ox - w; rr = ox } else { l = ox; rr = ox + w }
                if (top) { t = oy - h; b = oy } else { t = oy; b = oy + h }
            }
            4 -> l = (l + dx).coerceIn(0f, rr - minSize)
            6 -> rr = (rr + dx).coerceIn(l + minSize, 1f)
            5 -> t = (t + dy).coerceIn(0f, b - minSize)
            7 -> b = (b + dy).coerceIn(t + minSize, 1f)
        }
        return floatArrayOf(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), rr.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }
}
