# Laporan pengujian

Versi 0.20.2, 31 Desember 2026. PC Windows 11 dan emulator Android 14 (x86_64).

**Belum diuji di perangkat asli.** Tekanan pena, telapak, jeda layar, pemindai, transkrip, proyektor, dan kolaborasi antardua perangkat belum terbukti di sana. Lihat [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md).

## Ringkasan

| Pemeriksaan | Hasil |
|---|---|
| Tes aplikasi (`testDebugUnitTest`) | 803 tes: 802 lolos, 0 gagal, 1 dilewati |
| Tes integrasi dengan server lokal | 19, termasuk dalam angka di atas |
| Tes server (PHPUnit) | 172 lolos, 0 gagal |
| Gaya kode PHP (Pint) | Bersih |
| Android Lint | 0 error, 204 peringatan, 1 petunjuk. 172 peringatan adalah saran gaya `UseKtx`. Putaran pertama di 0.11 menemukan 7 error: 4 konstanta gaya huruf dan pemenggalan baris (diperbaiki), 3 `RestrictedApi` di `MainActivity.dispatchKeyEvent` (salah deteksi yang sudah dikenal, ditandai di kode) |
| Build rilis (R8) | Berhasil, 42 MB (sebelumnya 22,3 MB; pembaca teks gambar ikut di dalam APK). Tanda tangan, izin, dan ukuran 0.20.0 sama dengan 0.19.0. Formulir, tanda tangan, tugas, ambil teks, dan teks kiriman (0.20.0) dicoba di varian emulator dari build rilis. Impor pindaian dan pencarian teks di gambar (0.19.0) dicoba di varian emulator dari build rilis. Perubahan 0.17.1 dan 0.18.0 dicoba di build debug. Varian emulator dari build rilis dicoba untuk versi sebelumnya: GIF bergerak sebelum dan sesudah aplikasi dibuka ulang, isi papan di luar area lama, dan panel bingkai (0.17.0), template papan, buku menjadi papan, dan diagram AI (0.16.0; untuk yang terakhir, build ujinya sementara mengizinkan http ke server lokal), lalu dari pemasangan baru dalam bahasa Inggris: papan tulis baru, kertas tempel, melepas pena, dan membuka lagi setelah ditutup paksa (0.15.0), tabel, putar halaman, mengetik di tabel yang terputar, pencarian isi sel, serta ekspor PDF, SVG, dan Word (0.14.0), lembar akun dan tombol Google (0.13.0), serta di 0.12.0 buku baru, teks ketikan, pengingat sampai notifikasinya berbunyi, buku terkunci, dan lembar halaman bercerita tanpa akun. Tidak ada crash |
| Memperbarui dari 0.11.0 | Lolos di emulator (build debug, tanpa akun). Dua buku, lima halaman, dan kartu hafalannya tetap ada. Ke-312 berkas data sama persis sebelum dan sesudah |
| Memperbarui dari 0.10.0 | Lolos di emulator (build debug). Buku dua halaman, rekaman, sketsa empat layer, folder, favorit, dan akun dari 0.10.0 tetap utuh. Berkas isi halaman sama persis sebelum dan sesudah. Goresan yang dibuat offline di 0.10.0 terkirim sekali setelah pembaruan |
| Tes tampilan otomatis | Tidak ada. Tampilan dicoba langsung di emulator |

Satu tes yang dilewati adalah konversi PowerPoint dan Word, yang butuh LibreOffice di server.

## Yang diminta diuji

| Topik | Tes |
|---|---|
| Pilihan kertas, buku baru | `PaperTest`, `BookDraftTest`, `PagePaperTest` |
| Pena, warna, bilah alat | `ToolSettingsTest`, `PenSampleTest`, `PaletteTest`, `EditorChromeTest` |
| Layer aktif, urutan, grup | `LayerOrderTest`, `LayeredFileTest` |
| Tekanan | `InkQualityTest`, `PenReportTest` |
| Nomor pointer, goresan dibatalkan, telapak | `TouchArbiterTest` |
| Koordinat, zoom, geser | `PageFitTest`, `PageStripTest`, `SharpZoomTest`, `WriteBoxTest` |
| Urungkan dan ulangi | `UndoHistoryTest`, `InkEditTest` |
| Simpan otomatis dan pulih | `SaveSafetyTest`, `ChangeLedgerTest`, `VersionsTest` |
| Halaman, buka lagi, dokumen besar | `NotebookPagesTest`, `StressTest` |
| PDF dan ekspor | `PdfTextTest`, `PdfOutlineTest`, `DocTextTest`, `ExportTest`, `PdfFormTest` |
| Tab dan layar belah | `TabSyncTest`, `SplitAndProjectorTest` |
| Kolaborasi dan penggabungan | `PageMergeTest`, `VectorMergeTest`, `LivePageTest`, `ServerIntegrationTest` |
| Kartu hafalan dan AI | `FlashcardsTest`, `StudySyncTest`, `NoteAiTest`, di server `AiTest` |
| Pengingat dari tulisan | `WhenTextTest`, `RemindersTest`, di server `StudyTest` |
| Tugas, teks kiriman, teks dari gambar | `TasksTest`, `SharedTextTest`, `PrintedTextTest` |
| Pengelompokan baris tulisan | `HandwritingTest` |
| Tanda tanya | `QuestionsTest` |
| Sejak terakhir kubuka | `NewsTest` |
| Halaman bercerita | `StoryTest`, di server `StoryTest` |
| Masuk dengan Google | `GoogleSignInTest`, di server `AuthTest` |
| Tabel | `TablesTest`, `PageObjectTest` |
| Putar halaman | `PageTurnTest`, `ServerIntegrationTest`, di server `PageTest` |
| Tautan balik | `PageLinkTest` |
| Ekspor SVG | `SvgExportTest` |
| Papan tulis | `WhiteboardTest`, di server `PageTest` |
| Kotak tersambung, garis siku | `ConnectorTest` |
| Ratakan, bagi jarak, rapikan diagram | `ArrangeTest` |
| Bingkai | `FrameTest` |
| Papan padat: bagian yang digambar ulang, stamp yang dilewati | `InkCacheTest` |
| Papan di dalam folder | `ShelfTest` |
| Hapus permanen sampai ke server | `TrashCloudTest` |
| Alamat web di teks | `WebLinksTest` |
| Stiker GIF | `GifTest` |
| Template papan, diagram, tempat kosong | `BoardPlanTest`, di server `AiTest` |
| Tanya catatanku: memilih halaman | `AskNotesTest`, `NoteAiTest`, di server `AiTest` |
| Tempat kosong untuk terjemahan | `FreeSpotTest` |
| Terjemahan lengkap | `I18nTest` |

Tema, putaran layar, dan dokumen versi lama diperiksa di emulator, bukan lewat tes otomatis.

## Uji beban

Data buatan, diukur di PC dan bukan di tablet:

| Beban | Waktu |
|---|---|
| Membuat dan membaca buku 150 halaman | 0,26 detik |
| 6.000 goresan di satu halaman | 0,37 detik |
| Satu goresan berisi 60.000 titik | 0,07 detik |
| 100 kali simpan dan buka lagi | 2,9 detik, tidak ada yang hilang |

Papan berisi sekitar 1.900 goresan di emulator tablet 2560 × 1600:

| | Hasil |
|---|---|
| Kode lama, digeser pada zoom 14% | 34 bingkai dalam 1,8 detik, yang terlama 8,2 detik |
| Sekarang, digeser pada zoom 40% dengan layar penuh tulisan | 36–53 bingkai per detik tampil di layar, jeda terlama 0,05 detik |
| Sekarang, dicubit di tempat yang sama | 32 bingkai per detik, jeda terlama 0,05 detik |

Baris kedua dan ketiga diukur pada build rilis dari catatan tampilan Android, termasuk tepat setelah aplikasi dipasang. Baris pertama diukur di dalam aplikasi sambil menunggu GPU, jadi angkanya sedikit lebih berat. Setelah menulis, memakai stabilo, menghapus, mengurungkan, mengulang, menggeser, dan mencubit, gambarnya sama dengan yang digambar ulang dari awal. Angka di POCO Pad belum diukur.

Di emulator: impor PDF 160 halaman ±42 detik, ekspornya ±6 detik.

## Dicoba langsung di emulator

- Pena virtual 240 Hz dengan tekanan dan kemiringan, bersama sentuhan telapak dan jari.
- Semua layar yang disebut di [UI_UX_AUDIT.md](UI_UX_AUDIT.md).
- Aplikasi dimatikan paksa tepat setelah menulis: tulisannya tetap ada dan tetap terkirim.
- PDF dengan halaman terputar dan terpotong: letak setiap baris teks dan tautan hasil ekspor sama dengan aslinya.
- PSD dan ORA berlayer: diekspor, dibaca program lain, lalu diimpor kembali.
- Perubahan langsung dua arah antara emulator dan klien uji, termasuk saat salah satunya offline.
- Sorotan putar ulang rekaman di kertas terang dan gelap.
- Gulir antarhalaman direkam lalu diperiksa per bingkai: 6 dari 510 bingkai memudar sebelum perbaikan, 0 dari 412 sesudahnya.
- Papan tulis: menulis, menghapus, laso, tabel, foto, laser, kertas tempel, panah penghubung yang ikut bergeser, layar belah, presentasi, dan ekspor. Komentar dari web jatuh di titik yang sama di aplikasi.
- Template papan, kotak tersambung, garis siku, dan pilihan jalurnya, di tablet terang dan HP gelap.
- Papan 0.17.0: menulis, menghapus, mengurungkan, memperbesar, dan membuka ulang isi sekitar 49 meter ke kiri dan 47 meter ke atas dari tengah papan, dekat batasnya. Goresannya tetap halus. Ekspor dicoba untuk isi sekitar 1,8 meter dari tengah papan. Komentar di koordinat negatif sampai ke server dan tampil di tempat yang sama di penampil web.
- Halaman baru ditulisi selagi server mati: sebelum diperbaiki aplikasinya jatuh, sesudahnya statusnya Offline. Goresan yang menunggu terkirim setelah server menyala lagi. Belum ada tes otomatis untuk urutan ini.
- Bingkai: dibuat dari pilihan dan kosong, diganti namanya, digeser bersama isinya, diubah ukurannya, ditampilkan satu per satu, dibuka di jendela ekspor, dihapus tanpa menghapus isinya, lalu diurungkan dan diulangi.
- Alamat web: diketik, ditempel, di kertas tempel, dibuka di browser, dan lima alamat di PDF hasil ekspor. Alamat di tabel tidak dicoba tersendiri.
- Ganti kertas (0.17.1): halaman PDF di buku papan tulis, papan yang diekspor lalu diimpor lagi sebagai PDF, dan halaman biasa. Diganti polos, kotak gelap, dan bergaris gelap; diurungkan, diulangi, dibuka ulang, dan dikembalikan dari Riwayat versi. Setelah diurungkan, isi kertasnya sama persis. Tulisan di atasnya tetap ada dan warnanya menyesuaikan. Tata letak tablet (Indonesia) dan HP (Inggris).
- Dokumen sebagai gambar di papan tulis (0.18.0): PDF contoh 7 dan 30 halaman, dari aplikasi lain, dari papan yang terbuka, dan dari halaman biasa. Yang 30 halaman menjadi dua papan. Gambarnya digeser, diurungkan, diulangi, ditulisi, diperbesar, dan masih ada setelah aplikasi dibuka ulang. Papannya tersinkron ke server lokal. Pilihan Sebagai halaman tetap seperti sebelumnya. Tata letak tablet (Indonesia) dan HP (Inggris). Yang belum dicoba dengan pilihan ini: PowerPoint dan Word, PDF berkata sandi, dan membatalkan di tengah jalan.
- Teks di gambar, Tanya catatanku, Terjemahkan (0.19.0): slide yang diimpor sebelum pembaruan, PDF pindaian, pertanyaan ke semua buku dan ke satu buku, pertanyaan berbahasa Inggris untuk catatan Indonesia, link sumber, lalu terjemahan tulisan tangan, teks PDF, area cetak, dan gambar slide. Memakai AI asli lewat server lokal dan catatan contoh. Foto asli, transkrip rekaman sebagai sumber jawaban, dan file PowerPoint asli belum dicoba.
- Menulis dari browser (web, setelah 0.19.0): Chrome tanpa layar dan aplikasi membuka halaman yang sama. Goresan, urungkan, penghapus, teks, halaman baru, dan papan gelap sampai di kedua sisi pada tempat yang sama; goresan aplikasi terlihat di server dalam 0,2 detik. Dicoba juga: internet putus, dua orang mengubah teks bersamaan, tekanan pena, dan ukuran HP. Kasus khusus: halaman bertulisan format lama, teks terkunci, layer tersembunyi, dan halaman tanpa berkas ditolak dengan pesan yang jelas. Microsoft Edge lolos semua, Firefox bisa menulis, menghapus, mengetik, dan menambah halaman. Fitur web yang sudah ada diperiksa lagi: daftar, masuk, rak, cari, komentar, rekaman, akun, dan undangan. Belum dicoba: Safari, pena asli di laptop, dan pad asli. Skrip webnya belum punya tes otomatis di repositori.
- Banyak foto sekaligus (0.20.2): 12 foto di papan pada zoom 6% dan 100%, 6 foto di halaman biasa, 2 dan 6 foto di ukuran HP. Urut 1–12 walau diketuk acak, satu urungan membatalkan semuanya. Emulatornya Android 14 yang tidak menjaga urutan ketukan, jadi urutan ketukan di Android 15 belum dicoba.
- Alat di papan yang dilihat dari jauh (0.20.1): masalah di 0.20.0 terulang dengan PDF berhalaman 5000 × 2812 pt (papan terbuka di 6%), lalu diperbarui ke 0.20.1 di papan yang sama. Bolpoin, pensil, stabilo, penghapus, teks, kertas tempel, bentuk, dan urungkan dicoba di 6–16%, bolpoin juga di 100%. Impor baru terbuka di 16%. Di browser dicoba di 80%, 30%, dan 8%. Belum dicoba di zoom jauh: tabel, bingkai, stiker, tanda tangan, dan gestur coret atau lingkari.
- Formulir, tanda tangan, tugas, ambil teks, kirim teks (0.20.0): formulir contoh berisi 12 kolom, diimpor dengan 0.19.0 lalu diperbarui dan diimpor lagi dengan 0.20.0; diisi, dipindah antarkolom, ditandatangani, dan diekspor ke PDF. Tugas dicentang dari daftar dan sampai di halaman serta server lokal. Teks diambil dari slide dan dari area halaman. File .txt dibagikan dari aplikasi Files. Kolom formulir tetap pas setelah halamannya diputar. Teks pendek, panjang, dan link undangan dikirim lewat perintah berbagi Android. Tata letak tablet (Indonesia, terang) dan HP (Inggris, gelap). Belum dicoba: formulir asli dari instansi, foto asli, tugas di dalam tabel, dan berbagi langsung dari Chrome atau WhatsApp.
- Papan di dalam folder: dibuat dari folder, dimasukkan dari yang sudah ada, dan dihitung di kartunya. Hapus permanen: datanya hilang dari server lokal.
- GIF dari galeri: bergerak di papan dan halaman biasa, dan berkasnya sampai utuh di server. GIF dari tombol papan ketik belum dicoba.
- Diagram AI dengan kunci asli: alur kerja, peta pikiran, dan garis waktu, dari permintaan dan dari isi halaman. Di halaman A4 yang sudah penuh, hasilnya masuk ke halaman baru. Batal dan server yang tidak terjangkau tidak menghilangkan tulisan di formulirnya.
- Buku menjadi papan: 3 halaman ±9 detik, 26 halaman PDF ±16 detik menjadi dua papan.
- Buku yang dibuka selagi unggahan pertamanya berjalan: goresan sebelum dan sesudahnya sama-sama terkirim.
- Ringkasan dan kartu AI dengan kunci asli dan catatan contoh, di tata letak tablet dan HP. Gemini dimatikan: Groq menjawab. Groq juga dimatikan: OpenRouter menjawab. Semuanya mati, jatah habis, dan tanpa internet: pesannya jelas dan tidak ada yang hilang. Halaman kosong tidak dikarang isinya.
- Ketepatan AI hanya dinilai sekilas dari beberapa halaman contoh. Gemini benar semua; Groq sekali salah menyebut hari. Karena itu hasilnya selalu bisa diperiksa dulu.
- Mode "Pena saja": jari diabaikan, pena menulis, alat Geser menggeser.
- Pengingat dari tulisan tangan dan teks ketikan: berbunyi tepat pada menitnya saat aplikasi di latar belakang, membuka dan menyorot tulisan asalnya, dan "Selesai" menghapus pinnya. Pengenal Google sekali membaca 07.30 sebagai 05.30, karena itu tulisan aslinya selalu ditampilkan.
- Tanda tanya: ditemukan, dibuka, diputar dari detiknya, dan ditandai jelas.
- Sejak terakhir kubuka: tulisan dua klien uji, termasuk halaman baru yang dibuat temannya, diputar ulang dengan nama yang benar.
- Halaman bercerita: link dengan suara dan tanpa suara (satu dan lima halaman), stabilo yang ditimpa tulisan, dibuka di Chrome ukuran laptop dan HP. Hasil akhirnya sama dengan halaman aslinya. Link yang dicabut langsung mati dan isinya hilang dari server; batal di tengah dan tanpa internet tidak meninggalkan sisa. Belum dicoba di Safari dan iPhone.
- Masuk dengan Google: tombolnya tampil di Chrome dengan Client ID asli dan di aplikasi (tablet, HP, terang, gelap). Alur sesudahnya dicoba dengan jawaban Google tiruan: akun baru, menghubungkan akun lama, kata sandi salah, membuat kata sandi, dan menghapus akun.
- Tabel: mengetik di sel, menambah dan menghapus baris dan kolom, melebarkan, dua tabel berurutan, di tablet dan HP, terang dan gelap.
- Putar halaman: empat putaran sama dengan semula. Di buku bersama, komentar ikut pindah ke tempat yang benar, dan halaman yang diputar teman langsung berganti di tablet. Temannya klien uji, bukan aplikasi kedua.
- Ekspor area dari halaman PDF: teksnya tetap bisa dicari dan terpotong tepat di tepi halaman.

## Belum pernah terjadi, jadi belum terbukti

- Masuk dengan akun Google sungguhan. Emulatornya tidak punya layanan Google.
- Tabel yang diubah bersamaan dari dua aplikasi.
- Perlindungan saat memori grafis habis sudah dibuat, tetapi kegagalan yang sebenarnya belum pernah muncul saat diuji.
- TalkBack belum dicoba dari awal sampai akhir.
