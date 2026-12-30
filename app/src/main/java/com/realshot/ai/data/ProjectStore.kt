package com.realshot.ai.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.realshot.ai.engine.EditParams
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ProjectMeta(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val width: Int,
    val height: Int,
    val ext: String,
    val autoApplied: Boolean,
    /** Ekstensi file video proyek (null = proyek foto). Gambar acuan tetap disimpan sebagai original.jpg. */
    val videoExt: String? = null,
    val durationMs: Long = 0L,
    val framePosMs: Long = 0L,
) {
    val isVideo: Boolean get() = videoExt != null
}

/**
 * Penyimpanan proyek berbasis file di folder privat aplikasi (filesDir/projects/<id>/):
 *   original.<ext>  — salinan byte-per-byte gambar asli (TIDAK PERNAH ditimpa; editing non-destruktif)
 *   params.json     — parameter edit terpisah (dapat diubah kapan saja)
 *   meta.json, thumb.jpg
 */
class ProjectStore(private val ctx: Context) {
    private val root: File = File(ctx.filesDir, "projects").also { it.mkdirs() }

    fun dir(id: String): File = File(root, id)

    fun originalFile(meta: ProjectMeta): File = File(dir(meta.id), "original.${meta.ext}")

    fun videoFile(meta: ProjectMeta): File = File(dir(meta.id), "video.${meta.videoExt ?: "mp4"}")

    /** Ambil satu frame (sudah dirotasi sesuai metadata) pada posisi [posMs]. */
    private fun frameAt(file: File, posMs: Long): Bitmap {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            return r.getFrameAtTime(posMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                ?: r.getFrameAtTime(posMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: throw java.io.IOException("Frame video tidak dapat dibaca")
        } finally {
            try { r.release() } catch (_: Throwable) {}
        }
    }

    /** Salin video ke penyimpanan privat dan buat proyek dengan frame pertama sebagai gambar acuan. */
    fun importVideo(uri: Uri): ProjectMeta {
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val vext = when {
            mime.contains("webm") -> "webm"
            mime.contains("3gpp") -> "3gp"
            mime.contains("matroska") -> "mkv"
            else -> "mp4"
        }
        val id = UUID.randomUUID().toString().take(12)
        val d = dir(id)
        d.mkdirs()
        try {
            val vf = File(d, "video.$vext")
            ctx.contentResolver.openInputStream(uri)?.use { input -> vf.outputStream().use { input.copyTo(it) } }
                ?: throw java.io.IOException("Tidak dapat membuka video")
            val dur = android.media.MediaMetadataRetriever().let { r ->
                try {
                    r.setDataSource(vf.absolutePath)
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally { try { r.release() } catch (_: Throwable) {} }
            }
            val bmp = frameAt(vf, 0L)
            File(d, "original.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            val now = System.currentTimeMillis()
            val meta = ProjectMeta(
                id, "Video ${java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now))}",
                now, now, bmp.width, bmp.height, "jpg", false, vext, dur, 0L,
            )
            writeMeta(meta)
            return meta
        } catch (e: Exception) {
            d.deleteRecursively()
            throw e
        }
    }

    /** Ganti frame acuan. Koreksi mask rambut manual dihapus karena posisinya khusus satu frame. */
    fun setVideoFrame(meta: ProjectMeta, posMs: Long): ProjectMeta {
        val vf = videoFile(meta)
        val bmp = frameAt(vf, posMs)
        File(dir(meta.id), "original.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        File(dir(meta.id), "hair.json").delete()
        File(dir(meta.id), "hair_mask.bin").delete()
        val m = meta.copy(width = bmp.width, height = bmp.height, framePosMs = posMs, updatedAt = System.currentTimeMillis())
        writeMeta(m)
        return m
    }

    fun thumbFile(id: String): File = File(dir(id), "thumb.jpg")

    fun list(): List<ProjectMeta> {
        val dirs = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { readMeta(it.name) }.sortedByDescending { it.updatedAt }
    }

    fun readMeta(id: String): ProjectMeta? = try {
        val f = File(dir(id), "meta.json")
        if (!f.exists()) null else {
            val o = JSONObject(f.readText())
            ProjectMeta(
                id = id,
                name = o.optString("name", "Proyek"),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                width = o.optInt("width"),
                height = o.optInt("height"),
                ext = o.optString("ext", "jpg"),
                autoApplied = o.optBoolean("autoApplied", false),
                videoExt = if (o.has("videoExt")) o.optString("videoExt") else null,
                durationMs = o.optLong("durationMs", 0L),
                framePosMs = o.optLong("framePosMs", 0L),
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun writeMeta(m: ProjectMeta) {
        val o = JSONObject()
            .put("name", m.name).put("createdAt", m.createdAt).put("updatedAt", m.updatedAt)
            .put("width", m.width).put("height", m.height).put("ext", m.ext).put("autoApplied", m.autoApplied)
        if (m.videoExt != null) o.put("videoExt", m.videoExt).put("durationMs", m.durationMs).put("framePosMs", m.framePosMs)
        atomicWrite(File(dir(m.id), "meta.json"), o.toString())
    }

    /** Salin gambar dari [uri] ke penyimpanan privat. Gambar sumber tidak diubah. */
    fun import(uri: Uri): ProjectMeta {
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("heic") || mime.contains("heif") -> "heic"
            else -> "jpg"
        }
        val id = UUID.randomUUID().toString().take(12)
        val d = dir(id)
        d.mkdirs()
        val dst = File(d, "original.$ext")
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input -> dst.outputStream().use { input.copyTo(it) } }
                ?: throw java.io.IOException("Tidak dapat membuka gambar")
            val size = ImageIO.readSize(dst)
            val now = System.currentTimeMillis()
            val meta = ProjectMeta(id, "Foto ${java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now))}", now, now, size.w, size.h, ext, false)
            writeMeta(meta)
            return meta
        } catch (e: Exception) {
            d.deleteRecursively()
            throw e
        }
    }

    /** Buat proyek dari bitmap hasil (mis. Double Exposure) — disimpan sebagai JPEG kualitas tinggi. */
    fun importBitmap(bmp: Bitmap, name: String): ProjectMeta {
        val id = UUID.randomUUID().toString().take(12)
        val d = dir(id)
        d.mkdirs()
        File(d, "original.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val now = System.currentTimeMillis()
        val meta = ProjectMeta(id, name, now, now, bmp.width, bmp.height, "jpg", false)
        writeMeta(meta)
        return meta
    }

    fun loadParams(id: String): EditParams = try {
        val f = File(dir(id), "params.json")
        if (f.exists()) EditParams.fromJson(JSONObject(f.readText())) else EditParams()
    } catch (_: Exception) {
        EditParams()
    }

    fun saveParams(meta: ProjectMeta, p: EditParams, autoApplied: Boolean? = null): ProjectMeta {
        atomicWrite(File(dir(meta.id), "params.json"), p.toJson().toString())
        val m = meta.copy(updatedAt = System.currentTimeMillis(), autoApplied = autoApplied ?: meta.autoApplied)
        writeMeta(m)
        return m
    }

    // ---- layer Double Exposure per proyek
    fun deOverlayFile(id: String): File = File(dir(id), "de_overlay.bin")

    fun copyDeOverlay(id: String, uri: Uri) {
        ctx.contentResolver.openInputStream(uri)?.use { i -> deOverlayFile(id).outputStream().use { i.copyTo(it) } }
            ?: throw java.io.IOException("Tidak dapat membuka gambar layer")
    }

    fun copyDeAsset(id: String, asset: String) {
        ctx.assets.open(asset).use { i -> deOverlayFile(id).outputStream().use { i.copyTo(it) } }
    }

    fun saveDe(id: String, json: String, mask: ByteArray?) {
        atomicWrite(File(dir(id), "de.json"), json)
        if (mask != null) File(dir(id), "de_mask.bin").writeBytes(mask)
    }

    fun loadDeJson(id: String): JSONObject? = try {
        val f = File(dir(id), "de.json")
        if (f.exists() && deOverlayFile(id).exists()) JSONObject(f.readText()) else null
    } catch (_: Exception) {
        null
    }

    fun loadDeMask(id: String): ByteArray? = try {
        val f = File(dir(id), "de_mask.bin")
        if (f.exists()) f.readBytes() else null
    } catch (_: Exception) {
        null
    }

    fun clearDe(id: String) {
        File(dir(id), "de.json").delete()
        File(dir(id), "de_mask.bin").delete()
        deOverlayFile(id).delete()
    }

    // ---- koreksi manual mask rambut (add + keep, masing-masing w*h byte)
    fun saveHair(id: String, w: Int, h: Int, bytes: ByteArray) {
        atomicWrite(File(dir(id), "hair.json"), JSONObject().put("w", w).put("h", h).toString())
        File(dir(id), "hair_mask.bin").writeBytes(bytes)
    }

    /** Mengembalikan (w, h, bytes) atau null. */
    fun loadHair(id: String): Triple<Int, Int, ByteArray>? = try {
        val j = File(dir(id), "hair.json")
        val b = File(dir(id), "hair_mask.bin")
        if (j.exists() && b.exists()) {
            val o = JSONObject(j.readText())
            Triple(o.getInt("w"), o.getInt("h"), b.readBytes())
        } else null
    } catch (_: Exception) {
        null
    }

    fun saveCrop(id: String, spec: com.realshot.ai.engine.CropSpec) {
        val f = File(dir(id), "crop.json")
        if (spec.isIdentity) f.delete() else atomicWrite(f, spec.toJson())
    }

    fun loadCrop(id: String): com.realshot.ai.engine.CropSpec = try {
        val f = File(dir(id), "crop.json")
        if (f.exists()) com.realshot.ai.engine.CropSpec.fromJson(f.readText()) else com.realshot.ai.engine.CropSpec()
    } catch (_: Exception) {
        com.realshot.ai.engine.CropSpec()
    }

    fun saveThumb(id: String, bmp: Bitmap) {
        try {
            val s = 320f / maxOf(bmp.width, bmp.height)
            val t = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true) else bmp
            thumbFile(id).outputStream().use { t.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (t !== bmp) t.recycle()
        } catch (_: Exception) {
        }
    }

    fun rename(meta: ProjectMeta, name: String): ProjectMeta {
        val m = meta.copy(name = name.ifBlank { meta.name })
        writeMeta(m)
        return m
    }

    /** Duplikat proyek (gambar asli, parameter, layer Double Exposure) dengan id baru. */
    fun duplicate(meta: ProjectMeta): ProjectMeta {
        val id = UUID.randomUUID().toString().take(12)
        val now = System.currentTimeMillis()
        val src = dir(meta.id)
        val dst = dir(id)
        try {
            src.copyRecursively(dst, overwrite = false)
            val m = meta.copy(id = id, name = meta.name + " (salinan)", createdAt = now, updatedAt = now)
            writeMeta(m)
            return m
        } catch (e: Exception) {
            dst.deleteRecursively()
            throw e
        }
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
    }

    fun deleteAll() {
        root.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun clearTemp() {
        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun atomicWrite(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) {
            f.writeText(text)
            tmp.delete()
        }
    }
}

enum class ExportFormat(val label: String, val ext: String, val mime: String) {
    JPG("JPG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp"),
}

data class AppSettings(
    val previewLongSide: Int = 1280,
    val exportFormat: ExportFormat = ExportFormat.JPG,
    val jpegQuality: Int = 95,
    val keepMetadata: Boolean = true,
    val stripGps: Boolean = true,
    val autoSaveHistory: Boolean = true,
)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("realshot_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        previewLongSide = sp.getInt("preview", 1280),
        exportFormat = ExportFormat.values().firstOrNull { it.name == sp.getString("fmt", "JPG") } ?: ExportFormat.JPG,
        jpegQuality = sp.getInt("quality", 95),
        keepMetadata = sp.getBoolean("keepMeta", true),
        stripGps = sp.getBoolean("stripGps", true),
        autoSaveHistory = sp.getBoolean("history", true),
    )

    fun save(s: AppSettings) {
        sp.edit()
            .putInt("preview", s.previewLongSide).putString("fmt", s.exportFormat.name).putInt("quality", s.jpegQuality)
            .putBoolean("keepMeta", s.keepMetadata).putBoolean("stripGps", s.stripGps).putBoolean("history", s.autoSaveHistory)
            .apply()
    }
}
