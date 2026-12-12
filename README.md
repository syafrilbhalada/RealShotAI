# RealShot AI

Aplikasi Android (Kotlin + Compose) untuk mengubah gambar hasil generative AI menjadi tampilan foto kamera smartphone, dengan pemrosesan 100% di perangkat.

## Fitur
- **Auto Realism Engine** — analisis nyata (wajah, kulit, eksposur, WB, kontras, saturasi, ketajaman, noise, artefak JPEG, distribusi cahaya) → parameter berbeda untuk tiap gambar, lengkap dengan ringkasan & alasan tiap parameter.
- **Skin Realism** — tekstur/pori, anti plastik, koreksi warna, kontrol highlight; hanya di dalam mask kulit.
- **Editor** — 60+ slider, Tone Curve & RGB Curves (titik dapat digeser), HSL 8 band, Color Balance, Color Grading, Split Toning, histogram RGB/luminance, undo/redo.
- **Before/After** — slider, split, berdampingan, zoom sinkron, layar penuh, reset.
- **Double Exposure Studio** — 9 blend mode, opacity, posisi/skala/rotasi (gestur), feather, erase/restore brush, gradient mask, template.
- **9 Smart Preset** adaptif + intensitas.
- **Provenance** — membaca EXIF/XMP/C2PA; SynthID: "Tidak dapat diverifikasi".
- **Export** JPG/PNG/WebP, resolusi asli/4096/custom, EXIF disalin, GPS dihapus opsional, simpan ke Galeri, share.

## Build
Android Studio (Ladybug+) → Open folder ini → Run. Atau CLI dengan Gradle 8.11+ dan JDK 17: `gradle :app:assembleDebug`.
Tes JVM: `gradle :app:testDebugUnitTest`.

## GitHub Actions (APK)
`.github/workflows/build-apk.yml` menjalankan unit test, membangun APK debug + release, dan mengunggahnya sebagai artefak `RealShotAI-apk`.
Push tag `v*` (mis. `v1.0.0`) untuk membuat GitHub Release berisi APK.
Tanda tangan release: tambahkan secrets `RS_KEYSTORE_B64` (base64 keystore), `RS_KEYSTORE_PASSWORD`, `RS_KEY_ALIAS`, `RS_KEY_PASSWORD`.
Tanpa secrets, release memakai debug key (untuk sideload/uji).

## Status
Mesin gambar, analisis, preset, kuas, dan parameter diuji dengan unit test JVM. Lapisan UI Android dikompilasi pertama kali oleh CI.
Lihat `docs/ARCHITECTURE.md` untuk batasan dan roadmap.
