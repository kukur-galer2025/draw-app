@extends('layout')
@section('public', '1')
@section('title', 'Unduh Draw Paint untuk Android')
@section('description', 'Unduh aplikasi catatan Draw Paint untuk HP dan tablet Android 10 ke atas.')
@section('content')
  @if ($release)
    <h1>Draw Paint untuk Android</h1>
    <p>Untuk HP dan tablet Android 10 ke atas. Bisa ditulis dengan pen maupun jari.</p>
    <ul class="facts">
      <li><span>Versi</span> {{ $release['version_name'] }}</li>
      <li><span>Ukuran</span> {{ number_format($release['size'] / 1048576, 1, ',', '.') }} MB</li>
    </ul>
    <div class="actions">
      <a class="btn primary" href="{{ route('download.apk') }}">Unduh aplikasi</a>
    </div>
    @if ($release['notes'])
      <h2>Yang baru di versi ini</h2>
      <ul>
        @foreach ($release['notes'] as $note)
          <li>{{ $note }}</li>
        @endforeach
      </ul>
    @endif
    <h2>Cara memasang</h2>
    <ol>
      <li>Buka file yang sudah diunduh dari notifikasi atau folder Download.</li>
      <li>Kalau diminta, izinkan pemasangan dari browser Anda.</li>
      <li>Ketuk <strong>Instal</strong>. Peringatan Play Protect muncul karena aplikasi ini belum ada di Play Store.</li>
    </ol>
    <p><strong>Sudah punya versi lama?</strong> Pasang langsung di atasnya. Jangan hapus aplikasi lama dulu, karena catatan yang belum diunggah ke cloud ikut terhapus.</p>
  @else
    <h1>Unduhan belum tersedia</h1>
    <p>File aplikasi Android belum dipasang di server ini. Minta file APK ke orang yang mengajak Anda, atau buka catatan lewat browser.</p>
    <div class="actions"><a class="btn primary" href="{{ route('viewer') }}">Buka catatan di browser</a></div>
  @endif
@endsection
