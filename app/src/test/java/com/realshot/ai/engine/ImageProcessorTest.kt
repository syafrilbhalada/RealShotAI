package com.realshot.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ImageProcessorTest {

    private fun testImage(w: Int, h: Int): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val r = (x * 255 / w + (hash01(x, y, 1) * 12).toInt()).coerceIn(0, 255)
            val g = (y * 255 / h + (hash01(x, y, 2) * 12).toInt()).coerceIn(0, 255)
            val b = (((x + y) * 255) / (w + h) + (hash01(x, y, 3) * 12).toInt()).coerceIn(0, 255)
            px[y * w + x] = (255 shl 24) or (r shl 16) or (g shl 8) or b
        }
        return px
    }

    private fun meanLuma(px: IntArray): Double {
        var s = 0.0
        for (p in px) s += 0.2126 * ((p shr 16) and 255) + 0.7152 * ((p shr 8) and 255) + 0.0722 * (p and 255)
        return s / px.size / 255.0
    }

    @Test
    fun identityReturnsSamePixels() {
        val src = testImage(64, 48)
        val out = ImageProcessor.render(src, 64, 48, EditParams(), RenderContext(null, 0f))
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun exposureBrightensAndDarkens() {
        val src = testImage(96, 64)
        val ctx = RenderContext(null, 0f)
        val up = ImageProcessor.render(src, 96, 64, EditParams().with("exposure", 40f), ctx)
        val down = ImageProcessor.render(src, 96, 64, EditParams().with("exposure", -40f), ctx)
        assertTrue(meanLuma(up) > meanLuma(src))
        assertTrue(meanLuma(down) < meanLuma(src))
    }

    @Test
    fun curvesLutIsMonotoneAndHitsEndpoints() {
        val lut = Curves.buildLut(listOf(CurvePoint(0f, 0f), CurvePoint(0.25f, 0.4f), CurvePoint(0.75f, 0.7f), CurvePoint(1f, 1f)), 256)
        assertEquals(0f, lut[0], 1e-4f)
        assertEquals(1f, lut[255], 1e-4f)
        for (i in 1 until 256) assertTrue(lut[i] >= lut[i - 1] - 1e-5f)
    }

    @Test
    fun paramsJsonRoundTrip() {
        val p = EditParams().with("contrast", 25f).with("hsl_red_h", -30f)
            .withCurve(CurveChannel.MASTER, listOf(CurvePoint(0f, 0.05f), CurvePoint(0.5f, 0.55f), CurvePoint(1f, 1f)))
        val q = EditParams.fromJson(p.toJson())
        assertTrue(p.sameAs(q))
    }

    @Test
    fun bandedRenderMatchesSingleBand() {
        val w = 300
        val h = 220
        val src = testImage(w, h)
        val mask = FloatArray(w * h) { i -> if ((i % w) in 80..220 && (i / w) in 40..180) 1f else 0f }
        val ctx = RenderContext(mask, 120f)
        val p = EditParams()
            .with("exposure", 10f).with("contrast", 15f).with("clarity", 30f).with("sharpness", 40f)
            .with("noiseReduction", 20f).with("grain", 30f).with("vignette", 30f).with("dehaze", 20f)
            .with("skinStrength", 100f).with("skinDeplastic", 80f).with("skinTexture", 50f)
            .with("skinColor", 60f).with("skinHighlight", 60f)
        val saved = ImageProcessor.bandPixels
        try {
            ImageProcessor.bandPixels = Long.MAX_VALUE
            val single = ImageProcessor.render(src, w, h, p, ctx)
            ImageProcessor.bandPixels = 300L * 60
            val banded = ImageProcessor.render(src, w, h, p, ctx)
            var maxDiff = 0
            for (i in single.indices) {
                for (sh in intArrayOf(16, 8, 0)) {
                    maxDiff = maxOf(maxDiff, abs(((single[i] shr sh) and 255) - ((banded[i] shr sh) and 255)))
                }
            }
            assertTrue("selisih band terlalu besar: $maxDiff", maxDiff <= 3)
        } finally {
            ImageProcessor.bandPixels = saved
        }
    }

    @Test
    fun skinEngineOnlyTouchesMaskedArea() {
        val w = 160
        val h = 120
        val src = IntArray(w * h) { (255 shl 24) or (200 shl 16) or (150 shl 8) or 130 } // kulit sangat halus
        val mask = FloatArray(w * h) { i -> if ((i % w) < 80) 1f else 0f }
        val p = EditParams().with("skinStrength", 100f).with("skinDeplastic", 100f)
        val out = ImageProcessor.render(src, w, h, p, RenderContext(mask, 90f))
        var changedMasked = 0
        var changedOutside = 0
        for (i in out.indices) {
            if (out[i] != src[i]) { if ((i % w) < 80) changedMasked++ else changedOutside++ }
        }
        assertTrue("tekstur kulit harus ditambahkan di area mask", changedMasked > 100)
        assertEquals(0, changedOutside)
    }
}
