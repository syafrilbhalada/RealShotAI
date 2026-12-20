package com.realshot.ai.engine

import org.json.JSONArray
import org.json.JSONObject

/** Definisi satu parameter slider. Semua default = 0 sehingga gambar tanpa edit = identitas. */
data class ParamDef(
    val key: String,
    val label: String,
    val min: Float,
    val max: Float,
    val default: Float,
    val group: String,
)

object Groups {
    const val LIGHT = "Cahaya"
    const val COLOR = "Warna"
    const val DETAIL = "Detail"
    const val EFFECTS = "Efek"
    const val BALANCE = "Color Balance"
    const val GRADING = "Grading"
    const val SKIN = "Kulit"
    const val CAMERA = "Kamera"
    const val HAIR = "Rambut"
    fun selective(region: String) = "Selektif:$region"
}

val SELECTIVE_REGIONS = listOf("face", "skin", "hair", "eyes", "lips", "clothes", "background")
val SELECTIVE_LABELS = mapOf(
    "face" to "Face", "skin" to "Skin", "hair" to "Hair", "eyes" to "Eyes",
    "lips" to "Lips", "clothes" to "Clothes", "background" to "Background",
)

val HSL_BANDS = listOf("red", "orange", "yellow", "green", "aqua", "blue", "purple", "magenta")
val HSL_BAND_LABELS = listOf("Merah", "Oranye", "Kuning", "Hijau", "Aqua", "Biru", "Ungu", "Magenta")
val HSL_BAND_HUES = floatArrayOf(0f, 30f, 60f, 120f, 180f, 240f, 275f, 320f)

object Params {
    val defs: List<ParamDef> = buildList {
        fun d(key: String, label: String, group: String, min: Float = -100f, max: Float = 100f, def: Float = 0f) =
            add(ParamDef(key, label, min, max, def, group))

        // Cahaya
        d("exposure", "Exposure", Groups.LIGHT)
        d("brightness", "Brightness", Groups.LIGHT)
        d("contrast", "Contrast", Groups.LIGHT)
        d("highlights", "Highlights", Groups.LIGHT)
        d("shadows", "Shadows", Groups.LIGHT)
        d("whites", "Whites", Groups.LIGHT)
        d("blacks", "Blacks", Groups.LIGHT)
        d("dynamicRange", "Dynamic Range", Groups.LIGHT, 0f, 100f)
        d("lightBalance", "Light Balance", Groups.LIGHT)
        d("dehaze", "Dehaze", Groups.LIGHT)
        // Warna
        d("temperature", "Temperature", Groups.COLOR)
        d("tint", "Tint", Groups.COLOR)
        d("saturation", "Saturation", Groups.COLOR)
        d("vibrance", "Vibrance", Groups.COLOR)
        // Detail
        d("texture", "Texture", Groups.DETAIL)
        d("clarity", "Clarity", Groups.DETAIL)
        d("sharpness", "Sharpness", Groups.DETAIL, 0f, 100f)
        d("microContrast", "Micro Contrast", Groups.DETAIL)
        d("detailRecovery", "Detail Recovery", Groups.DETAIL, 0f, 100f)
        d("edgeDetail", "Edge Detail", Groups.DETAIL, 0f, 100f)
        d("noiseReduction", "Noise Reduction", Groups.DETAIL, 0f, 100f)
        // Efek
        d("grain", "Grain", Groups.EFFECTS, 0f, 100f)
        d("grainSize", "Grain Size", Groups.EFFECTS, 0f, 100f)
        d("vignette", "Vignette", Groups.EFFECTS)
        d("fade", "Fade", Groups.EFFECTS, 0f, 100f)
        // Kamera
        d("sensorNoise", "Natural Sensor Noise", Groups.CAMERA, 0f, 100f)
        d("lensContrast", "Natural Lens Contrast", Groups.CAMERA)
        d("highlightRolloff", "Highlight Roll-off", Groups.CAMERA, 0f, 100f)
        d("shadowFalloff", "Shadow Falloff", Groups.CAMERA)
        d("chromaticAberration", "Optical Imperfection (CA)", Groups.CAMERA, 0f, 100f)
        // Color balance
        for ((rk, rl) in listOf("sh" to "Shadows", "mid" to "Midtones", "hi" to "Highlights")) {
            d("cb_${rk}_cr", "$rl Cyan ↔ Red", Groups.BALANCE)
            d("cb_${rk}_mg", "$rl Magenta ↔ Green", Groups.BALANCE)
            d("cb_${rk}_yb", "$rl Yellow ↔ Blue", Groups.BALANCE)
        }
        // Grading
        d("sp_hi_hue", "Split Highlight Hue", Groups.GRADING, 0f, 360f)
        d("sp_hi_sat", "Split Highlight Sat", Groups.GRADING, 0f, 100f)
        d("sp_sh_hue", "Split Shadow Hue", Groups.GRADING, 0f, 360f)
        d("sp_sh_sat", "Split Shadow Sat", Groups.GRADING, 0f, 100f)
        d("sp_balance", "Split Balance", Groups.GRADING)
        for ((rk, rl) in listOf("sh" to "Shadows", "mid" to "Midtones", "hi" to "Highlights")) {
            d("cg_${rk}_hue", "$rl Hue", Groups.GRADING, 0f, 360f)
            d("cg_${rk}_sat", "$rl Sat", Groups.GRADING, 0f, 100f)
            d("cg_${rk}_lum", "$rl Lum", Groups.GRADING)
        }
        // HSL
        for (b in HSL_BANDS) {
            d("hsl_${b}_h", "$b Hue", "HSL")
            d("hsl_${b}_s", "$b Sat", "HSL")
            d("hsl_${b}_l", "$b Lum", "HSL")
        }
        // Skin Realism Engine
        d("skinStrength", "Skin Realism (master)", Groups.SKIN, 0f, 100f)
        d("skinTexture", "Natural Skin Texture", Groups.SKIN, 0f, 100f)
        d("skinDeplastic", "Anti Plastic / Wax", Groups.SKIN, 0f, 100f)
        d("skinColor", "Skin Color Correction", Groups.SKIN, 0f, 100f)
        d("skinHighlight", "Skin Highlight Control", Groups.SKIN, 0f, 100f)
        // Selective Editing: penyesuaian terpisah per area (hanya di dalam mask area tersebut)
        for (reg in SELECTIVE_REGIONS) {
            val g = Groups.selective(reg)
            d("sel_${reg}_exp", "Exposure", g)
            d("sel_${reg}_con", "Contrast", g)
            d("sel_${reg}_hi", "Highlights", g)
            d("sel_${reg}_sh", "Shadows", g)
            d("sel_${reg}_sat", "Saturation", g)
            d("sel_${reg}_tmp", "Temperature", g)
            d("sel_${reg}_det", "Detail (+ tajam / − lembut)", g)
        }
        // Hair Realism Engine (hanya bekerja di dalam mask rambut)
        d("hairDensity", "Hair Density", Groups.HAIR)
        d("hairThickness", "Hair Thickness", Groups.HAIR)
        d("hairFineDetail", "Fine Hair Detail", Groups.HAIR, 0f, 100f)
        d("hairSeparation", "Hair Separation", Groups.HAIR, 0f, 100f)
        d("hairFlyaway", "Flyaway Hair", Groups.HAIR, 0f, 100f)
        d("hairVolume", "Hair Volume", Groups.HAIR)
        d("hairTexture", "Hair Texture", Groups.HAIR, 0f, 100f)
        d("hairSoftness", "Hair Softness", Groups.HAIR, 0f, 100f)
        d("hairSharpness", "Hair Sharpness", Groups.HAIR, 0f, 100f)
        d("hairHighlight", "Hair Highlight", Groups.HAIR)
        d("hairContrast", "Hair Contrast", Groups.HAIR)
        d("hairExposure", "Hair Exposure", Groups.HAIR)
        d("hairBlack", "Hair Black Level", Groups.HAIR)
        d("hairToneRecovery", "Hair Color Recovery", Groups.HAIR, 0f, 100f)
        d("hairSaturation", "Hair Saturation", Groups.HAIR)
        d("hairTemperature", "Hair Temperature", Groups.HAIR)
        d("hairEdge", "Hair Edge Refinement", Groups.HAIR, 0f, 100f)
        d("hairHairline", "Hairline Realism", Groups.HAIR, 0f, 100f)
        d("hairFeather", "Hair Mask Feather", Groups.HAIR, 0f, 100f)
    }

    private val index: Map<String, Int> = defs.withIndex().associate { it.value.key to it.index }
    val size: Int get() = defs.size

    fun idx(key: String): Int = index[key] ?: throw IllegalArgumentException("Unknown param: $key")
    fun def(key: String): ParamDef = defs[idx(key)]
    fun group(group: String): List<ParamDef> = defs.filter { it.group == group }
}

data class CurvePoint(val x: Float, val y: Float)

object CurveChannel {
    const val MASTER = 0
    const val RED = 1
    const val GREEN = 2
    const val BLUE = 3
    val labels = listOf("RGB", "Merah", "Hijau", "Biru")
}

fun identityCurve(): List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

/** Seluruh parameter edit. Immutable: setiap perubahan membuat salinan baru. */
class EditParams private constructor(
    val values: FloatArray,
    val curves: List<List<CurvePoint>>,
) {
    constructor() : this(
        FloatArray(Params.size) { Params.defs[it].default },
        List(4) { identityCurve() },
    )

    operator fun get(key: String): Float = values[Params.idx(key)]

    fun with(key: String, value: Float): EditParams {
        val def = Params.def(key)
        val v = values.copyOf()
        v[Params.idx(key)] = value.coerceIn(def.min, def.max)
        return EditParams(v, curves)
    }

    fun withAll(changes: Map<String, Float>): EditParams {
        val v = values.copyOf()
        for ((k, x) in changes) {
            val def = Params.def(k)
            v[Params.idx(k)] = x.coerceIn(def.min, def.max)
        }
        return EditParams(v, curves)
    }

    fun withCurve(channel: Int, points: List<CurvePoint>): EditParams {
        val c = curves.toMutableList()
        c[channel] = points.sortedBy { it.x }
        return EditParams(values, c)
    }

    fun curveIsIdentity(channel: Int): Boolean {
        val pts = curves[channel]
        if (pts.size != 2) return false
        return pts[0].x == 0f && pts[0].y == 0f && pts[1].x == 1f && pts[1].y == 1f
    }

    fun isIdentity(): Boolean {
        for (i in values.indices) if (values[i] != Params.defs[i].default) return false
        for (c in 0 until 4) if (!curveIsIdentity(c)) return false
        return true
    }

    fun sameAs(other: EditParams): Boolean {
        if (!values.contentEquals(other.values)) return false
        for (c in 0 until 4) if (curves[c] != other.curves[c]) return false
        return true
    }

    /** Skala intensitas 0..1 terhadap nilai default (dipakai slider intensitas preset). */
    fun scaled(t: Float): EditParams {
        val v = FloatArray(values.size) { i ->
            val def = Params.defs[i]
            // hue bukan "intensitas": biarkan, efeknya sudah diredam oleh parameter saturasi pasangannya
            if (def.key.endsWith("_hue")) values[i]
            else (def.default + (values[i] - def.default) * t).coerceIn(def.min, def.max)
        }
        val c = curves.map { pts -> pts.map { p -> CurvePoint(p.x, (p.x + (p.y - p.x) * t).coerceIn(0f, 1f)) } }
        return EditParams(v, c)
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        val vals = JSONObject()
        for (i in values.indices) {
            if (values[i] != Params.defs[i].default) vals.put(Params.defs[i].key, values[i].toDouble())
        }
        o.put("values", vals)
        val cs = JSONArray()
        for (c in curves) {
            val arr = JSONArray()
            for (p in c) arr.put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))
            cs.put(arr)
        }
        o.put("curves", cs)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): EditParams {
            if (o == null) return EditParams()
            val v = FloatArray(Params.size) { Params.defs[it].default }
            val vals = o.optJSONObject("values")
            if (vals != null) {
                val keys = vals.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val def = Params.defs.firstOrNull { it.key == k } ?: continue
                    v[Params.idx(k)] = vals.optDouble(k, def.default.toDouble()).toFloat().coerceIn(def.min, def.max)
                }
            }
            val cs = o.optJSONArray("curves")
            val curves = List(4) { ch ->
                val arr = cs?.optJSONArray(ch)
                if (arr == null || arr.length() < 2) identityCurve()
                else {
                    val pts = ArrayList<CurvePoint>()
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONArray(i) ?: continue
                        pts.add(CurvePoint(p.optDouble(0).toFloat().coerceIn(0f, 1f), p.optDouble(1).toFloat().coerceIn(0f, 1f)))
                    }
                    if (pts.size >= 2) pts.sortedBy { it.x } else identityCurve()
                }
            }
            return EditParams(v, curves)
        }
    }
}
