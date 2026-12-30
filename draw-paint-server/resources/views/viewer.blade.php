<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Prima-Notes</title>
@include('partials.theme')
<style>
  html, body { height:100%; }
  #app { height:100%; display:flex; flex-direction:column; }
  .muted { color:var(--muted); }
  .err { color:var(--danger); margin:0; }
  .err:not(:empty) { margin-top:14px; }
  .icon { width:20px; height:20px; flex:none; fill:none; stroke:currentColor; stroke-width:1.7; stroke-linecap:round; stroke-linejoin:round; }
  .btn.small { min-height:36px; padding:5px 12px; font-size:14px; border-radius:11px; }
  .btn.quiet { border-color:transparent; background:transparent; }
  .btn.quiet:hover { background:var(--raised); }
  .btn.icon-btn { width:44px; padding:0; }
  .btn[aria-pressed="true"] { background:var(--mark-active); border-color:var(--accent); }
  .btn.danger { color:var(--danger); }
  .avatar { display:inline-grid; place-items:center; flex:none; width:34px; height:34px; border-radius:50%; font-size:13px; font-weight:700; line-height:1; }
  .avatar.small { width:28px; height:28px; font-size:11px; }

  .bar { flex:none; position:relative; z-index:6; display:flex; align-items:center; gap:6px; min-height:64px; padding:8px 20px; background:var(--card); border-bottom:1px solid var(--line); }
  .bar .title { flex:1; min-width:0; font-size:17px; font-weight:700; letter-spacing:-.01em; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .bar .me { display:grid; place-items:center; width:44px; height:44px; border-radius:50%; text-decoration:none; }
  .live { display:inline-flex; align-items:center; gap:7px; padding:0 10px; font-size:14px; color:var(--muted); white-space:nowrap; }
  .live::before { content:""; width:8px; height:8px; border-radius:50%; border:1.5px solid currentColor; }
  .live.on { color:var(--success); }
  .live.on::before { background:currentColor; }
  .people { display:flex; align-items:center; }
  .person { position:relative; padding:3px; border:0; background:none; cursor:pointer; border-radius:50%; margin-left:-6px; }
  .person .avatar { box-shadow:0 0 0 2px var(--card); }
  .person small { position:absolute; right:-2px; bottom:-2px; min-width:18px; padding:1px 4px; border-radius:9px; background:var(--ink); color:var(--bg); font-size:11px; line-height:16px; font-weight:600; text-align:center; font-variant-numeric:tabular-nums; }
  .more { margin-left:4px; font-size:14px; color:var(--muted); }

  .bell { position:relative; }
  .bell > .btn { position:relative; }
  .badge { position:absolute; top:3px; right:2px; min-width:18px; padding:0 5px; border-radius:9px; background:#c93445; color:#fff; font-size:11px; font-weight:700; line-height:18px; text-align:center; }
  .panel { position:absolute; right:0; top:calc(100% + 8px); z-index:20; width:min(400px, calc(100vw - 24px)); max-height:min(560px, 75vh); overflow:auto; padding:8px; border:1px solid var(--line); border-radius:18px; background:var(--card); box-shadow:var(--shadow-2); }
  .panel-head { display:flex; align-items:center; justify-content:space-between; min-height:44px; padding:0 4px 0 10px; }
  .panel-head h2 { margin:0; font-size:16px; }
  .panel .empty { margin:0; padding:10px 10px 18px; color:var(--muted); font-size:15px; }
  .alert { position:relative; display:flex; gap:12px; padding:11px 10px; border-radius:12px; color:var(--ink); font-size:15px; line-height:1.45; text-decoration:none; }
  .alert:hover { background:var(--raised); }
  .alert > span:last-child { flex:1; min-width:0; }
  .alert b { font-weight:600; }
  .alert .quote { display:-webkit-box; -webkit-box-orient:vertical; -webkit-line-clamp:2; overflow:hidden; color:var(--muted); overflow-wrap:anywhere; }
  .alert small { color:var(--muted); font-size:13px; }
  .alert.unread { background:var(--mark); }
  .alert.unread::after { content:""; flex:none; align-self:center; width:9px; height:9px; border-radius:50%; background:var(--accent); }

  /* Masuk */
  .gate { flex:1; min-height:0; overflow:auto; display:grid; padding:40px 24px; }
  .gate .form { width:100%; max-width:420px; margin:auto; padding:clamp(26px, 5vw, 40px); border:1px solid var(--line); border-radius:24px; background:var(--card); box-shadow:var(--shadow-1); }
  .gate h1 { font-size:25px; line-height:1.25; margin:28px 0 6px; }
  .gate p { margin:0; }
  .switch, .seg-tabs { display:flex; gap:3px; padding:4px; border-radius:14px; background:var(--raised); }
  .switch { margin:24px 0 2px; }
  .switch button, .seg-tabs button { flex:1; min-height:38px; padding:6px 14px; border:0; border-radius:10px; background:none; color:var(--muted); font-size:15px; font-weight:600; white-space:nowrap; cursor:pointer; }
  .switch button[aria-pressed="true"], .seg-tabs button[aria-pressed="true"] { background:var(--card); color:var(--accent-strong); box-shadow:var(--shadow-1); }
  .seg-tabs small { margin-left:7px; color:var(--muted); font-size:13px; font-variant-numeric:tabular-nums; }
  .secret { position:relative; }
  .secret input { padding-right:84px; }
  .reveal { position:absolute; right:5px; bottom:5px; min-height:36px; padding:0 12px; border:0; border-radius:10px; background:none; color:var(--accent); font-size:14px; font-weight:600; cursor:pointer; }
  .reveal:hover { background:var(--mark); }
  .gate .btn.primary { width:100%; margin-top:24px; min-height:48px; }
  .gate .under { display:flex; justify-content:center; gap:6px; margin-top:12px; }
  .gate .under .btn { color:var(--accent); }
  .google { margin-top:24px; }
  .google.away { display:none; }
  /* Tombolnya bingkai dari Google; color-scheme terang mencegah latar putih di sekitarnya pada mode gelap. */
  .google-spot { display:grid; justify-content:center; min-height:44px; color-scheme:light; }
  .google .or { display:flex; align-items:center; gap:14px; margin:20px 0 0; color:var(--muted); font-size:14px; }
  .google .or::before, .google .or::after { content:""; flex:1; height:1px; background:var(--line); }
  .google + form .switch { margin-top:20px; }

  .center { flex:1; display:grid; place-items:center; padding:24px; text-align:center; }
  .center h1 { font-size:25px; margin:0 0 8px; }
  .center .btn { margin-top:22px; }

  /* Rak buku */
  .shelf { flex:1; min-height:0; overflow:auto; }
  .shelf-in { max-width:1240px; margin:0 auto; padding:clamp(24px, 4vw, 44px) clamp(20px, 4vw, 40px) 80px; }
  .shelf-top { display:flex; flex-wrap:wrap; align-items:center; gap:14px 16px; margin-bottom:32px; }
  .shelf-top h1 { margin:0 auto 0 0; font-size:28px; line-height:1.2; letter-spacing:-.028em; }
  .shelf-top input { width:260px; min-height:44px; }
  .grid { display:grid; grid-template-columns:repeat(auto-fill, minmax(172px, 1fr)); gap:32px 28px; }
  .book { display:block; min-width:0; color:var(--ink); text-decoration:none; }
  /* Sampul: bentuk dan motifnya digambar di viewer.js (coverArt), ukurannya mengikuti lebar sampul seperti di aplikasi. */
  .cover { position:relative; display:block; aspect-ratio:3/4; container-type:inline-size; filter:drop-shadow(0 1px 2px rgba(25,26,30,.16)) drop-shadow(0 5px 8px rgba(25,26,30,.10)); transition:filter .18s, transform .18s; }
  .book:hover .cover { transform:translateY(-3px); filter:drop-shadow(0 2px 3px rgba(25,26,30,.16)) drop-shadow(0 12px 14px rgba(25,26,30,.16)); }
  .cover svg { position:absolute; inset:0; width:100%; height:100%; }
  .book:focus-visible { outline-offset:6px; border-radius:6px; }
  .cover .plate { position:absolute; left:16cqw; top:17cqw; width:60cqw; height:37cqw; padding:4cqw; border-radius:2.5cqw; background:#fbfaf7; box-shadow:0 1px 2px rgba(0,0,0,.18); }
  .cover .plate b { font-weight:700; font-size:7.5cqw; line-height:1.25; overflow-wrap:anywhere; display:-webkit-box; -webkit-box-orient:vertical; -webkit-line-clamp:3; overflow:hidden; }
  .cover .leaf { position:absolute; inset:0 1.8cqw 1.8cqw 8.9cqw; overflow:hidden; border-radius:0 5.8cqw 5.8cqw 0; background:#fff; }
  .cover .leaf img { display:block; width:100%; height:100%; object-fit:cover; object-position:top; }
  .book .meta { display:block; margin-top:13px; font-size:14px; line-height:1.5; color:var(--muted); }
  .book .meta strong { display:block; color:var(--ink); font-weight:700; font-size:15px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .book .from { display:block; }
  .blank { max-width:460px; margin:min(12vh, 110px) auto 0; text-align:center; }
  .blank .icon { width:44px; height:44px; stroke-width:1.2; color:var(--accent); }
  .blank h2 { margin:14px 0 6px; font-size:21px; }
  .blank p { margin:0 0 22px; }

  /* Akun */
  .account { max-width:560px; margin:0 auto; padding:24px 20px 80px; }
  .to-shelf { margin-left:-12px; padding-left:6px; }
  .who-am-i { display:flex; align-items:center; gap:16px; margin:18px 0 28px; }
  .who-am-i .avatar { width:60px; height:60px; font-size:21px; }
  .who-am-i h1 { margin:0; font-size:24px; line-height:1.25; overflow-wrap:anywhere; }
  .who-am-i p { margin:0; overflow-wrap:anywhere; }
  .account section { padding:22px 24px 24px; margin-bottom:16px; border:1px solid var(--line); border-radius:20px; background:var(--card); }
  .account h2 { margin:0; font-size:17px; }
  .account section > .btn { margin-top:14px; }
  .account form > p.muted { margin:8px 0 0; }
  .account form .btn[type=submit] { margin-top:20px; }
  .result { margin:0; }
  .result:not(:empty) { margin-top:14px; }
  .good { color:var(--success); }

  /* Penampil buku */
  .viewer { flex:1; min-height:0; display:grid; grid-template-columns:328px 1fr; }
  aside { min-height:0; display:flex; flex-direction:column; border-right:1px solid var(--line); background:var(--card); }
  .side-top { flex:none; padding:14px 16px 0; border-bottom:1px solid var(--line); }
  .side-top input { min-height:42px; }
  .tabs { display:flex; margin:8px -6px 0; }
  .tabs button { position:relative; flex:1; display:flex; flex-direction:column; align-items:center; gap:3px; padding:8px 2px 10px; border:0; background:none; color:var(--muted); font-size:13px; font-weight:600; cursor:pointer; }
  .tabs button:hover { color:var(--ink); }
  .tabs button[aria-selected="true"] { color:var(--accent); }
  .tabs button[aria-selected="true"]::after { content:""; position:absolute; left:10px; right:10px; bottom:-1px; height:2px; border-radius:2px; background:var(--accent); }
  .tabs small:not(:empty) { position:absolute; top:4px; left:calc(50% + 8px); min-width:17px; padding:0 4px; border-radius:9px; background:var(--accent-fill); color:var(--on-accent); font-size:11px; line-height:17px; }
  .panels, .results { flex:1; min-height:0; overflow:auto; padding:16px; }
  aside.searching .panels, aside:not(.searching) .results { display:none; }
  .hint { margin:4px 0; font-size:15px; }
  .h2row { display:flex; align-items:center; justify-content:space-between; gap:10px; margin:22px 0 10px; }
  .h2row h3 { margin:0; font-size:16px; }
  .item { display:block; width:100%; min-height:44px; margin-bottom:2px; padding:9px 11px; border:0; border-radius:12px; background:transparent; text-align:left; font-size:15px; line-height:1.45; cursor:pointer; overflow-wrap:anywhere; }
  .item:hover { background:var(--raised); }
  .item[aria-current="true"] { background:var(--mark-active); }
  .item.sub { padding-left:28px; }
  .item .line { display:block; }
  .item small, .seg small { color:var(--muted); font-size:13px; font-variant-numeric:tabular-nums; }
  .item.comment { display:grid; grid-template-columns:28px 1fr; column-gap:11px; padding-block:11px; }
  .item.comment > :not(.avatar) { grid-column:2; }
  .item.comment .avatar { grid-row:1 / span 2; }
  .item.comment b { font-weight:600; }
  .item.comment .body { display:-webkit-box; -webkit-box-orient:vertical; -webkit-line-clamp:3; overflow:hidden; }
  .item.comment .meta { color:var(--accent); font-weight:600; }
  .at-name { color:var(--accent); font-weight:600; }
  .toggle { display:flex; gap:10px; align-items:flex-start; padding:0 11px; margin:14px 0; font-size:14px; line-height:1.45; cursor:pointer; }
  .thumbs { display:grid; grid-template-columns:repeat(2, 1fr); align-items:end; gap:18px 16px; padding:4px; }
  .thumb { padding:0; border:0; background:none; color:var(--muted); font-size:13px; font-variant-numeric:tabular-nums; cursor:pointer; text-align:center; }
  .thumb .leaf { display:block; aspect-ratio:1/1.3; margin-bottom:7px; background:#fff; border-radius:6px; box-shadow:0 0 0 1px var(--line), var(--shadow-1); transition:box-shadow .14s; }
  .thumb .leaf > * { display:block; width:100%; height:100%; object-fit:cover; object-position:top; border-radius:inherit; }
  .thumb:hover .leaf { box-shadow:0 0 0 2px var(--control); }
  .thumb[aria-current="true"] { color:var(--ink); font-weight:600; }
  .thumb[aria-current="true"] .leaf { box-shadow:0 0 0 2.5px var(--accent); }
  .thumb .dots { display:inline-flex; gap:2px; margin-left:5px; }
  .dot { display:inline-block; width:8px; height:8px; border-radius:50%; }

  .desk { position:relative; min-width:0; min-height:0; display:flex; flex-direction:column; background:var(--desk); }
  main.pages { flex:1; min-height:0; overflow:auto; padding:32px 28px 100px; outline:none; }
  .page { position:relative; margin:0 auto 44px; background:#fff; border-radius:4px; box-shadow:var(--shadow-1), 0 14px 30px -18px rgba(25,26,30,.35); scroll-margin-top:24px; }
  .page img { display:block; width:100%; height:auto; border-radius:4px; }
  .page .none { display:grid; place-items:center; aspect-ratio:1/1.414; padding:24px; text-align:center; color:#636874; }
  .page .num { position:absolute; left:0; right:0; bottom:-29px; font-size:13px; text-align:center; color:var(--muted); }
  .mark { position:absolute; border-radius:4px; cursor:pointer; border:0; padding:0; background:transparent; }
  /* Tanda di atas halaman selalu memakai warna terang, karena kertasnya tidak ikut tema gelap. */
  .page.marks .mark { background:rgba(88,86,214,.12); }
  .word { position:absolute; border-radius:6px; background:rgba(88,86,214,.22); mix-blend-mode:multiply; pointer-events:none; }
  .page.dark .word { background:rgba(124,122,240,.38); mix-blend-mode:normal; }
  .link { position:absolute; border:0; padding:0; background:transparent; border-bottom:2px solid #5856d6; cursor:pointer; pointer-events:auto; }
  .link:hover { background:rgba(88,86,214,.12); }
  .word.hit { background:rgba(88,86,214,.3); animation:hitfade 4s ease-out forwards; }
  @keyframes hitfade { 0%, 70% { opacity:1; } 100% { opacity:0; } }
  main.pages.placing .page { cursor:crosshair; }
  .place-hint { position:absolute; z-index:3; top:16px; left:50%; transform:translateX(-50%); display:flex; align-items:center; gap:14px; width:max-content; max-width:calc(100% - 24px); padding:8px 8px 8px 18px; border:1px solid var(--line); border-radius:18px; background:var(--card); box-shadow:var(--shadow-2); font-size:15px; }
  .pin { position:absolute; transform:translate(-50%, -50%); min-width:32px; height:32px; padding:0 7px; border-radius:16px 16px 16px 4px; border:2px solid #fff;
         background:#5856d6; color:#fff; font-size:13px; font-weight:700; cursor:pointer; pointer-events:auto; box-shadow:0 2px 8px rgba(25,26,30,.3); }
  .pin.done { background:#686d79; }
  .zoom { position:absolute; left:50%; bottom:20px; transform:translateX(-50%); display:flex; align-items:center; gap:2px; padding:4px; border-radius:17px; background:var(--card); border:1px solid var(--line); box-shadow:var(--shadow-2); white-space:nowrap; }
  .desk:has(.player:not([hidden])) .zoom { bottom:96px; }
  .zoom .btn { min-width:40px; min-height:40px; padding:6px 10px; }
  .zoom > span { min-width:50px; text-align:center; font-size:14px; font-variant-numeric:tabular-nums; }
  .zoom .sep { min-width:1px; width:1px; height:22px; margin:0 4px; background:var(--line); }
  .zoom .at { padding-right:10px; color:var(--muted); }

  .player { flex:none; display:flex; align-items:center; gap:12px; min-height:76px; padding:10px 16px; border-top:1px solid var(--line); background:var(--card); }
  .player .now { flex:0 1 220px; min-width:0; font-weight:600; font-size:15px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .player audio { flex:1; min-width:0; height:46px; }
  .player select { width:86px; min-height:42px; padding:6px 8px; flex:none; }
  .tlist { margin-top:10px; }
  .seg { display:block; flex:1; min-height:40px; text-align:left; padding:8px 10px; border:0; border-radius:12px; background:transparent; font-size:15px; line-height:1.45; cursor:pointer; }
  .seg:hover { background:var(--raised); }
  .seg.active { background:var(--mark-active); }
  .segrow { display:flex; gap:4px; align-items:flex-start; }
  .segrow .btn { flex:none; }

  .dlg { width:min(520px, calc(100% - 32px)); max-height:calc(100dvh - 32px); border:1px solid var(--line); border-radius:24px; background:var(--card); color:var(--ink); padding:24px; box-shadow:var(--shadow-2); overflow:visible; }
  .dlg::backdrop { background:rgba(16,17,20,.5); }
  .dlg h3 { margin:0 0 14px; font-size:19px; line-height:1.3; }
  .dlg .thread { max-height:44vh; overflow:auto; margin-bottom:14px; }
  .dlg .entry { padding:14px 0; border-top:1px solid var(--line); }
  .dlg .entry p { margin:8px 0 10px; white-space:pre-wrap; overflow-wrap:anywhere; }
  .dlg .who { display:flex; gap:10px; align-items:center; }
  .dlg .who b { font-weight:600; }
  .dlg .who small { margin-left:auto; font-size:13px; }
  .mention-box { position:relative; }
  .suggest { position:absolute; z-index:2; left:0; right:0; top:calc(100% + 4px); padding:5px; border:1px solid var(--line); border-radius:16px; background:var(--card); box-shadow:var(--shadow-2); }
  .suggest button { display:flex; align-items:center; gap:10px; width:100%; min-height:42px; padding:5px 9px; border:0; border-radius:11px; background:none; text-align:left; cursor:pointer; }
  .suggest button:hover, .suggest button[aria-selected="true"] { background:var(--raised); }
  .row { display:flex; gap:8px; justify-content:flex-end; flex-wrap:wrap; margin-top:16px; }
  .row.left { justify-content:flex-start; margin-top:0; }

  /* Menulis di halaman (editor.js) */
  html.writing, html.writing body { overflow:hidden; overscroll-behavior:none; }
  .editor { position:fixed; inset:0; z-index:20; display:flex; flex-direction:column; background:var(--desk); user-select:none; -webkit-user-select:none; }
  .ed-bar { flex:none; display:flex; align-items:center; gap:8px; min-height:60px; padding:8px max(12px, env(safe-area-inset-right)) 8px max(12px, env(safe-area-inset-left)); border-bottom:1px solid var(--line); background:var(--card); }
  .ed-bar .btn:disabled, .ed-tools .btn:disabled { opacity:.35; }
  .ed-pages { flex:1; min-width:0; display:flex; align-items:center; justify-content:center; gap:2px; }
  .ed-where { min-width:128px; text-align:center; line-height:1.25; }
  .ed-where b { display:block; font-size:16px; font-variant-numeric:tabular-nums; }
  .ed-where small { display:block; min-height:16px; font-size:13px; color:var(--muted); }
  .ed-where small.bad { color:var(--danger); font-weight:600; }
  .ed-undo { display:flex; gap:2px; }
  .ed-done { padding-inline:8px 14px; gap:4px; }
  .ed-stage { position:relative; flex:1; min-height:0; overflow:hidden; touch-action:none; cursor:crosshair; outline:none; }
  .ed-stage[data-tool="hand"], .ed-stage.grab { cursor:grab; }
  .ed-stage.grabbing { cursor:grabbing; }
  .ed-stage[data-tool="text"] { cursor:text; }
  .ed-canvas { position:absolute; inset:0; width:100%; height:100%; }
  .ed-live { pointer-events:none; }
  .ed-words { position:absolute; inset:0; overflow:hidden; pointer-events:none; }
  .ed-text { position:absolute; left:0; top:0; transform-origin:0 0; margin:0; border:0; border-radius:0; resize:none; overflow:hidden; outline:2px solid #5856d6; pointer-events:auto; user-select:text; -webkit-user-select:text; overflow-wrap:break-word; }
  .ed-text:focus-visible { outline-color:#5856d6; }
  .ed-note { position:absolute; inset:0; display:grid; place-items:center; margin:0; padding:24px; text-align:center; color:var(--muted); pointer-events:none; }
  .ed-note:empty, .ed-note[hidden] { display:none; }
  .ed-tools { position:absolute; left:50%; bottom:max(16px, env(safe-area-inset-bottom)); transform:translateX(-50%); max-width:calc(100% - 16px); padding:6px; border:1px solid var(--line); border-radius:22px; background:var(--card); box-shadow:var(--shadow-2); }
  .ed-row, .ed-options { display:flex; align-items:center; justify-content:center; gap:4px; }
  .ed-options { min-height:48px; margin-bottom:4px; padding-bottom:4px; border-bottom:1px solid var(--line); overflow-x:auto; scrollbar-width:none; justify-content:safe center; }
  @media (min-width: 1000px) {
    .ed-tools { display:flex; flex-direction:row-reverse; align-items:center; }
    .ed-options { min-height:0; margin:0 0 0 6px; padding:0 0 0 6px; border:0; border-left:1px solid var(--line); }
  }
  .ed-tools .sep { flex:none; width:1px; height:24px; margin:0 4px; background:var(--line); }
  .ed-tools .btn { flex:none; width:48px; min-height:48px; padding:0; border-radius:15px; }
  .ed-tools .btn[aria-pressed="true"] { background:var(--accent-soft); color:var(--accent); box-shadow:inset 0 0 0 2px var(--accent); }
  .ed-tools .ed-zoom { width:64px; font-size:14px; font-variant-numeric:tabular-nums; }
  .ed-hint { padding:0 14px; font-size:14px; line-height:1.35; color:var(--muted); text-align:center; }
  .ed-color, .ed-size { flex:none; display:grid; place-items:center; width:44px; height:44px; padding:0; border:0; border-radius:14px; background:none; cursor:pointer; }
  .ed-color:hover, .ed-size:hover { background:var(--raised); }
  .ed-color > span { width:26px; height:26px; border-radius:50%; box-shadow:inset 0 0 0 1px rgba(128,128,140,.55); }
  .ed-color[aria-pressed="true"] > span, .ed-color.on > span { box-shadow:0 0 0 2px var(--card), 0 0 0 4.5px var(--accent); }
  .ed-own { position:relative; }
  .ed-own > span { background:conic-gradient(#e5484d, #f5a623, #46a758, #0091ff, #8e4ec6, #e5484d); }
  .ed-own input { position:absolute; inset:0; width:100%; height:100%; opacity:0; cursor:pointer; }
  .ed-own:focus-within { outline:2px solid var(--accent); outline-offset:-2px; }
  .ed-size { color:var(--muted); }
  .ed-size[aria-pressed="true"] { background:var(--accent-soft); color:var(--accent); box-shadow:inset 0 0 0 2px var(--accent); }
  .ed-dot { display:block; border-radius:50%; background:currentColor; }
  .ed-letter { font-weight:700; line-height:1; }
  .ed-toast { position:absolute; left:50%; top:76px; transform:translateX(-50%); width:max-content; max-width:min(440px, calc(100% - 24px)); padding:11px 18px; border:1px solid var(--line); border-radius:16px; background:var(--card); box-shadow:var(--shadow-2); font-size:15px; line-height:1.4; text-align:center; }

  .menu { display:none; }
  @media (max-width: 900px) {
    .ed-bar { gap:0; padding-inline:6px; }
    .ed-pages { gap:0; }
    .ed-done { width:44px; padding:0; }
    .ed-done span { display:none; }
    .ed-where { min-width:0; flex:0 1 128px; }
    .ed-where small { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    .ed-tools { width:max-content; }
    .ed-tools .ed-row .sep { display:none; }
    .bar { padding:8px 10px; gap:2px; min-height:60px; }
    .bar .title { font-size:16px; }
    .bar .btn:not(.icon-btn) { width:44px; min-height:44px; padding:0; }
    .bar > .btn:not(.icon-btn) span, .live span { display:none; }
    .live { padding:0 6px; }
    .bell { position:static; }
    .panel { right:12px; top:calc(100% + 6px); }
    .shelf-top h1 { width:100%; }
    .shelf-top input { width:100%; }
    .seg-tabs { width:100%; }
    .seg-tabs button { padding-inline:6px; }
    .grid { grid-template-columns:repeat(auto-fill, minmax(140px, 1fr)); gap:26px 18px; }
    .menu { display:inline-flex; }
    .viewer { position:relative; grid-template-columns:1fr; }
    aside { position:absolute; inset:0 auto 0 0; z-index:5; width:min(340px, 88vw); box-shadow:var(--shadow-2); visibility:hidden; transform:translateX(-102%); transition:transform .2s ease-out, visibility .2s; }
    .viewer.open aside { visibility:visible; transform:none; }
    .veil { display:none; }
    .viewer.open .veil { display:block; position:absolute; inset:0; z-index:4; border:0; background:rgba(16,17,20,.5); }
    main.pages { padding:16px 12px 96px; }
    /* Small page, small pin; the ring around it keeps the tap target large. */
    .pin { min-width:22px; height:22px; padding:0 4px; border-width:1.5px; border-radius:11px 11px 11px 3px; font-size:11px; }
    .pin::after { content:""; position:absolute; inset:-11px; }
    .player { flex-wrap:wrap; gap:6px 10px; padding:10px 12px; }
    .player .now { flex:1 1 60%; }
    .player audio { order:3; flex:1 0 100%; }
    .desk:has(.player:not([hidden])) .zoom { bottom:132px; }
  }
  @media (max-width: 560px) { .ed-options { flex-wrap:wrap; row-gap:0; } .ed-options .sep { flex-basis:100%; width:0; height:0; margin:0; } }
  @media (max-width: 420px) { .ed-bar .icon-btn { width:40px; min-height:44px; padding:0; } .ed-row { gap:0; } .ed-color { width:40px; } }
  @media (max-width: 480px) { .people { display:none; } .bar .wordmark { font-size:17px; } }
  @media (min-width: 901px) { .veil { display:none; } }
</style>
</head>
<body>
<div id="app" aria-live="polite"></div>
<noscript><p style="padding:24px">Penampil ini butuh JavaScript.</p></noscript>
<script>window.DRAWPAINT = { api: @json(url('/api/v1')) };</script>
<script src="{{ asset('page-art.js') }}?v={{ filemtime(public_path('page-art.js')) }}" defer></script>
<script src="{{ asset('editor.js') }}?v={{ filemtime(public_path('editor.js')) }}" defer></script>
<script src="{{ asset('viewer.js') }}?v={{ filemtime(public_path('viewer.js')) }}" defer></script>
</body>
</html>
