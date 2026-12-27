/* Pemutar "halaman bercerita": gambar akhir halamannya dibuka sepanjang jalur pena, pada saat tiap goresan ditulis.
   Bentuk goresan sama dengan aplikasi (engine/InkOutline.kt dan data/NewsScene.kt). */
(() => {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const info = JSON.parse($('story').textContent);
  const stage = $('stage'), canvas = $('page'), view = canvas.getContext('2d');
  const play = $('play'), seek = $('seek'), cover = $('cover');
  const PLAY = 'M7 4.500l13 7.500-13 7.500z', PAUSE = 'M7 4.500h3.500v15H7zM13.500 4.500H17v15h-3.500z';
  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const clockText = (ms) => { const s = Math.floor(ms / 1000); return `${Math.floor(s / 60)}.${String(s % 60).padStart(2, '0')}`; };

  // ------------------------------------------------------------ bentuk goresan

  /** Sisi dua lingkaran yang dihubungkan garis singgungnya; null bila yang satu menelan lainnya. */
  function link(x0, y0, r0, x1, y1, r1) {
    const dx = x1 - x0, dy = y1 - y0, d = Math.hypot(dx, dy);
    if (d <= Math.abs(r1 - r0) + 1e-4) return null;
    const ux = dx / d, uy = dy / d, c = (r0 - r1) / d, s = Math.sqrt(Math.max(0, 1 - c * c));
    const lx = ux * c + uy * s, ly = uy * c - ux * s, rx = ux * c - uy * s, ry = uy * c + ux * s;
    return [x0 + lx * r0, y0 + ly * r0, x1 + lx * r1, y1 + ly * r1, x1 + rx * r1, y1 + ry * r1, x0 + rx * r0, y0 + ry * r0];
  }

  /** Jalur [p] (x, y, jari-jari) sampai bagian [part] dari panjangnya. */
  function cut(p, part) {
    const n = p.length / 3;
    if (n < 2 || part >= 1) return p;
    const steps = [0];
    let sum = 0;
    for (let i = 1; i < n; i++) sum += steps[i] = Math.hypot(p[i * 3] - p[i * 3 - 3], p[i * 3 + 1] - p[i * 3 - 2]);
    let left = sum * Math.max(0, part);
    for (let i = 1; i < n; i++) {
      if (left > steps[i]) { left -= steps[i]; continue; }
      const t = steps[i] > 0 ? left / steps[i] : 0, out = p.slice(0, i * 3);
      for (let a = 0; a < 3; a++) out.push(p[i * 3 - 3 + a] + (p[i * 3 + a] - p[i * 3 - 3 + a]) * t);
      return out;
    }
    return p;
  }

  /** Jalur goresan di halaman. Lingkaran di tiap titik menutup semua belokan. */
  function outline(ctx, s, part) {
    ctx.beginPath();
    const p = cut(s.p, part), grow = s.g || 0;
    ctx.save();
    ctx.rotate((s.a || 0) * Math.PI / 180);
    ctx.scale(1, s.e || 1);
    for (let i = 0; i < p.length; i += 3) {
      const r = p[i + 2] + grow;
      ctx.moveTo(p[i] + r, p[i + 1]);
      ctx.arc(p[i], p[i + 1], r, 0, Math.PI * 2);
      const q = i > 0 && link(p[i - 3], p[i - 2], p[i - 1] + grow, p[i], p[i + 1], r);
      if (q) { ctx.moveTo(q[0], q[1]); ctx.lineTo(q[2], q[3]); ctx.lineTo(q[4], q[5]); ctx.lineTo(q[6], q[7]); ctx.closePath(); }
    }
    ctx.restore();
  }

  /** Ujung pena pada bagian [part] goresan, dalam piksel halaman. */
  function tip(s, part) {
    const p = cut(s.p, part), n = p.length, a = (s.a || 0) * Math.PI / 180, x = p[n - 3], y = p[n - 2] * (s.e || 1);
    return [x * Math.cos(a) - y * Math.sin(a), x * Math.sin(a) + y * Math.cos(a)];
  }

  // ------------------------------------------------------------ halaman

  let script = null;
  const scenes = new Map();

  function picture(name) {
    const img = new Image();
    img.src = `${info.files}/${name}`;
    return img.decode().then(() => img);
  }

  /** Halaman [i] yang siap diputar; hanya yang dekat yang disimpan, karena satu halaman memakan puluhan MB. */
  function scene(i) {
    if (!scenes.has(i)) {
      const loading = Promise.all([picture(`${i}-awal`), picture(`${i}-akhir`)]).then(([before, after]) => {
        const work = document.createElement('canvas');
        work.width = before.naturalWidth; work.height = before.naturalHeight;
        const ctx = work.getContext('2d'), page = script.pages[i], k = work.width / page.w;
        const ink = ctx.createPattern(after, 'no-repeat');
        ink.setTransform(new DOMMatrix().scale(1 / k));
        const it = { page, work, ctx, before, after, ink, k, done: 0 };
        reset(it);
        return entry.ready = it;
      });
      const entry = { loading, ready: null };
      loading.catch(() => scenes.delete(i));
      scenes.set(i, entry);
    }
    return scenes.get(i);
  }

  function reset(s) {
    s.ctx.setTransform(1, 0, 0, 1, 0, 0);
    s.ctx.drawImage(s.before, 0, 0);
    s.ctx.setTransform(s.k, 0, 0, s.k, 0, 0);
    s.done = 0;
  }

  function reveal(ctx, s, stroke, part) {
    outline(ctx, stroke, part);
    // Stabilo yang kemudian ditulisi punya warnanya sendiri: di gambar akhir tulisannya sudah ada di atasnya.
    ctx.fillStyle = stroke.c || s.ink;
    ctx.globalCompositeOperation = stroke.c && stroke.m ? 'multiply' : 'source-over';
    ctx.fill();
    ctx.globalCompositeOperation = 'source-over';
  }

  /** Bawa halaman ke keadaan pada [ms]; hasilnya goresan yang sedang ditulis, kalau ada. */
  function advance(s, ms) {
    const all = s.page.strokes;
    if (s.done > 0 && all[s.done - 1].t + all[s.done - 1].d > ms) reset(s);
    if (s.done === all.length) return null;
    while (s.done < all.length && all[s.done].t + all[s.done].d <= ms) reveal(s.ctx, s, all[s.done++], 1);
    if (s.done === all.length) { s.ctx.setTransform(1, 0, 0, 1, 0, 0); s.ctx.drawImage(s.after, 0, 0); s.ctx.setTransform(s.k, 0, 0, s.k, 0, 0); }
    const now = all[s.done];
    return now && now.t < ms ? now : null;
  }

  // ------------------------------------------------------------ waktu

  let audio = null, running = false, base = 0, since = 0, rate = 1, waiting = false;

  /** Dihaluskan sendiri: sebagian browser hanya memperbarui waktu audio beberapa kali per detik. */
  function position() {
    if (!running || waiting) return base;
    return clamp(base + (performance.now() - since) * rate, 0, info.length);
  }
  function mark(ms) { base = clamp(ms, 0, info.length); since = performance.now(); }

  function setPlaying(on) {
    mark(position());
    if (on && base >= info.length - 50) go(0);
    running = on;
    if (audio) {
      if (on && !waiting) audio.play().catch(() => { running = false; paintControls(); });
      else audio.pause();
    }
    if (on) cover.hidden = true;
    paintControls();
    wake();
  }

  function go(ms) {
    mark(ms);
    if (audio) audio.currentTime = base / 1000;
    wake();
  }

  function setUpVoice() {
    audio = new Audio();
    audio.preload = 'auto';
    audio.src = `${info.files}/suara`;
    audio.addEventListener('timeupdate', () => {
      const at = audio.currentTime * 1000;
      if (running && !audio.paused && !audio.seeking && Math.abs(at - position()) > 180) mark(at);
    });
    audio.addEventListener('waiting', () => { if (running) mark(audio.currentTime * 1000); });
    audio.addEventListener('playing', () => mark(audio.currentTime * 1000));
    audio.addEventListener('ended', () => { mark(info.length); running = false; paintControls(); wake(); });
    // Tanpa suara pun tulisannya tetap bisa diputar.
    audio.addEventListener('error', () => { mark(position()); audio = null; say('Suaranya tidak bisa dimuat, jadi hanya tulisannya yang diputar.', 6000); });
  }

  // ------------------------------------------------------------ gambar

  const camera = { x: 0, y: 0, z: 0, page: -1 };
  let following = false, frame = 0, last = 0, shown = -1;
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;

  function pageAt(ms) {
    let i = 0;
    for (const [t, page] of script.show) if (t <= ms) i = page; else break;
    return i;
  }

  function wake() { if (!frame) frame = requestAnimationFrame(draw); }

  function draw(now) {
    frame = 0;
    const ms = position(), i = pageAt(ms), entry = scene(i);
    for (const k of scenes.keys()) if (k !== i && k !== i + 1) scenes.delete(k);
    if (i + 1 < script.pages.length) scene(i + 1);
    if (!entry.ready) {
      // Suara menunggu halamannya, supaya tulisan dan ucapan tetap bersamaan.
      if (!waiting) {
        mark(ms); waiting = true; audio?.pause();
        entry.loading.then(resume, () => { waiting = false; running = false; cover.hidden = false; paintControls(); say('Halaman ini gagal dimuat. Periksa internetmu, lalu putar lagi.'); });
      }
      return;
    }
    const s = entry.ready, w = stage.clientWidth, h = stage.clientHeight, dpr = Math.min(window.devicePixelRatio || 1, 3);
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) { canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr); camera.page = -1; }
    const writing = advance(s, ms);
    const moving = aim(s, i, ms, writing, w, h, Math.min(64, now - last));
    last = now;

    view.setTransform(1, 0, 0, 1, 0, 0);
    view.clearRect(0, 0, canvas.width, canvas.height);
    const z = camera.z * dpr;
    view.setTransform(z, 0, 0, z, canvas.width / 2 - camera.x * z, canvas.height / 2 - camera.y * z);
    view.shadowColor = 'rgba(0,0,0,.22)'; view.shadowBlur = 14 * dpr; view.shadowOffsetY = 3 * dpr;
    view.fillStyle = '#fff'; view.fillRect(0, 0, s.page.w, s.page.h);
    view.shadowColor = 'transparent';
    view.imageSmoothingQuality = 'high';
    view.drawImage(s.work, 0, 0, s.page.w, s.page.h);
    if (writing) reveal(view, s, writing, (ms - writing.t) / writing.d);

    paintTime(ms, i);
    if (running && !audio && ms >= info.length) { running = false; mark(info.length); paintControls(); }
    if (running || moving) wake();
  }

  function resume() {
    if (!waiting) return;
    waiting = false;
    mark(base);
    if (running && audio) audio.play().catch(() => { running = false; paintControls(); });
    wake();
  }

  /** Geser pandangan ke tempat yang seharusnya; true = belum sampai. */
  function aim(s, i, ms, writing, w, h, dt) {
    const { w: pw, h: ph, strokes } = s.page, gap = w < 600 ? 10 : 24;
    const fit = Math.min((w - gap * 2) / pw, (h - gap * 2) / ph);
    const near = following ? clamp(Math.min(w / (pw * 0.62), h / (ph * 0.4)), fit, fit * 3) : fit;
    let x = pw / 2, y = ph / 2;
    if (near > fit) {
      // Pandangan diam selama penanya masih di tengah, seperti mata yang membaca.
      const stroke = writing || strokes[s.done] || strokes[strokes.length - 1];
      const pen = stroke ? tip(stroke, writing ? (ms - writing.t) / writing.d : s.done < strokes.length ? 0 : 1) : [x, y];
      const roomX = w / near * 0.24, roomY = h / near * 0.2;
      x = camera.page === i ? camera.x : pen[0]; y = camera.page === i ? camera.y : pen[1];
      x = clamp(x, pen[0] - roomX, pen[0] + roomX); y = clamp(y, pen[1] - roomY, pen[1] + roomY);
    }
    const halfW = w / near / 2, halfH = h / near / 2, edge = gap / near;
    x = pw + edge * 2 <= halfW * 2 ? pw / 2 : clamp(x, halfW - edge, pw - halfW + edge);
    y = ph + edge * 2 <= halfH * 2 ? ph / 2 : clamp(y, halfH - edge, ph - halfH + edge);
    const jump = camera.page !== i || calm, part = jump ? 1 : 1 - Math.exp(-dt / 170);
    camera.x += (x - camera.x) * part; camera.y += (y - camera.y) * part; camera.z += (near - camera.z) * part;
    camera.page = i;
    return Math.abs(x - camera.x) * near > 0.4 || Math.abs(y - camera.y) * near > 0.4 || Math.abs(near - camera.z) / near > 0.002;
  }

  // ------------------------------------------------------------ tombol

  function paintControls() {
    $('play-shape').setAttribute('d', running ? PAUSE : PLAY);
    play.setAttribute('aria-label', running ? 'Jeda' : base >= info.length - 50 ? 'Putar dari awal' : 'Putar');
  }

  let dragging = false;
  function paintTime(ms, i) {
    if (!dragging) seek.value = ms;
    seek.style.setProperty('--done', `${seek.value / info.length * 100}%`);
    const text = `${clockText(ms)} / ${clockText(info.length)}`;
    if ($('time').textContent !== text) { $('time').textContent = text; seek.setAttribute('aria-valuetext', text); }
    if (i !== shown) {
      shown = i;
      const label = script.pages.length > 1 ? `Halaman ${i + 1} dari ${script.pages.length}` : '';
      $('page-label').textContent = label;
      canvas.setAttribute('aria-label', `${label ? label + '. ' : ''}Tulisan tangan yang muncul sesuai urutan penulisannya`);
    }
  }

  function say(text, ms) {
    const n = $('notice');
    n.textContent = text; n.hidden = false; $('start').hidden = true; cover.classList.remove('open'); cover.hidden = false;
    cover.style.pointerEvents = 'none';
    if (ms) setTimeout(() => { if (n.textContent === text) { n.hidden = true; cover.hidden = true; } }, ms);
  }

  function follow(on) { following = on; $('follow').setAttribute('aria-pressed', String(on)); wake(); }

  /** Goresan yang sudah tampak di titik layar ini. */
  function strokeAt(e) {
    const s = scene(pageAt(position())).ready;
    if (!s) return null;
    const box = canvas.getBoundingClientRect(), z = camera.z;
    const x = (e.clientX - box.left - box.width / 2) / z + camera.x, y = (e.clientY - box.top - box.height / 2) / z + camera.y;
    let best = null, reach = 16 / z;
    for (const stroke of s.page.strokes.slice(0, s.done)) {
      const a = -(stroke.a || 0) * Math.PI / 180, e2 = stroke.e || 1;
      const px = x * Math.cos(a) - y * Math.sin(a), py = (x * Math.sin(a) + y * Math.cos(a)) / e2;
      for (let i = 0; i < stroke.p.length; i += 3) {
        const j = Math.max(0, i - 3), ax = stroke.p[j], ay = stroke.p[j + 1], bx = stroke.p[i] - ax, by = stroke.p[i + 1] - ay;
        const t = clamp(((px - ax) * bx + (py - ay) * by) / (bx * bx + by * by || 1), 0, 1);
        const d = Math.hypot(px - ax - bx * t, py - ay - by * t) - stroke.p[i + 2];
        if (d < reach) { reach = Math.max(d, 0); best = stroke; }
      }
    }
    return best;
  }

  function ready() {
    if (info.voice) setUpVoice();
    const text = $('start-text').firstChild;
    text.textContent = 'Putar';
    for (const id of ['start', 'play', 'seek']) $(id).disabled = false;
    for (const [t] of script.show.slice(1)) {
      const tick = document.createElement('i');
      // Pegangan slider berjarak 10 px dari kedua ujung jalurnya.
      tick.style.left = `calc(10px + (100% - 20px) * ${t / info.length})`;
      $('track').append(tick);
    }
    $('start').addEventListener('click', () => setPlaying(true));
    play.addEventListener('click', () => setPlaying(!running));
    seek.addEventListener('input', () => { dragging = true; go(Number(seek.value)); });
    seek.addEventListener('change', () => { dragging = false; });
    $('follow').addEventListener('click', () => follow(!following));
    $('speed').addEventListener('change', (e) => { mark(position()); rate = Number(e.target.value); if (audio) audio.playbackRate = rate; });
    canvas.addEventListener('click', (e) => {
      const stroke = strokeAt(e);
      if (stroke) { go(Math.max(0, stroke.t - 600)); if (!running) setPlaying(true); } else setPlaying(!running);
    });
    document.addEventListener('keydown', (e) => {
      if (e.ctrlKey || e.metaKey || e.altKey || /^(INPUT|SELECT|BUTTON|A)$/.test(e.target.tagName) && e.key === ' ' || e.target.tagName === 'SELECT' || e.target === seek) return;
      if (e.key === ' ') { e.preventDefault(); setPlaying(!running); }
      if (e.key === 'ArrowLeft') go(position() - 5000);
      if (e.key === 'ArrowRight') go(position() + 5000);
    });
    new ResizeObserver(wake).observe(stage);
    follow(stage.clientWidth < 700 && !calm);
    wake();
  }

  fetch(`${info.files}/cerita`).then((r) => { if (!r.ok) throw new Error(String(r.status)); return r.json(); }).then((d) => {
    script = d;
    for (const p of script.pages) p.strokes.sort((a, b) => a.t + a.d - b.t - b.d);
    if (!Array.isArray(script.show) || !script.show.length) script.show = [[0, 0]];
    return scene(0).loading.then(ready);
  }).catch(() => say('Cerita ini gagal dimuat. Periksa internetmu, lalu buka lagi halamannya.'));
})();
