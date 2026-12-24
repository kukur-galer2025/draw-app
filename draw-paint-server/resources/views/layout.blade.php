<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>@yield('title', 'Draw Paint')</title>
<style>
  /* Palet bersama dengan aplikasi Android (app/src/main/java/com/drawpaint/app/ui/Tokens.kt). Kontras WCAG:
     terang  teks 19,4:1, teks sekunder 6,5:1, tombol (putih di atas aksen) 6,3:1, garis input 4,7:1;
     gelap   teks 14,7:1, teks sekunder 6,6:1, tombol (gelap di atas aksen) 6,9:1, garis input 3,5:1. */
  :root { color-scheme: light dark;
          --bg:#f1f1f9; --card:#ffffff; --ink:#0d0d12; --muted:#5d5d66; --line:#d6d6e0; --control:#73737d;
          --accent:#4f46e5; --accent-fill:#4f46e5; --on-accent:#ffffff; --danger:#af0b24; --success:#007330; }
  @media (prefers-color-scheme: dark) {
    :root { --bg:#0d0d12; --card:#1f1e25; --ink:#f1f1f9; --muted:#a3a3ad; --line:#47474f; --control:#73737d;
            --accent:#8790ff; --accent-fill:#8790ff; --on-accent:#0d0d12; --danger:#ff8c89; --success:#55bd78; }
  }
  * { box-sizing: border-box; }
  body { margin:0; min-height:100vh; display:grid; place-items:center; background:var(--bg); color:var(--ink);
         font:16px/1.5 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; padding:24px; }
  .card { width:100%; max-width:440px; background:var(--card); border:1px solid var(--line); border-radius:20px; padding:28px; }
  h1 { font-size:22px; margin:0 0 6px; }
  p { margin:0 0 14px; color:var(--muted); }
  .btn { display:block; width:100%; text-align:center; padding:14px 16px; border-radius:12px; border:0; font:inherit; font-weight:600;
         background:var(--accent-fill); color:var(--on-accent); text-decoration:none; cursor:pointer; margin-top:10px; }
  .btn.ghost { background:transparent; color:var(--accent); border:1px solid var(--control); }
  .btn:focus-visible, input:focus-visible, a:focus-visible { outline:2px solid var(--accent); outline-offset:2px; }
  .meta { display:flex; gap:8px; flex-wrap:wrap; margin:14px 0 6px; }
  .chip { font-size:13px; padding:4px 10px; border-radius:999px; border:1px solid var(--line); color:var(--muted); }
  input { width:100%; padding:12px 14px; border-radius:10px; border:1px solid var(--control); background:transparent; color:var(--ink); font:inherit; margin-top:8px; }
  .msg { margin-top:12px; font-size:14px; }
  small { color:var(--muted); display:block; margin-top:18px; }
  /* Halaman teks panjang (kebijakan privasi). */
  .card.doc { max-width:720px; }
  .doc h2 { font-size:17px; margin:22px 0 8px; }
  .doc ul { margin:0 0 14px; padding-left:20px; color:var(--muted); }
  .doc li { margin-bottom:6px; }
  .doc strong { color:var(--ink); }
  a { color:var(--accent); }
  footer { margin-top:16px; text-align:center; font-size:13px; }
</style>
</head>
<body>
<div>
<main class="card @yield('card_class')">
@yield('content')
</main>
<footer><a href="{{ route('privacy') }}">Kebijakan Privasi</a></footer>
</div>
</body>
</html>
