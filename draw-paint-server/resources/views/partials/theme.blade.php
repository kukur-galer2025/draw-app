{{-- Token bersama semua halaman web, sama dengan aplikasi (ui/Tokens.kt): warna, huruf Manrope, dan sudut.
     Semua teks minimal 4,5:1, garis kontrol minimal 3:1. --}}
<meta name="theme-color" content="#f6f7f9" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#101114" media="(prefers-color-scheme: dark)">
<link rel="icon" href="{{ asset('icon.svg') }}?v=2" type="image/svg+xml">
<link rel="preload" href="{{ asset('fonts/manrope.woff2') }}" as="font" type="font/woff2" crossorigin>
<script>
  // Pilihan tampilan dari halaman akun; tanpa pilihan, ikut pengaturan perangkat.
  try { const t = localStorage.getItem('drawpaint.theme'); if (t === 'light' || t === 'dark') document.documentElement.dataset.theme = t; } catch { /* penyimpanan diblokir */ }
</script>
<style>
  @font-face { font-family:"Manrope"; src:url("{{ asset('fonts/manrope.woff2') }}") format("woff2"); font-weight:200 800; font-display:swap; }
  :root { color-scheme:light;
          --text:"Manrope", system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
          --bg:#f6f7f9; --card:#ffffff; --raised:#eff1f5; --desk:#e7e9ef; --ink:#191a1e; --muted:#636874; --line:#e4e6ec; --control:#7b8090;
          --accent:#5856d6; --accent-strong:#4543b5; --accent-fill:#5856d6; --accent-soft:#ececff; --on-accent:#ffffff; --danger:#c93445; --success:#137c46;
          --mark:rgba(88,86,214,.08); --mark-active:rgba(88,86,214,.15);
          --shadow-1:0 1px 2px rgba(25,26,30,.05), 0 2px 8px rgba(25,26,30,.05); --shadow-2:0 2px 6px rgba(25,26,30,.06), 0 18px 44px -14px rgba(25,26,30,.24); }
  :root[data-theme="dark"] { color-scheme:dark;
          --bg:#101114; --card:#1b1c21; --raised:#25262d; --desk:#0b0c0e; --ink:#f5f5f7; --muted:#b1b4bf; --line:#363840; --control:#7b8090;
          --accent:#a6a4ff; --accent-strong:#c5c4ff; --accent-fill:#a6a4ff; --accent-soft:#302f4b; --on-accent:#15141f; --danger:#ff8e98; --success:#63d49c;
          --mark:rgba(166,164,255,.10); --mark-active:rgba(166,164,255,.22);
          --shadow-1:0 1px 2px rgba(0,0,0,.4); --shadow-2:0 2px 6px rgba(0,0,0,.4), 0 20px 46px -14px rgba(0,0,0,.8); }
  @media (prefers-color-scheme: dark) {
    :root:not([data-theme="light"]) { color-scheme:dark;
          --bg:#101114; --card:#1b1c21; --raised:#25262d; --desk:#0b0c0e; --ink:#f5f5f7; --muted:#b1b4bf; --line:#363840; --control:#7b8090;
          --accent:#a6a4ff; --accent-strong:#c5c4ff; --accent-fill:#a6a4ff; --accent-soft:#302f4b; --on-accent:#15141f; --danger:#ff8e98; --success:#63d49c;
          --mark:rgba(166,164,255,.10); --mark-active:rgba(166,164,255,.22);
          --shadow-1:0 1px 2px rgba(0,0,0,.4); --shadow-2:0 2px 6px rgba(0,0,0,.4), 0 20px 46px -14px rgba(0,0,0,.8); }
  }
  * { box-sizing:border-box; scrollbar-width:thin; scrollbar-color:var(--control) transparent; }
  [hidden] { display:none !important; }
  html { -webkit-text-size-adjust:100%; }
  body { margin:0; background:var(--bg); color:var(--ink); font:16px/1.6 var(--text); -webkit-font-smoothing:antialiased; }
  h1, h2, h3 { font-weight:700; letter-spacing:-.018em; text-wrap:balance; }
  a { color:var(--accent); text-underline-offset:3px; }
  button, input, select, textarea { font:inherit; color:inherit; }
  :focus-visible { outline:2px solid var(--accent); outline-offset:2px; }

  .wordmark { display:inline-flex; align-items:center; gap:10px; font-size:18px; font-weight:700; line-height:1; letter-spacing:-.015em; color:var(--ink); text-decoration:none; white-space:nowrap; }
  .wordmark img { width:32px; height:32px; display:block; }

  .btn { display:inline-flex; align-items:center; justify-content:center; gap:8px; min-height:44px; padding:9px 18px; border-radius:13px;
         border:1px solid var(--control); background:var(--card); color:var(--ink); font-weight:600; line-height:1.3; text-align:center; text-decoration:none; cursor:pointer;
         transition:background-color .16s, border-color .16s; }
  .btn:hover { background:var(--raised); }
  .btn.primary { background:var(--accent-fill); color:var(--on-accent); border-color:var(--accent-fill); }
  .btn.primary:hover { background:var(--accent-strong); border-color:var(--accent-strong); }
  .btn:disabled { opacity:.5; cursor:default; }
  input[type=email], input[type=password], input[type=text], input[type=search], textarea, select {
         width:100%; min-height:48px; padding:10px 14px; border-radius:13px; border:1px solid var(--control); background:var(--card); }
  textarea { min-height:0; }
  input::placeholder, textarea::placeholder { color:var(--muted); opacity:1; }
  input[type=checkbox] { accent-color:var(--accent); width:18px; height:18px; flex:none; margin:0; }
  label.field { display:block; margin-top:18px; font-weight:600; font-size:15px; }
  label.field > input, label.field > select { margin-top:6px; font-weight:400; font-size:16px; }
  @media (prefers-reduced-motion: reduce) { *, *::before, *::after { transition:none !important; animation-duration:.01ms !important; scroll-behavior:auto !important; } }
</style>
