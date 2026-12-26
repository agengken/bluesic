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

## Update 7: kembali ke login web YouTube Music (tanpa Google Cloud)
- Pengguna batal pakai Google Cloud. Update 6 dan Cadangan Drive dibuang.
- Login diminta saat buka pertama, sinkron otomatis setelahnya. Perbaikan lagu dobel (banding ID video).
- Belum dikompilasi/diuji.

## Update 8 — audit terhadap Auralys 4.3.6

Basis Bluesic agengken/bluesic 2fd6332. Catatan ini memperbarui status lama di atas. Mesin Rust dan UI Android Java dipertahankan.

### Koreksi di folder ini
- MainActivity dan Ui kini menampilkan navigasi dan pemutar mini mengambang dengan lapisan transparan. Konten dapat bergulir di belakang kontrol. Jarak bawah mengikuti tinggi kontrol.
- Sebelumnya ytResults dipanggil saat mengetik, sedangkan onlineSearch meminta tiga katalog yang hasilnya tidak pernah ditampilkan. Sekarang tekan Cari untuk YouTube Music, lalu pilih sumber lain bila perlu. Tautan HTTPS ditangani terpisah.
- Login bersifat opsional. Setelan lama auto tidak lagi memicu unggahan. Impor otomatis hanya membaca akun. Penambahan ke akun memerlukan konfirmasi setiap kali. Keluar menghentikan permintaan berikutnya, tetapi permintaan yang sudah terkirim mungkin selesai.
- LoginActivity memeriksa domain dan nama cookie. YtAccount menolak pengalihan HTTP serta melewati ID video rusak.

### Prioritas berikutnya
1. Uji login dan sinkron dengan akun uji. YtAccount memakai nama playlist yang dipotong menjadi 50 karakter. Dua nama identik bisa salah dipasangkan. Simpan ID playlist dan pisahkan koleksi per akun sebelum memperluas sinkronisasi. Bandingkan dengan utils/SyncUtils.kt. Sesi masih tersimpan di SharedPreferences biasa.
2. Uji pemutar ketika jaringan putus, layar dikunci dan antrean berpindah. PlayerService melewati persiapan lagu ytm pada jalur transisi sehingga crossfade online belum setara lagu lokal. Bandingkan Levels.java dengan playback/audio/LoudnessEngine.kt untuk normalisasi per lagu.
3. Ui.glass memakai gradasi dan garis tepi. Untuk efek pembiasan lihat ui/component/GlassLens.kt. Gerakan sampul saat ini berupa zoom, belum berupa klip seperti SpotifyCanvasClient.kt. Island.java sudah menampilkan lirik mengambang.
4. Tambah terjemahan di layar lirik seperti LyricsTranslationHelper.kt dan integrasi akun Spotify seperti SpotifyLogin.kt. Impor tautan hanya membaca metadata.
5. Dengar bareng saat ini menyamakan posisi satu kali. Kontrol jeda, lompat dan ganti lagu bersama perlu koneksi ruang dan sinkronisasi waktu seperti listentogether/ListenTogetherManager.kt.
6. Periksa kewajiban distribusi NewPipeExtractor GPL-3.0, sertakan pemberitahuan lisensi dan sumber yang sesuai sebelum membagikan APK.

### Uji sebelum rilis
- Jalankan workflow pada lingkungan uji dengan penerbitan Releases dimatikan bila belum siap membagikan APK. Workflow asli memerlukan DEBUG_KEYSTORE. Paket debug id.bluesic.dev berbeda dari id.bluesic.
- Uji layar kecil, lanskap, keyboard dan baris terakhir koleksi. Periksa bahwa menempel tautan belum mengirim pencarian, lalu coba pencarian kosong, gagal dan coba lagi.
- Uji mulai tanpa akun, impor manual, pembatalan konfirmasi, logout saat impor dan pergantian akun. Pastikan tidak ada perubahan akun saat hanya mengimpor.
- Pemeriksaan lokal terbatas pada kompilasi Java 17 dengan ECJ, kelas Android 14 Robolectric, NewPipeExtractor v0.27.1 dan R sementara, serta pemeriksaan XML dan referensi resource. Gradle, JNI, APK dan perilaku perangkat belum diuji.

## Update 9 — lima fitur

Status terbaru menggantikan catatan lama tentang lima fitur ini. Cara pakai dan keterbatasan ada di PANDUAN.md.

- GlassLens.java membelokkan gambar konten di belakang navigasi dan mini player memakai drawBitmapMesh.
- MotionCover.java menampilkan video lokal tanpa suara per lagu melalui TextureView. Kontrol pemutar mendapat lapisan kaca.
- LyricTranslation.java menampilkan terjemahan dalam aplikasi serta mempertahankan offset sorotan kata.
- Store.playlist_ids dan bindPlaylist menyimpan ID YouTube saat impor, pembuatan dan penggantian nama lokal. Nama ganda tidak lagi menimpa satu sama lain.
- ListeningRoom.java dan RoomLink.java menangani peran host dan peserta di Wi-Fi lokal. Kode BLU4 memakai status langsung. BLU3 tetap didukung.
- 12 pengujian Rust, cargo check Android ARM64, kompilasi resource dan Java serta simulasi transport dan baris terjemahan lulus. Pengujian APK pada perangkat dan layanan eksternal masih diperlukan.

## Update 10 — sinkron otomatis dan gerakan antarmuka

- Setelah login, periksa identitas akun lalu buka favorit, playlist dan ID playlist yang sesuai. Koleksi lokal lama tetap bisa dibuka dengan keluar. Sinkronisasi hanya menambahkan data.
- Perubahan lokal memicu sinkron setelah 1,8 detik. Pemeriksaan tiap lima menit selama aplikasi aktif dan saat kembali setelah jeda. Pengiriman dibatalkan jika identitas yang dilaporkan berubah.
- Transisi tab, halaman, menu, tombol, sampul, progres dan lirik mengikuti opsi Animasi dan efek kaca serta status animator Android.
- 13 tes Rust, cargo check Android ARM64, AAPT2 dan kompilasi Java lulus. Simulasi dengan respons akun buatan menguji login, penggabungan perubahan, perbedaan akun dan jeda penjadwalan. Belum diuji dengan akun asli atau HP.

## Update 11 — personalisasi

- Tetap tanpa iklan, premium, Google Drive atau backend tambahan. Akun YouTube Music tetap dipakai untuk penambahan favorit dan playlist. Pengaturan, riwayat dan statistik dipisahkan per profil di HP.
- engine/src/listening.rs memberi rekomendasi berdasarkan kebiasaan, BlueFlow, BlueCapsule, waktu dengar, riwayat bertanggal dan agregasi Wrapped. BlueMood mencocokkan metadata atau memakai pencarian online pilihan pengguna.
- ListeningViews menangani visual gelombang dekoratif, kerangka hasil dan BlueSpace. PlaybackPolicy menangani kualitas dan BlueSleep. Pemutar mendukung pilihan desain, warna sampul, geser, ketuk ganda, getaran dan karaoke dengan penyesuaian waktu.
- 18 tes Rust lulus, cargo check ARM64, AAPT2 dan kompilasi Java lulus. Tes JVM untuk kualitas, volume timer, terjemahan dan koneksi ruang lokal lulus. Login serta pemutaran nyata dan tampilan di HP belum diuji.
