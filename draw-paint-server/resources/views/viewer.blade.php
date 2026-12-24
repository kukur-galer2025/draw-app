<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Draw Paint – Lihat catatan</title>
@include('partials.theme')
<style>
  html, body { height:100%; }
  #app { height:100%; display:flex; flex-direction:column; }
  .muted { color:var(--muted); }
  .err { color:var(--danger); margin:0; }
  .err:not(:empty) { margin-top:14px; }
  .icon { width:20px; height:20px; flex:none; fill:none; stroke:currentColor; stroke-width:1.6; stroke-linecap:round; stroke-linejoin:round; }
  .btn.small { min-height:36px; padding:5px 12px; font-size:14px; }
  .btn.quiet { border-color:transparent; }
  .btn[aria-pressed="true"] { background:var(--mark-active); border-color:var(--accent); }
  .btn.danger { color:var(--danger); }
  .btn.danger:hover { border-color:var(--danger); }

  header { flex:none; z-index:5; display:flex; align-items:center; gap:14px; min-height:64px; padding:8px 20px; background:var(--bg); border-bottom:1px solid var(--line); }
  header .title { flex:1; min-width:0; font:400 21px/1.3 var(--display); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  header a.title { color:inherit; text-decoration:none; }
  .live { display:inline-flex; align-items:center; gap:7px; font-size:14px; color:var(--muted); white-space:nowrap; }
  .live::before { content:""; width:8px; height:8px; border-radius:50%; border:1.5px solid currentColor; }
  .live.on { color:var(--success); }
  .live.on::before { background:currentColor; }

  /* Masuk */
  .gate { flex:1; min-height:0; overflow:auto; display:grid; grid-template-columns:minmax(300px, 5fr) 7fr; }
  .gate > .leather { display:flex; align-items:flex-end; padding:clamp(24px, 4vw, 56px); padding-left:clamp(48px, 7vw, 96px); }
  .gate > .leather span { position:relative; font:400 clamp(34px, 4.4vw, 60px)/1.05 var(--display); }
  .gate .form { width:100%; max-width:400px; margin:auto; padding:32px 24px; }
  .gate h1 { font-size:36px; line-height:1.15; margin:0 0 10px; }
  .gate p { margin:0 0 6px; }
  .switch { display:flex; gap:26px; margin:24px 0 4px; border-bottom:1px solid var(--line); }
  .switch button { padding:10px 0 11px; margin-bottom:-1px; border:0; border-bottom:2px solid transparent; background:none; color:var(--muted); font-weight:500; cursor:pointer; }
  .switch button[aria-pressed="true"] { color:var(--ink); border-color:var(--accent); }
  label.field { display:block; margin-top:18px; font-weight:500; }
  label.field input { margin-top:6px; font-weight:400; }
  .secret { position:relative; }
  .secret input { padding-right:96px; }
  .secret button { position:absolute; right:5px; bottom:5px; min-height:38px; padding:0 12px; border:0; border-radius:6px; background:none; color:var(--accent); font-size:14px; font-weight:600; cursor:pointer; }
  .secret button:hover { background:var(--mark); }
  .gate .btn.primary { width:100%; margin-top:24px; min-height:50px; }

  .center { flex:1; display:grid; place-items:center; padding:24px; text-align:center; }
  .center h1 { font-size:32px; margin:0 0 8px; }
  .center .btn { margin-top:22px; }

  /* Rak buku */
  .shelf { flex:1; min-height:0; overflow:auto; }
  .shelf-in { max-width:1180px; margin:0 auto; padding:clamp(28px, 5vw, 60px) clamp(20px, 4vw, 44px) 72px; }
  .shelf h1 { font-size:clamp(34px, 4.6vw, 54px); line-height:1.08; margin:0 0 6px; }
  .shelf .count { margin:0 0 clamp(26px, 4vw, 46px); }
  .grid { display:grid; grid-template-columns:repeat(auto-fill, minmax(176px, 1fr)); gap:40px 30px; }
  .book { display:block; color:var(--ink); text-decoration:none; }
  .cover { display:flex; flex-direction:column; justify-content:space-between; aspect-ratio:3/4; padding:20px 18px 18px 34px; border-radius:3px 9px 9px 3px;
           box-shadow:3px 3px 0 -1px #f1eee2, 4px 4px 0 -1px rgba(16,23,19,.35), var(--paper-shadow); transition:transform .28s cubic-bezier(.2,.8,.3,1); transform-origin:left center; }
  .book:hover .cover { transform:translateY(-6px); }
  .book:focus-visible { outline-offset:8px; border-radius:4px; }
  .cover b { position:relative; font:400 23px/1.18 var(--display); overflow-wrap:anywhere; display:-webkit-box; -webkit-box-orient:vertical; -webkit-line-clamp:5; overflow:hidden; }
  .cover i { position:relative; width:34px; height:1px; background:currentColor; opacity:.75; }
  .book .meta { display:block; margin-top:15px; font-size:14px; line-height:1.45; color:var(--muted); }
  .book .meta strong { display:block; color:var(--ink); font-weight:600; font-size:15px; }

  /* Penampil buku */
  .viewer { flex:1; min-height:0; display:grid; grid-template-columns:312px 1fr; }
  aside { overflow:auto; padding:18px 18px 40px; border-right:1px solid var(--line); background:var(--bg); }
  aside h2 { font-size:20px; line-height:1.3; margin:30px 0 10px; }
  aside input[type=search] { min-height:44px; }
  aside > p, .hint { margin:6px 0; font-size:14px; }
  .h2row { display:flex; align-items:baseline; justify-content:space-between; gap:10px; }
  .item { display:block; width:100%; text-align:left; padding:9px 12px; margin:0 -12px; width:calc(100% + 24px); border-radius:8px; border:0; background:transparent; cursor:pointer; color:var(--ink); overflow-wrap:anywhere; }
  .item:hover, .item[aria-current="true"] { background:var(--mark); }
  .item.sub { padding-left:28px; }
  .item small, .seg small { color:var(--muted); font-variant-numeric:tabular-nums; }
  .item.comment { position:relative; padding-left:30px; }
  .item.comment .dot { position:absolute; left:11px; top:15px; }
  .item.comment .meta { display:block; color:var(--accent); }
  .item.who:disabled { cursor:default; opacity:.75; }
  .toggle { display:flex; gap:10px; align-items:flex-start; font-size:14px; line-height:1.4; margin:12px 0; cursor:pointer; }
  .dot { display:inline-block; width:10px; height:10px; border-radius:50%; }
  .thumbs { display:grid; grid-template-columns:repeat(3, 1fr); gap:14px 12px; }
  .thumb { padding:0; border:0; background:none; color:var(--muted); font-size:13px; font-variant-numeric:tabular-nums; cursor:pointer; text-align:center; }
  .thumb .leaf { display:block; aspect-ratio:1/1.3; margin-bottom:6px; background:#fff center top/cover no-repeat; border-radius:2px; box-shadow:0 0 0 1px var(--line); transition:box-shadow .16s; }
  .thumb:hover .leaf { box-shadow:0 0 0 2px var(--control); }
  .thumb[aria-current="true"] { color:var(--ink); font-weight:600; }
  .thumb[aria-current="true"] .leaf { box-shadow:0 0 0 2px var(--accent); }
  .thumb .dots { display:inline-flex; gap:2px; margin-left:5px; }
  .thumb .dots .dot { width:7px; height:7px; }

  .desk { position:relative; min-width:0; min-height:0; background:var(--desk); }
  main.pages { height:100%; overflow:auto; padding:34px 28px 110px; outline:none; }
  .page { position:relative; margin:0 auto 46px; background:#fff; border-radius:1px; box-shadow:var(--paper-shadow); scroll-margin-top:24px; }
  .page img { display:block; width:100%; height:auto; }
  .page .none { display:grid; place-items:center; aspect-ratio:1/1.414; padding:24px; text-align:center; color:#525e56; }
  .page .num { position:absolute; left:0; right:0; bottom:-29px; font-size:13px; text-align:center; color:var(--muted); }
  .mark { position:absolute; border-radius:4px; cursor:pointer; border:0; padding:0; background:transparent; }
  .page.marks .mark { background:rgba(31,77,60,.12); }
  .mark.active { background:rgba(31,77,60,.28) !important; outline:2px solid #1f4d3c; }
  .link { position:absolute; border:0; padding:0; background:transparent; border-bottom:2px solid #1f4d3c; cursor:pointer; pointer-events:auto; }
  .link:hover { background:rgba(31,77,60,.12); }
  .hit { position:absolute; border-radius:4px; background:rgba(168,131,59,.35); outline:2px solid #7d5e1f; pointer-events:none; animation:hitfade 4s ease-out forwards; }
  @keyframes hitfade { 0%, 70% { opacity:1; } 100% { opacity:0; } }
  main.pages.placing .page { cursor:crosshair; }
  .pin { position:absolute; transform:translate(-50%, -50%); min-width:32px; height:32px; padding:0 7px; border-radius:16px 16px 16px 3px; border:2px solid #fff;
         background:#1f4d3c; color:#fff; font-size:13px; font-weight:600; cursor:pointer; pointer-events:auto; box-shadow:0 2px 8px rgba(16,23,19,.35); }
  .pin.done { background:#6f7b72; }
  .zoom { position:absolute; left:50%; bottom:22px; transform:translateX(-50%); display:flex; align-items:center; gap:2px; padding:5px; border-radius:12px;
          background:var(--card); border:1px solid var(--line); box-shadow:var(--paper-shadow); }
  .zoom .btn { min-width:44px; padding:6px 10px; }
  .zoom span { min-width:52px; text-align:center; font-size:14px; font-variant-numeric:tabular-nums; }

  .player { position:sticky; bottom:0; padding:12px; margin-top:12px; background:var(--card); border:1px solid var(--line); border-radius:10px; }
  .player audio { width:100%; margin-top:8px; }
  .tlist, .results { max-height:300px; overflow:auto; margin-top:8px; padding:0 12px; margin-inline:-12px; }
  .seg { display:block; flex:1; text-align:left; padding:7px 10px; border:0; border-radius:8px; background:transparent; cursor:pointer; }
  .seg:hover, .seg.active { background:var(--mark); }
  .seg.active { background:var(--mark-active); }
  .segrow { display:flex; gap:4px; align-items:flex-start; }
  .segrow .btn { flex:none; }

  .dlg { width:min(520px, calc(100% - 32px)); border:1px solid var(--line); border-radius:12px; background:var(--card); color:var(--ink); padding:26px; box-shadow:var(--paper-shadow); }
  .dlg::backdrop { background:rgba(7,11,9,.62); }
  .dlg h3 { margin:0 0 16px; font-size:25px; line-height:1.25; }
  .dlg .thread { max-height:46vh; overflow:auto; margin-bottom:14px; }
  .dlg .entry { padding:14px 0; border-top:1px solid var(--line); }
  .dlg .entry p { margin:6px 0 10px; white-space:pre-wrap; overflow-wrap:anywhere; }
  .dlg .who { display:flex; gap:9px; align-items:center; }
  .dlg .who small { margin-left:auto; }
  .row { display:flex; gap:8px; justify-content:flex-end; flex-wrap:wrap; margin-top:16px; }
  .row.left { justify-content:flex-start; margin-top:0; }

  .menu { display:none; }
  @media (max-width: 860px) {
    header { padding:8px 12px; gap:8px; min-height:60px; }
    header .title { font-size:19px; }
    .gate { grid-template-columns:1fr; grid-template-rows:auto 1fr; }
    .gate > .leather { padding:26px 24px 22px 44px; }
    .gate > .leather span { font-size:28px; }
    .gate .form { margin:0 auto; }
    .grid { grid-template-columns:repeat(2, 1fr); gap:30px 20px; }
    .cover { padding:16px 12px 14px 26px; }
    .cover b { font-size:19px; }
    .menu { display:inline-flex; }
    .viewer { position:relative; grid-template-columns:1fr; }
    aside { position:absolute; inset:0 auto 0 0; z-index:4; width:min(340px, 88vw); box-shadow:var(--paper-shadow); visibility:hidden; transform:translateX(-102%); transition:transform .22s ease-out, visibility .22s; }
    .viewer.open aside { visibility:visible; transform:none; }
    .veil { display:none; }
    .viewer.open .veil { display:block; position:absolute; inset:0; z-index:3; border:0; background:rgba(7,11,9,.55); }
    main.pages { padding:18px 12px 100px; }
    .live span { display:none; }
  }
  @media (min-width: 861px) { .veil { display:none; } }
</style>
</head>
<body>
<div id="app" aria-live="polite"></div>
<noscript><p style="padding:24px">Penampil ini butuh JavaScript.</p></noscript>
<script>window.DRAWPAINT = { api: @json(url('/api/v1')) };</script>
<script src="{{ asset('viewer.js') }}?v={{ filemtime(public_path('viewer.js')) }}" defer></script>
</body>
</html>
