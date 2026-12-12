package com.realshot.ai.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Konteks per-gambar untuk rendering.
 * @param skinMask mask kulit 0..1 pada resolusi render (w*h) atau null jika tidak ada.
 * @param faceWidthPx lebar wajah dominan (piksel, pada resolusi render) untuk menskala pori-pori; 0 jika tidak ada.
 */
class RenderContext(
    val skinMask: FloatArray?,
    val faceWidthPx: Float,
    val seed: Int = 20240611,
)

/**
 * Pipeline non-destruktif: input ARGB asli + EditParams -> output ARGB baru.
 * Seluruh radius spasial diskalakan terhadap sisi terpanjang (referensi 1500 px) sehingga
 * tampilan preview resolusi rendah konsisten dengan hasil export resolusi penuh.
 */
object ImageProcessor {
    /** Batas piksel per band; dapat diubah pada test. */
    @JvmField
    var bandPixels: Long = 3_000_000L

    fun render(src: IntArray, w: Int, h: Int, p: EditParams, ctx: RenderContext): IntArray {
        require(src.size >= w * h) { "buffer terlalu kecil" }
        if (p.isIdentity()) return src.copyOf(w * h)
        val cfg = Cfg(p, w, h)
        val low = LowPlanes.build(src, w, h, cfg)
        val tone = buildTone(cfg, p)
        val out = IntArray(w * h)
        if (w.toLong() * h <= bandPixels) {
            processBand(src, w, h, 0, w, h, cfg, ctx, low, tone, ctx.skinMask, out, 0, h)
            return out
        }
        val halo = ceil(26f * cfg.scale).toInt() + 8
        val bandRows = max(64, (bandPixels / w).toInt())
        var y = 0
        while (y < h) {
            val y1 = min(h, y + bandRows)
            val a = max(0, y - halo)
            val b = min(h, y1 + halo)
            val slice = src.copyOfRange(a * w, b * w)
            val maskSlice = ctx.skinMask?.copyOfRange(a * w, b * w)
            processBand(slice, w, b - a, a, w, h, cfg, ctx, low, tone, maskSlice, out, y - a, y1 - a)
            y = y1
        }
        return out
    }

    // ------------------------------------------------------------------ konfigurasi

    private class Cfg(p: EditParams, val fullW: Int, val fullH: Int) {
        val scale = max(fullW, fullH) / 1500f
        val ev = p["exposure"] / 100f * 2.5f
        val brightness = p["brightness"] / 100f
        val contrast = (p["contrast"] + 0.6f * p["lensContrast"]) / 100f
        val shadows = (p["shadows"] + 0.6f * p["dynamicRange"]) / 100f
        val highlights = (p["highlights"] - 0.5f * p["dynamicRange"]) / 100f
        val whites = p["whites"] / 100f
        val blacks = p["blacks"] / 100f
        val lightBalance = p["lightBalance"] / 100f
        val dehaze = p["dehaze"] / 100f
        val temp = p["temperature"] / 100f
        val tint = p["tint"] / 100f
        val sat = p["saturation"] / 100f
        val vib = p["vibrance"] / 100f
        val texture = p["texture"] / 100f
        val clarity = p["clarity"] / 100f
        val sharp = p["sharpness"] / 100f
        val micro = p["microContrast"] / 100f
        val detailRec = p["detailRecovery"] / 100f
        val edge = p["edgeDetail"] / 100f
        val nr = p["noiseReduction"] / 100f
        val grain = p["grain"] / 100f
        val grainSize = p["grainSize"] / 100f
        val sensor = p["sensorNoise"] / 100f
        val vignette = p["vignette"] / 100f
        val fade = p["fade"] / 100f
        val rolloff = p["highlightRolloff"] / 100f
        val shadowFalloff = p["shadowFalloff"] / 100f
        val ca = p["chromaticAberration"] / 100f

        val skin = p["skinStrength"] / 100f
        val skinTexture = p["skinTexture"] / 100f
        val skinDeplastic = p["skinDeplastic"] / 100f
        val skinColor = p["skinColor"] / 100f
        val skinHighlight = p["skinHighlight"] / 100f

        val cb = FloatArray(9)
        val cbActive: Boolean
        val cgOff = FloatArray(9)
        val cgLum = FloatArray(3)
        val spOff = FloatArray(6)
        val spBalance = p["sp_balance"] / 100f
        val gradeActive: Boolean
        val splitActive: Boolean

        val hslH = FloatArray(8)
        val hslS = FloatArray(8)
        val hslL = FloatArray(8)
        val hslActive: Boolean

        val needTone = ev != 0f || shadows != 0f || highlights != 0f || lightBalance != 0f

        init {
            var any = false
            val rk = listOf("sh", "mid", "hi")
            for (i in 0 until 3) {
                cb[i * 3] = p["cb_${rk[i]}_cr"] / 100f
                cb[i * 3 + 1] = p["cb_${rk[i]}_mg"] / 100f
                cb[i * 3 + 2] = p["cb_${rk[i]}_yb"] / 100f
                if (cb[i * 3] != 0f || cb[i * 3 + 1] != 0f || cb[i * 3 + 2] != 0f) any = true
            }
            cbActive = any
            var g = false
            for (i in 0 until 3) {
                val sat = p["cg_${rk[i]}_sat"] / 100f
                val lum = p["cg_${rk[i]}_lum"] / 100f
                val tint = hueTint(p["cg_${rk[i]}_hue"], sat)
                cgOff[i * 3] = tint[0]; cgOff[i * 3 + 1] = tint[1]; cgOff[i * 3 + 2] = tint[2]
                cgLum[i] = lum
                if (sat != 0f || lum != 0f) g = true
            }
            gradeActive = g
            val sh = hueTint(p["sp_sh_hue"], p["sp_sh_sat"] / 100f)
            val hi = hueTint(p["sp_hi_hue"], p["sp_hi_sat"] / 100f)
            for (i in 0 until 3) { spOff[i] = sh[i]; spOff[3 + i] = hi[i] }
            splitActive = p["sp_sh_sat"] > 0f || p["sp_hi_sat"] > 0f
            var hs = false
            for (i in 0 until 8) {
                hslH[i] = p["hsl_${HSL_BANDS[i]}_h"] / 100f
                hslS[i] = p["hsl_${HSL_BANDS[i]}_s"] / 100f
                hslL[i] = p["hsl_${HSL_BANDS[i]}_l"] / 100f
                if (hslH[i] != 0f || hslS[i] != 0f || hslL[i] != 0f) hs = true
            }
            hslActive = hs
        }
    }

    /** Offset RGB zero-mean untuk tint dengan hue [deg] dan kekuatan [sat]. */
    private fun hueTint(hue: Float, sat: Float): FloatArray {
        if (sat <= 0f) return floatArrayOf(0f, 0f, 0f)
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val i = floor(h).toInt()
        val f = h - i
        val r: Float; val g: Float; val b: Float
        when (i % 6) {
            0 -> { r = 1f; g = f; b = 0f }
            1 -> { r = 1f - f; g = 1f; b = 0f }
            2 -> { r = 0f; g = 1f; b = f }
            3 -> { r = 0f; g = 1f - f; b = 1f }
            4 -> { r = f; g = 0f; b = 1f }
            else -> { r = 1f; g = 0f; b = 1f - f }
        }
        val m = (r + g + b) / 3f
        val k = sat * 0.3f
        return floatArrayOf((r - m) * k, (g - m) * k, (b - m) * k)
    }

    // ------------------------------------------------------------------ bidang resolusi rendah global

    private class LowPlanes(
        val lw: Int, val lh: Int,
        val clarity: FloatArray, val wide: FloatArray, val minBlur: FloatArray, val airlight: Float,
    ) {
        companion object {
            fun build(src: IntArray, w: Int, h: Int, cfg: Cfg): LowPlanes {
                val f = max(1, max(w, h) / 256)
                val lr = buildLowRes(src, w, h, f)
                val clarity = gaussBlur(lr.lum, lr.w, lr.h, max(0.6f, 18f * cfg.scale / f))
                val wide = gaussBlur(lr.lum, lr.w, lr.h, max(1f, 60f * cfg.scale / f))
                val minB = gaussBlur(lr.minCh, lr.w, lr.h, max(0.8f, 12f * cfg.scale / f))
                val sorted = lr.minCh.sortedDescending()
                val top = max(1, sorted.size / 100)
                var s = 0f
                for (i in 0 until top) s += sorted[i]
                val air = (s / top).coerceIn(0.55f, 0.97f)
                return LowPlanes(lr.w, lr.h, clarity, wide, minB, air)
            }
        }
    }

    // ------------------------------------------------------------------ LUT tonal

    private class Tone(val r: FloatArray, val g: FloatArray, val b: FloatArray)

    private const val LUT_N = 1024

    private fun buildTone(cfg: Cfg, p: EditParams): Tone {
        val master = Curves.buildLut(p.curves[CurveChannel.MASTER], LUT_N)
        val cr = Curves.buildLut(p.curves[CurveChannel.RED], LUT_N)
        val cg = Curves.buildLut(p.curves[CurveChannel.GREEN], LUT_N)
        val cbl = Curves.buildLut(p.curves[CurveChannel.BLUE], LUT_N)
        val r = FloatArray(LUT_N)
        val g = FloatArray(LUT_N)
        val b = FloatArray(LUT_N)
        val blackPt = -cfg.blacks * 0.10f
        val whitePt = 1f - cfg.whites * 0.12f
        val gammaExp = 2f.pow(-cfg.brightness * 0.6f)
        val knee = 1f - 0.40f * cfg.rolloff
        val yMax = knee + 0.5f * (1f - knee)
        for (i in 0 until LUT_N) {
            var v = i / (LUT_N - 1f)
            v = clamp01((v - blackPt) / (whitePt - blackPt))
            if (cfg.brightness != 0f) v = v.pow(gammaExp)
            if (cfg.shadowFalloff != 0f) v = v.pow(1f + 0.35f * cfg.shadowFalloff * (1f - v))
            val c = cfg.contrast
            if (c > 0f) {
                val s = v * v * (3f - 2f * v)
                v = lerp(v, s, c * 0.9f)
            } else if (c < 0f) {
                v = 0.5f + (v - 0.5f) * (1f + c * 0.6f)
            }
            if (cfg.rolloff > 0f) {
                v = if (v > knee) {
                    val t = (v - knee) / (1f - knee)
                    (knee + (1f - knee) * (t - t * t / 2f)) / yMax
                } else v / yMax
            }
            if (cfg.fade > 0f) v = cfg.fade * 0.15f + v * (1f - cfg.fade * 0.15f)
            v = clamp01(v)
            val m = lutAt(master, v)
            r[i] = lutAt(cr, m)
            g[i] = lutAt(cg, m)
            b[i] = lutAt(cbl, m)
        }
        return Tone(r, g, b)
    }

    private fun lutAt(lut: FloatArray, v: Float): Float {
        val f = clamp01(v) * (LUT_N - 1)
        val i = f.toInt()
        if (i >= LUT_N - 1) return lut[LUT_N - 1]
        val t = f - i
        return lut[i] + (lut[i + 1] - lut[i]) * t
    }

    // sRGB gamma <-> linear (LUT)
    private val DEC = FloatArray(1025) { i ->
        val c = i / 1024f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }
    private val ENC = FloatArray(4097) { i ->
        val l = i / 1024f // domain 0..4
        if (l <= 0.0031308f) l * 12.92f else 1.055f * l.pow(1f / 2.4f) - 0.055f
    }

    private fun decode(c: Float): Float {
        val f = clamp01(c) * 1024f
        val i = f.toInt()
        if (i >= 1024) return DEC[1024]
        return DEC[i] + (DEC[i + 1] - DEC[i]) * (f - i)
    }

    private fun encode(l: Float): Float {
        val f = (if (l < 0f) 0f else if (l > 3.99f) 3.99f else l) * 1024f
        val i = f.toInt()
        return ENC[i] + (ENC[i + 1] - ENC[i]) * (f - i)
    }

    // ------------------------------------------------------------------ HSL

    private val bandW: Array<FloatArray> = Array(8) { k ->
        FloatArray(361) { deg ->
            var d = abs(deg - HSL_BAND_HUES[k])
            if (d > 180f) d = 360f - d
            max(0f, 1f - d / 55f)
        }
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) * 0.5f
        var h = 0f
        var s = 0f
        val d = mx - mn
        if (d > 1e-6f) {
            s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
            h = when {
                mx == r -> (g - b) / d + (if (g < b) 6f else 0f)
                mx == g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
        }
        out[0] = h; out[1] = s; out[2] = l
    }

    private fun hue2rgb(p: Float, q: Float, t0: Float): Float {
        var t = t0
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    private fun hslToRgb(h: Float, s: Float, l: Float, out: FloatArray) {
        if (s <= 1e-6f) { out[0] = l; out[1] = l; out[2] = l; return }
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        val hk = (((h % 360f) + 360f) % 360f) / 360f
        out[0] = hue2rgb(p, q, hk + 1f / 3f)
        out[1] = hue2rgb(p, q, hk)
        out[2] = hue2rgb(p, q, hk - 1f / 3f)
    }

    // ------------------------------------------------------------------ proses band

    private fun processBand(
        px: IntArray, w: Int, bh: Int, gy0: Int, fullW: Int, fullH: Int,
        cfg: Cfg, ctx: RenderContext, low: LowPlanes, tone: Tone, mask: FloatArray?,
        out: IntArray, intStart: Int, intEnd: Int,
    ) {
        val n = w * bh
        val scale = cfg.scale
        val seed = ctx.seed

        val yl = FloatArray(n)
        parallelRows(bh) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val p = px[i]
                yl[i] = (0.2126f * ((p shr 16) and 255) + 0.7152f * ((p shr 8) and 255) + 0.0722f * (p and 255)) / 255f
            }
        }

        val skinOn = mask != null && cfg.skin > 0f &&
            (cfg.skinTexture > 0f || cfg.skinDeplastic > 0f || cfg.skinColor > 0f || cfg.skinHighlight > 0f)
        val skinDetail = skinOn && (cfg.skinTexture > 0f || cfg.skinDeplastic > 0f)

        val needYb1 = cfg.sharp != 0f || cfg.edge != 0f || cfg.nr > 0f || skinDetail
        val needYb3 = cfg.texture != 0f || cfg.detailRec != 0f || (skinDetail && cfg.skinTexture > 0f)
        val yb1 = if (needYb1) gaussBlur(yl, w, bh, max(0.6f, 0.8f * scale)) else null
        val yb3 = if (needYb3) gaussBlur(yl, w, bh, 2.5f * scale) else null
        val yb6 = if (cfg.micro != 0f) gaussBlur(yl, w, bh, 6f * scale) else null

        val nrPlanes: Array<FloatArray>? = if (cfg.nr > 0f) {
            val rr = FloatArray(n)
            val gg = FloatArray(n)
            val bb = FloatArray(n)
            for (i in 0 until n) {
                val p = px[i]
                rr[i] = ((p shr 16) and 255) / 255f
                gg[i] = ((p shr 8) and 255) / 255f
                bb[i] = (p and 255) / 255f
            }
            val s = 1.3f * scale
            arrayOf(gaussBlur(rr, w, bh, s), gaussBlur(gg, w, bh, s), gaussBlur(bb, w, bh, s))
        } else null

        // --- kulit: energi detail lokal & pori-pori
        val cell = max(2f, if (ctx.faceWidthPx > 0f) ctx.faceWidthPx / 55f else 4f * scale)
        val localE: FloatArray? = if (skinDetail && yb1 != null) {
            val hf = FloatArray(n) { abs(yl[it] - yb1[it]) }
            gaussBlur(hf, w, bh, 5f * scale)
        } else null
        val pores: FloatArray? = if (skinDetail && cfg.skinDeplastic > 0f && mask != null) {
            buildPores(w, bh, gy0, cell, mask, seed)
        } else null

        val ca = cfg.ca
        val caMax = 1.8f * scale * ca
        val cxg = fullW / 2f
        val cyg = fullH / 2f
        val dMaxInv = 1f / sqrt(cxg * cxg + cyg * cyg)

        val nrW = cfg.nr
        val sensor = cfg.sensor
        val grain = cfg.grain
        val noiseActive = sensor > 0f || grain > 0f
        val gScale = (0.8f + 1.6f * cfg.grainSize) * scale
        val sScale = 0.9f * scale

        val wbR = 1f + 0.25f * cfg.temp - 0.04f * cfg.tint
        val wbB = 1f - 0.25f * cfg.temp - 0.04f * cfg.tint
        val wbG = 1f - 0.12f * cfg.tint
        val needWb = cfg.temp != 0f || cfg.tint != 0f
        val expMul = 2f.pow(cfg.ev)
        val needLin = needWb || cfg.ev != 0f
        val dehazeAmt = cfg.dehaze
        val air = low.airlight

        val hasDetail = cfg.sharp != 0f || cfg.texture != 0f || cfg.micro != 0f || cfg.clarity != 0f ||
            cfg.detailRec != 0f || cfg.edge != 0f || skinDetail

        val hasSat = cfg.sat != 0f || cfg.vib != 0f
        val vigOn = cfg.vignette != 0f

        parallelRows2(intStart, intEnd) { y0, y1 ->
            val hsl = FloatArray(3)
            val rgb = FloatArray(3)
            for (y in y0 until y1) {
                val gy = gy0 + y
                for (x in 0 until w) {
                    val i = y * w + x
                    val p = px[i]
                    val a = p ushr 24
                    var r = ((p shr 16) and 255) / 255f
                    var g = ((p shr 8) and 255) / 255f
                    var b = (p and 255) / 255f
                    val m = if (mask != null) mask[i] else 0f

                    // aberasi kromatik optik (subtle)
                    if (ca > 0f) {
                        val dx = x - cxg
                        val dy = gy - cyg
                        val d = sqrt(dx * dx + dy * dy) * dMaxInv
                        val sh = caMax * d * d
                        val ux = if (d > 1e-5f) dx / (d / dMaxInv) else 0f
                        val uy = if (d > 1e-5f) dy / (d / dMaxInv) else 0f
                        r = sampleCh(px, w, bh, x + ux * sh, y + uy * sh, 16, r)
                        b = sampleCh(px, w, bh, x - ux * sh, y - uy * sh, 0, b)
                    }

                    // noise reduction (edge-aware)
                    if (nrW > 0f && nrPlanes != null && yb1 != null) {
                        val e = abs(yl[i] - yb1[i])
                        val wgt = nrW * (1f - smoothstep(0.012f, 0.07f, e))
                        r = lerp(r, nrPlanes[0][i], wgt)
                        g = lerp(g, nrPlanes[1][i], wgt)
                        b = lerp(b, nrPlanes[2][i], wgt)
                    }

                    // detail (luminance-only)
                    if (hasDetail) {
                        val yv = yl[i]
                        val mid = 1f - (2f * yv - 1f).let { it * it * it * it }
                        var dy = 0f
                        if (yb1 != null) {
                            val d = yv - yb1[i]
                            if (cfg.sharp != 0f) {
                                val ad = abs(d) - 0.004f
                                if (ad > 0f) dy += cfg.sharp * 1.4f * sign(d) * ad
                            }
                            if (cfg.edge != 0f) dy += cfg.edge * d * smoothstep(0.01f, 0.08f, abs(d))
                        }
                        if (yb3 != null) {
                            val d3 = yv - yb3[i]
                            if (cfg.texture != 0f) dy += cfg.texture * d3 * mid
                            if (cfg.detailRec != 0f) dy += cfg.detailRec * 0.8f * d3 * (1f - mid)
                        }
                        if (yb6 != null) dy += cfg.micro * 0.9f * (yv - yb6[i]) * mid
                        if (cfg.clarity != 0f) {
                            val yLow = sampleLow(low.clarity, low.lw, low.lh, x.toFloat(), gy.toFloat(), fullW, fullH)
                            dy += cfg.clarity * 0.55f * (yv - yLow).coerceIn(-0.2f, 0.2f) * mid
                        }
                        if (skinDetail && m > 0.02f && localE != null && yb1 != null) {
                            val wSkin = m * cfg.skin
                            val smooth = clamp01(1f - localE[i] / 0.010f)
                            val midS = clamp01(1f - abs(2f * yv - 1f).let { it * it })
                            if (cfg.skinTexture > 0f && yb3 != null) {
                                dy += wSkin * cfg.skinTexture * 0.7f * (yv - yb3[i]).coerceIn(-0.05f, 0.05f)
                            }
                            if (cfg.skinDeplastic > 0f) {
                                val gx = x.toFloat()
                                val gyf = gy.toFloat()
                                val f1 = max(1f, 1.2f * scale)
                                val f2 = f1 * 2.2f
                                val fine = 0.6f * valueNoise(gx / f1, gyf / f1, seed + 11) +
                                    0.4f * valueNoise(gx / f2, gyf / f2, seed + 12)
                                val poreV = if (pores != null) pores[i] else 0f
                                val amp = wSkin * cfg.skinDeplastic * smooth * midS
                                dy += amp * (0.018f * fine - 0.045f * poreV)
                            }
                        }
                        dy = dy.coerceIn(-0.14f, 0.14f)
                        r += dy; g += dy; b += dy
                        r = clamp01(r); g = clamp01(g); b = clamp01(b)
                    }

                    // dehaze (gamma domain, model atmosferik sederhana)
                    if (dehazeAmt != 0f) {
                        if (dehazeAmt > 0f) {
                            val mn = sampleLow(low.minBlur, low.lw, low.lh, x.toFloat(), gy.toFloat(), fullW, fullH)
                            val t = (1f - 0.85f * dehazeAmt * (mn / air)).coerceIn(0.3f, 1f)
                            r = clamp01((r - air) / t + air); g = clamp01((g - air) / t + air); b = clamp01((b - air) / t + air)
                        } else {
                            val k = -dehazeAmt * 0.45f
                            r = lerp(r, air, k); g = lerp(g, air, k); b = lerp(b, air, k)
                        }
                    }

                    // white balance & exposure dalam linear
                    if (needLin) {
                        var lr = decode(r)
                        var lg = decode(g)
                        var lb = decode(b)
                        if (needWb) { lr *= wbR; lg *= wbG; lb *= wbB }
                        lr *= expMul; lg *= expMul; lb *= expMul
                        r = encode(lr); g = encode(lg); b = encode(lb)
                        r = clamp01(r); g = clamp01(g); b = clamp01(b)
                    }

                    // shadows / highlights / light balance (menjaga warna)
                    if (cfg.shadows != 0f || cfg.highlights != 0f || cfg.lightBalance != 0f) {
                        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        var dl = 0f
                        if (cfg.shadows != 0f) {
                            val aa = 1f - l
                            dl += cfg.shadows * 0.35f * aa * aa * (0.35f + 0.65f * smoothstep(0f, 0.25f, l))
                        }
                        if (cfg.highlights != 0f) dl += cfg.highlights * 0.35f * l * l
                        if (cfg.lightBalance != 0f) {
                            val yw = sampleLow(low.wide, low.lw, low.lh, x.toFloat(), gy.toFloat(), fullW, fullH)
                            dl += cfg.lightBalance * 0.30f * (0.5f - yw)
                        }
                        val f = dl / (l + 0.03f)
                        r = clamp01(r + (r + 0.03f) * f)
                        g = clamp01(g + (g + 0.03f) * f)
                        b = clamp01(b + (b + 0.03f) * f)
                    }

                    // tone LUT (levels, brightness, contrast, roll-off, fade, curves)
                    r = lutAt(tone.r, r); g = lutAt(tone.g, g); b = lutAt(tone.b, b)

                    // HSL per-band
                    if (cfg.hslActive) {
                        rgbToHsl(r, g, b, hsl)
                        val hDeg = hsl[0].toInt().coerceIn(0, 360)
                        var dh = 0f; var ds = 0f; var dL = 0f; var wsum = 0f
                        for (k in 0 until 8) wsum += bandW[k][hDeg]
                        val norm = if (wsum > 1f) 1f / wsum else 1f
                        for (k in 0 until 8) {
                            val wk = bandW[k][hDeg] * norm
                            if (wk <= 0f) continue
                            dh += wk * cfg.hslH[k]; ds += wk * cfg.hslS[k]; dL += wk * cfg.hslL[k]
                        }
                        val sFade = smoothstep(0.02f, 0.15f, hsl[1])
                        val nh = hsl[0] + dh * 30f * sFade
                        val ns = clamp01(hsl[1] * (1f + ds * sFade))
                        val nl = clamp01(hsl[2] + dL * 0.25f * sFade * (if (dL > 0f) (1f - hsl[2]) else hsl[2]) * 2f)
                        hslToRgb(nh, ns, nl, rgb)
                        r = rgb[0]; g = rgb[1]; b = rgb[2]
                    }

                    // saturation & vibrance
                    if (hasSat) {
                        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val mx = max(r, max(g, b))
                        val mn = min(r, min(g, b))
                        val sm = if (mx > 1e-4f) (mx - mn) / mx else 0f
                        var k = 1f + cfg.sat
                        if (cfg.vib != 0f) {
                            var protect = 1f
                            if (r > g && g > b) {
                                val ratio = (g - b) / (r - b + 1e-4f)
                                if (ratio > 0.1f && ratio < 0.7f) protect = 0.5f
                            }
                            k += cfg.vib * (0.2f + 0.8f * (1f - sm)) * protect
                        }
                        if (k < 0f) k = 0f
                        r = clamp01(l + (r - l) * k); g = clamp01(l + (g - l) * k); b = clamp01(l + (b - l) * k)
                    }

                    // color balance, color grading, split toning
                    if (cfg.cbActive || cfg.gradeActive || cfg.splitActive) {
                        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val shW = 1f - smoothstep(0f, 0.55f, l)
                        val hiW = smoothstep(0.45f, 1f, l)
                        val midW = max(0f, 1f - shW - hiW)
                        if (cfg.cbActive) {
                            val ar = shW * cfg.cb[0] + midW * cfg.cb[3] + hiW * cfg.cb[6]
                            val ag = shW * cfg.cb[1] + midW * cfg.cb[4] + hiW * cfg.cb[7]
                            val ab = shW * cfg.cb[2] + midW * cfg.cb[5] + hiW * cfg.cb[8]
                            r += 0.12f * (ar - 0.5f * ag - 0.5f * ab)
                            g += 0.12f * (ag - 0.5f * ar - 0.5f * ab)
                            b += 0.12f * (ab - 0.5f * ar - 0.5f * ag)
                        }
                        if (cfg.gradeActive) {
                            r += shW * cfg.cgOff[0] + midW * cfg.cgOff[3] + hiW * cfg.cgOff[6]
                            g += shW * cfg.cgOff[1] + midW * cfg.cgOff[4] + hiW * cfg.cgOff[7]
                            b += shW * cfg.cgOff[2] + midW * cfg.cgOff[5] + hiW * cfg.cgOff[8]
                            val dl = 0.15f * (shW * cfg.cgLum[0] + midW * cfg.cgLum[1] + hiW * cfg.cgLum[2])
                            r += dl; g += dl; b += dl
                        }
                        if (cfg.splitActive) {
                            val t = 0.5f + cfg.spBalance * 0.25f
                            val sS = 1f - smoothstep(t - 0.5f, t + 0.05f, l)
                            val sH = smoothstep(t - 0.05f, t + 0.5f, l)
                            r += sS * cfg.spOff[0] + sH * cfg.spOff[3]
                            g += sS * cfg.spOff[1] + sH * cfg.spOff[4]
                            b += sS * cfg.spOff[2] + sH * cfg.spOff[5]
                        }
                        r = clamp01(r); g = clamp01(g); b = clamp01(b)
                    }

                    // koreksi warna & highlight kulit
                    if (skinOn && m > 0.02f && (cfg.skinColor > 0f || cfg.skinHighlight > 0f)) {
                        val wS = m * cfg.skin
                        rgbToHsl(r, g, b, hsl)
                        var h = hsl[0]
                        var s = hsl[1]
                        var l = hsl[2]
                        if (cfg.skinColor > 0f) {
                            val k = cfg.skinColor * wS
                            var hh = if (h > 180f) h - 360f else h
                            if (hh > 32f) hh -= min(8f, (hh - 32f) * 0.5f) * k
                            else if (hh < 8f && hh > -60f) hh += min(8f, (8f - hh) * 0.45f) * k
                            h = hh
                            if (s > 0.62f) s -= (s - 0.62f) * 0.5f * k
                            else if (s < 0.18f && l > 0.15f && l < 0.9f) s += (0.18f - s) * 0.5f * k
                        }
                        if (cfg.skinHighlight > 0f && l > 0.62f) {
                            val k = cfg.skinHighlight * wS
                            val ex = (l - 0.62f) / 0.38f
                            l -= k * 0.12f * ex
                            s = clamp01(s + k * 0.08f * ex * (1f - s))
                        }
                        hslToRgb(h, clamp01(s), clamp01(l), rgb)
                        r = rgb[0]; g = rgb[1]; b = rgb[2]
                    }

                    // vignette
                    if (vigOn) {
                        val dx = (x - cxg) / cxg
                        val dy = (gy - cyg) / cyg
                        val d = sqrt(dx * dx + dy * dy) * 0.7071f
                        val f = smoothstep(0.35f, 1f, d)
                        val v = if (cfg.vignette > 0f) 1f - cfg.vignette * 0.6f * f * sqrt(f)
                        else 1f - cfg.vignette * 0.5f * f
                        r *= v; g *= v; b *= v
                        if (v > 1f) { r = min(1f, r); g = min(1f, g); b = min(1f, b) }
                    }

                    // sensor noise (bergantung sinyal) + grain
                    if (noiseActive) {
                        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val gx = x.toFloat()
                        val gyf = gy.toFloat()
                        var nl = 0f
                        var nc = 0f
                        var nb = 0f
                        if (sensor > 0f) {
                            val sig = sensor * (0.010f + 0.030f * (1f - l) * (1f - l))
                            val sx = gx / sScale
                            val sy = gyf / sScale
                            nl += sig * (0.6f * valueNoise(sx, sy, seed + 21) + 0.4f * valueNoise(sx * 0.5f, sy * 0.5f, seed + 22))
                            nc = sig * 0.45f * valueNoise(sx, sy, seed + 23)
                            nb = sig * 0.45f * valueNoise(sx, sy, seed + 24)
                        }
                        if (grain > 0f) {
                            val gxx = gx / gScale
                            val gyy = gyf / gScale
                            val mid = 0.35f + 0.65f * (1f - (2f * l - 1f) * (2f * l - 1f))
                            nl += grain * 0.055f * mid * (0.65f * valueNoise(gxx, gyy, seed + 31) + 0.35f * valueNoise(gxx * 0.5f, gyy * 0.5f, seed + 32))
                        }
                        r = clamp01(r + nl + nc)
                        g = clamp01(g + nl)
                        b = clamp01(b + nl + nb)
                    }

                    val ro = (clamp01(r) * 255f + 0.5f).toInt()
                    val go = (clamp01(g) * 255f + 0.5f).toInt()
                    val bo = (clamp01(b) * 255f + 0.5f).toInt()
                    out[(gy0 + y) * fullW + x] = (a shl 24) or (ro shl 16) or (go shl 8) or bo
                }
            }
        }
    }

    /** Sampling bilinear satu kanal (shift = 16 R, 0 B) dari buffer band. */
    private fun sampleCh(px: IntArray, w: Int, h: Int, fx: Float, fy: Float, shift: Int, fallback: Float): Float {
        if (fx < 0f || fy < 0f || fx > w - 1f || fy > h - 1f) {
            val cx = fx.coerceIn(0f, w - 1f)
            val cy = fy.coerceIn(0f, h - 1f)
            return sampleCh(px, w, h, cx, cy, shift, fallback)
        }
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val a = ((px[y0 * w + x0] shr shift) and 255)
        val b = ((px[y0 * w + x1] shr shift) and 255)
        val c = ((px[y1 * w + x0] shr shift) and 255)
        val d = ((px[y1 * w + x1] shr shift) and 255)
        val top = a + (b - a) * tx
        val bot = c + (d - c) * tx
        return (top + (bot - top) * ty) / 255f
    }

    /** Bidang pori-pori: dip gaussian pada titik jitter acak; non-periodik, hanya di dalam mask kulit. */
    private fun buildPores(w: Int, bh: Int, gy0: Int, cell: Float, mask: FloatArray, seed: Int): FloatArray {
        val pores = FloatArray(w * bh)
        val cxEnd = ceil(w / cell).toInt() + 1
        val cyStart = floor(gy0 / cell).toInt() - 1
        val cyEnd = ceil((gy0 + bh) / cell).toInt() + 1
        for (cy in cyStart..cyEnd) {
            for (cx in -1..cxEnd) {
                val density = 0.50f + 0.25f * (valueNoise(cx / 9f, cy / 9f, seed + 41) * 0.5f + 0.5f)
                if (hash01(cx, cy, seed) > density) continue
                val px = (cx + hash01(cx, cy, seed + 1)) * cell
                val py = (cy + hash01(cx, cy, seed + 2)) * cell
                val ly = py - gy0
                val ix = px.toInt()
                val iy = ly.toInt()
                if (ix < 0 || ix >= w || iy < 0 || iy >= bh) continue
                val mv = mask[iy * w + ix]
                if (mv < 0.25f) continue
                val depth = (0.5f + 0.5f * hash01(cx, cy, seed + 3)) * mv
                val rad = cell * (0.20f + 0.18f * hash01(cx, cy, seed + 4))
                val sig2 = 2f * rad * rad * 0.5f
                val reach = ceil(rad * 2f).toInt() + 1
                for (yy in (iy - reach)..(iy + reach)) {
                    if (yy < 0 || yy >= bh) continue
                    for (xx in (ix - reach)..(ix + reach)) {
                        if (xx < 0 || xx >= w) continue
                        val dx = xx + 0.5f - px
                        val dy = yy + 0.5f - ly
                        val v = depth * exp(-(dx * dx + dy * dy) / sig2)
                        val idx = yy * w + xx
                        pores[idx] = min(1f, pores[idx] + v)
                    }
                }
            }
        }
        return pores
    }
}

/** Seperti parallelRows tetapi untuk rentang [start,end). */
inline fun parallelRows2(start: Int, end: Int, crossinline body: (Int, Int) -> Unit) {
    val count = end - start
    if (count <= 0) return
    parallelRows(count) { a, b -> body(start + a, start + b) }
}
