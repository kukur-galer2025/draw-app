<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
@unless (View::hasSection('public'))
<meta name="robots" content="noindex">
@endunless
<title>@yield('title', 'Prima-Notes')</title>
@hasSection('description')
<meta name="description" content="@yield('description')">
@endif
@include('partials.theme')
<style>
  body { min-height:100vh; min-height:100dvh; display:flex; flex-direction:column; }
  .wrap { width:100%; max-width:1160px; margin:0 auto; padding-inline:clamp(20px, 4vw, 40px); }
  .top .wrap { display:flex; align-items:center; gap:8px; min-height:76px; }
  .top nav { margin-left:auto; display:flex; align-items:center; gap:4px; }
  .top nav a:not(.btn) { padding:10px 14px; border-radius:12px; color:var(--ink); text-decoration:none; font-weight:600; font-size:15px; }
  .top nav a:not(.btn):hover { background:var(--raised); }
  .top nav .btn { margin-left:8px; min-height:44px; font-size:15px; }
  .bottom { margin-top:auto; border-top:1px solid var(--line); font-size:14px; color:var(--muted); }
  .bottom .wrap { display:flex; flex-wrap:wrap; gap:8px 24px; align-items:center; min-height:72px; padding-block:16px; }
  .bottom a { color:var(--muted); }
  .bottom a:first-of-type { margin-left:auto; }

  /* Halaman satu kolom: undangan, atur ulang sandi, unduh, privasi */
  main.page { width:100%; max-width:560px; margin:0 auto; padding:clamp(40px, 8vh, 92px) 24px 72px; }
  main.doc { max-width:760px; }
  .page h1 { font-size:clamp(28px, 3.6vw, 38px); line-height:1.18; margin:0 0 12px; overflow-wrap:anywhere; }
  .page p { margin:0 0 16px; color:var(--muted); }
  .page h2 { font-size:19px; line-height:1.35; margin:36px 0 10px; }
  .page ul, .page ol { margin:0 0 16px; padding-left:22px; color:var(--muted); }
  .page li { margin-bottom:8px; }
  .page strong { color:var(--ink); font-weight:700; }
  .actions { display:grid; gap:10px; margin-top:26px; }
  .actions .btn { min-height:50px; }
  .facts { margin:24px 0 0 !important; padding:0 !important; list-style:none; border-top:1px solid var(--line); }
  .facts li { display:flex; justify-content:space-between; gap:16px; margin:0; padding:12px 0; border-bottom:1px solid var(--line); color:var(--ink); }
  .facts span { color:var(--muted); }
  .msg { margin-top:12px; }
  small { color:var(--muted); display:block; margin-top:22px; font-size:14px; line-height:1.55; }
  @media (max-width: 640px) { .top nav a.wide { display:none; } .bottom a:first-of-type { margin-left:0; } .bottom span { width:100%; } }
</style>
@stack('head')
</head>
<body>
<header class="top"><div class="wrap">
  <a class="wordmark" href="{{ url('/') }}"><img src="{{ asset('icon.svg') }}?v=2" alt="" width="32" height="32">Prima-Notes</a>
  <nav aria-label="Utama">
    <a class="wide" href="{{ url('/') }}#fitur">Fitur</a>
    <a class="wide" href="{{ route('download') }}">Unduh</a>
    <a class="btn primary" href="{{ route('viewer') }}">Buka catatan</a>
  </nav>
</div></header>
@hasSection('full')
@yield('full')
@else
<main class="page @yield('card_class')">
@yield('content')
</main>
@endif
<footer class="bottom"><div class="wrap">
  <span>Prima-Notes</span>
  <a href="{{ route('download') }}">Unduh aplikasi</a>
  <a href="{{ route('privacy') }}">Kebijakan privasi</a>
</div></footer>
</body>
</html>
