package com.realshot.ai.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.realshot.ai.analysis.FaceRegion
import com.realshot.ai.analysis.HairMaskBuilder
import com.realshot.ai.analysis.ImageAnalyzer
import com.realshot.ai.analysis.RegionBuilder
import com.realshot.ai.analysis.RegionSet
import com.realshot.ai.data.DeCompose
import com.realshot.ai.data.DeSpec
import com.realshot.ai.data.FaceDetect
import com.realshot.ai.data.ImageIO
import com.realshot.ai.data.PersonSegment
import com.realshot.ai.data.ProjectMeta
import com.realshot.ai.data.ProjectStore
import com.realshot.ai.data.Yuv
import com.realshot.ai.engine.CropOps
import com.realshot.ai.engine.CropSpec
import com.realshot.ai.engine.EditParams
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.HairEngine
import com.realshot.ai.engine.ImageProcessor
import com.realshot.ai.engine.Params
import com.realshot.ai.engine.RenderContext
import com.realshot.ai.engine.Resample
import com.realshot.ai.engine.SelectiveEngine
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class VideoOptions(
    /** Sisi terpanjang hasil (px); 0 = ukuran asli. */
    val maxLong: Int,
    /** Bit per piksel per frame untuk penentuan bitrate. */
    val bitsPerPixel: Float,
    /** Mask wajah/rambut/area dihitung ulang tiap N frame. */
    val refreshEvery: Int = 6,
    /** Potongan video: awal dan akhir dalam milidetik (akhir 0 = sampai selesai). */
    val startMs: Long = 0L,
    val endMs: Long = 0L,
)

class VideoResult(val uri: Uri, val width: Int, val height: Int, val bytes: Long, val frames: Int, val seconds: Float, val note: String)

class VideoCancelled : Exception("Dibatalkan")

/**
 * Export video: setiap frame didekode, diproses dengan pipeline yang sama seperti foto
 * (ImageProcessor → Rambut → Selektif → Double Exposure → crop), lalu di-encode ulang ke H.264/MP4.
 * Audio disalin apa adanya (tanpa encode ulang) bila formatnya didukung MP4.
 * Pemrosesan sepenuhnya di perangkat (CPU), tanpa jaringan.
 */
object VideoExporter {

    private const val TIMEOUT_US = 10_000L

    private class Masks(val skin: FloatArray?, val faceW: Float, val hair: FloatArray?, val regions: RegionSet?)

    private fun needsSkin(p: EditParams) = Params.group(Groups.SKIN).any { p[it.key] != it.default }

    private fun analyze(px: IntArray, w: Int, h: Int, needHair: Boolean, needSel: Boolean): Masks {
        val bmp = ImageIO.toBitmap(px, w, h)
        try {
            val det = FaceDetect.detect(bmp)
            val faces: List<FaceRegion> = det.faces
            val r = ImageAnalyzer.analyze(px, w, h, faces, max(w, h))
            val skin = if (r.skin.coverage > 0.005f) r.skin.mask else null
            val hm = if (needHair || needSel) try { HairMaskBuilder.build(px, w, h, faces, skin) } catch (_: Throwable) { null } else null
            var regions: RegionSet? = null
            if (needSel) {
                try {
                    val person = PersonSegment.segment(bmp)
                    regions = RegionBuilder.build(w, h, faces, skin, person, hm?.mask)
                } catch (_: Throwable) {
                }
            }
            return Masks(skin, r.skin.faceWidthFrac * w, hm?.mask, regions)
        } finally {
            bmp.recycle()
        }
    }

    private fun trim(px: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        if (w == nw && h == nh) return px
        val out = IntArray(nw * nh)
        for (y in 0 until nh) System.arraycopy(px, y * w, out, y * nw, nw)
        return out
    }

    fun export(
        ctx: Context, store: ProjectStore, meta: ProjectMeta, params: EditParams, crop: CropSpec, de: DeSpec?,
        o: VideoOptions, onProgress: (Float, String) -> Unit, cancelled: () -> Boolean,
    ): VideoResult {
        val src = store.videoFile(meta)
        if (!src.exists()) throw java.io.IOException("File video proyek tidak ditemukan")
        val tmp = File(ctx.cacheDir, "video_${System.currentTimeMillis()}.mp4")

        val extractor = MediaExtractor()
        var audioEx: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(src.absolutePath)
            var vIdx = -1; var aIdx = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (vIdx < 0 && mime.startsWith("video/")) vIdx = i
                if (aIdx < 0 && mime.startsWith("audio/")) aIdx = i
            }
            if (vIdx < 0) throw java.io.IOException("Tidak ada trek video")
            val vfmt = extractor.getTrackFormat(vIdx)
            val mime = vfmt.getString(MediaFormat.KEY_MIME)!!
            val cw = vfmt.getInteger(MediaFormat.KEY_WIDTH)
            val ch = vfmt.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (vfmt.containsKey(MediaFormat.KEY_ROTATION)) vfmt.getInteger(MediaFormat.KEY_ROTATION) else 0
            val rot90 = ((rotation / 90) % 4 + 4) % 4
            val fps = if (vfmt.containsKey(MediaFormat.KEY_FRAME_RATE)) vfmt.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(5, 60) else 30
            val durUs = if (vfmt.containsKey(MediaFormat.KEY_DURATION)) vfmt.getLong(MediaFormat.KEY_DURATION) else meta.durationMs * 1000L
            val hd = max(cw, ch) >= 1280
            val startUs = (o.startMs * 1000L).coerceAtLeast(0L)
            val endUs = if (o.endMs > o.startMs) o.endMs * 1000L else Long.MAX_VALUE
            val spanUs = (min(endUs, durUs) - startUs).coerceAtLeast(1L)

            // ukuran proses (setelah rotasi tampilan) dan ukuran akhir (setelah crop, genap)
            val dW = if (rot90 and 1 == 1) ch else cw
            val dH = if (rot90 and 1 == 1) cw else ch
            val (pw, ph) = if (o.maxLong > 0) Resample.fitSize(dW, dH, o.maxLong) else dW to dH
            val (rw, rh) = CropOps.outputSize(pw, ph, crop)
            val ow = max(2, rw and 1.inv())
            val oh = max(2, rh and 1.inv())

            val needSkin = needsSkin(params)
            val needHair = HairEngine.isActive(params)
            val needSel = SelectiveEngine.isActive(params)
            val needMasks = needSkin || needHair || needSel

            // layer Double Exposure dihitung sekali (posisi tetap pada seluruh frame)
            var deOverlay: android.graphics.Bitmap? = null
            var deLayer: IntArray? = null
            var deMask: FloatArray? = null
            if (de != null && de.overlayFile.exists()) {
                deOverlay = ImageIO.decode(de.overlayFile, max(pw, ph))
                deLayer = DeCompose.layerPixels(deOverlay, pw, ph, de.tx, de.ty, de.scale, de.rotation)
                deMask = DeCompose.maskFor(de, pw, ph)
            }

            // ---- encoder
            val bitrate = (ow.toLong() * oh * fps * o.bitsPerPixel).toLong().coerceIn(800_000L, 40_000_000L).toInt()
            val efmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, ow, oh).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(efmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()

            // ---- decoder
            vfmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val dec = MediaCodec.createDecoderByType(mime)
            decoder = dec
            dec.configure(vfmt, null, null, 0)
            dec.start()
            extractor.selectTrack(vIdx)
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val mux = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            var videoTrack = -1
            var audioTrack = -1
            var audioNote = ""
            if (aIdx >= 0) {
                audioEx = MediaExtractor().also { it.setDataSource(src.absolutePath); it.selectTrack(aIdx) }
            }

            val info = MediaCodec.BufferInfo()
            val einfo = MediaCodec.BufferInfo()
            var encoderEos = false
            var frames = 0
            var masks: Masks? = null

            fun drainEncoder() {
                while (true) {
                    val i = enc.dequeueOutputBuffer(einfo, 0)
                    when {
                        i == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                        i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = mux.addTrack(enc.outputFormat)
                            val ae = audioEx
                            if (ae != null) {
                                try { audioTrack = mux.addTrack(ae.getTrackFormat(aIdx)) } catch (e: Exception) { audioTrack = -1; audioNote = " Audio tidak disertakan (format tidak didukung MP4)." }
                            }
                            mux.start(); muxerStarted = true
                        }
                        i >= 0 -> {
                            val buf = enc.getOutputBuffer(i)
                            if (buf != null && einfo.size > 0 && (einfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                buf.position(einfo.offset); buf.limit(einfo.offset + einfo.size)
                                mux.writeSampleData(videoTrack, buf, einfo)
                            }
                            enc.releaseOutputBuffer(i, false)
                            if ((einfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) { encoderEos = true; return }
                        }
                    }
                }
            }

            fun encodeFrame(argb: IntArray, ptsUs: Long) {
                var idx = enc.dequeueInputBuffer(TIMEOUT_US)
                while (idx < 0) {
                    if (cancelled()) throw VideoCancelled()
                    drainEncoder()
                    idx = enc.dequeueInputBuffer(TIMEOUT_US)
                }
                val img = enc.getInputImage(idx) ?: throw java.io.IOException("Encoder tidak menyediakan buffer gambar")
                val p = img.planes
                Yuv.fromArgb(argb, ow, oh, p[0].buffer, p[0].rowStride, p[1].buffer, p[2].buffer, p[1].rowStride, p[1].pixelStride, hd)
                enc.queueInputBuffer(idx, 0, ow * oh * 3 / 2, ptsUs, 0)
                drainEncoder()
            }

            fun processFrame(raw: IntArray, rawW: Int, rawH: Int, index: Int): IntArray {
                var px = raw; var w = rawW; var h = rawH
                if (rot90 != 0) { val r = CropOps.apply(px, w, h, CropSpec(rot90 = rot90)); px = r.px; w = r.w; h = r.h }
                if (w != pw || h != ph) { px = Resample.argb(px, w, h, pw, ph); w = pw; h = ph }
                if (needMasks && (masks == null || index % max(1, o.refreshEvery) == 0)) {
                    masks = analyze(px, w, h, needHair, needSel)
                }
                val m = masks
                var out = ImageProcessor.render(px, w, h, params, RenderContext(m?.skin, m?.faceW ?: 0f, seed = 20240611 + index * 7919))
                if (needHair && m?.hair != null) out = HairEngine.apply(out, w, h, params, m.hair, m.skin)
                if (needSel && m?.regions != null) {
                    val mm = HashMap<String, FloatArray>()
                    for (k in SelectiveEngine.activeRegions(params)) {
                        (if (k == "hair") m.hair else m.regions.masks[k])?.let { mm[k] = it }
                    }
                    if (mm.isNotEmpty()) out = SelectiveEngine.apply(out, w, h, params, mm)
                }
                if (deOverlay != null && de != null) out = DeCompose.compose(out, w, h, de, deOverlay, deLayer, deMask)
                if (!crop.isIdentity) { val c = CropOps.apply(out, w, h, crop); out = c.px; w = c.w; h = c.h }
                return trim(out, w, h, ow, oh)
            }

            // ---- loop utama
            var inputDone = false
            var decoderDone = false
            while (!decoderDone) {
                if (cancelled()) throw VideoCancelled()
                if (!inputDone) {
                    val ii = dec.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        val ib = dec.getInputBuffer(ii)!!
                        val n = extractor.readSampleData(ib, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(ii, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (oi >= 0) {
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val pts = info.presentationTimeUs
                    if (info.size > 0 && pts > endUs) {
                        dec.releaseOutputBuffer(oi, false)
                        decoderDone = true
                    } else if (info.size > 0 && pts >= startUs) {
                        val image = dec.getOutputImage(oi)
                        if (image != null) {
                            val rect = image.cropRect
                            val pl = image.planes
                            val raw = Yuv.toArgb(
                                pl[0].buffer, pl[0].rowStride, pl[1].buffer, pl[2].buffer, pl[1].rowStride, pl[1].pixelStride,
                                rect.left, rect.top, rect.width(), rect.height(), hd,
                            )
                            val rw0 = rect.width(); val rh0 = rect.height()
                            image.close()
                            dec.releaseOutputBuffer(oi, false)
                            val out = processFrame(raw, rw0, rh0, frames)
                            encodeFrame(out, pts - startUs)
                            frames++
                            onProgress(((pts - startUs).toFloat() / spanUs).coerceIn(0f, 0.98f), "Memproses frame $frames")
                        } else dec.releaseOutputBuffer(oi, false)
                    } else dec.releaseOutputBuffer(oi, false)
                    if (eos) decoderDone = true
                }
            }

            // akhiri encoder
            var ei = enc.dequeueInputBuffer(TIMEOUT_US)
            while (ei < 0) { drainEncoder(); ei = enc.dequeueInputBuffer(TIMEOUT_US) }
            enc.queueInputBuffer(ei, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            while (!encoderEos) { if (cancelled()) throw VideoCancelled(); drainEncoder() }
            if (!muxerStarted || frames == 0) throw java.io.IOException("Tidak ada frame yang berhasil diproses")

            // salin audio
            var audioCopied = false
            val ae = audioEx
            if (ae != null && audioTrack >= 0) {
                val afmt = ae.getTrackFormat(aIdx)
                val buf = ByteBuffer.allocate(if (afmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) max(afmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), 64 * 1024) else 256 * 1024)
                val ai = MediaCodec.BufferInfo()
                if (startUs > 0) ae.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                while (true) {
                    buf.clear()
                    val n = ae.readSampleData(buf, 0)
                    if (n < 0 || ae.sampleTime > endUs) break
                    if (ae.sampleTime < startUs) { ae.advance(); continue }
                    ai.set(0, n, ae.sampleTime - startUs, if ((ae.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    mux.writeSampleData(audioTrack, buf, ai)
                    ae.advance()
                }
                audioCopied = true
            }
            onProgress(0.99f, "Menyimpan ke galeri")
            mux.stop(); muxerStarted = false
            val uri = saveToGallery(ctx, tmp, meta.name)
            val note = "Video di-encode ulang H.264 ${ow}×${oh}, $fps fps." +
                (if (audioCopied) " Audio disalin tanpa encode ulang." else if (aIdx < 0) " Video asli tanpa audio." else audioNote) +
                if (needMasks) " Mask wajah/rambut/area dihitung ulang tiap ${o.refreshEvery} frame; koreksi kuas manual tidak ikut karena posisinya khusus frame acuan." else ""
            return VideoResult(uri, ow, oh, tmp.length(), frames, if (durUs > 0) spanUs / 1_000_000f else frames / fps.toFloat(), note)
        } finally {
            try { decoder?.stop() } catch (_: Throwable) {}
            try { decoder?.release() } catch (_: Throwable) {}
            try { encoder?.stop() } catch (_: Throwable) {}
            try { encoder?.release() } catch (_: Throwable) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
            try { audioEx?.release() } catch (_: Throwable) {}
            tmp.delete()
        }
    }

    private fun saveToGallery(ctx: Context, file: File, baseName: String): Uri {
        val safe = baseName.replace(Regex("[^A-Za-z0-9 _.-]"), "").trim().ifBlank { "video" }.replace(' ', '_')
        val name = "RealShot_${safe}_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/RealShotAI")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = ctx.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw java.io.IOException("Tidak dapat membuat berkas video di galeri")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw java.io.IOException("Tidak dapat menulis ke galeri")
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, v, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
