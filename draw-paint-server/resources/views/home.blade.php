@extends('layout')
@section('public', '1')
@section('title', 'Draw Paint: catatan kuliah untuk HP dan tablet Android')
@section('description', 'Tulis dengan pen atau jari, rekam dosen sambil mencatat, dan buka catatan Anda lagi di laptop. Untuk HP dan tablet Android 10 ke atas.')

@push('head')
<style>
  :root { --frame:#0c110f; }
  :root[data-theme="dark"] { --frame:#343d38; }
  @media (prefers-color-scheme: dark) { :root:not([data-theme="light"]) { --frame:#343d38; } }
  .hero { padding-block:clamp(44px, 7vw, 84px) 0; }
  .hero-text { display:grid; grid-template-columns:minmax(0, 1.25fr) minmax(0, 1fr); gap:20px clamp(32px, 6vw, 88px); align-items:end; }
  .hero h1 { margin:0; font-size:clamp(34px, 5vw, 58px); line-height:1.07; letter-spacing:-.022em; }
  .hero p { margin:0 0 22px; font-size:18px; color:var(--muted); max-width:46ch; }
  .cta { display:flex; flex-wrap:wrap; gap:10px; }
  .cta .btn { min-height:50px; padding-inline:22px; }
  .stage { position:relative; margin-top:clamp(36px, 5vw, 60px); padding-bottom:clamp(24px, 5vw, 64px); }
  .device { display:block; width:100%; height:auto; background:#141b18; border:clamp(5px, .8vw, 10px) solid var(--frame); border-radius:clamp(12px, 1.7vw, 24px); box-shadow:var(--shadow-2); }
  .stage .phone { position:absolute; right:clamp(8px, 3vw, 40px); bottom:0; width:21%; border-radius:clamp(12px, 2.1vw, 28px); }

  .band { padding-block:clamp(56px, 8vw, 104px); }
  .band + .band { border-top:1px solid var(--line); }
  .row { display:grid; grid-template-columns:minmax(0, 1fr) minmax(0, 1.15fr); gap:clamp(32px, 6vw, 96px); align-items:center; }
  .row.flip { grid-template-columns:minmax(0, 1.15fr) minmax(0, 1fr); }
  .row.flip > :first-child { order:2; }
  .row h2, .more h2 { margin:0 0 14px; font-size:clamp(26px, 3vw, 36px); line-height:1.16; letter-spacing:-.016em; }
  .row p { margin:0 0 18px; color:var(--muted); font-size:17px; max-width:50ch; }
  .points { margin:0; padding:0; list-style:none; border-top:1px solid var(--line); }
  .points li { padding:12px 0; border-bottom:1px solid var(--line); }
  .phones { display:flex; justify-content:center; gap:clamp(12px, 2vw, 24px); padding:clamp(20px, 3vw, 40px) clamp(14px, 3vw, 40px) 0; background:var(--soft); border-radius:18px; overflow:hidden; max-height:560px; }
  .phones img { width:min(46%, 268px); align-self:flex-start; border-radius:26px; border-width:7px; }
  .browser { border:1px solid var(--line); border-radius:12px; overflow:hidden; box-shadow:var(--shadow-2); }
  .browser img { display:block; width:100%; height:auto; }

  .more dl { margin:34px 0 0; display:grid; grid-template-columns:repeat(3, minmax(0, 1fr)); gap:32px clamp(24px, 4vw, 56px); }
  .more dt { font-weight:600; font-size:17px; margin-bottom:4px; }
  .more dd { margin:0; color:var(--muted); }

  .last { margin-bottom:clamp(56px, 8vw, 96px); padding:clamp(32px, 5vw, 60px); padding-left:clamp(44px, 6vw, 76px); border-radius:6px 16px 16px 6px; display:flex; flex-wrap:wrap; gap:24px 40px; align-items:center; justify-content:space-between; }
  .last > * { position:relative; }
  .last h2 { margin:0 0 6px; font:400 clamp(26px, 3.2vw, 38px)/1.15 var(--display); letter-spacing:0; }
  .last p { margin:0; color:#dfe5dd; }
  .last .btn { min-height:52px; padding-inline:24px; background:var(--foil); border-color:var(--foil); color:#17130a; }
  .last .btn:hover { filter:brightness(1.06); }
  .last a:focus-visible { outline-color:#fff; }

  @media (max-width: 860px) {
    .hero-text, .row, .row.flip { grid-template-columns:minmax(0, 1fr); }
    .row.flip > :first-child { order:0; }
    .more dl { grid-template-columns:repeat(2, minmax(0, 1fr)); }
    .hero p { margin-top:4px; }
  }
  @media (max-width: 560px) {
    .more dl { grid-template-columns:minmax(0, 1fr); gap:22px; }
    .cta .btn { flex:1 1 100%; }
    .stage { padding-bottom:56px; }
    .stage .phone { width:27%; }
    .phones img { border-radius:18px; border-width:5px; }
    .last .btn { width:100%; }
  }
</style>
@endpush

@section('full')
<main>
  <section class="wrap hero">
    <div class="hero-text">
      <h1>Catatan kuliah yang ikut merekam penjelasan dosen.</h1>
      <div>
        <p>Tulis dengan pen atau jari di HP dan tablet Android. Buka lagi di laptop kapan saja.</p>
        <div class="cta">
          <a class="btn primary" href="{{ route('download') }}">Unduh untuk Android</a>
          <a class="btn" href="{{ route('viewer') }}">Buka catatan di browser</a>
        </div>
      </div>
    </div>
    <div class="stage">
      <img class="device" src="{{ asset('img/aplikasi-tablet.webp') }}" width="1600" height="1000" alt="Catatan Hukum II Newton dengan gambar bidang miring, ditulis tangan di aplikasi Draw Paint pada tablet" fetchpriority="high">
      <img class="device phone" src="{{ asset('img/rak-hp.webp') }}" width="660" height="1430" alt="Rak buku di HP: Fisika Dasar II, Statistika, Biologi, dan Kalkulus">
    </div>
  </section>

  <section class="band" id="fitur"><div class="wrap row">
    <div>
      <h2>Ketuk tulisannya, dengar lagi kalimatnya</h2>
      <p>Rekaman tersambung ke setiap goresan. Bagian yang belum jelas bisa diputar tepat dari saat Anda menulisnya.</p>
      <ul class="points">
        <li>Lewati bagian hening dan atur kecepatan 0,75× sampai 2×</li>
        <li>Tandai ★ saat dosen menyebut bahan ujian</li>
        <li>Ubah rekaman menjadi teks yang bisa dicari (Android 13 ke atas)</li>
      </ul>
    </div>
    <div class="phones">
      <img class="device" src="{{ asset('img/rekaman-hp.webp') }}" width="660" height="1430" loading="lazy" alt="Panel rekaman dengan tombol kecepatan dan lewati bagian hening">
    </div>
  </div></section>

  <section class="band"><div class="wrap row flip">
    <div>
      <h2>Tahu apa yang harus dipelajari hari ini</h2>
      <p>Halaman Hari ini mengumpulkan jadwal kuliah, ujian terdekat, dan kartu hafalan yang perlu diulang dari semua buku.</p>
      <ul class="points">
        <li>Hitung mundur dan pengingat ujian per mata kuliah</li>
        <li>Kartu hafalan dibuat langsung dari tulisan Anda</li>
        <li>Statistik belajar tujuh hari terakhir</li>
      </ul>
    </div>
    <div class="phones">
      <img class="device" src="{{ asset('img/hari-ini-hp.webp') }}" width="660" height="1430" loading="lazy" alt="Halaman Hari ini berisi jadwal kuliah, ujian terdekat, dan statistik belajar">
    </div>
  </div></section>

  <section class="band"><div class="wrap row">
    <div>
      <h2>Satu buku untuk satu kelompok</h2>
      <p>Kirim link undangan, lalu tulis di halaman yang sama dari perangkat masing-masing. Teman yang memakai laptop atau iPhone bisa membaca dan berkomentar lewat browser.</p>
      <ul class="points">
        <li>Goresan teman muncul langsung di layar Anda</li>
        <li>Sebut @nama di komentar supaya ia mendapat pemberitahuan</li>
        <li>Pilih siapa yang bisa mengedit dan siapa yang hanya melihat</li>
      </ul>
    </div>
    <div class="browser">
      <img src="{{ asset('img/web-laptop.webp') }}" width="1600" height="1000" loading="lazy" alt="Buku Fisika Dasar II dibuka di browser laptop, dengan daftar halaman di samping">
    </div>
  </div></section>

  <section class="band more"><div class="wrap">
    <h2>Yang juga ada di dalamnya</h2>
    <dl>
      <div><dt>Kertas sesuai kebutuhan</dt><dd>A3, A4, A5, garis, titik, kotak, polos, atau template buatan sendiri.</dd></div>
      <div><dt>Coret di atas PDF</dt><dd>Impor slide dosen, tulis di atasnya, lalu ekspor lagi sebagai PDF.</dd></div>
      <div><dt>Cari tulisan tangan</dt><dd>Temukan kata di catatan, PDF, dan transkrip rekaman.</dd></div>
      <div><dt>Tetap jalan tanpa internet</dt><dd>Menulis dan merekam di perangkat, lalu tersinkron saat tersambung.</dd></div>
      <div><dt>Presentasi dari catatan</dt><dd>Tampilkan halaman di proyektor dengan laser pointer.</dd></div>
      <div><dt>Bisa dipulihkan</dt><dd>Buku dan halaman yang terhapus disimpan 30 hari di Sampah.</dd></div>
    </dl>
  </div></section>

  <div class="wrap">
    <section class="last leather">
      <div>
        <h2>Mulai dari satu mata kuliah.</h2>
        <p>Untuk HP dan tablet Android 10 ke atas.</p>
      </div>
      <a class="btn" href="{{ route('download') }}">Unduh Draw Paint</a>
    </section>
  </div>
</main>
@endsection
