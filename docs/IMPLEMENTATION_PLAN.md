# Rencana pengerjaan

| # | Tahap | Status |
|---|---|---|
| 1 | Mesin pena: jalur sentuhan, telapak, penghalus, tekanan, halaman uji | Implemented |
| 2 | Nama Prima-Notes dan sistem desain | Verified |
| 3 | Rak, buku baru, kertas, pengaturan | Verified |
| 4 | Ruang kerja, bilah alat, pintasan | Verified |
| 5 | Teks, objek, bentuk | Verified |
| 6 | PDF dan ekspor | Verified |
| 7 | Halaman bergulir, tab, layar belah, papan tulis | Verified |
| 8 | Sinkron dan kolaborasi | Verified |
| 9 | Situs dan penampil web | Verified |
| 10 | Riwayat versi dan pembersihan server | Verified |
| 11 | Pemeriksaan fitur sketsa | Verified |
| 12 | Uji di POCO Pad M1 | Pending: hanya bisa dilakukan di tabletnya |
| 13 | Ringkasan dan kartu hafalan AI, kartu yang diketik | Verified |
| 14 | Rilis 0.11.0: GitHub dan APK | Implemented |
| 15 | Memperbarui server ke 0.11.0 | Verified |
| 16 | Tulisan jadi pengingat, daftar tanda tanya, sejak terakhir kubuka, halaman bercerita | Verified |
| 17 | Rilis 0.12.0 dan memperbarui server | Verified |
| 18 | Masuk dengan Google di aplikasi, web, dan server | Implemented |
| 19 | Rilis 0.13.0 dan memperbarui server | Verified |
| 20 | Tautan balik, tabel, putar halaman, ekspor sebagian dan SVG | Verified |
| 21 | Rilis 0.14.0 dan memperbarui server | Verified |
| 22 | Papan tulis luas, alat yang bisa dilepas, tambah halaman di atas atau bawah, gulir tanpa kedip | Implemented |
| 23 | Rilis 0.15.0 dan memperbarui server | Verified |
| 24 | Kotak tersambung, garis siku, template papan, diagram AI, buku menjadi papan | Implemented |
| 25 | Rilis 0.16.0 dan memperbarui server | Verified |
| 26 | Papan ±100 meter, bingkai, ratakan, rapikan diagram, alamat web, stiker GIF | Implemented |
| 27 | Papan padat tetap lancar, papan di dalam folder, hapus permanen sampai ke server | Implemented |
| 28 | Rilis 0.17.0 dan memperbarui server | Verified |
| 29 | Ganti kertas di halaman PDF, pindaian, dan gambar (0.17.1) | Implemented |
| 30 | Pilihan impor dokumen: halaman, atau gambar di papan tulis (0.18.0) | Implemented |
| 31 | Cari teks di dalam gambar, Tanya catatanku, terjemahkan bagian terpilih (0.19.0) | Implemented |
| 32 | Menulis dari browser (web, setelah 0.19.0) | Implemented |
| 33 | Isi formulir dan tanda tangan PDF, daftar tugas, ambil teks dari gambar, terima teks dari aplikasi lain (0.20.0) | Implemented |
| 34 | Ukuran alat di papan yang dilihat dari jauh, dan PDF berhalaman raksasa (0.20.1) | Implemented |
| 35 | Pilih banyak foto sekaligus dari galeri (0.20.2) | Implemented |

## Keputusan teknis

- **Mesin gambar lama dipertahankan** dan diperbaiki, tidak diganti AndroidX Ink. Alasannya di [STYLUS_ENGINE.md](STYLUS_ENGINE.md).
- **Penyimpanan tetap berupa berkas** (JSON dan biner), bukan basis data. Buku lama terbaca tanpa migrasi yang merusak; format halaman punya nomor versi.
- **`applicationId` tetap `com.drawpaint.app`** dan kunci tanda tangannya tidak berubah, supaya pembaruan terpasang di atas versi lama. Nama paket, prefix cadangan, dan alamat undangan juga tidak diganti.
- **Satu dependensi baru:** PDFBox-Android. Selebihnya memakai yang sudah ada.

## Utang teknis

- `EditorScreen.kt` satu fungsi Compose yang sangat besar, sehingga ART tidak mengompilasinya. Dampaknya diperkirakan di bawah 0,5 ms per penyusunan ulang dan tidak menyentuh jalur pena. Memecahnya lebih aman setelah versi ini dipakai di perangkat asli.
- Belum ada tes tampilan otomatis (`androidTest`). Tampilan diperiksa dengan mengoperasikan aplikasi di emulator dan melihat tangkapan layarnya.

## Batasan sinkron yang sudah diketahui

- Goresan yang diurungkan di layer piksel bisa tertinggal di perangkat lain kalau perangkat itu punya perubahan yang belum terkirim.
- Goresan teman di halaman lama berlayer piksel baru digambar saat halaman itu dibuka.
- Rekaman yang ditolak server (misalnya terlalu besar) dicoba lagi setiap sinkron di Wi-Fi.
