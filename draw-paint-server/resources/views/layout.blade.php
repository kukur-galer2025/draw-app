<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>@yield('title', 'Draw Paint')</title>
@include('partials.theme')
<style>
  .split { min-height:100vh; min-height:100dvh; display:grid; grid-template-columns:minmax(300px, 5fr) 7fr; }
  .split > .leather { display:flex; flex-direction:column; justify-content:flex-end; padding:clamp(24px, 4vw, 56px); padding-left:clamp(48px, 7vw, 96px); }
  .split > .leather a { position:relative; color:inherit; text-decoration:none; font:400 clamp(34px, 4.4vw, 60px)/1.05 var(--display); }
  .side { display:flex; flex-direction:column; padding:clamp(28px, 5vw, 72px); }
  main { width:100%; max-width:480px; margin:auto 0; }
  main.doc { max-width:68ch; }
  h1 { font-size:clamp(30px, 3.4vw, 42px); line-height:1.12; margin:0 0 14px; overflow-wrap:anywhere; }
  p { margin:0 0 16px; color:var(--muted); max-width:62ch; }
  .actions { display:grid; gap:10px; margin-top:26px; }
  .facts { margin:22px 0 0; padding:0; list-style:none; border-top:1px solid var(--line); }
  .facts li { display:flex; justify-content:space-between; gap:16px; padding:11px 0; border-bottom:1px solid var(--line); }
  .facts span { color:var(--muted); }
  label { display:block; margin-top:16px; font-weight:500; }
  label input { margin-top:6px; font-weight:400; }
  .msg { margin-top:12px; }
  small { color:var(--muted); display:block; margin-top:22px; font-size:14px; max-width:58ch; }
  .doc h2 { font-size:23px; line-height:1.25; margin:36px 0 10px; }
  .doc ul { margin:0 0 16px; padding-left:20px; color:var(--muted); max-width:62ch; }
  .doc li { margin-bottom:7px; }
  .doc strong { color:var(--ink); font-weight:600; }
  footer { margin-top:36px; font-size:14px; }
  @media (min-width: 861px) { .split > .leather { position:sticky; top:0; height:100vh; height:100dvh; } }
  @media (max-width: 860px) {
    .split { grid-template-columns:1fr; grid-template-rows:auto 1fr; }
    .split > .leather { padding:26px 24px 22px 44px; }
    .split > .leather a { font-size:28px; }
    main { margin:0; }
  }
</style>
</head>
<body>
<div class="split">
  <div class="leather"><a href="{{ url('/') }}">Draw Paint</a></div>
  <div class="side">
    <main class="@yield('card_class')">
@yield('content')
    </main>
    <footer><a href="{{ route('privacy') }}">Kebijakan Privasi</a></footer>
  </div>
</div>
</body>
</html>
