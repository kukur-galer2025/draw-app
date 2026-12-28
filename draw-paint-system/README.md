# Prima-Notes untuk Android

Versi 0.14.0. Untuk HP dan tablet Android 10 ke atas dengan prosesor ARM. Pena tidak wajib.

Sudah dijalankan di emulator Android 14 dalam berbagai ukuran layar, **belum di perangkat asli**. Tekanan pena, telapak, jeda layar, dan fitur yang memakai layanan Google perlu diuji di sana: [daftar uji](../docs/DEVICE_TEST_CHECKLIST.md). Yang baru di versi ini: [catatan perubahan](../docs/CHANGELOG.md).

## Memasang di HP atau tablet

1. Di POCO Pad: **Setelan → Tentang tablet → ketuk "Versi OS" 7 kali**, lalu **Setelan tambahan → Opsi pengembang** → nyalakan **USB debugging** dan **Instal lewat USB**. Di merek lain namanya sedikit berbeda.
2. Sambungkan kabel USB dan izinkan debugging di layar.
3. Jalankan:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew installDebug
```

APK biasa hanya berisi pustaka ARM. Untuk emulator PC (x86_64) tambahkan `-Pemulator`; jangan pakai opsi itu untuk APK yang dibagikan.

Toolchain: AGP 9.5.0, Gradle 9.6.0, Kotlin 2.5.0, compileSdk dan targetSdk 37, minSdk 29, JDK 25 dari Android Studio.

## Tes

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Tes integrasi melawan server asli ikut berjalan kalau server lokal (port 8010), Reverb (port 8080), dan antreannya menyala:

```bash
DRAWPAINT_SERVER=http://127.0.0.1:8010 ./gradlew testDebugUnitTest
```

Hasil terakhir ada di [laporan pengujian](../docs/TEST_REPORT.md).

## Merilis

1. Naikkan `versionCode` dan `versionName` di `app/build.gradle.kts`.
2. `./gradlew assembleRelease`. APK-nya di `app/build/outputs/apk/release/`.
3. **Pasang dan buka APK rilis itu sebelum dibagikan.** R8 bisa membuang kelas yang dipanggil lewat refleksi tanpa ada kesalahan saat build. Aturannya ada di `app/proguard-rules.pro`.
4. Taruh `draw-paint.apk` dan `release.json` (`version_code`, `version_name`, `size`, `sha256`, `notes`) di branch `release` repo GitHub.
5. Jalankan `pasang.sh` di VPS. APK muncul di halaman `/unduh`, dan aplikasi lama memberi tahu ada versi baru.

Kunci tanda tangan ada di `keystore/drawpaint-upload.jks`, sandinya di `keystore.properties`. Keduanya tidak masuk Git. **Simpan cadangannya di tempat lain:** tanpa kunci itu pembaruan tidak bisa dipasang di atas versi lama.

Nama paket `com.drawpaint.app`, alamat `drawpaint://invite/…`, dan awalan berkas cadangan tetap memakai nama lama supaya data dan undangan yang sudah ada tidak rusak.

## Susunan kode

Semua di `app/src/main/java/com/drawpaint/app/`. Satu activity, Jetpack Compose, dan mesin gambar OpenGL ES 2 sendiri. Data berupa berkas JSON dan biner, tanpa basis data.

| Folder | Isi |
|---|---|
| `engine/` | Sentuhan (`PenRouter`, `TouchArbiter`, `InkFilter`), kanvas (`PaintEngine`), gambar di GPU (`PaintRenderer`, `Shaders`), halaman bergulir (`PageStrip`, `StripView`), objek dan bentuk (`PageObject`, `ShapeSpec`), layer dan urungkan (`Document`, `LayerOrder`) |
| `data/` | Halaman di disk (`ArtworkStore`, `VectorFile`), buku (`Notebook`), kertas (`Paper`), PDF (`PdfImport`, `PdfText`, `PdfExport`), ekspor, cadangan, rekaman, transkrip, kartu, jadwal |
| `data/cloud/` | Panggilan server (`CloudApi`), sinkron buku yang terbuka (`SyncSession`), penggabungan halaman (`PageMerge`, `InkFold`), goresan yang belum terkirim (`ChangeLedger`, `WaitingInk`) |
| `ui/` | Editor (`EditorScreen`, `Workspace`, `EditorChrome`), rak (`LibraryScreen`), buku baru (`NewBook`), pengaturan (`SettingsUi`), sistem desain (`Tokens`, `Type`, `Kit`, `Dialogs`, `ToolIcons`) |
| `.` | Activity, layanan rekam, pengingat, widget, terjemahan (`I18n`, `I18nEn`) |

Warna di `ui/Tokens.kt` dan `draw-paint-server/resources/views/partials/theme.blade.php` harus sama, begitu juga gambar sampul di `ui/BookCover.kt` dan `public/viewer.js`.

Setiap teks antarmuka ditulis dalam bahasa Indonesia lewat `tr("…")` dan wajib punya pasangan di `I18nEn.kt`. `I18nTest` gagal kalau ada yang terlewat.

## Penyimpanan

```
files/artworks/<id>/      satu halaman atau sketsa: meta.json, layers/, thumb.png, versions/
files/artworks/nb_<id>/   satu buku: notebook.json, cloud.json, audio/, tapes.json, cards.json
files/trash/              yang dihapus, disimpan 30 hari
```

Setiap berkas ditulis ke nama sementara lalu diganti namanya, jadi berkas lama tetap utuh kalau aplikasi mati di tengah jalan.

## Cara kerja kolaborasi

- Buku yang dibagikan diunggah ke server. Perannya pemilik, bisa mengedit, atau bisa melihat.
- Goresan dikirim langsung sebagai operasi kecil. Perubahan lain (foto, isi warna, kertas) dikirim sebagai isi halaman lengkap dan digabung per goresan dan per tile.
- Yang dibuat saat offline dicatat di perangkat sampai server menerimanya.
- Penampil web di `https://draw.amania.id/app` menampilkan halaman, rekaman, transkrip, dan komentar. Halamannya belum bisa ditulisi dari browser.
- Sketsa tidak disinkronkan.

## Batasan

- Piksel yang diubah dua orang di titik yang sama persis: yang dipakai milik perangkat yang menggabungkan.
- Teks PDF yang miring hanya bisa dipilih per baris.
- Ekspor PSD melewati layer penyesuaian dan menyatukan masker ke layernya. Impor PSD hanya 8-bit RGB.
- Font Google butuh Play Services dan internet saat pertama kali dipakai.
- Pindai dokumen dan transkrip butuh layanan Google di perangkat.
- Transkrip bergantung pada kejernihan rekaman, dan waktu kalimatnya bisa meleset beberapa detik.
- Rumus sederhana dikenali cukup baik; matriks dan integral bertingkat sering salah.
- Kunci buku menutup buku di aplikasi ini. Berkasnya sendiri tidak dienkripsi.
- Impor PowerPoint dan Word butuh layanan konversi di server (lihat README server).
- PDF hasil ekspor tidak menyertakan selotip, jadi jawaban yang ditutup ikut terlihat.
- Beberapa merek, termasuk Xiaomi dan POCO, menunda pengingat aplikasi yang dibatasi baterainya. Atur Penghemat baterai ke "Tanpa batasan".

Rancangan awal produk: https://claude.ai/artifact/CTNxk8zBzr7dRJkEtqWWnf
