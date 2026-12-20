package com.realshot.ai.analysis

import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Resample
import com.realshot.ai.engine.hash01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisTest {

    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b

    /** Wajah sintetis: latar abu, elips kulit sangat halus (tanpa noise = "plastik"), mata gelap. */
    private fun syntheticPortrait(w: Int, h: Int, noise: Int): Pair<IntArray, FaceRegion> {
        val px = IntArray(w * h) { rgb(120, 125, 135) }
        val cx = w / 2f
        val cy = h / 2f
        val rx = w * 0.22f
        val ry = h * 0.30f
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - cx) / rx
            val dy = (y - cy) / ry
            if (dx * dx + dy * dy <= 1f) {
                val n = ((hash01(x, y, 5) - 0.5f) * 2f * noise).toInt()
                px[y * w + x] = rgb(214 + n, 160 + n, 135 + n)
            }
        }
        val face = FaceRegion(cx - rx, cy - ry, cx + rx, cy + ry, null, emptyList())
        return px to face
    }

    @Test
    fun smoothSkinIsFlaggedAndTexturedSkinIsNot() {
        val (smooth, f1) = syntheticPortrait(320, 400, 0)
        val (rough, f2) = syntheticPortrait(320, 400, 9)
        val a = ImageAnalyzer.analyze(smooth, 320, 400, listOf(f1), 400).report
        val b = ImageAnalyzer.analyze(rough, 320, 400, listOf(f2), 400).report
        assertTrue("skin coverage > 0.1 diharapkan, dapat ${a.skinCoverage}", a.skinCoverage > 0.1f)
        assertTrue("defisit mulus ${a.skinSmoothDeficit} harus > ${b.skinSmoothDeficit}", a.skinSmoothDeficit > b.skinSmoothDeficit + 0.2f)
        assertTrue(a.syntheticScore > b.syntheticScore)
    }

    @Test
    fun autoParamsAdaptToTheImage() {
        val (smooth, f1) = syntheticPortrait(320, 400, 0)
        val r = ImageAnalyzer.analyze(smooth, 320, 400, listOf(f1), 400).report
        val auto = AutoParams.generate(r)
        assertTrue(auto.params["skinStrength"] > 0f)
        assertTrue(auto.params["skinDeplastic"] > 0f)
        assertTrue(auto.params["sensorNoise"] > 0f)

        // gambar tanpa kulit tidak boleh memicu parameter kulit
        val flat = IntArray(200 * 200) { rgb(60, 90, 160) }
        val r2 = ImageAnalyzer.analyze(flat, 200, 200, emptyList(), 200).report
        val auto2 = AutoParams.generate(r2)
        assertEquals(0f, auto2.params["skinStrength"], 1e-6f)
        // dua gambar berbeda -> parameter berbeda
        assertTrue(!auto.params.sameAs(auto2.params))
    }

    @Test
    fun underexposedImageGetsPositiveExposure() {
        val dark = IntArray(200 * 200) { i -> val v = 20 + (hash01(i % 200, i / 200, 9) * 25).toInt(); rgb(v, v, v) }
        val r = ImageAnalyzer.analyze(dark, 200, 200, emptyList(), 200).report
        val p = AutoParams.generate(r).params
        assertTrue(p["exposure"] > 0f)
        assertTrue(p["shadows"] > 0f)
    }

    @Test
    fun resampleKeepsDimensionsAndRange() {
        val m = FloatArray(100 * 80) { 1f }
        val o = Resample.mask(m, 100, 80, 250, 200)
        assertEquals(250 * 200, o.size)
        for (v in o) assertTrue(v in 0.999f..1.001f)
        val src = IntArray(100 * 80) { rgb(10, 200, 30) }
        val d = Resample.argb(src, 100, 80, 40, 32)
        assertEquals(rgb(10, 200, 30), d[100])
    }

    @Test
    fun emptyParamsStayIdentityWhenNothingNeeded() {
        // gambar natural bernoise, kontras normal: hanya penyesuaian kecil yang diperbolehkan
        val w = 240
        val h = 180
        val px = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val base = 60 + (x * 120 / w) + (y * 40 / h)
            val n = ((hash01(x, y, 3) - 0.5f) * 14f).toInt()
            rgb((base + n).coerceIn(0, 255), (base * 0.95f + n).toInt().coerceIn(0, 255), (base * 0.9f + n).toInt().coerceIn(0, 255))
        }
        val r = ImageAnalyzer.analyze(px, w, h, emptyList(), w).report
        val auto = AutoParams.generate(r)
        assertEquals(0f, auto.params["skinStrength"], 1e-6f)
        assertTrue(auto.params["sensorNoise"] == 0f)
        assertTrue(auto.params["exposure"] in -15f..15f)
        assertTrue(EditParams().isIdentity())
    }
}

class DiagnosticTest {
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun diagnosticFlagsOverexposedAndWarmAndStaysNeutralOnBalanced() {
        val bright = IntArray(200 * 200) { rgb(255, 235, 200) }
        val rb = ImageAnalyzer.analyze(bright, 200, 200, emptyList(), 200).report
        val items = Diagnostic.items(rb)
        assertTrue(items.first { it.name == "Exposure" }.level != DiagLevel.GOOD)
        assertTrue(items.first { it.name == "White balance" }.level != DiagLevel.GOOD)

        val mid = IntArray(200 * 200) { i -> val n = (com.realshot.ai.engine.hash01(i % 200, i / 200, 3) * 30).toInt(); rgb(110 + n, 112 + n, 108 + n) }
        val rm = ImageAnalyzer.analyze(mid, 200, 200, emptyList(), 200).report
        val im = Diagnostic.items(rm)
        assertEquals(DiagLevel.GOOD, im.first { it.name == "Exposure" }.level)
        assertTrue(Diagnostic.sceneTags(rm).isNotEmpty())
    }

    @Test
    fun autoStrengthLevelsAreOrderedAndNaturalIsDefaultLike() {
        val f = AutoStrength.values().map { it.factor }
        assertEquals(f.sorted(), f)
        assertEquals(AutoStrength.NATURAL, AutoStrength.closest(0.8f))
        val flat = IntArray(100 * 100) { rgb(60, 90, 160) }
        val r = ImageAnalyzer.analyze(flat, 100, 100, emptyList(), 100).report
        val sub = AutoParams.generate(r, AutoStrength.SUBTLE.factor).params
        val strong = AutoParams.generate(r, AutoStrength.STRONG.factor).params
        assertTrue(Math.abs(sub["exposure"]) <= Math.abs(strong["exposure"]) + 1e-4f)
    }

    @Test
    fun cameraProfilesOnlyTouchCameraParams() {
        val base = EditParams().with("saturation", 12f)
        for (c in CameraProfiles.all) {
            val p = CameraProfiles.apply(base, c)
            assertEquals(12f, p["saturation"], 1e-6f)
            assertTrue(!p.sameAs(base))
        }
    }
}
