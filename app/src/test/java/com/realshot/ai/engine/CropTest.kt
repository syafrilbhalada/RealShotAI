package com.realshot.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropTest {
    // gambar 4x2 dengan nilai unik per piksel
    private val w = 4
    private val h = 2
    private val src = IntArray(w * h) { (0xFF shl 24) or (it * 10) }

    private fun at(im: PixelImage, x: Int, y: Int) = im.px[y * im.w + x] and 0xFFFFFF

    @Test
    fun identityReturnsSameImage() {
        val r = CropOps.apply(src, w, h, CropSpec())
        assertTrue(r.px === src)
        assertEquals(w, r.w)
    }

    @Test
    fun rotate90ClockwiseMovesPixelsCorrectly() {
        val r = CropOps.apply(src, w, h, CropSpec(rot90 = 1))
        assertEquals(h, r.w); assertEquals(w, r.h)
        // piksel kiri-atas sumber (0,0) -> kanan-atas; kiri-bawah sumber (0,1) -> kiri-atas
        assertEquals(src[0] and 0xFFFFFF, at(r, h - 1, 0))
        assertEquals(src[1 * w + 0] and 0xFFFFFF, at(r, 0, 0))
        assertEquals(src[0 * w + 3] and 0xFFFFFF, at(r, h - 1, 3))
    }

    @Test
    fun rotate270IsInverseOf90() {
        val a = CropOps.apply(src, w, h, CropSpec(rot90 = 1))
        val b = CropOps.apply(a.px, a.w, a.h, CropSpec(rot90 = 3))
        assertTrue(b.px.contentEquals(src))
        val c = CropOps.apply(src, w, h, CropSpec(rot90 = 2))
        assertEquals(src[0] and 0xFFFFFF, at(c, w - 1, h - 1))
    }

    @Test
    fun flipsMirror() {
        val fh = CropOps.apply(src, w, h, CropSpec(flipH = true))
        assertEquals(src[0] and 0xFFFFFF, at(fh, w - 1, 0))
        val fv = CropOps.apply(src, w, h, CropSpec(flipV = true))
        assertEquals(src[0] and 0xFFFFFF, at(fv, 0, h - 1))
    }

    @Test
    fun cropRectCutsRegion() {
        val r = CropOps.apply(src, w, h, CropSpec(l = 0.25f, r = 0.75f))
        assertEquals(2, r.w); assertEquals(2, r.h)
        assertEquals(src[1] and 0xFFFFFF, at(r, 0, 0))
        assertEquals(2 to 2, CropOps.outputSize(w, h, CropSpec(l = 0.25f, r = 0.75f)))
    }

    @Test
    fun straightenKeepsSizeAndHasNoEmptyCorners() {
        val bw = 80; val bh = 60
        val px = IntArray(bw * bh) { (0xFF shl 24) or 0x8040C0 }
        val r = CropOps.transform(px, bw, bh, CropSpec(straighten = 12f))
        assertEquals(bw, r.w); assertEquals(bh, r.h)
        // semua piksel (termasuk sudut) berasal dari gambar, bukan kosong: warna tetap sama
        for (p in r.px) assertEquals(0x8040C0, p and 0xFFFFFF)
        assertTrue(CropOps.straightenScale(bw, bh, 12f) > 1f)
    }

    @Test
    fun fitAspectGivesRequestedRatio() {
        val box = CropOps.fitAspect(1f, 400, 200)
        val pw = (box[2] - box[0]) * 400; val ph = (box[3] - box[1]) * 200
        assertEquals(1f, pw / ph, 0.01f)
        assertTrue(box[0] >= 0f && box[2] <= 1f && box[1] >= 0f && box[3] <= 1f)
    }

    @Test
    fun jsonRoundTrip() {
        val s = CropSpec(1, true, false, 7.5f, 0.1f, 0.2f, 0.9f, 0.8f)
        assertEquals(s, CropSpec.fromJson(s.toJson()))
    }

    @Test
    fun dragRectKeepsAspectAndBounds() {
        val r0 = floatArrayOf(0.2f, 0.2f, 0.6f, 0.6f)
        val r = CropOps.dragRect(r0, 3, 0.5f, 0.1f, 1f)
        assertEquals(1f, (r[2] - r[0]) / (r[3] - r[1]), 0.01f)
        assertTrue(r[2] <= 1f && r[3] <= 1f && r[0] >= 0f && r[1] >= 0f)
        val m = CropOps.dragRect(r0, 8, 2f, 2f, null)
        assertEquals(0.4f, m[2] - m[0], 1e-4f)
        assertEquals(1f, m[2], 1e-4f)
        val e = CropOps.dragRect(r0, 4, 5f, 0f, null)
        assertTrue(e[2] - e[0] >= 0.08f - 1e-4f)
    }
}

class PresetKeysTest {
    @Test
    fun everyPresetUsesKnownParamsAndUniqueIds() {
        val keys = Params.defs.map { it.key }.toSet()
        val all = com.realshot.ai.analysis.Presets.all
        assertEquals(all.size, all.map { it.id }.toSet().size)
        for (p in all) for (k in p.adds.keys) assertTrue("${p.id}: $k tidak dikenal", k in keys)
    }
}
