package com.realshot.ai.engine

import kotlin.math.abs
import kotlin.math.sqrt

object Curves {
    /**
     * Membangun LUT dari titik kontrol memakai monotone cubic (Fritsch–Carlson),
     * sehingga kurva tidak pernah overshoot / membalik tonal.
     */
    fun buildLut(points: List<CurvePoint>, size: Int): FloatArray {
        val lut = FloatArray(size)
        val pts = points.sortedBy { it.x }.toMutableList()
        if (pts.first().x > 0f) pts.add(0, CurvePoint(0f, pts.first().y))
        if (pts.last().x < 1f) pts.add(CurvePoint(1f, pts.last().y))
        // buang titik x sama
        val p = ArrayList<CurvePoint>()
        for (pt in pts) {
            if (p.isNotEmpty() && pt.x - p.last().x < 1e-4f) p[p.size - 1] = pt else p.add(pt)
        }
        val n = p.size
        if (n < 2) {
            for (i in 0 until size) lut[i] = i / (size - 1f)
            return lut
        }
        val dx = FloatArray(n - 1) { p[it + 1].x - p[it].x }
        val sl = FloatArray(n - 1) { (p[it + 1].y - p[it].y) / dx[it] }
        val m = FloatArray(n)
        m[0] = sl[0]
        m[n - 1] = sl[n - 2]
        for (i in 1 until n - 1) {
            m[i] = if (sl[i - 1] * sl[i] <= 0f) 0f else (sl[i - 1] + sl[i]) / 2f
        }
        for (i in 0 until n - 1) {
            if (abs(sl[i]) < 1e-6f) {
                m[i] = 0f; m[i + 1] = 0f
            } else {
                val a = m[i] / sl[i]
                val b = m[i + 1] / sl[i]
                val s = a * a + b * b
                if (s > 9f) {
                    val t = 3f / sqrt(s)
                    m[i] = t * a * sl[i]
                    m[i + 1] = t * b * sl[i]
                }
            }
        }
        var seg = 0
        for (i in 0 until size) {
            val x = i / (size - 1f)
            while (seg < n - 2 && x > p[seg + 1].x) seg++
            val h = dx[seg]
            val t = ((x - p[seg].x) / h).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2 * t3 - 3 * t2 + 1
            val h10 = t3 - 2 * t2 + t
            val h01 = -2 * t3 + 3 * t2
            val h11 = t3 - t2
            lut[i] = (h00 * p[seg].y + h10 * h * m[seg] + h01 * p[seg + 1].y + h11 * h * m[seg + 1]).coerceIn(0f, 1f)
        }
        return lut
    }

    /** Evaluasi satu titik x (0..1) pada kurva — dipakai UI untuk menggambar. */
    fun evaluate(points: List<CurvePoint>, x: Float): Float {
        val lut = buildLut(points, 1024)
        val f = x.coerceIn(0f, 1f) * 1023f
        val i = f.toInt().coerceIn(0, 1022)
        val t = f - i
        return lut[i] * (1 - t) + lut[i + 1] * t
    }
}
