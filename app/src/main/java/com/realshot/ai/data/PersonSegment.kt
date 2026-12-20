package com.realshot.ai.data

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.realshot.ai.engine.Resample

/**
 * Segmentasi orang vs latar dengan ML Kit Selfie Segmentation (model dibundel, on-device).
 * Hanya mengenali orang; untuk gambar tanpa orang hasilnya kosong. Panggil dari thread latar.
 */
object PersonSegment {
    /** Mask 0..1 berukuran bmp.width*bmp.height, atau null bila gagal. */
    fun segment(bmp: Bitmap): FloatArray? {
        val opts = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val seg = Segmentation.getClient(opts)
        return try {
            val m = Tasks.await(seg.process(InputImage.fromBitmap(bmp, 0)))
            val mw = m.width
            val mh = m.height
            val f = FloatArray(mw * mh)
            val buf = m.buffer
            buf.rewind()
            buf.asFloatBuffer().get(f)
            if (mw == bmp.width && mh == bmp.height) f else Resample.mask(f, mw, mh, bmp.width, bmp.height)
        } catch (_: Throwable) {
            null
        } finally {
            seg.close()
        }
    }
}
