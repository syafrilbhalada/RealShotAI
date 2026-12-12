package com.realshot.ai.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class BlendMode(val label: String) {
    Normal("Normal"),
    Multiply("Multiply"),
    Screen("Screen"),
    Overlay("Overlay"),
    SoftLight("Soft Light"),
    HardLight("Hard Light"),
    Lighten("Lighten"),
    Darken("Darken"),
    Difference("Difference"),
}

data class ExposureSettings(
    val blend: BlendMode = BlendMode.Screen,
    val opacity: Float = 0.8f,          // 0..1
    val brightness: Float = 0f,         // -1..1 (hanya layer atas)
    val contrast: Float = 0f,           // -1..1
    val colorBlend: Float = 0f,         // -1 = monokrom, +1 = warna dari gambar dasar
    val invertOverlay: Boolean = false,
)

object DoubleExposureEngine {

    /**
     * @param base gambar dasar ARGB (w*h)
     * @param overlay layer atas yang sudah ditransformasi ke kanvas w*h; alpha = cakupan layer
     * @param mask mask gabungan 0..1 (brush + gradient + feather), atau null = 1 di seluruh area
     */
    fun compose(base: IntArray, overlay: IntArray, mask: FloatArray?, w: Int, h: Int, s: ExposureSettings): IntArray {
        val out = IntArray(w * h)
        val cMul = 1f + s.contrast
        parallelRows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val bp = base[i]
                val op = overlay[i]
                val br = ((bp shr 16) and 255) / 255f
                val bg = ((bp shr 8) and 255) / 255f
                val bb = (bp and 255) / 255f
                val oa = (op ushr 24) / 255f
                val cover = oa * s.opacity * (if (mask != null) mask[i] else 1f)
                if (cover <= 0.0005f) {
                    out[i] = bp
                    continue
                }
                var sr = ((op shr 16) and 255) / 255f
                var sg = ((op shr 8) and 255) / 255f
                var sb = (op and 255) / 255f
                if (oa > 0f && oa < 1f) { // un-premultiply bila perlu (layer di-render non-premultiplied, jaga-jaga)
                    sr = min(1f, sr); sg = min(1f, sg); sb = min(1f, sb)
                }
                if (s.invertOverlay) { sr = 1f - sr; sg = 1f - sg; sb = 1f - sb }
                if (s.brightness != 0f) { sr += s.brightness * 0.5f; sg += s.brightness * 0.5f; sb += s.brightness * 0.5f }
                if (s.contrast != 0f) {
                    sr = (sr - 0.5f) * cMul + 0.5f; sg = (sg - 0.5f) * cMul + 0.5f; sb = (sb - 0.5f) * cMul + 0.5f
                }
                sr = clamp01(sr); sg = clamp01(sg); sb = clamp01(sb)
                if (s.colorBlend != 0f) {
                    val ls = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
                    if (s.colorBlend < 0f) {
                        val k = -s.colorBlend
                        sr = lerp(sr, ls, k); sg = lerp(sg, ls, k); sb = lerp(sb, ls, k)
                    } else {
                        val lb = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                        val d = ls - lb
                        val tr = clamp01(br + d); val tg = clamp01(bg + d); val tb = clamp01(bb + d)
                        sr = lerp(sr, tr, s.colorBlend); sg = lerp(sg, tg, s.colorBlend); sb = lerp(sb, tb, s.colorBlend)
                    }
                }
                val rr = blend(s.blend, br, sr)
                val gg = blend(s.blend, bg, sg)
                val ob = blend(s.blend, bb, sb)
                val fr = lerp(br, rr, cover)
                val fg = lerp(bg, gg, cover)
                val fb = lerp(bb, ob, cover)
                out[i] = (0xFF shl 24) or
                    ((clamp01(fr) * 255f + 0.5f).toInt() shl 16) or
                    ((clamp01(fg) * 255f + 0.5f).toInt() shl 8) or
                    (clamp01(fb) * 255f + 0.5f).toInt()
            }
        }
        return out
    }

    fun blend(mode: BlendMode, b: Float, s: Float): Float = when (mode) {
        BlendMode.Normal -> s
        BlendMode.Multiply -> b * s
        BlendMode.Screen -> 1f - (1f - b) * (1f - s)
        BlendMode.Overlay -> if (b < 0.5f) 2f * b * s else 1f - 2f * (1f - b) * (1f - s)
        BlendMode.HardLight -> if (s < 0.5f) 2f * b * s else 1f - 2f * (1f - b) * (1f - s)
        BlendMode.SoftLight -> {
            if (s <= 0.5f) b - (1f - 2f * s) * b * (1f - b)
            else {
                val d = if (b <= 0.25f) ((16f * b - 12f) * b + 4f) * b else sqrt(b)
                b + (2f * s - 1f) * (d - b)
            }
        }
        BlendMode.Lighten -> max(b, s)
        BlendMode.Darken -> min(b, s)
        BlendMode.Difference -> abs(b - s)
    }

    /** Mask gradien linear. angleDeg: arah gradien (0 = kiri→kanan, 90 = atas→bawah). */
    fun gradientMask(w: Int, h: Int, angleDeg: Float, start: Float, end: Float, invert: Boolean): FloatArray {
        val a = Math.toRadians(angleDeg.toDouble())
        val dx = cos(a).toFloat()
        val dy = sin(a).toFloat()
        val out = FloatArray(w * h)
        val e0 = min(start, end - 0.01f)
        for (y in 0 until h) {
            val ny = y / (h - 1f).coerceAtLeast(1f) - 0.5f
            for (x in 0 until w) {
                val nx = x / (w - 1f).coerceAtLeast(1f) - 0.5f
                val t = (nx * dx + ny * dy) / (abs(dx) + abs(dy)) + 0.5f
                val v = smoothstep(e0, end, t)
                out[y * w + x] = if (invert) 1f - v else v
            }
        }
        return out
    }
}

data class GradientSpec(val angleDeg: Float, val start: Float, val end: Float, val invert: Boolean)

/** Kuas mask: nilai 1 = layer atas terlihat penuh, 0 = tersembunyi. */
object BrushMask {
    fun stamp(mask: FloatArray, w: Int, h: Int, cx: Float, cy: Float, radius: Float, hardness: Float, erase: Boolean) {
        if (radius < 0.5f) return
        val x0 = max(0, kotlin.math.floor(cx - radius).toInt())
        val x1 = min(w - 1, kotlin.math.ceil(cx + radius).toInt())
        val y0 = max(0, kotlin.math.floor(cy - radius).toInt())
        val y1 = min(h - 1, kotlin.math.ceil(cy + radius).toInt())
        val hard = hardness.coerceIn(0f, 0.98f)
        for (y in y0..y1) {
            val dy = y + 0.5f - cy
            for (x in x0..x1) {
                val dx = x + 0.5f - cx
                val d = sqrt(dx * dx + dy * dy) / radius
                if (d >= 1f) continue
                val a = if (d <= hard) 1f else 1f - smoothstep(hard, 1f, d)
                val i = y * w + x
                mask[i] = if (erase) mask[i] * (1f - a) else mask[i] + (1f - mask[i]) * a
            }
        }
    }

    fun stroke(mask: FloatArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, hardness: Float, erase: Boolean) {
        val dx = x1 - x0
        val dy = y1 - y0
        val dist = sqrt(dx * dx + dy * dy)
        val spacing = max(1f, radius * 0.25f)
        val n = max(1, (dist / spacing).toInt())
        for (i in 0..n) {
            val t = i / n.toFloat()
            stamp(mask, w, h, x0 + dx * t, y0 + dy * t, radius, hardness, erase)
        }
    }

    /** Mask akhir = brush (di-feather) x gradien (opsional). */
    fun combine(brush: FloatArray, w: Int, h: Int, featherSigma: Float, grad: GradientSpec?): FloatArray {
        val base = if (featherSigma > 0.3f) gaussBlur(brush, w, h, featherSigma) else brush.copyOf()
        if (grad != null) {
            val g = DoubleExposureEngine.gradientMask(w, h, grad.angleDeg, grad.start, grad.end, grad.invert)
            for (i in base.indices) base[i] = clamp01(base[i]) * g[i]
        } else {
            for (i in base.indices) base[i] = clamp01(base[i])
        }
        return base
    }
}

class HistogramData(val r: IntArray, val g: IntArray, val b: IntArray, val lum: IntArray) {
    val maxCount: Int = maxOf(r.max(), g.max(), b.max(), lum.max(), 1)
}

object Histogram {
    fun compute(px: IntArray, count: Int = px.size): HistogramData {
        val r = IntArray(256)
        val g = IntArray(256)
        val b = IntArray(256)
        val l = IntArray(256)
        val step = max(1, count / 400_000)
        var i = 0
        while (i < count) {
            val p = px[i]
            val rr = (p shr 16) and 255
            val gg = (p shr 8) and 255
            val bb = p and 255
            r[rr]++; g[gg]++; b[bb]++
            l[((0.2126f * rr + 0.7152f * gg + 0.0722f * bb) + 0.5f).toInt().coerceIn(0, 255)]++
            i += step
        }
        return HistogramData(r, g, b, l)
    }
}
