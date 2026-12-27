# Audit tampilan

![Rak, buku baru, menu Baru, dan ruang tulis sebelum dan sesudah](sebelum-sesudah.webp)

Cara memeriksa: setiap layar dijalankan di emulator Android 14 lalu dilihat tangkapan layarnya. Ukuran: tablet 2560×1600 mendatar, tablet tegak, HP 1080×2340 tegak dan mendatar, HP kecil dengan huruf 130%. Tema terang dan gelap, bahasa Indonesia dan Inggris, bilah alat di atas, bawah, kiri, dan kanan.

## Masalah di 0.10 dan penggantinya

| Masalah | Sekarang |
|---|---|
| Rak terasa seperti galeri gambar | Beranda dengan "Lanjutkan menulis", bagian samping, folder, dan pencarian |
| Bilah alat penuh dan semua alat setara | Alat utama di bilah, sisanya di "Lainnya" menurut kegunaannya, pilihan alat di bilah sendiri |
| Alat dan pilihan aktif sulit dikenali | Satu gaya terpilih di seluruh aplikasi: garis tepi, latar lembut, dan tanda centang |
| Warna hijau, emas, dan tekstur kulit | Latar netral dan satu warna aksen. Warna hanya milik sampul dan tinta |
| Jendela menutupi halaman | Panel samping di tablet, lembar bawah di HP, halaman tetap terlihat |
| Pesan kesalahan teknis | Kalimat biasa yang menyebut sebab dan langkah berikutnya |
| Istilah campur aduk | Satu istilah untuk satu hal: pena, kuas, kanvas, Pengaturan, kata sandi |

## Sistem desain

| Bagian | Aturan | Berkas |
|---|---|---|
| Warna | Terang: latar `#F6F7F9`, aksen `#5856D6`. Gelap: latar `#101114`, aksen `#A6A4FF` | `ui/Tokens.kt` |
| Huruf | Manrope, ukuran `sp`, ikut skala huruf sistem | `ui/Type.kt` |
| Komponen | Tombol, pilihan, kartu, baris pengaturan, menu, lembar | `ui/Kit.kt`, `ui/Dialogs.kt` |
| Gerak | 100–260 ms, mati bila sistem mengurangi animasi | `ui/Kit.kt` |
| Ikon | Garis 1,8, satu gaya, selalu punya label | `ui/ToolIcons.kt` |

Tema hanya mengubah aplikasi. Warna kertas dan tulisan tidak pernah ikut berubah.

## Status layar

Semua sudah didesain ulang dan dilihat di emulator: panduan awal, Beranda, Catatan, Terbaru, Favorit, Dokumen, Sketsa, Template, Sampah, Buku baru, Ganti kertas, editor catatan, editor sketsa, mode membaca, fokus, dan presentasi, layar belah, zoom tulis, ekspor, berbagi, komentar, pencarian, rekaman, kartu hafalan, jadwal, delapan halaman Pengaturan, Uji pena, widget, halaman depan situs, unduhan, penampil web, undangan, dan ganti kata sandi.

## Yang masih bisa lebih baik

- Tepi goresan yang keluar halaman masih terlihat sampai pena diangkat.
- Mengubah ukuran kanvas menghapus riwayat Urungkan. Lembarnya memberi tahu sebelum dijalankan.
- Template buatan sendiri disimpan sebagai gambar, jadi tulisannya kurang tajam saat diperbesar.
- TalkBack belum dicoba dari awal sampai akhir. Label dan ukuran sentuh 48 dp sudah dipasang.
