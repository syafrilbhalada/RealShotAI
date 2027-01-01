# RealShot

Aplikasi Android (Kotlin + Compose) untuk mengubah gambar hasil generative AI menjadi tampilan foto kamera smartphone, dengan pemrosesan 100% di perangkat.

## Fitur
- **Auto Realism Engine** — analisis nyata (wajah, kulit, eksposur, WB, kontras, saturasi, ketajaman, noise, artefak JPEG, distribusi cahaya) → parameter berbeda untuk tiap gambar, lengkap dengan ringkasan & alasan tiap parameter.
- **Skin Realism** — tekstur/pori, anti plastik, koreksi warna, kontrol highlight; hanya di dalam mask kulit.
- **Editor** — 60+ slider, Tone Curve & RGB Curves (titik dapat digeser), HSL 8 band, Color Balance, Color Grading, Split Toning, histogram RGB/luminance, undo/redo.
- **Before/After** — slider, split, berdampingan, zoom sinkron, layar penuh, reset.
- **Double Exposure Studio (terpadu di editor, tab "Double Exposure")** — foto yang sedang diedit otomatis menjadi Image 1 (semua slider edit tetap berlaku); pilih Image 2, 9 blend mode, opacity, posisi/skala/rotasi (gestur), feather, erase/restore brush, gradient mask, template. Layer tersimpan bersama proyek dan ikut ter-export pada resolusi penuh.
- **9 Smart Preset** adaptif + intensitas.
- **Provenance** — membaca EXIF/XMP/C2PA; SynthID: "Tidak dapat diverifikasi".
- **Export** JPG/PNG/WebP, resolusi asli/4096/custom, EXIF disalin, GPS dihapus opsional, simpan ke Galeri, share.

## Build
Android Studio (Ladybug+) → Open folder ini → Run. Atau CLI dengan Gradle 8.11+ dan JDK 17: `gradle :app:assembleDebug`.
Tes JVM: `gradle :app:testDebugUnitTest`.

## GitHub Actions (APK)
`.github/workflows/build-apk.yml` menjalankan unit test, membangun APK debug + release, dan mengunggahnya sebagai artefak `RealShotAI-apk`.
Push tag `v*` (mis. `v0.0.2`) untuk membuat GitHub Release berisi APK.
Tanda tangan release: tambahkan secrets `RS_KEYSTORE_B64` (base64 keystore), `RS_KEYSTORE_PASSWORD`, `RS_KEY_ALIAS`, `RS_KEY_PASSWORD`.
Tanpa secrets, release memakai debug key (untuk sideload/uji).

## Status
Mesin gambar, analisis, preset, kuas, dan parameter diuji dengan unit test JVM. Lapisan UI Android dikompilasi pertama kali oleh CI.
Lihat `docs/ARCHITECTURE.md` untuk batasan dan roadmap.


## Versi 0.0.2
- Double Exposure dipindah ke dalam menu Edit (tanpa memuat gambar baru sebagai Image 1).
- Tampilan baru: palet gelap lebih tegas, tab alat bergaris bawah, kontrol perbandingan berbentuk pil, hero di Home.
- Slider tipis (jalur 2 dp) dengan pengisian dari titik nol untuk nilai +/-.

## Versi 0.0.3 (tahap 1)
- Nama aplikasi menjadi **RealShot** (package `com.realshot.ai` tidak diubah agar data lama tetap kompatibel).
- Auto Adjustment Strength: Subtle / Natural (default) / Balanced / Strong.
- Photo Diagnostic (di layar Auto): laporan per aspek dari metrik gambar + tombol Apply Recommended Settings. Panduan koreksi, bukan klaim keaslian foto.
- Profil kamera smartphone (Front / Main / Portrait / Night) di tab Kamera editor.
- Preset pengguna: simpan, ubah nama, hapus, atur intensitas, bagikan/impor sebagai teks, dan Smart Preset Generator dari analisis gambar. Preset menyimpan parameter, bukan gambar.
- Duplikat proyek.

### Belum dikerjakan (butuh model/library baru atau pekerjaan besar)
Double Exposure multi-layer, AI Subject Mask, Selective Editing per area (rambut/pakaian/latar), Restore Previous Version, ekspor HEIC, akselerasi GPU, Full-Resolution Preview, verifikasi SynthID resmi (tidak ada API publik).

### Sengaja tidak dibuat
Metadata kamera palsu pada hasil export. Aplikasi hanya menyalin/menghapus EXIF asli dan tidak memalsukan asal gambar.

## Versi 0.0.3 (lanjutan)
- **Advanced Hair Realism Engine**: mask rambut heuristik (warna + posisi wajah) dengan kuas/penghapus manual, 19 kontrol, 5 gaya, integrasi Auto Realism, Photo Diagnostic, export, dan Hair Realism Check.
- **Selective Editing** (tab "Selektif"): Face, Skin, Hair, Eyes, Lips, Clothes, Background, masing-masing 7 penyesuaian. Mask: kontur ML Kit Face, mask kulit, mask rambut, dan ML Kit Selfie Segmentation (on-device) untuk orang/latar. Background dan Clothes hanya tersedia bila ada orang terdeteksi; Clothes = bagian tubuh yang bukan kulit/wajah/rambut.

## Versi 0.0.4
- **Crop non-destruktif** (tab "Crop"): rasio (Bebas, Asli, 1:1, 4:5, 3:4, 2:3, 9:16, 16:9, 3:2, 4:3, 5:4), putar 90°, flip, luruskan (otomatis diperbesar agar tanpa sudut kosong), kotak crop digeser langsung di atas gambar. Disimpan per proyek (`crop.json`) dan ikut diterapkan saat export. Saat tab Rambut/Selektif/Double aktif, gambar ditampilkan tanpa crop supaya koordinat kuas tetap cocok.
- **Tampilan lebih luas**: kanvas mengisi seluruh area editor; bilah navigasi bawah disembunyikan di editor (menu ☰ di kiri atas membawa ke layar lain). Semua menu edit tampil sebagai popup transparan di atas gambar; ketuk tab yang sedang aktif untuk menutup/membuka popup.
- **Pengeditan video**: Import Video → proyek video. Seluruh tab edit foto bekerja pada satu *frame acuan* (dapat diganti di tab "Video"). Export memproses setiap frame dengan pipeline yang sama (pengaturan global, kulit, rambut, selektif, Double Exposure, crop) lalu meng-encode ulang ke H.264/MP4; audio disalin tanpa encode ulang.
  - Pemrosesan CPU di perangkat: klip pendek dan 720p paling nyaman; 1080p ke atas bisa lama.
  - Mask wajah/rambut/area dihitung ulang tiap 6 frame (bukan tiap frame). Koreksi kuas rambut manual tidak ikut karena khusus frame acuan.
  - Belum ada: pemotongan durasi (trim), video HDR/10-bit, dan stabilisasi. Belum diuji pada perangkat nyata.
- **Gaya rambut**: chip gaya kini menandai gaya aktif, menyorot area terpengaruh sebentar, memberi pesan bila mask rambut kosong, efek lebih kuat, dan ada gaya baru "Thin Hair" serta "Tanpa gaya".
- **Kuas rambut**: cubit dua jari untuk zoom/geser saat kuas aktif (satu jari tetap melukis).

## Versi 0.0.5
- Satu layar editor: menu Buka, Auto, Preset, Riwayat, dan Atur muncul sebagai lembar dari bawah, bukan halaman terpisah.
- Konfirmasi sebelum keluar. Tombol kembali lebih dulu menutup lembar/panel; perubahan tertunda ditulis sebelum aplikasi ditutup.
- Tampilan: ikon garis buatan sendiri untuk menu dan alat, bilah atas ringkas, aksi (undo, redo, reset, bandingkan, layar penuh, asal gambar) di bawah.
- Tahan gambar untuk melihat versi asli; titik penanda pada alat yang sudah diubah; tombol Reset per alat.

## Versi 0.0.6
- Kuas dan hapus lebih ringan: selama jari menggores hanya jejaknya yang digambar; render dijalankan saat jari diangkat, dan hasil pengaturan global dipakai ulang.
- Cubit dan ketuk dua kali memperbesar ke arah titik jari, termasuk saat menskala Image 2 pada Double Exposure.
- 8 preset baru: Golden Hour, Clean Bright, Moody Dark, Cinematic, Vintage, Makanan, Foto Kiriman Chat, Hitam Putih.
- Export video bisa memotong durasi (awal dan akhir); audio ikut terpotong.
