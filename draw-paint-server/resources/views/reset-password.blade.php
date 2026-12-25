@extends('layout')
@section('title', 'Atur ulang kata sandi')
@section('content')
  <h1>Atur ulang kata sandi</h1>
  <p>Masukkan kata sandi baru untuk akun Draw Paint Anda.</p>
  <form id="f">
    <label class="field">Email <input type="email" name="email" value="{{ $email }}" required autocomplete="email"></label>
    <label class="field">Kata sandi baru, minimal 8 karakter <input type="password" name="password" minlength="8" required autocomplete="new-password"></label>
    <div class="actions"><button class="btn primary" type="submit">Simpan kata sandi</button></div>
    <div class="msg" id="msg" role="status"></div>
  </form>
  <script>
    document.getElementById('f').addEventListener('submit', async (e) => {
      e.preventDefault();
      const f = new FormData(e.target), msg = document.getElementById('msg');
      msg.textContent = 'Menyimpan…';
      const r = await fetch(@json(url('/api/v1/auth/reset-password')), {
        method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
        body: JSON.stringify({ token: @json($token), email: f.get('email'), password: f.get('password') }),
      });
      const j = await r.json().catch(() => ({}));
      msg.textContent = r.ok ? 'Kata sandi diganti. Silakan masuk lagi di aplikasi.' : (j.message || 'Gagal. Minta link reset baru.');
      msg.style.color = r.ok ? 'var(--success)' : 'var(--danger)';
    });
  </script>
@endsection
