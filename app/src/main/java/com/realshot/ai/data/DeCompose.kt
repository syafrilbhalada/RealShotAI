package com.realshot.ai.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.realshot.ai.engine.BrushMask
import com.realshot.ai.engine.DoubleExposureEngine
import com.realshot.ai.engine.ExposureSettings
import com.realshot.ai.engine.GradientSpec
import com.realshot.ai.engine.Resample
import java.io.File
import kotlin.math.max

/**
 * Snapshot tak-berubah dari layer Double Exposure pada sebuah proyek.
 * Layer ini diterapkan SETELAH seluruh penyesuaian edit, sehingga foto yang sedang diedit
 * langsung menjadi "Image 1" dan setiap slider edit tetap memengaruhi hasilnya.
 */
class DeSpec(
    val overlayFile: File,
    val settings: ExposureSettings,
    val tx: Float,
    val ty: Float,
    val scale: Float,
    val rotation: Float,
    val feather: Float,
    val grad: GradientSpec?,
    val brush: FloatArray,
    val brushW: Int,
    val brushH: Int,
)

object DeCompose {

    /** Gambar layer atas ke kanvas w×h; alpha piksel = cakupan layer. */
    fun layerPixels(overlay: Bitmap, w: Int, h: Int, tx: Float, ty: Float, scale: Float, rotation: Float): IntArray {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val ow = overlay.width.toFloat()
        val oh = overlay.height.toFloat()
        val s0 = max(w / ow, h / oh)
        val m = Matrix()
        m.postTranslate(-ow / 2f, -oh / 2f)
        m.postScale(s0 * scale, s0 * scale)
        m.postRotate(rotation)
        m.postTranslate(w / 2f + tx * w, h / 2f + ty * h)
        c.drawBitmap(overlay, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val px = ImageIO.pixels(out)
        out.recycle()
        return px
    }

    /** Mask akhir (brush + feather + gradien) pada resolusi w×h. */
    fun maskFor(spec: DeSpec, w: Int, h: Int): FloatArray {
        val brush = if (spec.brushW == w && spec.brushH == h) spec.brush else Resample.mask(spec.brush, spec.brushW, spec.brushH, w, h)
        return BrushMask.combine(brush, w, h, spec.feather * max(w, h), spec.grad)
    }

    fun compose(edited: IntArray, w: Int, h: Int, spec: DeSpec, overlay: Bitmap, layer: IntArray? = null, mask: FloatArray? = null): IntArray {
        val l = layer ?: layerPixels(overlay, w, h, spec.tx, spec.ty, spec.scale, spec.rotation)
        val m = mask ?: maskFor(spec, w, h)
        return DoubleExposureEngine.compose(edited, l, m, w, h, spec.settings)
    }
}
