# Bluesic · Panduan lima fitur

Revisi kode sumber berbasis commit 2fd6332. Pertahankan kunci penandatanganan dan application ID lama bila ingin memperbarui aplikasi yang sudah terpasang. Jangan menghapus aplikasi lama sebelum mencadangkan data.

## 1. Kaca di navigasi dan pemutar mini

Gulir daftar yang berisi banyak lagu. Bagian yang lewat di bawah kontrol diambil dalam resolusi rendah dan dibelokkan dengan kisi gambar. **Pengaturan → Animasi sampul dan kaca** dapat menonaktifkan pembiasan serta video. Tampilan kaca statis tetap tersedia jika gambar hanya bisa digambar dengan akselerasi perangkat keras.

## 2. Sampul video per lagu

Buka **menu ⋯ lagu → Sampul video**. Pilih video pribadi yang didukung pemutar Android, misalnya MP4 pendek. Buka pemutar penuh dan putar lagu. Video mengulang tanpa suara, mengikuti putar dan jeda, serta berhenti saat keluar dari pemutar. Ketuk untuk membuka lirik atau geser untuk pindah lagu. Pilih **Lepas sampul video** untuk kembali ke gambar. File tetap di tempat asal. Jika file dipindahkan atau izin hilang, pilih ulang. Tidak memerlukan akun Spotify.

## 3. Terjemahan di bawah lirik

Ketuk sampul, lalu ikon bahasa di sebelah judul **Lirik**. Pilih Indonesia atau Inggris. Untuk menerjemahkan satu baris saja, tekan lama baris tersebut. Teks yang dipilih dikirim lewat HTTPS ke layanan Google Translate tidak resmi setelah memilih bahasa. Internet diperlukan. Hasil hanya berada di memori. Waktu dan sorotan kata tetap memakai teks asli. Ketuk ikon bahasa lalu **Tampilkan lirik asli** untuk membatalkan atau membersihkan hasil. Jika penyedia mengubah jumlah baris, coba terjemahkan satu baris.

## 4. Playlist YouTube Music

Buka **Pengaturan → Akun YouTube Music**. Masuk dan coba **Impor favorit dan playlist ke HP** dulu. Playlist bertanda YouTube Music terhubung melalui ID. Nama lokal boleh diganti. Nama yang sama mendapat akhiran angka. Playlist lama tanpa ID tetap terpisah sehingga pengguna mungkin melihat dua salinan setelah impor pertama. Daftar lama dengan nama persis sama dilewati saat membuat playlist baru di akun.

Impor otomatis hanya membaca akun. **Sinkron dua arah sekali** juga dapat menambahkan favorit, lagu dan playlist privat ke akun setelah konfirmasi. Jangan gunakan pilihan ini jika koleksi HP masih tercampur dengan akun lain. Menghapus lagu atau mengganti nama lokal tidak menghapus atau mengubah nama di akun. Login WebView, struktur respons dan API YouTube tidak resmi dapat berubah.

## 5. Ruang dengar bareng

1. Sambungkan kedua HP ke Wi-Fi pribadi yang sama. Pakai kecepatan 1×. Siapkan rekaman yang sama dengan judul dan artis yang cocok di kedua koleksi. Pindai lagu lebih dulu.
2. Host memutar lagu lalu memilih **⋯ → Dengar bareng → Buat ruang Wi-Fi**. Bagikan kode BLU4 hanya kepada peserta yang diinginkan. Kode memuat alamat lokal dan kunci ruang.
3. Peserta membuka **Koleksi → + → Gabung dengar bareng**, menempelkan kode, lalu menekan **Gabung**. Biarkan aplikasi terbuka saat menyambung.
4. Host dapat menjeda, melanjutkan, berpindah posisi atau mengganti lagu. Peserta menyesuaikan pemutar berdasarkan status host. Jeda oleh peserta mengeluarkannya dari ruang. Bila lagu tidak ditemukan, peserta menunggu lagu berikutnya atau memindai koleksi ulang.
5. Ketuk tulisan di bagian atas pemutar untuk membuka menu ruang. Pilih **Keluar dari ruang** atau **Tutup ruang**. Buat ruang baru untuk mengganti kode.

Status dikirim melalui UDP lokal dengan AES-GCM. Tidak ada berkas audio, URL pemutaran atau cookie akun dalam paket. Tidak ada server internet. Koneksi dapat gagal bila Wi-Fi mengisolasi perangkat, memblokir UDP atau memakai jaringan selain IPv4 privat. Ada latensi. Posisi yang meleset lebih dari sekitar 650 ms dikoreksi berkala saat berjalan. Kode BLU3 versi lama masih menyamakan posisi sekali.

## Verifikasi

- 12 pengujian Rust lulus. Pemeriksaan cargo check untuk aarch64-linux-android lulus.
- AAPT2 memproses resource dan manifest. ECJ mengompilasi Java 17 dengan kelas R hasil AAPT2, API publik Android 34, pustaka standar Java pada host dan NewPipeExtractor v0.27.1.
- tests/FeatureTest.java menguji pemetaan baris dengan penerjemah simulasi serta pertukaran status lokal antara satu host dan dua peserta di loopback.
- Belum diuji pada HP, lewat router fisik, dengan akun YouTube atau dengan layanan penerjemah sungguhan. APK belum dirakit atau ditandatangani.

Proyek tetap memakai workflow GitHub Actions asli. Baca README sebelum push karena workflow membutuhkan secret DEBUG_KEYSTORE dan otomatis menerbitkan build debug ke GitHub Releases.
