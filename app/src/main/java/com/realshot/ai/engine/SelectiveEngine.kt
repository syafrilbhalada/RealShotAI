package com.realshot.ai.engine

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Selective Editing: penyesuaian terpisah per area (face, skin, hair, eyes, lips, clothes, background).
 * Setiap area hanya memengaruhi piksel di dalam maskanya (campuran lembut di tepi), tanpa mengubah area lain.
 */
object SelectiveEngine {

    private val OPS = listOf("exp", "con", "hi", "sh", "sat", "tmp", "det")

    fun regionActive(p: EditParams, region: String): Boolean = OPS.any { p["sel_${region}_$it"] != 0f }

    fun activeRegions(p: EditParams): List<String> = SELECTIVE_REGIONS.filter { regionActive(p, it) }

    fun isActive(p: EditParams) = activeRegions(p).isNotEmpty()

    /** @param masks mask per area pada resolusi w*h; area tanpa mask dilewati. */
    fun apply(src: IntArray, w: Int, h: Int, p: EditParams, masks: Map<String, FloatArray>): IntArray {
        val regs = activeRegions(p).filter { masks[it] != null }
        val out = src.copyOf(w * h)
        if (regs.isEmpty()) return out
        val scale = max(w, h) / 1500f
        val halo = ceil(6f * scale).toInt() + 4
        val bandRows = max(64, (3_000_000L / w).toInt())
        var y = 0
        while (y < h) {
            val y1 = min(h, y + bandRows)
            val a = max(0, y - halo)
            val b = min(h, y1 + halo)
            val slice = src.copyOfRange(a * w, b * w)
            val ms = regs.associateWith { masks[it]!!.copyOfRange(a * w, b * w) }
            val res = core(slice, w, b - a, p, regs, ms, scale)
            System.arraycopy(res, (y - a) * w, out, y * w, (y1 - y) * w)
            y = y1
        }
        return out
    }

    private fun core(px: IntArray, w: Int, h: Int, p: EditParams, regs: List<String>, masks: Map<String, FloatArray>, scale: Float): IntArray {
        val n = w * h
        val needDetail = regs.any { p["sel_${it}_det"] != 0f }
        val lum = FloatArray(n) { val c = px[it]; (0.2126f * ((c shr 16) and 255) + 0.7152f * ((c shr 8) and 255) + 0.0722f * (c and 255)) / 255f }
        val blur = if (needDetail) gaussBlur(lum, w, h, max(0.8f, 1.2f * scale)) else lum
        val out = IntArray(n)
        parallelRows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val c = px[i]
                var r = ((c shr 16) and 255) / 255f
                var g = ((c shr 8) and 255) / 255f
                var b = (c and 255) / 255f
                var touched = false
                for (reg in regs) {
                    val m = masks[reg]!![i]
                    if (m < 0.004f) continue
                    touched = true
                    val e = p["sel_${reg}_exp"] / 100f
                    val con = p["sel_${reg}_con"] / 100f
                    val hi = p["sel_${reg}_hi"] / 100f
                    val sh = p["sel_${reg}_sh"] / 100f
                    val sat = p["sel_${reg}_sat"] / 100f
                    val tmp = p["sel_${reg}_tmp"] / 100f
                    val det = p["sel_${reg}_det"] / 100f
                    val l0 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    var nr = r; var ng = g; var nb = b
                    if (e != 0f) { val gain = 2f.pow(e * 1.5f / 2.2f); nr *= gain; ng *= gain; nb *= gain }
                    var dl = 0f
                    dl += con * 0.6f * (l0 * l0 * (3f - 2f * l0) - l0)
                    dl += hi * 0.4f * smoothstep(0.5f, 1f, l0) * (l0 - 0.5f)
                    dl += sh * 0.4f * (1f - smoothstep(0f, 0.5f, l0)) * (0.5f - l0)
                    if (det != 0f) {
                        val d = l0 - blur[i]
                        val cored = if (det > 0f) d * smoothstep(0.003f, 0.02f, kotlin.math.abs(d)) else d
                        dl += det * 0.9f * cored
                    }
                    nr += dl; ng += dl; nb += dl
                    if (sat != 0f) {
                        val l1 = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
                        val k = 1f + sat * 0.8f
                        nr = l1 + (nr - l1) * k; ng = l1 + (ng - l1) * k; nb = l1 + (nb - l1) * k
                    }
                    if (tmp != 0f) { nr *= 1f + tmp * 0.10f; nb *= 1f - tmp * 0.10f }
                    r += (nr.coerceIn(0f, 1f) - r) * m
                    g += (ng.coerceIn(0f, 1f) - g) * m
                    b += (nb.coerceIn(0f, 1f) - b) * m
                }
                out[i] = if (!touched) c else (0xFF shl 24) or
                    ((r.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or
                    ((g.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or
                    (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            }
        }
        return out
    }
}
