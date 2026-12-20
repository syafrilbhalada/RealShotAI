package com.realshot.ai.analysis

import com.realshot.ai.engine.gaussBlur
import kotlin.math.max
import kotlin.math.min

/** Mask per area untuk Selective Editing pada resolusi preview. "hair" bersifat dinamis (diambil dari mask rambut aktif). */
class RegionSet(val masks: Map<String, FloatArray>, val notes: Map<String, String>) {
    fun has(region: String) = masks.containsKey(region)
}

object RegionBuilder {

    private fun fillPolygon(dst: FloatArray, w: Int, h: Int, poly: FloatArray) {
        val n = poly.size / 2
        if (n < 3) return
        var ymin = h; var ymax = -1
        for (k in 0 until n) { val y = poly[2 * k + 1].toInt(); if (y < ymin) ymin = y; if (y > ymax) ymax = y }
        val xs = ArrayList<Float>()
        for (y in max(0, ymin)..min(h - 1, ymax)) {
            xs.clear()
            val yy = y + 0.5f
            for (k in 0 until n) {
                val ax = poly[2 * k]; val ay = poly[2 * k + 1]
                val bx = poly[2 * ((k + 1) % n)]; val by = poly[2 * ((k + 1) % n) + 1]
                if ((ay <= yy && by > yy) || (by <= yy && ay > yy)) xs += ax + (yy - ay) / (by - ay) * (bx - ax)
            }
            xs.sort()
            var i = 0
            while (i + 1 < xs.size) {
                for (x in max(0, xs[i].toInt())..min(w - 1, xs[i + 1].toInt())) dst[y * w + x] = 1f
                i += 2
            }
        }
    }

    /**
     * @param person mask orang dari segmentasi (null = segmentasi tidak tersedia / tidak ada orang)
     * @param hairAuto mask rambut otomatis (untuk mengurangi area clothes)
     */
    fun build(w: Int, h: Int, faces: List<FaceRegion>, skin: FloatArray?, person: FloatArray?, hairAuto: FloatArray?): RegionSet {
        val n = w * h
        val scale = max(w, h) / 1500f
        val masks = LinkedHashMap<String, FloatArray>()
        val notes = HashMap<String, String>()

        val faceM = FloatArray(n)
        val eyeM = FloatArray(n)
        val lipM = FloatArray(n)
        for (f in faces) {
            val z = HairMaskBuilder.faceZone(f, w, h)
            for (i in 0 until n) if (z[i]) faceM[i] = 1f
            for (e in f.eyes) fillPolygon(eyeM, w, h, e)
            f.lips?.let { fillPolygon(lipM, w, h, it) }
        }
        val faceAny = faceM.any { it > 0f }
        if (faceAny) masks["face"] = gaussBlur(faceM, w, h, max(1f, 1.5f * scale)) else notes["face"] = "Tidak ada wajah terdeteksi."
        if (eyeM.any { it > 0f }) masks["eyes"] = gaussBlur(eyeM, w, h, max(0.8f, 0.8f * scale)) else notes["eyes"] = "Kontur mata tidak tersedia."
        if (lipM.any { it > 0f }) masks["lips"] = gaussBlur(lipM, w, h, max(0.8f, 0.8f * scale)) else notes["lips"] = "Kontur bibir tidak tersedia."
        if (skin != null) masks["skin"] = skin else notes["skin"] = "Tidak ada area kulit terdeteksi."

        var cov = 0
        if (person != null) for (v in person) if (v > 0.5f) cov++
        if (person != null && cov > 0.01f * n) {
            masks["background"] = FloatArray(n) { 1f - person[it] }
            val c = FloatArray(n)
            for (i in 0 until n) {
                val notCloth = max(max(skin?.get(i) ?: 0f, faceM[i]), hairAuto?.get(i) ?: 0f)
                c[i] = person[i] * (1f - notCloth.coerceIn(0f, 1f))
            }
            masks["clothes"] = c
            notes["clothes"] = "Perkiraan: bagian tubuh yang bukan kulit, wajah, atau rambut (termasuk aksesori)."
        } else {
            val why = if (person == null) "Segmentasi orang tidak tersedia." else "Tidak ada orang terdeteksi."
            notes["background"] = why
            notes["clothes"] = why
        }
        notes["hair"] = "Memakai mask tab Rambut (otomatis + koreksi manual)."
        return RegionSet(masks, notes)
    }
}
