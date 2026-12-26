# Bluesic 3.1

**Personalisasi, BlueFlow dan Bluesic Wrapped** · Baca [panduan fitur dan pengujian](PANDUAN.md) sebelum memakai proyek.

Pemutar musik Android dengan mesin Rust dan antarmuka Android native. Cocok untuk Android 8.0 atau lebih baru, dengan prosesor ARM64, ARMv7, atau x86-64. Identitas aplikasi adalah `id.bluesic`. Versi ini menggunakan kunci yang sama dengan APK Bluesic 2.0 atau 3.0 yang dibagikan sebelumnya.

## Pasang dari HP

Unduh **Bluesic-3.1.apk** ke folder **Download**. Kamu bisa mengetuk APK di pengelola file Android. Kalau memakai Bluesic 2.0 atau 3.0 dari pembuat yang sama, pilih **Perbarui**. Pertahankan instalasi lama agar favorit dan playlist tetap tersimpan. Piringan punya ID terpisah dan koleksinya tidak berpindah otomatis.

Untuk memakai Termux, jalankan ini sekali bila akses penyimpanan belum aktif, lalu setujui permintaan Android.

```sh
termux-setup-storage
```

Setelah akses diberikan, jalankan perintah berikut.

```sh
cd ~/storage/downloads && termux-open --view --content-type application/vnd.android.package-archive ./Bluesic-3.1.apk
```

Pilih **Perbarui** atau **Instal** di pemasang Android. Jika perlu, izinkan pemasangan hanya dari aplikasi pembuka yang kamu percaya. Termux boleh ditutup setelah aplikasi terpasang.

- Bila file tidak ditemukan, gunakan `ls -lh ~/storage/downloads/*luesic*` untuk melihat nama hasil unduhan. Sesuaikan perintah bila Android menambahkan nomor.
- Jika Android menolak pembaruan karena tanda tangan berbeda, pertahankan aplikasi lama dan periksa asal paketnya. Menghapus aplikasi juga menghapus data privatnya.
- Jika pemasang gagal membaca paket, buka APK dari pengelola file dan pastikan unduhan selesai. Hasil `sha256sum ~/storage/downloads/Bluesic-3.1.apk` bisa dibandingkan dengan `Bluesic.sha256` dalam proyek.
- GitHub, komputer, akun, dan instalasi Rust tidak diperlukan untuk memasang APK ini.

## Pembaruan personalisasi

Beranda memuat mix personal dan BlueMood. Pengaturan menyediakan BlueFlow, kualitas audio, desain pemutar, gelombang dan getaran. Rekap memuat profil YouTube Music, waktu dengar, artis bulanan, kartu Wrapped dan lencana. Lihat [panduan](PANDUAN.md) untuk cara memakai BlueSpace, BlueSleep, dan pengaturan karaoke. Sinkronisasi lewat YouTube Music terbatas pada penambahan favorit dan playlist yang didukung. Data personalisasi tetap di HP.

## Mulai mendengarkan

1. Di beranda, ketuk **Di HP** untuk memindai koleksimu. Beri izin audio saat diminta. Untuk memilih beberapa lagu saja, pilih **Koleksi → + → Pilih file audio**.
2. Ketuk lagu untuk menampilkan sampul, garis waktu dan kontrol pemutar. Geser sampul ke kanan atau kiri untuk berpindah lagu. Ketuk panah bawah untuk kembali menjelajah sambil mendengarkan.
3. Tekan Home atau kunci layar. Layanan media mempertahankan pemutaran dan menyediakan kontrol di notifikasi, layar kunci, serta perangkat Bluetooth yang kompatibel. Memaksa aplikasi berhenti akan menghentikan musik. Jika HP membatasi pemutaran, periksa izin latar belakang dan penghemat baterai untuk Bluesic.
4. **Cari → Di HP** memeriksa judul, nama file, artis dan album. Pencarian Rust memprioritaskan ejaan tepat, lalu mencocokkan huruf yang tertukar, berubah, kurang atau berlebih. Toleransi satu huruf untuk kata sepanjang 4–7 karakter, dua untuk 8–14, hingga tiga untuk kata yang lebih panjang. Contoh yang bisa kamu coba adalah mengetik “pujanigsih” untuk “Pujaningsih”. Untuk memutar audio dari video milikmu, pilih MP4 lewat pemilih file di Koleksi. Pencarian tidak memindai galeri video otomatis.
   **Cari → Online** lalu tekan Cari untuk mencari di YouTube Music. Ketuk hasil untuk memutar atau tahan untuk membuka menu. **Cari di sumber lain** menampilkan hasil lokal, judul dari Apple Music dan Deezer, serta audio dari Openverse. Ketuk judul katalog untuk memilih file lokal atau membuka layanan resmi.
5. Untuk memakai sumber sendiri, ketuk **Koleksi → + → Tautan audio HTTPS**. Gunakan tautan langsung ke file MP3, M4A, AAC, WAV, OGG, OPUS, atau FLAC yang boleh kamu putar. Gunakan alamat tanpa kata sandi atau token. Dukungan format mengikuti perangkat.
6. Di menu lagu online pilih **Simpan offline** untuk menyimpan salinan yang boleh diunduh. Periksa sumber dan lisensi sebelum menyimpan. Hasil muncul di **Koleksi → Unduhan** setelah selesai. Unduhan bisa hilang jika data aplikasi dihapus. APK tidak menyertakan rekaman musik bawaan.

## Pemutar, koleksi, dan lirik

- Mix harian dibentuk dari musik di HP, file unduhan, tautan dan favorit yang tersedia. Statistik menampilkan pemutaran yang dimulai, grafik tujuh hari, hari berturut-turut, total 30 hari dan lagu teratas.
- Menu tiga titik bisa menyimpan favorit, menambahkan lagu ke playlist, serta mengatur lagu berikutnya. Tekan lama di **Antrean** untuk memindahkan lagu. Antrean terakhir disimpan hingga 600 entri di sekitar lagu aktif. Untuk melanjutkan, ketuk tombol putar di pemutar mini. Posisi terakhir dicatat secara berkala ketika musik diputar.
- **Suara** memuat lima pilihan EQ, kecepatan, mode cepat, pelan dengan gema, Nightcore, Lo-fi, stereo 8D dan konser. Transisi mendukung pemutaran biasa, sambungan tanpa jeda dan crossfade 2, 4 atau 7 detik. Hasil bergantung pada format, waktu penyanggaan, efek Android dan keluaran audio. Kompresor volume tersedia mulai Android 9 jika perangkat mendukungnya. Ini bukan analisis loudness setiap file.
- **Timer** menjeda musik otomatis. Untuk alarm, buka menu lagu lokal dan pilih **Alarm musik**, lalu periksa waktu serta nada di aplikasi Jam. Sebagian aplikasi Jam mengabaikan nada dari aplikasi lain.
- Ketuk sampul untuk membuka lirik. Pilih LRC atau TXT UTF-8 sampai 180 KB, atau cari versi di LRCLIB. LRC standar memberi penanda per baris, sedangkan Enhanced LRC dengan penanda waktu tiap kata mendukung sorotan kata. Ketuk baris untuk melompat ke bagiannya atau tahan untuk menerjemahkan satu baris. Ikon bahasa menerjemahkan seluruh lirik ke Indonesia atau Inggris di dalam pemutar melalui Google Translate.
- Aktifkan **Pengaturan → Lirik di layar kunci** untuk menampilkan baris aktif melalui informasi media. Tampilan final mengikuti sistem HP. Pemutar mini juga bisa menampilkan lirik.
- **Pengaturan** memuat lima tema, tiga pilihan ikon peluncur, tiga jenis huruf, animasi dan warna sampul. Perubahan ikon mungkin memindahkan pintasan di beberapa HP. Widget dapat ditambahkan dari layar utama Android.
- Ikon gelombang di **Cari** menawarkan pintasan pengenalan lagu lewat layanan yang kompatibel di HP. Bluesic tidak merekam mikrofon sendiri.
- Pilih **Bagikan → Buat poster** untuk menyimpan gambar PNG 1080 × 1350 dari sampul atau foto pilihanmu. Pemisahan latar bekerja berdasarkan warna tepi foto. Gunakan latar polos. Jika pemisahan gagal, foto dipotong melingkar.
- **Dengar bareng** mendukung kode BLU4 untuk mengikuti host lewat Wi-Fi lokal. Kode BLU3 lama hanya menyamakan posisi sekali. Lihat [panduan ruang](PANDUAN.md).

## Playlist dan komputer

Gunakan **Koleksi → Playlist → Impor playlist**. Bluesic membaca judul dan artis dari tautan publik playlist atau album Spotify dan Apple Music yang menampilkan metadata, atau dari file CSV, TXT, M3U berlabel dan JSON ekspor. Tautan dapat berubah, dibatasi atau hanya menampilkan sebagian entri. Untuk file gunakan maksimal 4,5 MB dan 5.000 entri. Header CSV yang disarankan adalah `Title,Artist`. Untuk TXT, tulis satu baris `Artis - Judul` per lagu. Periksa jumlah yang cocok sebelum menyimpan. Lagu yang belum ada di HP, unduhan atau tautan tersimpan akan dilewati.

Untuk memindahkan daftar, buka menu playlist dan pilih **Kirim dengan QR** atau **Ekspor daftar lagu**. Di komputer buka `Bluesic-QR.html` dari ZIP dengan browser modern. Halaman mandiri ini menjalankan Rust melalui WebAssembly dan dapat digunakan tanpa internet. Baca gambar QR dari HP dan simpan daftar ke CSV, atau pilih playlist di komputer dan buat QR. Di HP buka **Koleksi → Playlist → Pindah playlist lewat QR** dan pilih gambar atau tempel teks QR. Untuk banyak bagian, baca secara berurutan sebelum mencocokkan. Gunakan CSV untuk daftar panjang. Pertukaran ini hanya memindahkan judul serta artis dan tidak memerlukan server.

## Batasan dan privasi

- **Pengaturan → Akun YouTube Music** memakai login opsional lewat WebView. Setelah login, penambahan favorit dan playlist YouTube tersinkron otomatis dua arah. Sesi tersimpan di preferensi aplikasi. Koleksi perangkat sebelum login tersedia saat keluar. Penghapusan tidak disinkronkan. Lihat [panduan](PANDUAN.md) untuk batasan dan pengaturan animasi.
- Belum ada login Spotify, Canvas komersial atau ruang dengar lintas internet. Video dipilih dari HP dan ruang langsung memakai Wi-Fi lokal.
- File dan riwayat ada di HP. Pencarian online mengirim kata kunci ke YouTube Music. Pencarian tambahan menghubungi Openverse, Apple dan Deezer, serta Google bila perlu saran ejaan. Gunakan Di HP untuk pencarian lokal. Pemutaran atau unduhan online menghubungi penyedia audio. Pencarian lirik, terjemahan, dan impor tautan menghubungi layanan yang dipilih. Pengguna memilih sendiri data yang dibagikan melalui poster, QR, CSV, atau kode posisi.
- Revisi sumber ini belum dibangun menjadi APK atau diuji di perangkat. Petunjuk pemasangan APK 3.1 di atas merujuk ke rilis lama.

## Membagikan APK

Unggah **Bluesic-3.1.apk** ke tempat berbagi file milikmu dan kirim tautan unduh. Kamu bisa memakai Drive dengan akses lihat melalui tautan, atau GitHub Releases. Bagikan juga nilai SHA-256 agar penerima dapat memeriksa unduhan. Workflow di repositori menerbitkan build debug ke GitHub Releases. Untuk mengelola rilis mandiri jangka panjang, siapkan kunci rilis yang kamu simpan sendiri dan gunakan konsisten. Paket dari kunci berbeda perlu ID terpisah agar dapat dipasang berdampingan. Jangan memasukkan kunci rilis ke repositori.

## Struktur

| Folder | Peran |
|---|---|
| `engine/src/lib.rs` | Penyimpanan, antrean, favorit, statistik, bridge JNI |
| `engine/src/home.rs` dan `discovery.rs` | Model beranda, mix harian dan filter metadata online |
| `engine/src/mixer.rs` dan `lyric.rs` | Parameter suara, transisi, lirik dan waktu kata |
| `engine/src/playlist.rs` dan `transfer.rs` | Impor metadata, QR dan antarmuka WebAssembly |
| `engine/src/cutout.rs` | Pemisahan latar polos untuk poster |
| `app/src/main/java/id/bluesic` | Tampilan Android, layanan audio, notifikasi, izin, penyimpanan, widget, poster dan jaringan |
| `desktop` | Sumber dan pengemas pendamping QR offline |
| `app/src/main/assets` | Ilustrasi, font dan lisensi |
| `Bluesic-1024.png` | Ikon utama |

## Kompilasi ulang

Pengguna APK bisa melewati bagian ini. Proyek memakai Rust 1.90, Android NDK r28c, Android SDK 34, Gradle 8.13 dan JDK 17. Kode antarmuka memakai API Android melalui Java. Login opsional menggunakan WebView.

### GitHub Actions dari HP

Jika ingin menyunting kode lewat HP, unggah isi folder proyek ke akar repositori milikmu. Pastikan folder tersembunyi `.github` ikut tersimpan. Buka **Actions → Build Bluesic → Run workflow**. Alur juga berjalan saat kamu melakukan push. Proses ini mengompilasi Rust untuk ARM64, ARMv7, dan x86-64.

- **Bluesic-dev** berisi APK uji yang dapat dipasang setelah mengekstrak arsip hasil build. ID-nya `id.bluesic.dev`. Workflow memerlukan secret DEBUG_KEYSTORE berisi keystore debug dalam Base64 dan menerbitkan APK debug ke GitHub Releases.
- **Bluesic-unsigned** adalah keluaran untuk ditandatangani sendiri. Jangan pasang APK unsigned langsung. Simpan kunci rilis pribadi di luar repositori. Gunakan kunci yang sama setiap kali menerbitkan pembaruan. Kunci pribadi APK terlampir tidak disertakan dalam kode sumber.

### Linux x86-64 atau runner CI

Sediakan SDK dengan platform 34, build-tools 34.0.0, dan NDK 28.2.13676358. Dari folder yang memuat `settings.gradle`, jalankan perintah berikut.

```sh
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
rustup toolchain install 1.90.0 --profile minimal
rustup override set 1.90.0
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
bash build-rust.sh
gradle --no-daemon :app:assembleDebug :app:assembleRelease
```

Biner JNI dihasilkan di `app/src/main/jniLibs`. Jalankan kembali skrip Rust setelah mengubah mesin. Keluaran Gradle ada di `app/build/outputs/apk/`.

Untuk membuat ulang pendamping QR komputer, pasang Node.js dan jalankan dari direktori proyek.

```sh
rustup target add wasm32-unknown-unknown
bash desktop/build.sh
```

## Kredit komponen

Ikon aplikasi dan ilustrasi dibuat untuk Bluesic. Ikon kontrol memakai Lucide 0.468.0 dan teks memakai Manrope. Lisensi tersedia di `LUCIDE.txt`, `OFL.txt`, serta `RUST-LICENSES.txt` di folder aset. Tautan perangkat dan bantuan dapat dibaca di [Termux](https://github.com/termux/termux-tools/blob/master/scripts/termux-open.in) dan [Bantuan Android](https://support.google.com/android/answer/9457058?hl=id).

