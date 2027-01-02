# HANDOFF RuleTune (per 2 Januari 2027)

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

## 5. Keadaan terakhir (penting)
- Build Android belum pernah diverifikasi oleh asisten (tidak ada Android SDK di sana), dan tampilan belum pernah dilihat jalan. Pemilik tampaknya sudah mem-build beberapa versi, tapi versi terakhir belum ada kabarnya.
- Pemilik mengeluh permintaannya tidak dibaca penuh. Baca bagian 7, kerjakan per butir, dan laporkan tiap butir: sudah, belum, atau tidak bisa.

## 6. Peta kode
Chord:
- `core/domain/.../RvxChordAnalyzer.kt` (ketukan, bar, petikan), `RvxShared.kt` (`RvxChords`: capo, koreksi).
- `core/media/media3/.../waveform/`: `RvxChordModel.kt` (model BTC/ChordMini MIT, Kotlin murni, bobot `assets/rvx_chords.bin`), `WaveformReader.kt` (cache per lagu), `GuitarDetector.kt` (YAMNet).
- Ada perbaiki chord manual dan ubah lirik lokal.

Game "Main gitar" (folder `composeApp/src/commonMain/.../ui/component/`):
- `RvxGuitarGame.kt`: kartu di Beranda (bawah api), layar miringkan HP, pilih mode Lagu/Latihan/Bebas, pilih lagu, loading chord.
- `RvxHighway.kt`: mode Lagu dan Latihan, 4 jalur nada.
- `RvxFreeGuitar.kt`: mode Bebas (leher gitar, geser posisi, mode chord, rekam, 6 gitar).
- `RvxGameSettings.kt`: pengaturan tersimpan (termasuk volume lagu di game, lewat `sleepFadeFactor`).
- `expect/RvxGuitarVoice*` (suara sintetis, satu AudioTrack), `expect/RvxGameWindow*` (layar penuh, sensor miring).
- Gambar: `composeResources/drawable/rvx_game_bg, rvx_mode_*, rvx_kit_0..5` (buatan sendiri).

Lain: `RvxFlame.kt` (api versi awal, selalu menyala; pemilik maunya yang imut, jangan digambar ulang), `RvxMotion.kt` (efek tekan dll.).

## 7. Permintaan pemilik yang belum beres
1. **Chord mode Lagu**: pemilik mau chord-nya "ngambil", bukan dideteksi, harus sesuai lagu, dan cepat. Sudah dicari: tidak ada database chord bertiming yang terbuka; menyedot situs chord melanggar aturan situsnya. Usul yang belum disetujui: pemilik salin chord dari situs, tombol "Tempel" di app, waktunya dipasang lewat lirik tersinkron (`LyricsCanvasRepository.getLrclibLyricsData`).
2. **Akurasi chord**: minta 100%. Tidak bisa dijamin; katakan jujur. Lagu uji: Kangen (Dewa 19), menurut tab dominan D, Bm, G, A. Belum ada file audio dari pemilik.
3. **Mode Bebas**: harus seperti Easy Guitar / Real Guitar di Play Store (pemilik mengirim video; minta lagi). Tulisan nada di gitar sudah dihapus (angka fret masih ada). Tombol tangan dan pedal merah di video belum dibuat karena fungsinya belum jelas. Gambar masih beda dari contoh dan suara masih sintetis. Jangan menyalin gambar atau nama app lain.
4. **Mode Lagu/Latihan**: mau seperti Guitar Hero, tanpa pilihan tingkat kesulitan. Cara main sudah mirip, gambar buatan sendiri.
5. **Lag**: gerak nada mode Lagu baru diperbaiki (jam per frame), belum dites di HP.
6. **Redesign gaya Apple Music**: baru Beranda, Pustaka, Settings, navbar, mini player. Cari, detail album/artis/playlist, antrean, lirik, riwayat, dialog baru ganti warna dan bentuk.
7. **Efek mikro UI/UX** dari video pemilik: sudah dipasang, belum dikonfirmasi sesuai.

Catatan butir 5: skor, chord, dan tulisan Pas/Meleset di `RvxHighway.kt` dipisah jadi fungsi sendiri supaya tidak merecompose seluruh layar. Belum di-build, belum dites. Butir 1 menunggu persetujuan pemilik soal tombol Tempel.

Update: video Real Guitar sudah diterima. Mode Bebas (neck penuh 22 fret, glow, ring), efek Lagu, suara, getar, dan lag sudah diubah di kode; belum di-build atau dites. Tombol tangan dan pedal merah belum. Butir 1, 2, 6 belum.

Butir 1: pemilik setuju tombol Tempel. Sudah dibuat (`RvxChordPaste.kt`, `RvxChordSource.kt`), hanya untuk game mode Lagu, belum di-build atau dites.

## 8. Sudah dibuat, belum dikonfirmasi jalan
Jangan matikan lagu (Settings paling atas), playlist 1 lagu tidak lagi jadi 101 trek (antrean tanpa akhir mati dari bawaan), hapus = tombol biasa lalu tahan saat konfirmasi, geser antrean dengan Batal, volume lagu di game, senar tidak macet.
