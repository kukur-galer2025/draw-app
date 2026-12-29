# Mesin pena

Status: **sudah diimplementasikan, belum diuji di POCO Pad M1.** Logikanya lolos tes otomatis dan dicoba dengan pena virtual 240 Hz di emulator Android 14. Rasa menulis, jeda layar, tekanan, dan telapak yang sebenarnya hanya bisa dinilai di tablet. Langkahnya ada di [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md).

## Perjalanan satu goresan

```
MotionEvent (termasuk titik riwayatnya)
  → PenRouter        tingkat jendela, sebelum Compose
  → TouchArbiter     menulis, menggeser, atau diabaikan
  → InkFilter        getaran sensor dihaluskan, di koordinat layar
  → koordinat halaman
  → StrokeBuilder    kurva Catmull-Rom sentripetal
  → front buffer     langsung tampil; prediksi hanya di layar
  → layer            vektor dan tile, dibuat saat pena diangkat
```

| Bagian | Berkas |
|---|---|
| Penyaluran sentuhan | `engine/PenRouter.kt` |
| Aturan telapak | `engine/TouchArbiter.kt` |
| Penghalus dan deteksi tekanan | `engine/InkFilter.kt` |
| Penilaian di halaman Uji pena | `engine/PenReport.kt` |
| Kurva, kuas, profil tekanan | `engine/Brush.kt` |
| Gambar di GPU | `engine/PaintRenderer.kt` |

## Penolakan telapak

1. **Pena selalu menang.** Saat pena mendarat, semua sentuhan yang sudah ada dianggap telapak sampai diangkat. Goresan atau geseran jari yang sedang berjalan berhenti.
2. **Telapak tidak menghalangi pena.** Goresan berikutnya tetap jalan walau telapak masih menempel.
3. **Sentuhan dekat pena dicurigai** selama pena melayang dan sebentar setelah diangkat. Sentuhan itu baru menggeser halaman setelah bergerak 30 dp (biasanya 8 dp), dan ketukannya tidak dihitung.
4. **Geseran kecil oleh telapak dikembalikan** bila pena mendarat tidak lama sesudahnya.
5. **Goresan yang dibatalkan sistem** disimpan bila telapak yang menyebabkannya, dan dibuang bila sistem memang mengambil alih.
6. Telapak yang menyentuh tombol tidak menekan apa pun selama pena dipakai.

| Kepekaan | Lama dicurigai setelah pena diangkat | Lebar sentuhan yang dianggap telapak |
|---|---|---|
| Ringan | 150 ms | tidak dipakai |
| Normal (awal) | 400 ms | 24 mm |
| Kuat | 900 ms | 17 mm |

Ukuran sentuhan hanya dipakai kalau perangkat pernah melaporkan sentuhan yang jelas lebih kecil. Ukuran saja tidak pernah membatalkan goresan pena.

## Mode masukan

| Mode | Pena | Satu jari | Dua jari |
|---|---|---|---|
| Otomatis (awal) | menulis | menulis sampai pena pertama terdeteksi, lalu menggeser | geser dan zoom |
| Pena menulis, jari menggeser | menulis | menggeser | geser dan zoom |
| Pena saja | menulis | diabaikan | diabaikan |
| Pena dan jari menulis | menulis | menulis | geser dan zoom |
| Jari saja | menulis | menulis | geser dan zoom; penolakan telapak mati |

## Tekanan

- Nilainya selalu dari `MotionEvent`. Tidak ada tekanan buatan.
- Kalau 240 titik pertama praktis bernilai sama, pena dianggap tidak punya sensor tekanan dan garisnya setebal pilihan.
- Profil: Ringan, Seimbang, Kuat, Mati, dan hasil kalibrasi sendiri (batas bawah, batas atas, kelengkungan).
- Gel, fineliner, dan spidol sengaja selalu sama tebal.

## Jeda

- `GLFrontBufferedRenderer` menggambar goresan aktif tanpa menunggu bingkai berikutnya.
- `requestUnbufferedDispatch` meminta titik pena segera, tidak dikumpulkan per bingkai.
- `MotionEventPredictor` memperpanjang garis di layar saja. Titik perkiraan tidak pernah disimpan.
- Goresan pena dikirim langsung ke kanvas tanpa melewati Compose.
- Kanvas disusun dari tile 256 px, dan hanya tile yang berubah yang digambar ulang dan disimpan.
- Di papan tulis, tinta yang sudah tergambar ikut digeser dan hanya pinggir yang baru terlihat yang digambar. Titik cap yang jaraknya kurang dari satu piksel layar dilewati untuk pena bertepi keras. Saat zoom berganti di papan padat, gambarnya dicicil beberapa bingkai.

Pengaturan → Pena & telapak → "Tampilkan jeda input" menunjukkan waktu dari sentuhan sampai GPU. Itu **bukan** jeda sampai layar. Cara mengukur yang terakhir ada di daftar uji.

## Tombol pena

Dua tombol bisa diatur: penghapus sementara, seleksi sementara, ambil warna, urungkan, ulangi, alat sebelumnya, buka warna, atau tidak ada. Kalau sistem memakai tombolnya sendiri, "Ajari tombol" mencoba mengenali sinyal yang masih sampai ke aplikasi. Tombol yang tidak diteruskan sistem tidak bisa dipakai.

## Kenapa tidak memakai AndroidX Ink

AndroidX Ink menggambar goresan di atas tampilan biasa. Mesin ini juga harus mengurus layer, blend mode, masker, kuas bertekstur, penghapus piksel, tile, dan penggabungan goresan dari teman. Menggantinya berarti dua mesin gambar yang hasilnya harus persis sama, ditambah migrasi semua buku yang ada. Bagian yang paling menentukan jeda, yaitu front buffer dan prediksi, sudah berasal dari pustaka AndroidX yang sama.
