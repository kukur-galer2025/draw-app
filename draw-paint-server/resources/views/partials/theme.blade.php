{{-- Token bersama semua halaman web. Aksen hijau botol/kuningan dan warna sampul sama dengan aplikasi (ui/Tokens.kt);
     netralnya lebih terang supaya halaman tampil bersih. Semua teks minimal 4,5:1, garis kontrol minimal 3:1. --}}
<meta name="theme-color" content="#1f4d3c">
<link rel="icon" href="{{ asset('icon.svg') }}" type="image/svg+xml">
<link rel="preload" href="{{ asset('fonts/hanken-grotesk.woff2') }}" as="font" type="font/woff2" crossorigin>
<script>
  // Pilihan tampilan dari halaman akun; tanpa pilihan, ikut pengaturan perangkat.
  try { const t = localStorage.getItem('drawpaint.theme'); if (t === 'light' || t === 'dark') document.documentElement.dataset.theme = t; } catch { /* penyimpanan diblokir */ }
</script>
<style>
  @font-face { font-family:"Marcellus"; src:url("{{ asset('fonts/marcellus.woff2') }}") format("woff2"); font-display:swap; }
  @font-face { font-family:"Hanken Grotesk"; src:url("{{ asset('fonts/hanken-grotesk.woff2') }}") format("woff2"); font-weight:400 700; font-display:swap; }
  :root { color-scheme:light;
          --display:"Marcellus", "Palatino Linotype", Georgia, serif;
          --text:"Hanken Grotesk", system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
          --bg:#ffffff; --soft:#f5f7f4; --card:#ffffff; --raised:#edf1ec; --desk:#eceeeb; --ink:#141a17; --muted:#56615a; --line:#e1e6e0; --control:#7a857e;
          --accent:#1f4d3c; --accent-fill:#1f4d3c; --on-accent:#ffffff; --danger:#a3262b; --success:#1e6b41;
          --mark:rgba(31,77,60,.08); --mark-active:rgba(31,77,60,.16);
          --shadow-1:0 1px 2px rgba(20,26,23,.06), 0 2px 8px rgba(20,26,23,.05); --shadow-2:0 2px 6px rgba(20,26,23,.06), 0 18px 44px -12px rgba(20,26,23,.24);
          --foil:#e7cf9a; }
  :root[data-theme="dark"] { color-scheme:dark;
          --bg:#101412; --soft:#151a17; --card:#1a1f1c; --raised:#262d29; --desk:#0b0e0c; --ink:#eef0eb; --muted:#a5aea7; --line:#2b332e; --control:#78837c;
          --accent:#d9bb7a; --accent-fill:#d9bb7a; --on-accent:#17130a; --danger:#f2938c; --success:#7fc29b;
          --mark:rgba(217,187,122,.11); --mark-active:rgba(217,187,122,.22);
          --shadow-1:0 1px 2px rgba(0,0,0,.4); --shadow-2:0 2px 6px rgba(0,0,0,.4), 0 20px 46px -14px rgba(0,0,0,.8); }
  @media (prefers-color-scheme: dark) {
    :root:not([data-theme="light"]) { color-scheme:dark;
          --bg:#101412; --soft:#151a17; --card:#1a1f1c; --raised:#262d29; --desk:#0b0e0c; --ink:#eef0eb; --muted:#a5aea7; --line:#2b332e; --control:#78837c;
          --accent:#d9bb7a; --accent-fill:#d9bb7a; --on-accent:#17130a; --danger:#f2938c; --success:#7fc29b;
          --mark:rgba(217,187,122,.11); --mark-active:rgba(217,187,122,.22);
          --shadow-1:0 1px 2px rgba(0,0,0,.4); --shadow-2:0 2px 6px rgba(0,0,0,.4), 0 20px 46px -14px rgba(0,0,0,.8); }
  }
  * { box-sizing:border-box; scrollbar-width:thin; scrollbar-color:var(--control) transparent; }
  [hidden] { display:none !important; }
  html { -webkit-text-size-adjust:100%; }
  body { margin:0; background:var(--bg); color:var(--ink); font:16px/1.6 var(--text); -webkit-font-smoothing:antialiased; }
  h1, h2, h3 { font-weight:600; letter-spacing:-.011em; text-wrap:balance; }
  a { color:var(--accent); text-underline-offset:3px; }
  button, input, select, textarea { font:inherit; color:inherit; }
  :focus-visible { outline:2px solid var(--accent); outline-offset:2px; }

  .wordmark { display:inline-flex; align-items:center; gap:10px; font:400 21px/1 var(--display); color:var(--ink); text-decoration:none; white-space:nowrap; }
  .wordmark img { width:30px; height:30px; display:block; }

  .btn { display:inline-flex; align-items:center; justify-content:center; gap:8px; min-height:44px; padding:9px 18px; border-radius:9px;
         border:1px solid var(--control); background:var(--card); color:var(--ink); font-weight:550; line-height:1.3; text-align:center; text-decoration:none; cursor:pointer;
         transition:background-color .14s, border-color .14s; }
  .btn:hover { background:var(--raised); }
  .btn.primary { background:var(--accent-fill); color:var(--on-accent); border-color:var(--accent-fill); }
  .btn.primary:hover { filter:brightness(1.12); }
  .btn:disabled { opacity:.5; cursor:default; }
  input[type=email], input[type=password], input[type=text], input[type=search], textarea, select {
         width:100%; min-height:46px; padding:10px 13px; border-radius:9px; border:1px solid var(--control); background:var(--card); }
  textarea { min-height:0; }
  input::placeholder, textarea::placeholder { color:var(--muted); opacity:1; }
  input[type=checkbox] { accent-color:var(--accent); width:18px; height:18px; flex:none; margin:0; }
  label.field { display:block; margin-top:18px; font-weight:550; font-size:15px; }
  label.field > input, label.field > select { margin-top:6px; font-weight:400; font-size:16px; }

  /* Sampul kulit buku. --leather diisi per buku. */
  .leather { --leather:#1f4035; position:relative; background-color:var(--leather); color:var(--foil); overflow:hidden; }
  .leather::before { content:""; position:absolute; inset:0; pointer-events:none;
         background:linear-gradient(90deg, rgba(0,0,0,.28) 0, rgba(0,0,0,.06) 11px, rgba(255,255,255,.12) 13px, rgba(0,0,0,.22) 15px, transparent 22px),
                    radial-gradient(120% 90% at 78% 8%, rgba(255,255,255,.11), transparent 60%); }
  @media (prefers-reduced-motion: reduce) { *, *::before, *::after { transition:none !important; animation-duration:.01ms !important; scroll-behavior:auto !important; } }
</style>
