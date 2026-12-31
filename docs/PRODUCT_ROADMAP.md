# Peta produk

**Prima-Notes** adalah buku catatan digital untuk tablet dan HP Android: tulisan tangan, anotasi PDF, rekaman suara, dan melukis dalam satu tempat. Dipakai sendiri dan bersama teman, tanpa Play Store. Semuanya jalan tanpa akun dan tanpa internet; akun hanya untuk berbagi dan memakai beberapa perangkat.

Arti status: **Verified** = dibuat, lolos tes, dan dicoba di emulator. **Implemented** = dibuat, tetapi ada bagian yang hanya bisa dipastikan di perangkat asli. **Pending** = belum dibuat. **Blocked** = menunggu sesuatu dari luar.

## P0: fondasi

| Bagian | Status | Catatan |
|---|---|---|
| Data versi lama tetap terbaca | Verified | |
| Ketepatan dan kelengkapan goresan | Implemented | Dicoba dengan pena virtual 240 Hz, belum di POCO Pad |
| Penolakan telapak | Implemented | Idem |
| Jeda rendah | Implemented | Jeda sampai layar belum diukur |
| Koordinat, zoom, putaran | Verified | |
| Urungkan, simpan otomatis, pulih setelah tertutup paksa | Verified | |

## P1: produk inti

| Bagian | Status |
|---|---|
| Tampilan baru, tema terang dan gelap, tata letak HP dan tablet | Verified |
| Rak, folder bertingkat, tag, favorit, sampah | Verified |
| Buku baru, template kertas, ganti kertas | Verified |
| Pena, stabilo, penghapus, bentuk, teks, gambar | Verified |
| Impor dan anotasi PDF | Verified |
| Ekspor PDF, Word, gambar, teks, Prima-Notes | Verified |

## P2: fitur pembeda

| Bagian | Status | Catatan |
|---|---|---|
| Bentuk pintar, laso, objek, garis perataan | Verified | |
| Layer, grup, kuas sendiri, filter, PSD dan ORA | Verified | |
| Papan tulis luas dengan peta kecil, kertas tempel, dan panah penghubung | Verified | Sekitar 100 × 100 meter. Tinta di papan belum dicoba dengan pena asli |
| Kotak tersambung, garis siku, template papan, buku menjadi papan | Verified | Dicoba di emulator |
| Bingkai, ratakan dan bagi jarak, rapikan diagram | Verified | Dicoba di emulator |
| Alamat web yang bisa diketuk, stiker GIF | Verified | Dicoba di emulator. Pencarian GIF di dalam aplikasi belum ada |
| Diagram dari AI | Verified | Dicoba dengan kunci asli di server lokal. Butuh server 0.16.0 |
| Tab dan layar belah | Verified | |
| Rekaman yang tersambung ke tulisan | Verified | |
| Pengenal tulisan tangan | Implemented | Berjalan di emulator; ketepatan untuk tulisan asli belum dinilai |
| Transkrip | Implemented | Butuh pengenal suara Google di perangkat |
| Kartu hafalan, timer, jadwal, selotip | Verified | |
| Tulisan jadi pengingat | Implemented | Bunyinya di Xiaomi dan POCO perlu dipastikan di perangkatnya |
| Daftar tanda tanya | Verified | Mengenali bentuk "?" di sisi kiri tulisan; ketepatan untuk tulisan asli belum dinilai |
| Sejak terakhir kubuka | Verified | Goresan di layer piksel tidak ikut diputar |
| Halaman bercerita | Verified | Paling lama 30 hari per link |
| Riwayat versi per halaman | Verified | |

## P3: lanjutan

| Bagian | Status | Catatan |
|---|---|---|
| Sinkron dan kolaborasi langsung | Verified | Diuji satu emulator dan klien uji, belum dua perangkat asli |
| Penampil web | Verified | Membaca, berkomentar, dan menulis |
| Bantuan AI (ringkasan, kartu otomatis) | Verified | Gemini, dengan Groq dan OpenRouter sebagai cadangan. Dicoba dengan kunci asli dan catatan contoh |
| Cari teks di dalam gambar | Verified | Dibaca di perangkat dengan ML Kit. Hanya huruf Latin cetak |
| Tanya catatanku | Verified | Dicoba dengan kunci asli dan catatan contoh. Butuh server 0.19.0 |
| Terjemahkan bagian terpilih | Verified | Tulisan, gambar, dan teks PDF. Butuh server 0.19.0 |
| Menulis dari browser | Verified | Pena, stabilo, penghapus, teks, dan halaman baru. Bentuk, gambar, dan layer hanya bisa dilihat. Dicoba di Chrome dan emulator |
| Isi formulir PDF | Verified | Teks, centang, pilihan, dan tanda tangan. Dicoba dengan formulir buatan, belum formulir asli |
| Tanda tangan tersimpan | Verified | Gambar goresan di perangkat, bukan tanda tangan elektronik bersertifikat |
| Daftar tugas dari semua buku | Verified | Hanya centang yang diketik |
| Ambil teks dari gambar | Verified | Tulisan cetak huruf Latin, dibaca di perangkat |
| Terima teks dan link dari aplikasi lain | Verified | |
| Ekspor SVG dan ekspor sebagian halaman | Verified | |
| Tabel | Verified | Sel diisi ketikan atau tulisan pena |
| Tautan balik | Verified | |
| Kartu hafalan yang diketik | Verified | |
| Memutar satu halaman | Verified | Per 90 derajat |

Sengaja tidak dibuat: format `.goodnotes` (tertutup), ekspor Anki, langganan, dan notifikasi lewat Firebase.

## Aturan fitur AI

1. Aplikasi hanya memanggil server sendiri. Kunci API tersimpan di `.env` server, tidak pernah di APK.
2. Panggilannya `POST /api/v1/ai/…` (ringkasan, kartu, diagram, tanya, terjemahan). Rinciannya di README server.
3. Pengiriman pertama selalu meminta persetujuan, menyebutkan apa yang dikirim dan ke mana. Persetujuan berlaku per akun dan diminta lagi kalau daftar layanannya berubah.
4. Tombolnya tidak ditampilkan selama server belum mengaktifkannya di `/config`.
5. Urutannya Gemini, Groq, lalu OpenRouter. Yang kuotanya habis, sibuk, atau kuncinya ditolak dilewati otomatis, dan aplikasi menyebutkan siapa yang menjawab.
