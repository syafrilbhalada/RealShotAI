package com.realshot.ai.analysis

import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.SelectiveEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectiveTest {
    private val W = 120
    private val H = 100
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private fun lumG(p: Int) = (p shr 8) and 255

    @Test
    fun regionEditChangesOnlyInsideItsMask() {
        val px = IntArray(W * H) { rgb(120, 120, 120) }
        val left = FloatArray(W * H) { if (it % W < W / 2) 1f else 0f }
        val p = EditParams().with("sel_background_exp", 60f)
        val out = SelectiveEngine.apply(px, W, H, p, mapOf("background" to left))
        assertTrue(lumG(out[5 * W + 10]) > 125)
        assertEquals(px[5 * W + 100], out[5 * W + 100])
        // area tanpa edit tidak disentuh walau punya mask
        val p2 = EditParams().with("sel_skin_sat", 50f)
        assertTrue(SelectiveEngine.apply(px, W, H, p2, mapOf("background" to left)).contentEquals(px))
    }

    @Test
    fun regionsAreIndependent() {
        val px = IntArray(W * H) { rgb(120, 110, 100) }
        val a = FloatArray(W * H) { if (it % W < W / 2) 1f else 0f }
        val b = FloatArray(W * H) { 1f - a[it] }
        val p = EditParams().withAll(mapOf("sel_skin_exp" to -50f, "sel_background_exp" to 50f))
        val out = SelectiveEngine.apply(px, W, H, p, mapOf("skin" to a, "background" to b))
        assertTrue(lumG(out[3 * W + 5]) < 110)
        assertTrue(lumG(out[3 * W + 110]) > 130)
    }

    @Test
    fun builderDerivesBackgroundAndClothesFromPersonMask() {
        val person = FloatArray(W * H) { if ((it % W) in 30..90) 1f else 0f }
        val skin = FloatArray(W * H) { if ((it % W) in 50..70 && (it / W) < 40) 1f else 0f }
        val face = FaceRegion(45f, 10f, 75f, 45f, null, emptyList())
        val r = RegionBuilder.build(W, H, listOf(face), skin, person, null)
        assertNotNull(r.masks["background"])
        assertTrue(r.masks["background"]!![5 * W + 5] > 0.9f)
        assertTrue(r.masks["background"]!![5 * W + 60] < 0.1f)
        assertTrue("pakaian di tubuh bawah", r.masks["clothes"]!![80 * W + 40] > 0.9f)
        assertTrue("kulit bukan pakaian", r.masks["clothes"]!![20 * W + 60] < 0.1f)
        val none = RegionBuilder.build(W, H, listOf(face), skin, FloatArray(W * H), null)
        assertTrue(!none.has("background") && !none.has("clothes"))
    }
}
