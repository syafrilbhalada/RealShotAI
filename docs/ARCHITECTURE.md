# RealShot AI — Arsitektur

## Stack
- Kotlin 2.0 + Jetpack Compose (Material 3, tema gelap), minSdk 26, targetSdk 35.
- Pemrosesan gambar: pipeline CPU multi-thread murni Kotlin (tanpa NDK) — deterministik, dapat diuji di JVM, sama untuk preview dan export.
- Analisis AI on-device: ML Kit Face Detection (model dibundel, offline) + algoritma statistik piksel buatan sendiri.
- Penyimpanan: file privat per proyek (`original.*` tidak pernah ditimpa, `params.json` terpisah).

## Mengapa CPU, bukan OpenGL/Vulkan
Pipeline memakai blur skala besar, noise prosedural, mask kulit, dan render per-band untuk resolusi sangat tinggi. Versi CPU dapat
diverifikasi lewat unit test dan memberi hasil identik di preview/export. Port ke GPU (RenderScript pengganti / AGSL) adalah optimasi lanjutan, bukan syarat fungsi.

## Komponen
| Paket | Isi |
|---|---|
| `engine` | `Params` (parameter + JSON), `Curves` (monotone cubic LUT), `ImageProcessor` (pipeline), `DoubleExposureEngine` (blend, `BrushMask`, histogram), `Resample`, `Util` |
| `analysis` | `ImageAnalyzer` (metrik nyata), `SkinMaskBuilder` (mask kulit adaptif), `AutoParams` (analisis → parameter), `Presets` |
| `data` | `ImageIO` (decode + EXIF orientation), `ProjectStore`, `Prefs`, `FaceDetect` (ML Kit) |
| `provenance` | pembaca metadata/XMP/C2PA; SynthID selalu "Tidak dapat diverifikasi" |
| `export` | render resolusi penuh dari file asli, EXIF copy, MediaStore |
| `ui` | Compose: Home, Editor, Auto, Double Exposure, Presets, Riwayat, Pengaturan |

## Urutan pipeline (`ImageProcessor`)
aberasi kromatik halus → noise reduction (edge-aware) → detail (sharpen/texture/clarity/micro/edge, hanya luminance) + **skin detail** →
dehaze → white balance & exposure (linear light) → shadows/highlights/light balance → tone LUT (levels, brightness, contrast,
roll-off, fade, RGB curves) → HSL 8 band → saturation/vibrance → color balance / grading / split toning → **skin color & highlight** →
vignette → sensor noise + grain.

## Skin Realism
Mask: oval + kontur ML Kit, chroma referensi diukur dari wajah itu sendiri (median Cb/Cr), diperluas ke leher/tubuh, mata/alis/bibir dikecualikan.
Efek (hanya di dalam mask, hanya pada luminance): mikro-tekstur halus, pori-pori sebagai dip gaussian pada titik jitter non-periodik
(skala mengikuti lebar wajah, hanya di area yang sudah terlalu mulus), koreksi hue/saturasi ke rentang kulit natural, penurunan highlight spekular.
Tidak ada geometri yang digeser → identitas wajah tidak berubah.

## Batasan yang jujur
- "Indeks terlalu bersih" adalah heuristik, bukan detektor AI. Ambang (mis. energi detail kulit 0.010) belum dikalibrasi pada dataset foto nyata dan perlu disetel.
- Tekstur kulit disintesis secara prosedural, bukan hasil model generatif; kualitasnya bergantung pada mask dan ukuran wajah.
- SynthID tidak dapat diperiksa offline. Aplikasi tidak menghapus/menyamarkan watermark; edit piksel dapat mengubah kekuatannya, dan C2PA yang ada akan invalid setelah edit.
- Model tambahan yang akan meningkatkan kualitas (belum diintegrasikan): segmentasi kulit/rambut (mis. MediaPipe Selfie/Face Parsing, ±1–6 MB, TFLite) dan model enhancement wajah. Integrasi: tambahkan `.tflite` di `assets/`, ganti `SkinMaskBuilder` input.

## Roadmap
Fase 1–6 dari spesifikasi telah diimplementasikan (lihat README). Berikutnya: kalibrasi ambang dengan dataset, segmentasi TFLite, GPU path, instrumentation test.
