@extends('layout')
@section('public', '1')
@section('title', 'Prima-Notes: buku catatan digital untuk tablet dan HP Android')
@section('description', 'Tulis tangan, tandai PDF, rekam suara, dan menggambar di satu buku. Untuk tablet dan HP Android 10 ke atas, bisa dibuka lagi di browser.')

@push('head')
<style>
  :root { --frame:#191a1e; }
  :root[data-theme="dark"] { --frame:#363840; }
  @media (prefers-color-scheme: dark) { :root:not([data-theme="light"]) { --frame:#363840; } }
  .hero { padding-block:clamp(36px, 6vw, 72px) 0; }
  .hero-text { max-width:760px; }
  .hero h1 { margin:0 0 18px; font-size:clamp(34px, 5.2vw, 60px); line-height:1.08; letter-spacing:-.035em; }
  .hero p { margin:0 0 28px; font-size:clamp(17px, 1.6vw, 19px); color:var(--muted); max-width:54ch; }
  .cta { display:flex; flex-wrap:wrap; gap:10px; }
  .cta .btn { min-height:52px; padding-inline:24px; border-radius:15px; }
  .stage { position:relative; margin-top:clamp(36px, 5vw, 60px); padding-bottom:clamp(24px, 5vw, 64px); }
  .device { display:block; width:100%; height:auto; background:var(--card); border:clamp(5px, .8vw, 10px) solid var(--frame); border-radius:clamp(14px, 2vw, 28px); box-shadow:var(--shadow-2); }
  .stage .phone { position:absolute; right:clamp(-64px, calc((1080px - 100vw) / 2 + 16px), 8px); bottom:-6px; width:18%; border-radius:clamp(12px, 2.2vw, 30px); }

  .band { padding-block:clamp(52px, 7vw, 92px); }
  .band + .band { border-top:1px solid var(--line); }
  .row { display:grid; grid-template-columns:minmax(0, 1fr) minmax(0, 1.3fr); gap:clamp(32px, 6vw, 88px); align-items:center; }
  .row.flip { grid-template-columns:minmax(0, 1.3fr) minmax(0, 1fr); }
  .row.flip > :first-child { order:2; }
  .row h2, .more h2 { margin:0 0 14px; font-size:clamp(25px, 2.9vw, 35px); line-height:1.18; letter-spacing:-.028em; }
  .row p { margin:0 0 18px; color:var(--muted); font-size:17px; max-width:50ch; }
  .points { margin:0; padding:0; list-style:none; border-top:1px solid var(--line); }
  .points li { padding:13px 0; border-bottom:1px solid var(--line); }
  .phones { display:flex; justify-content:center; padding:clamp(20px, 3vw, 40px) clamp(14px, 3vw, 40px) 0; background:var(--accent-soft); border-radius:24px; overflow:hidden; max-height:540px; }
  .phones img { width:min(52%, 272px); align-self:flex-start; border-radius:30px; border-width:7px; }
  .browser { border:1px solid var(--line); border-radius:16px; overflow:hidden; background:var(--card); box-shadow:var(--shadow-2); }
  .browser img { display:block; width:100%; height:auto; }

  .more dl { margin:30px 0 0; display:grid; grid-template-columns:repeat(3, minmax(0, 1fr)); gap:30px clamp(24px, 4vw, 56px); }
  .more dt { font-weight:700; font-size:17px; margin-bottom:4px; }
  .more dd { margin:0; color:var(--muted); }

  .last { margin-bottom:clamp(52px, 7vw, 88px); padding:clamp(30px, 5vw, 56px); border-radius:28px; background:var(--accent-fill); color:var(--on-accent); display:flex; flex-wrap:wrap; gap:22px 40px; align-items:center; justify-content:space-between; }
  .last h2 { margin:0 0 6px; font-size:clamp(25px, 3vw, 36px); line-height:1.18; letter-spacing:-.028em; }
  .last p { margin:0; }
  .last .btn { min-height:52px; padding-inline:26px; border-radius:15px; background:var(--on-accent); border-color:var(--on-accent); color:var(--accent-strong); }
  :root[data-theme="dark"] .last .btn { color:#f5f5f7; }
  @media (prefers-color-scheme: dark) { :root:not([data-theme="light"]) .last .btn { color:#f5f5f7; } }
  .last a:focus-visible { outline-color:var(--on-accent); }

  @media (max-width: 860px) {
    .row, .row.flip { grid-template-columns:minmax(0, 1fr); }
    .row.flip > :first-child { order:0; }
    .more dl { grid-template-columns:repeat(2, minmax(0, 1fr)); }
  }
  @media (max-width: 560px) {
    .more dl { grid-template-columns:minmax(0, 1fr); gap:22px; }
    .cta .btn { flex:1 1 100%; }
    .stage { padding-bottom:56px; }
    .stage .phone { width:27%; }
    .phones img { width:min(66%, 272px); border-radius:22px; border-width:5px; }
    .last { border-radius:22px; }
    .last .btn { width:100%; }
  }
</style>
@endpush

@section('full')
<main>
  <section class="wrap hero">
    <div class="hero-text">
      <h1>Satu buku untuk tulisan tangan, PDF, dan gambar.</h1>
      <p>Tulis dengan pena atau jari di tablet dan HP Android, juga tanpa internet. Lanjutkan di laptop lewat browser.</p>
      <div class="cta">
        <a class="btn primary" href="{{ route('download') }}">Unduh untuk Android</a>
        <a class="btn" href="{{ route('viewer') }}">Buka catatan di browser</a>
      </div>
    </div>
    <div class="stage">
      <img class="device" src="{{ asset('img/tablet-menulis.webp') }}" width="1600" height="1000" alt="Rencana perjalanan ke Yogyakarta yang ditulis tangan di Prima-Notes pada tablet, lengkap dengan peta sederhana" fetchpriority="high">
      <img class="device phone" src="{{ asset('img/hp-rak.webp') }}" width="660" height="1430" alt="Beranda Prima-Notes di HP dengan buku yang terakhir ditulis">
    </div>
  </section>

  <section class="band" id="fitur"><div class="wrap row">
    <div>
      <h2>Tulis langsung di atas PDF</h2>
      <p>Impor dokumen, coret di pinggirnya, lalu ekspor lagi. Halaman aslinya tetap tajam dan teksnya tetap bisa dicari.</p>
      <ul class="points">
        <li>Tandai, garis bawahi, atau salin teks dokumennya</li>
        <li>Sisipkan halaman kosong di antara halaman PDF</li>
        <li>Ekspor ke PDF, Word, atau gambar</li>
      </ul>
    </div>
    <div class="stage" style="margin:0;padding:0">
      <img class="device" src="{{ asset('img/tablet-pdf.webp') }}" width="1600" height="1000" loading="lazy" alt="Dokumen PDF dengan teks yang distabilo dan catatan tangan di pinggirnya">
    </div>
  </div></section>

  <section class="band"><div class="wrap row flip">
    <div>
      <h2>Ketuk tulisannya, dengar lagi kalimatnya</h2>
      <p>Rekam rapat, kelas, atau wawancara sambil mencatat. Setiap goresan ingat kapan ia ditulis, jadi bagian yang belum jelas bisa diputar dari saat itu.</p>
      <ul class="points">
        <li>Jeda, lewati bagian hening, dan atur kecepatan 0,75× sampai 2×</li>
        <li>Beri tanda di saat yang penting</li>
        <li>Ubah rekaman menjadi teks yang bisa dicari (Android 13 ke atas)</li>
      </ul>
    </div>
    <div class="phones">
      <img class="device" src="{{ asset('img/hp-rekaman.webp') }}" width="660" height="1430" loading="lazy" alt="Rekaman diputar di HP, dengan tulisan yang dibuat saat itu disorot">
    </div>
  </div></section>

  <section class="band"><div class="wrap row">
    <div>
      <h2>Menulis bersama di halaman yang sama</h2>
      <p>Kirim link undangan, lalu tulis dari perangkat masing-masing. Teman yang memakai laptop atau iPhone ikut menulis, membaca, dan berkomentar lewat browser.</p>
      <ul class="points">
        <li>Goresan teman muncul langsung di layarmu</li>
        <li>Sebut @nama di komentar supaya ia mendapat pemberitahuan</li>
        <li>Tentukan siapa yang bisa mengedit dan siapa yang hanya melihat</li>
      </ul>
    </div>
    <div class="browser">
      <img src="{{ asset('img/laptop-web.webp') }}" width="1600" height="1000" loading="lazy" alt="Buku yang sama dibuka di browser laptop, dengan komentar dua orang di samping halamannya">
    </div>
  </div></section>

  <section class="band more"><div class="wrap">
    <h2>Yang juga ada di dalamnya</h2>
    <dl>
      <div><dt>Kertas pilihanmu</dt><dd>Garis, titik, kotak, planner, not balok, atau papan tulis. Bisa diganti setelah halamannya ditulisi.</dd></div>
      <div><dt>Kanvas lukis</dt><dd>Kuas, cat air, layer, simetri, dan ekspor PSD untuk sketsa yang lebih serius.</dd></div>
      <div><dt>Cari tulisan tangan</dt><dd>Temukan kata di tulisanmu, di PDF, dan di transkrip rekaman.</dd></div>
      <div><dt>Tetap jalan tanpa internet</dt><dd>Semuanya tersimpan di perangkat, lalu tersinkron saat tersambung.</dd></div>
      <div><dt>Belajar dan mengulang</dt><dd>Kartu hafalan dari tulisanmu sendiri, jadwal mingguan, dan hitung mundur tanggal penting.</dd></div>
      <div><dt>Bisa dipulihkan</dt><dd>Buku dan halaman yang terhapus disimpan 30 hari di Sampah.</dd></div>
    </dl>
  </div></section>

  <div class="wrap">
    <section class="last">
      <div>
        <h2>Mulai dari satu halaman.</h2>
        <p>Untuk tablet dan HP Android 10 ke atas.</p>
      </div>
      <a class="btn" href="{{ route('download') }}">Unduh Prima-Notes</a>
    </section>
  </div>
</main>
@endsection
