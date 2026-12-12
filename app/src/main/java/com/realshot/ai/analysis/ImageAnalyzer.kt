package com.realshot.ai.analysis

import com.realshot.ai.engine.clamp01
import com.realshot.ai.engine.gaussBlur
import com.realshot.ai.engine.smoothstep
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Analisis gambar berbasis algoritma nyata (statistik piksel + geometri wajah dari detektor).
 * Semua angka di laporan dihitung dari piksel; tidak ada nilai "pura-pura".
 * Jalankan pada buffer yang sama dengan resolusi preview agar metrik detail konsisten dengan processor.
 */
object ImageAnalyzer {

    class Result(val report: AnalysisReport, val skin: SkinResult)

    fun analyze(
        px: IntArray, w: Int, h: Int,
        faces: List<FaceRegion>,
        originalLongSide: Int,
    ): Result {
        val n = w * h
        val skin = SkinMaskBuilder.build(px, w, h, faces)
        val scale = max(w, h) / 1500f

        // ---- plane dasar
        val yl = FloatArray(n)
        val rr = FloatArray(n)
        val gg = FloatArray(n)
        val bb = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            val r = ((p shr 16) and 255) / 255f
            val g = ((p shr 8) and 255) / 255f
            val b = (p and 255) / 255f
            rr[i] = r; gg[i] = g; bb[i] = b
            yl[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
        }

        // ---- histogram luminance & clipping
        val hist = IntArray(256)
        var sumL = 0.0
        var clipHi = 0
        var clipLo = 0
        var shadowCnt = 0
        var highCnt = 0
        for (i in 0 until n) {
            val v = yl[i]
            hist[(v * 255f + 0.5f).toInt().coerceIn(0, 255)]++
            sumL += v
            if (v >= 0.985f) clipHi++
            if (v <= 0.02f) clipLo++
            if (v < 0.2f) shadowCnt++
            if (v > 0.8f) highCnt++
        }
        fun pctile(q: Float): Float {
            val target = (q * n).toLong()
            var acc = 0L
            for (i in 0 until 256) { acc += hist[i]; if (acc >= target) return i / 255f }
            return 1f
        }
        val meanL = (sumL / n).toFloat()
        var varL = 0.0
        for (i in 0 until n) { val d = yl[i] - meanL; varL += d * d }
        val std = sqrt(varL / n).toFloat()

        // ---- white balance: piksel netral lebih dipercaya; fallback gray-world
        var nr = 0.0; var ng = 0.0; var nb = 0.0; var nc = 0
        var ar = 0.0; var ag = 0.0; var ab = 0.0
        for (i in 0 until n step 2) {
            ar += rr[i]; ag += gg[i]; ab += bb[i]
            val mx = max(rr[i], max(gg[i], bb[i]))
            val mn = min(rr[i], min(gg[i], bb[i]))
            if (mx - mn < 0.12f && yl[i] in 0.15f..0.9f) { nr += rr[i]; ng += gg[i]; nb += bb[i]; nc++ }
        }
        val cnt2 = (n + 1) / 2
        val neutralFrac = nc.toFloat() / cnt2
        val eps = 1e-4
        val (wr, wg, wb) = if (neutralFrac >= 0.02f) Triple(nr / nc, ng / nc, nb / nc) else Triple(ar / cnt2, ag / cnt2, ab / cnt2)
        val tempCast = ln((wr + eps) / (wb + eps)).toFloat()
        val tintCast = ln((wg + eps) / (((wr + wb) / 2.0) + eps)).toFloat()

        // ---- saturasi & colorfulness
        var sSum = 0.0; var sCnt = 0
        var mRG = 0.0; var mYB = 0.0
        for (i in 0 until n) {
            val mx = max(rr[i], max(gg[i], bb[i]))
            val mn = min(rr[i], min(gg[i], bb[i]))
            if (mx > 0.1f) { sSum += (mx - mn) / mx; sCnt++ }
            mRG += rr[i] - gg[i]
            mYB += 0.5f * (rr[i] + gg[i]) - bb[i]
        }
        mRG /= n; mYB /= n
        var vRG = 0.0; var vYB = 0.0
        for (i in 0 until n) {
            val a = (rr[i] - gg[i]) - mRG
            val b = (0.5f * (rr[i] + gg[i]) - bb[i]) - mYB
            vRG += a * a; vYB += b * b
        }
        vRG /= n; vYB /= n
        val colorfulness = (sqrt(vRG + vYB) + 0.3 * sqrt(mRG * mRG + mYB * mYB)).toFloat()
        val satMean = if (sCnt > 0) (sSum / sCnt).toFloat() else 0f

        // ---- ketajaman (varians Laplacian), noise (Immerkaer di area halus)
        var lapSum = 0.0; var lapSq = 0.0; var lapN = 0
        var noiseSum = 0.0; var noiseN = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val c = yl[i]
                val lap = yl[i - 1] + yl[i + 1] + yl[i - w] + yl[i + w] - 4f * c
                lapSum += lap; lapSq += lap * lap; lapN++
                val gx = yl[i + 1] - yl[i - 1]
                val gy = yl[i + w] - yl[i - w]
                if (abs(gx) + abs(gy) < 0.05f) {
                    val nv = (yl[i - w - 1] - 2f * yl[i - w] + yl[i - w + 1]) -
                        2f * (yl[i - 1] - 2f * c + yl[i + 1]) +
                        (yl[i + w - 1] - 2f * yl[i + w] + yl[i + w + 1])
                    noiseSum += abs(nv); noiseN++
                }
            }
        }
        val lapMean = if (lapN > 0) lapSum / lapN else 0.0
        val sharpness = if (lapN > 0) (lapSq / lapN - lapMean * lapMean).toFloat() else 0f
        val noiseSigma = if (noiseN > 100) (noiseSum / noiseN * sqrt(Math.PI / 2.0) / 6.0).toFloat() else 0f

        // ---- blockiness JPEG (hanya valid jika tidak diperkecil)
        val analysisScale = originalLongSide.toFloat() / max(w, h)
        var blockiness: Float? = null
        if (analysisScale <= 1.01f && w > 64) {
            var bSum = 0.0; var bN = 0; var oSum = 0.0; var oN = 0
            for (y in 0 until h step 2) for (x in 1 until w) {
                val d = abs(yl[y * w + x] - yl[y * w + x - 1])
                if (x % 8 == 0) { bSum += d; bN++ } else { oSum += d; oN++ }
            }
            if (bN > 0 && oN > 0 && oSum > 0) blockiness = ((bSum / bN) / (oSum / oN)).toFloat()
        }

        // ---- distribusi cahaya
        val halfW = w / 2
        val halfH = h / 2
        var left = 0.0; var right = 0.0; var top = 0.0; var bottom = 0.0
        for (y in 0 until h) for (x in 0 until w) {
            val v = yl[y * w + x]
            if (x < halfW) left += v else right += v
            if (y < halfH) top += v else bottom += v
        }
        val lr = ((left / (halfW.toDouble() * h)) - (right / ((w - halfW).toDouble() * h))).toFloat()
        val tb = ((top / (halfH.toDouble() * w)) - (bottom / ((h - halfH).toDouble() * w))).toFloat()

        // ---- vignette existing: rasio tepi/tengah
        var cSum = 0.0; var cN = 0; var eSum = 0.0; var eN = 0
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            val dx = (x - w / 2f) / (w / 2f)
            val dy = (y - h / 2f) / (h / 2f)
            val d = sqrt(dx * dx + dy * dy)
            if (d < 0.4f) { cSum += yl[y * w + x]; cN++ } else if (d > 0.95f) { eSum += yl[y * w + x]; eN++ }
        }
        val vigRatio = if (cN > 0 && eN > 0 && cSum > 0) ((eSum / eN) / (cSum / cN)).toFloat() else 1f

        // ---- warna dominan (hue histogram berbobot)
        val hueBins = FloatArray(12)
        for (i in 0 until n step 3) {
            val mx = max(rr[i], max(gg[i], bb[i]))
            val mn = min(rr[i], min(gg[i], bb[i]))
            val d = mx - mn
            if (d < 0.08f || mx < 0.15f) continue
            val hue = when {
                mx == rr[i] -> ((gg[i] - bb[i]) / d + (if (gg[i] < bb[i]) 6f else 0f))
                mx == gg[i] -> (bb[i] - rr[i]) / d + 2f
                else -> (rr[i] - gg[i]) / d + 4f
            } * 60f
            hueBins[((hue / 30f).toInt()).coerceIn(0, 11)] += d * mx
        }
        val hueNames = listOf("merah", "oranye", "kuning", "lime", "hijau", "hijau-aqua", "cyan", "biru", "biru-ungu", "ungu", "magenta", "merah-muda")
        val order = hueBins.indices.sortedByDescending { hueBins[it] }.filter { hueBins[it] > 0f }.take(3)
        val dominant = if (order.isEmpty()) listOf("netral / monokrom") else order.map { hueNames[it] }

        // ---- sky / hijau untuk heuristik indoor/outdoor
        var skyN = 0; var greenN = 0; var topN = 0
        for (y in 0 until h) for (x in 0 until w step 4) {
            val i = y * w + x
            if (y < h * 0.35f) {
                topN++
                if (bb[i] > rr[i] + 0.04f && yl[i] > 0.45f) skyN++
                else if (yl[i] > 0.85f && (max(rr[i], max(gg[i], bb[i])) - min(rr[i], min(gg[i], bb[i]))) < 0.08f) skyN++
            }
            if (gg[i] > rr[i] + 0.04f && gg[i] > bb[i] + 0.04f && gg[i] > 0.2f) greenN++
        }
        val skyFrac = if (topN > 0) skyN.toFloat() / topN else 0f
        val greenFrac = greenN.toFloat() / (n / 4f)

        // ---- analisis kulit
        var skinHue = 0f; var skinSat = 0f; var skinL = 0f
        var skinHf = 0f; var smoothDef = 0f; var shine = 0f; var colorDev = 0f
        if (skin.coverage > 0.005f) {
            val yb1 = gaussBlur(yl, w, h, max(0.7f, 0.8f * scale))
            var wsum = 0.0; var sr = 0.0; var sg = 0.0; var sb = 0.0
            var hfSum = 0.0; var hfW = 0.0
            var shineCnt = 0.0; var skinCnt = 0.0
            for (i in 0 until n) {
                val m = skin.mask[i]
                if (m < 0.5f) continue
                wsum += m; sr += rr[i] * m; sg += gg[i] * m; sb += bb[i] * m
                hfSum += abs(yl[i] - yb1[i]) * m; hfW += m
                skinCnt += 1.0
                val mx = max(rr[i], max(gg[i], bb[i]))
                val mn = min(rr[i], min(gg[i], bb[i]))
                val l = (mx + mn) / 2f
                val s = if (mx - mn < 1e-5f) 0f else (mx - mn) / (1f - abs(2f * l - 1f) + 1e-5f)
                if (yl[i] > 0.82f && s < 0.40f) shineCnt += 1.0
            }
            if (wsum > 0) {
                val mr = (sr / wsum).toFloat(); val mg = (sg / wsum).toFloat(); val mb = (sb / wsum).toFloat()
                val mx = max(mr, max(mg, mb)); val mn = min(mr, min(mg, mb)); val d = mx - mn
                skinL = (mx + mn) / 2f
                skinSat = if (d < 1e-5f) 0f else d / (1f - abs(2f * skinL - 1f) + 1e-5f)
                var hh = 0f
                if (d > 1e-5f) {
                    hh = when {
                        mx == mr -> (mg - mb) / d + (if (mg < mb) 6f else 0f)
                        mx == mg -> (mb - mr) / d + 2f
                        else -> (mr - mg) / d + 4f
                    } * 60f
                }
                skinHue = hh
                val hs = if (hh > 180f) hh - 360f else hh
                val hueDev = when {
                    hs > 32f -> (hs - 32f) / 25f
                    hs < 8f -> (8f - hs) / 20f
                    else -> 0f
                }
                val satDev = when {
                    skinSat > 0.62f -> (skinSat - 0.62f) / 0.3f
                    skinSat < 0.18f -> (0.18f - skinSat) / 0.18f
                    else -> 0f
                }
                colorDev = clamp01(max(hueDev, satDev))
            }
            skinHf = if (hfW > 0) (hfSum / hfW).toFloat() else 0f
            smoothDef = clamp01(1f - skinHf / 0.010f)
            shine = if (skinCnt > 0) (shineCnt / skinCnt).toFloat() else 0f
        }

        // ---- jenis gambar
        var largestFace = 0f
        for (f in faces) largestFace = max(largestFace, (f.width * f.height) / n)
        val (type, typeNote) = when {
            faces.size >= 3 -> ImageType.GROUP to "${faces.size} wajah"
            faces.isNotEmpty() && largestFace > 0.22f -> ImageType.SELFIE to "wajah mengisi ${AnalysisReport.pct(largestFace)} frame"
            faces.isNotEmpty() && largestFace > 0.07f -> ImageType.PORTRAIT to "wajah ${AnalysisReport.pct(largestFace)} frame"
            faces.isNotEmpty() && largestFace > 0.012f -> ImageType.HALF_BODY to "wajah ${AnalysisReport.pct(largestFace)} frame"
            faces.isNotEmpty() -> ImageType.FULL_BODY to "wajah kecil (${AnalysisReport.pct(largestFace)} frame)"
            skin.coverage > 0.02f -> ImageType.OTHER to "ada area kulit tanpa wajah (mis. tangan/tubuh)"
            skyFrac > 0.25f || greenFrac > 0.25f -> ImageType.OUTDOOR to "langit/vegetasi terdeteksi (perkiraan heuristik)"
            tempCast > 0.12f && meanL < 0.5f -> ImageType.INDOOR to "cahaya hangat tanpa langit (perkiraan heuristik)"
            else -> ImageType.OTHER to "tidak ada ciri dominan"
        }

        // ---- indeks "terlalu bersih" (heuristik, BUKAN detektor AI)
        val noiseLow = 1f - smoothstep(0.002f, 0.007f, noiseSigma)
        val oversat = smoothstep(0.45f, 0.75f, colorfulness)
        val cleanScore = if (skin.coverage > 0.01f) 0.4f * noiseLow + 0.4f * smoothDef + 0.2f * oversat
        else 0.7f * noiseLow + 0.3f * oversat
        val synthetic = clamp01(cleanScore)

        // ---- catatan masalah yang ditemukan
        val notes = ArrayList<String>()
        if (skin.coverage > 0.01f && smoothDef > 0.5f) notes += "Kulit terlalu mulus — kemungkinan tampak plastik/lilin."
        if (skin.coverage > 0.01f && shine > 0.04f) notes += "Highlight kulit berlebihan (kesan berminyak)."
        if (skin.coverage > 0.01f && colorDev > 0.3f) notes += "Warna kulit di luar rentang natural (terlalu merah/kuning/abu-abu)."
        if (noiseSigma < 0.0035f) notes += "Noise sensor hampir tidak ada — tidak ada karakter sensor kamera."
        if (colorfulness > 0.60f) notes += "Saturasi/warna sangat tinggi."
        if (std > 0.30f) notes += "Kontras agresif (kemungkinan HDR berlebihan)."
        if (clipHi.toFloat() / n > 0.02f) notes += "Highlight terpotong pada ${AnalysisReport.pct(clipHi.toFloat() / n)} piksel."
        if (vigRatio > 0.93f) notes += "Tidak ada falloff lensa di tepi frame."
        if (abs(tempCast) > 0.12f && neutralFrac >= 0.02f) notes += "Color cast ${if (tempCast > 0) "hangat" else "dingin"} terdeteksi."
        if (notes.isEmpty()) notes += "Tidak ada area yang jelas artificial — penyesuaian dibuat seminimal mungkin."

        val report = AnalysisReport(
            width = w, height = h, analysisScale = analysisScale,
            type = type, typeNote = typeNote, faces = faces.size, largestFaceAreaFrac = largestFace,
            skinCoverage = skin.coverage, skinMethod = skin.method,
            skinHue = skinHue, skinSat = skinSat, skinLightness = skinL,
            skinHfEnergy = skinHf, skinSmoothDeficit = smoothDef, skinShine = shine, skinColorDeviation = colorDev,
            meanL = meanL, medianL = pctile(0.5f), p1 = pctile(0.01f), p5 = pctile(0.05f), p95 = pctile(0.95f), p99 = pctile(0.99f),
            clipHigh = clipHi.toFloat() / n, clipLow = clipLo.toFloat() / n,
            tempCast = tempCast, tintCast = tintCast, neutralFraction = neutralFrac,
            contrastStd = std, saturationMean = satMean, colorfulness = colorfulness,
            sharpness = sharpness, noiseSigma = noiseSigma, blockiness = blockiness,
            shadowMass = shadowCnt.toFloat() / n, highlightMass = highCnt.toFloat() / n,
            lightBalanceLR = lr, lightBalanceTB = tb, vignetteRatio = vigRatio,
            dominantColors = dominant, syntheticScore = synthetic, notes = notes,
        )
        return Result(report, skin)
    }
}
