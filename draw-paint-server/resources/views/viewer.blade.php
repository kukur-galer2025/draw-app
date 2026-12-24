<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Draw Paint – Lihat catatan</title>
<style>
  /* Token sama dengan layout.blade.php dan aplikasi Android (ui/Tokens.kt). */
  :root { color-scheme: light dark;
          --bg:#f1f1f9; --card:#ffffff; --ink:#0d0d12; --muted:#5d5d66; --line:#d6d6e0; --control:#73737d;
          --accent:#4f46e5; --accent-fill:#4f46e5; --on-accent:#ffffff; --danger:#af0b24; --success:#007330;
          --mark:rgba(79,70,229,.18); --mark-active:rgba(79,70,229,.38); --paper-shadow:0 1px 4px rgba(13,13,18,.18); }
  @media (prefers-color-scheme: dark) {
    :root { --bg:#0d0d12; --card:#1f1e25; --ink:#f1f1f9; --muted:#a3a3ad; --line:#47474f; --control:#73737d;
            --accent:#8790ff; --accent-fill:#8790ff; --on-accent:#0d0d12; --danger:#ff8c89; --success:#55bd78;
            --mark:rgba(135,144,255,.22); --mark-active:rgba(135,144,255,.45); --paper-shadow:0 1px 6px rgba(0,0,0,.6); }
  }
  * { box-sizing:border-box; }
  [hidden] { display:none !important; }
  html, body { margin:0; height:100%; }
  #app { height:100%; }
  body { background:var(--bg); color:var(--ink); font:15px/1.5 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
  a { color:var(--accent); }
  :focus-visible { outline:2px solid var(--accent); outline-offset:2px; }
  .muted { color:var(--muted); }
  .err { color:var(--danger); }
  .ok { color:var(--success); }

  header { position:sticky; top:0; z-index:5; display:flex; align-items:center; gap:12px; padding:10px 16px;
           background:var(--card); border-bottom:1px solid var(--line); }
  header .title { font-weight:600; flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .btn { display:inline-flex; align-items:center; justify-content:center; gap:6px; padding:8px 14px; border-radius:10px;
         border:1px solid var(--control); background:transparent; color:var(--ink); cursor:pointer; text-decoration:none; }
  .btn.primary { background:var(--accent-fill); color:var(--on-accent); border-color:var(--accent-fill); font-weight:600; }
  .btn.small { padding:4px 10px; font-size:14px; }
  .btn[aria-pressed="true"] { background:var(--mark-active); }
  .btn:disabled { opacity:.5; cursor:default; }

  .center { min-height:calc(100% - 60px); display:grid; place-items:center; padding:24px; }
  .card { width:100%; max-width:420px; background:var(--card); border:1px solid var(--line); border-radius:20px; padding:28px; }
  .card h1 { font-size:22px; margin:0 0 6px; }
  .card p { margin:0 0 14px; }
  label { display:block; margin-top:12px; font-size:14px; }
  input[type=email], input[type=password], input[type=text] { width:100%; padding:11px 13px; border-radius:10px;
         border:1px solid var(--control); background:transparent; margin-top:4px; }
  .card .btn.primary { width:100%; margin-top:18px; padding:12px; }
  .tabs { display:flex; gap:6px; margin-bottom:12px; }

  .list { max-width:960px; margin:0 auto; padding:20px 16px; }
  .grid { display:grid; grid-template-columns:repeat(auto-fill, minmax(220px, 1fr)); gap:12px; }
  .book { display:block; padding:16px; border-radius:14px; background:var(--card); border:1px solid var(--line); color:var(--ink); text-decoration:none; }
  .book:hover { border-color:var(--accent); }
  .book b { display:block; margin-bottom:4px; }

  .viewer { display:grid; grid-template-columns:280px 1fr; height:calc(100% - 57px); }
  aside { overflow:auto; border-right:1px solid var(--line); background:var(--card); padding:12px; }
  aside h2 { font-size:13px; text-transform:uppercase; letter-spacing:.04em; color:var(--muted); margin:16px 4px 6px; }
  aside h2:first-child { margin-top:4px; }
  .item { display:block; width:100%; text-align:left; padding:7px 10px; border-radius:8px; border:0; background:transparent; cursor:pointer; color:var(--ink); }
  .item:hover, .item[aria-current="true"] { background:var(--mark); }
  .item.sub { padding-left:24px; }
  .item small { color:var(--muted); }
  main.pages { overflow:auto; padding:20px; }
  .page { position:relative; margin:0 auto 20px; background:#fff; box-shadow:var(--paper-shadow); }
  .page img { display:block; width:100%; height:auto; }
  .page .none { display:grid; place-items:center; aspect-ratio:1/1.414; padding:24px; text-align:center; color:#5d5d66; }
  .page .num { position:absolute; left:0; bottom:-18px; font-size:12px; color:var(--muted); }
  .mark { position:absolute; border-radius:4px; cursor:pointer; border:0; padding:0; background:transparent; }
  .page.marks .mark { background:var(--mark); }
  .link { position:absolute; border:0; padding:0; background:transparent; border-bottom:2px solid var(--accent); cursor:pointer; pointer-events:auto; }
  .link:hover { background:var(--mark); }
  .mark.active { background:var(--mark-active) !important; outline:2px solid var(--accent); }
  .toolbar { display:flex; gap:6px; align-items:center; }
  .player { position:sticky; bottom:0; display:flex; gap:10px; align-items:center; padding:10px 12px; margin-top:12px;
            background:var(--card); border:1px solid var(--line); border-radius:12px; }
  .player audio { width:100%; }
  .toggle { display:flex; gap:8px; align-items:center; font-size:14px; margin:8px 4px; }
  button, input, select, textarea { font:inherit; color:inherit; }
  textarea, input[type=search] { width:100%; padding:9px 11px; border-radius:10px; border:1px solid var(--control); background:transparent; }
  .hint { margin:6px 4px; font-size:13px; }
  main.pages.placing .page { cursor:crosshair; }
  .pin { position:absolute; transform:translate(-50%, -50%); min-width:30px; height:30px; padding:0 6px; border-radius:15px 15px 15px 4px;
         border:2px solid var(--card); background:var(--accent-fill); color:var(--on-accent); font-size:13px; font-weight:600;
         cursor:pointer; pointer-events:auto; box-shadow:var(--paper-shadow); }
  .pin.done { background:var(--control); }
  .item.comment { position:relative; padding-left:26px; }
  .item.comment .dot { position:absolute; left:9px; top:13px; }
  .item.comment .meta { display:block; color:var(--accent); }
  .dot { display:inline-block; width:10px; height:10px; border-radius:50%; }
  .transcript { margin-top:8px; }
  .tlist { max-height:260px; overflow:auto; margin-top:6px; }
  .seg { display:block; width:100%; text-align:left; padding:6px 8px; border:0; border-radius:8px; background:transparent; cursor:pointer; }
  .seg small { color:var(--accent); font-variant-numeric:tabular-nums; }
  .segrow { display:flex; gap:4px; align-items:flex-start; }
  .segrow .seg { flex:1; }
  .segrow .btn { flex:none; margin-top:3px; }
  .h2row { display:flex; align-items:center; justify-content:space-between; gap:8px; }
  .h2row h2 { margin-top:16px; }
  aside input[type=search] { margin:0 0 6px; }
  .results { max-height:300px; overflow:auto; }
  .hit { position:absolute; border-radius:4px; background:var(--mark-active); outline:2px solid var(--accent); pointer-events:none; animation:hitfade 4s ease-out forwards; }
  @keyframes hitfade { 0%, 70% { opacity:1; } 100% { opacity:0; } }
  .item.who:disabled { cursor:default; opacity:.75; }
  .btn .dots { display:inline-flex; gap:2px; margin-left:4px; }
  .btn .dots .dot { width:7px; height:7px; }
  .live { font-size:13px; color:var(--muted); white-space:nowrap; margin-right:6px; }
  .live.on { color:var(--success); }
  .seg:hover, .seg.active { background:var(--mark); }
  .seg.active { outline:2px solid var(--accent); }
  .dlg { width:min(520px, calc(100% - 32px)); border:1px solid var(--line); border-radius:16px; background:var(--card); color:var(--ink); padding:20px; }
  .dlg::backdrop { background:rgba(13,13,18,.5); }
  .dlg h3 { margin:0 0 12px; font-size:17px; }
  .dlg .thread { max-height:46vh; overflow:auto; display:grid; gap:8px; margin-bottom:10px; }
  .dlg .entry { padding:10px 12px; border-radius:10px; border:1px solid var(--line); }
  .dlg .entry p { margin:6px 0; white-space:pre-wrap; overflow-wrap:anywhere; }
  .dlg .who { display:flex; gap:8px; align-items:center; }
  .dlg .who small { margin-left:auto; }
  .row { display:flex; gap:8px; justify-content:flex-end; flex-wrap:wrap; margin-top:10px; }
  .row.left { justify-content:flex-start; margin-top:0; }
  .btn.danger { color:var(--danger); border-color:var(--danger); }
  @media (max-width: 760px) {
    .viewer { grid-template-columns:1fr; grid-template-rows:auto 1fr; }
    aside { max-height:38vh; border-right:0; border-bottom:1px solid var(--line); }
    main.pages { padding:12px; }
  }
</style>
</head>
<body>
<div id="app" aria-live="polite"></div>
<noscript><p style="padding:24px">Penampil ini butuh JavaScript.</p></noscript>
<script>window.DRAWPAINT = { api: @json(url('/api/v1')) };</script>
<script src="{{ asset('viewer.js') }}?v={{ filemtime(public_path('viewer.js')) }}" defer></script>
</body>
</html>
