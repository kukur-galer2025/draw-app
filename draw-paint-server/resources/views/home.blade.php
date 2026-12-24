@extends('layout')
@section('content')
  <h1>Draw Paint</h1>
  <p>Server kolaborasi buku catatan dan gambar. Buka link undangan dari teman Anda di tablet atau HP Android yang sudah terpasang aplikasi Draw Paint.</p>
  <a class="btn" href="{{ route('viewer') }}">Lihat catatan di browser</a>
@endsection
