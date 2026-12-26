# Bluesic · Panduan pembaruan personalisasi

Revisi kode sumber berbasis commit 2fd6332. Pertahankan kunci penandatanganan dan application ID lama bila ingin memperbarui aplikasi yang sudah terpasang. Jangan menghapus aplikasi lama sebelum mencadangkan data.

## 1. Animasi dan efek kaca

Transisi singkat mengikuti arah perpindahan tab. Pemutar dan menu muncul dari bawah. Saat dijeda, gambar sampul mengecil sedikit. Tombol merespons sentuhan dan baris lirik aktif mendapat penekanan ringan. Matikan melalui **Pengaturan → Animasi dan efek kaca**. Aplikasi juga memeriksa apakah animator diizinkan Android.

Gulir daftar yang berisi banyak lagu. Bagian yang lewat di bawah kontrol diambil dalam resolusi rendah dan dibelokkan dengan kisi gambar. **Pengaturan → Animasi dan efek kaca** dapat menonaktifkan pembiasan serta video. Tampilan kaca statis tetap tersedia jika gambar hanya bisa digambar dengan akselerasi perangkat keras.

## 2. Sampul video per lagu

Buka **menu ⋯ lagu → Sampul video**. Pilih video pribadi yang didukung pemutar Android, misalnya MP4 pendek. Buka pemutar penuh dan putar lagu. Video mengulang tanpa suara, mengikuti putar dan jeda, serta berhenti saat keluar dari pemutar. Ketuk untuk membuka lirik atau geser untuk pindah lagu. Pilih **Lepas sampul video** untuk kembali ke gambar. File tetap di tempat asal. Jika file dipindahkan atau izin hilang, pilih ulang. Tidak memerlukan akun Spotify.

## 3. Terjemahan di bawah lirik

Ketuk sampul, lalu ikon bahasa di sebelah judul **Lirik**. Pilih Indonesia atau Inggris. Untuk menerjemahkan satu baris saja, tekan lama baris tersebut. Teks yang dipilih dikirim lewat HTTPS ke layanan Google Translate tidak resmi setelah memilih bahasa. Internet diperlukan. Hasil hanya berada di memori. Waktu dan sorotan kata tetap memakai teks asli. Ketuk ikon bahasa lalu **Tampilkan lirik asli** untuk membatalkan atau membersihkan hasil. Jika penyedia mengubah jumlah baris, coba terjemahkan satu baris.

## 4. Sinkronisasi YouTube Music otomatis

Buka **Pengaturan → Akun YouTube Music** dan login. Setelah identitas dikenali, Bluesic membuka koleksi akun tersebut dan langsung menyinkronkan penambahan favorit dan lagu YouTube di playlist. Tidak ada tombol konfirmasi sinkron. Setelah keluar, login lagi ke akun yang sama untuk membuka kembali koleksinya. Keluar mengembalikan tampilan favorit dan playlist perangkat sebelum login. Data versi lama tanpa identitas tidak diunggah otomatis. Riwayat, rekap baru, antrean, daftar putar dan setelan pemutar disimpan per profil di HP ini. Musik yang dipindai di HP tetap tersedia untuk semua profil. Tidak ada integrasi Google Drive atau server cadangan.

- Perubahan lokal memicu sinkron setelah sekitar dua detik. Saat aplikasi aktif, Bluesic mengecek lagi setiap lima menit. Saat kembali ke aplikasi, pengecekan dijalankan jika sudah lewat 30 detik sejak pengecekan terakhir. Jika aplikasi ditutup paksa, pengecekan dilanjutkan saat dibuka lagi.
- Playlist baru berisi lagu YouTube dapat dibuat di akun dengan akses privat. File lokal tidak diunggah. Playlist yang sudah terhubung dikenali lewat ID. Nama yang sama dapat memperoleh akhiran angka. Playlist tanpa ID dengan nama yang sudah ada di akun tidak dibuat ulang secara otomatis.
- Hanya penambahan yang disinkronkan. Menghapus, membatalkan suka atau mengganti nama tidak diteruskan. Lagu yang masih ada di satu sisi bisa muncul kembali di sisi lain. Login ulang memerlukan koneksi internet untuk mengenali akun dan tidak memulihkan unduhan atau pengaturan dari HP lain.
- Pengaturan menampilkan waktu sinkron terakhir atau status kesalahan. Pemeriksaan identitas memakai ID kanal jika tersedia, atau data akun seperti email dan handle. Perubahan identitas dapat mengharuskan login ulang. Jika akun tidak dapat dikenali atau berubah selama sesi, sinkron ditunda. Login WebView dan API YouTube Music tidak resmi dapat berubah.

## 5. Ruang dengar bareng

1. Sambungkan kedua HP ke Wi-Fi pribadi yang sama. Pakai kecepatan 1×. Siapkan rekaman yang sama dengan judul dan artis yang cocok di kedua koleksi. Pindai lagu lebih dulu.
2. Host memutar lagu lalu memilih **⋯ → Dengar bareng → Buat ruang Wi-Fi**. Bagikan kode BLU4 hanya kepada peserta yang diinginkan. Kode memuat alamat lokal dan kunci ruang.
3. Peserta membuka **Koleksi → + → Gabung dengar bareng**, menempelkan kode, lalu menekan **Gabung**. Biarkan aplikasi terbuka saat menyambung.
4. Host dapat menjeda, melanjutkan, berpindah posisi atau mengganti lagu. Peserta menyesuaikan pemutar berdasarkan status host. Jeda oleh peserta mengeluarkannya dari ruang. Bila lagu tidak ditemukan, peserta menunggu lagu berikutnya atau memindai koleksi ulang.
5. Ketuk tulisan di bagian atas pemutar untuk membuka menu ruang. Pilih **Keluar dari ruang** atau **Tutup ruang**. Buat ruang baru untuk mengganti kode.

Status dikirim melalui UDP lokal dengan AES-GCM. Tidak ada berkas audio, URL pemutaran atau cookie akun dalam paket. Tidak ada server internet. Koneksi dapat gagal bila Wi-Fi mengisolasi perangkat, memblokir UDP atau memakai jaringan selain IPv4 privat. Ada latensi. Posisi yang meleset lebih dari sekitar 650 ms dikoreksi berkala saat berjalan. Kode BLU3 versi lama masih menyamakan posisi sekali.

## 6. Beranda dan rekomendasi

Geser deretan kartu di bawah mix harian. Ketuk kartu untuk melihat daftar atau tombol putar untuk mulai mendengarkan. Kartu hanya tampil jika ada lagu yang cocok.

- **Made For You** memperhitungkan favorit, frekuensi pemutaran artis dan lagu, serta musik yang baru didengar.
- **Discover Weekly** memakai urutan mingguan dan mengutamakan lagu yang belum diputar. Rekomendasi berasal dari koleksi yang sudah tersedia. Menambah lagu atau mendengarkannya dapat mengubah hasil dalam minggu berjalan.
- **On Repeat** mengurutkan lagu berdasarkan jumlah pemutaran. Rekomendasi waktu mengikuti pola artis yang didengarkan pagi, siang, sore atau malam.
- **BlueCapsule** menampilkan lagu yang pernah diputar dan sudah tidak diputar setidaknya tujuh hari sejak pencatatan baru dimulai.
- **BlueMood** menawarkan pilihan Senja, Fokus, Energi, dan Hujan. Pencocokan di HP memakai kata kunci metadata. Hanya pilihan pencarian online yang mengirim kata kunci suasana.
- **BlueFlow** menambahkan hingga delapan lagu dari koleksi menjelang akhir antrean dengan mempertimbangkan artis, album, favorit dan riwayat. Memerlukan lagu lain yang tersedia. Mode ulang dan peserta ruang Wi-Fi mengutamakan kontrol yang sudah dipilih. Nonaktifkan lewat Pengaturan jika ingin berhenti di akhir antrean.

## 7. Kontrol, audio dan BlueSpace

- Geser bagian judul pemutar mini ke kiri atau kanan untuk berganti lagu. Ketuk sekali sampul besar untuk membuka lirik. Ketuk dua kali untuk menyukai lagu. Gunakan ikon hati untuk membatalkan suka.
- Pilih **Pengaturan → Desain pemutar** untuk Aurora, Piringan atau Ringkas. Warna latar dan kontrol mengambil aksen sampul jika tersedia. Getaran tombol mengikuti dukungan dan pengaturan HP. Pencarian online menampilkan kerangka hasil saat menunggu.
- **Space** di pemutar membuka BlueSpace layar penuh. Ketuk layar untuk keluar. Animasi BlueSpace dan gelombang progres memakai posisi dan status pemutaran, bukan analisis amplitudo audio. Tidak perlu izin mikrofon.
- **Kualitas streaming** mengatur pilihan aliran untuk lagu YouTube Music berikutnya bila ada beberapa kualitas. Otomatis memakai mode hemat di jaringan terukur. Hemat mendekati 80 kbps. Pilihan tertinggi mengikuti sumber. File lokal dan tautan dengan satu kualitas tidak diubah. Pemutar mencoba ulang sekali untuk sumber jaringan yang gagal dan menyiapkan lagu lokal atau tersimpan lebih awal saat transisi diaktifkan. Kinerja jaringan tetap memengaruhi jeda.
- **BlueSleep** mengecilkan volume pemutar selama 30 detik terakhir timer lalu menjeda musik. Volume sistem tidak berubah.
- **Lirik → ⋯ → Waktu lirik** menggeser lirik per lagu dengan langkah 250 ms hingga 15 detik ke tiap arah. Sorotan karaoke per kata mengikuti Enhanced LRC. Lirik dengan waktu baris saja tetap disorot per baris.

## 8. Profil, riwayat, dan Wrapped

Buka **Rekap**. Profil memakai nama dan foto yang tersedia dari YouTube Music. Rekap memakai waktu saat pemutaran aktif dan mengecualikan jeda serta buffering yang dilaporkan Android. Durasi dicatat berkala, saat dijeda atau saat berganti lagu. Data lama tidak digunakan untuk mengarang durasi. Pilih bulan ini, bulan lalu, tahun ini atau tahun lalu. Ketuk Bagikan untuk berbagi teks atau menyimpan kartu PNG.

Empat lencana mengikuti jumlah putar, jam dengar dan hari beruntun. Ikon riwayat di beranda menyimpan 300 kejadian pemutaran terakhir lengkap dengan waktu. Pencarian menyimpan 60 kata kunci terbaru dan bisa dihapus.

**Pindah HP** hanya mengembalikan data yang didukung YouTube Music. Setelan, riwayat lokal, waktu dengar, lencana, penyesuaian lirik, antrean, berkas dan video lokal tidak dipulihkan dari akun di perangkat baru. Menghapus data aplikasi juga menghapus data lokal.

## Verifikasi

- 18 pengujian Rust lulus. Pemeriksaan cargo check untuk aarch64-linux-android lulus.
- AAPT2 memproses resource dan manifest. ECJ mengompilasi Java 17 dengan kelas R hasil AAPT2, API publik Android 34, pustaka standar Java pada host dan NewPipeExtractor v0.27.1.
- tests/FeatureTest.java menguji pemilihan kualitas, pengurangan volume timer, pemetaan baris dengan penerjemah simulasi serta pertukaran status lokal antara satu host dan dua peserta di loopback.
- Belum diuji pada HP, lewat router fisik, dengan akun YouTube atau dengan layanan penerjemah sungguhan. APK belum dirakit atau ditandatangani.

Proyek tetap memakai workflow GitHub Actions asli. Baca README sebelum push karena workflow membutuhkan secret DEBUG_KEYSTORE dan otomatis menerbitkan build debug ke GitHub Releases.
