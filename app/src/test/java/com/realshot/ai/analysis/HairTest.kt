package com.realshot.ai.analysis

import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.HairEngine
import com.realshot.ai.engine.hash01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HairTest {
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private val W = 300
    private val H = 400

    /** Latar abu terang; elips wajah (kulit); "rambut" cokelat tua di atas & samping wajah, dengan garis helai halus bila [strands]. */
    private fun scene(strands: Boolean): Triple<IntArray, FaceRegion, Float> {
        val px = IntArray(W * H) { rgb(185, 190, 200) }
        val cx = W / 2f; val cy = H * 0.55f; val rx = W * 0.18f; val ry = H * 0.20f
        for (y in 0 until H) for (x in 0 until W) {
            val dx = (x - cx) / (rx * 1.55f); val dy = (y - (cy - ry * 0.35f)) / (ry * 1.35f)
            if (dx * dx + dy * dy <= 1f) {
                val s = if (strands) (if ((x / 2 + (hash01(x / 5, y / 7, 3) * 3).toInt()) % 3 == 0) 22 else -8) else 0
                val n = if (strands) ((hash01(x, y, 9) - 0.5f) * 6).toInt() else 0
                px[y * W + x] = rgb(70 + s + n, 48 + s + n, 34 + s + n)
            }
        }
        for (y in 0 until H) for (x in 0 until W) {
            val dx = (x - cx) / rx; val dy = (y - cy) / ry
            if (dx * dx + dy * dy <= 1f) {
                val n = ((hash01(x, y, 5) - 0.5f) * 8).toInt()
                px[y * W + x] = rgb(214 + n, 160 + n, 135 + n)
            }
        }
        val face = FaceRegion(cx - rx, cy - ry, cx + rx, cy + ry, null, emptyList())
        return Triple(px, face, cy - ry)
    }

    @Test
    fun maskCoversHairAboveFaceAndNotBackground() {
        val (px, face, top) = scene(true)
        val skin = FloatArray(W * H)
        val r = HairMaskBuilder.build(px, W, H, listOf(face), skin)
        assertNotNull(r)
        val m = r!!.mask
        val inHair = m[((top - 25f).toInt()) * W + W / 2]
        val bg = m[10 * W + 10]
        assertTrue("rambut harus masuk mask: $inHair", inHair > 0.7f)
        assertTrue("latar tidak boleh masuk mask: $bg", bg < 0.1f)
        assertTrue(r.coverage > 0.03f)
    }

    @Test
    fun noFaceMeansNoAutoMask() {
        val (px, _, _) = scene(true)
        assertTrue(HairMaskBuilder.build(px, W, H, emptyList(), null) == null)
    }

    private fun hfEnergy(px: IntArray, mask: FloatArray): Float {
        var s = 0f; var n = 0
        for (y in 1 until H - 1) for (x in 1 until W - 1) {
            val i = y * W + x
            if (mask[i] < 0.9f) continue
            val a = (px[i] shr 8) and 255
            val b = (px[i + 1] shr 8) and 255
            s += abs(a - b); n++
        }
        return s / n
    }

    @Test
    fun engineChangesOnlyInsideHairAndStrengthensExistingDetail() {
        val (px, face, _) = scene(true)
        val m = HairMaskBuilder.build(px, W, H, listOf(face), null)!!.mask
        val p = EditParams().withAll(mapOf("hairFineDetail" to 60f, "hairSeparation" to 40f, "hairTexture" to 40f))
        val out = HairEngine.apply(px, W, H, p, m, null)
        // jauh dari rambut: tidak berubah
        assertEquals(px[10 * W + 10], out[10 * W + 10])
        assertEquals(px[(H - 5) * W + W - 5], out[(H - 5) * W + W - 5])
        // wajah (di luar mask) tidak berubah
        val fc = (H * 0.55f).toInt() * W + W / 2
        assertEquals(px[fc], out[fc])
        // detail helai di dalam mask meningkat
        assertTrue("energi setelah ${hfEnergy(out, m)} > sebelum ${hfEnergy(px, m)}", hfEnergy(out, m) > hfEnergy(px, m) * 1.1f)
    }

    @Test
    fun identityHairParamsLeaveImageUntouchedAndSoftnessReducesDetail() {
        val (px, face, _) = scene(true)
        val m = HairMaskBuilder.build(px, W, H, listOf(face), null)!!.mask
        assertTrue(!HairEngine.isActive(EditParams()))
        val same = HairEngine.apply(px, W, H, EditParams(), m, null)
        assertTrue(same.contentEquals(px))
        val soft = HairEngine.apply(px, W, H, EditParams().with("hairSoftness", 80f), m, null)
        assertTrue(hfEnergy(soft, m) < hfEnergy(px, m))
    }

    @Test
    fun metricsFlagClumpedHairAndAutoSuggestsSeparation() {
        val (flat, face, _) = scene(false)
        val m = HairMaskBuilder.build(flat, W, H, listOf(face), null)!!
        val rep = HairMetrics.measure(flat, W, H, m.mask, null, m.confidence)!!
        val (textured, f2, _) = scene(true)
        val m2 = HairMaskBuilder.build(textured, W, H, listOf(f2), null)!!
        val rep2 = HairMetrics.measure(textured, W, H, m2.mask, null, m2.confidence)!!
        assertTrue("menggumpal ${rep.clumpiness} > ${rep2.clumpiness}", rep.clumpiness > rep2.clumpiness)

        val img = ImageAnalyzer.analyze(flat, W, H, listOf(face), H).report
        val auto = AutoParams.generate(img, 1f, AutoProfile(), rep)
        assertTrue(auto.params["hairSeparation"] > 0f)
        val off = AutoParams.generate(img, 1f, AutoProfile(hair = 0f), rep)
        assertEquals(0f, off.params["hairSeparation"], 1e-6f)
    }

    @Test
    fun stylesOnlyTouchHairParams() {
        val base = EditParams().with("saturation", 9f).with("hairSoftness", 50f)
        for (s in HairStyles.all) {
            val p = HairStyles.apply(base, s)
            assertEquals(9f, p["saturation"], 1e-6f)
            assertTrue(p["hairSoftness"] == (s.values["hairSoftness"] ?: 0f))
        }
    }

    @Test
    fun thinStyleRefinesStrandsOnlyInsideMask() {
        val (px, face, _) = scene(true)
        val m = HairMaskBuilder.build(px, W, H, listOf(face), null)!!.mask
        val thin = HairStyles.all.first { it.id == "thin" }
        val out = HairEngine.apply(px, W, H, HairStyles.apply(EditParams(), thin), m, null)
        assertTrue("gambar harus berubah", !out.contentEquals(px))
        assertTrue("detail halus naik", hfEnergy(out, m) > hfEnergy(px, m))
        // piksel di luar mask (latar pojok) tidak berubah
        assertEquals(px[10 * W + 10], out[10 * W + 10])
        // helai lebih tipis lebih kuat daripada pengaturan tipis lama (-70 vs setara -70/1.6)
        val weak = HairEngine.apply(px, W, H, EditParams().with("hairThickness", -70f / 1.6f), m, null)
        val strong = HairEngine.apply(px, W, H, EditParams().with("hairThickness", -70f), m, null)
        assertTrue(hfEnergy(strong, m) > hfEnergy(weak, m))
    }
}
