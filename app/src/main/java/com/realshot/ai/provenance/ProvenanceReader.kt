package com.realshot.ai.provenance

import androidx.exifinterface.media.ExifInterface
import java.io.File

enum class CheckStatus { FOUND, NOT_FOUND_IN_SCANNED, UNVERIFIABLE }

class ProvenanceItem(val title: String, val status: CheckStatus, val detail: String)

class ProvenanceReport(val items: List<ProvenanceItem>, val metadata: List<Pair<String, String>>)

/**
 * Pembaca provenance yang jujur:
 *  - membaca metadata (EXIF/XMP/PNG) yang benar-benar ada pada file;
 *  - mendeteksi KEBERADAAN penanda Content Credentials (C2PA/JUMBF) — bukan memverifikasi tanda tangannya;
 *  - SynthID adalah watermark tak kasat mata di piksel; tidak ada verifikator offline publik,
 *    sehingga statusnya selalu "Tidak dapat diverifikasi" (bukan klaim "tidak ada watermark").
 * Modul ini hanya MEMBACA. Aplikasi tidak pernah mencoba menghapus atau memanipulasi watermark.
 */
object ProvenanceReader {

    private val EXIF_TAGS = listOf(
        "Make", "Model", "Software", "DateTime", "DateTimeOriginal", "Artist", "Copyright",
        "ImageDescription", "UserComment", "LensModel", "FNumber", "ExposureTime", "FocalLength",
    )

    fun read(file: File): ProvenanceReport {
        val head = readBytes(file, 2_000_000)
        val items = ArrayList<ProvenanceItem>()
        val meta = ArrayList<Pair<String, String>>()

        try {
            val exif = ExifInterface(file.absolutePath)
            for (t in EXIF_TAGS) {
                val v = exif.getAttribute(t)
                if (!v.isNullOrBlank()) meta += t to v.trim().take(300)
            }
            if (exif.latLong != null) meta += "GPS" to "Ada koordinat lokasi (disembunyikan saat export bila 'hapus GPS' aktif)"
        } catch (_: Exception) {
        }

        val text = String(head, Charsets.ISO_8859_1)
        val hasXmp = text.contains("<x:xmpmeta") || text.contains("XML:com.adobe.xmp")
        val hasC2paBox = text.contains("c2pa") && (text.contains("jumb") || text.contains("caBX") || text.contains("jumd"))
        val hasContentCredStr = text.contains("contentcredentials", ignoreCase = true) || text.contains("Content Credentials", ignoreCase = true)

        val sourceTypes = Regex("""(?:DigitalSourceType|digitalsourcetype)[^"'<>\n]{0,80}?(trainedAlgorithmicMedia|compositeWithTrainedAlgorithmicMedia|algorithmicMedia|digitalCapture)""")
            .findAll(text).map { it.groupValues[1] }.toSet()
        val aiMarker = text.contains("trainedAlgorithmicMedia")

        items += if (hasC2paBox || hasContentCredStr) {
            ProvenanceItem(
                "Content Credentials (C2PA)", CheckStatus.FOUND,
                "Penanda manifest C2PA/JUMBF terdeteksi di file ini. Aplikasi hanya mendeteksi keberadaannya; validasi tanda tangan kriptografis tidak dilakukan di sini.",
            )
        } else {
            ProvenanceItem(
                "Content Credentials (C2PA)", CheckStatus.NOT_FOUND_IN_SCANNED,
                "Tidak ada penanda C2PA pada bagian file yang dipindai. Ini belum membuktikan gambar tidak pernah memilikinya (mis. hilang saat tangkapan layar / kompresi ulang).",
            )
        }

        items += if (sourceTypes.isNotEmpty() || aiMarker) {
            val label = if (aiMarker) "trainedAlgorithmicMedia (dihasilkan/dimodifikasi oleh model AI generatif)" else sourceTypes.joinToString()
            ProvenanceItem("Penanda sumber digital (IPTC/XMP)", CheckStatus.FOUND, "Metadata menyatakan: $label")
        } else if (hasXmp) {
            ProvenanceItem("Penanda sumber digital (IPTC/XMP)", CheckStatus.NOT_FOUND_IN_SCANNED, "XMP ada, tetapi tanpa field DigitalSourceType.")
        } else {
            ProvenanceItem("Penanda sumber digital (IPTC/XMP)", CheckStatus.NOT_FOUND_IN_SCANNED, "Tidak ada paket XMP pada bagian file yang dipindai.")
        }

        items += ProvenanceItem(
            "SynthID (watermark tak kasat mata)", CheckStatus.UNVERIFIABLE,
            "Tidak dapat diverifikasi. SynthID tertanam di piksel dan hanya dapat dicek lewat layanan/alat resmi penyedianya; tidak ada pemeriksaan offline di aplikasi ini. Status ini BUKAN kesimpulan bahwa gambar tidak memiliki watermark.",
        )

        return ProvenanceReport(items, meta)
    }

    private fun readBytes(f: File, max: Int): ByteArray {
        f.inputStream().use { s ->
            val buf = ByteArray(minOf(max.toLong(), f.length()).toInt())
            var off = 0
            while (off < buf.size) {
                val n = s.read(buf, off, buf.size - off)
                if (n <= 0) break
                off += n
            }
            return if (off == buf.size) buf else buf.copyOf(off)
        }
    }

    val integrityNote =
        "Edit piksel (eksposur, warna, tekstur) membuat tanda tangan Content Credentials asli tidak lagi valid. " +
            "RealShot AI tidak menghapus atau memalsukan penanda asal; metadata EXIF yang ada disalin ke JPG hasil export bila opsi 'pertahankan metadata' aktif. " +
            "Hasil export tidak pernah diberi identitas kamera palsu."
}
