package com.realshot.ai.analysis

import kotlin.math.abs

enum class DiagLevel(val label: String) { GOOD("Baik"), NOTE("Perhatian"), FIX("Perlu perbaikan") }

class DiagItem(val name: String, val level: DiagLevel, val finding: String, val advice: String)

/** Level kekuatan Auto Realism. Natural adalah default. */
enum class AutoStrength(val label: String, val factor: Float, val note: String) {
    SUBTLE("Subtle", 0.5f, "Perubahan minimal"),
    NATURAL("Natural", 0.8f, "Disarankan"),
    BALANCED("Balanced", 1.0f, "Koreksi penuh sesuai analisis"),
    STRONG("Strong", 1.25f, "Koreksi kuat, periksa hasilnya");

    companion object {
        fun closest(v: Float): AutoStrength = values().minByOrNull { abs(it.factor - v) } ?: NATURAL
    }
}

/**
 * Photo Diagnostic: laporan kualitas visual dari metrik analisis nyata (bukan model AI).
 * Ini panduan koreksi, BUKAN klaim objektif bahwa sebuah foto asli atau buatan AI.
 */
object Diagnostic {

    fun sceneTags(r: AnalysisReport): List<String> {
        val t = ArrayList<String>()
        t += r.type.label
        if (r.meanL < 0.20f && r.medianL < 0.20f) t += "Foto malam"
        else if (r.medianL < 0.30f) t += "Cahaya rendah"
        if (hardLight(r)) t += "Cahaya keras" else if (r.contrastStd < 0.17f && r.clipHigh < 0.005f) t += "Cahaya lembut"
        if (r.faces > 0) t += if (r.type == ImageType.INDOOR) "Manusia di dalam ruangan" else if (r.type == ImageType.OUTDOOR) "Manusia di luar ruangan" else "Ada manusia"
        return t
    }

    private fun hardLight(r: AnalysisReport) = r.contrastStd > 0.28f || (r.clipHigh > 0.02f && r.shadowMass > 0.3f)

    fun lightDirection(r: AnalysisReport): String {
        val h = when {
            r.lightBalanceLR > 0.12f -> "kiri"
            r.lightBalanceLR < -0.12f -> "kanan"
            else -> null
        }
        val v = when {
            r.lightBalanceTB > 0.12f -> "atas"
            r.lightBalanceTB < -0.12f -> "bawah"
            else -> null
        }
        return when {
            h != null && v != null -> "dari $v-$h (perkiraan dari distribusi kecerahan)"
            h != null -> "dari $h (perkiraan dari distribusi kecerahan)"
            v != null -> "dari $v (perkiraan dari distribusi kecerahan)"
            else -> "merata / tidak dominan"
        }
    }

    fun items(r: AnalysisReport): List<DiagItem> {
        val l = ArrayList<DiagItem>()

        if (r.skinCoverage > 0.01f) {
            val (lv, f, a) = when {
                r.skinSmoothDeficit > 0.6f -> Triple(DiagLevel.FIX, "perlu perbaikan: terlalu mulus", "Skin Realism: tambah tekstur dan kurangi efek plastik.")
                r.skinSmoothDeficit > 0.35f -> Triple(DiagLevel.NOTE, "agak mulus", "Tekstur kulit halus boleh ditambah sedikit.")
                else -> Triple(DiagLevel.GOOD, "tekstur sudah natural", "Tidak perlu tambahan tekstur.")
            }
            l += DiagItem("Skin Realism", lv, f, a)
            if (r.skinShine > 0.08f) l += DiagItem("Pantulan kulit", DiagLevel.NOTE, "mengkilap ${pc(r.skinShine)} area kulit", "Turunkan Skin Highlight.")
        } else {
            l += DiagItem("Skin Realism", DiagLevel.GOOD, "tidak ada kulit terdeteksi", "Kontrol kulit tidak diperlukan.")
        }

        l += when {
            hardLight(r) -> DiagItem("Lighting", DiagLevel.FIX, "terlalu keras", "Turunkan highlight, naikkan shadow.")
            r.medianL < 0.26f -> DiagItem("Lighting", DiagLevel.NOTE, "redup", "Naikkan exposure/shadow secukupnya.")
            else -> DiagItem("Lighting", DiagLevel.GOOD, "cukup lembut, arah ${lightDirection(r)}", "Pertahankan arah cahaya asli.")
        }

        l += when {
            r.clipHigh > 0.02f && r.medianL > 0.55f -> DiagItem("Exposure", DiagLevel.FIX, "berlebihan, highlight terpotong ${pc(r.clipHigh)}", "Turunkan exposure dan highlight.")
            r.medianL > 0.62f -> DiagItem("Exposure", DiagLevel.NOTE, "sedikit berlebihan", "Turunkan exposure sedikit.")
            r.medianL < 0.22f -> DiagItem("Exposure", DiagLevel.FIX, "kurang terang", "Naikkan exposure dan shadow.")
            r.medianL < 0.34f -> DiagItem("Exposure", DiagLevel.NOTE, "agak gelap", "Naikkan shadow.")
            else -> DiagItem("Exposure", DiagLevel.GOOD, "seimbang", "Tidak perlu koreksi.")
        }

        l += when {
            r.colorfulness > 0.60f -> DiagItem("Saturation", DiagLevel.FIX, "terlalu tinggi", "Turunkan saturation/vibrance.")
            r.colorfulness > 0.45f -> DiagItem("Saturation", DiagLevel.NOTE, "cukup tinggi", "Turunkan sedikit.")
            r.colorfulness < 0.15f -> DiagItem("Saturation", DiagLevel.NOTE, "pucat", "Naikkan vibrance.")
            else -> DiagItem("Saturation", DiagLevel.GOOD, "natural", "Tidak perlu koreksi.")
        }

        l += when {
            r.contrastStd < 0.14f -> DiagItem("Contrast", DiagLevel.NOTE, "rendah", "Naikkan contrast.")
            r.contrastStd > 0.30f -> DiagItem("Contrast", DiagLevel.FIX, "terlalu tinggi", "Turunkan contrast.")
            else -> DiagItem("Contrast", DiagLevel.GOOD, "cukup baik", "Tidak perlu koreksi.")
        }

        l += when {
            r.sharpness > 0.015f -> DiagItem("Sharpness", DiagLevel.FIX, "terlalu kuat", "Jangan tambah sharpening; kurangi bila terlihat halo.")
            r.sharpness < 0.0008f -> DiagItem("Sharpness", DiagLevel.NOTE, "lembut", "Tambah detail halus secukupnya.")
            else -> DiagItem("Sharpness", DiagLevel.GOOD, "cukup tajam", "Tidak perlu koreksi.")
        }

        l += when {
            r.noiseSigma < 0.0035f -> DiagItem("Grain / noise", DiagLevel.NOTE, "terlalu bersih", "Sensor noise halus bisa ditambahkan.")
            r.noiseSigma > 0.012f -> DiagItem("Grain / noise", DiagLevel.NOTE, "noise terlihat", "Gunakan Noise Reduction, grain tidak diperlukan.")
            else -> DiagItem("Grain / noise", DiagLevel.GOOD, "tidak diperlukan", "Tidak perlu grain tambahan.")
        }

        l += when {
            abs(r.tempCast) > 0.18f || abs(r.tintCast) > 0.10f -> DiagItem("White balance", DiagLevel.FIX, "terlalu ${r.wbLabel}", "Koreksi temperature/tint.")
            abs(r.tempCast) > 0.10f -> DiagItem("White balance", DiagLevel.NOTE, r.wbLabel, "Koreksi ringan temperature.")
            else -> DiagItem("White balance", DiagLevel.GOOD, "netral", "Tidak perlu koreksi.")
        }
        return l
    }

    fun summary(items: List<DiagItem>): String {
        val fix = items.count { it.level == DiagLevel.FIX }
        val note = items.count { it.level == DiagLevel.NOTE }
        return when {
            fix == 0 && note == 0 -> "Tidak ada koreksi penting yang disarankan."
            else -> "$fix aspek perlu perbaikan, $note perlu perhatian."
        }
    }

    private fun pc(v: Float) = "${(v * 100f).toInt()}%"
}
