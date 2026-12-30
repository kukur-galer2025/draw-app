@extends('layout')
@section('title', $invite?->notebook ? 'Undangan: '.$invite->notebook->title : 'Undangan')
@section('content')
  @if ($problem === null)
    <h1>{{ $invite->notebook->title }}</h1>
    <p>{{ $invite->notebook->owner?->name ?? 'Seseorang' }} mengajakmu menulis bersama di buku ini.</p>
    <ul class="facts">
      <li><span>Izinmu</span> {{ $invite->role->value === 'editor' ? 'Bisa mengedit' : 'Hanya melihat' }}</li>
      @if ($invite->expires_at)
        <li><span>Berlaku sampai</span> {{ $invite->expires_at->timezone('Asia/Jakarta')->translatedFormat('d M Y') }}</li>
      @endif
    </ul>
    <div class="actions">
    <a class="btn primary" id="open" href="{{ $intentUrl }}">Buka di aplikasi Prima-Notes</a>
    <a class="btn" href="{{ $appUrl }}">Tidak terbuka? Coba link ini</a>
    <a class="btn" href="{{ route('viewer') }}#/invite/{{ $token }}">Tidak pakai Android? Buka di browser</a>
    <a class="btn" href="{{ route('download') }}">Belum punya aplikasinya? Unduh</a>
    </div>
    <small>Pastikan aplikasi Prima-Notes sudah terpasang dan kamu sudah masuk. Di browser, catatan bisa dibaca, dikomentari, dan rekamannya didengarkan. Kalau undangannya mengizinkan, catatannya juga bisa ditulisi. Link ini bersifat pribadi, jangan dibagikan ke orang yang tidak dikenal.</small>
    <script>
      // Chrome on Android handles intent:// links; other browsers get the plain scheme.
      if (!/Android/i.test(navigator.userAgent)) document.getElementById('open').href = @json($appUrl);
    </script>
  @else
    <h1>Undangan tidak bisa dipakai</h1>
    <p>
      @switch($problem)
        @case('revoked') Pemilik buku sudah mencabut link ini. @break
        @case('expired') Link ini sudah kedaluwarsa. @break
        @case('used_up') Link ini sudah mencapai batas pemakaian. @break
        @default Link undangan tidak ditemukan.
      @endswitch
      Minta link baru ke pemilik buku.
    </p>
  @endif
@endsection
