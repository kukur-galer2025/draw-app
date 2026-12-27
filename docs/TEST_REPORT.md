# Laporan pengujian

Versi 0.11.0, 27 Desember 2026. PC Windows 11 dan emulator Android 14 (x86_64).

**Belum diuji di perangkat asli.** Tekanan pena, telapak, jeda layar, pemindai, transkrip, proyektor, dan kolaborasi antardua perangkat belum terbukti di sana. Lihat [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md).

## Ringkasan

| Pemeriksaan | Hasil |
|---|---|
| Tes aplikasi (`testDebugUnitTest`) | 596 tes: 595 lolos, 0 gagal, 1 dilewati |
| Tes integrasi dengan server lokal | 17, termasuk dalam angka di atas |
| Tes server (PHPUnit) | 144 lolos, 0 gagal |
| Gaya kode PHP (Pint) | Bersih |
| Android Lint | 0 error, 179 peringatan, 1 petunjuk. 150 peringatan adalah saran gaya `UseKtx`. Putaran pertama menemukan 7 error: 4 konstanta gaya huruf dan pemenggalan baris (diperbaiki), 3 `RestrictedApi` di `MainActivity.dispatchKeyEvent` (salah deteksi yang sudah dikenal, ditandai di kode) |
| Build rilis (R8) | Berhasil, 21,4 MB (0.10.0: 17,9 MB). Tanda tangan dan izinnya sama dengan 0.10.0. Varian emulator dicoba dari pemasangan baru: impor PDF, stabilo, cari, ekspor PDF, Word, dan PSD, teks, rekaman, sketsa, mode gelap, dan tampilan HP. Tidak ada crash |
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
| PDF dan ekspor | `PdfTextTest`, `PdfOutlineTest`, `DocTextTest`, `ExportTest` |
| Tab dan layar belah | `TabSyncTest`, `SplitAndProjectorTest` |
| Kolaborasi dan penggabungan | `PageMergeTest`, `VectorMergeTest`, `LivePageTest`, `ServerIntegrationTest` |
| Kartu hafalan dan AI | `FlashcardsTest`, `StudySyncTest`, `NoteAiTest`, di server `AiTest` |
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

Di emulator: impor PDF 160 halaman ±42 detik, ekspornya ±6 detik.

## Dicoba langsung di emulator

- Pena virtual 240 Hz dengan tekanan dan kemiringan, bersama sentuhan telapak dan jari.
- Semua layar yang disebut di [UI_UX_AUDIT.md](UI_UX_AUDIT.md).
- Aplikasi dimatikan paksa tepat setelah menulis: tulisannya tetap ada dan tetap terkirim.
- PDF dengan halaman terputar dan terpotong: letak setiap baris teks dan tautan hasil ekspor sama dengan aslinya.
- PSD dan ORA berlayer: diekspor, dibaca program lain, lalu diimpor kembali.
- Perubahan langsung dua arah antara emulator dan klien uji, termasuk saat salah satunya offline.
- Sorotan putar ulang rekaman di kertas terang dan gelap.
- Ringkasan dan kartu AI dengan kunci asli dan catatan contoh, di tata letak tablet dan HP. Gemini dimatikan: Groq menjawab. Groq juga dimatikan: OpenRouter menjawab. Semuanya mati, jatah habis, dan tanpa internet: pesannya jelas dan tidak ada yang hilang. Halaman kosong tidak dikarang isinya.
- Ketepatan AI hanya dinilai sekilas dari beberapa halaman contoh. Gemini benar semua; Groq sekali salah menyebut hari. Karena itu hasilnya selalu bisa diperiksa dulu.
- Mode "Pena saja": jari diabaikan, pena menulis, alat Geser menggeser.

## Belum pernah terjadi, jadi belum terbukti

- Perlindungan saat memori grafis habis sudah dibuat, tetapi kegagalan yang sebenarnya belum pernah muncul saat diuji.
- TalkBack belum dicoba dari awal sampai akhir.
