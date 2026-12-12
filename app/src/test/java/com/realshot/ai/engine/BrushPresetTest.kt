package com.realshot.ai.engine

import com.realshot.ai.analysis.ImageAnalyzer
import com.realshot.ai.analysis.Presets
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushPresetTest {
    @Test
    fun eraseThenRestore() {
        val w = 60; val h = 40
        val m = FloatArray(w * h) { 1f }
        BrushMask.stroke(m, w, h, 10f, 20f, 50f, 20f, 6f, 0.5f, true)
        assertTrue(m[20 * w + 30] < 0.05f)
        assertTrue(m[2 * w + 30] > 0.99f)
        BrushMask.stroke(m, w, h, 10f, 20f, 50f, 20f, 6f, 0.5f, false)
        assertTrue(m[20 * w + 30] > 0.95f)
    }

    @Test
    fun blendModesBasics() {
        assertTrue(DoubleExposureEngine.blend(BlendMode.Multiply, 0.5f, 0.5f) == 0.25f)
        assertTrue(DoubleExposureEngine.blend(BlendMode.Screen, 0.5f, 0.5f) == 0.75f)
        assertTrue(DoubleExposureEngine.blend(BlendMode.Difference, 0.2f, 0.7f) in 0.49f..0.51f)
    }

    @Test
    fun presetsDifferAndScaleToIdentityAtZero() {
        val w = 200; val h = 150
        val px = IntArray(w * h) { i -> val v = 40 + (hash01(i % w, i / w, 4) * 30).toInt(); (255 shl 24) or (v shl 16) or (v shl 8) or v }
        val r = ImageAnalyzer.analyze(px, w, h, emptyList(), w).report
        val a = Presets.apply(Presets.byId("film")!!, r, 1f)
        val b = Presets.apply(Presets.byId("night")!!, r, 1f)
        assertTrue(!a.sameAs(b))
        val z = Presets.apply(Presets.byId("film")!!, r, 0f)
        assertTrue(z.values.indices.all { z.values[it] == Params.defs[it].default || Params.defs[it].key.endsWith("_hue") })
    }
}
