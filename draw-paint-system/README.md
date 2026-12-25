# Draw Paint System — v0.10 (melukis + buku catatan + cloud)

Aplikasi melukis dan mencatat native untuk HP dan tablet Android 10 ke atas (prosesor ARM). Tata letaknya menyesuaikan ukuran layar; pen tidak wajib.

**Status:** semua fitur M1–M3 lolos build tanpa error/peringatan, Android Lint tanpa error, dan 15 shader GLSL lolos validasi + link dengan glslang (GLSL ES 1.00).
**Sudah dijalankan di emulator** (Android 14; HP 320–411 dp tegak dan mendatar, HP lipat, tablet, huruf sistem sampai 150%, layar berponi, mode terang dan gelap), **belum di perangkat sungguhan.** Gerbang M0 (jeda pen ≤ 20 ms), tekanan pen, palm rejection, dan fitur yang bergantung pada layanan Google (transkrip, pengenal tulisan, pemindai) tetap harus diuji di perangkat asli.

## Fitur per saran (nomor 1–30)

| # | Saran | Status | Di aplikasi |
| --- | --- | --- | --- |
| 1 | Jeda pen ≤ 20 ms | Perlu diukur | Front buffer + prediksi + unbuffered dispatch; angka "Jeda input→GPU" di layar |
| 2 | Kalibrasi tekanan per pen | Ada | Atur → Kalibrasi pen baru; profil tersimpan dan bisa dipilih |
| 3 | Stabilizer | Ada | Bantu → Stabilizer (Halus, Tali tarik) dan Koreksi setelah goresan |
| 4 | 12–15 brush unggulan | Ada | 16 brush + preset kustom (Simpan preset) |
| 5 | Dual brush | Ada | Brush → Atur detail brush → Dual brush |
| 6 | Campur warna basah | Ada | Brush "Cat basah", atau slider "Campur warna canvas" di brush mana pun |
| 7 | Tekstur kertas ikut tekanan | Ada | Butiran, skala butiran, dan "Reaksi tekanan" |
| 8 | Koreksi bentuk otomatis | Ada | Tahan pen di akhir goresan → garis, elips, atau persegi rapi |
| 9 | Warna 16-bit | **Belum** | Renderer memakai GLES 2 demi kompatibilitas front buffer; butuh migrasi ke tekstur float GLES 3 |
| 10 | sRGB / P3 / pratinjau CMYK | Sebagian | Bantu → Perkiraan cetak (CMYK). Display P3 belum |
| 11 | Palet dari foto | Ada | Warna → Palet → dari foto (k-means), plus impor .gpl/.aco dan ekspor .gpl |
| 12 | Pratinjau hitam putih | Ada | Bantu → Pratinjau hitam putih |
| 13 | Mask & adjustment layer | Ada | Mask (juga dari seleksi); adjustment HSL, kecerahan/kontras, levels, color balance, curves |
| 14 | Goresan sebagai data | Ada | Layer vektor menyimpan goresan; log goresan per karya |
| 15 | Layer vektor untuk lineart | Ada | Layer → + → Layer vektor; alat Vektor: hapus, ganti warna, ubah tebal per goresan |
| 16 | Pewarnaan cerdas | Ada | Alat Isi → "Tutup celah garis" dan "Perluas ke bawah garis" |
| 17 | Liquify, warp, perspektif | Ada | Alat Liquify (dorong, putar, kerut, gembung, pulihkan); Transform mode Perspektif |
| 18 | Pilih banyak layer | Ada | Layer → Pilih banyak: hapus, gabung, kelompokkan, pindah sekaligus |
| 19 | Penggaris perspektif 1/2/3 titik | Ada | Bantu → Penggaris perspektif; titik hilang bisa digeser |
| 20 | Simetri | Ada | Cermin vertikal/horizontal, empat arah, radial, mandala |
| 21 | Pola berulang | Ada | Bantu → Pola berulang (goresan membungkus ke sisi seberang) |
| 22 | Jendela referensi | Ada | Alat Referensi: geser, ubah ukuran, ambil warna |
| 23 | Riwayat versi | Ada | Atur → Riwayat versi; versi otomatis tiap karya dibuka (20 terakhir) |
| 24 | Pemulihan setelah crash | Ada | Simpan otomatis tiap 30 detik + saat ke latar belakang; karya terbuka dipulihkan |
| 25 | Cadangan folder / Google Drive | Ada | Atur → Pilih folder (bisa folder Google Drive) + cadangan harian; pulihkan dari Galeri → Lainnya |
| 26 | Impor/ekspor PSD | Ada, belum diuji silang | PSD 8-bit RGB dan ORA, dengan layer, grup, blend mode. Belum dibuka di Photoshop/Krita |
| 27 | Toolbar, gestur, tombol pen, kidal | Ada | Atur → Atur toolbar, gestur, tombol samping pen, mode kidal |
| 28 | Workspace | Ada | Sketsa, Lineart, Painting + simpan workspace sendiri |
| 29 | Timelapse | Ada | Ekspor → Timelapse video: rasio 1:1, 4:5, 9:16, 16:9, durasi bebas, MP4 ke Movies/DrawPaint |
| 30 | Uji perangkat + laporan crash | Sebagian | Laporan crash dengan izin pengguna sudah ada; uji perangkat menunggu tablet |

Fitur lain: seleksi (kotak, elips, lasso, tongkat ajaib, kuas; tambah/kurangi/irisan; feather), potong canvas ke seleksi, ubah ukuran canvas, gradien linear/radial, bentuk, teks, 18 blend mode, clipping mask, kunci alpha, grup layer, merge/flatten, filter (HSL, kecerahan, blur, levels, sharpen, noise, color balance, curves), brush smudge dan blur, tip brush dari gambar, impor beberapa gambar sekaligus sebagai layer, ekspor JPG.

## Mode Buku Catatan (Galeri → Catatan)

| # | Permintaan | Status | Di aplikasi |
| --- | --- | --- | --- |
| 1 | Pilihan kertas | Ada | A3, A4, A5; portrait/landscape; polos, garis, titik, kotak, plus template (lihat di bawah); putih, krem, hitam. Pola bisa beda per halaman |
| 2 | Pulpen, pensil, brush pen 0,1–10 mm | Ada | Ketebalan dalam mm; warna bebas, palet dari foto, pipet dari jendela referensi |
| 3 | Tambah gambar + crop | Ada | Alat Gambar: pilih foto → potong/putar → atur posisi → Pasang (di bawah tulisan) |
| 4 | Bentuk | Ada | Garis, panah, persegi, elips, segitiga, belah ketupat, segi enam, bintang + QuickShape (tahan pen) |
| 5 | Stabilo lembut | Ada | Layer Stabilo (multiply) di bawah tinta: warna lembut, tulisan tetap tajam. 6 warna pastel |
| 6 | Teks dengan banyak font | Ada | ±1.500 Google Fonts (Tinos = ukuran sama dengan Times New Roman, Arimo = Arial, dll.), impor .ttf/.otf sendiri; ukuran dalam pt, B/I/U, rata kiri/tengah/kanan |
| 7 | PDF, print, GoodNotes | Ada / sebagian | Simpan & bagikan PDF semua halaman atau halaman ini; print lewat layanan print Android. PDF hasil ekspor bisa dicari dan teksnya bisa disalin (teks asli PDF impor + tulisan tangan yang sudah dikenali). Format .goodnotes tertutup, jadi dikirim sebagai PDF (GoodNotes bisa membuka dan mencoret PDF, tapi goresan sudah jadi gambar) |
| 8 | Kolaborasi lewat link | Ada (server: `draw.amania.id`) | Lihat bagian "Kolaborasi & sinkron cloud" di bawah |
| 9 | Rekam suara sambil mencatat | Ada | Rekam (tetap jalan saat layar terkunci), tulisan tersambung ke waktu rekaman, "Ketuk tulisan untuk memutar". Saat rekaman diputar, tulisan yang sedang dibuat pada detik itu disorot dan halaman ikut berpindah. Di buku bersama, rekaman ikut tersinkron ke anggota lain, termasuk saat masih merekam |
| 10 | Zoom untuk menulis | Ada | Jendela zoom: pratinjau halaman di atas, tulis besar di bawah, geser otomatis dan baris baru |

**Impor PDF** (slide, modul, soal): Galeri → Catatan → Impor PDF, "Buka dengan" / share PDF dari WhatsApp, Drive, atau file manager, atau di editor: Halaman → Sisipkan halaman dari PDF.
- Tiap halaman PDF menjadi halaman catatan. Isi PDF ada di layer Kertas yang terkunci, jadi penghapus hanya menghapus coretan, bukan isi PDF.
- Resolusi 200 dpi supaya ukuran pen dalam mm tetap benar. Halaman yang sangat besar diturunkan sampai sisi terpanjang 3.508 px.
- Maksimal 500 halaman per impor. PDF yang dikunci kata sandi harus dibuka kuncinya dulu.
- Ekspor PDF dan Bagikan PDF menghasilkan PDF berisi coretan Anda di atas halaman aslinya.
- Teks asli PDF ikut disimpan per halaman (Android 15, atau Android 11+ dengan pembaruan modul PDF dari Google Play). Teks itu bisa dicari lewat Cari dan ikut tertulis di PDF hasil ekspor. PDF hasil scan tidak punya teks, jadi tetap hanya gambar.

**Cari tulisan tangan & ubah ke teks** (ML Kit Digital Ink, berjalan di perangkat):
- **Cari:** Galeri → Catatan → Cari tulisan (semua buku), atau tombol **Cari** di editor (buku ini). Ketuk hasil, lalu halaman terbuka, tampilan diperbesar ke baris itu, dan baris diberi kotak penanda selama 4 detik.
- **Ke teks:** tombol **Ke teks** mengubah seluruh halaman, atau area seleksi kalau ada (pakai alat Seleksi/lasso dulu). Hasilnya bisa diperbaiki, lalu Salin, Bagikan, atau **Ganti jadi ketikan**: tulisan tangan di seleksi dihapus dan teks ketikan ditempatkan di posisi yang sama.
- Bahasa Indonesia atau English. Model bahasa (sekitar 20 MB) diunduh sekali saat pertama dipakai, setelah itu offline.
- Pencarian memakai 3 kandidat pengenalan per baris dan toleransi salah 1–2 huruf, karena tulisan tangan sering terbaca sedikit lain.
- Halaman dikenali sekali lalu disimpan (`text.json`), dan dikenali ulang hanya kalau halamannya berubah. Pencarian pertama di buku yang besar bisa makan waktu.
- Yang dikenali: tulisan pulpen, pensil, dan brush pen di layer Tinta, termasuk tulisan kolaborator. Stabilo, gambar, teks ketikan, dan isi PDF tidak ikut dikenali. Teks asli PDF impor dicari terpisah dan tetap bisa dicari walau model tulisan tangan belum diunduh.
- Goresan yang sudah dihapus atau di-undo diabaikan, karena tiap goresan dicek masih bertinta di halaman.

**Template halaman:** dipilih saat membuat buku atau di panel Halaman → Halaman baru.
- **Cornell:** kolom kata kunci di kiri, catatan bergaris di kanan, ringkasan di bawah, dengan header Topik dan Tanggal.
- **Planner harian:** jadwal jam 06.00–22.00, 3 prioritas, to-do dengan kotak centang, dan catatan.
- **Planner mingguan:** Senin–Minggu plus kotak catatan (2 kolom di portrait, 4 kolom di landscape).
- **Kalender:** satu bulan per halaman, minggu mulai Senin, Sabtu–Minggu diberi warna. Buku kalender dimulai dari bulan buku dibuat dan tiap halaman baru menjadi bulan berikutnya. Halaman kalender yang disisipkan ke buku lain memakai bulan sekarang.
- **Grafik mm:** garis 1, 5, dan 10 mm.
- **Paranada:** 5 garis per baris untuk notasi musik.

Template ada di layer Kertas yang terkunci, jadi tidak ikut terhapus dan tidak ikut dicari sebagai tulisan.

**Rak buku (galeri tab Catatan):**
- **Favorit:** tekan lama buku → Jadikan favorit. Favorit selalu tampil paling depan dan punya filter sendiri.
- **Folder:** tekan lama → Pindah ke folder (pilih folder yang ada atau buat baru). Satu buku berada di satu folder.
- **Tag:** tekan lama → Atur tag, dipisah koma (misal `kalkulus, uts`). Tag yang sudah dipakai buku lain bisa diketuk.
- Baris filter: Semua, Favorit, Tanpa folder, tiap folder, dan tiap tag, lengkap dengan jumlah buku. Ada kolom cari judul/folder/tag dan urutan Terbaru, Nama A–Z, atau Tanggal dibuat.
- Mengubah favorit, folder, atau tag tidak mengubah urutan "Terbaru".
- Untuk buku yang tersambung ke cloud, favorit, folder, dan tag ikut tersinkron ke perangkat lain milik akun yang sama. Rak ini pribadi: anggota lain tidak melihatnya. Kalau diubah di dua perangkat, perubahan terbaru yang dipakai.

**Daftar isi:** di editor, panel Halaman → Tandai halaman ini. Beri judul dan pilih Bab atau Subbab. Kalau halaman itu sudah pernah dikenali oleh Cari/Ke teks, baris pertamanya ditawarkan sebagai judul. Daftar isi tampil di panel Halaman. Ketuk entri untuk melompat. Thumbnail halaman bertanda diberi 🔖, dan nama bab halaman yang sedang dibuka tampil di atas thumbnail. Urutan daftar isi mengikuti urutan halaman, termasuk setelah halaman dipindah. Di buku bersama, daftar isi milik buku: semua anggota melihatnya, dan editor bisa mengubahnya.

**Tautan antarhalaman:** pilih tulisan (misal "lihat hal. 12") dengan alat Seleksi kotak atau laso, lalu panel Halaman → Jadikan area terpilih tautan, dan pilih nomor halaman atau entri daftar isi. Tautan tampil bergaris bawah; ketuk dengan jari untuk melompat (saat jari tidak dipakai menggambar). Daftar tautan halaman ini ada di panel Halaman, lengkap dengan tombol hapus. Tautan ikut tersinkron bersama daftar isi dan bisa diklik di penampil web.

**Presentasi:** panel Halaman → Presentasi dari halaman ini. Halaman tampil penuh dan tidak bisa tercoret. Pen menjadi laser pointer merah yang memudar (juga saat pen melayang, kalau pen-nya mendukung). Geser dengan jari atau ketuk sisi kiri/kanan untuk pindah halaman, ketuk tengah untuk kontrol. Remote presentasi dan keyboard (panah, Page Up/Down, spasi, Esc) juga bisa. Pilih "Laser: pen + jari" kalau tidak memakai pen. Tekan B (atau titik di remote) untuk layar hitam. Jawaban yang tertutup selotip tetap tertutup, juga di proyektor: ketuk satu selotip untuk membukanya, atau tekan T / tombol Buka selotip untuk semuanya.

**Presentasi ke layar kedua:** kalau proyektor/monitor tersambung lewat HDMI/USB-C atau layar nirkabel, halaman otomatis tampil di layar itu dan tablet menjadi tampilan presenter: halaman sekarang (tempat memakai laser), halaman berikutnya, waktu presentasi (ketuk untuk mengulang dari 0), tombol pindah halaman, Layar hitam, dan "Tampilkan di tablet saja". Laser dari tablet ikut tampil di proyektor. Layar kedua yang dicabut di tengah presentasi tidak menghentikan presentasi; tablet kembali ke tampilan biasa.

**Transkrip rekaman kuliah:** panel Rekam → di bawah rekaman, Buat transkrip. Pilih Indonesia atau English. Ucapan diubah jadi teks per kalimat; Transkrip membuka seluruh teks dengan kolom cari, dan mengetuk kalimat memutar rekaman dari detik itu. Saat rekaman diputar, kalimat yang sedang diucapkan tampil di bawah rekamannya. Kalimat di transkrip juga ikut muncul di Cari (ditandai 🎙) dan membuka tulisan yang dibuat pada detik itu.
- Butuh Android 13 ke atas dan pengenal suara Google ("Speech Services by Google"). Kalau model bahasanya tersedia di perangkat, tombol Unduh model bahasa muncul sekali; setelah itu transkrip berjalan tanpa internet. Kalau tidak, aplikasi memakai pengenal online (butuh internet; audio dikirim ke layanan Google) dan memberi tahu dulu.
- Prosesnya kira-kira sepanjang rekaman. Panel boleh ditutup, tapi aplikasi harus tetap terbuka. Kalau terputus, hasilnya tersimpan per potongan ±25 detik dan bisa dilanjutkan. Bagian hening dilewati.
- **Bagikan transkrip:** di Transkrip, tekan Bagikan TXT. Isinya judul, waktu rekam, lalu satu kalimat per baris dengan waktunya (misal `[12:05] aturan rantai`). Penampil web punya tombol Unduh TXT dengan format yang sama.
- **Perbaiki transkrip:** di Transkrip, tekan Ubah di samping kalimat untuk membetulkan kata yang salah dengar; kosongkan untuk menghapus kalimatnya. Perbaikan langsung terpakai di pencarian. Buat ulang akan mengganti transkrip beserta perbaikannya (ada peringatan dulu).
- Di buku bersama, transkrip ikut tersinkron (yang terbaru menang) dan tampil di penampil web. Membuat dan memperbaiki transkrip hanya untuk anggota yang bisa mengedit; editor juga bisa memperbaikinya dari browser.

**Siapa di halaman mana (buku bersama):** foto anggota yang sedang online tampil di bar atas editor, ditambah "· N di sini" kalau ada yang membuka halaman yang sama. Ketuk fotonya untuk melihat siapa di halaman berapa, lalu ketuk namanya untuk melompat ke halaman itu. Teman yang membuka lewat browser juga terlihat.

**Komentar (buku bersama):** tombol Komentar di toolbar → Tambah komentar, lalu ketuk titik di halaman. Komentar tampil sebagai kotak kecil di halaman; ketuk dengan jari untuk membuka utasnya (balas, ubah atau hapus komentar sendiri, tandai selesai). Panel Komentar menampilkan komentar di halaman ini atau semua halaman, dan bisa menyembunyikan yang sudah selesai. Semua anggota, termasuk yang hanya melihat, bisa berkomentar; menandai selesai bisa dilakukan penulisnya atau editor; menghapus komentar orang lain hanya pemilik buku. Komentar tidak mengubah tulisan dan bisa juga dibuat dari penampil web.

**Stiker & elemen:** tombol Stiker di toolbar membuka pilihan elemen siap pakai: panah (lurus, dua arah, lengkung, turun, siklus), bentuk (kotak, balon kata, label, catatan tempel, bintang, garis pemisah, kurung kurawal), tanda (centang, silang, ?, !, nomor 1–3), struktur (tabel 3×3, 4×3, 2×5, daftar centang, garis waktu, kotak Definisi/Rumus/Contoh), dan stempel (PENTING!, UJIAN, INGAT!). Ukurannya dalam milimeter, jadi sama di semua kertas. Garis memakai warna pena aktif; stempel tetap merah dan catatan tempel kuning. Setelah dipilih, stiker bisa digeser, diubah ukuran, dan diputar seperti gambar, lalu ketuk Pasang. Pengguna yang sudah mengatur ulang toolbar mendapat tombol Stiker sekali (setelah tombol Gambar).

**Kunci buku:** tahan buku di galeri → 🔒 Kunci buku. Membuka buku terkunci perlu sidik jari, wajah, atau kunci layar perangkat (aplikasi tidak menyimpan PIN sendiri), jadi fitur ini butuh kunci layar aktif. Buku terkunci tidak menampilkan sampul di galeri, tidak ikut dicari di "Cari tulisan di semua buku", tidak dibuka otomatis saat aplikasi dibuka lagi, dan layarnya tidak bisa di-screenshot. Kalau aplikasi ditinggalkan lalu dibuka lagi, isi buku tertutup sampai kunci dibuka lagi. Kunci hanya berlaku di perangkat ini, tidak ikut tersinkron, dan tidak menyembunyikan buku bersama dari anggota lain (pratinjau di penampil web tetap ada).

**Jadwal kuliah:** tahan buku di galeri → ⏰ Jadwal kuliah. Tambahkan hari dan jam kuliah (sampai 14 jadwal per buku) serta kapan diingatkan (tepat waktu, atau 5/10/15/30 menit sebelumnya). Notifikasi muncul sebelum kuliah; ketuk untuk langsung membuka buku itu di halaman terakhir (buku terkunci tetap minta buka kunci). Jadwal tampil di kartu buku dan hanya disimpan di perangkat ini. Pengingat dipasang ulang setelah tablet dinyalakan, aplikasi diperbarui, atau jam/zona waktu berubah. Android 13+ meminta izin notifikasi; tanpa izin "Alarm & pengingat" (Android 12+), pengingat bisa telat sekitar 2 menit. Pengingat yang telat lebih dari 30 menit (misal tablet mati) dilewati.

### Fitur v0.8 (setara aplikasi catatan premium)

**Tinta vektor:** halaman catatan baru menyimpan tulisan sebagai goresan, bukan piksel (Pengaturan → Tinta catatan, aktif bawaan). Penghapus bisa menghapus satu goresan utuh, Seleksi → 🎨 Warnai goresan mengganti warna tulisan yang dipilih, menggeser/mengubah ukuran seleksi ikut memindahkan goresannya, dan Hapus isi layer dengan seleksi aktif hanya menghapus goresan di dalamnya. Di buku bersama, goresan teman tidak masuk undo kita, dan halaman yang diubah dua orang sekaligus digabung per goresan. Halaman lama tetap berupa piksel.

**Zoom tajam:** saat di-zoom lebih dari 1,25×, layer vektor (Tinta dan Stabilo, maks 3 layer) digambar ulang langsung di resolusi layar (hanya goresan yang terlihat), jadi tulisan dan stabilo tetap tajam berapa pun zoom-nya. Gambar/teks yang ditempel di atasnya tetap tampil dengan urutan dan blend yang benar. Kertas, halaman PDF, dan gambar tetap memakai resolusi halaman. Kalau lebih dari 2.500 goresan terlihat di satu layer, layer itu memakai gambar biasa supaya tetap lancar. Tidak aktif saat pratinjau hitam putih/CMYK/pola berulang. Halaman baru, halaman PDF, dan hasil pindai memakai Stabilo + Tinta vektor (kalau Pengaturan → Tinta vektor aktif); halaman lama tetap seperti saat dibuat.

**Kualitas tinggi:** Catatan baru → Kualitas → Tinggi membuat halaman A4/A5 300 dpi (A4 = 2480 × 3508 px) supaya hasil cetak dan ekspor lebih tajam. Memakai memori 2× lebih banyak.

**Selotip (menutup jawaban untuk belajar):** tombol Selotip di toolbar → pilih warna → Tutup area terpilih. Ketuk selotip dengan jari untuk membuka/menutup; ada juga Buka semua, Tutup semua, dan Hapus yang terbuka. Di buku cloud, selotip ikut ke perangkat lain milik akun yang sama (tidak terlihat anggota lain); yang terbaru menang.

**Kartu hafalan:** tombol Kartu → pilih tulisan dengan alat Seleksi → "1. Jadikan area terpilih pertanyaan", lalu pilih area jawabannya (boleh di halaman lain) → "2. Jadikan area terpilih jawaban". Latihan menampilkan pertanyaan dulu, ketuk "Tampilkan jawaban", lalu nilai: Lupa (muncul lagi ±10 menit / di akhir sesi), Sulit, Ingat, Mudah. Jadwal ulang ala SM-2: kartu yang mudah makin jarang muncul (1 hari, 3 hari, lalu × kemudahan, maks 1 tahun), yang sering lupa makin sering. "Latih semua" mengulang semua kartu dalam urutan acak. Keyboard: spasi = jawaban, 1–4 = nilai. Di buku cloud, kartu dan jadwal ulangnya ikut ke perangkat lain di akun yang sama; anggota lain tidak melihatnya. Kartu yang halamannya dihapus tidak dipakai lagi.

**Berdampingan:** tombol Berdampingan menampilkan halaman lain di kiri kanvas (di atas pada HP), misalnya slide PDF di kiri dan catatan di kanan. Panel samping hanya untuk dilihat: cubit untuk zoom, ketuk dua kali untuk kembali. Pilih buku lain lewat nama buku di atas panel (buku terkunci tidak muncul). "⇄ Tulis" menukar: halaman samping dibuka di kanvas dan halaman yang tadi ditulis pindah ke samping. Tidak bisa dipakai bersamaan dengan jendela zoom.

**Pindai dokumen:** galeri → 📷 Pindai (jadi buku baru) atau panel Halaman → Sisipkan pindaian dokumen. Memakai pemindai Google Play services: tepi kertas terdeteksi otomatis, sampai 100 halaman, bisa juga dari galeri foto.

**Daftar isi dari PDF:** bookmark/outline PDF ikut diimpor jadi daftar isi buku (juga saat menyisipkan PDF ke buku yang sudah ada). PDF terenkripsi dilewati.

**Tab buku:** buku yang pernah dibuka tampil sebagai tab di atas editor (maks 8). Ketuk untuk berpindah (kembali ke halaman terakhir di buku itu), ✕ untuk menutup. Tab buku cloud ikut tersinkron ke perangkat lain milik akun yang sama saat sinkron; tab buku lokal tetap di perangkatnya.

**Papan tulis:** Catatan baru → ukuran Papan tulis (kanvas persegi 150 dpi). Panel Halaman → Perluas → kanan / ↓ bawah menambah ruang sampai 4800 px per sisi. Di buku bersama, perluasan dikirim lewat snapshot halaman: anggota lain memuat ulang halaman itu dengan ukuran baru (beberapa detik); goresan mereka di area baru sebelum itu muncul setelah snapshot tiba.

**Kenali rumus:** Ke teks → ∑ Rumus (LaTeX) mengubah tulisan matematika jadi LaTeX (pecahan, pangkat, indeks, √, ×, π, ≤ …) plus versi teks biasa untuk disisipkan.

**Widget layar utama:** widget "Draw Paint" menampilkan buku terakhir (ketuk untuk lanjut menulis) dan jadwal kuliah hari ini.

**Cadangan ke Google Drive:** Pengaturan → Cadangan → Simpan ke Drive… lalu pilih lokasi file di Drive. Cadangan otomatis menimpa file itu.

**Panduan awal:** 4 layar perkenalan saat aplikasi pertama kali dibuka, dengan pilihan Buat buku pertama. Pengguna lama tidak melihatnya.

**Bahasa Inggris:** seluruh antarmuka tersedia dalam bahasa Inggris. Mengikuti bahasa perangkat; di Android 13+ bisa dipilih sendiri lewat Pengaturan → Bahasa aplikasi (aplikasi dimulai ulang sebentar). Teks di kode dibungkus `tr("…")` dengan kamus Inggris di `I18nEn.kt` (tes `I18nTest` gagal kalau ada teks baru yang belum diterjemahkan); panduan awal, galeri, dan widget memakai `strings.xml`. Nama font, nama layer bawaan (Kertas/Stabilo/Tinta, dipakai sebagai kunci sinkron), dan format file tidak diterjemahkan.

**Animasi:** galeri muncul memudar, kartu bergeser halus saat buku ditambah/dihapus, dan membuka buku, pindah tab, atau pindah halaman memudar singkat. Mengikuti setelan "Hapus animasi" Android.

**Hapus akun:** Lainnya → Akun → Hapus akun… (perlu kata sandi). Akun dan buku milik sendiri di cloud terhapus dari server; buku di perangkat tetap ada sebagai buku lokal.

Halaman catatan dibuat 200 dpi (A4 = 1654 × 2339 px; 300 dpi kalau Kualitas Tinggi) dengan layer Kertas (terkunci), Stabilo, dan Tinta (vektor untuk halaman baru).
Penghapus menghapus Tinta; aktifkan "Hapus stabilo" di panel penghapus untuk menghapus stabilo.

**Tandai bagian penting saat merekam:** selama merekam, tombol **★ Penting** melayang di atas kanvas (juga ada di notifikasi rekaman). Tandanya muncul di panel Rekam dan di transkrip, dan bisa diketuk untuk melompat ke detik itu.

**Hitung mundur ujian:** menu ⋮ buku → Tanggal ujian (maks 12 per buku). Kartu buku menampilkan "UTS 12 hari lagi"; pengingat muncul 7 hari dan 1 hari sebelumnya.

**Template kertas sendiri:** panel halaman → "Simpan halaman ini sebagai template…", lalu pilih saat menambah halaman atau membuat buku baru.

**Buku contoh:** panduan awal → "Lihat buku contoh", atau rak → ⋮ → Tambah buku contoh.

**Tempat sampah:** buku, karya, dan halaman yang dihapus masuk rak → ⋮ → Sampah dan bisa dipulihkan selama 30 hari, lengkap dengan rekaman, selotip, kartu, dan tautannya. Sesudah itu terhapus permanen saat aplikasi dibuka. Halaman yang dihapus anggota lain di buku bersama juga masuk ke sini.

**Pemutar rekaman:** kecepatan 0,75× sampai 2× (nada suara tetap), lompat mundur/maju 10 detik, dan pemutar kecil di kanvas saat panel Rekam ditutup. Kecepatan terakhir diingat.

**Pilih banyak halaman:** panel halaman → "Pilih beberapa halaman…", lalu Hapus, Salin atau Pindah ke buku lain (atau buku baru), dan Bagikan sebagai PDF. Selotip, kartu, dan tautan halaman ikut.

**Hari ini:** strip di atas rak dan rak → ⋮ → Hari ini. Isinya kuliah hari ini, ujian terdekat, dan kartu yang perlu diulang dari semua buku; "Latihan" mengulang semuanya sekaligus.

### Fitur v0.9

**Catatan cepat:** tahan ikon aplikasi → Catatan cepat, ubin Setelan Cepat, atau rak → Baru → Catatan cepat. Langsung ke halaman kosong di buku "Catatan cepat"; halaman terakhir yang masih kosong dipakai lagi.

**Notifikasi komentar dan @nama:** ketik `@` di komentar untuk menyebut anggota. Balasan, sebutan, dan komentar baru di buku milik sendiri masuk ke rak → ⋮ → Notifikasi dan ke notifikasi Android; mengetuknya membuka utasnya. Tanpa Firebase: saat aplikasi ditutup, WorkManager mengecek kira-kira tiap 15 menit, dan bisa lebih lama kalau Android sedang menghemat baterai.

**Lewati bagian hening:** sakelar di panel Rekam atau menu kecepatan pemutar kecil. Jeda lebih dari 1,5 detik dilompati, ujung kalimatnya disisakan. Batas hening dihitung dari rekamannya sendiri; kalau suara dan jeda tidak bisa dibedakan, tidak ada yang dilewati. File rekaman tidak diubah.

**Statistik belajar:** di Hari ini, sesudah kartu pertama diulang: hari berturut-turut, jumlah kartu tujuh hari terakhir, dan persentase diingat. Dijumlahkan dari semua perangkat di akun yang sama.

**Pemberitahuan versi baru:** sekali sehari aplikasi mengecek `/api/v1/config` dan menampilkan kartu "Versi baru" di rak yang membuka `/unduh`. Tidak muncul kalau aplikasi dipasang dari Google Play.

**Ganti kata sandi:** rak → ikon akun → Ganti kata sandi. Perangkat lain otomatis keluar.

### Fitur v0.10

**Salin dan tempel tulisan:** pilih tulisan dengan Seleksi → Salin atau Potong, buka halaman atau buku lain, lalu Tempel (tawaran di atas kanvas, atau Lainnya → Tempel tulisan). Stabilo ikut. Ukurannya di kertas tetap sama walau resolusi atau ukuran halamannya berbeda, dan tetap tinta vektor. Isi layer biasa (karya, halaman lama) ditempel sebagai gambar.

**Impor audio:** panel Rekam → Impor audio…, atau bagikan pesan suara/rekaman dari WhatsApp dan aplikasi lain ke Draw Paint, lalu pilih bukunya. Menerima MP3, M4A/AAC, OGG/Opus, WAV, dan format lain yang bisa dibaca Android. Hasilnya sama seperti rekaman sendiri: bisa diputar, ditranskrip, dan ikut tersinkron.

**Impor PowerPoint dan Word:** PPTX, PPT, DOCX, DOC, ODP, dan ODT lewat jalur yang sama dengan impor PDF (rak → Baru, "Buka dengan", bagikan, atau Halaman → + Sisipkan). Server mengubahnya ke PDF, jadi perlu masuk akun dan internet; dokumennya dihapus dari server begitu selesai. Animasi slide tidak ikut, dan font yang tidak ada di server diganti yang mirip.

**Timer fokus:** Hari ini atau Lainnya → Timer fokus. Sesi 25 menit (bisa 15, 45, atau 60), lalu istirahat 5 menit (10 menit setelah sesi 45 dan 60); sisa waktunya tampil di kanvas dan di notifikasi, dan tetap berjalan saat aplikasi ditutup. Menit fokus masuk statistik belajar, juga kalau dihentikan lebih awal.

**Lupa sandi:** rak → ikon akun → Lupa sandi mengirim tautan ke email (server perlu SMTP, lihat README server).

### Tata letak antarmuka

- **Rak:** tab Catatan dan Karya, satu tombol **Baru**, dan menu ⋮ di tiap kartu (isinya sama dengan tahan lama). Cari, urutkan, dan filter baru muncul kalau bukunya lebih dari 4 atau sudah diberi folder/tag/favorit.
- **Editor:** bar atas (halaman, urungkan, rekam, cari, bagikan), alat di samping (tablet) atau bawah (HP). Hanya alat yang muat yang tampil; sisanya di **Lainnya**, berkelompok. Alat yang sedang dipakai selalu terlihat dan Penghapus tidak pernah tergusur. Urutannya diatur di Pengaturan.
- **Bar pen:** tiga tebal garis dan warna, tanpa membuka panel. Ketuk angka mm untuk setelan lengkap.
- **Semua ukuran layar:** HP kecil memakai bar bawah; HP mendatar dan tablet memakai rail samping. Dialog bisa digulir kalau tidak muat, dan nama alat tidak terpotong walau huruf sistem besar.
- **Mode terang/gelap:** mengikuti sistem, atau dipilih di Pengaturan → Tampilan (juga di rak → ⋮ → Tampilan).
- **Jari atau pen:** jari langsung bisa menulis. Begitu pen dipakai pertama kali, jari beralih untuk menggeser dan zoom; bisa diubah di Pengaturan → Jari ikut menggambar.
- **Bar seleksi:** setelah melingkari tulisan, muncul Pindah, Warnai, Ke teks, Selotip, Kartu, Hapus, dan Batal. Di catatan, memilih pen lagi membatalkan seleksi (supaya tulisan berikutnya tidak terpotong). Stabilo di area yang dipilih ikut dipindah, diwarnai, dan dihapus bersama tulisannya.

## Kolaborasi & sinkron cloud

Server: [draw-paint-server](../draw-paint-server/README.md) (Laravel + Reverb), alamat bawaan `https://draw.amania.id`.

- **Akun:** Galeri → Lainnya → Masuk akun cloud (daftar, masuk, lupa sandi). "Atur server" untuk uji lokal, misalnya `http://IP-PC:8010`. HTTP biasa hanya diizinkan di versi debug.
- **Bagikan:** di buku catatan, ketuk ikon Bagikan di kanan atas → Unggah ke cloud → Buat link (bisa mengedit / hanya melihat, berlaku 1/7/30 hari/selamanya) → Bagikan atau Salin.
- **Gabung:** buka link undangan (aplikasi terbuka otomatis), atau Galeri → Lainnya → Gabung lewat link undangan.
- **Saat menulis bersama:** goresan anggota lain muncul langsung. Bar kiri atas menampilkan status (Tersinkron / Mengirim / Offline) dan siapa yang sedang membuka buku. Pelihat tidak bisa menggores.
- **Offline:** goresan disimpan di antrean dan dikirim otomatis begitu ada internet, juga setelah aplikasi ditutup (WorkManager).
- **Sinkron semua buku antar perangkat:** dengan "Sinkron otomatis" aktif (Akun), buku baru diunggah dan buku dari perangkat lain diunduh setiap galeri dibuka (paling sering sekali per menit). Galeri → Lainnya → Buku di cloud untuk melihat dan mengunduh manual.
- **Anggota:** pemilik bisa mencabut link, mengubah peran, mengeluarkan anggota, atau menghapus buku dari cloud. Anggota bisa keluar dari buku.
- Hapus buku tersambung di galeri: "Hapus di perangkat ini" (tidak diunduh lagi otomatis) atau, untuk pemilik, "Hapus di semua". Keduanya masuk Sampah di perangkat itu; memulihkan buku yang dihapus di semua perangkat juga memulihkannya di server. Kalau server sudah tidak menyimpannya, buku kembali sebagai buku lokal.

Cara kerja singkat: pen, pensil, stabilo, dan penghapus dikirim sebagai data goresan dan digambar ulang di perangkat lain. Perubahan lain (teks, gambar, isi warna, bentuk, undo, smudge/blur/cat basah, simetri, layer) dikirim sebagai snapshot halaman sekitar 2,5 detik setelah perubahan.

- **Undo aman untuk goresan teman:** undo/redo mengembalikan tile lama, lalu goresan kolaborator yang datang sesudahnya di tile itu digambar ulang (sampai 2.000 goresan terakhir per halaman yang terbuka). Snapshot yang terkirim sesudah undo tetap berisi tulisan teman.
- **Perubahan bersamaan digabung:** tiap halaman menyimpan snapshot terakhir yang sama dengan server (`sync_base.zip`). Snapshot dikirim bersama `base_asset_id`; kalau teman sudah menyimpan snapshot lain, server menjawab 409 dan aplikasi menggabung tiga arah per tile: bagian yang diubah satu pihak diambil dari pihak itu, piksel yang diubah dua pihak memakai milik perangkat yang menggabung, lalu hasilnya dikirim. Layer baru dari dua pihak dipertahankan.
- **Rekaman suara ikut sinkron:** rekaman yang selesai diunggah (per potongan 4 MB untuk rekaman panjang) beserta tanda waktu tiap tulisan. Anggota lain mengunduhnya saat buku dibuka atau saat rekaman baru masuk, dan bisa memutarnya dengan mengetuk tulisan. Menghapus rekaman ikut menghapusnya di perangkat lain.
- **Rekaman langsung:** selama merekam, audio dikirim per potongan sekitar 20 detik, berikut tanda waktu tulisan barunya. Anggota yang membuka buku bisa mendengarkan sampai potongan terakhir; pemutar memuat ulang saat potongan baru masuk tanpa kehilangan posisi.
- **Data belajar ikut sinkron:** kartu hafalan, tanda ★, dan tanggal ujian buku cloud serta template buatan sendiri ikut ke perangkat lain di akun yang sama, tidak terlihat anggota lain. Perubahan dari dua perangkat digabung per kartu/tanda/tanggal, jadi tidak saling menimpa. Dikirim sesaat setelah buku ditutup dan saat rak disinkronkan.
- **Pratinjau web:** gambar halaman dikirim setelah berhenti menulis 10 detik, saat pindah halaman, dan beberapa detik setelah buku ditutup (paling banyak 8 halaman per sinkron rak).
- **Rak dan daftar isi ikut sinkron:** lihat bagian rak buku di atas.
- **Penampil web untuk teman tanpa Android:** `https://draw.amania.id/app` (atau tombol "Lihat di browser" di halaman undangan). Isinya halaman, daftar isi, tautan, rekaman dengan sorotan tulisan dan transkrip, serta komentar (bisa ditambah dan dibalas dari browser). Halamannya sendiri tidak bisa ditulisi dari browser. Ada kolom Cari untuk teks halaman dan transkrip: teks asli PDF dan tulisan tangan yang sudah pernah dikenali (Cari atau Ke teks) ikut terkirim bersama pratinjau halaman, dan pratinjau dikirim ulang begitu tulisan baru dikenali. Hasil halaman disorot di halamannya, hasil transkrip langsung memutar rekaman dari detik itu. Browser juga menampilkan siapa sedang di halaman mana. Perubahan dari anggota lain (komentar, pratinjau halaman, rekaman, transkrip, daftar isi) muncul langsung lewat koneksi realtime yang sama dengan aplikasi; tanda "● Langsung" di kanan atas menunjukkan koneksinya aktif, dan kalau putus browser kembali mengecek tiap 20 detik. Gambar halaman dikirim otomatis sebagai pratinjau JPEG (sisi terpanjang 1.600 px): saat halaman ditutup, atau 10 detik setelah berhenti menulis, paling banyak 5 halaman per 30 detik. Hanya anggota yang bisa mengedit yang mengirim pratinjau.

**Batasan kolaborasi:**
- Rekaman langsung tertinggal sekitar 20 detik dari kuliah. Buku yang tidak dibuka menerima rekaman baru saat buku itu dibuka.
- Piksel yang diubah dua orang di titik yang persis sama: milik perangkat yang menggabung yang dipakai.
- Karya mode melukis tidak disinkronkan.
- Daftar isi yang diubah dua editor bersamaan: perubahan terbaru yang dipakai.

**Uji:** `./gradlew testDebugUnitTest` menjalankan unit test codec, link undangan, impor PDF, teks PDF, pencarian tulisan, rak buku, daftar isi, tautan antarhalaman, penggabungan halaman, potongan audio rekaman langsung, dan sorotan putar ulang. Dengan server lokal (port 8010) dan Reverb (port 8080) menyala, `DRAWPAINT_SERVER=http://127.0.0.1:8010 ./gradlew testDebugUnitTest` juga menjalankan tes integrasi klien melawan server asli.

## Batasan yang perlu diketahui

- Goresan ke layer dengan blend mode atau clipping digambar langsung ke layer supaya tampilannya benar sejak pen menyentuh. Jedanya sedikit lebih besar dibanding layer Normal.
- Google Fonts butuh Google Play Services dan internet saat font pertama kali dipakai.
- Rekaman disimpan sebagai AAC (.aac) di folder buku supaya tetap bisa diputar walau aplikasi tertutup mendadak.
- PDF berisi gambar halaman (200 dpi untuk catatan) plus lapisan teks tak terlihat. Tulisan tangan hanya masuk lapisan teks kalau halamannya sudah pernah dikenali (Cari atau Ke teks) dan belum diubah sesudahnya.
- Ekspor PSD: adjustment layer dilewati dan mask dipanggang ke piksel layer. Impor PSD hanya 8-bit RGB (bukan PSB/CMYK/16-bit).
- Impor brush .abr diganti dengan "tip dari gambar".
- Split view memakai multi-window bawaan Android.
- Transkrip: kualitasnya bergantung pada pengenal suara Google dan kejernihan rekaman (suara dosen dari jauh atau ruangan bergema bisa banyak yang salah). Waktu tiap kalimat diperkirakan dari panjang teks di dalam potongan ±25 detik, jadi bisa meleset beberapa detik. Rekaman yang masih berjalan belum bisa ditranskrip.
- Komentar hanya untuk buku yang tersambung ke cloud, dan butuh internet saat dibuat.
- Kunci buku hanya melindungi lewat aplikasi ini. File buku tetap ada di penyimpanan aplikasi dan di cadangan, tidak dienkripsi.
- Kenali rumus memakai heuristik tata letak di atas pengenal tulisan biasa: pecahan, pangkat, dan indeks sederhana cukup andal, tapi matriks, integral bertingkat, dan tulisan miring bisa salah.
- Pemindai dokumen butuh Google Play services versi baru; tanpa itu tombol Pindai menampilkan pesan error.
- Cadangan ke Drive belum diuji dengan aplikasi Google Drive sungguhan; kalau Drive sedang offline, cadangan bisa gagal dan dicoba lagi sampai 3 kali.
- Kartu hafalan, tanda ★, dan tanggal ujian di buku yang tidak tersambung ke cloud hanya ada di perangkat itu (dan cadangan Drive). Jadwal kuliah dan kunci buku selalu hanya di perangkat itu.
- Sampah hanya ada di perangkat tempat menghapus dan tidak ikut cadangan. Menghapus aplikasi atau datanya juga menghapus isi Sampah.
- Menyalin atau memindah halaman tidak membawa rekaman suaranya. Halaman yang punya goresan teman yang belum dimuat harus dibuka dulu sekali.
- Kartu di buku yang terkunci tidak muncul di "Hari ini".
- PDF hasil ekspor menampilkan isi halaman tanpa selotip, jadi jawaban yang ditutup ikut terlihat.
- Tulisan yang disalin hilang saat aplikasi ditutup, dan tidak bisa ditempel di aplikasi lain.
- Impor audio menyimpan suara sebagai AAC mono; rekaman yang diimpor tidak tersambung ke tulisan karena tidak ada catatan waktunya.
- Impor PowerPoint/Word hanya tersedia kalau layanan konversinya dipasang di server (lihat README server); tanpa itu aplikasi hanya menerima PDF.
- Selotip dan tab tersinkron dengan aturan "yang terbaru menang" per buku/akun: mengubahnya di dua perangkat sekaligus membuat salah satu perubahan hilang. Buku yang sedang dibuka baru mengirim selotipnya setelah ditutup.
- Beberapa merek tablet (termasuk Xiaomi/POCO) bisa menunda alarm aplikasi yang dibatasi baterainya. Kalau pengingat jadwal tidak muncul, atur Penghemat baterai aplikasi ke "Tanpa batasan".

## Menjalankan di HP atau tablet

1. Contoh untuk POCO Pad (nama menu di merek lain bisa sedikit berbeda): **Setelan → Tentang tablet → ketuk "Versi OS" 7 kali**, lalu **Setelan tambahan → Opsi pengembang → aktifkan USB debugging** dan **"Instal lewat USB"**.
2. Sambungkan tablet dengan kabel USB lalu izinkan debugging di layar tablet.
3. Dari Android Studio tekan **Run ▶**, atau dari terminal:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew installDebug
```

**Emulator PC (x86_64):** APK biasa hanya berisi pustaka ARM. Tambahkan `-Pemulator`, misalnya `./gradlew assembleDebug -Pemulator`. Jangan pakai opsi ini untuk APK yang dibagikan (ukurannya jauh lebih besar).

Toolchain: AGP 9.5.0, Gradle 9.6.0, Kotlin 2.5.0, compileSdk/targetSdk 37, minSdk 29 (Android 10), JDK 25 dari Android Studio. SDK di `D:\Android\Sdk`.

## Rilis ke Play Store

- **Kunci upload:** `keystore/drawpaint-upload.jks` dan sandinya di `keystore.properties` (keduanya diabaikan `.gitignore`). **Simpan cadangan keduanya di tempat aman.** Pakai Play App Signing: kalau kunci upload hilang, bisa diganti lewat dukungan Google Play.
- **Build:** `./gradlew assembleRelease` (APK) atau `./gradlew bundleRelease` (AAB untuk Play Store). R8 aktif (kode dan resource dikecilkan): APK rilis ±17 MB, versi debug ±49 MB. `app/build/outputs/mapping/release/mapping.txt` perlu diunggah ke Play Console supaya laporan crash terbaca. Nama enum dipertahankan karena tersimpan di file buku.
- **Selalu buka APK rilis sebelum dibagikan.** R8 bisa membuang kelas yang dipanggil lewat refleksi tanpa ada error saat build (pernah terjadi: aplikasi crash saat dibuka karena konstruktor database WorkManager terbuang; aturannya ada di `app/proguard-rules.pro`).
- **Membagikan APK lewat situs:** naikkan `versionCode`, lalu taruh `draw-paint.apk` dan `release.json` (`version_code`, `version_name`, `size`, `sha256`, `notes`) di branch `release` repo GitHub. `pasang.sh` di VPS memasangnya ke halaman `/unduh`, dan aplikasi lama menampilkan pemberitahuan versi baru.
- **Kebijakan privasi:** `https://draw.amania.id/privasi` (setelah server dipasang). Isi `PRIVACY_CONTACT` di `.env` server supaya ada kontak.
- **Penghapusan akun:** di aplikasi (Lainnya → Akun → Hapus akun…). URL untuk Play Console: `https://draw.amania.id/privasi#hapus-akun`.
- **Jawaban formulir Data Safety** (sesuai kode saat ini):

| Data | Dikumpulkan | Dibagikan | Keterangan |
|---|---|---|---|
| Nama, alamat email, ID pengguna | Ya, opsional (hanya kalau membuat akun cloud) | Tidak | Fungsi aplikasi, pengelolaan akun |
| Rekaman suara | Ya, opsional (hanya buku yang disinkron) | Tidak* | Fungsi aplikasi |
| Foto/file (halaman, gambar, PDF, dokumen PowerPoint/Word yang diimpor) | Ya, opsional (buku yang disinkron; dokumen impor dihapus setelah diubah ke PDF) | Tidak | Fungsi aplikasi |
| Konten buatan pengguna lain (komentar, transkrip, teks halaman) | Ya, opsional | Tidak | Fungsi aplikasi |
| Log crash | Tidak otomatis (pengguna mengirim sendiri lewat email/bagikan) | Tidak | — |
| Lokasi, kontak, keuangan, riwayat browsing | Tidak | Tidak | — |

  Semua data dienkripsi saat dikirim (HTTPS/WSS) dan pengguna bisa meminta penghapusan. *Kalau model bahasa transkrip tidak ada di perangkat, audio dikirim ke pengenal suara online Google setelah pengguna setuju; nyatakan ini sesuai panduan Play untuk pemrosesan oleh penyedia layanan.

## Daftar uji pertama di tablet

1. Gambar dengan pen: ketebalan ikut tekanan, telapak tangan tidak menggambar.
2. Gerakkan pen cepat: garis menempel di ujung pen. Catat angka jeda di layar.
3. Impor foto lalu coret di atasnya.
4. Coba setiap alat di toolbar sekali. Kalau aplikasi tertutup sendiri, buka lagi dan kirim laporan crash yang muncul.
5. Putar tablet dan buka di HP: layout harus menyesuaikan.
6. Buat buku baru dengan tiap template (Cornell, planner, kalender, grafik, paranada) di A4 portrait dan landscape. Cek tulisan dan garis template tidak saling tumpuk.
7. Kunci satu buku, buka dengan sidik jari, tekan Home lalu kembali: isi buku harus tertutup sampai kunci dibuka lagi.
8. Pasang jadwal kuliah 2 menit dari sekarang dengan pengingat "tepat waktu": notifikasi harus muncul dan ketukannya membuka buku itu.
9. Tempel beberapa stiker (tabel, stempel PENTING!, catatan tempel), ubah ukurannya, lalu tulis di atasnya.
10. Tinta vektor: tulis di halaman baru, hapus satu kata dengan penghapus, pilih kalimat → Warnai goresan, lalu undo/redo.
11. Pindai 2–3 lembar kertas jadi buku baru; impor PDF yang punya bookmark dan cek daftar isinya.
12. Tutup jawaban dengan selotip, ketuk dengan jari untuk membuka dan menutup.
13. Buka 3 buku dan berpindah lewat tab; pasang widget di layar utama dan ketuk "Lanjut".
14. Install bersih: panduan awal muncul, Buat buku pertama membuka buku baru. Ganti bahasa ke English dan cek galeri.
15. Simpan cadangan ke Drive, lalu pulihkan di perangkat lain atau setelah hapus data.
16. Pasang APK rilis (`app-release.apk`): buka buku lama, karya, dan buku bersama untuk memastikan R8 tidak merusak apa pun.
17. Zoom tajam: tulis dengan tinta vektor, zoom 3–5×, tulisan harus tetap tajam; geser halaman dan tulis lagi saat di-zoom.
18. Bahasa: Pengaturan → Bahasa aplikasi → English, cek galeri, editor, dan semua panel; kembali ke Indonesia.
19. Pakai dua perangkat dengan akun yang sama: pasang selotip dan buka beberapa tab di satu perangkat, sinkron, lalu cek di perangkat lain.
20. Buku bersama berisi papan tulis: perluas ke kanan di satu perangkat, tunggu beberapa detik, halaman di perangkat teman harus ikut melebar.
21. Kartu hafalan: buat 2 kartu (salah satunya jawaban di halaman lain), Latihan, nilai Lupa lalu Ingat; tutup dan buka lagi buku, jumlah "perlu diulang" harus berkurang.
22. Berdampingan: buka buku PDF, tekan Berdampingan, menulis di kanan sambil zoom panel kiri, coba ⇄ Tulis dan pilih buku lain.
23. Layar kedua: sambungkan monitor/proyektor (HDMI/USB-C), mulai Presentasi; halaman harus tampil di monitor, laser pen ikut tampil, B = layar hitam, cabut kabel di tengah presentasi.
24. Zoom tajam Stabilo: di halaman baru, stabilo lalu tulis di atasnya, tempel teks, zoom 4×; stabilo dan tulisan tetap tajam dan teks tetap di atas.
25. Putar tablet beberapa kali dan seret pembagi layar terbagi bolak-balik: halaman harus tetap tampil dan pen tetap bisa menulis.
26. Tulis sesuatu, tunggu 3 detik, tutup paksa aplikasi dari daftar aplikasi terbaru, buka lagi: tulisannya harus ada.
27. Rekam, tekan ★ Penting dua kali (sekali dari notifikasi), hentikan, ketuk tandanya: pemutaran melompat ke detik itu.
28. Lingkari tulisan dengan Seleksi: coba Pindah, Warnai, dan Hapus dari bar yang muncul, lalu urungkan.
29. Tambahkan tanggal ujian untuk besok; kartu buku menampilkan "besok" dan pengingatnya muncul.
30. Dua perangkat, akun sama: buat kartu, tanda ★, tanggal ujian, dan template di satu perangkat, tutup bukunya, lalu buka rak di perangkat lain; semuanya harus muncul.
31. Tulis lalu beri stabilo, lingkari dengan Seleksi, dan Pindah: stabilonya ikut pindah; urungkan mengembalikan keduanya.
32. Presentasikan halaman berselotip: jawaban tertutup, ketuk satu selotip untuk membukanya, tombol T untuk semua.
33. Ganti Tampilan ke Mode terang dan Mode gelap; cek rak, editor, dialog, dan widget.
34. Pasang di HP tanpa pen: jari langsung menulis, dua jari menggeser dan zoom. Putar HP ke mendatar dan coba beberapa dialog. Di tablet, gores sekali dengan pen: sesudahnya jari menggeser halaman.
35. Hapus satu buku, satu karya, dan satu halaman bertulisan, lalu pulihkan ketiganya dari Sampah; isinya harus utuh.
36. Putar rekaman kuliah di 1,5× dan 2×, lompat ±10 detik, tutup panelnya: sorotan tulisan tetap cocok dengan suara.
37. Pilih 3 halaman sekaligus: pindahkan ke buku lain, bagikan sebagai PDF, lalu hapus dan pulihkan.
38. Isi jadwal, tanggal ujian, dan beberapa kartu di dua buku; cek "Hari ini", lalu Latihan dari sana.
39. Buka catatan cepat dari ikon aplikasi (tahan) dan dari ubin Setelan Cepat, juga saat buku lain sedang terbuka.
40. Dua akun di dua perangkat: sebut @nama di komentar, tutup aplikasi penerima, lalu tunggu notifikasinya (15 menit atau lebih) dan ketuk.
41. Nyalakan "Lewati bagian hening" pada rekaman kuliah sungguhan: ujung kalimat tidak boleh terpotong.
42. Tambah halaman di buku cloud, tulis, langsung tutup bukunya; halamannya harus muncul di penampil web dalam setengah menit.
43. Salin rumus berisi tulisan dan stabilo, tempel di buku lain yang kertasnya berbeda, putar 90° dan ubah ukurannya; tebal stabilonya harus sama dengan pratinjaunya.
44. Bagikan pesan suara WhatsApp dan rekaman 1–2 jam ke Draw Paint, pilih buku, putar, lalu buat transkripnya.
45. Impor PPTX dan DOCX sungguhan dari dosen lewat rak dan lewat "Buka dengan": urutan halaman, gambar, dan tabelnya harus benar. Coba juga tombol Batal di tengah proses.
46. Mulai timer fokus 25 menit, kunci layar, dan buka aplikasi lain: notifikasinya harus muncul tepat waktu dan menitnya tercatat di Hari ini.
47. Mulai merekam saat halaman di-zoom: posisi halaman tidak boleh berubah dan layar tidak boleh berkedip.
48. Rak → ikon akun → Lupa sandi: emailnya sampai (cek juga folder spam), tautannya membuka halaman ganti sandi, dan sandi barunya bisa dipakai.

## Mengukur jeda (gerbang M0)

Angka "Jeda input→GPU" mengukur waktu dari event pen sampai goresan dikirim ke GPU. Untuk jeda sampai layar:

1. Rekam layar dengan kamera HP lain dalam slow-motion 240 fps.
2. Gerakkan pen cepat dalam garis lurus.
3. Hitung frame antara ujung pen dan ujung garis. 1 frame = 4,2 ms. Target ≤ 5 frame (≈ 20 ms).
4. Ulangi dengan prediksi dimatikan (Atur → Prediksi gerakan pen).

## Struktur kode

```
app/src/main/java/com/drawpaint/app/
├── MainActivity.kt, DrawPaintApp.kt
├── RecordingService.kt      Rekam suara (foreground service mikrofon)
├── ClassReminders.kt        Alarm + notifikasi jadwal kuliah, receiver boot/jam berubah
├── FocusTimer.kt            Timer fokus: alarm, notifikasi, tetap jalan saat aplikasi ditutup
├── data/
│   ├── ArtworkStore.kt      Karya di disk: tile 256 px, mask, vektor, versi, frame timelapse
│   ├── AppSettings.kt       Preferensi, profil tekanan, toolbar, workspace, palet, brush kustom
│   ├── LayeredFormats.kt    PSD dan ORA (baca/tulis)
│   ├── Timelapse.kt         Encoder MP4 (MediaCodec H.264)
│   ├── Backup.kt            Zip cadangan, folder SAF, WorkManager harian
│   ├── Palettes.kt          Harmoni, palet dari foto, .gpl/.aco
│   ├── Exporter.kt          PNG/JPG/video ke galeri, share
│   ├── Notebook.kt          Kertas, buku catatan, halaman, tanda rekaman, perata layer CPU, PDF
│   ├── Moments.kt, Exams.kt Tanda ★ rekaman, hitung mundur ujian
│   ├── Trash.kt             Tempat sampah buku, karya, halaman (30 hari)
│   ├── PageExtras.kt        Selotip, kartu, daftar isi, tautan per halaman; salin/pindah antarbuku
│   ├── Playback.kt          Kecepatan putar dan lompatan rekaman
│   ├── Today.kt             Ringkasan "Hari ini"
│   ├── StudyStats.kt        Statistik belajar per perangkat
│   ├── Silence.kt           Bagian hening di rekaman
│   ├── Focus.kt             Aturan timer fokus
│   ├── AudioPcm.kt, AudioImport.kt  File audio apa pun → PCM → rekaman AAC
│   ├── SaveQueue.kt         Simpanan halaman berurutan, tidak saling menimpa
│   ├── cloud/DocImport.kt   PowerPoint/Word → PDF lewat server
│   ├── QuickNote.kt         Halaman catatan cepat
│   ├── AppUpdate.kt         Cek versi baru
│   ├── PageTemplates.kt     Template kertas buatan sendiri
│   ├── SampleBook.kt        Buku contoh
│   ├── ClassSchedule.kt     Jadwal kuliah mingguan, waktu pengingat berikutnya
│   ├── BookLock.kt          Kunci buku dengan kunci layar perangkat (BiometricPrompt)
│   ├── Stickers.kt          Definisi stiker & elemen (garis dan teks dalam mm)
│   └── BrushCodec.kt, CrashReporter.kt, Quietly.kt
├── engine/
│   ├── PaintEngine.kt       Input pen/jari, gestur, alat (seleksi, isi, gradien, transform, liquify, vektor)
│   ├── PaintRenderer.kt     Thread GL: front buffer, komposit + blend mode, undo, filter, simpan
│   ├── Shaders.kt           Shader komposit, filter, dab (smudge/blur/basah), mesh transform
│   ├── Gl.kt                Shader stamp brush (tip, butiran, dual, seleksi), framebuffer layer
│   ├── Brush.kt             16 brush + pulpen/pensil/brush pen/stabilo catatan, StrokeBuilder
│   ├── Document.kt          Layer, grup, mask, adjustment, goresan vektor, undo
│   ├── CanvasSurfaceView.kt Mencegah thread GL macet saat ukuran layar berubah cepat (Android 14+)
│   ├── SharpZoom.kt         Zoom tajam dan proyeksi layar
│   ├── InkClip.kt           Tulisan yang disalin (ukuran tetap dalam mm)
│   ├── Selection.kt         Mask seleksi, flood fill dengan tutup celah
│   ├── Guides.kt            Stabilizer, simetri, pola, perspektif, QuickShape
│   └── ImageLoader.kt
└── ui/
    ├── EditorScreen.kt      Layar gambar responsif (rail tablet kiri/kanan, bar HP)
    ├── EditorChrome.kt      Bar atas, rail, panel Lainnya, bar pen, bar seleksi (ToolLayout bisa dites)
    ├── ThemeUi.kt           Pilihan tampilan (ikuti sistem, terang, gelap)
    ├── Dialogs.kt           Dialog standar (bisa digulir, ringkas di HP mendatar)
    ├── ShelfChrome.kt       Tab rak, tombol Baru, menu, tampilan kosong
    ├── ToolIcons.kt         Ikon garis semua alat
    ├── FullScreenDialog.kt  Dialog yang benar-benar menutupi layar (presentasi, latihan, potong gambar)
    ├── TrashUi.kt, TodayUi.kt  Layar Sampah dan Hari ini
    ├── AlertsUi.kt, MentionField.kt, StudyStatsUi.kt  Notifikasi, saran @nama, statistik
    ├── PageSelectUi.kt      Pilih banyak halaman
    ├── InkPaste.kt          Papan klip tulisan dan tawaran Tempel
    ├── ImportUi.kt          Kemajuan impor dokumen, pilih buku untuk audio
    ├── FocusUi.kt           Timer fokus di Hari ini, dialog, dan kanvas
    ├── SteadyInsets.kt      Isi layar tidak bergeser saat bilah sistem muncul sebentar
    ├── PlaybackUi.kt        Kontrol putar rekaman dan pemutar kecil
    ├── MomentUi.kt, ExamUi.kt  Tanda ★ rekaman, tanggal ujian
    ├── GalleryScreen.kt     Galeri, impor PSD/ORA, pulihkan cadangan
    ├── Panels.kt            Brush, layer
    ├── ToolPanels.kt        Seleksi, isi, gradien, bentuk, liquify, vektor, bantu gambar, filter, dialog
    ├── ColorPanel.kt        Warna, harmoni, palet, jendela referensi
    ├── SettingsPanel.kt     Pengaturan, toolbar, workspace, cadangan
    ├── NotePanels.kt        Halaman, tautan, rekaman, jendela zoom, buku baru, print
    ├── Presentation.kt      Mode presentasi + laser pointer + tampilan presenter
    ├── Projector.kt         Layar kedua (Presentation API) + koordinat laser
    ├── FlashcardUi.kt       Dialog kartu hafalan + layar latihan
    ├── SplitUi.kt           Panel halaman berdampingan
    ├── StickerUi.kt         Penggambar stiker + dialog pemilih
    ├── ScheduleUi.kt        Dialog jadwal kuliah
    ├── LockUi.kt            Penutup buku terkunci saat aplikasi dibuka lagi
    ├── Tokens.kt            Palet warna bersama Android + web (ubah bersamaan dengan resources/views/partials/theme.blade.php)
    ├── BookCover.kt         Sampul kulit buku, huruf judul (Marcellus), warna sampul dari judul
    ├── TextTool.kt          Teks + pemilih font (sistem, Google Fonts, file)
    ├── CropDialog.kt        Potong/putar gambar
    └── ColorPicker.kt, Common.kt
```

PRD lengkap: https://claude.ai/artifact/CTNxk8zBzr7dRJkEtqWWnf
