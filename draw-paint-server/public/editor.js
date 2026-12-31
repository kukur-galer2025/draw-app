// Menulis di halaman lewat browser: pena, stabilo, penghapus, dan teks. Dibuka dari viewer.js, menggambar dengan page-art.js.
// Goresan dikirim sebagai operasi yang sama dengan aplikasi; teks disimpan ke berkas halaman terbaru di server.
// Semua yang belum diterima server disimpan dulu di browser ini, jadi tidak hilang saat internet putus.
(() => {
  'use strict';

  const A = window.PrimaArt;
  const PREFIX = 'drawpaint.kirim';
  const PREFS = 'drawpaint.editor';
  const MAX_POINTS = 1900; // batas server 64 KB per goresan
  const DIRECT_BYTES = 19 * 1024 * 1024;
  const PREVIEW_IDLE_MS = 4000;
  const THING_IDLE_MS = 900;
  const PX_PER_MM = 96 / 25.4;
  const FINGER = 0.6; // tekanan tetikus dan jari, sama dengan PressureSense.FIXED

  const wait = (ms) => new Promise((done) => { setTimeout(done, ms); });
  const newSeed = () => { const [a, b] = crypto.getRandomValues(new Uint32Array(2)); return String((a % 0xFFFFF) * 0x100000000 + b + 1); };
  const tenth = (v) => Math.round(v * 10) / 10;

  // ------------------------------------------------------------------ antrean kirim, satu per buku

  class Gone extends Error {}
  const queues = new Map();
  const queueFor = (ctx) => {
    const key = `${PREFIX}.${ctx.me.id}.${ctx.nb.id}.`;
    if (!queues.has(key)) queues.set(key, new Queue(key));
    const q = queues.get(key);
    q.ctx = ctx;
    return q;
  };

  class Queue {
    constructor(prefix) {
      Object.assign(this, { prefix, items: new Map(), busy: false, fails: 0, blocked: null, timer: null, hooks: {}, count: 0, unsafe: false, assets: new Map() });
      try {
        for (const key of Object.keys(localStorage)) if (key.startsWith(prefix)) this.items.set(key, JSON.parse(localStorage.getItem(key)));
      } catch { /* penyimpanan diblokir: antrean hanya di memori */ }
      window.addEventListener('online', () => this.wake(0));
    }

    get size() { return this.items.size; }
    of(pageId) { return [...this.items.values()].filter((i) => i.page === pageId).sort((a, b) => a.n - b.n); }
    state() { return this.blocked ? 'blocked' : !this.size ? 'saved' : this.fails ? 'offline' : 'saving'; }
    changed() { this.hooks.state?.(this.state()); }

    put(key, item) {
      const full = this.prefix + key;
      const next = { ...item, key: full, n: Date.now() * 1000 + (this.count++ % 1000) };
      this.items.set(full, next);
      try { localStorage.setItem(full, JSON.stringify(next)); } catch { this.unsafe = true; }
      this.changed();
      this.wake(item.kind === 'thing' ? THING_IDLE_MS : 200);
      return next;
    }

    drop(item) {
      if (this.items.get(item.key) !== item) return; // sudah diganti yang lebih baru
      this.items.delete(item.key);
      try { localStorage.removeItem(item.key); } catch { /* tidak apa-apa */ }
      if (!this.size) this.unsafe = false;
    }

    wake(ms) {
      if (this.busy || this.blocked) return;
      const at = Date.now() + ms;
      if (this.timer && this.at <= at) return;
      clearTimeout(this.timer);
      this.at = at;
      this.timer = setTimeout(() => { this.timer = null; this.run(); }, ms);
    }

    /** Kirim semuanya. Benda yang baru diubah menunggu sebentar supaya beberapa ubahan jadi satu berkas. */
    async run(hurry = false) {
      if (this.busy || this.blocked) return;
      this.busy = true;
      let next = null;
      try {
        for (;;) {
          const all = [...this.items.values()].sort((a, b) => a.n - b.n);
          const ops = all.filter((i) => i.kind === 'op');
          if (ops.length) { await this.sendOps(ops); this.fails = 0; continue; }
          if (!all.length) break;
          const newest = Math.max(...all.map((i) => i.n / 1000));
          const rest = THING_IDLE_MS - (Date.now() - newest);
          if (!hurry && rest > 0) { next = rest; break; }
          await this.saveThings(all[0].page);
          this.fails = 0;
        }
      } catch (err) {
        if (err.status === 403 || err.status === 404) {
          this.blocked = 'Kamu tidak bisa lagi menulis di buku ini.';
          this.hooks.tell?.(this.blocked);
        } else if (err.status !== 401) {
          this.fails++;
          next = Math.min(30000, 1500 * 2 ** Math.min(this.fails, 5));
        }
      }
      this.busy = false;
      this.changed();
      if (next !== null) this.wake(next);
    }

    /** Tunggu sampai semuanya terkirim, paling lama ms. */
    async drain(ms = 8000) {
      const until = Date.now() + ms;
      while (this.size && !this.blocked && Date.now() < until) { if (!this.busy) await this.run(true); if (this.size) await wait(150); }
      return !this.size;
    }

    async sendOps(items) {
      let batch = [];
      let bytes = 0;
      for (const i of items) { if (batch.length >= 150 || (batch.length && bytes + i.payload.length > 1500000)) break; batch.push(i); bytes += i.payload.length; }
      for (;;) {
        const body = `{"ops":[${batch.map((i) => `{"client_op_id":"${i.id}","type":"${i.type}","page_id":"${i.page}","payload":${i.payload}}`).join(',')}]}`;
        let res;
        try { res = await this.ctx.request(`/notebooks/${this.ctx.nb.id}/ops`, { method: 'POST', body }); } catch (err) {
          if (err.status !== 422 && err.status !== 413) throw err;
          if (batch.length > 1) { batch = batch.slice(0, Math.ceil(batch.length / 2)); continue; }
          this.drop(batch[0]);
          this.hooks.tell?.('Satu goresan ditolak server dan tidak tersimpan.');
          this.hooks.lost?.(batch[0].page);
          return;
        }
        const { results } = JSON.parse(await res.text());
        batch.forEach((i, at) => { this.drop(i); this.hooks.acked?.(i); if (results?.[at]?.rejected) this.hooks.tell?.('Halaman ini sudah dihapus anggota lain.'); });
        this.changed();
        return;
      }
    }

    pages() { return this.ctx.request(`/notebooks/${this.ctx.nb.id}/pages`).then((r) => r.json()).then((r) => r.data); }

    /** Isi aset; yang terakhir dipakai diingat, karena berkas halaman dibaca lagi setiap kali teksnya disimpan. */
    async bytes(assetId) {
      if (!this.assets.has(assetId)) {
        const res = await this.ctx.request(`/notebooks/${this.ctx.nb.id}/assets/${assetId}/download`);
        const data = new Uint8Array(await res.arrayBuffer());
        this.remember(assetId, data);
        return data;
      }
      return this.assets.get(assetId);
    }

    remember(assetId, data) {
      this.assets.set(assetId, data);
      while (this.assets.size > 3) this.assets.delete(this.assets.keys().next().value);
    }

    async upload(blob, kind, name) {
      const base = `/notebooks/${this.ctx.nb.id}`;
      if (blob.size <= DIRECT_BYTES) {
        const form = new FormData();
        form.append('kind', kind);
        form.append('file', blob, name);
        return (await (await this.ctx.request(`${base}/assets`, { method: 'POST', body: form })).json()).data.id;
      }
      const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', await blob.arrayBuffer()));
      const sha256 = [...hash].map((b) => b.toString(16).padStart(2, '0')).join('');
      const post = (path, body) => this.ctx.request(base + path, { method: 'POST', body: JSON.stringify(body) }).then((r) => r.json());
      let up = await post('/uploads', { kind, mime: blob.type, filename: name, size: blob.size, sha256 });
      if (!up.complete) {
        for (let i = 0; i < up.chunk_count; i++) await this.ctx.request(`${base}/uploads/${up.id}/chunks/${i}`, { method: 'PUT', body: blob.slice(i * up.chunk_size, (i + 1) * up.chunk_size, 'application/octet-stream') });
        up = await post(`/uploads/${up.id}/complete`, {});
      }
      return up.asset.id;
    }

    /** Simpan benda yang berubah ke berkas halaman TERBARU di server, jadi ubahan dari perangkat lain tidak tertimpa. */
    async saveThings(pageId) {
      for (let round = 0; round < 6; round++) {
        const items = this.of(pageId).filter((i) => i.kind === 'thing');
        if (!items.length) return;
        const info = (await this.pages()).find((p) => p.id === pageId);
        if (!info?.snapshot) {
          items.forEach((i) => this.drop(i));
          this.hooks.tell?.(info ? 'Teks tidak tersimpan: halaman ini belum pernah dikirim aplikasi.' : 'Halaman ini sudah dihapus anggota lain.');
          this.hooks.lost?.(pageId);
          return;
        }
        const base = info.snapshot.asset_id;
        const changes = items.map((i) => ({ seed: i.seed, thing: i.head ? { head: i.head, points: Float32Array.from(i.points) } : null }));
        let bytes;
        try { bytes = await this.bytes(base); } catch (err) { if (err.status === 404) { await wait(300); continue; } throw err; } // baru saja diganti perangkat lain
        const blob = await A.withThings(bytes, changes, await this.hooks.thumb?.(pageId, base));
        const asset = await this.upload(blob, 'snapshot', 'halaman.zip');
        try {
          await this.ctx.request(`/notebooks/${this.ctx.nb.id}/pages/${pageId}/snapshots`, { method: 'POST', body: JSON.stringify({ asset_id: asset, seq: info.snapshot.seq, base_asset_id: base }) });
        } catch (err) {
          if (err.status === 409) { await wait(200 + 400 * Math.random()); continue; }
          throw err;
        }
        this.remember(asset, new Uint8Array(await blob.arrayBuffer()));
        items.forEach((i) => { this.drop(i); this.hooks.acked?.(i); });
        this.hooks.stored?.(pageId, asset, base);
        this.changed();
        return;
      }
      throw new Error('Halaman terus berubah');
    }
  }

  // ------------------------------------------------------------------ alat

  const ICON = {
    undo: 'M9 7L4.5 11.5 9 16M5 11.5h9a5 5 0 0 1 0 10h-2', redo: 'M15 7l4.5 4.5L15 16M19 11.5h-9a5 5 0 0 0 0 10h2',
    pen: 'M4.5 19.5l1-4.5L16 4.5l3.5 3.5L9 18.5zM13.5 7l3.5 3.5', marker: 'M8 14l7.5-9.5 4 3.2L12 17zM8 14l-1 3.2 1.8 1.4L12 17M4 21h9', eraser: 'M8.5 19.5l-4-4a1.4 1.4 0 0 1 0-2l8.5-8.5a1.4 1.4 0 0 1 2 0l4.500 4.500a1.4 1.4 0 0 1 0 2l-8 8zM8.500 9.500l6.500 6.500M8.500 19.500H20',
    text: 'M5 7V5h14v2M12 5v14M9 19h6', hand: 'M12 3v18M3 12h18M12 3L9.500 5.500M12 3l2.500 2.500M12 21l-2.500-2.500M12 21l2.500-2.500M3 12l2.500-2.500M3 12l2.500 2.500M21 12l-2.500-2.500M21 12l-2.500 2.500',
    fit: 'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5', next: 'M9 5l7 7-7 7', addPage: 'M6 3.500h9l3.500 3.500V20.500H6zM12.200 10v7M8.700 13.500h7', trash: 'M5 7h14M10 7V4.500h4V7M7 7l1 13h8l1-13M10.500 11v5.500M13.500 11v5.500', drop: 'M12 4c3.500 4.200 5.500 7 5.500 9.700a5.500 5.500 0 0 1-11 0C6.500 11 8.500 8.200 12 4z',
  };
  const TOOLS = [['pen', 'Pena', 'P'], ['marker', 'Stabilo', 'S'], ['eraser', 'Penghapus', 'H'], ['text', 'Teks', 'T'], ['hand', 'Geser halaman', 'G']];
  const INKS = { light: [['#1b1b1f', 'Hitam'], ['#1a5fd0', 'Biru'], ['#d23b3b', 'Merah'], ['#1f8a4c', 'Hijau'], ['#d9731a', 'Jingga'], ['#7a4fd0', 'Ungu']], dark: [['#f2f2f2', 'Putih'], ['#8ab8ff', 'Biru'], ['#ff8e8e', 'Merah'], ['#7ad9a0', 'Hijau'], ['#ffb870', 'Jingga'], ['#c3a8ff', 'Ungu']] };
  const MARKERS = [['#fff176', 'Kuning'], ['#b9f6ca', 'Hijau'], ['#f8bbd0', 'Merah muda'], ['#b3e5fc', 'Biru'], ['#ffcc80', 'Jingga'], ['#d1c4e9', 'Ungu']];
  // [ukuran, nama, garis tengah titik di tombolnya]
  const SIZES = {
    pen: [[0.3, '0,3 mm', 3], [0.6, '0,6 mm', 5], [1, '1 mm', 8], [1.8, '1,8 mm', 12]], marker: [[3, '3 mm', 8], [5, '5 mm', 13], [8, '8 mm', 18]],
    eraser: [[7, 'Kecil', 7], [14, 'Sedang', 12], [28, 'Besar', 18]], text: [[10, 'Kecil', 12], [13, 'Sedang', 15], [20, 'Besar', 19], [32, 'Judul', 24]],
  };
  const DEFAULTS = { tool: 'pen', color: { pen: 0, marker: 0, text: 0 }, size: { pen: 0.6, marker: 5, eraser: 14, text: 13 } };

  const plainBrush = {
    flow: 1, pressureOpacity: false, grain: 0, grainScale: 1, aspect: 1, angle: 0, angleJitter: 0, sizeJitter: 0, opacityJitter: 0, scatter: 0, wet: 0, dual: 0, dualScale: 1, grainPressure: 0, tipId: '', custom: false,
  };
  const FAR = 0.6; // BoardFrame.FAR
  /** Kuas untuk alat tool setebal mm milimeter di halaman berkerapatan page.mm (BrushSettings.onPage). */
  function brushFor(tool, mm, color, page) {
    const f = page.fine;
    const size = Math.round(mm * page.mm * 1000) / 1000;
    const json = tool === 'marker'
      ? { ...plainBrush, id: 'highlighter', name: 'Stabilo', size, color, hardness: 0.9, spacing: 0.04, minSizeRatio: 0.08, sizePressure: false, aspect: 0.3, angle: 90 }
      : { ...plainBrush, id: 'note_pen', name: 'Bolpoin', size, color, hardness: 0.95, spacing: 0.06, minSizeRatio: 0.7, sizePressure: true };
    json.curve = true;
    if (f !== 1) Object.assign(json, { px: f, grainScale: f, dualScale: f });
    return A.brushOf(json);
  }

  /** Penghalus getaran One Euro, sama dengan InkFilter tingkat Ringan. */
  class Steady {
    constructor(x, y, p, time) { Object.assign(this, { x, y, p, rx: x, ry: y, vx: 0, vy: 0, time }); }
    feed(nx, ny, np, time) {
      const dt = Math.max(1, time - this.time) / 1000;
      const a = (hz) => dt / (dt + 1 / (2 * Math.PI * hz));
      this.time = time;
      this.p += (np - this.p) * a(14);
      this.vx += ((nx - this.rx) / PX_PER_MM / dt - this.vx) * a(20);
      this.vy += ((ny - this.ry) / PX_PER_MM / dt - this.vy) * a(20);
      this.rx = nx; this.ry = ny;
      const k = a(10 + 0.45 * Math.hypot(this.vx, this.vy));
      this.x += (nx - this.x) * k;
      this.y += (ny - this.y) * k;
    }
  }

  /** Goresan panjang dipotong supaya muat dikirim; potongannya berbagi satu titik jadi tetap tersambung. */
  function pieces(s) {
    if (s.n <= MAX_POINTS) return [s];
    const out = [];
    for (let from = 0; from < s.n - 1; from += MAX_POINTS - 1) {
      const to = Math.min(s.n, from + MAX_POINTS);
      out.push(new A.InkStroke(newSeed(), s.brush, s.pts.slice(from * 3, to * 3), s.tilt?.slice(from, to) || null));
    }
    return out;
  }

  const addPayload = (l, s) => {
    const p = new Array(s.pts.length);
    for (let i = 0; i < p.length; i++) p[i] = i % 3 === 2 ? Math.round(s.pts[i] * 1000) / 1000 : tenth(s.pts[i]);
    return { l: l.id, ln: l.name, b: s.brush.json, p, e: 0, s: A.longJson(s.seed), ...(s.tilt ? { t: [...s.tilt].map((t) => Math.round(t * 1000) / 1000) } : {}) };
  };

  // ------------------------------------------------------------------ editor

  /**
   * Buka halaman pageId untuk ditulis. ctx = { el, icon, ICONS, me, nb, request, onPage(id), onPreview(id, preview), onClose({ page, changed }) }.
   * Mengembalikan { event(nama, data), close(), destroy() }.
   */
  function open(ctx, pageId) {
    const { el, icon } = ctx;
    Object.assign(ctx.ICONS, ICON);
    const queue = queueFor(ctx);
    const base = `/notebooks/${ctx.nb.id}`;
    const history_ = new Map(); // halaman -> { undo, redo }
    const mine = new Set(); // id operasi yang dibuat di sini: sudah tampil, jadi dilewati saat kembali dari server
    const journal = []; // ubahan sendiri: { page, id?, type?, payload?, seed?, thing?, acked }
    const due = new Set(); // halaman yang pratinjaunya perlu dibuat ulang
    let prefs = structuredClone(DEFAULTS);
    try { const p = JSON.parse(localStorage.getItem(PREFS)); prefs = { tool: TOOLS.some((t) => t[0] === p.tool) ? p.tool : 'pen', color: { ...prefs.color, ...p.color }, size: { ...prefs.size, ...p.size } }; } catch { /* pilihan awal */ }

    let pages = [];
    let doc = null; // { id, page, seq, asset }
    let loading = 0;
    let gone = false;
    let pagesChanged = false;
    let sawPen = false;
    let act = null; // gerakan yang sedang berlangsung
    let editing = null; // teks yang sedang diketik
    let space = false;
    const pointers = new Map();

    // ---- tampilan
    const paper = el('canvas', { class: 'ed-canvas' });
    const live = el('canvas', { class: 'ed-canvas ed-live' });
    const words = el('div', { class: 'ed-words' });
    const note = el('p', { class: 'ed-note' });
    const stage = el('div', { class: 'ed-stage', role: 'application', 'aria-label': 'Halaman, tulis di sini' }, paper, live, words, note);
    const g = paper.getContext('2d');
    const o = live.getContext('2d');
    const btn = (name, label, onclick, extra = {}) => el('button', { type: 'button', class: 'btn icon-btn quiet', 'aria-label': label, title: label, onclick, ...extra }, icon(name));
    const back = el('button', { type: 'button', class: 'btn quiet ed-done', 'aria-label': 'Selesai menulis', onclick: () => history.back() }, icon('back'), el('span', { text: 'Selesai' }));
    const prev = btn('back', 'Halaman sebelumnya', () => step(-1));
    const next = btn('next', 'Halaman berikutnya', () => step(1));
    const add = btn('addPage', 'Tambah halaman sesudah ini', () => addPage());
    const undoBtn = btn('undo', 'Urungkan', () => undo(true));
    const redoBtn = btn('redo', 'Ulangi', () => undo(false));
    const where = el('b', {});
    const status = el('small', {});
    const toast = el('div', { class: 'ed-toast', role: 'status', hidden: true });
    const options = el('div', { class: 'ed-options' });
    const toolButtons = TOOLS.map(([id, label, key]) => btn(id, `${label} (${key})`, () => setTool(id), { 'data-tool': id }));
    const zoomText = el('button', { type: 'button', class: 'btn quiet ed-zoom', 'aria-label': 'Paskan ke layar', title: 'Paskan ke layar', onclick: () => { fit(); redraw(); } });
    const bar = el('div', { class: 'ed-tools', role: 'toolbar', 'aria-label': 'Alat tulis' }, options, el('div', { class: 'ed-row' }, toolButtons, el('span', { class: 'sep' }), zoomText));
    // Menekan tombol tidak boleh menutup papan ketik saat sedang mengetik di halaman.
    bar.addEventListener('pointerdown', (e) => { if (editing && !e.target.closest('input')) e.preventDefault(); });
    bar.addEventListener('mousedown', (e) => { if (editing && !e.target.closest('input')) e.preventDefault(); });
    const root = el('div', { class: 'editor', role: 'dialog', 'aria-modal': 'true', 'aria-label': `Menulis di ${ctx.nb.title}` },
      el('header', { class: 'ed-bar' }, back, el('div', { class: 'ed-pages' }, prev, el('div', { class: 'ed-where' }, where, status), next, add), el('div', { class: 'ed-undo' }, undoBtn, redoBtn)),
      stage, bar, toast);
    const outside = document.getElementById('app');
    outside.inert = true;
    document.body.append(root);
    document.documentElement.classList.add('writing');

    let toastTimer = null;
    function tell(text) {
      toast.textContent = text;
      toast.hidden = false;
      clearTimeout(toastTimer);
      toastTimer = setTimeout(() => { toast.hidden = true; }, 6000);
    }

    const STATES = { saved: 'Tersimpan', saving: 'Menyimpan…', offline: 'Belum terkirim, dicoba lagi', blocked: 'Tidak bisa disimpan' };
    function setState(s) {
      status.textContent = doc ? STATES[s] : '';
      status.classList.toggle('bad', s === 'offline' || s === 'blocked');
      status.title = s === 'offline' ? 'Tulisanmu aman di browser ini dan dikirim begitu tersambung.' : '';
    }

    // ---- letak halaman di layar: piksel kanvas = piksel halaman * k + (x, y)
    const view = { k: 1, x: 0, y: 0 };
    let dpr = 1;
    const css = () => view.k / dpr;
    /** Papan yang dilihat dari jauh: pena dan huruf baru ikut membesar, sama dengan di aplikasi (BoardFrame.far). */
    const far = () => (doc.page.open ? Math.max(1, FAR / ((css() * doc.page.mm) / PX_PER_MM)) : 1);
    const toPage = (x, y) => [(x * dpr - view.x) / view.k, (y * dpr - view.y) / view.k];
    const room = () => ({ w: paper.width, h: paper.height, bottom: (bar.offsetHeight + 24) * dpr });

    function resize() {
      const r = stage.getBoundingClientRect();
      if (!r.width || !r.height) return;
      const old = dpr;
      dpr = Math.min(window.devicePixelRatio || 1, 2.5);
      const [w, h] = [Math.round(r.width * dpr), Math.round(r.height * dpr)];
      if (paper.width === w && paper.height === h) return;
      const shift = paper.width && doc ? (w - (paper.width * dpr) / old) / 2 : 0;
      paper.width = live.width = w;
      paper.height = live.height = h;
      view.k *= dpr / old; view.x = view.x * (dpr / old) + shift; view.y *= dpr / old;
      if (doc) { clamp(); redraw(); }
    }

    function fit() {
      if (!doc) return;
      const { w, h, bottom } = room();
      const p = doc.page;
      const gap = 16 * dpr;
      if (p.open) {
        const f = p.frame;
        view.k = Math.min((w - gap * 2) / (f[2] - f[0]), (h - bottom - gap) / (f[3] - f[1]));
        view.x = w / 2 - ((f[0] + f[2]) / 2) * view.k;
        view.y = (h - bottom) / 2 - ((f[1] + f[3]) / 2) * view.k;
      } else {
        view.k = Math.min(w - (w > 700 * dpr ? gap * 3 : gap), 980 * dpr) / p.width;
        view.x = (w - p.width * view.k) / 2;
        view.y = gap;
      }
      clamp();
    }

    function clamp() {
      const p = doc.page;
      const { w, h, bottom } = room();
      const least = p.open ? 0.03 * dpr / p.fine : Math.min(w / p.width, h / p.height) * 0.4;
      const most = (6 * dpr) / p.fine;
      if (view.k < least || view.k > most) { const k = Math.min(most, Math.max(least, view.k)); const [cx, cy] = [w / 2, h / 2]; view.x = cx - ((cx - view.x) * k) / view.k; view.y = cy - ((cy - view.y) * k) / view.k; view.k = k; }
      if (p.open) return;
      const [pw, ph, gap] = [p.width * view.k, p.height * view.k, 16 * dpr];
      view.x = pw <= w ? (w - pw) / 2 : Math.min(gap, Math.max(w - pw - gap, view.x));
      view.y = ph <= h - bottom - gap ? gap : Math.min(gap, Math.max(h - ph - bottom, view.y));
    }

    function zoomAt(x, y, k) {
      const [cx, cy] = [x * dpr, y * dpr];
      view.x = cx - ((cx - view.x) * k) / view.k;
      view.y = cy - ((cy - view.y) * k) / view.k;
      view.k = k;
      clamp();
      move();
    }

    // ---- menggambar
    let helper = null;
    const scratch = (w, h) => { if (!helper) helper = A.canvasOf(w, h); if (helper.width !== w || helper.height !== h) { helper.width = w; helper.height = h; } return helper; };
    let pending = null; // 'all' atau kotak halaman yang perlu digambar ulang
    let frame = 0;
    let cost = 0;
    let shot = null; // potret layar untuk menggeser halaman yang berat
    let settle = null;
    const deskColor = () => getComputedStyle(root).getPropertyValue('--desk').trim() || '#e7e9ef';
    const seen = () => [-view.x / view.k, -view.y / view.k, (paper.width - view.x) / view.k, (paper.height - view.y) / view.k];

    function redraw(box = 'all') {
      if (!doc) return;
      pending = pending === 'all' || box === 'all' ? 'all' : A.join(pending, box);
      frame ||= requestAnimationFrame(render);
    }

    /** Tampilan digeser atau diperbesar: halaman yang berat memakai potretnya dulu, lalu digambar tajam saat berhenti. */
    function move() {
      placeWords();
      if (cost < 14) { redraw(); return; }
      if (!shot) { shot = { canvas: A.canvasOf(paper.width, paper.height), k: view0.k, x: view0.x, y: view0.y }; shot.canvas.getContext('2d').drawImage(paper, 0, 0); }
      frame ||= requestAnimationFrame(render);
      clearTimeout(settle);
      settle = setTimeout(() => { shot = null; redraw(); }, 130);
    }
    let view0 = { ...view }; // letak saat terakhir digambar tajam

    function render() {
      frame = 0;
      if (!doc || !paper.width) return;
      if (shot) {
        const r = view.k / shot.k;
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.fillStyle = doc.page.open ? A.css(doc.page.background) : deskColor();
        g.fillRect(0, 0, paper.width, paper.height);
        g.setTransform(r, 0, 0, r, view.x - shot.x * r, view.y - shot.y * r);
        g.drawImage(shot.canvas, 0, 0);
        renderLive();
        return;
      }
      const area = pending;
      pending = null;
      if (area) {
        const hidden = editing?.thing ? new Set([editing.thing.seed]) : null;
        if (area === 'all') {
          const t = performance.now();
          doc.page.draw(g, view, seen(), { hidden, scratch, desk: deskColor() });
          cost = performance.now() - t;
          view0 = { ...view };
        } else if (A.meets(area, seen())) {
          const m = 2;
          const [l, t] = [Math.floor(area[0] * view.k + view.x) - m, Math.floor(area[1] * view.k + view.y) - m];
          const [r, b] = [Math.ceil(area[2] * view.k + view.x) + m, Math.ceil(area[3] * view.k + view.y) + m];
          g.save();
          g.setTransform(1, 0, 0, 1, 0, 0);
          g.beginPath();
          g.rect(l, t, r - l, b - t);
          g.clip();
          doc.page.draw(g, view, [(l - view.x) / view.k, (t - view.y) / view.k, (r - view.x) / view.k, (b - view.y) / view.k], { hidden, scratch, desk: deskColor() });
          g.restore();
        }
      }
      renderLive();
      zoomText.textContent = `${Math.round((css() * doc.page.mm / PX_PER_MM) * 100)}%`;
    }

    /** Goresan yang sedang ditulis, di kanvas sendiri supaya halaman tidak digambar ulang tiap titik. */
    function renderLive() {
      o.setTransform(1, 0, 0, 1, 0, 0);
      o.clearRect(0, 0, live.width, live.height);
      if (act?.kind === 'ink') {
        const p = doc.page;
        const see = act.layer.name === A.MARKER;
        live.style.mixBlendMode = see ? (p.dark ? 'screen' : 'multiply') : '';
        live.style.opacity = act.layer.opacity;
        o.setTransform(view.k, 0, 0, view.k, view.x, view.y);
        o.save();
        if (!p.open) { o.beginPath(); o.rect(0, 0, p.width, p.height); o.clip(); }
        new A.InkStroke('0', act.brush, act.pts).draw(o);
        o.restore();
      } else {
        live.style.mixBlendMode = '';
        live.style.opacity = 1;
        if (act?.kind === 'erase') {
          o.beginPath();
          o.arc(act.at[0] * dpr, act.at[1] * dpr, prefs.size.eraser * dpr, 0, Math.PI * 2);
          o.fillStyle = 'rgba(128,128,140,.18)';
          o.strokeStyle = 'rgba(100,100,112,.8)';
          o.lineWidth = dpr;
          o.fill();
          o.stroke();
        }
      }
    }

    // ---- memuat halaman
    const say = (text) => { note.textContent = text; note.hidden = !text; };

    async function pull(id, after) {
      const ops = [];
      let at = after;
      for (;;) {
        const res = await ctx.request(`${base}/ops?after=${at}&page_id=${id}&limit=2000`);
        const r = A.parse(await res.text());
        ops.push(...r.ops);
        if (Object.values(r.snapshot_required || {}).includes(id)) return { ops, next: at, stale: true };
        at = Math.max(at, r.next_after ?? r.head_seq ?? at);
        if (!r.has_more) return { ops, next: at };
      }
    }

    async function load(id, { quiet = false } = {}) {
      const turn = ++loading;
      const since = Date.now();
      if (!quiet) {
        commitText();
        leavePage();
        doc = null;
        say('Memuat halaman…');
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, paper.width, paper.height);
        renderLiveSafe();
      }
      try {
        let fresh = await queue.pages();
        for (let round = 0; ; round++) {
          pages = fresh;
          const info = pages.find((p) => p.id === id);
          if (!info) { if (turn === loading) missing(id); return; }
          let page;
          let seq = 0;
          const papers = info.paper || ctx.nb.paper || {};
          try {
            if (info.snapshot) { page = await A.Page.read(await queue.bytes(info.snapshot.asset_id), papers); seq = info.snapshot.seq; } else page = A.Page.blank(papers);
          } catch (err) {
            if (err.status !== 404 || round > 2) throw err;
            fresh = await queue.pages(); // berkasnya baru saja diganti perangkat lain
            continue;
          }
          const got = await pull(id, seq);
          if (got.stale && round < 3) { fresh = await queue.pages(); continue; }
          if (turn !== loading || gone) return;
          const known = new Set();
          got.ops.forEach((op) => { known.add(op.client_op_id); page.apply(op.type, op.payload); });
          const kept = queue.of(id);
          // Sisa kunjungan sebelumnya yang belum terkirim, lalu ubahan sesi ini yang mungkin belum ikut terbaca di atas.
          const own = journal.filter((j) => j.page === id && (!j.acked || j.acked >= since));
          for (const i of kept) if (!own.some((j) => (i.id ? j.id === i.id : j.seed === i.seed))) own.push(i.kind === 'op' ? { id: i.id, type: i.type, payload: A.parse(i.payload) } : { seed: i.seed, thing: i.head ? new A.Thing({ head: i.head, seed: i.seed, points: Float32Array.from(i.points) }) : null });
          kept.forEach((i) => { if (i.id) mine.add(i.id); });
          own.forEach((j) => { if (j.id) { if (!known.has(j.id)) page.apply(j.type, j.payload); } else page.putThing(j.seed, j.thing); });
          doc = { id, page, seq: got.next, asset: info.snapshot?.asset_id || null };
          break;
        }
      } catch (err) {
        if (turn !== loading || gone || err.status === 401) return;
        if (quiet) { reloadSoon(3000); return; }
        say(err.status === 403 || err.status === 404 ? 'Halaman ini tidak bisa dibuka.' : 'Halaman belum bisa dimuat. Periksa internetmu, lalu tunggu sebentar.');
        if (err.status !== 403 && err.status !== 404) setTimeout(() => { if (turn === loading && !gone) load(id); }, 4000);
        return;
      }
      say('');
      if (!quiet) { fit(); ctx.onPage(id); }
      setState(queue.state());
      syncBars();
      if (!quiet && !doc.page.writable) tell('Tulisan di halaman ini dibuat aplikasi versi lama, jadi hanya bisa dilihat. Halaman lain tetap bisa ditulisi.');
      redraw();
    }
    const renderLiveSafe = () => { o.setTransform(1, 0, 0, 1, 0, 0); o.clearRect(0, 0, live.width, live.height); };

    function missing(id) {
      tell('Halaman ini sudah dihapus anggota lain.');
      pagesChanged = true;
      const at = Math.min(pages.length - 1, Math.max(0, lastIndex));
      if (pages[at] && pages[at].id !== id) load(pages[at].id); else history.back();
    }
    let lastIndex = 0;

    let reloadTimer = null;
    function reloadSoon(ms = 400) {
      clearTimeout(reloadTimer);
      reloadTimer = setTimeout(() => { if (gone || !doc) return; if (act || editing) reloadSoon(600); else load(doc.id, { quiet: true }); }, ms);
    }

    let pulling = false;
    let pullTimer = null;
    function pullSoon(ms = 120) {
      clearTimeout(pullTimer);
      pullTimer = setTimeout(async () => {
        if (gone || !doc) return;
        if (pulling) { pullSoon(300); return; }
        pulling = true;
        const now = doc;
        try {
          const got = await pull(now.id, now.seq);
          if (doc === now) {
            if (got.stale) reloadSoon(0);
            else {
              now.seq = got.next;
              for (const op of got.ops) if (!mine.has(op.client_op_id)) { const box = now.page.apply(op.type, op.payload); if (box) redraw(box); }
            }
          }
        } catch { /* dicoba lagi di putaran berikutnya */ }
        pulling = false;
      }, ms);
    }

    // ---- mengubah halaman
    function record(entry) { journal.push(entry); if (journal.length > 4000) journal.splice(0, 1000); }

    function sendOp(type, payload) {
      const id = crypto.randomUUID();
      mine.add(id);
      record({ page: doc.id, id, type, payload, acked: 0 });
      queue.put(`o.${id}`, { kind: 'op', id, type, page: doc.id, payload: A.stringify(payload) });
    }

    function addStrokes(layer, strokes) {
      let box = null;
      for (const s of strokes) {
        if (layer.ink.some((x) => x.is(s))) continue;
        layer.ink.push(s);
        box = A.join(box, s.box);
        sendOp('stroke.add', addPayload(layer, s));
      }
      return box;
    }

    function dropStrokes(layer, strokes) {
      let box = null;
      const gone_ = new Set(layer.ink.filter((x) => strokes.some((s) => x.seed === s.seed && x.is(s))));
      if (!gone_.size) return null;
      gone_.forEach((s) => { box = A.join(box, s.box); });
      layer.ink = layer.ink.filter((x) => !gone_.has(x));
      sendRemoval(layer, [...gone_]);
      return box;
    }

    function sendRemoval(layer, strokes) {
      const keys = strokes.map((s) => [A.longJson(s.seed), tenth(s.pts[0]), tenth(s.pts[1]), s.n]);
      for (let i = 0; i < keys.length; i += 800) sendOp('stroke.remove', { l: layer.id, ln: layer.name, k: keys.slice(i, i + 800) });
    }

    function putThing(seed, thing) {
      const old = doc.page.putThing(seed, thing);
      for (let i = journal.length - 1; i >= 0; i--) if (journal[i].seed === seed) journal.splice(i, 1);
      record({ page: doc.id, seed, thing, acked: 0 });
      queue.put(`b.${doc.id}.${seed}`, { kind: 'thing', page: doc.id, seed, head: thing ? thing.head : null, points: thing ? [...thing.points] : null });
      return thing && old ? A.join(old.box, thing.box) : (thing || old)?.box || null;
    }

    const stacks = () => { if (!history_.has(doc.id)) history_.set(doc.id, { undo: [], redo: [] }); return history_.get(doc.id); };

    /** Catat ubahan untuk Urungkan. steps: { kind:'add'|'remove', l, ln, strokes } atau { kind:'thing', seed, before, after }. */
    function remember(...steps) {
      const s = stacks();
      s.undo.push(steps);
      if (s.undo.length > 200) s.undo.shift();
      s.redo = [];
      touched();
    }

    function touched() {
      due.add(doc.id);
      previewSoon();
      syncBars();
    }

    function undo(backwards) {
      if (!doc || act) return;
      if (editing) { commitText(); if (backwards) return; }
      const s = stacks();
      const steps = (backwards ? s.undo : s.redo).pop();
      if (!steps) return;
      (backwards ? s.redo : s.undo).push(steps);
      for (const t of backwards ? [...steps].reverse() : steps) {
        let box = null;
        if (t.kind === 'thing') box = putThing(t.seed, backwards ? t.before : t.after);
        else {
          const layer = doc.page.layer(t.l, t.ln);
          if (layer?.ink) box = (t.kind === 'add') !== backwards ? addStrokes(layer, t.strokes) : dropStrokes(layer, t.strokes);
        }
        if (box) redraw(box);
      }
      touched();
    }

    // ---- pratinjau untuk penampil dan rak
    let previewTimer = null;
    function previewSoon() {
      clearTimeout(previewTimer);
      previewTimer = setTimeout(() => { if (act || editing || queue.size) { if (!gone) previewSoon(); } else if (doc) sendPreview(doc); }, PREVIEW_IDLE_MS);
    }

    async function sendPreview(d) {
      if (!due.has(d.id)) return;
      due.delete(d.id);
      if (!d.page.simple) return; // ada layer yang tidak bisa digambar di sini; biar aplikasi yang membuatnya
      try {
        const p = d.page;
        const f = p.frame;
        const side = p.open ? Math.min(3200, Math.max(1600, Math.max(f[2] - f[0], f[3] - f[1]) * 3)) : 1600;
        const { canvas } = p.picture(side);
        const blob = await new Promise((done) => { canvas.toBlob(done, 'image/jpeg', 0.85); });
        const text = p.textLines.slice(0, 1000);
        const asset_id = await queue.upload(blob, 'thumbnail', 'pratinjau.jpg');
        const old = pages.find((x) => x.id === d.id)?.preview;
        const body = { asset_id, width: Math.round(f[2] - f[0]), height: Math.round(f[3] - f[1]), updated_at: Math.max(Date.now(), (old?.updated_at || 0) + 1), text, keep_text: true, ...(p.open ? { left: Math.round(f[0]), top: Math.round(f[1]) } : {}) };
        const res = await ctx.request(`${base}/pages/${d.id}/preview`, { method: 'PUT', body: JSON.stringify(body) });
        ctx.onPreview(d.id, (await res.json()).preview);
      } catch { due.add(d.id); }
    }

    /** Halaman ditinggalkan: kirim sisanya di belakang layar. */
    function leavePage() {
      clearTimeout(previewTimer);
      if (doc && due.has(doc.id)) { const d = doc; queue.drain().then(() => sendPreview(d)); }
    }

    // ---- berpindah dan menambah halaman
    const index = () => pages.findIndex((p) => p.id === doc?.id);
    function step(by) {
      const to = pages[index() + by];
      if (doc && to) load(to.id);
    }

    let adding = false;
    async function addPage() {
      if (!doc || adding) return;
      adding = true;
      syncBars();
      commitText();
      try {
        const here = pages[index()];
        const same = doc.page.copyable;
        const source = same && here.snapshot ? await queue.bytes(doc.asset) : null;
        const nb = (await ctx.request(base).then((r) => r.json())).data;
        const made = (await ctx.request(`${base}/pages`, { method: 'POST', body: JSON.stringify({ position: index() + 1, paper: same || here.paper || nb.paper || null, client_ref: crypto.randomUUID() }) }).then((r) => r.json())).data;
        pagesChanged = true;
        if (source) {
          const { blob } = await A.emptyLike(source, `${ctx.nb.title}`);
          const asset = await queue.upload(await blob(), 'snapshot', 'halaman.zip');
          // Kalau perangkat lain sudah lebih dulu mengisi halamannya, punya mereka yang dipakai.
          await ctx.request(`${base}/pages/${made.id}/snapshots`, { method: 'POST', body: JSON.stringify({ asset_id: asset, seq: nb.head_seq, base_asset_id: null }) }).catch((err) => { if (err.status !== 409) throw err; });
        }
        await load(made.id);
        due.add(made.id);
        previewSoon();
      } catch (err) { tell(err.status === 422 ? err.message : 'Halaman belum bisa ditambah. Periksa internetmu, lalu coba lagi.'); if (pagesChanged && !doc) load(pages[0].id); }
      adding = false;
      syncBars();
    }

    // ---- pilihan alat
    const inks = () => INKS[doc?.page.dark ? 'dark' : 'light'];
    const swatches = (tool) => (tool === 'marker' ? MARKERS : inks());
    const colorOf = (tool) => { const c = prefs.color[tool]; return typeof c === 'string' ? c : (swatches(tool)[c] || swatches(tool)[0])[0]; };
    const savePrefs = () => { try { localStorage.setItem(PREFS, JSON.stringify(prefs)); } catch { /* tidak apa-apa */ } };
    const ptSize = (t) => (t.z / far() / doc.page.mm / 25.4) * 72;

    function setTool(id) {
      if (id !== 'text') commitText();
      prefs.tool = id;
      savePrefs();
      syncBars();
    }

    function pick(kind, value) {
      const tool = prefs.tool;
      if (editing) { restyle(kind, value); if (kind === 'color') prefs.color.text = value; else prefs.size.text = value; } else prefs[kind][tool] = value;
      savePrefs();
      syncBars();
    }

    function syncBars() {
      const i = index();
      if (i >= 0) lastIndex = i;
      where.textContent = i >= 0 ? `${i + 1} / ${pages.length}` : '…';
      where.setAttribute('aria-label', i >= 0 ? `Halaman ${i + 1} dari ${pages.length}` : 'Memuat');
      prev.disabled = i <= 0;
      next.disabled = i < 0 || i >= pages.length - 1;
      add.disabled = !doc || adding;
      const s = doc ? stacks() : { undo: [], redo: [] };
      undoBtn.disabled = !s.undo.length && !editing;
      redoBtn.disabled = !s.redo.length;
      const tool = prefs.tool;
      stage.dataset.tool = tool;
      toolButtons.forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.tool === tool)));
      const row = [];
      if (tool === 'hand') row.push(el('span', { class: 'ed-hint', text: 'Seret untuk menggeser. Cubit atau Ctrl + roda untuk memperbesar.' }));
      else {
        if (SIZES[tool] && tool !== 'eraser') {
          const now = tool === 'text' && editing ? A.hexOf(editing.t.c) : colorOf(tool);
          const list = swatches(tool);
          row.push(...list.map(([hex, name], n) => el('button', { type: 'button', class: 'ed-color', 'aria-label': name, title: name, 'aria-pressed': String(hex === now), onclick: () => pick('color', n) }, el('span', { style: { background: hex } }))));
          const own = !list.some(([hex]) => hex === now);
          row.push(el('label', { class: `ed-color ed-own${own ? ' on' : ''}`, title: 'Warna lain' }, el('span', { style: own ? { background: now } : {} }), el('input', { type: 'color', value: now, 'aria-label': 'Warna lain', onchange: (e) => pick('color', e.target.value) })));
          row.push(el('span', { class: 'sep' }));
        }
        const near = editing ? ptSize(editing.t) : prefs.size[tool];
        const best = SIZES[tool].reduce((a, b) => (Math.abs(b[0] - near) < Math.abs(a[0] - near) ? b : a));
        row.push(...SIZES[tool].map((z) => el('button', { type: 'button', class: 'ed-size', 'aria-label': `${tool === 'text' ? 'Huruf' : 'Ukuran'} ${z[1]}`, title: z[1], 'aria-pressed': String(z === best), onclick: () => pick('size', z[0]) },
          tool === 'text' ? el('span', { class: 'ed-letter', style: { fontSize: `${z[2]}px` }, text: 'A' }) : el('span', { class: 'ed-dot', style: { width: `${z[2]}px`, height: `${z[2]}px` } }))));
        if (editing) row.push(el('span', { class: 'sep' }), btn('trash', 'Hapus teks ini', () => { editing.area.value = ''; commitText(); }));
      }
      options.replaceChildren(...row);
    }

    // ---- teks
    const quadOf = ([a, b, c, d, e, f], w, h) => [[0, 0], [w, 0], [w, h], [0, h]].flatMap(([x, y]) => [a * x + c * y + e, b * x + d * y + f]);

    function textAt(x, y) {
      const list = doc.page.things;
      for (let i = list.length - 1; i >= 0; i--) {
        const t = list[i];
        const p = t.isText && t.inside(x, y);
        const slack = t.isText ? (t.obj.t.z || 0) * 0.2 : 0;
        if (p && p[0] >= -slack && p[1] >= -slack && p[0] <= t.obj.w + slack && p[1] <= t.obj.h + slack) return t;
      }
      return null;
    }

    /** Teks hanya bisa disimpan di halaman yang berkasnya sudah ada di server. */
    function canType() {
      if (doc.asset) return true;
      tell('Teks belum bisa dipakai di halaman ini. Buka dulu halamannya sekali di aplikasi, atau pakai pena.');
      return false;
    }

    function openText(thing, x, y) {
      commitText();
      if (!canType()) return;
      const p = doc.page;
      let t;
      let matrix;
      if (thing) { t = { z: 33, ...thing.obj.t }; t.c ??= A.colorInt(inks()[0][0]); matrix = thing.matrix; } else {
        const z = Math.round((prefs.size.text / 72) * 25.4 * p.mm * far() * 100) / 100;
        const left = Math.max(0, p.open ? x : Math.min(x, p.width - z * 4));
        const width = p.open ? 175 * p.mm * far() : Math.max(z * 4, p.width - left - 8 * p.mm);
        t = { s: '', z, c: A.colorInt(colorOf('text')), w: z, m: Math.round(width) };
        matrix = [1, 0, 0, 1, p.open ? x : left, y - z * 0.6];
      }
      const area = el('textarea', { class: 'ed-text', 'aria-label': 'Teks di halaman', spellcheck: 'false', autocapitalize: 'sentences', maxlength: 8000, rows: 1, oninput: () => { sizeText(); keepVisible(); }, onkeydown: (e) => { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); commitText(); } } });
      area.value = t.s || '';
      editing = { thing, t, matrix, area, start: t };
      words.append(area);
      sizeText();
      placeWords();
      syncBars();
      if (thing) redraw(thing.box);
      area.focus({ preventScroll: true });
      area.setSelectionRange(area.value.length, area.value.length);
      keepVisible();
    }

    function sizeText() {
      const { t, area } = editing;
      const u = 1 / doc.page.fine; // huruf di papan tulis kecil sekali dalam piksel halaman; browser punya ukuran huruf terkecil
      const now = { ...A.retext(t, area.value || ' ') };
      const box = A.fitText(now);
      const pad = (t.d || 0) * u;
      const side = Math.max(...(t.p || [[0]]).map((p) => p?.[0] || 0));
      Object.assign(area.style, {
        width: `${(t.m > 0 ? Math.min(t.m, Math.max(box.w + t.z, t.z * 3)) : box.w) * u}px`, height: `${(box.h + t.z * 0.1) * u}px`, padding: `${pad}px`, fontSize: `${t.z * u}px`, lineHeight: String(1.1718 * (t.l || 1)),
        fontFamily: A.family(t.f), color: A.css(t.c), background: (t.g || 0) >>> 24 ? A.css(t.g) : 'transparent', textAlign: ['left', 'center', 'right'][side] || 'left', whiteSpace: t.m > 0 && box.w < t.m * 0.98 ? 'pre' : 'pre-wrap',
        outlineWidth: `${1.5 / css() * u}px`, outlineOffset: `${4 / css() * u}px`,
      });
    }

    function placeWords() {
      if (!editing) return;
      const [a, b, c, d, e, f] = editing.matrix;
      const k = css();
      const u = doc.page.fine;
      editing.area.style.transform = `matrix(${a * k * u},${b * k * u},${c * k * u},${d * k * u},${e * k + view.x / dpr},${f * k + view.y / dpr})`;
      editing.area.style.outlineWidth = `${1.5 / k / u}px`;
      editing.area.style.outlineOffset = `${4 / k / u}px`;
    }

    /** Papan ketik di HP menutup separuh layar: angkat halaman supaya teksnya tetap terlihat. */
    function keepVisible() {
      if (!editing || !window.visualViewport) return;
      const r = editing.area.getBoundingClientRect();
      const top = stage.getBoundingClientRect().top;
      const bottom = Math.min(window.visualViewport.offsetTop + window.visualViewport.height, bar.getBoundingClientRect().top) - 16;
      if (r.bottom <= bottom && r.top >= top) return;
      const by = r.bottom > bottom ? Math.max(bottom - r.bottom, top + 16 - r.top) : top + 16 - r.top;
      view.y += by * dpr;
      move();
    }

    function restyle(kind, value) {
      const t = { ...editing.t };
      const key = kind === 'color' ? 'c' : 'z';
      t[key] = kind === 'color' ? A.colorInt(typeof value === 'string' ? value : inks()[value][0]) : Math.round((value / 72) * 25.4 * doc.page.mm * far() * 100) / 100;
      if (t.r) t.r = t.r.map(([n, s]) => { const rest = { ...s }; delete rest[key]; return [n, rest]; });
      editing.t = t;
      sizeText();
      placeWords();
      keepVisible();
    }

    /** Selesai mengetik: simpan bila berubah, hapus bila kosong. */
    function commitText() {
      if (!editing) return;
      const { thing, t, matrix, area, start } = editing;
      const text = area.value.replace(/\r\n?/g, '\n').replace(/\s+$/, '');
      area.remove();
      editing = null;
      let after = null;
      if (text && (!thing || text !== (start.s || '') || t !== start)) {
        const fitted = A.fitText(A.retext(t, text));
        const obj = { ...(thing?.obj || {}), w: fitted.w, h: fitted.h, t: fitted.t };
        after = A.Thing.make(obj, quadOf(matrix, fitted.w, fitted.h), thing?.seed || newSeed());
      }
      if (after || (!text && thing)) {
        const seed = (after || thing).seed;
        const box = putThing(seed, after);
        remember({ kind: 'thing', seed, before: thing || null, after });
        redraw(box);
      } else if (thing) redraw(thing.box);
      syncBars();
    }

    // ---- pena, tetikus, dan jari
    const spot = (e) => { const r = stage.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top]; };
    const touches = () => [...pointers.values()].filter((p) => p.type === 'touch');
    const force = (e) => (e.pointerType === 'pen' && e.pressure > 0 ? e.pressure : FINGER);

    function cancel() {
      if (act?.kind === 'erase' && act.gone.length) { act.gone.forEach(([layer, s]) => { if (!layer.ink.includes(s)) layer.ink.push(s); }); redraw(); }
      if (act?.kind === 'drag' && act.moved) { doc.page.putThing(act.thing.seed, act.thing); redraw(); }
      act = null;
      renderLive();
    }

    function down(e) {
      if (!doc || e.target.closest('.ed-text')) return;
      const [x, y] = spot(e);
      pointers.set(e.pointerId, { type: e.pointerType, x, y });
      try { stage.setPointerCapture(e.pointerId); } catch { /* pointer sudah lepas */ }
      if (e.pointerType === 'pen') { sawPen = true; if (act && act.pointer !== e.pointerId) cancel(); }
      if (e.pointerType === 'touch') {
        if (act?.pen) return; // telapak tangan saat pen sedang menulis
        const t = touches();
        if (t.length === 2) {
          cancel();
          const [a, b] = t;
          act = { kind: 'pinch', from: Math.hypot(a.x - b.x, a.y - b.y) || 1, k: view.k, at: toPage((a.x + b.x) / 2, (a.y + b.y) / 2) };
          return;
        }
        if (t.length > 2) return;
      }
      if (act) return;
      const pan = prefs.tool === 'hand' || space || e.button === 1 || (e.pointerType === 'touch' && sawPen && prefs.tool !== 'text');
      if (pan) { act = { kind: 'pan', pointer: e.pointerId, x, y }; stage.classList.add('grabbing'); return; }
      if (e.button !== 0 && e.button !== 5) return;
      const tool = e.pointerType === 'pen' && (e.buttons & 32) ? 'eraser' : prefs.tool;
      const [px, py] = toPage(x, y);
      const inside = doc.page.open || (px >= 0 && py >= 0 && px <= doc.page.width && py <= doc.page.height);
      const pen = e.pointerType === 'pen';
      if (tool === 'text') { act = { kind: 'drag', pointer: e.pointerId, pen, x, y, px, py, thing: editing ? null : textAt(px, py), typing: !!editing, inside, moved: false }; return; }
      if (editing) commitText();
      if (queue.blocked) { tell(queue.blocked); return; }
      if (!doc.page.writable) { tell('Halaman ini hanya bisa dilihat karena dibuat aplikasi versi lama.'); return; }
      if (tool === 'eraser') { act = { kind: 'erase', pointer: e.pointerId, pen, at: [x, y], last: [px, py], gone: [] }; erase(px, py); return; }
      if (!inside) return;
      const name = tool === 'marker' ? A.MARKER : A.INK;
      const layer = doc.page.layer(null, name);
      if (!layer?.ink || layer.locked || !layer.visible) { tell(`Layer ${name} di halaman ini disembunyikan atau dikunci di aplikasi.`); return; }
      act = { kind: 'ink', pointer: e.pointerId, pen, layer, brush: brushFor(tool, prefs.size[tool] * far(), A.colorInt(colorOf(tool)), doc.page), steady: new Steady(x, y, force(e), e.timeStamp), pts: [px, py, force(e)], raw: [x, y] };
      renderLive();
    }

    function erase(px, py) {
      const reach = (prefs.size.eraser * dpr) / view.k;
      let box = null;
      for (const layer of doc.page.ink) {
        if (!layer.visible || layer.locked) continue;
        const hit = layer.ink.filter((s) => !s.erase && s.touches(act.last[0], act.last[1], px, py, reach));
        if (!hit.length) continue;
        const set = new Set(hit);
        layer.ink = layer.ink.filter((s) => !set.has(s));
        hit.forEach((s) => { act.gone.push([layer, s]); box = A.join(box, s.box); });
      }
      act.last = [px, py];
      if (box) redraw(box); else frame ||= requestAnimationFrame(render);
    }

    function motion(e) {
      const p = pointers.get(e.pointerId);
      if (!p || !act) return;
      const [x, y] = spot(e);
      const [dx, dy] = [x - p.x, y - p.y];
      Object.assign(p, { x, y });
      if (act.kind === 'pinch') {
        const [a, b] = touches();
        if (!a || !b) return;
        const [mx, my] = [((a.x + b.x) / 2) * dpr, ((a.y + b.y) / 2) * dpr];
        view.k = (act.k * Math.hypot(a.x - b.x, a.y - b.y)) / act.from;
        view.x = mx - act.at[0] * view.k;
        view.y = my - act.at[1] * view.k;
        clamp();
        move();
        return;
      }
      if (act.pointer !== e.pointerId) return;
      if (act.kind === 'pan') { view.x += dx * dpr; view.y += dy * dpr; clamp(); move(); return; }
      if (act.kind === 'drag') {
        if (!act.thing || (!act.moved && Math.hypot(x - act.x, y - act.y) < 6)) return;
        if (act.thing.obj.x) { if (!act.told) { act.told = true; tell('Teks ini dikunci di aplikasi.'); } return; }
        if (!act.moved && !canType()) { act = null; return; }
        const [px, py] = toPage(x, y);
        const quad = act.thing.quad.map((v, i) => v + (i % 2 ? py - act.py : px - act.px));
        const moved = A.Thing.make(act.thing.obj, quad, act.thing.seed);
        const old = doc.page.putThing(act.thing.seed, moved);
        act.moved = moved;
        redraw(A.join(old?.box || moved.box, moved.box));
        return;
      }
      if (act.kind === 'erase') { act.at = [x, y]; erase(...toPage(x, y)); return; }
      const all = e.getCoalescedEvents?.() || [];
      for (const c of all.length ? all : [e]) {
        const [cx, cy] = spot(c);
        act.raw = [cx, cy];
        act.steady.feed(cx, cy, force(c), c.timeStamp || e.timeStamp);
        const [qx, qy] = toPage(act.steady.x, act.steady.y);
        const n = act.pts.length;
        if (Math.hypot(qx - act.pts[n - 3], qy - act.pts[n - 2]) * css() < 0.4) { act.pts[n - 1] = Math.max(act.pts[n - 1], act.steady.p); continue; }
        act.pts.push(qx, qy, act.steady.p);
      }
      frame ||= requestAnimationFrame(render);
    }

    function up(e) {
      const cancelled = e.type === 'pointercancel';
      pointers.delete(e.pointerId);
      if (!act) return;
      if (act.kind === 'pinch') { if (touches().length < 2) act = null; return; }
      if (act.pointer !== e.pointerId) return;
      stage.classList.remove('grabbing');
      if (cancelled) { cancel(); return; }
      const a = act;
      act = null;
      if (a.kind === 'drag') {
        if (a.moved) {
          const box = putThing(a.thing.seed, a.moved);
          remember({ kind: 'thing', seed: a.thing.seed, before: a.thing, after: a.moved });
          redraw(box);
        } else if (a.typing) commitText();
        else if (a.thing?.obj.x) tell('Teks ini dikunci di aplikasi.');
        else if (a.thing || a.inside) openText(a.thing, a.px, a.py);
      } else if (a.kind === 'erase') {
        const byLayer = new Map();
        a.gone.forEach(([layer, s]) => byLayer.set(layer, [...(byLayer.get(layer) || []), s]));
        const steps = [];
        for (const [layer, strokes] of byLayer) { sendRemoval(layer, strokes); steps.push({ kind: 'remove', l: layer.id, ln: layer.name, strokes }); }
        if (steps.length) remember(...steps);
        renderLive();
      } else if (a.kind === 'ink') {
        // Titik terakhir persis di tempat pen diangkat, supaya ujung hurufnya tidak terpotong penghalusan.
        const [qx, qy] = toPage(...a.raw);
        const n = a.pts.length;
        if (Math.hypot(qx - a.pts[n - 3], qy - a.pts[n - 2]) * css() > 0.4) a.pts.push(qx, qy, a.steady.p);
        const strokes = pieces(new A.InkStroke(newSeed(), a.brush, Float32Array.from(a.pts)));
        const box = addStrokes(a.layer, strokes);
        remember({ kind: 'add', l: a.layer.id, ln: a.layer.name, strokes });
        redraw(box);
        cancelAnimationFrame(frame);
        render();
      }
    }

    function wheel(e) {
      if (!doc) return;
      e.preventDefault();
      if (act) return;
      const [x, y] = spot(e);
      const unit = e.deltaMode === 1 ? 32 : 1;
      if (e.ctrlKey || e.metaKey) { zoomAt(x, y, view.k * Math.exp(-e.deltaY * unit * (Math.abs(e.deltaY) < 40 ? 0.01 : 0.002))); return; }
      view.x -= (e.shiftKey ? e.deltaY : e.deltaX) * unit * dpr;
      view.y -= (e.shiftKey ? 0 : e.deltaY) * unit * dpr;
      clamp();
      move();
    }

    function key(e) {
      if (gone) return;
      const typing = e.target.closest?.('textarea, input');
      const ctrl = e.ctrlKey || e.metaKey;
      const k = e.key.toLowerCase();
      if (typing && !(ctrl && k === 's')) return;
      const done = () => e.preventDefault();
      if (ctrl) {
        if (k === 'z') { done(); undo(!e.shiftKey); } else if (k === 'y') { done(); undo(false); } else if (k === 's') { done(); commitText(); queue.run(true); } else if (k === '0') { done(); fit(); redraw(); } else if (k === '=' || k === '+' || k === '-') { done(); const r = stage.getBoundingClientRect(); zoomAt(r.width / 2, r.height / 2, view.k * (k === '-' ? 1 / 1.25 : 1.25)); }
        return;
      }
      if (e.altKey) return;
      const tool = TOOLS.find((t) => t[2].toLowerCase() === k);
      if (tool) { done(); setTool(tool[0]); return; }
      if (e.key === ' ' && !e.target.closest?.('button')) { done(); space = true; stage.classList.add('grab'); } else if (e.key === 'PageDown') { done(); step(1); } else if (e.key === 'PageUp') { done(); step(-1); } else if (e.key === 'Escape') { done(); if (act) cancel(); else history.back(); }
      else if (e.key === 'Tab') { // fokus tetap di dalam editor
        const all = [...root.querySelectorAll('button:not(:disabled), input')].filter((b) => b.offsetParent);
        const edge = e.shiftKey ? all[0] : all[all.length - 1];
        if (document.activeElement === edge || !root.contains(document.activeElement)) { done(); (e.shiftKey ? all[all.length - 1] : all[0]).focus(); }
      }
    }
    const keyUp = (e) => { if (e.key === ' ') { space = false; stage.classList.remove('grab'); } };

    stage.addEventListener('pointerdown', down);
    stage.addEventListener('pointermove', motion);
    stage.addEventListener('pointerup', up);
    stage.addEventListener('pointercancel', up);
    stage.addEventListener('wheel', wheel, { passive: false });
    stage.addEventListener('contextmenu', (e) => { if (!e.target.closest('.ed-text')) e.preventDefault(); });
    const leaving = (e) => { if (queue.size || editing) { e.preventDefault(); e.returnValue = ''; } };
    const popped = () => close();
    const hiding = () => { if (document.visibilityState === 'hidden') { commitText(); queue.run(true); } };
    window.addEventListener('keydown', key);
    window.addEventListener('keyup', keyUp);
    window.addEventListener('beforeunload', leaving);
    window.addEventListener('popstate', popped);
    document.addEventListener('visibilitychange', hiding);
    window.visualViewport?.addEventListener('resize', keepVisible);
    const watcher = new ResizeObserver(resize);
    watcher.observe(stage);
    const poll = setInterval(() => { if (document.visibilityState === 'visible') pullSoon(0); }, 15000);

    queue.hooks = {
      state: setState, tell, lost: (id) => { if (doc?.id === id) { history_.delete(id); reloadSoon(0); } },
      acked: (item) => { const j = journal.find((x) => (item.id ? x.id === item.id : x.seed === item.seed && x.page === item.page && (x.thing?.head ?? null) === item.head)); if (j) j.acked = Date.now(); },
      stored: (id, asset, from) => { const info = pages.find((p) => p.id === id); if (info?.snapshot) info.snapshot.asset_id = asset; if (doc?.id !== id) return; if (doc.asset !== from) reloadSoon(0); doc.asset = asset; },
      thumb: async (id, from) => {
        if (doc?.id !== id || doc.asset !== from || !doc.page.simple) return null;
        const blob = await new Promise((done) => { doc.page.picture(512).canvas.toBlob(done, 'image/png'); });
        return blob ? new Uint8Array(await blob.arrayBuffer()) : null;
      },
    };

    /** Bongkar tampilannya. Yang belum terkirim tetap dikirim antreannya. */
    function destroy() {
      if (gone) return;
      commitText();
      leavePage();
      gone = true;
      loading++;
      [toastTimer, settle, reloadTimer, pullTimer].forEach(clearTimeout);
      clearInterval(poll);
      watcher.disconnect();
      window.removeEventListener('keydown', key);
      window.removeEventListener('keyup', keyUp);
      window.removeEventListener('popstate', popped);
      document.removeEventListener('visibilitychange', hiding);
      window.visualViewport?.removeEventListener('resize', keepVisible);
      queue.hooks = { ...queue.hooks, state: null, tell: null, lost: null };
      queue.drain(60000).then(() => window.removeEventListener('beforeunload', leaving));
      root.remove();
      outside.inert = false;
      document.documentElement.classList.remove('writing');
    }

    function close() {
      if (gone) return;
      const page = doc?.id || pages[lastIndex]?.id || pageId;
      destroy();
      ctx.onClose({ page, changed: pagesChanged });
    }

    function event(name, data) {
      if (gone) return;
      if (name === 'ops.appended') { if (!data?.inline || !Array.isArray(data.ops) || data.ops.some((x) => x.page_id === doc?.id)) pullSoon(); return; }
      if (name === 'pusher_internal:subscription_succeeded') { pullSoon(); queue.wake(0); return; }
      if (name !== 'notebook.changed') return;
      const d = data?.data || {};
      if (data.kind === 'snapshot.created' && d.page_id === doc?.id && d.asset_id !== doc.asset) reloadSoon();
      if (data.kind === 'pages.changed') {
        pagesChanged = true;
        queue.pages().then((fresh) => { if (gone) return; pages = fresh; if (doc && !pages.some((p) => p.id === doc.id)) missing(doc.id); else syncBars(); }).catch(() => {});
      }
    }

    history.pushState({ editor: true }, '');
    resize();
    syncBars();
    load(pageId);
    stage.focus?.();
    return { event, close: () => history.back(), destroy, get page() { return doc?.id || pageId; } };
  }

  window.PrimaEditor = {
    supported: !!A?.supported && typeof crypto?.randomUUID === 'function',
    open,
    /** Kirim tulisan yang tertinggal dari kunjungan sebelumnya. */
    resume(ctx) { const q = queueFor(ctx); if (q.size) q.wake(500); },
  };
})();
