@extends('layout')
@section('title', $invite?->notebook ? 'Undangan: '.$invite->notebook->title : 'Undangan')
@section('content')
  @if ($problem === null)
    <h1>{{ $invite->notebook->title }}</h1>
    <p>{{ $invite->notebook->owner?->name ?? 'Seseorang' }} mengajak Anda berkolaborasi di buku catatan ini.</p>
    <div class="meta">
      <span class="chip">Peran: {{ $invite->role->value === 'editor' ? 'Bisa mengedit' : 'Hanya melihat' }}</span>
      @if ($invite->expires_at)
        <span class="chip">Berlaku sampai {{ $invite->expires_at->timezone('Asia/Jakarta')->translatedFormat('d M Y') }}</span>
      @endif
    </div>
    <a class="btn" id="open" href="{{ $intentUrl }}">Buka di aplikasi Draw Paint</a>
    <a class="btn ghost" href="{{ $appUrl }}">Tidak terbuka? Coba link ini</a>
    <a class="btn ghost" href="{{ route('viewer') }}#/invite/{{ $token }}">Tidak pakai Android? Lihat di browser</a>
    <small>Pastikan aplikasi Draw Paint sudah terpasang dan Anda sudah masuk. Di browser, catatan bisa dilihat dan rekamannya didengarkan, tapi belum bisa ditulisi. Link ini bersifat pribadi, jangan dibagikan ke orang yang tidak dikenal.</small>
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
