package com.realshot.ai.engine

import com.realshot.ai.data.Yuv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class YuvTest {
    private fun roundTrip(hd: Boolean, semiPlanar: Boolean) {
        val w = 16; val h = 8
        val rgbs = listOf(0xC86432, 0x20A040, 0x4060E0, 0x808080, 0xF0F0F0, 0x101010)
        for (c in rgbs) {
            val argb = IntArray(w * h) { (0xFF shl 24) or c }
            val y = ByteBuffer.allocate(w * h)
            val uvPix = if (semiPlanar) 2 else 1
            val uvRow = if (semiPlanar) w else w / 2
            val chroma = ByteBuffer.allocate(uvRow * (h / 2) + 2)
            // semi-planar: U di indeks genap, V di indeks ganjil (buffer berbagi memori seperti NV12)
            val ub = chroma
            val vb = if (semiPlanar) ByteBuffer.wrap(chroma.array(), 1, chroma.capacity() - 1).slice() else ByteBuffer.allocate(uvRow * (h / 2))
            Yuv.fromArgb(argb, w, h, y, w, ub, vb, uvRow, uvPix, hd)
            val out = Yuv.toArgb(y, w, ub, vb, uvRow, uvPix, 0, 0, w, h, hd)
            for (p in out) {
                for (sh in intArrayOf(16, 8, 0)) {
                    val a = (p shr sh) and 255; val b = (c shr sh) and 255
                    assertTrue("hd=$hd semi=$semiPlanar warna ${Integer.toHexString(c)} kanal $sh: $a vs $b", abs(a - b) <= 4)
                }
            }
        }
    }

    @Test fun roundTripPlanarBt601() = roundTrip(false, false)
    @Test fun roundTripPlanarBt709() = roundTrip(true, false)
    @Test fun roundTripSemiPlanarBt709() = roundTrip(true, true)

    @Test
    fun cropOffsetReadsVisibleWindowOnly() {
        val w = 8; val h = 8
        val y = ByteBuffer.allocate(w * h)
        for (i in 0 until w * h) y.put(i, if (i % w < 4) 200.toByte() else 50.toByte())
        val u = ByteBuffer.allocate(16).also { b -> for (i in 0 until 16) b.put(i, 128.toByte()) }
        val v = ByteBuffer.allocate(16).also { b -> for (i in 0 until 16) b.put(i, 128.toByte()) }
        val left = Yuv.toArgb(y, w, u, v, 4, 1, 0, 0, 4, 8, false)
        val right = Yuv.toArgb(y, w, u, v, 4, 1, 4, 0, 4, 8, false)
        assertTrue(((left[0] shr 8) and 255) > ((right[0] shr 8) and 255) + 100)
        assertEquals(4 * 8, left.size)
    }
}
