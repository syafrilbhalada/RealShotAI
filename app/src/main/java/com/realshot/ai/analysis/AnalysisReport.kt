package com.realshot.ai.analysis

enum class ImageType(val label: String) {
    SELFIE("Selfie / close-up wajah"),
    PORTRAIT("Portrait"),
    HALF_BODY("Setengah badan"),
    FULL_BODY("Full body / subjek jauh"),
    GROUP("Foto grup"),
    OUTDOOR("Pemandangan / outdoor"),
    INDOOR("Ruangan / indoor"),
    OTHER("Lainnya"),
}

/** Geometri satu wajah (piksel pada gambar analisis). Polygon: [x0,y0,x1,y1,...]. */
class FaceRegion(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val oval: FloatArray?,
    val exclusions: List<FloatArray>,
    /** Poligon mata (kiri/kanan) dan bibir luar untuk Selective Editing; kosong bila kontur tidak tersedia. */
    val eyes: List<FloatArray> = emptyList(),
    val lips: FloatArray? = null,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

class SkinResult(
    val mask: FloatArray,
    val coverage: Float,
    val faceWidthFrac: Float,
    val facesFound: Int,
    val method: String,
)

/** Semua nilai pada skala 0..1 kecuali dinyatakan lain. */
class AnalysisReport(
    val width: Int,
    val height: Int,
    val analysisScale: Float,
    val type: ImageType,
    val typeNote: String,
    val faces: Int,
    val largestFaceAreaFrac: Float,
    val skinCoverage: Float,
    val skinMethod: String,
    val skinHue: Float,          // derajat
    val skinSat: Float,
    val skinLightness: Float,
    val skinHfEnergy: Float,     // energi detail halus rata-rata pada kulit
    val skinSmoothDeficit: Float,// 0 = sudah bertekstur natural, 1 = sangat mulus/artificial
    val skinShine: Float,        // proporsi piksel kulit mengkilap
    val skinColorDeviation: Float,
    val meanL: Float,
    val medianL: Float,
    val p1: Float,
    val p5: Float,
    val p95: Float,
    val p99: Float,
    val clipHigh: Float,
    val clipLow: Float,
    val tempCast: Float,         // >0 hangat, <0 dingin
    val tintCast: Float,         // >0 kehijauan, <0 kemagentaan
    val neutralFraction: Float,
    val contrastStd: Float,
    val saturationMean: Float,
    val colorfulness: Float,
    val sharpness: Float,        // varians Laplacian
    val noiseSigma: Float,
    val blockiness: Float?,      // null = tidak dapat dinilai (gambar diperkecil)
    val shadowMass: Float,
    val highlightMass: Float,
    val lightBalanceLR: Float,   // + = kiri lebih terang
    val lightBalanceTB: Float,   // + = atas lebih terang
    val vignetteRatio: Float,    // tepi / tengah
    val dominantColors: List<String>,
    val syntheticScore: Float,   // 0..1 "seberapa terlalu bersih / AI-look" (bukan detektor AI)
    val notes: List<String>,
) {
    val exposureLabel: String
        get() = when {
            clipHigh > 0.02f && medianL > 0.55f -> "Overexposed (highlight terpotong ${pct(clipHigh)})"
            medianL > 0.62f -> "Cenderung terlalu terang"
            medianL < 0.22f -> "Underexposed (median ${pct(medianL)})"
            medianL < 0.34f -> "Cenderung gelap"
            else -> "Eksposur seimbang"
        }
    val wbLabel: String
        get() {
            val t = when {
                tempCast > 0.10f -> "hangat"
                tempCast < -0.10f -> "dingin"
                else -> "netral"
            }
            val g = when {
                tintCast > 0.06f -> ", sedikit kehijauan"
                tintCast < -0.06f -> ", sedikit kemagentaan"
                else -> ""
            }
            return t + g
        }
    val contrastLabel: String
        get() = when {
            contrastStd < 0.14f -> "Rendah (flat)"
            contrastStd > 0.30f -> "Tinggi / agresif"
            else -> "Normal"
        }
    val saturationLabel: String
        get() = when {
            colorfulness > 0.60f -> "Sangat tinggi (khas gambar AI / over-saturated)"
            colorfulness > 0.40f -> "Cukup tinggi"
            colorfulness < 0.15f -> "Rendah / pucat"
            else -> "Natural"
        }
    val sharpnessLabel: String
        get() = when {
            sharpness < 0.0008f -> "Lembut / kurang detail"
            sharpness > 0.015f -> "Sangat tajam (berpotensi oversharpen)"
            else -> "Cukup tajam"
        }
    val noiseLabel: String
        get() = when {
            noiseSigma < 0.0035f -> "Hampir nol (terlalu bersih untuk foto kamera)"
            noiseSigma > 0.012f -> "Terlihat noise"
            else -> "Natural"
        }

    fun summaryLines(): List<Pair<String, String>> {
        val l = ArrayList<Pair<String, String>>()
        l += "Resolusi" to "${width}×${height}" + if (analysisScale > 1.01f) " (dianalisis pada versi diperkecil ${"%.1f".format(analysisScale)}×)" else ""
        l += "Jenis gambar" to "${type.label} — $typeNote"
        l += "Wajah terdeteksi" to "$faces"
        if (skinCoverage > 0.005f) {
            l += "Area kulit" to "${pct(skinCoverage)} dari gambar ($skinMethod)"
            l += "Warna kulit" to "hue ${skinHue.toInt()}°, saturasi ${pct(skinSat)}, lightness ${pct(skinLightness)}"
            l += "Tekstur kulit" to (if (skinSmoothDeficit > 0.5f) "Terlalu mulus / artificial" else if (skinSmoothDeficit > 0.2f) "Agak mulus" else "Sudah bertekstur natural") +
                " (defisit ${pct(skinSmoothDeficit)})"
            l += "Highlight kulit" to "${pct(skinShine)} piksel kulit mengkilap"
        }
        l += "Pencahayaan" to exposureLabel
        l += "Distribusi bayangan" to "shadow ${pct(shadowMass)} · highlight ${pct(highlightMass)} · ${lightDirection()}"
        l += "White balance" to wbLabel
        l += "Kontras" to "$contrastLabel (σ ${"%.2f".format(contrastStd)})"
        l += "Saturasi" to saturationLabel
        l += "Ketajaman & detail" to sharpnessLabel
        l += "Noise" to noiseLabel
        l += "Artefak" to (blockiness?.let { if (it > 1.25f) "Blok kompresi JPEG terdeteksi" else "Tidak ada artefak blok signifikan" } ?: "Tidak dapat dinilai (gambar dianalisis pada skala berbeda)")
        l += "Warna dominan" to dominantColors.joinToString(", ")
        l += "Indeks 'terlalu bersih'" to "${pct(syntheticScore)} (ukuran heuristik, bukan detektor AI)"
        return l
    }

    fun lightDirection(): String = when {
        lightBalanceLR > 0.12f -> "cahaya dari kiri"
        lightBalanceLR < -0.12f -> "cahaya dari kanan"
        lightBalanceTB > 0.12f -> "cahaya dari atas"
        lightBalanceTB < -0.12f -> "cahaya dari bawah"
        else -> "cahaya merata"
    }

    companion object {
        fun pct(v: Float): String = "${(v * 100f).toInt()}%"
    }
}
