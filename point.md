# point.md: Bluesic 3.1 -> membangun ulang pengalaman Auralys (26 Des 2026)

## Tujuan pengguna
Bluesic (mentahan milik pengguna) dijadikan seperti Auralys: tampilan + fitur. Pakai Rust.
Pengguna hanya memakai HP Android + Termux; APK dibuild lewat GitHub Actions (akun: agengken).
Balas dalam bahasa Indonesia; catat poin di point.md dan kirim folder proyek.

## Struktur
- engine/ : mesin Rust (search, playlist, lyric, transfer, mixer, discovery, cutout)
- app/src/main/java/id/bluesic/ : UI Android native (MainActivity.java, Ui.java, PlayerService.java)
- .github/workflows/apk.yml : cargo test, build-rust.sh, assembleDebug + Release
- desktop/, Bluesic-QR.html : halaman pendamping

## Sudah ada (menurut README, belum diuji di sini)
EQ, gaya suara, crossfade/gapless, timer, alarm, lirik per kata + lock screen, playlist/impor,
unduhan, statistik, poster, dengar bareng (kode posisi), widget, tema/ikon/font.

## Belum ada dibanding README Auralys
1. Cari & putar dari YouTube Music (Online hanya katalog Apple/Deezer + audio Openverse)
2. Gaya Liquid Glass dan nav bar kaca
3. Dynamic Island lirik, ambient mode, sampul bergerak
4. Akun YouTube Music/Spotify, normalisasi loudness, terjemahan lirik di dalam aplikasi

## Catatan
- Auralys = fork Metrolist, GPL-3.0, Kotlin/Compose. Menyalin kodenya berarti Bluesic ikut GPL-3.0 dan wajib memberi kredit.
- File .so tidak disertakan di ZIP ini; dibuat ulang oleh build-rust.sh.
- Proyek lama "Piringan" (repo agengken/piringan): versi Python sukses build; versi Rust belum diuji.

## Berikutnya
Pengguna memilih fitur pertama (saran: build Bluesic apa adanya dulu, lalu tampilan Liquid Glass).

## Update: putar online di dalam aplikasi
- Ketuk hasil online kini memutar audio YouTube di Bluesic (app/.../YouTube.java, NewPipeExtractor v0.27.1, GPL-3.0).
- Belum pernah dikompilasi/diuji. Antrean/next dan lanjut-putar untuk lagu YouTube belum ada.
- Update 2: tab Online menampilkan lagu YouTube Music bersampul (ytResults), ketuk = putar, next/prev/otomatis lanjut (PlayerService.playYt). Belum dikompilasi. Berikutnya: beranda ala Spotify, layar pemutar, mini player.
- bluesic-fix.zip rusak (MainActivity tergandakan); sudah diperbaiki di bluesic-v2.zip

- Update 3: lagu online masuk mesin Rust (engine/src/online.rs): antrean, favorit, playlist. Tekan lama hasil Online = menu. cargo test lolos; Java belum dikompilasi.

## Update 4: cadangan Google Drive
- Permintaan: data tetap ada setelah update atau hapus aplikasi; login Google, sumber lagu YouTube.
- DriveBackup.java: prefs "player" (favorit, playlist, riwayat, setelan, lirik) ke appDataFolder; otomatis saat aplikasi ditutup setelah sekali cadangkan/pulihkan.
- Tidak ikut: file unduhan, posisi putar. Ini bukan sinkron akun YouTube Music.
- Perlu di Google Cloud: aktifkan Drive API, OAuth Android, paket id.bluesic.dev, SHA-1 (ada di log Actions).
- Belum dikompilasi dan belum diuji.

## Update 5: akun YouTube Music (meniru Auralys)
- LoginActivity (WebView, simpan cookie di prefs "ytm") + YtAccount (InnerTube tidak resmi, GPL-3.0).
- Sinkron dua arah lagu disukai dan playlist (cocok lewat nama). Hanya menambah; hapus/batal suka tidak ikut.
- Otomatis saat buka/tutup aplikasi setelah sinkron manual pertama.
- Tidak perlu Google Cloud (itu hanya untuk Cadangan Drive, opsional).
- Java belum dikompilasi; belum diuji dengan akun.

## Update 6: login akun Google di HP
- Ganti login WebView/cookie dengan AuthorizationClient + YouTube Data API v3 (menggantikan Update 5).
- Diminta sekali saat buka pertama; sinkron otomatis saat buka/tutup. Hanya menambah.
- Perlu Google Cloud: YouTube Data API v3, OAuth Android id.bluesic.dev + SHA-1, test user.
- Kuota 10.000 unit/hari; tiap tambah 50 unit. Belum dikompilasi/diuji.
