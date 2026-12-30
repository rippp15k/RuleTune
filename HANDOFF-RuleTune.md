# HANDOFF RuleTune (per 29 Desember 2026)

Baca seluruh dokumen ini, lalu audit kode sebelum mengubah apa pun. Pakai bersama `RuleTune-source.zip` terbaru.

## 1. Cara kerja dengan pemilik
- Bahasa Indonesia santai (lu/gw, gaul), pakai "ga" bukan "gak", hindari gaya bahasa yang kerasa AI. Jawaban pendek. Ia kerja dari HP (Redmi Note 15, MIUI, Android 13+).
- Tanya dulu untuk keputusan penting. Izin dulu sebelum memasang apa pun.
- Jangan klaim "selesai"/"jalan" untuk yang belum di-build atau dites.
- Tampilan Now Playing dan lirik/banner lirik (gaya Apple Music) jangan diubah kecuali diminta.
- Efek pencarian (tombol geser ke kiri, banner lagu turun) jangan disentuh.
- Teks di app: baku, ringkas, ikon vektor (Ionicons di `ui/icon/`), bukan karakter font.

## 2. Proyek
- Turunan SimpMusic 2.8.0, GPL-3.0 (LICENSE dan kredit wajib dipertahankan). Kotlin + Compose Multiplatform, Media3, Koin.
- Nama app **RuleTune**, pembuat **rippp15k**. Repo publik `rippp15k/RuleTune` (dulu RvxMusic; jangan buat repo baru bernama RvxMusic karena app lama mengandalkan pengalihan).
- applicationId `com.rvx.music`, namespace `com.maxrave.simpmusic`. Jangan diganti.
- Modul: `composeApp` (UI), `androidApp` (entry + Welcome, Sync, Import, UpdateCheck, dll.), `core/domain`, `core/data`, `core/media/media3`, `core/service/*`.

## 3. Build dan rilis
- Upload zip source LENGKAP ke `drop/` lewat web GitHub. `apply-zip.yml` ekstrak (rsync --delete, kecuali `.git`, `.github`, `drop`), lalu `build.yml`.
- `.github` tidak bisa diubah lewat zip; edit di web GitHub. `build.yml` terbaru menghasilkan `RuleTune-*.apk` plus salinan `RvxMusic-universal.apk` untuk app lama. Pastikan pemilik sudah menempelnya.
- Secret Actions: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`. Kunci `rvx.jks` disimpan pemilik, jangan ganti.
- Rilis `build-N`, versionName `2.8.N`. Tambah entri `CHANGELOG.md` bagian `## Terbaru` (dibaca popup update).
- Jangan pernah taruh di repo/APK/chat: service_role/sb_secret, Client Secret, password Lavalink, API key pihak ketiga (Klangio, Last.fm), keystore.
- Sebelum menyerahkan zip: pastikan tidak ada keystore, `local.properties`, atau secret.

## 4. Layanan
- Supabase (login Google native, sync akun, edge function `import-playlist` memakai secret `LAVALINK_URL`/`LAVALINK_PASSWORD`). SQL: `supabase/rvx_akun.sql`.
- Cookie guest (bila dipakai): hanya cookie tamu, tolak yang mengandung SID/SAPISID; URL sebagai secret.

## 5. Chord gitar (fokus sekarang)
- `core/domain/.../RvxChordAnalyzer.kt`: ketukan, chord per ketukan, deteksi petikan.
- `core/domain/.../RvxShared.kt` (`RvxChords`): kunci mudah/capo, geser timing, `guitarOnly`.
- `core/media/media3/.../waveform/GuitarDetector.kt`: YAMNet (TFLite), model diunduh saat build oleh task `fetchGuitarModel` (dicek SHA-256).
- `WaveformReader.kt`: cache `filesDir/rvxchords/*.guitar7` (naikkan akhiran bila analisis atau ambang berubah).
- Analisis chord: model BTC (`RvxChordModel.kt`, Kotlin murni tanpa library; bobot `core/media/media3/src/main/assets/rvx_chords.bin` dari ChordMini `btc_model_best.pth`, MIT) menamai chord; `RvxChordAnalyzer.kt` mencari ketukan, bar, dan petikan. Cara lama (NNLS) dipakai kalau model gagal, dan hasilnya tidak disimpan. CQT cocok dengan librosa (selisih < 0,05% pada nada uji). Skor 80% (mayor/minor) adalah angka dari paper pembuatnya, belum diukur di app. Belum di-build Android.
- UI: `RvxChordStrip` di `AppleMusicShared.kt`, label chord di `LyricsView.kt`. Ada label "Akurasi sekitar 70%": angka ini permintaan pemilik, BUKAN hasil pengukuran.
- Keluhan pemilik: gitar pelan tidak terdeteksi. Ambang sekarang sangat rendah (rata-rata 0.005 / puncak 0.02), jadi lagu tanpa gitar bisa ikut dapat chord. Belum dites di lagu asli.
- Pemilik ingin akurat 100%. Sudah dijelaskan itu tidak bisa dijamin.

### Opsi Klangio (belum dikerjakan)
- Pemilik sudah punya API key (jangan diminta lewat chat). Belum dijawab: kuota paket, dan siapa yang boleh pakai (saran: akunnya dulu saja).
- `POST https://api.klang.io/chord-recognition?vocabulary=major-minor|full`, header `kl-api-key`, form `file`. Status `/job/{id}/status`, hasil `/job/{id}/json` = `[[mulai_detik, selesai_detik, chord]]`.
- Rencana: app kirim audio ke Supabase Edge Function (key sebagai secret), hasil di-cache per videoId. Beri tahu pemilik soal pengiriman audio ke pihak ketiga (risiko aturan YouTube).
- Tidak ditemukan database chord bertiming yang terbuka. Situs Auvalys menyebut chord dibaca dari lagu di HP.

## 6. Status verifikasi
- Belum di-build: panel Pengaturan gitar, Perbaiki chord, Ubah lirik, geser hapus antrean, tahan konfirmasi.
- Build pernah gagal dua kali (Gradle `java.*`, fungsi ganda di SearchViewModel), keduanya sudah diperbaiki. Setelah itu pemilik mengomentari deteksi gitar di app, tapi belum mengirim hasil build secara eksplisit.
- Perubahan ambang gitar (`guitar3`) dan label akurasi: **belum di-build/tes**.
- Belum dikonfirmasi pemilik: cache turun ke ~200 MB, tombol Next di notifikasi/lock screen, pencarian lewat saran, streaming + unduhan offline, layar pilih bahasa, efek tekan, update dari app lama setelah rename.
