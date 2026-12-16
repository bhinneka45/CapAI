# CapAI

Editor video Android buatan sendiri (Kotlin, Jetpack Compose, Media3). Alurnya mengikuti
kebiasaan editor video ponsel; nama, ikon, warna, dan aset harus milik sendiri.
Jawab dan tulis teks antarmuka dalam bahasa Indonesia.

## Cara kerja
- Kerjakan per tahap (lihat README). Di akhir tiap tahap, berhenti dan minta konfirmasi.
- Satu tahap satu branch. Gabung ke `main` setelah pengguna mencoba di HP dan menyatakan aman.
- Jangan menyatakan fitur sudah berhasil sebelum ada buktinya: tes CI, atau hasil uji di HP.

## Build dan tes
- Perintah: `gradle testDebugUnitTest assembleDebug` (Gradle 8.14.3, JDK 17, tanpa wrapper).
- Build dilakukan GitHub Actions (`.github/workflows/build.yml`) pada setiap push.
- Kalau lingkungan kerja tidak punya Android SDK, cek hasil lewat check-runs:
  `gh api repos/bhinneka45/CapAI/commits/<sha>/check-runs`, lalu `.../check-runs/<id>/annotations`.
- Repo memakai object format SHA-256, jadi `actions/checkout` diganti `git clone` biasa.
- Cermin Maven Central di `settings.gradle.kts` dipakai untuk menghindari galat 429.

## Struktur (`app/src/main/java/com/bhinneka/capai/`)
- `Timeline.kt`: model klip dan riwayat. Kotlin murni, tanpa Android, wajib bertes.
- `EditorViewModel.kt`: status editor dan pemutar. `TimelineView.kt`: gambar timeline.
- `HomeScreen.kt`, `EditorScreen.kt`, `Preview.kt`, `ExportDialog.kt`: tampilan.
- `TextRenderer.kt`: satu-satunya penggambar teks, dipakai pratinjau dan ekspor.
  `TimelineTextOverlay.kt` menempelkannya saat ekspor.
- `Exporter.kt`: ekspor dengan Media3 Transformer. `GalleryStore.kt`: simpan ke Galeri.
- `ProjectCodec.kt` (murni, bertes) dan `ProjectStore.kt`: proyek tersimpan otomatis.
  Kalau bentuk `Clip` berubah, proyek versi lama harus tetap bisa dibuka.
- `FilterEffects.kt`: efek filter untuk ekspor. `FilterPreview.kt`: padanannya untuk pratinjau
  (`ExoPlayer.setVideoEffects` tidak tampil di Poco X8 Pro Max). Ubah keduanya bersamaan.
- Waktu klip: `startMs`/`endMs` adalah waktu video sumber, `durationMs` waktu timeline (dibagi
  `speed`). Jangan mencampur keduanya; pakai `Clip.sourceTime()`.
- `Stickers.kt`: bentuk stiker (buatan sendiri) dan `LayerRenderer` (stiker lalu teks).
  `FadeOverlay.kt`: penutup layar transisi saat ekspor; pratinjau memakai `Timeline.fadeAt` yang sama.
- `ExportSettings.kt`: pilihan resolusi, fps, dan bitrate.
- `CrashLog.kt`: catatan galat di HP.
- `Updater.kt` dan `SettingsDialog.kt`: pembaruan dari halaman Releases.
- Tes ada di `app/src/test/java/com/bhinneka/capai/`.

## Gaya kode
- Nama kelas dan fungsi bahasa Inggris, komentar dan pesan pengguna bahasa Indonesia.
- Komentar hanya untuk alasan yang tidak terlihat dari kodenya.
- Logika baru dipisah dari tampilan supaya bisa dites, termasuk kasus gagalnya.

## Larangan
- Jangan pernah commit kunci tanda tangan, kata sandi, token, atau API key. Repo ini publik.
- Jangan menyalin logo, aset, template, atau musik milik aplikasi lain.
- Tanya dulu sebelum menghapus fitur atau data pengguna.
- Jangan mengganti kunci tanda tangan: pengguna harus memasang ulang dan datanya hilang.

## Rilis
- Secrets `KEYSTORE_BASE64` dan `KEYSTORE_PASSWORD` (alias `capai`). Tanpa keduanya, CI hanya
  mengetes dan membangun, tidak menerbitkan.
- Dengan secrets, setiap push kode menerbitkan `CapAI.apk` dan `version.json` ke Releases.
  `versionCode` = nomor run + 100. Naikkan `versionName` kalau fitur berubah.

## Catatan teknis
- Encoder H.264 tidak menerima HDR: setiap encode ulang harus tone-map ke SDR.
- Encoder bisa "berhasil" tetapi menulis gambar hitam (terlihat di 4K, Poco X8 Pro Max), jadi
  hasil selalu diperiksa (`OutputCheck.kt`) sebelum disimpan.
- Jangan pakai `FrameDropEffect` bawaan (androidx/media#3534); pakai `FrameLimitEffect`.
- "Asli" hanya disalin tanpa encode kalau satu klip utuh tanpa teks, musik, dan ubahan volume.
- Belum diuji khusus: gabungan klip HDR dengan SDR, dan klip beda rasio.

- Pratinjau memutar klip sebagai daftar putar ExoPlayer. Di sambungan klip masih ada bunyi "tuk" kecil
  pada audio asli; sudah dicoba buffer audio dan prewarming decoder, belum hilang sepenuhnya. Pemutar
  `CompositionPlayer` (branch `tahap-4b4`) dicoba dan dibatalkan: butuh `setDurationUs` pada tiap
  `EditedMediaItem` dan hanya menerima `Surface`, bukan `TextureView`. Belum diuji sampai tuntas di HP.

## Checklist 6 lapis
1. Rules file: file ini. Perbarui kalau aturan atau struktur berubah.
2. Test: logika timeline sudah. Ekspor tetap dites di HP.
3. Database: satu proyek tersimpan di HP (`proyek.json`).
4. Rahasia: kunci di GitHub Secrets.
5. Deploy: Releases dan pembaruan dari aplikasi.
6. Monitoring: catatan galat di HP dengan tombol bagikan (crash native tidak tercatat).
