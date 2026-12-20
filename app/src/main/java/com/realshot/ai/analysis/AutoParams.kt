package com.realshot.ai.analysis

import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Params
import com.realshot.ai.engine.clamp01
import com.realshot.ai.engine.smoothstep
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Bobot per kategori; 1 = standar, 0 = nonaktif. */
data class AutoProfile(
    val exposure: Float = 1f,
    val color: Float = 1f,
    val wb: Float = 1f,
    val detail: Float = 1f,
    val skin: Float = 1f,
    val camera: Float = 1f,
    val hair: Float = 1f,
)

data class AppliedItem(val key: String, val label: String, val value: Float, val reason: String)

class AutoResult(val params: EditParams, val items: List<AppliedItem>)

/**
 * Auto Realism Engine — memetakan hasil analisis ke parameter edit.
 * Setiap parameter diturunkan dari metrik gambar tersebut; tidak ada satu preset yang sama untuk semua gambar.
 * Prinsip: jika metrik sudah natural, parameter terkait dibiarkan 0 (tidak mengubah berlebihan).
 */
object AutoParams {

    fun generate(r: AnalysisReport, strength: Float = 1f, profile: AutoProfile = AutoProfile(), hair: HairReport? = null): AutoResult {
        val v = LinkedHashMap<String, Float>()
        val why = HashMap<String, String>()
        fun set(key: String, value: Float, reason: String, weight: Float) {
            val x = value * weight * strength
            if (abs(x) < 0.5f) return
            val def = Params.def(key)
            v[key] = x.coerceIn(def.min, def.max)
            why[key] = reason
        }

        // ---- eksposur
        val target = if (r.meanL < 0.18f) min(0.40f, r.medianL * 1.7f) else 0.46f
        val evNeed = ln(target / max(r.medianL, 0.03f)) / ln(2f)
        if (abs(evNeed) > 0.15f) {
            val slider = (evNeed * 0.6f / 2.5f * 100f).coerceIn(-35f, 35f)
            set("exposure", slider, "median luminance ${pct(r.medianL)} → target ${pct(target)}", profile.exposure)
        }
        if (r.clipHigh > 0.008f || r.p99 > 0.985f) {
            set("highlights", -(12f + min(30f, r.clipHigh * 1500f)), "highlight terpotong ${pct(r.clipHigh)}", profile.exposure)
        }
        set("highlightRolloff", 35f, "roll-off highlight halus seperti sensor smartphone", profile.camera)
        if (r.shadowMass > 0.35f || r.p5 < 0.03f) {
            set("shadows", min(35f, 10f + (r.shadowMass - 0.25f).coerceAtLeast(0f) * 70f), "bayangan menutup ${pct(r.shadowMass)} gambar", profile.exposure)
        }
        if (r.p5 > 0.12f) set("blacks", -(r.p5 - 0.12f) * 120f, "hitam terangkat (p5=${pct(r.p5)})", profile.exposure)
        if (abs(r.lightBalanceLR) > 0.18f) set("lightBalance", min(25f, abs(r.lightBalanceLR) * 60f), "pencahayaan tidak merata kiri/kanan", profile.exposure)

        // ---- kontras
        if (r.contrastStd < 0.16f) set("contrast", min(20f, (0.18f - r.contrastStd) * 250f), "kontras rendah (σ=${"%.2f".format(r.contrastStd)})", profile.exposure)
        else if (r.contrastStd > 0.28f) set("contrast", -min(20f, (r.contrastStd - 0.26f) * 250f), "kontras terlalu agresif (σ=${"%.2f".format(r.contrastStd)})", profile.exposure)
        if (r.p5 > 0.15f && r.contrastStd < 0.17f) set("dehaze", 12f, "gambar berkabut/flat", profile.exposure)

        // ---- white balance (hanya jika cast jelas; separuh kekuatan bila bukti lemah)
        val wbConf = if (r.neutralFraction >= 0.02f) 1f else 0.5f
        if (abs(r.tempCast) > 0.09f && r.colorfulness < 0.55f) {
            set("temperature", -(r.tempCast * 100f * 0.45f).coerceIn(-14f, 14f), "color cast ${r.wbLabel}", profile.wb * wbConf)
        }
        if (abs(r.tintCast) > 0.06f && r.colorfulness < 0.55f) {
            set("tint", (r.tintCast * 100f * 0.5f).coerceIn(-8f, 8f), "tint cast ${r.wbLabel}", profile.wb * wbConf)
        }

        // ---- saturasi
        if (r.colorfulness > 0.50f) set("saturation", -min(14f, (r.colorfulness - 0.48f) * 70f), "warna terlalu jenuh (colorfulness ${"%.2f".format(r.colorfulness)})", profile.color)
        else if (r.colorfulness < 0.18f) set("saturation", min(12f, (0.20f - r.colorfulness) * 120f), "warna pucat", profile.color)
        set("vibrance", 6f, "vibrance lembut khas smartphone", profile.color)

        // ---- detail
        if (r.sharpness < 0.0008f) set("sharpness", 28f, "gambar lembut (Laplacian var ${"%.5f".format(r.sharpness)})", profile.detail)
        else if (r.sharpness < 0.004f) set("sharpness", 14f, "ketajaman sedang", profile.detail)
        if (r.skinCoverage < 0.05f && r.sharpness < 0.006f) set("texture", 8f, "tambah tekstur non-kulit", profile.detail)
        set("microContrast", 5f, "micro contrast ringan", profile.detail)
        if (r.noiseSigma > 0.012f) set("noiseReduction", min(60f, (r.noiseSigma - 0.008f) * 3000f), "noise ${"%.4f".format(r.noiseSigma)}", profile.detail)

        // ---- karakter kamera
        if (r.noiseSigma < 0.0045f) {
            set("sensorNoise", 18f + 40f * (0.0045f - r.noiseSigma) / 0.0045f, "noise sensor hampir nol (σ=${"%.4f".format(r.noiseSigma)})", profile.camera)
        }
        if (r.vignetteRatio > 0.92f) set("vignette", 14f, "tidak ada falloff lensa di tepi", profile.camera)
        set("lensContrast", 6f, "kontras lensa natural", profile.camera)
        if (r.syntheticScore > 0.5f) set("chromaticAberration", 10f + 10f * (r.syntheticScore - 0.5f), "imperfeksi optik halus", profile.camera)

        // ---- kulit
        if (r.skinCoverage > 0.01f) {
            set("skinStrength", 100f, "kulit terdeteksi (${pct(r.skinCoverage)} gambar)", profile.skin)
            val d = r.skinSmoothDeficit
            if (d > 0.12f) {
                set("skinDeplastic", 100f * smoothstep(0.10f, 0.9f, d), "tekstur kulit terlalu mulus (defisit ${pct(d)})", profile.skin)
                set("skinTexture", 25f + 45f * d, "mengembalikan detail kulit", profile.skin)
            }
            if (r.skinShine > 0.03f) set("skinHighlight", min(85f, 30f + r.skinShine * 400f), "kulit mengkilap ${pct(r.skinShine)}", profile.skin)
            if (r.skinColorDeviation > 0.15f) set("skinColor", 25f + 60f * clamp01(r.skinColorDeviation), "warna kulit di luar rentang natural", profile.skin)
        }

        // ---- rambut (hanya bila mask rambut cukup meyakinkan; rambut yang sudah natural tidak diubah)
        if (hair != null && hair.coverage > 0.01f && hair.confidence >= 0.5f) {
            val c = hair.clumpiness
            if (c > 0.55f) {
                val k = (c - 0.55f) / 0.45f
                set("hairSeparation", 18f + 30f * k, "rambut terlihat menggumpal (energi helai rendah)", profile.hair)
                set("hairFineDetail", 14f + 22f * k, "detail helai halus kurang", profile.hair)
                set("hairTexture", 8f + 14f * k, "tekstur serat rambut kurang", profile.hair)
            }
            if (hair.shine > 0.06f) set("hairHighlight", -(15f + min(30f, hair.shine * 250f)), "pantulan rambut berlebihan (${pct(hair.shine)} piksel)", profile.hair)
            if (hair.blackCrush > 0.45f) {
                set("hairBlack", min(35f, 10f + hair.blackCrush * 40f), "rambut hitam tanpa detail (${pct(hair.blackCrush)})", profile.hair)
                set("hairToneRecovery", 25f, "warna rambut gelap kehilangan rona", profile.hair)
            }
            if (hair.edgeHardness > 0.10f) set("hairEdge", 25f, "tepi rambut/latar keras seperti guntingan", profile.hair)
            if (hair.hairlineHardness > 0.09f) set("hairHairline", 25f, "hairline terlalu tajam", profile.hair)
        }

        var params = EditParams()
        if (v.isNotEmpty()) params = params.withAll(v)
        val items = v.map { (k, x) -> AppliedItem(k, Params.def(k).label, x, why[k] ?: "") }
        return AutoResult(params, items)
    }

    private fun pct(x: Float) = "${(x * 100f).toInt()}%"
}
