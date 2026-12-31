@extends('layout')
@section('title', 'Kebijakan Privasi · Prima-Notes')
@section('card_class', 'doc')
@section('public', '1')
@section('content')
  <h1>Kebijakan Privasi</h1>
  <p>Berlaku sejak 27 Desember 2026 untuk aplikasi Android Prima-Notes dan server {{ parse_url(url('/'), PHP_URL_HOST) }}.</p>

  <h2>Ringkasnya</h2>
  <p>Catatan dan gambarmu tersimpan di perangkatmu. Data baru dikirim ke server kami kalau kamu masuk ke akun cloud untuk sinkron atau menulis bersama. Kami tidak menjual data, tidak memasang iklan, dan tidak memakai pelacak pihak ketiga.</p>

  <h2>Data yang tetap di perangkat</h2>
  <ul>
    <li>Sketsa, buku catatan, rekaman suara, dan transkrip yang tidak disinkron.</li>
    <li>Pengaturan aplikasi, jadwal mingguan, dan kunci buku. Kunci buku memakai sidik jari atau kunci layar Android. Aplikasi tidak pernah melihat sidik jarimu.</li>
    <li>Cadangan otomatis hanya disimpan ke lokasi yang kamu pilih sendiri, misalnya file di Google Drive. Kami tidak bisa mengaksesnya.</li>
    <li>Tanda tangan yang kamu simpan. Yang sudah kamu tempel menjadi bagian halamannya dan ikut kalau halaman itu disinkron atau dibagikan.</li>
    <li>Data pena di halaman uji pena, seperti tekanan dan kemiringan. Data ini tidak dikirim ke mana pun.</li>
  </ul>

  <p>Tanpa akun pun, aplikasi memeriksa paling sering sekali sehari apakah ada versi baru. Pemeriksaan ini tidak mengirim catatan atau identitasmu.</p>

  <h2>Data yang dikirim ke server kami kalau kamu memakai akun cloud</h2>
  <ul>
    <li><strong>Akun:</strong> nama, alamat email, kata sandi (disimpan sebagai hash, tidak bisa dibaca), dan warna avatar.</li>
    <li><strong>Masuk dengan Google (opsional):</strong> kalau kamu memilihnya, Google memberi kami nama, alamat email, alamat foto profil, dan nomor akun Google-mu. Itu saja yang kami simpan. Kami tidak pernah menerima kata sandi Google-mu dan tidak bisa membuka Gmail, Drive, atau data Google-mu yang lain.</li>
    <li><strong>Isi buku yang disinkron:</strong> halaman, gambar pratinjau halaman, teks PDF dan tulisan tangan yang sudah dikenali (untuk pencarian), daftar isi, tautan antarhalaman, rekaman suara, transkrip, dan komentar.</li>
    <li><strong>Data pribadimu di buku:</strong> favorit, folder, tag, sampul, tab yang terbuka, selotip, kartu hafalan, tanda penting di rekaman, tanggal penting, pengingat, tanda tanya yang sudah kamu tandai jelas, template kertas buatan sendiri, serta jumlah kartu yang diulang dan menit belajar per hari. Hanya kamu yang melihatnya.</li>
    <li><strong>Menulis bersama:</strong> daftar anggota buku, link undangan, dan halaman yang sedang dibuka anggota (hanya selama terhubung, tidak disimpan). Komentar yang menyebut atau membalasmu dicatat sebagai notifikasi selama 90 hari.</li>
    <li><strong>PowerPoint dan Word yang kamu impor:</strong> dikirim ke server kami untuk diubah ke PDF, lalu langsung dihapus begitu PDF-nya diterima aplikasi, atau paling lama {{ $convertHours }} jam kemudian. Isinya tidak dibaca atau dibagikan ke siapa pun.</li>
    <li><strong>Data teknis:</strong> alamat IP dan waktu akses di log server untuk keamanan dan pembatasan penyalahgunaan.</li>
  </ul>
  <p>Data dikirim lewat koneksi terenkripsi (HTTPS/WSS). Anggota buku bersama bisa melihat isi buku itu sesuai perannya (pemilik, editor, atau pembaca).</p>

  <h2>Menulis lewat browser</h2>
  <p>Tulisan yang belum sampai ke server disimpan dulu di browser yang kamu pakai, lalu dihapus dari sana setelah terkirim. Di komputer bersama, tunggu sampai muncul "Tersimpan" sebelum menutup halamannya. Browser juga mengingat status masukmu dan pilihan alat tulis terakhirmu.</p>

  <h2>Layanan Google yang dipakai aplikasi</h2>
  <ul>
    <li><strong>Pengenal tulisan tangan (ML Kit):</strong> model diunduh sekali lalu berjalan di perangkat. Tulisanmu tidak dikirim.</li>
    <li><strong>Pembaca teks di gambar (ML Kit):</strong> membaca kata di gambar dan halaman pindaian supaya bisa dicari. Berjalan di perangkat. Gambarmu tidak dikirim.</li>
    <li><strong>Pemindai dokumen (Google Play services):</strong> berjalan di perangkat. Hasil pindaian langsung masuk ke aplikasi.</li>
    <li><strong>Transkrip rekaman:</strong> memakai pengenal suara Android. Kalau model bahasa tersedia di perangkat, audio tidak keluar dari perangkat. Kalau tidak, aplikasi meminta izinmu dulu sebelum audio dikirim ke pengenal suara online Google.</li>
    <li><strong>Pilihan huruf (Google Fonts):</strong> huruf yang kamu pilih diunduh sekali dari server Google. Google menerima nama huruf dan alamat IP-mu, bukan tulisanmu.</li>
    <li><strong>Masuk dengan Google:</strong> pemilih akunnya milik Google. Di aplikasi, pemilih itu baru dibuka kalau kamu menekan tombolnya. Di web, tombolnya dimuat dari Google saat halaman masuk dibuka, jadi Google menerima alamat IP-mu dan dapat menyimpan cookie untuk keperluan masuk.</li>
  </ul>
  <p>Google dapat mengumpulkan data penggunaan dan diagnostik dari layanan tersebut sesuai <a href="https://policies.google.com/privacy" rel="noopener">Kebijakan Privasi Google</a>.</p>

  <h2 id="ai">Fitur AI (opsional)</h2>
  <p>Ringkasan halaman, kartu hafalan otomatis, diagram, jawaban atas pertanyaanmu tentang catatan, dan terjemahan dibuat oleh layanan AI dari luar: Google Gemini, dengan Groq dan OpenRouter sebagai cadangan kalau Gemini sedang penuh. Aplikasi menampilkan layanan mana saja yang aktif. Fitur ini hanya berjalan kalau kamu menekan tombolnya, dan aplikasi meminta persetujuanmu dulu sebelum pemakaian pertama.</p>
  <ul>
    <li><strong>Yang dikirim:</strong> gambar halaman yang kamu pilih, beserta teks PDF dan teks ketikan di halaman itu. Untuk diagram, juga permintaan yang kamu ketik. Untuk pertanyaan, juga pertanyaanmu dan transkrip rekaman yang cocok; aplikasi menampilkan daftar halaman yang akan dikirim dan kamu bisa membuangnya dulu. Untuk terjemahan, hanya bagian yang kamu pilih. Nama, email, dan judul bukumu tidak ikut dikirim.</li>
    <li><strong>Di server kami:</strong> halaman hanya diteruskan ke layanan AI, tidak disimpan dan tidak dicatat di log. Kami hanya menghitung berapa kali kamu memakainya hari itu.</li>
    <li><strong>Di layanan AI:</strong> kami memakai versi gratisnya. Google dapat memakai halaman dan jawabannya untuk mengembangkan produknya, dan peninjau manusia dapat membacanya. OpenRouter meneruskan halaman ke pembuat model gratis yang juga dapat memakainya untuk melatih AI. Jangan pakai fitur ini untuk catatan rahasia atau data pribadi. Lihat <a href="https://aistudio.google.com/docs/terms" rel="noopener">ketentuan Gemini API</a>, <a href="https://groq.com/privacy-policy" rel="noopener">privasi Groq</a>, dan <a href="https://openrouter.ai/privacy" rel="noopener">privasi OpenRouter</a>.</li>
    <li><strong>Usia:</strong> fitur AI hanya untuk pengguna berusia 18 tahun ke atas.</li>
  </ul>
  <p>Persetujuanmu bisa ditarik kapan saja di <strong>Pengaturan → Akun &amp; privasi</strong>.</p>

  <h2 id="cerita">Halaman bercerita (opsional)</h2>
  <p>Kamu bisa membuat link yang memutar ulang tulisanmu, dengan atau tanpa rekaman suara. Link hanya dibuat kalau kamu menekan <strong>Buat link</strong>.</p>
  <ul>
    <li><strong>Yang disimpan di server kami:</strong> gambar halaman yang kamu pilih, urutan goresannya, potongan rekaman kalau kamu menyertakannya, judul, dan namamu.</li>
    <li><strong>Siapa yang bisa membuka:</strong> siapa pun yang memegang link itu, tanpa akun. Link berisi kode acak dan mesin pencari diminta tidak mencatatnya. Kalau rekamannya memuat suara orang lain, minta izin mereka dulu.</li>
    <li><strong>Berapa lama:</strong> sampai masa berlaku yang kamu pilih, paling lama {{ $storyDays }} hari. Sesudah itu link langsung berhenti bekerja, dan isinya dihapus dari server paling lambat sehari kemudian.</li>
    <li><strong>Mencabutnya:</strong> kapan saja di aplikasi lewat <strong>Bagikan → Halaman bercerita</strong>. Isinya langsung dihapus. Menghapus halaman di buku tidak mencabut linknya.</li>
  </ul>

  <h2>Izin aplikasi</h2>
  <ul>
    <li><strong>Mikrofon:</strong> hanya saat kamu menekan rekam.</li>
    <li><strong>Notifikasi dan alarm:</strong> untuk pengingat jadwal, pengingat dari tulisanmu, komentar baru, timer fokus, dan rekaman yang sedang berjalan.</li>
    <li><strong>Internet:</strong> untuk sinkron, menulis bersama, fitur AI, pemeriksaan versi baru, serta unduhan huruf dan model pengenal.</li>
  </ul>

  <h2>Laporan crash</h2>
  <p>Kalau aplikasi berhenti mendadak, aplikasi bertanya apakah kamu mau mengirim laporan. Laporan hanya berisi info perangkat dan log error, tanpa gambar atau catatan, dan hanya dikirim kalau kamu memilih mengirimnya.</p>

  <h2>Berapa lama data disimpan</h2>
  <ul>
    <li>Data akun dan buku disimpan selama akun aktif.</li>
    <li>Buku yang kamu hapus masuk tempat sampah dan dihapus permanen setelah {{ $trashDays }} hari.</li>
    <li>Aplikasi juga menyimpan buku, sketsa, dan halaman yang kamu hapus di Sampah perangkat selama 30 hari. Kamu bisa mengosongkannya kapan saja.</li>
    <li>Riwayat perubahan halaman yang sudah tercakup simpanan halaman dipangkas otomatis.</li>
  </ul>

  <h2 id="hapus-akun">Menghapus akun dan data</h2>
  <p>Di aplikasi: buka <strong>Pengaturan → Akun &amp; privasi</strong>, ketuk nama akunmu, lalu pilih <strong>Hapus akun…</strong> dan masukkan kata sandi. Kalau akunmu dibuat lewat Google dan belum punya kata sandi, pilih akun Google-mu sekali lagi. Akun, bukumu di cloud (juga di perangkat anggota), rekaman, transkrip, komentar, dan link ceritamu langsung dihapus dari server. Buku di perangkatmu tetap ada sebagai buku lokal.</p>
  @if ($contact)
    <p>Tidak bisa membuka aplikasi? Minta penghapusan lewat <a href="{{ str_contains($contact, '@') ? 'mailto:'.$contact : $contact }}">{{ $contact }}</a> dari alamat email akunmu.</p>
  @endif

  <h2>Anak-anak</h2>
  <p>Akun cloud ditujukan untuk pengguna berusia 13 tahun ke atas, dan fitur AI untuk 18 tahun ke atas.</p>

  <h2>Perubahan kebijakan</h2>
  <p>Kalau kebijakan ini berubah, tanggal di atas ikut diperbarui. Perubahan penting akan diberitahukan di aplikasi.</p>
  @if ($contact)
    <h2>Kontak</h2>
    <p><a href="{{ str_contains($contact, '@') ? 'mailto:'.$contact : $contact }}">{{ $contact }}</a></p>
  @endif
@endsection
