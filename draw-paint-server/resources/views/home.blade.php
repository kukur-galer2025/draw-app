@extends('layout')
@section('content')
  <h1>Catatan kuliah Anda, rapi seperti di rak buku.</h1>
  <p>Tulis dengan pen atau jari di aplikasi Android, rekam dosen sambil mencatat, lalu buka lagi di laptop kapan saja.</p>
  <div class="actions">
    <a class="btn primary" href="{{ route('viewer') }}">Buka rak buku</a>
  </div>
  <small>Punya link undangan dari teman? Buka link itu di HP atau tablet yang sudah terpasang Draw Paint.</small>
@endsection
