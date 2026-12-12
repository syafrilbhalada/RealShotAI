package com.realshot.ai.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.realshot.ai.engine.Resample
import java.io.File
import java.io.InputStream
import kotlin.math.max

/** Pemuatan gambar: menghormati orientasi EXIF, downsample hemat memori, tanpa mengubah file asli. */
object ImageIO {

    class Size(val w: Int, val h: Int) {
        val longSide: Int get() = max(w, h)
    }

    private fun open(ctx: Context, uri: Uri): InputStream =
        ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Tidak dapat membuka gambar")

    private fun orientationOf(stream: InputStream): Int =
        try {
            ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

    private fun swapsAxes(o: Int) = o == ExifInterface.ORIENTATION_ROTATE_90 ||
        o == ExifInterface.ORIENTATION_ROTATE_270 ||
        o == ExifInterface.ORIENTATION_TRANSPOSE ||
        o == ExifInterface.ORIENTATION_TRANSVERSE

    /** Ukuran setelah orientasi EXIF diterapkan. */
    fun readSize(ctx: Context, uri: Uri): Size {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(ctx, uri).use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) throw java.io.IOException("Format gambar tidak didukung")
        val o = open(ctx, uri).use { orientationOf(it) }
        return if (swapsAxes(o)) Size(opts.outHeight, opts.outWidth) else Size(opts.outWidth, opts.outHeight)
    }

    fun readSize(file: File): Size {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) throw java.io.IOException("Format gambar tidak didukung")
        val o = file.inputStream().use { orientationOf(it) }
        return if (swapsAxes(o)) Size(opts.outHeight, opts.outWidth) else Size(opts.outWidth, opts.outHeight)
    }

    fun decode(ctx: Context, uri: Uri, maxLongSide: Int): Bitmap =
        decodeWith({ open(ctx, uri) }, maxLongSide)

    fun decode(file: File, maxLongSide: Int): Bitmap =
        decodeWith({ file.inputStream() }, maxLongSide)

    private fun decodeWith(open: () -> InputStream, maxLongSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw java.io.IOException("Format gambar tidak didukung")
        val orientation = open().use { orientationOf(it) }

        var sample = 1
        val long = max(bounds.outWidth, bounds.outHeight)
        while (long / (sample * 2) >= maxLongSide) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = open().use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw java.io.IOException("Gagal mendekode gambar")

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        if (!m.isIdentity) {
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }
        if (bmp.config != Bitmap.Config.ARGB_8888) {
            val c = bmp.copy(Bitmap.Config.ARGB_8888, false)
            bmp.recycle()
            bmp = c
        }
        if (max(bmp.width, bmp.height) > maxLongSide) {
            val (nw, nh) = Resample.fitSize(bmp.width, bmp.height, maxLongSide)
            val s = Bitmap.createScaledBitmap(bmp, nw, nh, true)
            if (s !== bmp) bmp.recycle()
            bmp = s
        }
        return bmp
    }

    fun pixels(bmp: Bitmap): IntArray {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return px
    }

    fun toBitmap(px: IntArray, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }
}
