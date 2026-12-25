@extends('layout')
@section('title', 'Kebijakan Privasi · Draw Paint')
@section('card_class', 'doc')
@section('public', '1')
@section('content')
  <h1>Kebijakan Privasi</h1>
  <p>Berlaku sejak 25 Desember 2026 untuk aplikasi Android Draw Paint dan server {{ parse_url(url('/'), PHP_URL_HOST) }}.</p>

  <h2>Ringkasnya</h2>
  <p>Catatan dan gambar Anda tersimpan di perangkat Anda. Data baru dikirim ke server kami kalau Anda masuk akun cloud untuk sinkron atau kolaborasi. Kami tidak menjual data, tidak memasang iklan, dan tidak memakai pelacak pihak ketiga.</p>

  <h2>Data yang tetap di perangkat</h2>
  <ul>
    <li>Karya, buku catatan, rekaman suara, dan transkrip yang tidak disinkron.</li>
    <li>Pengaturan aplikasi, jadwal kuliah, dan kunci buku. Kunci buku memakai sidik jari atau kunci layar Android; aplikasi tidak pernah melihat sidik jari Anda.</li>
    <li>Cadangan otomatis hanya disimpan ke lokasi yang Anda pilih sendiri (misalnya file di Google Drive). Kami tidak bisa mengaksesnya.</li>
  </ul>

  <p>Tanpa akun pun, aplikasi memeriksa paling sering sekali sehari apakah ada versi baru. Pemeriksaan ini tidak mengirim catatan atau identitas Anda.</p>

  <h2>Data yang dikirim ke server kami (kalau Anda memakai akun cloud)</h2>
  <ul>
    <li><strong>Akun:</strong> nama, alamat email, kata sandi (disimpan sebagai hash, tidak bisa dibaca), dan warna avatar.</li>
    <li><strong>Isi buku yang disinkron:</strong> halaman, gambar pratinjau halaman, teks PDF dan tulisan tangan yang sudah dikenali (untuk pencarian), daftar isi, tautan antarhalaman, rekaman suara, transkrip, dan komentar.</li>
    <li><strong>Data pribadi Anda di buku:</strong> favorit, folder, tag, tab yang terbuka, selotip, kartu hafalan, tanda penting di rekaman, tanggal ujian, template kertas buatan sendiri, serta jumlah kartu yang diulang dan menit belajar per hari. Hanya Anda yang melihatnya.</li>
    <li><strong>Kolaborasi:</strong> daftar anggota buku, link undangan, dan halaman yang sedang dibuka anggota (hanya selama terhubung, tidak disimpan). Komentar yang menyebut atau membalas Anda dicatat sebagai notifikasi selama 90 hari.</li>
    <li><strong>PowerPoint dan Word yang Anda impor:</strong> dikirim ke server kami untuk diubah ke PDF, lalu langsung dihapus begitu PDF-nya diterima aplikasi, atau paling lama {{ $convertHours }} jam kemudian. Isinya tidak dibaca atau dibagikan ke siapa pun.</li>
    <li><strong>Data teknis:</strong> alamat IP dan waktu akses di log server untuk keamanan dan pembatasan penyalahgunaan.</li>
  </ul>
  <p>Data dikirim lewat koneksi terenkripsi (HTTPS/WSS). Anggota buku bersama bisa melihat isi buku itu sesuai perannya (pemilik, editor, atau pembaca).</p>

  <h2>Layanan Google di perangkat</h2>
  <ul>
    <li><strong>Pengenal tulisan tangan (ML Kit):</strong> model diunduh sekali lalu berjalan di perangkat. Tulisan Anda tidak dikirim.</li>
    <li><strong>Pemindai dokumen (Google Play services):</strong> berjalan di perangkat. Hasil pindaian langsung masuk ke aplikasi.</li>
    <li><strong>Transkrip rekaman:</strong> memakai pengenal suara Android. Kalau model bahasa tersedia di perangkat, audio tidak keluar dari perangkat. Kalau tidak, aplikasi meminta izin Anda dulu sebelum audio dikirim ke pengenal suara online Google.</li>
  </ul>
  <p>Google dapat mengumpulkan data penggunaan dan diagnostik dari layanan tersebut sesuai <a href="https://policies.google.com/privacy" rel="noopener">Kebijakan Privasi Google</a>.</p>

  <h2>Izin aplikasi</h2>
  <ul>
    <li><strong>Mikrofon:</strong> hanya saat Anda menekan rekam.</li>
    <li><strong>Notifikasi dan alarm:</strong> untuk pengingat jadwal kuliah, komentar baru, timer fokus, dan rekaman yang sedang berjalan.</li>
    <li><strong>Internet:</strong> untuk sinkron, kolaborasi, dan unduhan model pengenal.</li>
  </ul>

  <h2>Laporan crash</h2>
  <p>Kalau aplikasi berhenti mendadak, aplikasi bertanya apakah Anda mau mengirim laporan. Laporan hanya berisi info perangkat dan log error, tanpa gambar atau catatan, dan hanya dikirim kalau Anda memilih mengirimnya.</p>

  <h2>Berapa lama data disimpan</h2>
  <ul>
    <li>Data akun dan buku disimpan selama akun aktif.</li>
    <li>Buku yang Anda hapus masuk tempat sampah dan dihapus permanen setelah {{ $trashDays }} hari.</li>
    <li>Aplikasi juga menyimpan buku, karya, dan halaman yang Anda hapus di Sampah perangkat selama 30 hari. Anda bisa mengosongkannya kapan saja.</li>
    <li>Riwayat perubahan halaman yang sudah tercakup simpanan halaman dipangkas otomatis.</li>
  </ul>

  <h2 id="hapus-akun">Menghapus akun dan data</h2>
  <p>Di aplikasi: buka <strong>Lainnya → Akun</strong>, lalu pilih <strong>Hapus akun…</strong> dan masukkan kata sandi. Akun, buku milik Anda di cloud (juga di perangkat anggota), rekaman, transkrip, dan komentar Anda langsung dihapus dari server. Buku di perangkat Anda tetap ada sebagai buku lokal.</p>
  @if ($contact)
    <p>Tidak bisa membuka aplikasi? Minta penghapusan lewat <a href="{{ str_contains($contact, '@') ? 'mailto:'.$contact : $contact }}">{{ $contact }}</a> dari alamat email akun Anda.</p>
  @endif

  <h2>Anak-anak</h2>
  <p>Akun cloud ditujukan untuk pengguna berusia 13 tahun ke atas.</p>

  <h2>Perubahan kebijakan</h2>
  <p>Kalau kebijakan ini berubah, tanggal di atas ikut diperbarui. Perubahan penting akan diberitahukan di aplikasi.</p>
  @if ($contact)
    <h2>Kontak</h2>
    <p><a href="{{ str_contains($contact, '@') ? 'mailto:'.$contact : $contact }}">{{ $contact }}</a></p>
  @endif
@endsection
