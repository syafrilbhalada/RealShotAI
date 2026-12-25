package com.realshot.ai.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Hair Realism Engine: pemrosesan khusus rambut yang dibatasi mask rambut. Berjalan setelah pipeline utama.
 *
 * Prinsip (sesuai spesifikasi):
 *  - Tidak membuat rambut "transparan" lewat opacity; yang diubah adalah struktur lokal (detail helai, celah antar helai,
 *    kontras tonal, highlight), bukan alpha.
 *  - Hanya menguatkan detail yang SUDAH ADA pada gambar (dengan coring agar noise/artefak tidak ikut diperkuat);
 *    tidak menggambar helai baru secara acak.
 *  - Rambut halus (flyaway) dan tepi hanya diperkuat/dihaluskan pada pita di sekitar batas mask.
 */
object HairEngine {

    val KEYS = Params.group(Groups.HAIR).map { it.key }

    fun isActive(p: EditParams): Boolean = KEYS.any { p[it] != Params.def(it).default }

    private fun cored(d: Float): Float {
        val a = abs(d)
        return d * smoothstep(0.0012f, 0.009f, a)
    }

    /**
     * @param mask mask rambut 0..1 pada resolusi w*h (null = tidak ada rambut; hasil = salinan masukan)
     * @param skin mask kulit (opsional) untuk Hairline Realism
     */
    fun apply(src: IntArray, w: Int, h: Int, p: EditParams, mask: FloatArray?, skin: FloatArray?): IntArray {
        val out = src.copyOf(w * h)
        if (mask == null || !isActive(p)) return out
        val scale = max(w, h) / 1500f

        // bounding box baris yang berisi rambut (+ margin untuk pita tepi)
        var ymin = h
        var ymax = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) if (mask[row + x] > 0.02f) { if (y < ymin) ymin = y; if (y > ymax) ymax = y; break }
        }
        if (ymax < 0) return out
        val margin = ceil(10f * scale).toInt() + 4
        ymin = max(0, ymin - margin)
        ymax = min(h - 1, ymax + margin)

        val halo = ceil(24f * scale).toInt() + 8
        val bandRows = max(64, (3_000_000L / w).toInt())
        var y = ymin
        while (y <= ymax) {
            val y1 = min(ymax + 1, y + bandRows)
            val a = max(0, y - halo)
            val b = min(h, y1 + halo)
            val slice = src.copyOfRange(a * w, b * w)
            val ms = mask.copyOfRange(a * w, b * w)
            val ss = skin?.copyOfRange(a * w, b * w)
            val res = core(slice, w, b - a, p, ms, ss, scale)
            System.arraycopy(res, (y - a) * w, out, y * w, (y1 - y) * w)
            y = y1
        }
        return out
    }

    private fun core(px: IntArray, w: Int, h: Int, p: EditParams, mask0: FloatArray, skin: FloatArray?, scale: Float): IntArray {
        val n = w * h
        val featherPx = p["hairFeather"] / 100f * 4f * scale
        val m = if (featherPx > 0.3f) gaussBlur(mask0, w, h, featherPx) else mask0

        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n); val l = FloatArray(n)
        parallelRows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val c = px[i]
                val rr = ((c shr 16) and 255) / 255f
                val gg = ((c shr 8) and 255) / 255f
                val bb = (c and 255) / 255f
                r[i] = rr; g[i] = gg; b[i] = bb
                l[i] = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
            }
        }

        val dens = p["hairDensity"] / 100f
        val thick = p["hairThickness"] / 100f
        val fine = p["hairFineDetail"] / 100f
        val sep = p["hairSeparation"] / 100f
        val fly = p["hairFlyaway"] / 100f
        val vol = p["hairVolume"] / 100f
        val tex = p["hairTexture"] / 100f
        val soft = p["hairSoftness"] / 100f
        val sharp = p["hairSharpness"] / 100f
        val hi = p["hairHighlight"] / 100f
        val con = p["hairContrast"] / 100f
        val exp = p["hairExposure"] / 100f
        val blk = p["hairBlack"] / 100f
        val rec = p["hairToneRecovery"] / 100f
        val sat = p["hairSaturation"] / 100f
        val tmp = p["hairTemperature"] / 100f
        val edge = p["hairEdge"] / 100f
        val line = p["hairHairline"] / 100f

        val needLum = fine != 0f || sep != 0f || dens != 0f || thick != 0f || vol != 0f || tex != 0f ||
            soft != 0f || sharp != 0f || fly != 0f || line != 0f
        val s07 = max(0.6f, 0.7f * scale)
        val b07 = if (needLum) gaussBlur(l, w, h, s07) else l
        val b14 = if (needLum) gaussBlur(l, w, h, max(0.9f, 1.4f * scale)) else l
        val b3 = if (needLum && (tex != 0f || dens != 0f || thick != 0f || vol != 0f)) gaussBlur(l, w, h, 3f * scale) else l
        val b8 = if (vol != 0f) gaussBlur(l, w, h, 8f * scale) else l

        // pita tepi (flyaway / edge) dan pita hairline (tepi rambut yang berbatasan dengan kulit)
        val needEdge = fly > 0f || edge > 0f || line > 0f
        val mb = if (needEdge) gaussBlur(mask0, w, h, 3f * scale) else null
        val wEdge = FloatArray(if (needEdge) n else 0)
        if (mb != null) for (i in 0 until n) wEdge[i] = min(1f, 4f * mb[i] * (1f - mb[i]))
        val wLine: FloatArray? = if (line > 0f && skin != null && mb != null) {
            val sb = gaussBlur(skin, w, h, 3f * scale)
            FloatArray(n) { min(1f, 5f * mb[it] * sb[it]) }
        } else null
        val needBlurRgb = edge > 0f || wLine != null
        val sc = max(0.8f, 1.2f * scale)
        val rb = if (needBlurRgb) gaussBlur(r, w, h, sc) else r
        val gb = if (needBlurRgb) gaussBlur(g, w, h, sc) else g
        val bb2 = if (needBlurRgb) gaussBlur(b, w, h, sc) else b

        val out = IntArray(n)
        parallelRows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val mm = m[i]
                val we = if (needEdge) wEdge[i] else 0f
                val wl = wLine?.get(i) ?: 0f
                if (mm < 0.003f && we < 0.003f) { out[i] = px[i]; continue }

                val L = l[i]
                val fineBand = cored(L - b14[i])
                val s07band = cored(L - b07[i])
                val midBand = cored(b14[i] - b3[i])
                var dm = 0f   // diterapkan terbobot mask
                // detail halus (hanya memperkuat yang ada; ber-coring)
                dm += fine * 1.1f * fineBand
                dm += tex * 0.9f * midBand
                dm += sharp * 0.9f * (-0.08f).coerceAtLeast(min(0.08f, s07band))
                // pemisahan helai: perdalam celah halus antar helai
                dm += sep * 1.4f * min(0f, fineBand)
                // kepadatan visual: isi (+) atau buka (-) celah skala sedang
                dm += -dens * 0.9f * min(0f, b07[i] - b3[i])
                // ketebalan helai: pindahkan energi antar pita halus <-> sedang
                // sisi negatif (helai lebih tipis) diperkuat 1.6x: helai tampak ramping dan gumpalan sedang mengecil
                val tk = if (thick < 0f) thick * 1.6f else thick
                dm += -0.6f * tk * fineBand + 0.5f * tk * midBand
                // volume: kontras lokal skala besar
                dm += vol * 0.6f * (b3[i] - b8[i])
                // kelembutan: tarik ke versi sedikit blur
                dm += soft * 0.7f * (b14[i] - L)
                // highlight: kompres (-) atau angkat (+) area terang
                dm += hi * 0.45f * smoothstep(0.55f, 0.95f, L) * (L - 0.45f)
                // kontras S-curve, eksposur, black level
                dm += con * 0.6f * (L * L * (3f - 2f * L) - L)
                dm += exp * 0.35f * L
                dm += blk * 0.08f * (1f - smoothstep(0f, 0.3f, L))

                var de = 0f   // diterapkan terbobot pita tepi
                de += fly * 1.4f * s07band

                var rr = r[i]; var gg = g[i]; var bb = b[i]
                val add = dm * mm + de * we
                rr += add; gg += add; bb += add

                // warna: hanya di dalam mask
                if (mm > 0.003f && (sat != 0f || tmp != 0f || rec > 0f)) {
                    val lum = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
                    var k = 1f + sat * 0.6f
                    if (rec > 0f) k += rec * 1.0f * (1f - smoothstep(0.05f, 0.35f, lum))
                    val tr = rr * (1f + tmp * 0.10f)
                    val tb = bb * (1f - tmp * 0.10f)
                    val cr = lum + (tr - lum) * k
                    val cg = lum + (gg - lum) * k
                    val cb = lum + (tb - lum) * k
                    rr += (cr - rr) * mm; gg += (cg - gg) * mm; bb += (cb - bb) * mm
                }

                // penghalusan tepi & hairline (campur dengan versi blur; tanpa mengubah bentuk)
                var wb = 0f
                if (edge > 0f) wb += edge * 0.7f * we
                if (wl > 0f) wb += line * 0.8f * wl
                if (wb > 0f) {
                    val t = min(0.85f, wb)
                    rr += (rb[i] - rr) * t; gg += (gb[i] - gg) * t; bb += (bb2[i] - bb) * t
                }
                // detail rambut bayi di hairline: detail halus yang sudah ada diperkuat sedikit
                if (wl > 0f) {
                    val d = line * 0.9f * wl * s07band
                    rr += d; gg += d; bb += d
                }

                out[i] = (0xFF shl 24) or
                    ((rr.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or
                    ((gg.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or
                    (bb.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            }
        }
        return out
    }
}
