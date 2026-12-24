{{-- Token bersama halaman web dan aplikasi Android (ui/Tokens.kt). Ubah bersamaan.
     Terang: tinta hijau botol. Gelap: kuningan di atas hijau tua. Semua teks minimal 4,5:1, garis kontrol minimal 3:1. --}}
<meta name="theme-color" media="(prefers-color-scheme: light)" content="#edf0eb">
<meta name="theme-color" media="(prefers-color-scheme: dark)" content="#0b110e">
<link rel="preload" href="{{ asset('fonts/marcellus.woff2') }}" as="font" type="font/woff2" crossorigin>
<style>
  @font-face { font-family:"Marcellus"; src:url("{{ asset('fonts/marcellus.woff2') }}") format("woff2"); font-display:swap; }
  @font-face { font-family:"Hanken Grotesk"; src:url("{{ asset('fonts/hanken-grotesk.woff2') }}") format("woff2"); font-weight:400 700; font-display:swap; }
  :root { color-scheme:light dark;
          --display:"Marcellus", "Palatino Linotype", Georgia, serif;
          --text:"Hanken Grotesk", system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
          --bg:#edf0eb; --card:#ffffff; --raised:#e4e9e2; --desk:#dbe1d9; --ink:#101713; --muted:#525e56; --line:#d0d7ce; --control:#6f7b72;
          --accent:#1f4d3c; --accent-fill:#1f4d3c; --on-accent:#ffffff; --brass:#7d5e1f; --danger:#a3262b; --success:#1e6b41;
          --mark:rgba(31,77,60,.12); --mark-active:rgba(31,77,60,.28);
          --paper-shadow:0 1px 2px rgba(16,23,19,.10), 0 14px 34px -12px rgba(16,23,19,.28);
          --foil:#e7cf9a; }
  @media (prefers-color-scheme: dark) {
    :root { --bg:#0b110e; --card:#141c18; --raised:#1f2a24; --desk:#070b09; --ink:#f1f0e8; --muted:#a6afa6; --line:#2f3b34; --control:#6f7b72;
            --accent:#d3b36f; --accent-fill:#d3b36f; --on-accent:#17130a; --brass:#d3b36f; --danger:#f2938c; --success:#7fc29b;
            --mark:rgba(211,179,111,.14); --mark-active:rgba(211,179,111,.32);
            --paper-shadow:0 1px 2px rgba(0,0,0,.5), 0 20px 46px -14px rgba(0,0,0,.85); }
  }
  * { box-sizing:border-box; }
  [hidden] { display:none !important; }
  html { -webkit-text-size-adjust:100%; }
  body { margin:0; background:var(--bg); color:var(--ink); font:16px/1.55 var(--text); -webkit-font-smoothing:antialiased; }
  h1, h2, h3 { font-family:var(--display); font-weight:400; text-wrap:balance; }
  a { color:var(--accent); text-underline-offset:3px; }
  button, input, select, textarea { font:inherit; color:inherit; }
  :focus-visible { outline:2px solid var(--accent); outline-offset:3px; }

  .btn { display:inline-flex; align-items:center; justify-content:center; gap:8px; min-height:44px; padding:9px 18px; border-radius:8px;
         border:1px solid var(--control); background:transparent; color:var(--ink); font-weight:500; text-align:center; text-decoration:none; cursor:pointer;
         transition:background-color .16s, border-color .16s, transform .16s; }
  .btn:hover { background:var(--mark); border-color:var(--accent); }
  .btn:active { transform:translateY(1px); }
  .btn.primary { background:var(--accent-fill); color:var(--on-accent); border-color:var(--accent-fill); font-weight:600; }
  .btn.primary:hover { filter:brightness(1.07); }
  .btn.wide { width:100%; }
  .btn:disabled { opacity:.5; cursor:default; }
  input[type=email], input[type=password], input[type=text], input[type=search], textarea {
         width:100%; min-height:48px; padding:11px 14px; border-radius:8px; border:1px solid var(--control); background:var(--card); }
  textarea { min-height:0; }
  input::placeholder, textarea::placeholder { color:var(--muted); opacity:1; }
  input[type=checkbox] { accent-color:var(--accent); width:18px; height:18px; flex:none; margin:0; }

  /* Sampul kulit: dasar untuk buku di rak dan halaman depan. --leather diisi per buku. */
  .leather { --leather:#1f4035; position:relative; background-color:var(--leather); color:var(--foil); overflow:hidden; }
  .leather::before { content:""; position:absolute; inset:0; pointer-events:none;
         background:linear-gradient(90deg, rgba(0,0,0,.30) 0, rgba(0,0,0,.08) 13px, rgba(255,255,255,.12) 15px, rgba(0,0,0,.24) 17px, transparent 26px),
                    radial-gradient(120% 90% at 78% 8%, rgba(255,255,255,.13), transparent 60%); }
  * { scrollbar-width:thin; scrollbar-color:var(--control) transparent; }
  @media (prefers-reduced-motion: reduce) { *, *::before, *::after { transition:none !important; animation-duration:.01ms !important; scroll-behavior:auto !important; } }
</style>
