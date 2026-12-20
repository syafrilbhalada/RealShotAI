package com.realshot.ai.data

import android.graphics.Bitmap
import android.graphics.PointF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.realshot.ai.analysis.FaceRegion

/**
 * Deteksi wajah on-device memakai ML Kit (model dibundel dalam APK, tidak butuh internet / Play Services download).
 * Mengembalikan geometri nyata: kotak wajah, oval wajah, serta kontur mata/alis/bibir yang dikeluarkan dari mask kulit.
 * Panggil hanya dari thread latar (blocking).
 */
object FaceDetect {

    class Outcome(val faces: List<FaceRegion>, val error: String?)

    fun detect(bmp: Bitmap): Outcome {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.04f)
            .build()
        val detector = FaceDetection.getClient(options)
        return try {
            val faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)))
            Outcome(faces.map { toRegion(it) }, null)
        } catch (e: Exception) {
            Outcome(emptyList(), e.message ?: e.javaClass.simpleName)
        } finally {
            detector.close()
        }
    }

    private fun pts(face: Face, type: Int): List<PointF> = face.getContour(type)?.points ?: emptyList()

    private fun flat(points: List<PointF>): FloatArray {
        val a = FloatArray(points.size * 2)
        for (i in points.indices) { a[i * 2] = points[i].x; a[i * 2 + 1] = points[i].y }
        return a
    }

    private fun toRegion(face: Face): FaceRegion {
        val b = face.boundingBox
        val oval = pts(face, FaceContour.FACE)
        val ex = ArrayList<FloatArray>()
        pts(face, FaceContour.LEFT_EYE).let { if (it.size >= 3) ex += flat(it) }
        pts(face, FaceContour.RIGHT_EYE).let { if (it.size >= 3) ex += flat(it) }
        // alis: sisi atas + sisi bawah dibalik membentuk polygon tertutup
        for ((top, bot) in listOf(
            FaceContour.LEFT_EYEBROW_TOP to FaceContour.LEFT_EYEBROW_BOTTOM,
            FaceContour.RIGHT_EYEBROW_TOP to FaceContour.RIGHT_EYEBROW_BOTTOM,
        )) {
            val poly = pts(face, top) + pts(face, bot).reversed()
            if (poly.size >= 3) ex += flat(poly)
        }
        // bibir: kontur luar = UPPER_LIP_TOP + LOWER_LIP_BOTTOM dibalik
        val lips = pts(face, FaceContour.UPPER_LIP_TOP) + pts(face, FaceContour.LOWER_LIP_BOTTOM).reversed()
        if (lips.size >= 3) ex += flat(lips)
        val eyes = ArrayList<FloatArray>()
        pts(face, FaceContour.LEFT_EYE).let { if (it.size >= 3) eyes += flat(it) }
        pts(face, FaceContour.RIGHT_EYE).let { if (it.size >= 3) eyes += flat(it) }
        return FaceRegion(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            if (oval.size >= 6) flat(oval) else null,
            ex,
            eyes,
            if (lips.size >= 3) flat(lips) else null,
        )
    }
}
