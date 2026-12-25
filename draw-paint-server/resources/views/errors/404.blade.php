@extends('layout')
@section('title', 'Halaman tidak ditemukan')
@section('content')
  <h1>Halaman ini tidak ada</h1>
  <p>Alamatnya mungkin salah ketik, atau link-nya terpotong saat disalin. Kalau ini link undangan, minta dikirim ulang.</p>
  <div class="actions"><a class="btn primary" href="{{ url('/') }}">Ke halaman depan</a></div>
@endsection
