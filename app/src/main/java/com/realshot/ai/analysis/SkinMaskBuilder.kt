package com.realshot.ai.analysis

import com.realshot.ai.engine.clamp01
import com.realshot.ai.engine.gaussBlur
import com.realshot.ai.engine.smoothstep
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Segmentasi kulit tanpa model segmentasi khusus:
 *  1. Geometri wajah (oval + kontur mata/bibir/alis dari ML Kit) -> area wajah.
 *  2. Chroma kulit referensi diukur DARI wajah itu sendiri (median Cb/Cr) -> adaptif per orang & pencahayaan.
 *  3. Klasifikasi chroma lembut diperluas ke leher/badan di sekitar wajah.
 *  4. Mata, bibir, alis, rambut (gelap) dikeluarkan.
 */
object SkinMaskBuilder {

    fun build(px: IntArray, w: Int, h: Int, faces: List<FaceRegion>): SkinResult {
        val n = w * h
        val cb = FloatArray(n)
        val cr = FloatArray(n)
        val yy = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            val r = ((p shr 16) and 255).toFloat()
            val g = ((p shr 8) and 255).toFloat()
            val b = (p and 255).toFloat()
            yy[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            cb[i] = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
            cr[i] = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
        }

        val mask = FloatArray(n)
        var faceWidthFrac = 0f
        val method: String

        if (faces.isNotEmpty()) {
            val region = FloatArray(n)
            val excl = FloatArray(n)
            val neck = FloatArray(n)
            for (f in faces) {
                if (f.oval != null && f.oval.size >= 6) fillPolygon(region, w, h, f.oval)
                else fillEllipse(region, w, h, (f.left + f.right) / 2f, (f.top + f.bottom) / 2f, f.width * 0.5f, f.height * 0.55f)
                for (e in f.exclusions) fillPolygon(excl, w, h, e, grow = max(1.5f, f.width * 0.012f))
                // area leher / bahu / telinga: ellipse diperluas ke bawah & samping
                fillEllipse(neck, w, h, (f.left + f.right) / 2f, f.top + f.height * 0.85f, f.width * 0.85f, f.height * 1.0f)
                faceWidthFrac = max(faceWidthFrac, f.width / w)
            }
            // referensi chroma dari inti wajah
            val sCb = ArrayList<Float>()
            val sCr = ArrayList<Float>()
            for (i in 0 until n) {
                if (region[i] > 0.99f && excl[i] < 0.01f && yy[i] in 0.12f..0.95f) {
                    sCb.add(cb[i]); sCr.add(cr[i])
                }
            }
            val refCb: Float
            val refCr: Float
            val sdCb: Float
            val sdCr: Float
            if (sCb.size >= 60) {
                refCb = median(sCb); refCr = median(sCr)
                sdCb = max(4f, 1.4826f * mad(sCb, refCb) * 2.2f)
                sdCr = max(4f, 1.4826f * mad(sCr, refCr) * 2.2f)
            } else {
                refCb = 100f; refCr = 150f; sdCb = 14f; sdCr = 14f
            }
            for (i in 0 until n) {
                val dcb = (cb[i] - refCb) / sdCb
                val dcr = (cr[i] - refCr) / sdCr
                val d = sqrt(dcb * dcb + dcr * dcr)
                val lumGate = smoothstep(0.07f, 0.18f, yy[i])
                var chroma = 1f - smoothstep(1.0f, 2.4f, d)
                // highlight spekular pada kulit: kroma rendah tetapi sangat terang & berada di wajah
                if (yy[i] > 0.72f && region[i] > 0.5f) chroma = max(chroma, 0.85f * smoothstep(0.72f, 0.86f, yy[i]))
                val face = region[i] * (1f - excl[i]) * lumGate * max(chroma, 0.25f * region[i])
                val neckV = neck[i] * (1f - region[i]) * lumGate * (1f - smoothstep(0.8f, 1.8f, d)) * 0.9f
                val body = lumGate * (1f - smoothstep(0.6f, 1.3f, d)) * 0.55f
                mask[i] = max(face, max(neckV, body))
            }
            method = "wajah + kontur ML Kit + chroma adaptif"
        } else {
            for (i in 0 until n) {
                val c = max(0f, 1f - smoothstep(0f, 1f, max(abs(cb[i] - 102f) / 25f, abs(cr[i] - 153f) / 20f) - 0.4f))
                val inBox = if (cb[i] in 77f..127f && cr[i] in 133f..173f) 1f else 0f
                mask[i] = c * inBox * smoothstep(0.12f, 0.25f, yy[i]) * (1f - smoothstep(0.97f, 1f, yy[i]))
            }
            method = "klasifikasi chroma (tanpa wajah)"
        }

        var cov = 0f
        for (i in 0 until n) cov += if (mask[i] > 0.5f) 1f else 0f
        cov /= n

        if (faces.isEmpty() && cov < 0.015f) {
            return SkinResult(FloatArray(n), 0f, 0f, 0, "tidak ada kulit terdeteksi")
        }
        val feather = gaussBlur(mask, w, h, max(1.2f, max(w, h) / 400f))
        for (i in 0 until n) feather[i] = clamp01(feather[i])
        return SkinResult(feather, cov, faceWidthFrac, faces.size, method)
    }

    private fun median(l: List<Float>): Float {
        val s = l.sorted()
        return s[s.size / 2]
    }

    private fun mad(l: List<Float>, med: Float): Float = median(l.map { abs(it - med) })

    fun fillEllipse(dst: FloatArray, w: Int, h: Int, cx: Float, cy: Float, rx: Float, ry: Float) {
        if (rx <= 0f || ry <= 0f) return
        val y0 = max(0, floor(cy - ry).toInt())
        val y1 = min(h - 1, ceil(cy + ry).toInt())
        val x0 = max(0, floor(cx - rx).toInt())
        val x1 = min(w - 1, ceil(cx + rx).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val dx = (x + 0.5f - cx) / rx
            val dy = (y + 0.5f - cy) / ry
            val d = dx * dx + dy * dy
            if (d <= 1f) dst[y * w + x] = max(dst[y * w + x], 1f)
        }
    }

    /** Isi polygon (even-odd, scanline). [grow] melebarkan polygon dari pusat massa (piksel). */
    fun fillPolygon(dst: FloatArray, w: Int, h: Int, poly: FloatArray, grow: Float = 0f) {
        val cnt = poly.size / 2
        if (cnt < 3) return
        var cx = 0f
        var cy = 0f
        for (i in 0 until cnt) { cx += poly[i * 2]; cy += poly[i * 2 + 1] }
        cx /= cnt; cy /= cnt
        val xs = FloatArray(cnt)
        val ys = FloatArray(cnt)
        for (i in 0 until cnt) {
            var px = poly[i * 2]
            var py = poly[i * 2 + 1]
            if (grow != 0f) {
                val dx = px - cx
                val dy = py - cy
                val len = sqrt(dx * dx + dy * dy)
                if (len > 1e-3f) { px += dx / len * grow; py += dy / len * grow }
            }
            xs[i] = px; ys[i] = py
        }
        var minY = ys[0]
        var maxY = ys[0]
        for (v in ys) { if (v < minY) minY = v; if (v > maxY) maxY = v }
        val yStart = max(0, floor(minY).toInt())
        val yEnd = min(h - 1, ceil(maxY).toInt())
        val inter = FloatArray(cnt)
        for (y in yStart..yEnd) {
            val sy = y + 0.5f
            var k = 0
            for (i in 0 until cnt) {
                val j = (i + 1) % cnt
                val ya = ys[i]
                val yb = ys[j]
                if ((ya <= sy && yb > sy) || (yb <= sy && ya > sy)) {
                    inter[k++] = xs[i] + (sy - ya) / (yb - ya) * (xs[j] - xs[i])
                }
            }
            java.util.Arrays.sort(inter, 0, k)
            var t = 0
            while (t + 1 < k) {
                val xa = max(0, ceil(inter[t] - 0.5f).toInt())
                val xb = min(w - 1, floor(inter[t + 1] - 0.5f).toInt())
                for (x in xa..xb) dst[y * w + x] = 1f
                t += 2
            }
        }
    }
}
