// Penampil web Prima-Notes: masuk, daftar buku, lihat halaman (gambar pratinjau dari aplikasi),
// daftar isi, rekaman dengan sorotan tulisan dan transkrip, komentar dengan @nama, notifikasi, serta akun.
// Menulis di halaman ada di editor.js, dibuka lewat tombol Tulis untuk pemilik dan editor buku.
// Semua teks dari server dipasang lewat textContent, tidak pernah lewat innerHTML.
(() => {
  'use strict';

  const API = window.DRAWPAINT.api;
  const TOKEN_KEY = 'drawpaint.token';
  const REPLAY_WINDOW_MS = 3000; // sama dengan Replay.WINDOW_MS di aplikasi
  const SEEK_LEAD_MS = 2000; // mulai 2 detik sebelum tulisan, sama dengan aplikasi

  /** Gabungkan kotak goresan yang berdekatan di baris yang sama, supaya sorotannya per kata. Aturannya sama dengan Replay.words di aplikasi. */
  function joinWords(boxes) {
    const out = boxes.map((b) => [...b]);
    const height = (b) => b[3] - b[1];
    const gapX = (a, b) => Math.max(a[0], b[0]) - Math.min(a[2], b[2]);
    const gapY = (a, b) => Math.max(a[1], b[1]) - Math.min(a[3], b[3]);
    const distance = (a, b) => Math.hypot(Math.max(0, gapX(a, b)), Math.max(0, gapY(a, b)));
    const beside = (a, b) => -gapY(a, b) >= Math.min(height(a), height(b)) * 0.5 && gapX(a, b) <= Math.max(height(a), height(b)) * 0.9;
    const join = (i, j) => {
      const [a, b] = [out[i], out[j]];
      out[i] = [Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.max(a[3], b[3])];
      out.splice(j, 1);
    };
    for (let i = 0; i < out.length;) {
      const j = out.findIndex((b, k) => k > i && beside(out[i], b));
      if (j < 0) i += 1; else { join(i, j); i = 0; }
    }
    // Titik, koma, dan tanda kecil lain ikut kata terdekatnya.
    for (let i = 0; i < out.length;) {
      const hosts = out.map((_, k) => k).filter((k) => k !== i && height(out[i]) < height(out[k]) * 0.45)
        .sort((a, b) => distance(out[i], out[a]) - distance(out[i], out[b]));
      if (!hosts.length || distance(out[i], out[hosts[0]]) > height(out[hosts[0]]) * 0.9) i += 1;
      else { join(Math.min(i, hosts[0]), Math.max(i, hosts[0])); i = 0; }
    }
    return out;
  }

  /** Kotak di halaman dalam piksel pratinjaunya; pratinjau papan tulis tidak mulai dari sudut halamannya. */
  const inView = ([l, t, r, b], { left = 0, top = 0 }) => [l - left, t - top, r - left, b - top];

  /** Letak sorotan di atas halaman, sedikit lebih longgar daripada tulisannya. */
  function softBox(bounds, preview) {
    const { width, height } = preview;
    const [l, t, r, b] = inView(bounds, preview);
    const p = Math.min(5, (b - t) * 0.4) + Math.min(b - t, 120) * 0.1;
    return { left: `${((l - p) / width) * 100}%`, top: `${((t - p) / height) * 100}%`, width: `${((r - l + 2 * p) / width) * 100}%`, height: `${((b - t + 2 * p) / height) * 100}%` };
  }

  /** Halaman berkertas gelap perlu sorotan yang ditimpa, bukan dikalikan. */
  function isDark(img) {
    const c = document.createElement('canvas');
    c.width = c.height = 8;
    const g = c.getContext('2d');
    g.drawImage(img, 0, 0, 8, 8);
    const d = g.getImageData(0, 0, 8, 8).data;
    let sum = 0;
    for (let i = 0; i < d.length; i += 4) sum += d[i] * 0.3 + d[i + 1] * 0.59 + d[i + 2] * 0.11;
    return sum / 64 < 102;
  }
  const REFRESH_MS = 20000;
  const MAX_COMMENT = 2000; // sama dengan batas server
  const app = document.getElementById('app');

  let token = localStorage.getItem(TOKEN_KEY);
  let me = null;
  let cleanup = [];
  let alerts = { data: [], unread: 0 };
  let socketId = null; // dikirim sebagai X-Socket-ID supaya perubahan kita sendiri tidak dipantulkan balik
  let realtimeConfig = null;

  // ------------------------------------------------------------------ util

  function el(tag, attrs = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (v === null || v === undefined || v === false) continue;
      if (k === 'class') node.className = v;
      else if (k === 'text') node.textContent = v;
      else if (k === 'ref') v(node);
      else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
      else if (k === 'style') Object.assign(node.style, v);
      else node.setAttribute(k, v === true ? '' : v);
    }
    for (const c of children.flat()) {
      if (c === null || c === undefined || c === false) continue;
      node.append(c instanceof Node ? c : document.createTextNode(String(c)));
    }
    return node;
  }

  const ICONS = {
    back: 'M15 5l-7 7 7 7',
    menu: 'M4 7h16M4 12h16M4 17h10',
    comment: 'M5 5h14a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-8l-5 4v-4H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z',
    bell: 'M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4',
    minus: 'M6 12h12',
    plus: 'M6 12h12M12 6v12',
    close: 'M6.5 6.5l11 11M17.5 6.5l-11 11',
    book: 'M6 4h12v16H7.5A1.5 1.5 0 0 1 6 18.5zM6 18.5A1.5 1.5 0 0 1 7.5 17H18',
    pages: 'M8 4h11v13H8zM5 7.5V20h11',
    list: 'M9 7h11M9 12h11M9 17h11M4.5 7h.01M4.5 12h.01M4.5 17h.01',
    pen: 'M4.5 19.5l1-4.5L16 4.5l3.5 3.5L9 18.5zM13.5 7l3.5 3.5',
    mic: 'M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6.5 11.5a5.5 5.5 0 0 0 11 0M12 17v3',
  };

  function icon(name) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    path.setAttribute('d', ICONS[name]);
    svg.append(path);
    return svg;
  }

  /** Lingkaran inisial; warna hurufnya dipilih supaya terbaca di warna apa pun. */
  function avatar(user, small = false) {
    const color = /^#[0-9a-f]{6}$/i.test(user?.color || '') ? user.color : '#686d79';
    const [cr, cg, cb] = [1, 3, 5].map((i) => { const v = parseInt(color.slice(i, i + 2), 16) / 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; });
    const light = 0.2126 * cr + 0.7152 * cg + 0.0722 * cb;
    const initials = (user?.name || '?').trim().split(/\s+/).slice(0, 2).map((w) => [...w][0] || '').join('').toUpperCase();
    return el('span', { class: `avatar${small ? ' small' : ''}`, 'aria-hidden': 'true', style: { background: color, color: light > 0.18 ? '#191a1e' : '#ffffff' }, text: initials });
  }

  const when = (iso) => {
    if (!iso) return '';
    const min = Math.round((Date.now() - new Date(iso)) / 60000);
    if (min < 1) return 'baru saja';
    if (min < 60) return `${min} menit lalu`;
    if (min < 60 * 24) return `${Math.floor(min / 60)} jam lalu`;
    if (min < 60 * 24 * 7) return `${Math.floor(min / 1440)} hari lalu`;
    return new Date(iso).toLocaleDateString('id-ID', { dateStyle: 'medium' });
  };

  // ------------------------------------------------------------------ sampul buku

  // Sampul sama dengan aplikasi (data/Covers.kt dan ui/BookCover.kt): kode "warna:MOTIF" dari rak pengguna, atau
  // dihitung dari judul bila belum pernah dipilih.
  const LEATHER = ['#4f4e9e', '#2f5d86', '#2e6f6c', '#36583f', '#6f7042', '#a97a30', '#a9573f', '#ad5268', '#6a4160', '#3a3e47'];
  const AUTO_PATTERNS = ['PLAIN', 'ARCS', 'BAND', 'LINES', 'BLOCK', 'DOTS'];

  function coverOf(book) {
    const [, rgb, pattern] = /^([0-9a-f]{6}):([A-Z]+)$/i.exec(book.shelf?.cover || '') || [];
    if (rgb) return { color: `#${rgb}`, pattern };
    const sum = [...book.title].reduce((n, ch) => n + ch.codePointAt(0), 0);
    return {
      color: LEATHER[sum % LEATHER.length],
      pattern: book.settings?.source === 'doc' ? 'PAGE' : AUTO_PATTERNS[Math.floor(sum / LEATHER.length) % AUTO_PATTERNS.length],
    };
  }

  function rgbOf(hex) { return [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)); }

  /** Terang relatif (WCAG), 0 = hitam dan 1 = putih. */
  function luminance(hex) {
    const [r, g, b] = rgbOf(hex).map((v) => (v / 255 <= 0.04045 ? v / 255 / 12.92 : ((v / 255 + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  }

  /** Gambar sampul dalam satuan 300 × 400: tepi kertas, warna, motif, dan lipatan punggung. */
  function coverArt({ color, pattern }) {
    const W = 294.6;
    const H = 394.6; // sampul sedikit lebih kecil, sisanya tepi kertas
    const bright = luminance(color) > 0.4;
    const tint = bright ? '#000000' : '#ffffff';
    const node = (tag, attrs) => {
      const n = document.createElementNS('http://www.w3.org/2000/svg', tag);
      for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, v);
      return n;
    };
    const shape = (dx, attrs) => node('path', { d: `M${6 + dx} ${dx}h${W - 24}a18 18 0 0 1 18 18v${H - 36}a18 18 0 0 1 -18 18h-${W - 24}a6 6 0 0 1 -6 -6v-${H - 12}a6 6 0 0 1 6 -6z`, ...attrs });
    const rect = (x, y, width, height, fill, opacity) => node('rect', { x, y, width, height, fill, 'fill-opacity': opacity });
    const parts = [];
    if (pattern === 'PLAIN' || pattern === 'LABEL') {
      parts.push(rect(W * 0.865, 0, W * 0.028, H, '#000000', 0.22), rect(W * 0.865, 0, W * 0.005, H, '#ffffff', 0.1));
    } else if (pattern === 'BAND') {
      parts.push(rect(0, H * 0.6, W, H * 0.15, tint, 0.13), rect(0, H * 0.6, W, W * 0.008, tint, 0.32), rect(0, H * 0.75, W, W * 0.008, tint, 0.32));
    } else if (pattern === 'ARCS') {
      for (let i = 1; i <= 6; i++) parts.push(node('circle', { cx: W, cy: H, r: W * 0.15 * i, fill: 'none', stroke: tint, 'stroke-opacity': 0.3 - i * 0.03, 'stroke-width': W * 0.008 }));
    } else if (pattern === 'LINES') {
      for (let i = 0; i <= 8; i++) parts.push(rect(W * 0.16, H * (0.93 - i * 0.055), W * (0.74 - i * 0.045), W * 0.008, tint, 0.3 * (1 - i / 10)));
    } else if (pattern === 'DOTS') {
      const gap = W * 0.105;
      for (let row = 0; row < 8; row++) {
        for (let col = 0, x = W - gap * 0.8; x > W * 0.14; col++, x -= gap) {
          const fade = 1 - (row + col) / 11;
          if (fade > 0.05) parts.push(node('circle', { cx: x, cy: H - gap * (0.8 + row), r: W * 0.016, fill: tint, 'fill-opacity': 0.36 * fade }));
        }
      }
    } else if (pattern === 'BLOCK') {
      parts.push(rect(0, H * 0.64, W, H * 0.36, '#000000', 0.17), rect(0, H * 0.64, W, W * 0.008, tint, 0.3));
    }
    const spine = W * 0.075;
    parts.push(rect(0, 0, spine, H, '#000000', bright ? 0.07 : 0.16), rect(spine, 0, W * 0.006, H, '#000000', bright ? 0.14 : 0.24),
      rect(spine + W * 0.006, 0, W * 0.006, H, '#ffffff', bright ? 0.5 : 0.14));

    const id = `cover-${(coverArt.count = (coverArt.count || 0) + 1)}`; // id potongan harus unik di satu halaman
    const svg = node('svg', { viewBox: '0 0 300 400', 'aria-hidden': 'true' });
    const clip = node('clipPath', { id });
    clip.append(shape(0, {}));
    const face = node('g', { 'clip-path': `url(#${id})` });
    face.append(rect(0, 0, W, H, color, 1), ...parts);
    svg.append(clip, shape(5.4, { fill: '#d9dae0' }), shape(2.7, { fill: '#fafafb' }), face);
    return svg;
  }

  /** Warna judul di label sampul: warna sampul yang digelapkan 35 %. */
  const plateInk = (hex) => `rgb(${rgbOf(hex).map((v) => Math.round(v * 0.65)).join(' ')})`;

  class ApiError extends Error {
    constructor(status, body) {
      super(firstMessage(body) || `Permintaan gagal (${status})`);
      this.status = status;
      this.body = body;
    }
  }

  function firstMessage(body) {
    if (!body) return null;
    if (body.errors) {
      const first = Object.values(body.errors)[0];
      if (Array.isArray(first) && first.length) return first[0];
    }
    return body.message || null;
  }

  async function api(path, { method = 'GET', body } = {}) {
    const headers = { Accept: 'application/json' };
    if (token) headers.Authorization = `Bearer ${token}`;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (socketId) headers['X-Socket-ID'] = socketId;
    const res = await fetch(API + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    const json = await res.json().catch(() => null);
    if (res.status === 401 && token) {
      signOutLocal();
      throw new ApiError(401, { message: 'Sesi berakhir. Silakan masuk lagi.' });
    }
    if (!res.ok) throw new ApiError(res.status, json);
    return json;
  }

  /** Permintaan mentah untuk editor: isinya teks JSON, berkas, atau formulir; jawabannya Response. */
  async function request(path, { method = 'GET', body } = {}) {
    const headers = { Accept: 'application/json', Authorization: `Bearer ${token}` };
    if (typeof body === 'string') headers['Content-Type'] = 'application/json';
    if (socketId) headers['X-Socket-ID'] = socketId;
    const res = await fetch(API + path, { method, headers, body });
    if (res.ok) return res;
    const json = await res.json().catch(() => null);
    if (res.status === 401 && token) { const hash = location.hash; signOutLocal(); loginView(hash, 'Sesi berakhir. Masuk lagi untuk melanjutkan.'); }
    throw new ApiError(res.status, json);
  }

  /** Gambar mini selebar `width` piksel. Dikecilkan setengah demi setengah; kalau sekali jadi, garis tipisnya bergerigi atau hilang. */
  async function shrunk(url, width) {
    let from = new Image();
    from.src = url;
    await from.decode();
    let [w, h] = [from.naturalWidth, from.naturalHeight];
    while (w / 2 >= width) {
      [w, h] = [Math.ceil(w / 2), Math.ceil(h / 2)];
      const to = el('canvas', { width: w, height: h });
      to.getContext('2d').drawImage(from, 0, 0, w, h);
      from = to;
    }
    return from;
  }

  /** Unduh aset dengan token (img/audio tidak bisa mengirim header Authorization sendiri). */
  const blobCache = new Map();
  async function assetUrl(notebookId, assetId) {
    const key = `${notebookId}/${assetId}`;
    if (blobCache.has(key)) return blobCache.get(key);
    const promise = fetch(`${API}/notebooks/${notebookId}/assets/${assetId}/download`, {
      headers: { Authorization: `Bearer ${token}` },
    }).then(async (res) => {
      if (!res.ok) throw new ApiError(res.status, null);
      return URL.createObjectURL(await res.blob());
    });
    blobCache.set(key, promise);
    promise.catch(() => blobCache.delete(key));
    return promise;
  }

  async function audioUrl(notebookId, rec) {
    const ids = rec.asset_id ? [rec.asset_id] : (rec.segments || []);
    if (!ids.length) return null;
    if (ids.length === 1) return assetUrl(notebookId, ids[0]);
    // Rekaman langsung: potongan AAC (ADTS) bisa disambung begitu saja.
    const parts = await Promise.all(ids.map((id) =>
      fetch(`${API}/notebooks/${notebookId}/assets/${id}/download`, { headers: { Authorization: `Bearer ${token}` } })
        .then((r) => { if (!r.ok) throw new ApiError(r.status, null); return r.blob(); })));
    return URL.createObjectURL(new Blob(parts, { type: 'audio/aac' }));
  }

  function signOutLocal() {
    hub.close();
    alerts = { data: [], unread: 0 };
    token = null;
    me = null;
    localStorage.removeItem(TOKEN_KEY);
  }

  function formatTime(ms) {
    const s = Math.floor(ms / 1000);
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const sec = String(s % 60).padStart(2, '0');
    return h ? `${h}:${String(m).padStart(2, '0')}:${sec}` : `${m}:${sec}`;
  }

  const wordmark = () => el('a', { class: 'wordmark', href: '#/', 'aria-label': 'Prima-Notes, rak buku' }, el('img', { src: '/icon.svg?v=2', alt: '', width: 32, height: 32 }), el('span', { text: 'Prima-Notes' }));

  /** Bar atas: di rak dan akun menampilkan merek, di buku menampilkan tombol kembali dan judul. */
  function header(title, { back = true, actions = [] } = {}) {
    return el('header', { class: 'bar' },
      back ? el('a', { href: '#/', class: 'btn icon-btn quiet', 'aria-label': 'Kembali ke rak buku' }, icon('back')) : wordmark(),
      el('div', { class: 'title', text: back ? title : '' }),
      ...actions,
      me ? bell() : null,
      me ? el('a', { class: 'me', href: '#/akun', 'aria-label': `Akun ${me.name}`, title: me.name }, avatar(me)) : null);
  }

  // ------------------------------------------------------------------ notifikasi komentar

  const alertText = { mention: 'menyebutmu', reply: 'membalas', comment: 'berkomentar' };

  function bell() {
    const badge = el('span', { class: 'badge' });
    const panel = el('div', { class: 'panel', hidden: true, role: 'dialog', 'aria-label': 'Notifikasi' });
    const btn = el('button', { class: 'btn icon-btn quiet', type: 'button', 'aria-expanded': 'false', onclick: () => toggle(panel.hidden) }, icon('bell'), badge);
    const wrap = el('div', { class: 'bell' }, btn, panel);

    function toggle(open) {
      panel.hidden = !open;
      btn.setAttribute('aria-expanded', String(open));
      if (open) loadAlerts();
    }
    wrap.render = () => {
      badge.textContent = alerts.unread > 99 ? '99+' : String(alerts.unread || '');
      badge.hidden = !alerts.unread;
      btn.setAttribute('aria-label', alerts.unread ? `Notifikasi, ${alerts.unread} belum dibaca` : 'Notifikasi');
      panel.replaceChildren(
        el('div', { class: 'panel-head' }, el('h2', { text: 'Notifikasi' }),
          alerts.unread ? el('button', { class: 'btn small quiet', type: 'button', onclick: () => readAlerts({ all: true }) }, 'Tandai semua dibaca') : null),
        ...(alerts.data.length ? alerts.data.map((a) => el('a', {
          class: `alert${a.read ? '' : ' unread'}`, href: `#/nb/${a.notebook.id}/c/${a.thread_id}`,
          onclick: (e) => { toggle(false); if (!a.read) readAlerts({ ids: [a.id] }); if (location.hash === e.currentTarget.getAttribute('href')) route(); },
        }, avatar(a.user, true), el('span', {},
          el('span', {}, el('b', { text: a.user?.name || 'Anggota' }), ` ${alertText[a.kind] || 'berkomentar'} di `, el('b', { text: a.notebook.title })),
          el('span', { class: 'quote', text: a.body }), el('small', { text: when(a.created_at) }))))
          : [el('p', { class: 'empty', text: 'Belum ada notifikasi. Komentar, balasan, dan sebutan @namamu akan muncul di sini.' })]));
    };
    wrap.close = () => toggle(false);
    wrap.render();
    return wrap;
  }
  document.addEventListener('click', (e) => { const b = document.querySelector('.bell'); if (b && !b.contains(e.target)) b.close(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') document.querySelector('.bell')?.close(); });

  function setAlerts(next) {
    alerts = next;
    document.querySelectorAll('.bell').forEach((b) => b.render());
    document.title = `${alerts.unread ? `(${alerts.unread}) ` : ''}Prima-Notes`;
  }

  async function loadAlerts() {
    if (!token) return;
    try { const res = await api('/alerts'); setAlerts({ data: res.data, unread: res.unread }); } catch { /* dicoba lagi nanti */ }
  }

  async function readAlerts(what) {
    if (!alerts.unread) return;
    try { await api('/alerts/read', { method: 'POST', body: what }); await loadAlerts(); } catch { /* tetap belum dibaca */ }
  }
  setInterval(() => { if (!document.hidden) loadAlerts(); }, 60000);

  async function logout() {
    try { await api('/auth/logout', { method: 'POST' }); } catch { /* token sudah tidak berlaku */ }
    signOutLocal();
    location.hash = '#/login';
  }

  function show(...nodes) {
    cleanup.forEach((fn) => fn());
    cleanup = [];
    app.replaceChildren(...nodes);
  }

  function errorView(message) {
    show(header('Prima-Notes'), el('div', { class: 'center' },
      el('div', {}, el('h1', { text: 'Buku tidak bisa dibuka' }), el('p', { class: 'err', text: message }),
        el('a', { href: '#/', class: 'btn' }, 'Kembali ke rak buku'))));
  }

  // ------------------------------------------------------------------ realtime (Reverb, protokol Pusher)

  /**
   * Satu koneksi Reverb untuk semua channel (buku yang dibuka dan channel pribadi untuk notifikasi), dengan token
   * login yang sama. Tersambung ulang sendiri (jeda 1, 2, 4… sampai 30 detik). join(channel, onEvent, onState)
   * mengembalikan { stop, whisper(event, data) }; whisper mengirim client event ke anggota lain. Event presence
   * (pusher_internal:*) ikut diteruskan ke onEvent.
   */
  const hub = (() => {
    const channels = new Map(); // nama -> { onEvent, onState, on }
    let ws = null;
    let attempt = 0;
    let retry = null;
    let idle = null;
    let lastMessage = 0;

    const send = (msg) => { if (ws && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(msg)); };
    const setState = (c, on) => { if (c.on !== on) { c.on = on; c.onState(on); } };

    function down() {
      socketId = null;
      clearInterval(idle);
      channels.forEach((c) => setState(c, false));
    }

    function close() {
      clearTimeout(retry);
      if (ws) { ws.onclose = null; ws.onmessage = null; ws.close(); ws = null; }
      down();
    }

    async function open() {
      clearTimeout(retry);
      if (ws || !token || !channels.size) return;
      const again = () => { ws = null; down(); clearTimeout(retry); retry = setTimeout(open, Math.min(30000, 1000 * 2 ** Math.min(attempt++, 5))); };
      try {
        if (!realtimeConfig) realtimeConfig = (await api('/config')).realtime;
      } catch { again(); return; }
      const c = realtimeConfig;
      if (ws || !c || !c.key || !c.host) return; // realtime tidak diaktifkan di server: tetap memakai pengecekan berkala
      ws = new WebSocket(`${c.scheme === 'https' ? 'wss' : 'ws'}://${c.host}:${c.port}/app/${encodeURIComponent(c.key)}?protocol=7&client=drawpaint-web&version=1.0`);
      const mine = ws;
      ws.onmessage = (m) => { lastMessage = Date.now(); handle(m.data); };
      ws.onclose = () => { if (ws === mine) again(); };
      ws.onerror = () => mine.close();
    }

    async function subscribe(name) {
      if (!socketId) return;
      const forSocket = socketId;
      try {
        const res = await fetch(realtimeConfig.auth_endpoint, {
          method: 'POST',
          headers: { Accept: 'application/json', 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
          body: JSON.stringify({ socket_id: forSocket, channel_name: name }),
        });
        if (res.status === 401 || res.status === 403) { leave(name); return; } // bukan anggota lagi / sesi habis
        if (!res.ok) throw new Error(String(res.status));
        const auth = await res.json();
        if (socketId === forSocket && channels.has(name)) send({ event: 'pusher:subscribe', data: { channel: name, auth: auth.auth, channel_data: auth.channel_data } });
      } catch {
        ws?.close();
      }
    }

    function handle(raw) {
      let msg;
      try { msg = JSON.parse(raw); } catch { return; }
      let data = msg.data;
      if (typeof data === 'string') { try { data = JSON.parse(data); } catch { /* bukan JSON */ } }
      const target = channels.get(msg.channel);
      switch (msg.event) {
        case 'pusher:connection_established': {
          socketId = data.socket_id;
          const timeout = (data.activity_timeout || 30) * 1000;
          clearInterval(idle);
          idle = setInterval(() => { if (Date.now() - lastMessage > timeout) send({ event: 'pusher:ping', data: {} }); }, timeout / 2);
          channels.forEach((_, name) => subscribe(name));
          break;
        }
        case 'pusher_internal:subscription_succeeded':
          attempt = 0;
          if (target) { setState(target, true); target.onEvent(msg.event, data); }
          break;
        case 'pusher:ping':
          send({ event: 'pusher:pong', data: {} });
          break;
        default:
          if (target && !msg.event.startsWith('pusher:')) target.onEvent(msg.event, data);
      }
    }

    function leave(name) {
      const c = channels.get(name);
      if (!c) return;
      send({ event: 'pusher:unsubscribe', data: { channel: name } });
      channels.delete(name);
      setState(c, false);
    }

    function join(name, onEvent, onState = () => {}) {
      const entry = { onEvent, onState, on: false };
      channels.set(name, entry);
      if (socketId) subscribe(name); else open();
      return {
        stop: () => { if (channels.get(name) === entry) leave(name); },
        whisper: (event, data) => send({ event: `client-${event}`, data, channel: name }),
      };
    }

    return { join, close, has: (name) => channels.has(name) };
  })();

  /** Channel pribadi: notifikasi baru langsung muncul di lonceng. */
  function listenAlerts() {
    const name = `private-App.Models.User.${me.id}`;
    if (hub.has(name)) return;
    hub.join(name, (event, data) => { if (event === 'user.notified' && data?.kind === 'alert') loadAlerts(); }, (on) => { if (on) loadAlerts(); });
  }

  // ------------------------------------------------------------------ masuk / daftar

  /** Tombol Lihat/Tutup di kolom sandi. */
  function revealButton(...inputs) {
    const btn = el('button', { type: 'button', class: 'reveal', 'aria-pressed': 'false', 'aria-label': 'Lihat sandi', onclick: () => {
      const on = inputs[0].type === 'password';
      inputs.forEach((i) => { i.type = on ? 'text' : 'password'; });
      btn.textContent = on ? 'Tutup' : 'Lihat';
      btn.setAttribute('aria-pressed', String(on));
    } }, 'Lihat');
    return btn;
  }

  /** Pustaka tombol "Lanjutkan dengan Google". Dimuat dari Google hanya di halaman masuk, dan hanya kalau server ini memakainya. */
  let googleLibrary = null;
  function loadGoogle() {
    googleLibrary ??= new Promise((done, fail) => {
      const tag = el('script', { src: 'https://accounts.google.com/gsi/client', async: true });
      tag.onload = () => done(window.google.accounts.id);
      tag.onerror = () => { googleLibrary = null; tag.remove(); fail(new Error('Pustaka Google tidak termuat')); };
      document.head.append(tag);
    });
    return googleLibrary;
  }

  /** Tampilkan tombol Google di `place`; `signIn(idToken)` dipanggil setelah pengguna memilih akunnya. Tanpa Google, tidak ada yang berubah. */
  async function googleButton(place, signIn) {
    try {
      const { google } = await api('/config');
      if (!google) return;
      const id = await loadGoogle();
      if (!place.isConnected) return;
      place.hidden = false;
      id.initialize({ client_id: google.client_id, callback: (res) => signIn(res.credential), context: 'signin', ux_mode: 'popup' });
      const dark = getComputedStyle(document.documentElement).colorScheme === 'dark';
      const spot = place.querySelector('.google-spot');
      id.renderButton(spot, {
        type: 'standard', size: 'large', text: 'continue_with', shape: 'pill', logo_alignment: 'center', locale: 'id',
        theme: dark ? 'filled_black' : 'outline', width: Math.min(400, Math.floor(spot.clientWidth)),
      });
    } catch { place.hidden = true; }
  }

  function loginView(next, note) {
    let mode = 'login';
    /** Token Google yang menunggu kata sandi akun lama, supaya bisa dihubungkan sekali. */
    let linking = null;
    const msg = el('p', { class: 'err', role: 'alert' });
    const info = el('p', { class: 'result', role: 'status' });
    const name = el('input', { type: 'text', autocomplete: 'name', maxlength: 80 });
    const nameRow = el('label', { class: 'field' }, 'Nama', name);
    const email = el('input', { type: 'email', autocomplete: 'email', required: true });
    const password = el('input', { type: 'password', autocomplete: 'current-password', required: true, minlength: 8 });
    const submit = el('button', { class: 'btn primary', type: 'submit' }, 'Masuk');
    const tabLogin = el('button', { type: 'button', 'aria-pressed': 'true' }, 'Masuk');
    const tabRegister = el('button', { type: 'button', 'aria-pressed': 'false' }, 'Daftar');
    const tabs = el('div', { class: 'switch' }, tabLogin, tabRegister);
    const reveal = revealButton(password);
    const title = el('h1', { text: 'Masuk ke catatanmu' });
    const lead = el('p', { class: 'muted' });
    const google = el('div', { class: 'google', hidden: true }, el('div', { class: 'google-spot' }), el('p', { class: 'or' }, 'atau pakai email'));
    const back = el('button', { class: 'btn quiet small', type: 'button', onclick: () => setMode('login') }, 'Kembali');
    const forgot = el('button', { class: 'btn quiet small', type: 'button' }, 'Lupa kata sandi?');

    function setMode(m) {
      if (m === 'link' || mode === 'link') password.value = '';
      mode = m;
      if (m !== 'link') linking = null;
      tabLogin.setAttribute('aria-pressed', String(m === 'login'));
      tabRegister.setAttribute('aria-pressed', String(m === 'register'));
      tabs.hidden = m === 'link';
      google.classList.toggle('away', m === 'link');
      nameRow.hidden = m !== 'register';
      name.required = m === 'register';
      email.readOnly = m === 'link';
      password.autocomplete = m === 'register' ? 'new-password' : 'current-password';
      back.hidden = m !== 'link';
      forgot.hidden = m === 'register';
      submit.textContent = { login: 'Masuk', register: 'Buat akun', link: 'Hubungkan dan masuk' }[m];
      title.textContent = { login: 'Masuk ke catatanmu', register: 'Buat akun baru', link: 'Hubungkan dengan Google' }[m];
      lead.textContent = m === 'link'
        ? 'Email ini sudah punya akun. Masukkan kata sandinya sekali, dan berikutnya cukup dengan Google.'
        : note || 'Pakai akun yang sama dengan aplikasi di HP atau tablet.';
      msg.textContent = '';
      info.textContent = '';
    }
    tabLogin.addEventListener('click', () => setMode('login'));
    tabRegister.addEventListener('click', () => setMode('register'));

    /** Jalankan satu permintaan; tombolnya mati selama menunggu dan alasan gagalnya tampil di atas tombol. */
    async function run(work) {
      if (submit.disabled) return;
      submit.disabled = forgot.disabled = true;
      msg.textContent = '';
      info.textContent = '';
      try { await work(); } catch (err) { msg.textContent = err.message; }
      submit.disabled = forgot.disabled = false;
    }

    async function enter(path, body) {
      const res = await api(path, { method: 'POST', body: { ...body, device_name: 'Browser' } });
      token = res.token;
      me = res.user;
      localStorage.setItem(TOKEN_KEY, token);
      // Alamat yang sama tidak memicu hashchange, jadi halamannya dibuka langsung.
      if (location.hash === (next || '#/')) route(); else location.hash = next || '#/';
    }

    const withGoogle = (idToken) => run(async () => {
      try {
        await enter('/auth/google', { id_token: idToken });
      } catch (err) {
        if (err.body?.code !== 'password_needed') throw err;
        setMode('link');
        linking = idToken;
        email.value = err.body.email;
        password.focus();
      }
    });

    forgot.addEventListener('click', () => {
      if (!email.value || !email.checkValidity()) { msg.textContent = 'Isi alamat emailmu dulu.'; email.focus(); return; }
      run(async () => {
        await api('/auth/forgot-password', { method: 'POST', body: { email: email.value } });
        info.textContent = 'Kalau email itu terdaftar, link untuk membuat kata sandi baru sudah dikirim.';
      });
    });

    const form = el('form', {
      onsubmit: (e) => {
        e.preventDefault();
        run(() => {
          if (mode === 'link') return enter('/auth/google', { id_token: linking, password: password.value });
          return enter(`/auth/${mode}`, { email: email.value, password: password.value, ...(mode === 'register' ? { name: name.value } : {}) });
        });
      },
    }, tabs, nameRow,
      el('label', { class: 'field' }, 'Email', email),
      el('div', { class: 'secret' }, el('label', { class: 'field' }, 'Kata sandi', password), reveal), msg, info, submit,
      el('div', { class: 'under' }, back, forgot));
    setMode('login');

    show(el('div', { class: 'gate' }, el('div', { class: 'form' },
      el('a', { class: 'wordmark', href: '/' }, el('img', { src: '/icon.svg?v=2', alt: '', width: 32, height: 32 }), 'Prima-Notes'),
      title, lead, google, form)));
    googleButton(google, withGoogle);
  }

  // ------------------------------------------------------------------ undangan

  async function inviteView(inviteToken) {
    if (!token) {
      loginView(`#/invite/${inviteToken}`, 'Masuk atau buat akun dulu untuk bergabung ke buku catatan ini.');
      return;
    }
    show(header('Bergabung…'), el('div', { class: 'center' }, el('p', { class: 'muted', text: 'Memproses undangan…' })));
    try {
      const res = await api(`/invites/${encodeURIComponent(inviteToken)}/accept`, { method: 'POST' });
      location.replace(`#/nb/${res.notebook.id}`);
    } catch (err) {
      errorView(err.message);
    }
  }

  // ------------------------------------------------------------------ daftar buku

  async function listView() {
    const body = el('div', {}, el('p', { class: 'muted', text: 'Memuat…' }));
    const search = el('input', { type: 'search', placeholder: 'Cari judul buku', 'aria-label': 'Cari judul buku', maxlength: 80, oninput: () => render() });
    const tabs = el('div', { class: 'seg-tabs', role: 'group', 'aria-label': 'Tampilkan' });
    show(header('', { back: false }), el('main', { class: 'shelf' }, el('div', { class: 'shelf-in' },
      el('div', { class: 'shelf-top' }, el('h1', { text: 'Rak buku' }), tabs, search), body)));
    let books = [];
    try {
      let cursor = null;
      do { // rak besar datang per halaman
        const res = await api(`/notebooks?per_page=100${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`);
        books = books.concat(res.data);
        cursor = res.meta?.next_cursor || null;
      } while (cursor && books.length < 1000);
    } catch (err) {
      if (err.status === 401) { loginView('#/'); return; }
      errorView(err.message);
      return;
    }
    const roles = { owner: null, editor: 'Bisa mengedit', viewer: 'Hanya melihat' };
    const filters = { all: ['Semua', () => true], mine: ['Milik saya', (b) => b.role === 'owner'], shared: ['Dibagikan', (b) => b.role !== 'owner'] };
    let filter = 'all';

    const covers = new IntersectionObserver((entries) => entries.forEach(async (e) => {
      if (!e.isIntersecting) return;
      covers.unobserve(e.target);
      try { e.target.append(el('img', { src: await assetUrl(e.target.dataset.nb, e.target.dataset.asset), alt: '' })); } catch { /* sampul tetap tampil tanpa gambar */ }
    }), { rootMargin: '200px' });
    cleanup.push(() => covers.disconnect());

    const card = (b) => {
      const cover = coverOf(b);
      const leaf = cover.pattern === 'PAGE' ? el('span', { class: 'leaf' }) : null;
      if (leaf && b.cover?.asset_id) { leaf.dataset.nb = b.id; leaf.dataset.asset = b.cover.asset_id; covers.observe(leaf); }
      const plate = cover.pattern === 'LABEL' ? el('span', { class: 'plate' }, el('b', { text: b.title, style: { color: plateInk(cover.color) } })) : null;
      return el('a', { class: 'book', href: `#/nb/${b.id}` },
        el('span', { class: 'cover', 'aria-hidden': 'true' }, coverArt(cover), leaf, plate),
        el('span', { class: 'meta' }, el('strong', { text: b.title }),
          [b.pages_count != null ? `${b.pages_count} halaman` : null, when(b.updated_at)].filter(Boolean).join(' · '),
          roles[b.role] ? el('span', { class: 'from', text: `${b.owner?.name ? `Dari ${b.owner.name}, ` : ''}${roles[b.role].toLowerCase()}` }) : null));
    };

    function render() {
      tabs.replaceChildren(...Object.entries(filters).map(([k, [label, fn]]) => el('button', {
        type: 'button', 'aria-pressed': String(k === filter), onclick: () => { filter = k; render(); },
      }, label, el('small', { text: String(books.filter(fn).length) }))));
      const q = search.value.trim().toLowerCase();
      const shown = books.filter(filters[filter][1]).filter((b) => b.title.toLowerCase().includes(q));
      const empty = !books.length;
      tabs.hidden = search.hidden = empty;
      body.replaceChildren(shown.length ? el('div', { class: 'grid' }, shown.map(card)) : el('div', { class: 'blank' }, icon('book'),
        el('h2', { text: empty ? 'Belum ada buku di sini' : 'Tidak ada buku yang cocok' }),
        el('p', { class: 'muted', text: empty
          ? 'Di aplikasi, buka sebuah buku lalu ketuk Bagikan → Unggah ke cloud. Buku dari link undangan teman juga muncul di sini.'
          : 'Coba kata lain atau pilih Semua.' }),
        empty ? el('a', { class: 'btn', href: '/unduh' }, 'Unduh aplikasi Android') : null));
    }
    render();
  }

  // ------------------------------------------------------------------ akun

  function accountView() {
    /** Formulir kecil dengan pesan hasil; send() mengirim, lalu pesannya tampil di bawah tombol. */
    const block = (title, fields, action, send, danger = false) => {
      const msg = el('p', { role: 'status', class: 'result' });
      const submit = el('button', { class: `btn${danger ? '' : ' primary'}`, type: 'submit' }, action);
      return el('section', {}, el('h2', { text: title }), el('form', {
        onsubmit: async (e) => {
          e.preventDefault();
          submit.disabled = true;
          msg.className = 'result';
          msg.textContent = '';
          try { msg.textContent = await send(e.target) || ''; msg.classList.add('good'); } catch (err) { msg.textContent = err.message; msg.classList.add('err'); }
          submit.disabled = false;
        },
      }, ...fields, submit, msg));
    };

    const name = el('input', { type: 'text', autocomplete: 'name', maxlength: 80, required: true });
    name.value = me.name;
    const pw = (auto) => el('input', { type: 'password', autocomplete: auto, required: true, minlength: auto === 'new-password' ? 8 : null });
    const [current, next, repeat] = [pw('current-password'), pw('new-password'), pw('new-password')];
    const theme = el('select', { onchange: () => {
      try { if (theme.value) localStorage.setItem('drawpaint.theme', theme.value); else localStorage.removeItem('drawpaint.theme'); } catch { /* penyimpanan diblokir */ }
      if (theme.value) document.documentElement.dataset.theme = theme.value; else delete document.documentElement.dataset.theme;
    } }, el('option', { value: '' }, 'Ikut perangkat'), el('option', { value: 'light' }, 'Terang'), el('option', { value: 'dark' }, 'Gelap'));
    theme.value = document.documentElement.dataset.theme || '';

    show(header('', { back: false }), el('main', { class: 'shelf' }, el('div', { class: 'account' },
      el('a', { href: '#/', class: 'btn small quiet to-shelf' }, icon('back'), 'Rak buku'),
      el('div', { class: 'who-am-i' }, avatar(me), el('div', {}, el('h1', { text: me.name }), el('p', { class: 'muted', text: me.email || '' }))),
      block('Nama', [el('label', { class: 'field' }, 'Nama yang dilihat teman', name)], 'Simpan nama', async () => {
        me = (await api('/me', { method: 'PATCH', body: { name: name.value.trim() } })).data;
        app.querySelector('.who-am-i h1').textContent = me.name;
        app.querySelectorAll('.me .avatar, .who-am-i .avatar').forEach((n) => n.replaceWith(avatar(me)));
        return 'Nama disimpan.';
      }),
      me.has_password === false ? block('Kata sandi', [
        el('p', { class: 'muted', text: 'Kamu masuk lewat Google. Buat kata sandi kalau ingin bisa masuk dengan email juga.' }),
      ], 'Kirim link ke emailku', async () => {
        await api('/auth/forgot-password', { method: 'POST', body: { email: me.email } });
        return `Link untuk membuat kata sandi dikirim ke ${me.email}. Setelah dibuat, semua perangkat perlu masuk lagi.`;
      }) : block('Kata sandi', [
        el('div', { class: 'secret' }, el('label', { class: 'field' }, 'Kata sandi sekarang', current), revealButton(current, next, repeat)),
        el('label', { class: 'field' }, 'Kata sandi baru, minimal 8 karakter', next),
        el('label', { class: 'field' }, 'Ulangi kata sandi baru', repeat),
      ], 'Ganti kata sandi', async (form) => {
        if (next.value !== repeat.value) throw new Error('Kata sandi baru dan ulangannya tidak sama.');
        await api('/me/password', { method: 'PUT', body: { current_password: current.value, password: next.value } });
        form.reset();
        return 'Kata sandi diganti. Perangkat lain perlu masuk lagi dengan kata sandi baru.';
      }),
      el('section', {}, el('h2', { text: 'Tampilan' }), el('label', { class: 'field' }, 'Tema', theme)),
      el('section', {}, el('h2', { text: 'Sesi ini' }), el('button', { class: 'btn', type: 'button', onclick: logout }, 'Keluar')))));
  }

  // ------------------------------------------------------------------ penampil buku

  async function notebookView(id, threadToOpen = null, startPage = null) {
    show(header('Memuat…'), el('div', { class: 'center' }, el('p', { class: 'muted', text: 'Memuat buku…' })));
    let nb, pages, recordings, comments, people;
    try {
      [nb, pages, recordings, comments, people] = await Promise.all([
        api(`/notebooks/${id}`).then((r) => r.data),
        api(`/notebooks/${id}/pages`).then((r) => r.data),
        api(`/notebooks/${id}/recordings`).then((r) => r.data),
        api(`/notebooks/${id}/comments`).then((r) => r.data),
        api(`/notebooks/${id}/members`).then((r) => r.data.map((m) => m.user || m)).catch(() => []),
      ]);
    } catch (err) {
      if (err.status === 401) { loginView(`#/nb/${id}`); return; }
      errorView(err.status === 403 || err.status === 404 ? 'Buku ini tidak ada atau kamu bukan anggotanya.' : err.message);
      return;
    }

    // ---- menulis (editor.js): hanya pemilik dan editor
    const canWrite = (nb.role === 'owner' || nb.role === 'editor') && !!me && !!window.PrimaEditor?.supported;
    let editor = null;
    const writing = { el, icon, ICONS, me, nb, request,
      onPage: () => announce(true),
      onPreview: (pid, preview) => {
        const node = pageNodes.get(pid);
        if (!node || !preview) return;
        const first = !node.preview;
        node.preview = preview;
        if (first) { node.box.querySelector('.none')?.remove(); renderPlaceholder(node); }
        drawThumb(pid);
        loadVisible();
      },
      onClose: ({ page, changed }) => {
        editor = null;
        if (changed) { notebookView(id, null, page); return; }
        document.getElementById(`page-${page}`)?.scrollIntoView({ block: 'start' });
        announce(true);
        writeBtn?.focus();
        refresh();
      } };
    const write = () => { if (!editor && pages.length) { viewer.classList.remove('open'); audio.pause(); editor = window.PrimaEditor.open(writing, visiblePage() || pages[0].id); } };
    const writeBtn = canWrite ? el('button', { class: 'btn small primary write', type: 'button', 'aria-label': 'Tulis di halaman ini', onclick: write }, icon('pen'), el('span', { text: 'Tulis' })) : null;
    if (canWrite) window.PrimaEditor.resume(writing);
    cleanup.push(() => { const open = editor; editor = null; open?.destroy(); });

    let zoom = 1;
    const liveBadge = el('span', { class: 'live', role: 'status' });
    let marks = [];
    let wordsShown = '';
    let activeRec = null;
    let follow = true;
    let showMarks = false;
    const pageNodes = new Map(); // page id -> { box, img, markLayer, preview }

    const pagesMain = el('main', { class: 'pages', tabindex: '-1' });
    const zoomLabel = el('span', { 'aria-live': 'polite' });
    const pageLabel = el('span', { class: 'at' });
    const setZoom = (z) => {
      zoom = Math.min(3, Math.max(0.4, z));
      zoomLabel.textContent = `${Math.round(zoom * 100)}%`;
      pageNodes.forEach((n) => { n.box.style.width = `${Math.round(820 * zoom)}px`; n.box.style.maxWidth = zoom <= 1 ? '100%' : 'none'; });
      loadVisible();
    };
    const zoomBar = el('div', { class: 'zoom', role: 'group', 'aria-label': 'Ukuran halaman' },
      el('button', { class: 'btn small quiet', 'aria-label': 'Perkecil', onclick: () => setZoom(zoom - 0.2) }, icon('minus')),
      zoomLabel,
      el('button', { class: 'btn small quiet', 'aria-label': 'Perbesar', onclick: () => setZoom(zoom + 0.2) }, icon('plus')),
      el('button', { class: 'btn small quiet', onclick: () => setZoom(1) }, 'Pas'), el('span', { class: 'sep' }), pageLabel);

    // Gambar halaman dimuat saat mendekati layar (dicek saat dibuka, digulir, di-zoom, dan ukuran jendela berubah).
    let loadQueued = false;
    function loadVisible() {
      if (loadQueued) return;
      loadQueued = true;
      requestAnimationFrame(() => {
        loadQueued = false;
        const box = pagesMain.getBoundingClientRect();
        const view = { top: Math.max(box.top, 0), bottom: Math.min(box.bottom, window.innerHeight) };
        pageNodes.forEach((node, pid) => {
          const r = node.box.getBoundingClientRect();
          if (r.bottom > view.top - 800 && r.top < view.bottom + 800) loadImage(pid);
        });
        const current = visiblePage();
        if (current) pageLabel.textContent = `${pageIndex.get(current) + 1} / ${pages.length}`;
        pageButtons.forEach((btn, pid) => btn.setAttribute('aria-current', String(pid === current)));
      });
    }
    // Kolom halaman yang bergulir; di layar sempit bisa juga dokumennya, jadi keduanya didengarkan.
    pagesMain.addEventListener('scroll', loadVisible, { passive: true });
    window.addEventListener('scroll', loadVisible, { passive: true });
    window.addEventListener('resize', loadVisible);
    cleanup.push(() => { window.removeEventListener('resize', loadVisible); window.removeEventListener('scroll', loadVisible); });

    function buildPage(p, index) {
      const box = el('section', { class: 'page', id: `page-${p.id}`, 'data-page': p.id, 'aria-label': `Halaman ${index + 1}` });
      const wordLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      const markLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      const linkLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      const pinLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      box.append(el('div', { class: 'num', text: `Halaman ${index + 1}` }));
      box.addEventListener('click', (e) => placeComment(p.id, e));
      const node = { box, img: null, wordLayer, markLayer, linkLayer, pinLayer, preview: p.preview, loaded: null };
      pageNodes.set(p.id, node);
      renderPlaceholder(node);
      return box;
    }

    function renderPlaceholder(node) {
      if (!node.preview) {
        node.box.prepend(el('div', { class: 'none', text: `Gambar halaman ini belum ada. Gambarnya dibuat otomatis setelah halaman ditulisi atau dibuka di aplikasi Android.${canWrite ? ' Ketuk Tulis untuk membukanya di sini.' : ''}` }));
      } else {
        node.box.style.aspectRatio = `${node.preview.width} / ${node.preview.height}`;
      }
    }

    async function loadImage(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview || node.loaded === node.preview.asset_id) return;
      const assetId = node.preview.asset_id;
      node.loaded = assetId;
      try {
        const url = await assetUrl(id, assetId);
        if (node.preview.asset_id !== assetId) return;
        const img = el('img', { src: url, alt: `Halaman ${[...pageNodes.keys()].indexOf(pageId) + 1}`, draggable: 'false' });
        node.box.querySelector('.none')?.remove();
        node.img?.remove();
        node.img = img;
        node.box.style.aspectRatio = '';
        node.box.prepend(img);
        if (!node.markLayer.isConnected) node.box.append(node.wordLayer, node.markLayer, node.linkLayer, node.pinLayer);
        img.decode().then(() => node.box.classList.toggle('dark', isDark(img))).catch(() => {});
        drawMarks(pageId);
        drawLinks(pageId);
        drawPins(pageId);
      } catch {
        node.loaded = null;
      }
    }

    // ---- daftar isi, halaman, rekaman (sidebar)
    const pageIndex = new Map(pages.map((p, i) => [p.id, i]));
    // Daftar isi dan tautan antarhalaman dari aplikasi (disimpan di settings buku).
    let outline = [];
    let links = [];
    const outlineBox = el('div');
    function readSettings() {
      const settings = nb.settings || {};
      outline = (Array.isArray(settings.outline) ? settings.outline : [])
        .filter((e) => pageIndex.has(e.page))
        .sort((a, b) => pageIndex.get(a.page) - pageIndex.get(b.page));
      links = (Array.isArray(settings.links) ? settings.links : [])
        .filter((l) => pageIndex.has(l.page) && pageIndex.has(l.target) && Array.isArray(l.b) && l.b.length === 4);
      outlineBox.replaceChildren(
        ...outline.map((e) => el('button', { class: `item${e.level === 1 ? ' sub' : ''}`, onclick: () => goTo(e.page) },
          e.title, ' ', el('small', { text: `hal. ${pageIndex.get(e.page) + 1}` }))));
      syncTabs();
      pageNodes.forEach((_, pid) => drawLinks(pid));
    }

    function drawLinks(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview) return;
      const { width, height } = node.preview;
      node.linkLayer.replaceChildren(...links.filter((l) => l.page === pageId).map((l) => {
        const [x0, y0, x1, y1] = inView(l.b, node.preview);
        const n = pageIndex.get(l.target) + 1;
        return el('button', {
          class: 'link', title: `Buka halaman ${n}`, 'aria-label': `Tautan ke halaman ${n}`,
          style: { left: `${(x0 / width) * 100}%`, top: `${(y0 / height) * 100}%`, width: `${((x1 - x0) / width) * 100}%`, height: `${((y1 - y0) / height) * 100}%` },
          onclick: () => goTo(l.target),
        });
      }));
    }

    function goTo(pageId) {
      viewer.classList.remove('open');
      document.getElementById(`page-${pageId}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }

    const tabButtons = {};
    let tab = 'pages';
    const recList = el('div');
    const player = el('div', { class: 'player', hidden: true });
    const audio = el('audio', { controls: true, preload: 'auto' });
    const recTitle = el('div', { class: 'now' });
    const speed = el('select', { 'aria-label': 'Kecepatan putar', onchange: () => { audio.playbackRate = Number(speed.value); } },
      [0.75, 1, 1.25, 1.5, 1.75, 2].map((v) => el('option', { value: v }, `${String(v).replace('.', ',')}×`)));
    speed.value = '1';
    audio.addEventListener('loadedmetadata', () => { audio.playbackRate = Number(speed.value); });
    player.append(recTitle, audio, speed, el('button', { class: 'btn icon-btn quiet', type: 'button', 'aria-label': 'Tutup pemutar', onclick: () => { audio.pause(); player.hidden = true; } }, icon('close')));
    cleanup.push(() => { audio.pause(); audio.removeAttribute('src'); });

    // ---- transkrip rekaman yang sedang dibuka (dibuat di aplikasi Android)
    let transcript = [];
    let transcriptMeta = null; // { language, updated_at }
    const canEditTranscript = nb.role === 'owner' || nb.role === 'editor';
    const transcriptBox = el('div', { class: 'transcript', hidden: true });
    const transcriptSearch = el('input', { type: 'search', placeholder: 'Cari di transkrip', 'aria-label': 'Cari di transkrip', maxlength: 80 });
    const transcriptList = el('div', { class: 'tlist' });
    const downloadTxt = el('button', { class: 'btn small', type: 'button', onclick: () => downloadTranscript() }, 'Unduh TXT');
    transcriptBox.append(el('div', { class: 'h2row' }, el('h3', { text: 'Transkrip' }), downloadTxt), transcriptSearch, transcriptList);

    /** Transkrip sebagai teks biasa, formatnya sama dengan "Bagikan TXT" di aplikasi. */
    function downloadTranscript() {
      if (!activeRec) return;
      const title = activeRec.title || 'Rekaman';
      const lines = [`Transkrip: ${title}`];
      if (activeRec.started_at) lines.push(`Direkam: ${new Date(activeRec.started_at).toLocaleString('id-ID', { dateStyle: 'long', timeStyle: 'short' })}`);
      lines.push(`Bahasa: ${(transcriptMeta?.language || '').startsWith('en') ? 'English' : 'Indonesia'}`, '');
      if (!transcript.length) lines.push('(Tidak ada ucapan yang dikenali.)');
      transcript.forEach((s) => lines.push(`[${formatTime(s.start_ms)}] ${s.text}`));
      const url = URL.createObjectURL(new Blob([lines.join('\n') + '\n'], { type: 'text/plain;charset=utf-8' }));
      const a = el('a', { href: url, download: `Transkrip ${title.replace(/[\\/:*?"<>|]+/g, '_')}.txt` });
      document.body.append(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    transcriptSearch.addEventListener('input', renderTranscript);

    function renderTranscript() {
      const q = transcriptSearch.value.trim().toLowerCase();
      const shown = q.length >= 2 ? transcript.filter((s) => s.text.toLowerCase().includes(q)) : transcript;
      transcriptList.replaceChildren(...(shown.length ? shown.map((s) => {
        const seg = el('button', { class: 'seg', onclick: () => { player.hidden = false; audio.currentTime = Math.max(0, s.start_ms - 500) / 1000; audio.play(); } },
          el('small', { text: formatTime(s.start_ms) }), ' ', s.text);
        seg.dataset.start = s.start_ms;
        seg.dataset.end = s.end_ms;
        return el('div', { class: 'segrow' }, seg, canEditTranscript
          ? el('button', { class: 'btn small', type: 'button', title: 'Perbaiki kalimat ini', 'aria-label': `Perbaiki kalimat ${formatTime(s.start_ms)}`, onclick: () => editSegment(s) }, 'Ubah')
          : null);
      }) : [el('p', { class: 'muted', text: q ? 'Tidak ditemukan.' : 'Tidak ada ucapan yang dikenali.' })]));
    }

    function setTranscript(full) {
      transcriptMeta = full.transcript ? { language: full.transcript.language, updated_at: full.transcript.updated_at || 0 } : null;
      transcript = full.transcript && Array.isArray(full.transcript.segments) ? full.transcript.segments : [];
      transcriptBox.hidden = !full.transcript;
      renderTranscript();
    }

    async function reloadTranscript(recId) {
      const full = (await api(`/notebooks/${id}/recordings/${recId}`)).data;
      if (activeRec?.id === recId) setTranscript(full);
    }

    /** Perbaiki atau hapus satu kalimat transkrip (editor saja); seluruh transkrip dikirim dengan waktu ubah baru. */
    function editSegment(seg) {
      const recId = activeRec?.id;
      composeDialog({
        title: `Perbaiki kalimat · ${formatTime(seg.start_ms)}`, action: 'Simpan', initial: seg.text, allowEmpty: true,
        hint: 'Kosongkan untuk menghapus kalimat ini.',
        send: async (text) => {
          const index = transcript.indexOf(seg);
          if (index < 0 || !recId) return;
          const segments = transcript.slice();
          if (text) segments[index] = { ...seg, text: text.slice(0, MAX_COMMENT) }; else segments.splice(index, 1);
          await api(`/notebooks/${id}/recordings/${recId}/transcript`, {
            method: 'PUT',
            body: { updated_at: Math.max(Date.now(), (transcriptMeta?.updated_at || 0) + 1), language: transcriptMeta?.language || 'id-ID', segments },
          });
        },
        after: () => recId && reloadTranscript(recId),
      });
    }

    function renderRecordings() {
      syncTabs();
      recList.replaceChildren(...(recordings.length ? recordings.map((r) => el('button', {
        class: 'item', 'aria-current': String(activeRec?.id === r.id),
        onclick: () => openRecording(r),
      }, el('span', { class: 'line', text: r.title }), el('small', { text: `${formatTime(r.duration_ms)} · ${r.marks_count} tanda` })))
        : [el('p', { class: 'muted', style: { margin: '0 4px' }, text: 'Belum ada rekaman.' })]));
    }

    async function openRecording(r, seekMs) {
      activeRec = r;
      renderRecordings();
      recTitle.textContent = 'Memuat…';
      player.hidden = false;
      try {
        const full = (await api(`/notebooks/${id}/recordings/${r.id}`)).data;
        marks = (full.marks || []).filter((m) => pageIndex.has(m.page_id));
        transcriptSearch.value = '';
        setTranscript(full);
        const url = await audioUrl(id, full);
        if (activeRec?.id !== r.id) return;
        recTitle.textContent = full.title;
        if (!url) { recTitle.textContent = `${full.title} (audio belum terunggah)`; return; }
        audio.src = url;
        if (seekMs != null) audio.currentTime = seekMs / 1000;
        pageNodes.forEach((_, pid) => drawMarks(pid));
      } catch (err) {
        recTitle.textContent = err.message;
      }
    }

    function drawMarks(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview || !node.img) return;
      node.markLayer.replaceChildren();
      node.box.classList.toggle('marks', showMarks);
      const { width, height } = node.preview;
      marks.filter((m) => m.page_id === pageId && Array.isArray(m.bounds) && m.bounds.length === 4).forEach((m) => {
        const [l, t, r, b] = inView(m.bounds, node.preview);
        const btn = el('button', {
          class: 'mark', title: `Putar dari ${formatTime(Math.max(0, m.t - SEEK_LEAD_MS))}`,
          'aria-label': `Putar rekaman dari ${formatTime(Math.max(0, m.t - SEEK_LEAD_MS))}`,
          style: { left: `${(l / width) * 100}%`, top: `${(t / height) * 100}%`, width: `${((r - l) / width) * 100}%`, height: `${((b - t) / height) * 100}%`, pointerEvents: 'auto' },
          onclick: () => { audio.currentTime = Math.max(0, m.t - SEEK_LEAD_MS) / 1000; audio.play(); },
        });
        btn.dataset.t = m.t;
        node.markLayer.append(btn);
      });
    }

    /** Sorotan lembut per kata untuk tulisan yang sedang diputar. */
    function drawWords(active) {
      const key = active.map((m) => `${m.page_id}:${m.t}:${m.bounds[0]}`).join();
      if (key === wordsShown) return;
      wordsShown = key;
      pageNodes.forEach((node, pid) => {
        const boxes = node.preview ? joinWords(active.filter((m) => m.page_id === pid).map((m) => m.bounds)) : [];
        node.wordLayer.replaceChildren(...boxes.map((b) => el('span', { class: 'word', style: softBox(b, node.preview) })));
      });
    }

    // Sorot tulisan yang sedang "diucapkan" dan ikuti halamannya.
    let lastFollowed = null;
    audio.addEventListener('timeupdate', () => {
      const pos = audio.currentTime * 1000;
      let current = null;
      marks.forEach((m) => { if (m.t <= pos && (!current || m.t > current.t)) current = m; });
      drawWords(marks.filter((m) => m.t <= pos && m.t > pos - REPLAY_WINDOW_MS && Array.isArray(m.bounds) && m.bounds.length === 4));
      transcriptList.querySelectorAll('.seg').forEach((b) => {
        const on = Number(b.dataset.start) <= pos && pos < Number(b.dataset.end);
        b.classList.toggle('active', on);
        if (on && !audio.paused && b.dataset.scrolled !== '1') { b.dataset.scrolled = '1'; b.scrollIntoView({ block: 'nearest' }); }
        if (!on) b.dataset.scrolled = '';
      });
      if (follow && current && !audio.paused && current.page_id !== lastFollowed) {
        lastFollowed = current.page_id;
        goTo(current.page_id);
      }
    });

    // ---- komentar: tanda di halaman, daftar di samping, utas di dialog
    let placing = false;
    let showResolved = false;
    const myRole = nb.role;
    const commentList = el('div');
    const placeBtn = el('button', { class: 'btn small', 'aria-pressed': 'false', onclick: () => { setPlacing(!placing); viewer.classList.remove('open'); } }, icon('comment'), el('span', { text: 'Komentari' }));
    placeBtn.title = 'Tambah komentar di halaman';
    const placeHint = el('div', { class: 'place-hint', hidden: true, role: 'status' }, 'Klik titik di halaman untuk menaruh komentar', el('button', { class: 'btn small', type: 'button', onclick: () => setPlacing(false) }, 'Batal'));
    const resolvedBox = el('input', { type: 'checkbox', onchange: (e) => { showResolved = e.target.checked; renderComments(); } });
    const dialog = el('dialog', { class: 'dlg' });
    cleanup.push(() => dialog.remove());

    function setPlacing(on) {
      placing = on;
      placeBtn.setAttribute('aria-pressed', String(on));
      placeHint.hidden = !on;
      pagesMain.classList.toggle('placing', on);
    }

    const threads = () => {
      const roots = comments.filter((c) => !c.parent_id && pageIndex.has(c.page_id));
      return roots.map((root) => ({ root, replies: comments.filter((c) => c.parent_id === root.id) }))
        .sort((a, b) => (pageIndex.get(a.root.page_id) - pageIndex.get(b.root.page_id)) || ((a.root.y ?? 0) - (b.root.y ?? 0)));
    };

    function renderComments() {
      resolvedRow.hidden = !comments.some((c) => c.resolved_at);
      const list = threads().filter((t) => showResolved || !t.root.resolved_at);
      commentList.replaceChildren(...(list.length ? list.map((t) => el('button', {
        class: 'item comment', onclick: () => { goTo(t.root.page_id); openThread(t.root.id); },
      }, avatar(t.root.user, true), el('span', { class: 'line' }, el('b', { text: t.root.user?.name || 'Anggota terhapus' }), el('small', { text: ` hal. ${pageIndex.get(t.root.page_id) + 1}` })),
        el('span', { class: `body${t.root.resolved_at ? ' muted' : ''}` }, bodyParts(t.root)),
        (t.replies.length || t.root.resolved_at) ? el('small', { class: 'meta', text: [t.replies.length ? `${t.replies.length} balasan` : null, t.root.resolved_at ? '✓ selesai' : null].filter(Boolean).join(' · ') }) : null))
        : [el('p', { class: 'muted hint', text: 'Belum ada komentar. Tekan Komentari di atas, lalu klik bagian halaman yang ingin ditanyakan.' })]));
      const open = threads().filter((t) => !t.root.resolved_at).length;
      tabButtons.comments?.querySelector('small')?.replaceChildren(open ? String(open) : '');
      pageNodes.forEach((_, pid) => drawPins(pid));
    }

    function drawPins(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview || !node.img) return;
      const { width, height, left = 0, top = 0 } = node.preview;
      node.pinLayer.replaceChildren(...threads().filter((t) => t.root.page_id === pageId && (showResolved || !t.root.resolved_at)).map((t) => el('button', {
        class: `pin${t.root.resolved_at ? ' done' : ''}`, title: t.root.body, 'aria-label': `Komentar dari ${t.root.user?.name || 'anggota'}: ${t.root.body}`,
        style: { left: `${(((t.root.x ?? 0) - left) / width) * 100}%`, top: `${(((t.root.y ?? 0) - top) / height) * 100}%` },
        onclick: (e) => { e.stopPropagation(); openThread(t.root.id); },
      }, String(t.replies.length + 1))));
    }

    async function reloadComments() {
      comments = (await api(`/notebooks/${id}/comments`)).data;
      renderComments();
    }

    function placeComment(pageId, e) {
      if (!placing) return;
      const node = pageNodes.get(pageId);
      if (!node || !node.preview || !node.img) { alert('Halaman ini belum punya pratinjau, jadi belum bisa diberi komentar.'); return; }
      const r = node.img.getBoundingClientRect();
      const x = ((e.clientX - r.left) / r.width) * node.preview.width + (node.preview.left || 0);
      const y = ((e.clientY - r.top) / r.height) * node.preview.height + (node.preview.top || 0);
      setPlacing(false);
      composeDialog({
        title: 'Komentar baru', action: 'Kirim', mention: true, hint: people.length > 1 ? 'Ketik @ untuk menyebut anggota. Mereka mendapat notifikasi.' : null,
        send: (body) => api(`/notebooks/${id}/comments`, { method: 'POST', body: { page_id: pageId, x, y, body } }),
      });
    }

    /** Isi komentar dengan @nama yang disebut ditebalkan. */
    function bodyParts(c) {
      const names = (c.mentions || []).map((m) => m.name).concat(c.mentions?.length || c.body.includes('@') ? people.map((p) => p.name) : [])
        .filter(Boolean).sort((a, b) => b.length - a.length);
      if (!names.length) return [c.body];
      const re = new RegExp(`(@(?:${names.map((n) => n.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|')}))(?![\\p{L}\\p{N}_])`, 'giu');
      return c.body.split(re).map((part, i) => (i % 2 ? el('span', { class: 'at-name', text: part }) : part));
    }

    /** Saran nama anggota saat mengetik @; panah dan Enter untuk memilih. */
    function withMentions(area) {
      const box = el('div', { class: 'suggest', hidden: true, role: 'listbox', 'aria-label': 'Sebut anggota' });
      let hits = [];
      let pick = 0;
      const query = () => area.value.slice(0, area.selectionStart).match(/(?:^|[\s(])@([^@\n]{0,40})$/);
      const draw = () => {
        box.hidden = !hits.length;
        box.replaceChildren(...hits.map((p, i) => el('button', { type: 'button', role: 'option', 'aria-selected': String(i === pick), onmousedown: (e) => { e.preventDefault(); choose(p); } }, avatar(p, true), p.name)));
      };
      const update = () => {
        const q = query();
        const word = q?.[1].toLowerCase();
        hits = q ? people.filter((p) => p.id !== me?.id && p.name && p.name.toLowerCase().includes(word) && p.name.toLowerCase() !== word.trimEnd()).slice(0, 6) : [];
        pick = 0;
        draw();
      };
      const choose = (p) => {
        const q = query();
        if (!q) return;
        const end = area.selectionStart;
        const start = end - q[1].length;
        area.setRangeText(`${p.name} `, start, end, 'end');
        hits = [];
        draw();
        area.focus();
      };
      area.addEventListener('input', update);
      area.addEventListener('blur', () => { hits = []; draw(); });
      area.addEventListener('keydown', (e) => {
        if (!hits.length) return;
        if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { pick = (pick + (e.key === 'ArrowDown' ? 1 : hits.length - 1)) % hits.length; draw(); e.preventDefault(); }
        else if (e.key === 'Enter' || e.key === 'Tab') { choose(hits[pick]); e.preventDefault(); }
        else if (e.key === 'Escape') { hits = []; draw(); e.preventDefault(); e.stopPropagation(); }
      });
      return el('div', { class: 'mention-box' }, area, box);
    }

    /** Dialog tulis satu teks: komentar baru, ubah komentar, atau perbaiki kalimat transkrip. */
    function composeDialog({ title, action, send, mention = false, initial = '', allowEmpty = false, hint = null, after = reloadComments }) {
      const text = el('textarea', { rows: 4, maxlength: MAX_COMMENT, 'aria-label': title });
      text.value = initial;
      const msg = el('p', { class: 'err', role: 'alert' });
      openRootId = null;
      const submit = el('button', { class: 'btn primary', type: 'submit' }, action);
      const form = el('form', {
        method: 'dialog',
        onsubmit: async (e) => {
          e.preventDefault();
          if (!text.value.trim() && !allowEmpty) return;
          submit.disabled = true;
          try {
            await send(text.value.trim());
            dialog.close();
            await after();
          } catch (err) {
            msg.textContent = err.message;
            submit.disabled = false;
          }
        },
      }, el('h3', { text: title }), mention ? withMentions(text) : text, hint ? el('p', { class: 'muted', style: { margin: '6px 0 0', fontSize: '13px' }, text: hint }) : null, msg,
        el('div', { class: 'row' }, el('button', { class: 'btn', type: 'button', onclick: () => dialog.close() }, 'Batal'), submit));
      dialog.replaceChildren(form);
      if (!dialog.open) dialog.showModal();
      text.focus();
    }

    let openRootId = null; // utas yang sedang terbuka di dialog, untuk disegarkan saat ada balasan baru
    dialog.addEventListener('close', () => { openRootId = null; });

    function openThread(rootId) {
      const t = threads().find((x) => x.root.id === rootId);
      if (!t) { if (dialog.open) dialog.close(); return; }
      openRootId = rootId;
      const root = t.root;
      const canResolve = root.user?.id === me?.id || myRole === 'owner' || myRole === 'editor';
      const msg = el('p', { class: 'err', role: 'alert' });
      const run = async (fn) => {
        try { await fn(); await reloadComments(); openThread(rootId); } catch (err) { msg.textContent = err.message; }
      };
      const entry = (c) => el('div', { class: 'entry' },
        el('div', { class: 'who' }, avatar(c.user, true),
          el('b', { text: c.user?.name || 'Anggota terhapus' }),
          el('small', { class: 'muted', text: c.created_at ? new Date(c.created_at).toLocaleString('id-ID', { dateStyle: 'medium', timeStyle: 'short' }) : '' })),
        el('p', {}, bodyParts(c)),
        el('div', { class: 'row left' },
          c.user?.id === me?.id ? el('button', { class: 'btn small', type: 'button', onclick: () => composeDialog({
            title: 'Ubah komentar', action: 'Simpan', mention: true, initial: c.body,
            send: (body) => api(`/notebooks/${id}/comments/${c.id}`, { method: 'PATCH', body: { body } }),
          }) }, 'Ubah') : null,
          (c.user?.id === me?.id || myRole === 'owner') ? el('button', { class: 'btn small danger', type: 'button', onclick: () => {
            if (confirm('Hapus komentar ini?')) run(() => api(`/notebooks/${id}/comments/${c.id}`, { method: 'DELETE' }));
          } }, 'Hapus') : null));
      const reply = el('textarea', { rows: 2, maxlength: MAX_COMMENT, placeholder: 'Balas', 'aria-label': 'Balas' });
      const form = el('form', {
        onsubmit: (e) => {
          e.preventDefault();
          if (reply.value.trim()) run(() => api(`/notebooks/${id}/comments`, { method: 'POST', body: { parent_id: root.id, body: reply.value.trim() } }));
        },
      }, withMentions(reply), el('div', { class: 'row' },
        canResolve ? el('button', { class: 'btn', type: 'button', onclick: () => run(() => api(`/notebooks/${id}/comments/${root.id}`, { method: 'PATCH', body: { resolved: !root.resolved_at } })) },
          root.resolved_at ? 'Buka lagi' : '✓ Selesai') : null,
        el('button', { class: 'btn', type: 'button', onclick: () => dialog.close() }, 'Tutup'),
        el('button', { class: 'btn primary', type: 'submit' }, 'Kirim balasan')));
      dialog.replaceChildren(el('h3', { text: `Komentar · hal. ${pageIndex.get(root.page_id) + 1}` }),
        el('div', { class: 'thread' }, [root, ...t.replies].map(entry)), msg, form);
      if (!dialog.open) dialog.showModal();
      readAlerts({ thread_id: rootId });
    }

    // ---- cari di buku: teks halaman (dikirim aplikasi bersama pratinjau) dan transkrip rekaman
    const searchInput = el('input', { type: 'search', placeholder: 'Cari di buku ini', 'aria-label': 'Cari di buku ini', maxlength: 80 });
    const searchResults = el('div', { class: 'results', 'aria-live': 'polite' });
    let searchTimer = null;
    let searchSeq = 0;
    searchInput.addEventListener('input', () => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(runSearch, 400);
    });
    cleanup.push(() => clearTimeout(searchTimer));

    async function runSearch() {
      const q = searchInput.value.trim();
      const seq = ++searchSeq;
      aside.classList.toggle('searching', q.length >= 2);
      if (q.length < 2) { searchResults.replaceChildren(); return; }
      searchResults.replaceChildren(el('p', { class: 'muted hint', text: 'Mencari…' }));
      try {
        const res = await api(`/notebooks/${id}/search?q=${encodeURIComponent(q)}`);
        if (seq !== searchSeq) return;
        const hits = res.data.filter((h) => h.type !== 'page' || pageIndex.has(h.page_id));
        searchResults.replaceChildren(...(hits.length ? hits.map((h) => h.type === 'page'
          ? el('button', { class: 'item', onclick: () => showHit(h) },
              el('small', { text: `Halaman ${pageIndex.get(h.page_id) + 1}` }), el('span', { class: 'line', text: h.text }))
          : el('button', { class: 'item', onclick: () => playHit(h) },
              el('small', { text: `${h.title}, ${formatTime(h.start_ms)}` }), el('span', { class: 'line', text: h.text })))
          : [el('p', { class: 'muted hint', text: 'Tidak ditemukan. Tulisan tangan hanya bisa dicari kalau sudah pernah dikenali di aplikasi (Cari atau Ke teks).' })]),
        res.truncated ? el('p', { class: 'muted hint', text: 'Hanya 200 hasil pertama yang ditampilkan.' }) : '');
      } catch (err) {
        if (seq === searchSeq) searchResults.replaceChildren(el('p', { class: 'err hint', text: err.message }));
      }
    }

    function showHit(h) {
      goTo(h.page_id);
      const node = pageNodes.get(h.page_id);
      if (!node || !node.preview || !Array.isArray(h.bounds) || h.bounds.length !== 4) return;
      const box = el('div', { class: 'word hit', style: softBox(h.bounds, node.preview) });
      node.box.append(box);
      setTimeout(() => box.remove(), 4000);
    }

    function playHit(h) {
      const rec = recordings.find((r) => r.id === h.recording_id);
      if (!rec) return;
      const seek = Math.max(0, h.start_ms - 500);
      if (activeRec?.id === rec.id && audio.src) { player.hidden = false; audio.currentTime = seek / 1000; audio.play().catch(() => {}); return; }
      openRecording(rec, seek).then(() => audio.play().catch(() => {}));
    }

    // ---- siapa sedang di halaman mana (client event "viewing" di channel presence, sama dengan aplikasi)
    const members = new Map(); // user id -> { name, color }
    const viewing = new Map(); // user id -> page id
    const pageButtons = new Map(); // page id -> tombol nomor halaman
    const whoBox = el('div', { class: 'people', role: 'group', 'aria-label': 'Sedang membuka' });
    let myPage = null;

    function renderPresence() {
      const others = [...members.entries()].filter(([uid]) => uid !== me?.id);
      whoBox.replaceChildren(...others.slice(0, 5).map(([uid, m]) => {
        const pid = viewing.get(uid);
        const on = pid && pageIndex.has(pid);
        const label = on ? `${m.name}, halaman ${pageIndex.get(pid) + 1}` : `${m.name}, belum membuka halaman`;
        return el('button', { class: 'person', type: 'button', title: label, 'aria-label': label, onclick: () => on && goTo(pid) }, avatar(m), on ? el('small', { text: String(pageIndex.get(pid) + 1) }) : null);
      }), others.length > 5 ? el('span', { class: 'more', text: `+${others.length - 5}` }) : '');
      pageButtons.forEach((btn, pid) => {
        const here = others.filter(([uid]) => viewing.get(uid) === pid);
        btn.querySelector('.dots')?.remove();
        if (here.length) btn.append(el('span', { class: 'dots' }, here.slice(0, 3).map(([, m]) => el('span', { class: 'dot', title: m.name, style: { background: m.color } }))));
        btn.title = here.length ? `Dibuka: ${here.map(([, m]) => m.name).join(', ')}` : '';
      });
    }

    /** Halaman yang paling banyak terlihat di layar sekarang. */
    function visiblePage() {
      const box = pagesMain.getBoundingClientRect();
      const view = { top: Math.max(box.top, 0), bottom: Math.min(box.bottom, window.innerHeight) };
      let best = null;
      let bestArea = 0;
      pageNodes.forEach((node, pid) => {
        const r = node.box.getBoundingClientRect();
        const area = Math.max(0, Math.min(r.bottom, view.bottom) - Math.max(r.top, view.top));
        if (area > bestArea) { bestArea = area; best = pid; }
      });
      return best;
    }

    function announce(force = false) {
      const pid = editor ? editor.page : visiblePage();
      if (!force && pid === myPage) return;
      myPage = pid;
      if (me && live) live.whisper('viewing', { user_id: me.id, page_id: pid });
    }
    let announceTimer = null;
    const onScrollAnnounce = () => { clearTimeout(announceTimer); announceTimer = setTimeout(() => announce(), 800); };
    pagesMain.addEventListener('scroll', onScrollAnnounce, { passive: true });
    window.addEventListener('scroll', onScrollAnnounce, { passive: true });
    cleanup.push(() => { clearTimeout(announceTimer); window.removeEventListener('scroll', onScrollAnnounce); });

    function onPresence(event, data) {
      switch (event) {
        case 'pusher_internal:subscription_succeeded': {
          members.clear();
          const hash = data?.presence?.hash || {};
          Object.entries(hash).forEach(([uid, info]) => members.set(Number(uid), info || {}));
          [...viewing.keys()].forEach((uid) => { if (!members.has(uid)) viewing.delete(uid); });
          announce(true);
          break;
        }
        case 'pusher_internal:member_added':
          members.set(Number(data.user_id), data.user_info || {});
          announce(true); // supaya yang baru bergabung tahu kita di halaman mana
          break;
        case 'pusher_internal:member_removed':
          members.delete(Number(data.user_id));
          viewing.delete(Number(data.user_id));
          break;
        case 'client-viewing': {
          const uid = Number(data?.user_id);
          if (!uid || uid === me?.id) return;
          if (data.page_id) viewing.set(uid, data.page_id); else viewing.delete(uid);
          break;
        }
        default:
          return;
      }
      renderPresence();
    }

    const followBox = el('input', { type: 'checkbox', checked: true, onchange: (e) => { follow = e.target.checked; } });
    const marksBox = el('input', { type: 'checkbox', onchange: (e) => { showMarks = e.target.checked; pageNodes.forEach((_, pid) => drawMarks(pid)); } });

    const resolvedRow = el('label', { class: 'toggle' }, resolvedBox, 'Tampilkan yang sudah selesai');
    const recSection = el('div', {}, recList,
      el('label', { class: 'toggle' }, followBox, 'Saat diputar, sorot tulisan dan ikuti halamannya'),
      el('label', { class: 'toggle' }, marksBox, 'Tampilkan semua tulisan yang bisa diklik'),
      transcriptBox);

    /** Halaman mendatar tampil utuh; halaman yang sangat panjang dipotong setinggi kertas biasa. */
    const shapeLeaf = (leaf, preview) => { if (preview?.width && preview?.height) leaf.style.aspectRatio = String(Math.max(preview.width / preview.height, 1 / 1.3)); };

    // Gambar kecil halaman; dimuat hanya saat terlihat di samping.
    const seenThumbs = new Set();
    async function drawThumb(pid) {
      const preview = pageNodes.get(pid)?.preview;
      if (!preview || !seenThumbs.has(pid)) return;
      try {
        const url = await assetUrl(id, preview.asset_id);
        const leaf = pageButtons.get(pid).querySelector('.leaf');
        shapeLeaf(leaf, preview);
        leaf.replaceChildren(await shrunk(url, leaf.clientWidth * devicePixelRatio));
      } catch { /* tetap tampil sebagai kertas kosong */ }
    }
    const thumbObserver = new IntersectionObserver((entries) => entries.forEach((e) => {
      if (!e.isIntersecting) return;
      thumbObserver.unobserve(e.target);
      seenThumbs.add(e.target.dataset.page);
      drawThumb(e.target.dataset.page);
    }));
    cleanup.push(() => thumbObserver.disconnect());
    const thumbs = el('div', { class: 'thumbs' }, pages.map((p, i) => {
      const btn = el('button', { class: 'thumb', 'data-page': p.id, 'aria-label': `Buka halaman ${i + 1}`, onclick: () => goTo(p.id) },
        el('span', { class: 'leaf' }), String(i + 1));
      shapeLeaf(btn.firstChild, p.preview);
      pageButtons.set(p.id, btn);
      return btn;
    }));

    // Panel samping bertab; tab yang tidak ada isinya disembunyikan.
    const panels = { pages: thumbs, outline: outlineBox, recordings: recSection, comments: el('div', {}, commentList, resolvedRow) };
    const tabNames = { pages: ['pages', 'Halaman'], outline: ['list', 'Isi'], recordings: ['mic', 'Rekaman'], comments: ['comment', 'Komentar'] };
    Object.entries(tabNames).forEach(([k, [ic, label]]) => {
      tabButtons[k] = el('button', { type: 'button', role: 'tab', id: `tab-${k}`, 'aria-controls': `panel-${k}`, onclick: () => openTab(k) }, icon(ic), label, k === 'comments' ? el('small') : null);
      panels[k].id = `panel-${k}`;
      panels[k].setAttribute('role', 'tabpanel');
      panels[k].setAttribute('aria-labelledby', `tab-${k}`);
    });
    function openTab(k) {
      tab = k;
      Object.keys(panels).forEach((x) => { panels[x].hidden = x !== k; tabButtons[x].setAttribute('aria-selected', String(x === k)); });
    }
    function syncTabs() {
      if (!tabButtons.pages) return;
      tabButtons.outline.hidden = !outline.length;
      tabButtons.recordings.hidden = !recordings.length;
      if (tabButtons[tab].hidden) openTab('pages');
    }

    const aside = el('aside', { 'aria-label': 'Isi buku' },
      el('div', { class: 'side-top' }, searchInput, el('div', { class: 'tabs', role: 'tablist' }, Object.values(tabButtons))),
      searchResults, el('div', { class: 'panels' }, Object.values(panels)));
    const viewer = el('div', { class: 'viewer' }, aside,
      el('button', { class: 'veil', 'aria-label': 'Tutup daftar', onclick: () => viewer.classList.remove('open') }),
      el('div', { class: 'desk' }, placeHint, pagesMain, zoomBar, player));
    const menuBtn = el('button', { class: 'btn icon-btn quiet menu', 'aria-label': 'Halaman, rekaman, dan komentar', onclick: () => viewer.classList.toggle('open') }, icon('menu'));

    openTab('pages');
    renderRecordings();
    pagesMain.append(...pages.map(buildPage));
    readSettings();
    show(header(nb.title, { actions: [whoBox, liveBadge, writeBtn, placeBtn, menuBtn] }), viewer, dialog);
    pageButtons.forEach((btn) => thumbObserver.observe(btn));
    renderComments();
    setZoom(1);
    if (threadToOpen) {
      const t = threads().find((x) => x.root.id === threadToOpen);
      if (t) { openTab('comments'); document.getElementById(`page-${t.root.page_id}`)?.scrollIntoView({ block: 'start' }); openThread(threadToOpen); }
    }

    if (startPage) document.getElementById(`page-${startPage}`)?.scrollIntoView({ block: 'start' });

    // Perubahan dari anggota lain: langsung lewat Reverb; pengecekan berkala tetap jalan sebagai cadangan
    // (tiap 20 detik saat tidak tersambung, tiap 60 detik saat tersambung).
    async function refresh() {
      try {
        const [fresh, recs] = await Promise.all([
          api(`/notebooks/${id}/pages`).then((r) => r.data),
          api(`/notebooks/${id}/recordings`).then((r) => r.data),
        ]);
        if (fresh.map((p) => p.id).join() !== pages.map((p) => p.id).join()) { if (!dialog.open && !editor) notebookView(id); return; }
        fresh.forEach((p) => {
          const node = pageNodes.get(p.id);
          if (!node || !p.preview || node.preview?.asset_id === p.preview.asset_id) return;
          const hadPreview = !!node.preview;
          node.preview = p.preview;
          drawThumb(p.id);
          if (!hadPreview) { node.box.querySelector('.none')?.remove(); renderPlaceholder(node); }
        });
        loadVisible();
        const changed = recs.some((r) => {
          const old = recordings.find((o) => o.id === r.id);
          return !old || old.marks_count !== r.marks_count || old.duration_ms !== r.duration_ms || old.transcript_updated_at !== r.transcript_updated_at;
        }) || recs.length !== recordings.length;
        if (changed) {
          const active = activeRec && recs.find((r) => r.id === activeRec.id);
          const old = activeRec && recordings.find((r) => r.id === activeRec.id);
          recordings = recs;
          renderRecordings();
          if (active && old && active.transcript_updated_at !== old.transcript_updated_at) reloadTranscript(active.id);
          if (active && old && active.marks_count !== old.marks_count) {
            marks = ((await api(`/notebooks/${id}/recordings/${active.id}`)).data.marks || []).filter((m) => pageIndex.has(m.page_id));
            pageNodes.forEach((_, pid) => drawMarks(pid));
          }
        }
        await refreshComments();
      } catch { /* coba lagi di putaran berikutnya */ }
    }

    /** Komentar baru dari anggota lain; utas yang sedang dibuka ikut diperbarui kecuali kita sedang mengetik balasan. */
    async function refreshComments() {
      const fresher = (await api(`/notebooks/${id}/comments`)).data;
      const sig = (list) => list.map((c) => `${c.id}:${c.updated_at}`).join();
      if (sig(fresher) === sig(comments)) return;
      comments = fresher;
      renderComments();
      const typing = [...dialog.querySelectorAll('textarea')].some((t) => t.value.trim());
      if (dialog.open && openRootId && !typing) openThread(openRootId);
    }

    async function refreshSettings() {
      const fresh = (await api(`/notebooks/${id}`)).data;
      nb = fresh;
      document.querySelector('header .title').textContent = nb.title;
      readSettings();
    }

    let liveOn = false;
    let refreshQueued = null;
    const queueRefresh = () => { clearTimeout(refreshQueued); refreshQueued = setTimeout(refresh, 300); };
    const setLive = (on) => {
      const was = liveOn;
      liveOn = on;
      liveBadge.classList.toggle('on', on);
      liveBadge.replaceChildren(el('span', { text: on ? 'Langsung' : 'Tidak langsung' }));
      liveBadge.title = on ? 'Perubahan dari anggota lain muncul langsung.' : 'Tidak tersambung langsung; perubahan dicek tiap 20 detik.';
      if (on && !was) { refresh(); refreshSettings().catch(() => {}); } // kejar yang terlewat selama putus
    };
    setLive(false);

    let live = null;
    live = hub.join(`presence-notebook.${id}`, (event, data) => {
      editor?.event(event, data);
      if (event !== 'notebook.changed') { onPresence(event, data); return; }
      if (!data) return;
      const d = data.data || {};
      switch (data.kind) {
        case 'pages.changed': case 'page.preview': case 'recording.changed': case 'recording.deleted':
          queueRefresh(); break;
        case 'comment.changed':
          refreshComments().catch(() => {}); break;
        case 'notebook.updated':
          refreshSettings().catch(() => {}); break;
        case 'notebook.deleted':
          errorView('Buku ini dihapus pemiliknya.'); break;
        case 'member.removed':
          if (me && d.user_id === me.id) errorView('Kamu dikeluarkan dari buku ini.');
          break;
        default:
      }
    }, (on) => { setLive(on); if (!on) { members.clear(); viewing.clear(); renderPresence(); } });
    cleanup.push(() => live.stop());

    let tick = 0;
    const timer = setInterval(() => { tick++; if (!liveOn || tick % 3 === 0) refresh(); }, REFRESH_MS);
    cleanup.push(() => clearInterval(timer), () => clearTimeout(refreshQueued));
  }

  // ------------------------------------------------------------------ router

  async function route() {
    const hash = location.hash || '#/';
    const invite = hash.match(/^#\/invite\/([A-Za-z0-9_-]+)$/);
    if (invite) { inviteView(invite[1]); return; }
    if (token && hash === '#/login') { location.replace('#/'); return; }
    if (!token) { loginView(hash === '#/login' ? '#/' : hash); return; }
    if (!me) {
      try { me = (await api('/me')).data ?? null; } catch (err) { if (err.status === 401) { loginView(hash); return; } }
    }
    if (me) { listenAlerts(); loadAlerts(); }
    const nb = hash.match(/^#\/nb\/([A-Za-z0-9]+)(?:\/c\/([A-Za-z0-9]+))?$/);
    if (nb) { notebookView(nb[1], nb[2] || null); return; }
    if (hash === '#/akun' && me) { accountView(); return; }
    listView();
  }

  window.addEventListener('hashchange', route);
  route();
})();
