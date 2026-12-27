@php
  $seconds = (int) round($story->length_ms / 1000);
  $length = $seconds < 60 ? "{$seconds} detik" : intdiv($seconds, 60).' menit'.($seconds % 60 ? ' '.($seconds % 60).' detik' : '');
  $player = ['files' => route('story.show', ['token' => $token], false), 'length' => $story->length_ms, 'voice' => $story->voice];
@endphp
<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="robots" content="noindex">
<title>{{ $story->title }} · Prima-Notes</title>
<meta property="og:title" content="{{ $story->title }}">
<meta property="og:description" content="{{ $story->voice ? 'Tulisan tangan yang muncul bersama suara '.$story->user->name : 'Tulisan tangan '.$story->user->name.' yang muncul satu per satu' }}">
<meta property="og:site_name" content="Prima-Notes">
@include('partials.theme')
<style>
  html, body { height:100%; }
  body { display:flex; flex-direction:column; height:100dvh; overflow:hidden; background:var(--desk); }
  .icon { width:22px; height:22px; flex:none; fill:none; stroke:currentColor; stroke-width:1.8; stroke-linecap:round; stroke-linejoin:round; }
  .icon.solid { fill:currentColor; stroke-width:1.2; }
  header { flex:none; display:flex; align-items:center; gap:14px; min-height:64px; padding:8px clamp(14px, 3vw, 24px); background:var(--card); border-bottom:1px solid var(--line); }
  header img { width:32px; height:32px; display:block; }
  header div { min-width:0; flex:1; }
  header h1 { margin:0; font-size:17px; line-height:1.3; letter-spacing:-.01em; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  header p { margin:0; font-size:14px; line-height:1.4; color:var(--muted); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }

  .stage { position:relative; flex:1; min-height:0; }
  .stage canvas { position:absolute; inset:0; width:100%; height:100%; display:block; cursor:pointer; }
  .cover { position:absolute; inset:0; display:grid; place-items:center; padding:24px; text-align:center; }
  .cover.open { background:color-mix(in srgb, var(--desk) 55%, transparent); }
  .start { display:inline-flex; align-items:center; gap:14px; padding:14px 28px 14px 16px; border:0; border-radius:40px; background:var(--accent-fill); color:var(--on-accent); font-size:17px; font-weight:700; line-height:1.3; text-align:left; cursor:pointer; box-shadow:var(--shadow-2); }
  .start:hover { background:var(--accent-strong); }
  .start small { display:block; font-size:14px; font-weight:500; }
  .start .icon { width:30px; height:30px; }
  .notice { max-width:420px; margin:0; padding:14px 20px; border-radius:16px; background:var(--card); box-shadow:var(--shadow-1); }

  .controls { flex:none; padding:6px clamp(12px, 3vw, 24px) calc(10px + env(safe-area-inset-bottom)); background:var(--card); border-top:1px solid var(--line); }
  .controls > div { max-width:900px; margin:0 auto; }
  .track { position:relative; height:32px; }
  .track input { position:absolute; inset:0; width:100%; height:32px; margin:0; background:none; -webkit-appearance:none; appearance:none; cursor:pointer; }
  .track input::-webkit-slider-runnable-track { height:4px; border-radius:2px; background:linear-gradient(to right, var(--accent-fill) var(--done, 0%), var(--control) var(--done, 0%)); }
  .track input::-moz-range-track { height:4px; border-radius:2px; background:var(--control); }
  .track input::-moz-range-progress { height:4px; border-radius:2px; background:var(--accent-fill); }
  .track input::-webkit-slider-thumb { -webkit-appearance:none; width:20px; height:20px; margin-top:-8px; border:3px solid var(--card); border-radius:50%; background:var(--accent-fill); box-shadow:0 0 0 1px var(--accent-fill); }
  .track input::-moz-range-thumb { width:14px; height:14px; border:3px solid var(--card); border-radius:50%; background:var(--accent-fill); box-shadow:0 0 0 1px var(--accent-fill); }
  .track i { position:absolute; top:9px; width:2px; height:14px; margin-left:-1px; border-radius:1px; background:var(--ink); pointer-events:none; }
  .row { display:flex; align-items:center; gap:8px; }
  .row .time { font-size:14px; color:var(--muted); font-variant-numeric:tabular-nums; white-space:nowrap; }
  .row .page { margin-left:6px; font-size:14px; font-weight:600; white-space:nowrap; }
  .row .space { flex:1; }
  .play { display:grid; place-items:center; width:48px; height:48px; flex:none; padding:0; border:0; border-radius:50%; background:var(--accent-fill); color:var(--on-accent); cursor:pointer; }
  .play:hover { background:var(--accent-strong); }
  .play .icon { width:24px; height:24px; }
  .row select { width:auto; min-height:44px; padding:6px 10px; font-size:15px; }
  .row .btn { padding-inline:14px; font-size:15px; }
  .row .btn[aria-pressed="true"] { background:var(--mark-active); border-color:var(--accent); }
  @media (max-width:520px) { .row .page { display:none; } .row .btn span { position:absolute; width:1px; height:1px; overflow:hidden; clip-path:inset(50%); } .row .btn { width:48px; padding:0; } }
</style>
</head>
<body>
<header>
  <a href="{{ url('/') }}" aria-label="Prima-Notes"><img src="{{ asset('icon.svg') }}?v=2" alt="" width="32" height="32"></a>
  <div>
    <h1>{{ $story->title }}</h1>
    <p>Dari {{ $story->user->name }}, sampai {{ $story->expires_at->timezone('Asia/Jakarta')->locale('id')->translatedFormat('j F Y') }}</p>
  </div>
</header>
<main class="stage" id="stage">
  <canvas id="page" role="img" aria-label="Tulisan tangan yang muncul sesuai urutan penulisannya"></canvas>
  <div class="cover open" id="cover">
    <button class="start" id="start" type="button" disabled>
      <svg class="icon solid" viewBox="0 0 24 24" aria-hidden="true"><path d="M7 4.500l13 7.500-13 7.500z"/></svg>
      <span id="start-text">Menyiapkan…<small>{{ $length }}{{ $story->voice ? ', dengan suara' : ', tanpa suara' }}</small></span>
    </button>
    <p class="notice" id="notice" role="alert" hidden></p>
  </div>
</main>
<section class="controls" aria-label="Pemutar"><div>
  <div class="track" id="track"><input id="seek" type="range" min="0" max="{{ $story->length_ms }}" step="100" value="0" aria-label="Posisi" disabled></div>
  <div class="row">
    <button class="play" id="play" type="button" aria-label="Putar" disabled><svg class="icon solid" viewBox="0 0 24 24" aria-hidden="true"><path id="play-shape" d="M7 4.500l13 7.500-13 7.500z"/></svg></button>
    <span class="time" id="time">0.00 / 0.00</span>
    <span class="page" id="page-label"></span>
    <span class="space"></span>
    <button class="btn" id="follow" type="button" aria-pressed="false" title="Perbesar dan ikuti pena"><svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9V5a1 1 0 0 1 1-1h4M15 4h4a1 1 0 0 1 1 1v4M20 15v4a1 1 0 0 1-1 1h-4M9 20H5a1 1 0 0 1-1-1v-4M9 15l.6-2.600L14.500 7.500l2 2-4.900 4.900z"/></svg><span>Ikuti pena</span></button>
    <select id="speed" aria-label="Kecepatan"><option value="0.75">0,75×</option><option value="1" selected>1×</option><option value="1.25">1,25×</option><option value="1.5">1,5×</option><option value="2">2×</option></select>
  </div>
</div></section>
<noscript><p class="notice">Cerita ini memerlukan JavaScript.</p></noscript>
<script type="application/json" id="story">@json($player)</script>
<script src="{{ asset('story.js') }}?v={{ filemtime(public_path('story.js')) }}" defer></script>
</body>
</html>
