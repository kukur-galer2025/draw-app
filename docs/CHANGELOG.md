# Catatan perubahan

## 0.20.2 (31 Desember 2026)

- **Foto dari galeri bisa dipilih banyak sekaligus**, sampai 30. Dulu hanya satu, dan pilihan "Beberapa foto sekaligus" terpisah di bawahnya dengan batas 10.
- Fotonya urut sesuai ketukan. Di Android yang belum bisa menjaga urutan ketukan, urut dari yang paling lama diambil; dulu acak.
- Di papan tulis, lebih dari 4 foto ditaruh berjajar di tempat kosong lalu diperlihatkan semuanya, tidak menimpa isi papan.
- Di layar mendatar, foto yang banyak tampil lebih besar.
- Kemajuannya terlihat, dan fotonya tidak salah masuk kalau halamannya diganti selagi dimuat.

## 0.20.1 (31 Desember 2026)

- **Diperbaiki: pena dan penghapus di papan tulis yang dilihat dari jauh.** Di papan yang tampil di bawah 60%, semua pena dulu mengecil sampai setipis rambut dan penghapusnya hampir tidak mengenai apa pun. Sekarang ukurannya di layar tidak lagi mengecil. Begitu juga stabilo, teks, kertas tempel, bentuk, tabel, stiker, dan tanda tangan baru.
- Di papan seperti itu, tulisan biasa tidak lagi bisa disangka gestur coret untuk menghapus atau lingkari untuk memilih.
- **PDF berhalaman raksasa** yang diimpor sebagai gambar di papan tulis kini seukuran kertas biasa. Dulu papannya harus dilihat pada 6–8%.
- Berlaku juga saat menulis dari browser.
- **Server**: kalau layanan realtime sedang mati sesaat, perubahan yang sudah tersimpan tidak lagi dijawab dengan galat.

Goresan tipis yang sudah telanjur ditulis tidak berubah sendiri. Pilih goresannya, lalu ketuk **Tebal**.

## 0.20.0 (31 Desember 2026)

- **Isi formulir PDF**: kolom isian di PDF bisa langsung diketik, dicentang, atau dipilih. Ketuk **Isi formulir** di atas halamannya, lalu pindah antarkolom dengan panah. Berlaku juga untuk PDF yang sudah diimpor sebelumnya.
- **Isi formulir yang sudah terisi kini terlihat.** Dulu halamannya tampak kosong, karena Android tidak menggambar isi kolom formulir. Ini berlaku saat PDF-nya diimpor; di impor lama, isinya muncul begitu kolomnya diketuk.
- **Tanda tangan**: tulis sekali, lalu tinggal tempel dari menu Sisipkan atau di kolom tanda tangan. Disimpan di perangkat dan di cadangan, hitam atau biru.
- **Tugas**: daftar centang yang diketik di semua buku terkumpul di satu tempat, di bilah samping, layar Hari ini, dan beranda. Mencentang di sana juga mencentang di halamannya.
- **Ambil teks**: pilih foto, slide, atau bagian halaman, lalu Lainnya → Ambil teks. Tulisan cetaknya bisa diperbaiki, disalin, atau ditaruh di halaman. Dibaca di perangkat.
- **Kirim teks dan link dari aplikasi lain**: bagikan dari Chrome atau WhatsApp ke Prima-Notes, lalu pilih bukunya. Teks yang panjang dilanjutkan ke halaman baru. File `.txt` juga bisa.
- Diperbaiki: mengetuk tengah teks yang sudah ada kini menaruh kursor di sana. Dulu kursornya selalu di depan.
- Hasil Terjemahkan yang jatuh di luar layar papan tulis kini langsung diperlihatkan.

Centang yang ditulis tangan tidak ikut di daftar Tugas. Tanda tangannya berupa gambar goresan, bukan tanda tangan elektronik bersertifikat.

## Web, 30 Desember 2026 (setelah 0.19.0)

- **Menulis dari browser**: buka buku di laptop, lalu ketuk **Tulis**. Ada pena, stabilo, penghapus, teks, urungkan, ulangi, dan tambah halaman. Bisa di halaman biasa dan papan tulis.
- Tulisannya langsung muncul di aplikasi yang membuka halaman yang sama, dan sebaliknya.
- Pena stylus di browser memakai tekanan aslinya. Setelah pena dipakai, jari hanya menggeser.
- Saat internet putus, coretan disimpan di browser dan dikirim setelah tersambung lagi.
- Hanya pemilik dan pengedit yang bisa menulis. Pelihat tetap hanya membaca.

Bentuk, gambar, tabel, dan layer hanya bisa dilihat di browser. Aplikasinya tidak berubah, jadi cukup memperbarui server.

## 0.19.0 (30 Desember 2026)

- **Teks di dalam gambar kini bisa dicari**: slide yang diimpor sebagai gambar, foto papan tulis, tangkapan layar, dan PDF hasil pindaian. Hasilnya bertanda gambar, dan ketukannya langsung menuju letak kata itu. Gambarnya dibaca di perangkat, tidak dikirim ke mana pun.
- **Tanya catatanku**: tanya dengan kalimat biasa dari rak atau dari dalam buku. Jawabannya disusun AI dari catatanmu sendiri, lengkap dengan link ke halaman sumbernya. Sebelum dikirim, kamu bisa melihat dan membuang halaman yang akan dipakai.
- **Terjemahkan bagian terpilih**: pilih tulisan tangan, gambar, atau teks PDF, lalu **Terjemahkan**. Hasilnya bisa disalin atau ditaruh di tempat kosong di dekatnya. Ada sepuluh bahasa.
- Hasil pencarian muncul sedikit demi sedikit, tidak menunggu semua halaman selesai dibaca.
- Di bilah pilihan tulisan, **Ingatkan** pindah ke menu **Lainnya** supaya semua tombolnya muat.

Tanya catatanku dan Terjemahkan butuh akun, internet, dan server 0.19.0.

## 0.18.0 (30 Desember 2026)

- **PDF, PowerPoint, dan Word kini bisa masuk sebagai gambar di papan tulis.** Setiap mengimpor, kamu memilih: **Sebagai halaman** seperti sebelumnya, atau **Sebagai gambar di papan tulis**.
- Sebagai gambar, semua halamannya berjajar di ruang yang luas. Tiap gambar bisa digeser, diperbesar, dipangkas, dan ditulisi di sekelilingnya.
- Dari papan yang sedang terbuka, gambarnya masuk ke tempat kosong di papan itu dan bisa diurungkan sekaligus. Dari halaman biasa, dibuatkan papan baru sesudahnya.
- Dokumen lebih dari 24 halaman dibagi menjadi beberapa papan.
- Di papan tulis, **PDF, Word, atau PowerPoint** kini ada di bagian atas menu Sisipkan.
- **Salin jadi papan tulis** menyusun halamannya lebih melebar, jadi tampil lebih besar di layar.

## 0.17.1 (30 Desember 2026)

- **Ganti kertas kini bisa di halaman hasil PDF, pindaian, dan gambar.** Dulu pilihannya terkunci dan hanya berlaku untuk halaman lain. Tulisanmu tetap ada, bisa diurungkan, dan isi lamanya tersimpan di Riwayat versi.
- **Semua halaman** tetap tidak menyentuh isi PDF dan gambar. Di buku papan tulis, hasilnya sekarang diberitahukan.
- Pratinjau Ganti kertas di buku papan tulis memakai ukuran halaman yang sebenarnya, bukan persegi.

## 0.17.0 (29 Desember 2026)

### Papan tulis
- **Papan yang penuh coretan tetap lancar digeser dan diperbesar.** Dulu semua coretan digambar ulang di setiap gerakan. Sekarang hanya bagian yang baru terlihat.
- **Ruangnya kini jauh lebih luas**: dari 2,5 meter menjadi sekitar 100 × 100 meter. Menulis ke arah mana pun dari papan yang sudah ada langsung bisa.
- **Bingkai**: beri nama satu bagian papan dari tombol # di dekat angka zoom, atau dari benda yang dipilih. Bingkai bisa ditampilkan satu per satu seperti presentasi, dan diekspor sendiri. Menggeser tepinya ikut membawa semua isinya.
- **Ratakan dan bagi jarak**: pilih beberapa kotak, lalu ketuk **Ratakan** di bilah pilihan.
- **Rapikan diagram**: pilih satu kotak yang tersambung. Seluruh diagramnya disusun ulang, dan tulisan tangan di dalam kotaknya ikut pindah.
- Garis penghubung beserta labelnya tetap menempel saat beberapa kotak atau satu bingkai digeser sekaligus.
- Kotak kecil lebih mudah digeser dari tengahnya tanpa sengaja mengubah ukurannya.

### Folder
- **Folder bisa diisi papan tulis**, bukan hanya buku. Di dalam folder, tombol **Tambah** berisi Buku baru, Papan tulis, dan Masukkan yang sudah ada.
- Panel samping punya tempat sendiri untuk **Papan tulis**, dan kartu folder menghitung keduanya, misalnya "1 buku · 1 papan".
- PDF dan pindaian yang diimpor saat sebuah folder dibuka langsung masuk ke folder itu.

### Semua halaman
- **Alamat web bisa diketuk**: alamat yang kamu ketik atau tempel menjadi biru dan terbuka di browser. Dengan alat Pilih, gunakan tombol **Buka link**. Alamatnya juga bisa diketuk di PDF hasil ekspor.
- **Stiker GIF bergerak**: Sisipkan → Stiker GIF, dari berkas di galerimu.
- **Tempel dari clipboard** kini menerima teks dan alamat web, tidak hanya gambar.

### Perbaikan
- **Hapus permanen dan Kosongkan Sampah kini juga menghapus salinannya di server saat itu juga.** Sebelumnya salinan di server baru hilang setelah 30 hari. Kalau servernya tidak terjangkau, aplikasi memberi tahu.
- **Aplikasi tidak lagi berhenti mendadak** saat kamu menambah halaman di buku yang tersinkron lalu menulis di sana, sementara servernya tidak terjangkau. Tulisannya menunggu dan terkirim begitu tersambung lagi. Kesalahan ini sudah ada sejak versi awal.
- Garis bawah dan tanda ejaan di papan tulis tidak lagi terlalu tebal.
- Ekspor papan yang sangat lebar lebih kecil, karena titik kertasnya dijarangkan.
- Dalam bahasa Inggris, tombol memutar benda tertulis "Rotate", bukan "Play".

### Perlu diketahui
- Papan tulis tetap punya batas, walau sangat jauh.
- Tidak ada pencarian GIF di dalam aplikasi. Di gambar dan PDF hasil ekspor, GIF menjadi gambar diam.
- Teman yang ikut menulis di papan sebaiknya memperbarui aplikasinya. Di versi lama, isi di luar area 2,5 meter tidak terlihat, GIF tidak bergerak, dan bingkai tampil sebagai kotak biasa.
- Perbarui juga servernya. Server lama menolak komentar yang ditaruh jauh di luar area lama.

## 0.16.0 (29 Desember 2026)

### Papan tulis
- **Kotak tersambung sekali ketuk**: pilih kertas tempel atau bentuk, lalu ketuk **+** di salah satu sisinya. Kotak baru muncul, sudah tersambung panah dan siap diketik.
- **Garis siku**: panah penghubung bisa lurus, lengkung, atau siku. Garis siku mencari jalannya sendiri dan ikut saat kotaknya digeser.
- **Isi awal**: papan baru bisa dimulai dari peta pikiran, alur kerja, papan tugas, curah ide, garis waktu, analisis SWOT, rencana minggu, atau rapat. Di papan yang sudah ada, buka **Sisipkan → Template papan**.
- **Diagram dari AI**: tulis yang kamu butuhkan, lalu AI menyusunnya menjadi alur kerja, peta pikiran, atau garis waktu. Hasilnya kotak dan garis biasa yang bisa diubah. Bisa juga memakai isi halaman yang terbuka, termasuk di halaman biasa.
- **Salin jadi papan tulis** di menu buku menjajarkan semua halamannya di satu ruang. Tulisannya tetap bisa disunting dan buku aslinya tidak berubah.
- Papan yang baru pertama kali dibuka langsung memperlihatkan semua isinya.

### Perlu diketahui
- Diagram dari AI butuh internet, akun, dan server yang sudah diperbarui. Permintaannya dikirim ke layanan AI gratis setelah kamu menyetujuinya, dan hasilnya bisa salah.
- Saat buku disalin menjadi papan, halaman PDF, template, dan lukisan menjadi gambar. Buku yang lebih dari 24 halaman dibagi menjadi beberapa papan.
- Di aplikasi versi lama, garis siku tampil lurus.

## 0.15.0 (28 Desember 2026)

### Papan tulis
- **Papan tulis** di beranda membuka ruang kosong 2,5 × 2,5 meter tanpa tepi halaman. Pilih nama, pola latar (titik, kotak, garis, polos), dan warnanya.
- Geser ke segala arah dan perbesar sampai tulisan kecil tetap tajam. Peta kecil di pojok menunjukkan posisimu dan bisa disembunyikan. Ketuk angka zoom untuk melihat semua isi atau kembali ke ukuran asli.
- **Kertas tempel** enam warna: ketuk warnanya, lalu langsung mengetik.
- **Panah penghubung**: tarik dari satu kertas ke kertas lain. Panahnya ikut saat kertasnya digeser.
- Satu buku boleh berisi halaman biasa dan papan sekaligus. Papan juga bisa ditambahkan ke buku PDF.
- Ekspor, presentasi, pratinjau web, dan kartu beranda hanya mengambil bagian papan yang terisi.
- Menulis bersama, komentar, dan laser bekerja seperti di halaman biasa.

### Menulis dan membaca
- Alat bisa dilepas: ketuk alat yang sedang aktif sekali lagi. Selama tidak ada alat yang aktif, jari dan pena hanya menggeser halaman.
- Tombol **+** di samping nomor halaman menambah halaman di atas atau di bawah halaman yang terbuka, juga di HP.

### Perbaikan
- Layar tidak lagi berkedip saat menggulir dari satu halaman ke halaman berikutnya.
- Buku yang dibuka selagi unggahan pertamanya masih berjalan langsung tersinkron. Sebelumnya tulisannya baru terkirim pada perubahan berikutnya setelah buku ditutup dan dibuka lagi.

### Perlu diketahui
- Papan tulis luas, tetapi tetap berbatas. Itu bukan kanvas tak terhingga.
- Teman yang ikut menulis di papan sebaiknya memperbarui aplikasinya. Server juga perlu diperbarui supaya komentar dari web jatuh di tempat yang tepat.

## 0.14.0 (28 Desember 2026)

### Tabel
- **Sisipkan → Tabel** menaruh tabel di halaman. Isi selnya dengan ketikan, atau tulis langsung di atasnya dengan pena.
- Baris dan kolom bisa ditambah, dihapus, dan diatur lebarnya. Baris judul bisa dinyalakan atau dimatikan.
- Isi sel ikut tersalin ke ekspor PDF, Word, dan SVG.
- Tabel baru mencari tempat kosong, jadi tidak menumpuk di atas tabel yang sudah ada.

### Tautan balik
- Panel halaman menampilkan halaman lain yang menautkan halaman ini. Ketuk untuk membukanya.

### Putar halaman
- Satu halaman, beberapa halaman terpilih, atau halaman PDF bisa diputar 90 derajat. Tulisan, gambar, teks, komentar, dan tautannya ikut berputar, dan empat putaran kembali persis seperti semula.
- Di buku bersama, halaman teman ikut berganti. Kalau teman sedang membuka halaman itu, aplikasi meminta menunggu dulu.
- "Ganti kertas" bisa meluruskan garis kertas pada halaman yang sudah diputar.

### Ekspor
- Ekspor hanya area yang dipilih, sebagai gambar, PDF, atau SVG. Teks PDF di dalam area tetap bisa dicari.
- Ekspor halaman sebagai **SVG**, yang tetap tajam di ukuran berapa pun.

### Perbaikan
- Halaman mendatar tampil utuh di kartu beranda dan di daftar halaman web.

### Perlu diketahui
- Teman yang memakai buku bersama sebaiknya ikut memperbarui. Versi 0.13.0 membuang isi sel kalau tabelnya diubah dari sana.
- Goresan yang ditulis teman di halaman lama tepat saat halaman itu diputar tertinggal di halaman lama, yang masuk ke tempat sampah.

## 0.13.0 (27 Desember 2026)

### Masuk dengan Google
- Tombol **Lanjutkan dengan Google** ada di lembar akun aplikasi dan di halaman masuk web. Masuk dengan email dan kata sandi tetap bisa.
- Email yang sama tetap satu akun. Kalau akunnya sudah punya kata sandi, kata sandi itu bisa diminta sekali saat pertama kali dihubungkan, supaya orang yang mendaftar lebih dulu dengan email orang lain tidak ikut mendapat akses.
- Akun yang dibuat lewat Google belum punya kata sandi. Kata sandi bisa dibuat lewat link ke email, dan akunnya bisa dihapus dengan memilih akun Google sekali lagi.
- Yang diterima server dari Google hanya nama, email, alamat foto profil, dan nomor akun.
- Server lama atau server sendiri tanpa Client ID Google tidak menampilkan tombolnya.

### Web
- "Lupa kata sandi?" sekarang ada di halaman masuk.
- Masuk dari alamat yang sama dengan halaman tujuan tidak lagi berhenti di halaman masuk.

## 0.12.0 (27 Desember 2026)

### Tulisan jadi pengingat
- Lingkari tulisan seperti "bayar listrik Jumat 10.00", lalu ketuk **Ingatkan**. Tanggal, jam, dan pengulangannya sudah terisi, dan kamu memeriksanya sebelum disimpan. Teks ketikan juga bisa.
- Tulisan aslinya tampil di lembar yang sama, jadi angka yang salah terbaca langsung kelihatan.
- Pembacaannya berjalan di perangkat. Tulisanmu tidak dikirim ke mana pun.
- Pengingat tampil di Hari ini, di widget, dan sebagai pin jam di samping tulisannya. Ketuk pinnya untuk mengubah atau menyelesaikannya.
- Notifikasinya membuka halaman asalnya. Untuk buku terkunci, isi pengingatnya tidak ditampilkan.

### Tanda tanya
- Tulis **?** di samping bagian yang belum jelas. Semuanya terkumpul di daftar "Tanda tanya", untuk satu buku atau semua buku.
- Ketuk satu butir untuk membuka halamannya. Kalau saat itu sedang merekam, rekamannya diputar dari detik yang sama.
- Bagian yang sudah dipahami ditandai "Sudah jelas" tanpa mengubah tulisanmu.

### Sejak terakhir kubuka
- Di buku bersama, tulisan teman yang belum kamu lihat diputar ulang goresan demi goresan, lengkap dengan nama penulisnya.

### Halaman bercerita
- **Bagikan → Halaman bercerita** membuat link yang memutar ulang tulisanmu bersama rekaman suaramu, atau tanpa suara. Penerimanya cukup membuka browser, tanpa akun dan tanpa aplikasi.
- Bisa dijeda, dilompati, dipercepat, dan diperbesar mengikuti pena. Mengetuk tulisan melompat ke saat tulisan itu dibuat.
- Link berlaku 1, 7, atau 30 hari dan bisa dicabut kapan saja. Sebelum link dibuat, aplikasi menyebutkan apa saja yang akan terlihat dan terdengar.
- Paling banyak 20 halaman per link. Yang diputar adalah goresan pena; gambar dan teks ketikan tampil sejak awal.

### Perbaikan
- Tulisan tangan lebih sering terbaca benar di "Ke teks", pencarian, dan pengingat. Huruf yang palangnya ditulis lebih dulu (B, T, F, 5) dan baris yang miring dulu terpotong menjadi beberapa baris. Halaman lama dibaca ulang saat dicari.
- Bahasa Inggris: pilihan "Kotak" pada alat Pilih dan pemilih warna tidak lagi tertulis "Grid", dan ukuran kertas "Persegi" tidak lagi tertulis "Rectangle".

## 0.11.0 (27 Desember 2026)

Aplikasi berganti nama menjadi **Prima-Notes** dan pusatnya sekarang buku catatan. Melukis tetap ada di "Sketsa" dan mode "Menggambar". Semua buku, sketsa, dan akun dari versi 0.10 tetap terbaca.

### Menulis
- Mesin sentuh baru. Pena selalu menang atas telapak, dan goresan yang sedang berjalan tidak terputus oleh sentuhan lain.
- Lima mode masukan: Otomatis, Pena menulis dan jari menggeser, Pena saja, Pena dan jari, Jari saja.
- Penghalus garis empat tingkat, profil tekanan per pena, dan kalibrasi. Pena tanpa sensor tekanan menghasilkan garis setebal pilihan, bukan tekanan buatan.
- Halaman "Uji pena" di Pengaturan menunjukkan apa yang diterima aplikasi dari penamu. Tidak ada yang dikirim keluar perangkat.
- Pena baru: bolpoin, pena tinta, gel, fineliner, kaligrafi, spidol, pensil mekanik, pena kuas.
- Gestur pena: lingkari untuk memilih, coret untuk menghapus, tahan untuk merapikan bentuk. Masing-masing bisa dimatikan.
- "Rapikan tulisan" meluruskan baris dan jaraknya untuk satu halaman atau tulisan yang dipilih.
- Stabilo menempel ke baris teks PDF dan tetap terbaca di kertas gelap.
- Zoom tulis baru. Selesai menulis, tampilan kembali ke baris terakhir.

### Halaman dan buku
- Rak baru: Beranda, Catatan, Terbaru, Favorit, Dokumen, Sketsa, Template, Sampah, serta folder bertingkat.
- Layar "Buku baru" dengan pratinjau langsung: sampul, ukuran, jenis, warna, jarak garis, dan margin kertas.
- Halaman bergulir menerus dalam empat arah, dan halaman mana pun yang terlihat bisa ditulisi.
- Kertas halaman yang sudah ditulisi bisa diganti, untuk satu halaman atau seluruh buku, dan bisa diurungkan.
- Papan tulis bisa dilebarkan lewat tombol + di tepinya dan punya peta kecil.
- Riwayat versi untuk setiap halaman. Isi lama disimpan sekali sehari sebelum halaman berubah, juga kalau yang mengubah teman.
- Layar belah yang bisa digeser, tab buku, dan pintasan papan ketik.

### Objek, teks, dan PDF
- Foto, teks, stiker, dan bentuk menjadi objek terpisah yang bisa diubah lagi. Ada 24 bentuk, konektor yang ikut bergerak, tabel, dan garis perataan.
- Mengetik langsung di halaman dengan gaya huruf, daftar, dan ceklis.
- Teks PDF bisa dipilih, disalin, distabilo, digarisbawahi, dan dicoret, juga di halaman yang disimpan terputar.
- PDF bersandi bisa dibuka.
- Ekspor PDF mempertahankan halaman asli, daftar isi, dan tautannya. Tulisan tetap tajam karena berupa vektor.
- Ekspor ke Word, teks, PNG, JPEG, dan berkas Prima-Notes, dengan rentang halaman, kemajuan, dan tombol Batal.

### Ringkasan dan kartu hafalan
- "Ringkas dengan AI" membaca tulisan tangan, ketikan, dan isi PDF. Ringkasannya bisa diperbaiki, disalin, dibagikan, atau ditaruh di halaman baru.
- Kartu hafalan bisa diketik sendiri atau dibuat AI dari halaman yang kamu pilih. Setiap kartu bisa diperiksa, diubah, dan dibuang sebelum disimpan.
- AI hanya berjalan saat tombolnya ditekan, dan pertama kali selalu meminta persetujuan. Halaman yang dipilih dikirim ke Google Gemini, atau ke Groq dan OpenRouter kalau Gemini sedang penuh. Isinya tidak privat di sana, jadi jangan dipakai untuk catatan rahasia. Persetujuan bisa ditarik di Pengaturan.
- Tombolnya hanya muncul kalau pemilik server sudah memasang kuncinya. Jatahnya 30 permintaan per orang per hari.

### Suara
- Rekaman bisa dijeda, diberi nama, dan dibagikan. Tulisan disorot per kata saat diputar.
- Transkrip online hanya berjalan setelah kamu setuju.

### Menggambar
- Panel layer baru. Layer bisa diseret masuk dan keluar grup, dan mengelompokkan bisa diurungkan.
- PSD dan ORA dibaca dan ditulis satu layer pada satu waktu, jadi sketsa berlayer banyak tidak lagi gagal karena memori.
- Berkas PSD atau ORA yang rusak ditolak dengan pesan yang jelas dan tidak meninggalkan sketsa setengah jadi.
- Video proses menggambar mengikuti bentuk kanvas, ditutup dengan gambar akhir, dan bisa dibatalkan.
- Garis bantu simetri dan perspektif lebih pucat supaya tidak bersaing dengan gambar.

### Kolaborasi dan penyimpanan
- Perubahan teman muncul di halaman yang terbuka tanpa memuat ulang, dan riwayat Urungkan tetap ada.
- Perubahan yang dibuat saat offline, atau tepat sebelum aplikasi tertutup, tetap terkirim. Goresan tidak dobel dan tidak hilang.
- Status simpan jujur: "Tersimpan" baru tampil setelah berkasnya tertulis, dan simpanan yang gagal dicoba lagi.
- Buku yang dikeluarkan dari cloud tidak diunggah lagi diam-diam.
- Pesan kesalahan menjelaskan sebabnya dengan bahasa biasa.

### Situs dan server
- Tampilan situs dan penampil web disamakan dengan aplikasi.
- **Perlu diketahui sebelum memperbarui server:** pembersihan malam sekarang juga menghapus salinan lama isi halaman. Yang disimpan: semua salinan dari 24 jam terakhir, satu per hari selama 30 hari, dan isi yang sekarang selalu. Pembersihan pertama setelah pembaruan akan menghapus salinan yang sudah menumpuk.
- Buku yang pernah dihapus dari cloud bisa diunggah lagi (sebelumnya gagal dengan kesalahan 500).

### Buku bersama dengan versi campuran
Perbarui semua perangkat yang memakai buku yang sama. Perangkat 0.10 tetap bisa membuka dan menulis, tetapi foto, teks, dan bentuk baru hanya tampil sebagai gambar di sana. Kalau objek itu diubah dari 0.10, detailnya hilang dan tidak bisa disunting lagi.

### Dependensi baru
- `com.tom-roush:pdfbox-android` 2.0.27.0 (Apache 2.0), untuk membaca letak huruf PDF di semua versi Android dan mengekspor tanpa merusak halaman aslinya.

## 0.10.0
Salin-tempel tulisan, impor audio dan Office, timer fokus, email lupa sandi.

## 0.9.0
Catatan cepat, notifikasi komentar, statistik belajar, halaman web baru.
