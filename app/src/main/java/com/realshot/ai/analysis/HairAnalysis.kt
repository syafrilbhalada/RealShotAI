package com.realshot.ai.analysis

import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.Params
import com.realshot.ai.engine.gaussBlur
import com.realshot.ai.engine.smoothstep
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Hasil deteksi area rambut. Metode: heuristik warna + geometri wajah (tanpa model segmentasi rambut). */
class HairMaskResult(
    val mask: FloatArray,
    val coverage: Float,
    /** 0..1. Rendah = mask perkiraan kurang pasti (mis. latar mirip warna rambut) -> sarankan rapikan manual. */
    val confidence: Float,
    val note: String,
)

/** Metrik tekstur/pencahayaan rambut pada sebuah gambar (sumber atau hasil). */
class HairReport(
    val coverage: Float,
    val confidence: Float,
    val meanL: Float,
    val strandEnergy: Float,   // energi detail halus relatif
    val clumpiness: Float,     // 0 = helai terpisah, 1 = menggumpal
    val shine: Float,          // proporsi piksel mengkilap
    val blackCrush: Float,     // proporsi piksel hitam tanpa detail
    val saturation: Float,
    val edgeHardness: Float,   // kekerasan batas rambut/latar
    val hairlineHardness: Float,
    val strandAngleDeg: Float, // arah dominan helai (0 = horizontal, 90 = vertikal)
    val strandCoherence: Float,
    val lightLR: Float,        // + = sisi kiri rambut lebih terang
)

object HairMaskBuilder {

    private fun luma(p: Int) = (0.2126f * ((p shr 16) and 255) + 0.7152f * ((p shr 8) and 255) + 0.0722f * (p and 255)) / 255f

    /** Isi poligon (atau elips cadangan) wajah ke bidang boolean. */
    internal fun faceZone(f: FaceRegion, w: Int, h: Int): BooleanArray {
        val z = BooleanArray(w * h)
        val oval = f.oval
        if (oval != null && oval.size >= 6) {
            val n = oval.size / 2
            val y0 = max(0, f.top.toInt() - 2)
            val y1 = min(h - 1, f.bottom.toInt() + 2)
            val xs = ArrayList<Float>()
            for (y in y0..y1) {
                xs.clear()
                val yy = y + 0.5f
                for (k in 0 until n) {
                    val ax = oval[2 * k]; val ay = oval[2 * k + 1]
                    val bx = oval[2 * ((k + 1) % n)]; val by = oval[2 * ((k + 1) % n) + 1]
                    if ((ay <= yy && by > yy) || (by <= yy && ay > yy)) xs += ax + (yy - ay) / (by - ay) * (bx - ax)
                }
                xs.sort()
                var i = 0
                while (i + 1 < xs.size) {
                    val xa = max(0, xs[i].toInt()); val xb = min(w - 1, xs[i + 1].toInt())
                    for (x in xa..xb) z[y * w + x] = true
                    i += 2
                }
            }
        } else {
            val cx = (f.left + f.right) / 2f; val cy = (f.top + f.bottom) / 2f
            val rx = f.width / 2f * 0.95f; val ry = f.height / 2f * 0.95f
            for (y in max(0, (cy - ry).toInt())..min(h - 1, (cy + ry).toInt()))
                for (x in max(0, (cx - rx).toInt())..min(w - 1, (cx + rx).toInt())) {
                    val dx = (x - cx) / rx; val dy = (y - cy) / ry
                    if (dx * dx + dy * dy <= 1f) z[y * w + x] = true
                }
        }
        return z
    }

    fun build(px: IntArray, w: Int, h: Int, faces: List<FaceRegion>, skin: FloatArray?): HairMaskResult? {
        if (faces.isEmpty()) return null
        val n = w * h
        val scale = max(w, h) / 1500f
        val total = FloatArray(n)
        var conf = 1f
        var anyOk = false
        val notes = ArrayList<String>()

        for (f in faces) {
            val fw = f.width; val fh = f.height
            if (fw < 12f || fh < 12f) continue
            val zone = faceZone(f, w, h)
            val rx0 = max(0, (f.left - 0.55f * fw).toInt()); val rx1 = min(w - 1, (f.right + 0.55f * fw).toInt())
            val ry0 = max(0, (f.top - 0.85f * fh).toInt()); val ry1 = min(h - 1, (f.bottom + 0.45f * fh).toInt())

            fun isSkin(i: Int) = skin != null && skin[i] >= 0.25f
            // sampel warna acuan: pita di atas dahi, lalu cadangan: pita di samping wajah
            fun sample(xa: Int, xb: Int, ya: Int, yb: Int): FloatArray? {
                val rs = ArrayList<Float>(); val gs = ArrayList<Float>(); val bs = ArrayList<Float>()
                var tot = 0
                for (y in max(0, ya)..min(h - 1, yb)) for (x in max(0, xa)..min(w - 1, xb)) {
                    tot++
                    val i = y * w + x
                    if (zone[i] || isSkin(i)) continue
                    val c = px[i]
                    rs += ((c shr 16) and 255) / 255f; gs += ((c shr 8) and 255) / 255f; bs += (c and 255) / 255f
                }
                if (tot == 0 || rs.size < 0.35f * tot || rs.size < 20) return null
                rs.sort(); gs.sort(); bs.sort()
                val m = rs.size / 2
                return floatArrayOf(rs[m], gs[m], bs[m])
            }
            val topBand = intArrayOf((f.left + 0.25f * fw).toInt(), (f.right - 0.25f * fw).toInt(), (f.top - 0.28f * fh).toInt(), (f.top + 0.02f * fh).toInt())
            var ref = sample(topBand[0], topBand[1], topBand[2], topBand[3])
            var seedBox = topBand
            if (ref == null) {
                val leftBand = intArrayOf((f.left - 0.30f * fw).toInt(), (f.left - 0.02f * fw).toInt(), (f.top + 0.05f * fh).toInt(), (f.top + 0.55f * fh).toInt())
                val rightBand = intArrayOf((f.right + 0.02f * fw).toInt(), (f.right + 0.30f * fw).toInt(), leftBand[2], leftBand[3])
                ref = sample(leftBand[0], leftBand[1], leftBand[2], leftBand[3])
                seedBox = leftBand
                if (ref == null) { ref = sample(rightBand[0], rightBand[1], rightBand[2], rightBand[3]); seedBox = rightBand }
            }
            if (ref == null) { notes += "Acuan warna rambut tidak ditemukan (kepala terpotong/botak/tertutup)."; continue }

            // sebaran warna di sekitar acuan -> ambang adaptif
            var spreadSum = 0f; var spreadN = 0
            for (y in max(0, seedBox[2])..min(h - 1, seedBox[3])) for (x in max(0, seedBox[0])..min(w - 1, seedBox[1])) {
                val i = y * w + x
                if (zone[i] || isSkin(i)) continue
                val c = px[i]
                val dr = ((c shr 16) and 255) / 255f - ref[0]; val dg = ((c shr 8) and 255) / 255f - ref[1]; val db = (c and 255) / 255f - ref[2]
                spreadSum += sqrt(dr * dr + dg * dg + db * db); spreadN++
            }
            val spread = if (spreadN > 0) spreadSum / spreadN else 0.1f

            fun grow(thr: Float): Pair<BooleanArray, Int> {
                val cand = FloatArray(n)
                for (y in ry0..ry1) for (x in rx0..rx1) {
                    val i = y * w + x
                    if (zone[i] || isSkin(i)) continue
                    val c = px[i]
                    val dr = ((c shr 16) and 255) / 255f - ref[0]; val dg = ((c shr 8) and 255) / 255f - ref[1]; val db = (c and 255) / 255f - ref[2]
                    if (sqrt(dr * dr + dg * dg + db * db) < thr) cand[i] = 1f
                }
                val sg = max(1.5f, fw * 0.02f)
                val maj = gaussBlur(cand, w, h, sg)
                val ok = BooleanArray(n)
                for (y in ry0..ry1) for (x in rx0..rx1) {
                    val i = y * w + x
                    if (maj[i] > 0.5f && !zone[i] && !isSkin(i)) ok[i] = true
                }
                // komponen terhubung dari pita benih
                val keep = BooleanArray(n)
                val q = IntArray(n)
                var qh = 0; var qt = 0
                for (y in max(ry0, seedBox[2])..min(ry1, seedBox[3])) for (x in max(rx0, seedBox[0])..min(rx1, seedBox[1])) {
                    val i = y * w + x
                    if (ok[i] && !keep[i]) { keep[i] = true; q[qt++] = i }
                }
                var area = 0
                while (qh < qt) {
                    val i = q[qh++]; area++
                    val x = i % w; val y = i / w
                    if (x > rx0) { val j = i - 1; if (ok[j] && !keep[j]) { keep[j] = true; q[qt++] = j } }
                    if (x < rx1) { val j = i + 1; if (ok[j] && !keep[j]) { keep[j] = true; q[qt++] = j } }
                    if (y > ry0) { val j = i - w; if (ok[j] && !keep[j]) { keep[j] = true; q[qt++] = j } }
                    if (y < ry1) { val j = i + w; if (ok[j] && !keep[j]) { keep[j] = true; q[qt++] = j } }
                }
                return keep to area
            }

            var thr = (0.12f + 2.2f * spread).coerceIn(0.12f, 0.38f)
            var (keep, area) = grow(thr)
            val faceArea = fw * fh
            var fconf = 1f
            if (area > 5.5f * faceArea) {
                thr *= 0.6f
                val r2 = grow(thr); keep = r2.first; area = r2.second
                fconf = if (area > 5.5f * faceArea) 0.25f else 0.55f
                notes += "Warna latar mirip rambut; mask diperketat dan mungkin bocor ke latar."
            }
            if (area < 0.05f * faceArea) { notes += "Area rambut terlalu kecil untuk dianalisis."; continue }
            for (i in 0 until n) if (keep[i]) total[i] = 1f
            anyOk = true
            conf = min(conf, fconf)
        }
        if (!anyOk) return null
        val soft = gaussBlur(total, w, h, max(0.8f, 1.1f * scale))
        var cnt = 0
        for (v in soft) if (v > 0.5f) cnt++
        val cov = cnt.toFloat() / n
        val note = if (notes.isEmpty()) "Mask rambut diperkirakan dari warna dan posisi relatif terhadap wajah." else notes.joinToString(" ")
        return HairMaskResult(soft, cov, conf, note)
    }
}

object HairMetrics {

    fun measure(px: IntArray, w: Int, h: Int, mask: FloatArray, skin: FloatArray?, confidence: Float = 1f): HairReport? {
        val n = w * h
        val scale = max(w, h) / 1500f
        val l = FloatArray(n) { val p = px[it]; (0.2126f * ((p shr 16) and 255) + 0.7152f * ((p shr 8) and 255) + 0.0722f * (p and 255)) / 255f }
        val b = gaussBlur(l, w, h, max(0.7f, 0.8f * scale))
        var cnt = 0; var sumL = 0f; var hf = 0f; var shine = 0; var crush = 0; var satSum = 0f
        var jxx = 0f; var jyy = 0f; var jxy = 0f
        var lLeft = 0f; var nLeft = 0; var lRight = 0f; var nRight = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            if (mask[i] < 0.6f) continue
            cnt++
            val L = l[i]
            sumL += L
            hf += abs(L - b[i]) / (b[i] + 0.04f)
            val c = px[i]
            val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val bl = (c and 255) / 255f
            val mx = max(r, max(g, bl)); val mn = min(r, min(g, bl))
            val sat = if (mx > 0f) (mx - mn) / mx else 0f
            satSum += sat
            if (L > 0.75f && sat < 0.35f) shine++
            if (L < 0.06f) crush++
            val gx = l[i + 1] - l[i - 1]; val gy = l[i + w] - l[i - w]
            jxx += gx * gx; jyy += gy * gy; jxy += gx * gy
            if (x < w / 2) { lLeft += L; nLeft++ } else { lRight += L; nRight++ }
        }
        if (cnt < 200) return null
        val energy = hf / cnt
        val clump = (1f - energy / 0.06f).coerceIn(0f, 1f)
        // batas rambut/latar dan hairline: gradien rata-rata di pita tepi
        var eg = 0f; var en = 0; var hg = 0f; var hn = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val m = mask[i]
            if (m > 0.25f && m < 0.75f) {
                val g = sqrt((l[i + 1] - l[i - 1]).let { it * it } + (l[i + w] - l[i - w]).let { it * it })
                eg += g; en++
                if (skin != null && skin[i] > 0.1f) { hg += g; hn++ }
            }
        }
        val denom = jxx + jyy
        val coh = if (denom > 1e-9f) sqrt((jxx - jyy) * (jxx - jyy) + 4f * jxy * jxy) / denom else 0f
        // orientasi gradien dominan; helai tegak lurus gradien
        val gradAngle = 0.5f * atan2(2f * jxy, jxx - jyy)
        var strand = Math.toDegrees(gradAngle.toDouble()).toFloat() + 90f
        while (strand > 90f) strand -= 180f
        while (strand < -90f) strand += 180f
        val mL = if (nLeft > 0) lLeft / nLeft else 0f
        val mR = if (nRight > 0) lRight / nRight else 0f
        return HairReport(
            coverage = cnt.toFloat() / n, confidence = confidence, meanL = sumL / cnt,
            strandEnergy = energy, clumpiness = clump,
            shine = shine.toFloat() / cnt, blackCrush = crush.toFloat() / cnt, saturation = satSum / cnt,
            edgeHardness = if (en > 20) eg / en else 0f, hairlineHardness = if (hn > 20) hg / hn else 0f,
            strandAngleDeg = strand, strandCoherence = coh, lightLR = (mL - mR) / (mL + mR + 1e-4f),
        )
    }

    fun directionLabel(r: HairReport): String {
        if (r.strandCoherence < 0.12f) return "tidak dominan (keriting/acak atau tekstur rendah)"
        val a = abs(r.strandAngleDeg)
        return when {
            a > 65f -> "cenderung vertikal"
            a < 25f -> "cenderung horizontal"
            else -> "miring (${r.strandAngleDeg.toInt()}°)"
        }
    }
}

/** Pemeriksaan kualitas rambut pada gambar (mis. hasil render). Hanya hal yang dapat diukur yang dinilai. */
class HairCheckItem(val question: String, val level: DiagLevel, val finding: String, val fix: Map<String, Float>)

object HairQuality {
    fun check(out: HairReport, imageLightLR: Float?): List<HairCheckItem> {
        val l = ArrayList<HairCheckItem>()
        l += if (out.clumpiness > 0.6f) HairCheckItem("Apakah rambut masih menggumpal?", DiagLevel.FIX, "Ya: energi helai rendah (${pct(out.strandEnergy / 0.06f)} dari acuan).", mapOf("hairSeparation" to 20f, "hairFineDetail" to 15f))
        else HairCheckItem("Apakah rambut masih menggumpal?", DiagLevel.GOOD, "Tidak: helai cukup terpisah.", emptyMap())
        l += if (out.strandEnergy > 0.11f) HairCheckItem("Apakah helai terlihat terlalu tebal/tajam?", DiagLevel.FIX, "Detail halus terlalu kuat; berisiko oversharpen/halo.", mapOf("hairSharpness" to -15f, "hairSoftness" to 12f))
        else HairCheckItem("Apakah helai terlihat terlalu tebal/tajam?", DiagLevel.GOOD, "Tidak.", emptyMap())
        l += if (out.strandEnergy < 0.012f && out.clumpiness >= 0.9f) HairCheckItem("Apakah rambut terlalu halus seperti plastik?", DiagLevel.FIX, "Ya: hampir tanpa tekstur halus.", mapOf("hairTexture" to 20f, "hairFineDetail" to 20f))
        else HairCheckItem("Apakah rambut terlalu halus seperti plastik?", DiagLevel.GOOD, "Tidak.", emptyMap())
        l += if (out.shine > 0.08f) HairCheckItem("Apakah ada pantulan terlalu mengkilap?", DiagLevel.FIX, "Ya: ${pct(out.shine)} piksel rambut sangat terang dan kurang berwarna.", mapOf("hairHighlight" to -20f))
        else HairCheckItem("Apakah ada pantulan terlalu mengkilap?", DiagLevel.GOOD, "Tidak.", emptyMap())
        l += if (out.blackCrush > 0.45f) HairCheckItem("Apakah area gelap kehilangan detail?", DiagLevel.FIX, "Ya: ${pct(out.blackCrush)} piksel hampir hitam.", mapOf("hairBlack" to 18f, "hairToneRecovery" to 25f))
        else HairCheckItem("Apakah area gelap kehilangan detail?", DiagLevel.GOOD, "Tidak.", emptyMap())
        l += if (out.hairlineHardness > 0.09f) HairCheckItem("Apakah hairline terlihat artifisial?", DiagLevel.NOTE, "Batas rambut-kulit sangat tajam.", mapOf("hairHairline" to 25f))
        else HairCheckItem("Apakah hairline terlihat artifisial?", DiagLevel.GOOD, "Transisi cukup halus.", emptyMap())
        l += if (out.edgeHardness > 0.10f) HairCheckItem("Apakah rambut menyatu dengan latar?", DiagLevel.NOTE, "Tepi rambut/latar keras (seperti guntingan).", mapOf("hairEdge" to 25f))
        else HairCheckItem("Apakah rambut menyatu dengan latar?", DiagLevel.GOOD, "Tepi cukup halus.", emptyMap())
        if (imageLightLR != null && abs(imageLightLR) > 0.10f && abs(out.lightLR) > 0.10f && (imageLightLR > 0) != (out.lightLR > 0)) {
            l += HairCheckItem("Apakah pencahayaan rambut konsisten dengan gambar?", DiagLevel.NOTE, "Sisi terang rambut berlawanan dengan sisi terang gambar.", emptyMap())
        } else l += HairCheckItem("Apakah pencahayaan rambut konsisten dengan gambar?", DiagLevel.GOOD, "Tidak ada ketidaksesuaian arah yang terukur.", emptyMap())
        l += HairCheckItem("Apakah detail rambut berulang?", DiagLevel.NOTE, "Tidak dapat dinilai otomatis oleh aplikasi ini; periksa visual dengan zoom.", emptyMap())
        return l
    }

    private fun pct(v: Float) = "${(v.coerceIn(0f, 9.99f) * 100f).toInt()}%"
}

/** Gaya rambut siap pakai: hanya mengatur parameter rambut (parameter lain tidak disentuh). */
class HairStyle(val id: String, val name: String, val note: String, val values: Map<String, Float>)

object HairStyles {
    val all = listOf(
        HairStyle("off", "Tanpa gaya", "Kembalikan semua pengaturan rambut ke nol.", emptyMap()),
        HairStyle("fine", "Fine Hair", "Lebih halus dan tipis.", mapOf("hairDensity" to -35f, "hairThickness" to -50f, "hairFineDetail" to 45f, "hairSeparation" to 30f, "hairSoftness" to 12f)),
        HairStyle("thin", "Thin Hair", "Helai tampak lebih tipis dan ramping, volume sedikit berkurang.", mapOf("hairThickness" to -75f, "hairVolume" to -30f, "hairDensity" to -25f, "hairFineDetail" to 45f, "hairSeparation" to 35f, "hairSoftness" to 10f)),
        HairStyle("natural", "Natural Hair", "Ketebalan dan kepadatan natural.", mapOf("hairFineDetail" to 30f, "hairSeparation" to 25f, "hairTexture" to 20f)),
        HairStyle("thick", "Thick Hair", "Lebih tebal dan bervolume.", mapOf("hairDensity" to 45f, "hairThickness" to 45f, "hairVolume" to 40f, "hairSeparation" to 12f, "hairTexture" to 20f)),
        HairStyle("soft", "Soft Hair", "Tampilan lebih lembut.", mapOf("hairSoftness" to 55f, "hairHighlight" to -25f, "hairFineDetail" to 12f)),
        HairStyle("detailed", "Detailed Hair", "Detail helai lebih terlihat.", mapOf("hairFineDetail" to 70f, "hairTexture" to 50f, "hairSeparation" to 45f, "hairSharpness" to 25f)),
    )

    /** True bila semua parameter rambut sama dengan nilai gaya (parameter yang tidak disebut = nilai default). */
    fun matches(p: EditParams, s: HairStyle): Boolean {
        for (d in Params.group(Groups.HAIR)) {
            val want = s.values[d.key] ?: d.default
            if (kotlin.math.abs(p[d.key] - want) > 0.5f) return false
        }
        return true
    }

    fun apply(base: EditParams, s: HairStyle): EditParams {
        val reset = Params.group(Groups.HAIR).associate { it.key to it.default }
        return base.withAll(reset + s.values)
    }
}
