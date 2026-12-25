package com.realshot.ai.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.realshot.ai.data.ExportFormat
import com.realshot.ai.data.DeCompose
import com.realshot.ai.data.DeSpec
import com.realshot.ai.data.ImageIO
import com.realshot.ai.data.ProjectMeta
import com.realshot.ai.data.ProjectStore
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.ImageProcessor
import com.realshot.ai.engine.RenderContext
import com.realshot.ai.engine.Resample
import java.io.File
import kotlin.math.max

enum class ResolutionMode(val label: String) { ORIGINAL("Resolusi asli"), HIGH("High Quality (4096 px)"), CUSTOM("Custom") }

data class ExportOptions(
    val format: ExportFormat,
    val quality: Int,
    val resolution: ResolutionMode,
    val customLongSide: Int,
    val keepMetadata: Boolean,
    val stripGps: Boolean,
)

class ExportResult(val uri: Uri, val width: Int, val height: Int, val bytes: Long, val metadataNote: String)

/** Skin mask pada resolusi preview (dipakai ulang & di-upsample ke resolusi export). */
class MaskSource(val mask: FloatArray, val w: Int, val h: Int, val faceWidthPx: Float)

object Exporter {

    private val COPY_TAGS = listOf(
        "Make", "Model", "Software", "DateTime", "DateTimeOriginal", "DateTimeDigitized", "Artist", "Copyright",
        "ImageDescription", "UserComment", "LensMake", "LensModel", "FNumber", "ExposureTime", "ExposureProgram",
        "ExposureBiasValue", "FocalLength", "FocalLengthIn35mmFilm", "Flash", "WhiteBalance", "MeteringMode",
        "PhotographicSensitivity", "ISOSpeedRatings", "ColorSpace", "OffsetTime", "OffsetTimeOriginal",
    )
    private val GPS_TAGS = listOf(
        "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef", "GPSAltitude", "GPSAltitudeRef",
        "GPSTimeStamp", "GPSDateStamp", "GPSProcessingMethod", "GPSSpeed", "GPSSpeedRef",
    )

    fun targetSize(origW: Int, origH: Int, o: ExportOptions): Pair<Int, Int> = when (o.resolution) {
        ResolutionMode.ORIGINAL -> origW to origH
        ResolutionMode.HIGH -> Resample.fitSize(origW, origH, 4096)
        ResolutionMode.CUSTOM -> Resample.fitSize(origW, origH, max(64, o.customLongSide))
    }

    /**
     * Render resolusi penuh pada file ASLI (bukan preview) lalu simpan ke galeri.
     * @param onProgress 0..1
     */
    fun export(
        ctx: Context, store: ProjectStore, meta: ProjectMeta, params: EditParams,
        maskSrc: MaskSource?, hairSrc: MaskSource?, selSrc: Map<String, MaskSource>, de: DeSpec?, crop: com.realshot.ai.engine.CropSpec, o: ExportOptions, onProgress: (Float, String) -> Unit,
    ): ExportResult {
        val orig = store.originalFile(meta)
        onProgress(0.05f, "Membaca gambar asli")
        val (tw, th) = targetSize(meta.width, meta.height, o)
        val bmp = ImageIO.decode(orig, max(tw, th))
        val w = bmp.width
        val h = bmp.height
        onProgress(0.25f, "Menyiapkan piksel")
        val px = ImageIO.pixels(bmp)
        bmp.recycle()

        var mask: FloatArray? = null
        var faceW = 0f
        if (maskSrc != null) {
            mask = Resample.mask(maskSrc.mask, maskSrc.w, maskSrc.h, w, h)
            faceW = maskSrc.faceWidthPx * w / maskSrc.w
        }
        onProgress(0.35f, "Merender ${w}×${h}")
        var out = ImageProcessor.render(px, w, h, params, RenderContext(mask, faceW))
        if (hairSrc != null && com.realshot.ai.engine.HairEngine.isActive(params)) {
            onProgress(0.55f, "Memproses rambut")
            val hm = Resample.mask(hairSrc.mask, hairSrc.w, hairSrc.h, w, h)
            out = com.realshot.ai.engine.HairEngine.apply(out, w, h, params, hm, mask)
        }
        if (selSrc.isNotEmpty() && com.realshot.ai.engine.SelectiveEngine.isActive(params)) {
            onProgress(0.58f, "Edit selektif per area")
            val mm = selSrc.mapValues { Resample.mask(it.value.mask, it.value.w, it.value.h, w, h) }
            out = com.realshot.ai.engine.SelectiveEngine.apply(out, w, h, params, mm)
        }
        if (de != null && de.overlayFile.exists()) {
            onProgress(0.62f, "Menggabungkan layer Double Exposure")
            val ov = ImageIO.decode(de.overlayFile, max(w, h))
            out = DeCompose.compose(out, w, h, de, ov)
            ov.recycle()
        }
        var fw = w
        var fh = h
        if (!crop.isIdentity) {
            onProgress(0.7f, "Memotong dan meluruskan")
            val c = com.realshot.ai.engine.CropOps.apply(out, w, h, crop)
            out = c.px; fw = c.w; fh = c.h
        }
        onProgress(0.75f, "Mengompres ${o.format.label}")

        val outBmp = ImageIO.toBitmap(out, fw, fh)
        val tmp = File(ctx.cacheDir, "export_${System.currentTimeMillis()}.${o.format.ext}")
        var note = ""
        try {
            tmp.outputStream().use { s ->
                val fmt = when (o.format) {
                    ExportFormat.JPG -> Bitmap.CompressFormat.JPEG
                    ExportFormat.PNG -> Bitmap.CompressFormat.PNG
                    ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                }
                if (!outBmp.compress(fmt, o.quality.coerceIn(30, 100), s)) throw java.io.IOException("Kompresi gagal")
            }
            outBmp.recycle()

            note = if (o.format == ExportFormat.JPG) {
                if (o.keepMetadata) copyExif(orig, tmp, fw, fh, o.stripGps) else "Metadata tidak disertakan (sesuai pengaturan)."
            } else {
                "Format ${o.format.label} tidak membawa EXIF; gunakan JPG untuk mempertahankan metadata."
            }

            onProgress(0.9f, "Menyimpan ke galeri")
            val uri = saveToGallery(ctx, tmp, o.format, meta.name)
            onProgress(1f, "Selesai")
            return ExportResult(uri, fw, fh, tmp.length(), note)
        } finally {
            tmp.delete()
        }
    }

    /** Simpan bitmap hasil (mis. Double Exposure) ke galeri tanpa EXIF sumber. */
    fun saveBitmap(ctx: Context, bmp: Bitmap, fmt: ExportFormat, quality: Int, baseName: String): Uri {
        val tmp = File(ctx.cacheDir, "save_${System.currentTimeMillis()}.${fmt.ext}")
        try {
            tmp.outputStream().use { s ->
                val cf = when (fmt) {
                    ExportFormat.JPG -> Bitmap.CompressFormat.JPEG
                    ExportFormat.PNG -> Bitmap.CompressFormat.PNG
                    ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                }
                if (!bmp.compress(cf, quality.coerceIn(30, 100), s)) throw java.io.IOException("Kompresi gagal")
            }
            return saveToGallery(ctx, tmp, fmt, baseName)
        } finally {
            tmp.delete()
        }
    }

    private fun copyExif(src: File, dst: File, w: Int, h: Int, stripGps: Boolean): String {
        return try {
            val a = ExifInterface(src.absolutePath)
            val b = ExifInterface(dst.absolutePath)
            var n = 0
            for (t in COPY_TAGS) {
                val v = a.getAttribute(t) ?: continue
                b.setAttribute(t, v); n++
            }
            if (!stripGps) for (t in GPS_TAGS) {
                val v = a.getAttribute(t) ?: continue
                b.setAttribute(t, v); n++
            }
            if (b.getAttribute("Software").isNullOrBlank()) b.setAttribute("Software", "RealShot (edited)")
            // piksel sudah dirotasi sesuai EXIF asli
            b.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            b.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, w.toString())
            b.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, h.toString())
            b.saveAttributes()
            "EXIF disalin ($n tag${if (stripGps) ", GPS dihapus" else ""}). Manifest C2PA/XMP tidak ikut karena piksel berubah."
        } catch (e: Exception) {
            "EXIF tidak dapat disalin (${e.message ?: e.javaClass.simpleName})."
        }
    }

    private fun saveToGallery(ctx: Context, file: File, fmt: ExportFormat, baseName: String): Uri {
        val safe = baseName.replace(Regex("[^A-Za-z0-9 _.-]"), "").trim().ifBlank { "photo" }.replace(' ', '_')
        val name = "RealShot_${safe}_${System.currentTimeMillis()}.${fmt.ext}"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, fmt.mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RealShotAI")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = ctx.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw java.io.IOException("Tidak dapat membuat berkas di galeri")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw java.io.IOException("Tidak dapat menulis ke galeri")
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, v, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
