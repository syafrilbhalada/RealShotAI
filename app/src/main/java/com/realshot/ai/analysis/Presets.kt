package com.realshot.ai.analysis

import com.realshot.ai.engine.CurveChannel
import com.realshot.ai.engine.CurvePoint
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Params

/**
 * Preset adaptif: setiap preset (1) menjalankan Auto Realism dengan bobot kategori tertentu sehingga
 * dasar penyesuaian selalu diturunkan dari analisis gambar itu sendiri, lalu (2) menambahkan karakter gaya
 * sebagai offset. Hasil bisa diatur intensitasnya dan tetap bisa diubah manual.
 */
class Preset(
    val id: String,
    val name: String,
    val description: String,
    val profile: AutoProfile,
    val adds: Map<String, Float>,
    val curves: Map<Int, List<CurvePoint>> = emptyMap(),
)

object Presets {

    val all: List<Preset> = listOf(
        Preset(
            "natural_phone", "Natural Smartphone", "Tampilan foto smartphone sehari-hari.",
            AutoProfile(),
            mapOf("contrast" to 4f, "vibrance" to 4f, "sharpness" to 6f),
        ),
        Preset(
            "realistic_portrait", "Realistic Portrait", "Tekstur kulit, warna wajah, dan cahaya portrait.",
            AutoProfile(skin = 1f, exposure = 1f),
            mapOf("highlights" to -8f, "skinTexture" to 12f, "skinColor" to 10f, "clarity" to -4f),
        ),
        Preset(
            "natural_selfie", "Natural Selfie", "Karakter kamera depan: hangat lembut, detail wajah terjaga.",
            AutoProfile(skin = 1f, wb = 0.8f),
            mapOf("temperature" to 3f, "sharpness" to 8f, "shadows" to 6f, "skinHighlight" to 12f),
        ),
        Preset(
            "outdoor", "Outdoor Photography", "Warna dan cahaya luar ruangan lebih hidup tetap natural.",
            AutoProfile(color = 1.1f),
            mapOf("dehaze" to 8f, "vibrance" to 10f, "contrast" to 6f, "highlights" to -10f, "texture" to 6f),
        ),
        Preset(
            "indoor", "Indoor Photography", "Koreksi white balance dan pencahayaan ruangan.",
            AutoProfile(wb = 1.4f, exposure = 1.1f),
            mapOf("shadows" to 10f, "noiseReduction" to 10f, "lightBalance" to 8f),
        ),
        Preset(
            "soft_light", "Soft Natural Light", "Cahaya lembut dan natural.",
            AutoProfile(),
            mapOf("contrast" to -8f, "highlights" to -15f, "shadows" to 15f, "fade" to 4f, "clarity" to -6f, "saturation" to -3f),
        ),
        Preset(
            "night", "Smartphone Night Mode", "Foto malam dengan kontrol noise realistis.",
            AutoProfile(exposure = 1.2f, detail = 0.9f),
            mapOf("shadows" to 20f, "highlights" to -20f, "noiseReduction" to 35f, "saturation" to -4f, "sensorNoise" to 14f, "dynamicRange" to 25f),
        ),
        Preset(
            "editorial", "Editorial Natural", "Karakter editorial tanpa terlalu dramatis.",
            AutoProfile(),
            mapOf(
                "contrast" to 8f, "saturation" to -8f, "vignette" to 10f, "clarity" to 6f,
                "sp_hi_hue" to 40f, "sp_hi_sat" to 8f, "sp_sh_hue" to 210f, "sp_sh_sat" to 10f,
            ),
            mapOf(CurveChannel.MASTER to listOf(CurvePoint(0f, 0.02f), CurvePoint(0.25f, 0.22f), CurvePoint(0.75f, 0.79f), CurvePoint(1f, 0.99f))),
        ),
        Preset(
            "film", "Film Camera Look", "Warna film analog dengan grain terkontrol.",
            AutoProfile(camera = 0.8f),
            mapOf(
                "grain" to 35f, "grainSize" to 40f, "fade" to 10f, "contrast" to 6f, "saturation" to -6f,
                "sp_hi_hue" to 45f, "sp_hi_sat" to 14f, "sp_sh_hue" to 200f, "sp_sh_sat" to 12f,
                "hsl_green_h" to -10f, "hsl_green_s" to -12f,
            ),
            mapOf(CurveChannel.MASTER to listOf(CurvePoint(0f, 0.05f), CurvePoint(0.3f, 0.27f), CurvePoint(0.7f, 0.73f), CurvePoint(1f, 0.97f))),
        ),
        Preset(
            "golden_hour", "Golden Hour", "Cahaya sore hangat dengan highlight lembut.",
            AutoProfile(wb = 0.5f),
            mapOf("temperature" to 16f, "tint" to 3f, "highlights" to -14f, "shadows" to 12f, "vibrance" to 8f, "contrast" to 4f, "vignette" to 6f),
        ),
        Preset(
            "clean_bright", "Clean Bright", "Terang, bersih, dan segar untuk foto sehari-hari.",
            AutoProfile(exposure = 1.1f),
            mapOf("exposure" to 8f, "shadows" to 16f, "highlights" to -8f, "whites" to 8f, "vibrance" to 6f, "clarity" to 3f),
        ),
        Preset(
            "moody", "Moody Dark", "Gelap dan dramatis dengan warna tertahan.",
            AutoProfile(exposure = 0.6f),
            mapOf("exposure" to -12f, "contrast" to 14f, "blacks" to -10f, "saturation" to -14f, "clarity" to 10f, "vignette" to 18f),
        ),
        Preset(
            "cinematic", "Cinematic", "Highlight hangat dan bayangan kebiruan.",
            AutoProfile(),
            mapOf("contrast" to 10f, "saturation" to -6f, "fade" to 6f, "sp_hi_hue" to 35f, "sp_hi_sat" to 18f, "sp_sh_hue" to 195f, "sp_sh_sat" to 20f, "vignette" to 10f),
        ),
        Preset(
            "vintage", "Vintage", "Warna pudar hangat dengan grain halus.",
            AutoProfile(camera = 0.7f),
            mapOf("fade" to 22f, "contrast" to -6f, "saturation" to -16f, "temperature" to 10f, "grain" to 24f, "grainSize" to 35f, "sp_sh_hue" to 30f, "sp_sh_sat" to 14f),
        ),
        Preset(
            "food", "Makanan", "Warna makanan lebih menggugah dan detail jelas.",
            AutoProfile(wb = 0.6f),
            mapOf("temperature" to 6f, "vibrance" to 18f, "saturation" to 6f, "texture" to 14f, "clarity" to 8f, "shadows" to 8f, "sharpness" to 10f),
        ),
        Preset(
            "chat_photo", "Foto Kiriman Chat", "Tampilan foto ponsel yang dikirim lewat chat: sedikit lunak dan bernoise.",
            AutoProfile(detail = 0.6f),
            mapOf("clarity" to -6f, "sharpness" to 6f, "sensorNoise" to 18f, "highlightRolloff" to 25f, "saturation" to -3f, "contrast" to 3f),
        ),
        Preset(
            "mono", "Hitam Putih", "Monokrom dengan kontras sedang dan grain tipis.",
            AutoProfile(color = 0f),
            mapOf("saturation" to -100f, "vibrance" to -100f, "contrast" to 12f, "clarity" to 8f, "grain" to 16f, "grainSize" to 30f),
        ),
    )

    fun byId(id: String): Preset? = all.firstOrNull { it.id == id }

    /** Terapkan preset ke gambar berdasarkan [report]; [intensity] 0..1.2 menskala seluruh efek. */
    fun apply(preset: Preset, report: AnalysisReport, intensity: Float = 1f): EditParams {
        val auto = AutoParams.generate(report, 1f, preset.profile).params
        val hasSkin = report.skinCoverage > 0.01f
        val merged = HashMap<String, Float>()
        for ((k, v) in preset.adds) {
            if (k.startsWith("skin") && !hasSkin) continue
            // sp_* (split toning), hsl_* dan grainSize bersifat absolut; sisanya offset di atas hasil Auto Realism
            merged[k] = if (k.startsWith("sp_") || k.startsWith("hsl_") || k == "grainSize") v else auto[k] + v
        }
        var p = auto.withAll(merged)
        for ((ch, pts) in preset.curves) p = p.withCurve(ch, pts)
        return p.scaled(intensity.coerceIn(0f, 1.2f))
    }

    fun paramsTouched(p: EditParams): List<String> =
        Params.defs.filter { p[it.key] != it.default }.map { it.label }
}

/** Karakter visual umum kamera smartphone. Tidak mengklaim hasil berasal dari perangkat tertentu. */
class CameraProfile(val id: String, val name: String, val description: String, val values: Map<String, Float>)

object CameraProfiles {
    val all = listOf(
        CameraProfile(
            "front", "Smartphone Front Camera", "Kontras lembut, noise halus, vignette tipis.",
            mapOf("sensorNoise" to 22f, "lensContrast" to 4f, "highlightRolloff" to 40f, "chromaticAberration" to 6f, "vignette" to 8f, "sharpness" to 8f),
        ),
        CameraProfile(
            "main", "Smartphone Main Camera", "Seimbang: tajam natural dan roll-off highlight halus.",
            mapOf("sensorNoise" to 16f, "lensContrast" to 6f, "highlightRolloff" to 35f, "chromaticAberration" to 4f, "vignette" to 6f, "sharpness" to 6f),
        ),
        CameraProfile(
            "portrait", "Smartphone Portrait Camera", "Roll-off lembut, vignette lebih terasa, noise rendah.",
            mapOf("sensorNoise" to 12f, "lensContrast" to 5f, "highlightRolloff" to 45f, "chromaticAberration" to 3f, "vignette" to 12f, "sharpness" to 4f),
        ),
        CameraProfile(
            "night", "Smartphone Night Photography", "Noise sensor lebih terlihat, shadow terangkat, dynamic range luas.",
            mapOf("sensorNoise" to 40f, "highlightRolloff" to 50f, "noiseReduction" to 25f, "shadows" to 15f, "dynamicRange" to 20f, "chromaticAberration" to 8f, "vignette" to 8f),
        ),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** Menimpa hanya parameter kamera yang tercantum; pengaturan lain tetap. */
    fun apply(base: com.realshot.ai.engine.EditParams, profile: CameraProfile): com.realshot.ai.engine.EditParams =
        base.withAll(profile.values)
}
