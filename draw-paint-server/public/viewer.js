// Penampil web Draw Paint: masuk, daftar buku, lihat halaman (gambar pratinjau dari aplikasi),
// daftar isi, rekaman dengan sorotan tulisan dan transkrip, serta komentar. Menulis di halaman tetap di aplikasi Android.
// Semua teks dari server dipasang lewat textContent, tidak pernah lewat innerHTML.
(() => {
  'use strict';

  const API = window.DRAWPAINT.api;
  const TOKEN_KEY = 'drawpaint.token';
  const REPLAY_WINDOW_MS = 3000; // sama dengan Replay.WINDOW_MS di aplikasi
  const SEEK_LEAD_MS = 2000; // mulai 2 detik sebelum tulisan, sama dengan aplikasi
  const REFRESH_MS = 20000;
  const MAX_COMMENT = 2000; // sama dengan batas server
  const app = document.getElementById('app');

  let token = localStorage.getItem(TOKEN_KEY);
  let me = null;
  let cleanup = [];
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

  // Warna sampul kulit; dipilih dari judul dengan rumus yang sama dengan aplikasi (ui/BookCover.kt).
  const LEATHER = ['#1f4035', '#5a2328', '#22304a', '#6e4226', '#33393b'];
  const leatherOf = (title) => LEATHER[[...title].reduce((sum, ch) => sum + ch.codePointAt(0), 0) % LEATHER.length];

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
    const ids = rec.segments && rec.segments.length ? rec.segments : (rec.asset_id ? [rec.asset_id] : []);
    if (!ids.length) return null;
    if (ids.length === 1) return assetUrl(notebookId, ids[0]);
    // Rekaman langsung: potongan AAC (ADTS) bisa disambung begitu saja.
    const parts = await Promise.all(ids.map((id) =>
      fetch(`${API}/notebooks/${notebookId}/assets/${id}/download`, { headers: { Authorization: `Bearer ${token}` } })
        .then((r) => { if (!r.ok) throw new ApiError(r.status, null); return r.blob(); })));
    return URL.createObjectURL(new Blob(parts, { type: 'audio/aac' }));
  }

  function signOutLocal() {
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

  function header(title, { back = true, actions = [] } = {}) {
    return el('header', {},
      back ? el('a', { href: '#/', class: 'btn small quiet', 'aria-label': 'Kembali ke rak buku' }, icon('back'), 'Rak') : null,
      el('div', { class: 'title', text: title }),
      ...actions,
      me && !back ? el('button', { class: 'btn small quiet', onclick: logout }, 'Keluar') : null);
  }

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
    show(header('Draw Paint'), el('div', { class: 'center' },
      el('div', {}, el('h1', { text: 'Buku tidak bisa dibuka' }), el('p', { class: 'err', text: message }),
        el('a', { href: '#/', class: 'btn' }, 'Kembali ke rak buku'))));
  }

  // ------------------------------------------------------------------ realtime (Reverb, protokol Pusher)

  /**
   * Berlangganan satu channel Reverb dengan token login yang sama. Tersambung ulang sendiri
   * (jeda 1, 2, 4… sampai 30 detik). onEvent(nama, data) untuk event channel, onState(true/false)
   * saat langganan aktif/putus. Event presence (pusher_internal:*) ikut diteruskan ke onEvent.
   * Mengembalikan { stop, whisper(event, data) } — whisper mengirim client event ke anggota lain.
   */
  function subscribeLive(channel, onEvent, onState) {
    let ws = null;
    let stopped = false;
    let attempt = 0;
    let retry = null;
    let idle = null;
    let lastMessage = 0;

    function schedule() {
      if (stopped) return;
      clearTimeout(retry);
      retry = setTimeout(open, Math.min(30000, 1000 * 2 ** Math.min(attempt++, 5)));
    }

    function send(event, data, toChannel) {
      if (ws && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(toChannel ? { event, data, channel: toChannel } : { event, data }));
    }

    async function open() {
      if (stopped) return;
      try {
        if (!realtimeConfig) realtimeConfig = (await api('/config')).realtime;
      } catch { schedule(); return; }
      const c = realtimeConfig;
      if (!c || !c.key || !c.host) return; // realtime tidak diaktifkan di server: tetap memakai pengecekan berkala
      const scheme = c.scheme === 'https' ? 'wss' : 'ws';
      ws = new WebSocket(`${scheme}://${c.host}:${c.port}/app/${encodeURIComponent(c.key)}?protocol=7&client=drawpaint-web&version=1.0`);
      ws.onmessage = (m) => { lastMessage = Date.now(); handle(m.data); };
      ws.onclose = () => { socketId = null; clearInterval(idle); onState(false); schedule(); };
      ws.onerror = () => ws.close();
    }

    async function handle(raw) {
      let msg;
      try { msg = JSON.parse(raw); } catch { return; }
      let data = msg.data;
      if (typeof data === 'string') { try { data = JSON.parse(data); } catch { /* bukan JSON */ } }
      switch (msg.event) {
        case 'pusher:connection_established': {
          socketId = data.socket_id;
          const timeout = (data.activity_timeout || 30) * 1000;
          clearInterval(idle);
          idle = setInterval(() => { if (Date.now() - lastMessage > timeout) send('pusher:ping', {}); }, timeout / 2);
          try {
            const res = await fetch(realtimeConfig.auth_endpoint, {
              method: 'POST',
              headers: { Accept: 'application/json', 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
              body: JSON.stringify({ socket_id: data.socket_id, channel_name: channel }),
            });
            if (res.status === 401 || res.status === 403) { stop(); return; } // bukan anggota lagi / sesi habis
            if (!res.ok) throw new Error(String(res.status));
            const auth = await res.json();
            send('pusher:subscribe', { channel, auth: auth.auth, channel_data: auth.channel_data });
          } catch {
            ws.close();
          }
          break;
        }
        case 'pusher_internal:subscription_succeeded':
          attempt = 0;
          onState(true);
          onEvent(msg.event, data);
          break;
        case 'pusher:ping':
          send('pusher:pong', {});
          break;
        default:
          if (msg.channel === channel && !msg.event.startsWith('pusher:')) onEvent(msg.event, data);
      }
    }

    function stop() {
      stopped = true;
      clearTimeout(retry);
      clearInterval(idle);
      if (ws) { ws.onclose = null; ws.close(); }
      socketId = null;
      onState(false);
    }

    open();
    return { stop, whisper: (event, data) => send(`client-${event}`, data, channel) };
  }

  // ------------------------------------------------------------------ masuk / daftar

  function loginView(next, note) {
    let mode = 'login';
    const msg = el('p', { class: 'err', role: 'alert' });
    const name = el('input', { type: 'text', autocomplete: 'name', maxlength: 80 });
    const nameRow = el('label', { class: 'field' }, 'Nama', name);
    const email = el('input', { type: 'email', autocomplete: 'email', required: true });
    const password = el('input', { type: 'password', autocomplete: 'current-password', required: true, minlength: 8 });
    const submit = el('button', { class: 'btn primary', type: 'submit' }, 'Masuk');
    const tabLogin = el('button', { type: 'button', 'aria-pressed': 'true' }, 'Masuk');
    const tabRegister = el('button', { type: 'button', 'aria-pressed': 'false' }, 'Daftar');
    const reveal = el('button', { type: 'button', 'aria-pressed': 'false', onclick: () => {
      const on = password.type === 'password';
      password.type = on ? 'text' : 'password';
      reveal.textContent = on ? 'Tutup' : 'Lihat';
      reveal.setAttribute('aria-pressed', String(on));
      password.focus();
    } }, 'Lihat');
    reveal.setAttribute('aria-label', 'Lihat password');

    function setMode(m) {
      mode = m;
      tabLogin.setAttribute('aria-pressed', String(m === 'login'));
      tabRegister.setAttribute('aria-pressed', String(m === 'register'));
      nameRow.hidden = m === 'login';
      name.required = m === 'register';
      password.autocomplete = m === 'login' ? 'current-password' : 'new-password';
      submit.textContent = m === 'login' ? 'Masuk' : 'Buat akun';
      msg.textContent = '';
    }
    tabLogin.addEventListener('click', () => setMode('login'));
    tabRegister.addEventListener('click', () => setMode('register'));

    const form = el('form', {
      onsubmit: async (e) => {
        e.preventDefault();
        submit.disabled = true;
        msg.textContent = '';
        try {
          const body = { email: email.value, password: password.value, device_name: 'Browser' };
          if (mode === 'register') body.name = name.value;
          const res = await api(`/auth/${mode}`, { method: 'POST', body });
          token = res.token;
          me = res.user;
          localStorage.setItem(TOKEN_KEY, token);
          location.hash = next || '#/';
        } catch (err) {
          msg.textContent = err.message;
        } finally {
          submit.disabled = false;
        }
      },
    }, el('div', { class: 'switch' }, tabLogin, tabRegister), nameRow,
      el('label', { class: 'field' }, 'Email', email),
      el('div', { class: 'secret' }, el('label', { class: 'field' }, 'Password', password), reveal), msg, submit);
    setMode('login');

    show(el('div', { class: 'gate' },
      el('div', { class: 'leather' }, el('span', { text: 'Draw Paint' })),
      el('div', { class: 'form' },
        el('h1', { text: 'Buka rak buku Anda' }),
        el('p', { class: 'muted', text: note || 'Pakai akun yang sama dengan aplikasi Draw Paint di HP atau tablet.' }),
        form)));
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
    const frame = (count, body) => show(header('Draw Paint', { back: false }), el('main', { class: 'shelf' },
      el('div', { class: 'shelf-in' }, el('h1', { text: 'Rak buku' }), el('p', { class: 'muted count', text: count }), body)));
    frame('Memuat…', '');
    let books;
    try {
      books = (await api('/notebooks')).data;
    } catch (err) {
      if (err.status === 401) { loginView('#/'); return; }
      errorView(err.message);
      return;
    }
    const roles = { owner: 'Pemilik', editor: 'Bisa mengedit', viewer: 'Hanya melihat' };
    const grid = books.length
      ? el('div', { class: 'grid' }, books.map((b) => el('a', { class: 'book', href: `#/nb/${b.id}`, 'aria-label': b.title },
          el('span', { class: 'cover leather', ref: (n) => n.style.setProperty('--leather', leatherOf(b.title)) }, el('b', { text: b.title }), el('i')),
          el('span', { class: 'meta' }, b.pages_count != null ? el('strong', { text: `${b.pages_count} halaman` }) : null, roles[b.role] || b.role))))
      : el('p', { class: 'muted', text: 'Belum ada buku di sini. Di aplikasi, buka sebuah buku lalu ketuk Bagikan → Unggah ke cloud. Buku dari link undangan teman juga akan muncul di sini.' });
    frame([me?.name, `${books.length} buku`].filter(Boolean).join(', '), grid);
  }

  // ------------------------------------------------------------------ penampil buku

  async function notebookView(id) {
    show(header('Memuat…'), el('div', { class: 'center' }, el('p', { class: 'muted', text: 'Memuat buku…' })));
    let nb, pages, recordings, comments;
    try {
      [nb, pages, recordings, comments] = await Promise.all([
        api(`/notebooks/${id}`).then((r) => r.data),
        api(`/notebooks/${id}/pages`).then((r) => r.data),
        api(`/notebooks/${id}/recordings`).then((r) => r.data),
        api(`/notebooks/${id}/comments`).then((r) => r.data),
      ]);
    } catch (err) {
      if (err.status === 401) { loginView(`#/nb/${id}`); return; }
      errorView(err.status === 403 || err.status === 404 ? 'Buku ini tidak ada atau Anda bukan anggotanya.' : err.message);
      return;
    }

    let zoom = 1;
    const liveBadge = el('span', { class: 'live', role: 'status' });
    let marks = [];
    let activeRec = null;
    let follow = true;
    let showMarks = false;
    const pageNodes = new Map(); // page id -> { box, img, markLayer, preview }

    const pagesMain = el('main', { class: 'pages', tabindex: '-1' });
    const zoomLabel = el('span', { 'aria-live': 'polite' });
    const setZoom = (z) => {
      zoom = Math.min(3, Math.max(0.4, z));
      zoomLabel.textContent = `${Math.round(zoom * 100)}%`;
      pageNodes.forEach((n) => { n.box.style.width = `${Math.round(820 * zoom)}px`; n.box.style.maxWidth = zoom <= 1 ? '100%' : 'none'; });
      loadVisible();
    };
    const zoomBar = el('div', { class: 'zoom', role: 'group', 'aria-label': 'Ukuran halaman' },
      el('button', { class: 'btn small quiet', 'aria-label': 'Perkecil', onclick: () => setZoom(zoom - 0.2) }, '−'),
      zoomLabel,
      el('button', { class: 'btn small quiet', 'aria-label': 'Perbesar', onclick: () => setZoom(zoom + 0.2) }, '+'),
      el('button', { class: 'btn small quiet', onclick: () => setZoom(1) }, 'Pas'));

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
      const markLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      const linkLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      const pinLayer = el('div', { style: { position: 'absolute', inset: '0', pointerEvents: 'none' } });
      box.append(el('div', { class: 'num', text: `Halaman ${index + 1}` }));
      box.addEventListener('click', (e) => placeComment(p.id, e));
      const node = { box, img: null, markLayer, linkLayer, pinLayer, preview: p.preview, loaded: null };
      pageNodes.set(p.id, node);
      renderPlaceholder(node);
      return box;
    }

    function renderPlaceholder(node) {
      if (!node.preview) {
        node.box.prepend(el('div', { class: 'none', text: 'Pratinjau halaman ini belum ada. Pratinjau dibuat otomatis setelah halaman diubah atau dibuka di aplikasi Android.' }));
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
        if (!node.markLayer.isConnected) node.box.append(node.markLayer, node.linkLayer, node.pinLayer);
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
        outline.length ? el('h2', { text: 'Daftar isi' }) : '',
        ...outline.map((e) => el('button', { class: `item${e.level === 1 ? ' sub' : ''}`, onclick: () => goTo(e.page) },
          e.title, ' ', el('small', { text: `hal. ${pageIndex.get(e.page) + 1}` }))));
      pageNodes.forEach((_, pid) => drawLinks(pid));
    }

    function drawLinks(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview) return;
      const { width, height } = node.preview;
      node.linkLayer.replaceChildren(...links.filter((l) => l.page === pageId).map((l) => {
        const [x0, y0, x1, y1] = l.b;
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

    const recList = el('div');
    const player = el('div', { class: 'player', hidden: true });
    const audio = el('audio', { controls: true, preload: 'auto' });
    const recTitle = el('div', { style: { fontWeight: '600', whiteSpace: 'nowrap' } });
    player.append(recTitle, audio);
    cleanup.push(() => { audio.pause(); audio.removeAttribute('src'); });

    // ---- transkrip rekaman yang sedang dibuka (dibuat di aplikasi Android)
    let transcript = [];
    let transcriptMeta = null; // { language, updated_at }
    const canEditTranscript = nb.role === 'owner' || nb.role === 'editor';
    const transcriptBox = el('div', { class: 'transcript', hidden: true });
    const transcriptSearch = el('input', { type: 'search', placeholder: 'Cari di transkrip', 'aria-label': 'Cari di transkrip', maxlength: 80 });
    const transcriptList = el('div', { class: 'tlist' });
    const downloadTxt = el('button', { class: 'btn small', type: 'button', onclick: () => downloadTranscript() }, 'Unduh TXT');
    transcriptBox.append(el('div', { class: 'h2row' }, el('h2', { text: 'Transkrip' }), downloadTxt), transcriptSearch, transcriptList);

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
        const seg = el('button', { class: 'seg', onclick: () => { audio.currentTime = Math.max(0, s.start_ms - 500) / 1000; audio.play(); } },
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
      recSection.hidden = !recordings.length;
      recList.replaceChildren(...(recordings.length ? recordings.map((r) => el('button', {
        class: 'item', 'aria-current': String(activeRec?.id === r.id),
        onclick: () => openRecording(r),
      }, r.title, el('br'), el('small', { text: `${formatTime(r.duration_ms)} · ${r.marks_count} tanda` })))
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
        const [l, t, r, b] = m.bounds;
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

    // Sorot tulisan yang sedang "diucapkan" dan ikuti halamannya.
    let lastFollowed = null;
    audio.addEventListener('timeupdate', () => {
      const pos = audio.currentTime * 1000;
      document.querySelectorAll('.mark.active').forEach((m) => m.classList.remove('active'));
      let current = null;
      marks.forEach((m) => { if (m.t <= pos && (!current || m.t > current.t)) current = m; });
      pageNodes.forEach((node) => node.markLayer.querySelectorAll('.mark').forEach((b) => {
        const t = Number(b.dataset.t);
        if (t <= pos && t > pos - REPLAY_WINDOW_MS) b.classList.add('active');
      }));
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
    const placeBtn = el('button', { class: 'btn small', 'aria-pressed': 'false', onclick: () => { setPlacing(!placing); viewer.classList.remove('open'); } }, icon('comment'), 'Tambah');
    const placeHint = el('p', { class: 'muted hint', hidden: true, text: 'Klik titik di halaman untuk menaruh komentar.' });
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
      }, el('span', { class: 'dot', style: { background: t.root.user?.color || 'var(--control)' } }),
        el('small', { text: `${t.root.user?.name || 'Anggota terhapus'} · hal. ${pageIndex.get(t.root.page_id) + 1}` }), el('br'),
        el('span', { class: t.root.resolved_at ? 'muted' : null, text: t.root.body }),
        (t.replies.length || t.root.resolved_at) ? el('small', { class: 'meta', text: [t.replies.length ? `${t.replies.length} balasan` : null, t.root.resolved_at ? '✓ selesai' : null].filter(Boolean).join(' · ') }) : null))
        : [el('p', { class: 'muted', style: { margin: '0 4px' }, text: 'Belum ada komentar.' })]));
      pageNodes.forEach((_, pid) => drawPins(pid));
    }

    function drawPins(pageId) {
      const node = pageNodes.get(pageId);
      if (!node || !node.preview || !node.img) return;
      const { width, height } = node.preview;
      node.pinLayer.replaceChildren(...threads().filter((t) => t.root.page_id === pageId && (showResolved || !t.root.resolved_at)).map((t) => el('button', {
        class: `pin${t.root.resolved_at ? ' done' : ''}`, title: t.root.body, 'aria-label': `Komentar dari ${t.root.user?.name || 'anggota'}: ${t.root.body}`,
        style: { left: `${((t.root.x ?? 0) / width) * 100}%`, top: `${((t.root.y ?? 0) / height) * 100}%` },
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
      const x = ((e.clientX - r.left) / r.width) * node.preview.width;
      const y = ((e.clientY - r.top) / r.height) * node.preview.height;
      setPlacing(false);
      composeDialog({
        title: 'Komentar baru', action: 'Kirim',
        send: (body) => api(`/notebooks/${id}/comments`, { method: 'POST', body: { page_id: pageId, x, y, body } }),
      });
    }

    /** Dialog tulis satu teks: komentar baru, ubah komentar, atau perbaiki kalimat transkrip. */
    function composeDialog({ title, action, send, initial = '', allowEmpty = false, hint = null, after = reloadComments }) {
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
      }, el('h3', { text: title }), text, hint ? el('p', { class: 'muted', style: { margin: '6px 0 0', fontSize: '13px' }, text: hint }) : null, msg,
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
        el('div', { class: 'who' }, el('span', { class: 'dot', style: { background: c.user?.color || 'var(--control)' } }),
          el('b', { text: c.user?.name || 'Anggota terhapus' }),
          el('small', { class: 'muted', text: c.created_at ? new Date(c.created_at).toLocaleString('id-ID', { dateStyle: 'medium', timeStyle: 'short' }) : '' })),
        el('p', { text: c.body }),
        el('div', { class: 'row left' },
          c.user?.id === me?.id ? el('button', { class: 'btn small', type: 'button', onclick: () => composeDialog({
            title: 'Ubah komentar', action: 'Simpan', initial: c.body,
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
      }, reply, el('div', { class: 'row' },
        canResolve ? el('button', { class: 'btn', type: 'button', onclick: () => run(() => api(`/notebooks/${id}/comments/${root.id}`, { method: 'PATCH', body: { resolved: !root.resolved_at } })) },
          root.resolved_at ? 'Buka lagi' : '✓ Selesai') : null,
        el('button', { class: 'btn', type: 'button', onclick: () => dialog.close() }, 'Tutup'),
        el('button', { class: 'btn primary', type: 'submit' }, 'Kirim balasan')));
      dialog.replaceChildren(el('h3', { text: `Komentar · hal. ${pageIndex.get(root.page_id) + 1}` }),
        el('div', { class: 'thread' }, [root, ...t.replies].map(entry)), msg, form);
      if (!dialog.open) dialog.showModal();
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
      if (q.length < 2) { searchResults.replaceChildren(); return; }
      searchResults.replaceChildren(el('p', { class: 'muted hint', text: 'Mencari…' }));
      try {
        const res = await api(`/notebooks/${id}/search?q=${encodeURIComponent(q)}`);
        if (seq !== searchSeq) return;
        const hits = res.data.filter((h) => h.type !== 'page' || pageIndex.has(h.page_id));
        searchResults.replaceChildren(...(hits.length ? hits.map((h) => h.type === 'page'
          ? el('button', { class: 'item', onclick: () => showHit(h) },
              el('small', { text: `hal. ${pageIndex.get(h.page_id) + 1}` }), el('br'), h.text)
          : el('button', { class: 'item', onclick: () => playHit(h) },
              el('small', { text: `${h.title}, ${formatTime(h.start_ms)}` }), el('br'), h.text))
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
      const [l, t, r, b] = h.bounds;
      const { width, height } = node.preview;
      const box = el('div', { class: 'hit', style: { left: `${(l / width) * 100}%`, top: `${(t / height) * 100}%`, width: `${((r - l) / width) * 100}%`, height: `${((b - t) / height) * 100}%` } });
      node.box.append(box);
      setTimeout(() => box.remove(), 4000);
    }

    function playHit(h) {
      const rec = recordings.find((r) => r.id === h.recording_id);
      if (!rec) return;
      const seek = Math.max(0, h.start_ms - 500);
      if (activeRec?.id === rec.id && audio.src) { audio.currentTime = seek / 1000; audio.play().catch(() => {}); return; }
      openRecording(rec, seek).then(() => audio.play().catch(() => {}));
    }

    // ---- siapa sedang di halaman mana (client event "viewing" di channel presence, sama dengan aplikasi)
    const members = new Map(); // user id -> { name, color }
    const viewing = new Map(); // user id -> page id
    const pageButtons = new Map(); // page id -> tombol nomor halaman
    const whoBox = el('div');
    let myPage = null;

    function renderPresence() {
      const others = [...members.entries()].filter(([uid]) => uid !== me?.id);
      whoBox.replaceChildren(...(others.length ? [el('h2', { text: `Sedang membuka (${others.length})` }), ...others.map(([uid, m]) => {
        const pid = viewing.get(uid);
        const on = pid && pageIndex.has(pid);
        return el('button', { class: 'item who', disabled: !on, onclick: () => on && goTo(pid) },
          el('span', { class: 'dot', style: { background: m.color || 'var(--control)' } }), ' ', m.name,
          ' ', el('small', { text: on ? `hal. ${pageIndex.get(pid) + 1}` : 'belum membuka halaman' }));
      })] : []));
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
      const pid = visiblePage();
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
    const recSection = el('section', {},
      el('h2', { text: 'Rekaman' }), recList,
      el('label', { class: 'toggle' }, followBox, 'Saat diputar, sorot tulisan dan ikuti halamannya'),
      el('label', { class: 'toggle' }, marksBox, 'Tampilkan semua tulisan yang bisa diketuk'),
      player,
      transcriptBox);

    // Gambar kecil halaman; dimuat hanya saat terlihat di samping.
    const seenThumbs = new Set();
    async function drawThumb(pid) {
      const preview = pageNodes.get(pid)?.preview;
      if (!preview || !seenThumbs.has(pid)) return;
      try {
        const url = await assetUrl(id, preview.asset_id);
        pageButtons.get(pid).querySelector('.leaf').style.backgroundImage = `url("${url}")`;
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
      pageButtons.set(p.id, btn);
      return btn;
    }));

    const aside = el('aside', {},
      searchInput, searchResults,
      whoBox,
      el('h2', { text: `${pages.length} halaman` }), thumbs,
      outlineBox,
      recSection,
      el('div', { class: 'h2row' }, el('h2', { text: 'Komentar' }), placeBtn), placeHint,
      resolvedRow,
      commentList);
    const viewer = el('div', { class: 'viewer' }, aside,
      el('button', { class: 'veil', 'aria-label': 'Tutup daftar', onclick: () => viewer.classList.remove('open') }),
      el('div', { class: 'desk' }, pagesMain, zoomBar));
    const menuBtn = el('button', { class: 'btn small quiet menu', 'aria-label': 'Halaman, rekaman, dan komentar', onclick: () => viewer.classList.toggle('open') }, icon('menu'));

    renderRecordings();
    pagesMain.append(...pages.map(buildPage));
    readSettings();
    show(header(nb.title, { actions: [liveBadge, menuBtn] }), viewer, dialog);
    pageButtons.forEach((btn) => thumbObserver.observe(btn));
    renderComments();
    setZoom(1);

    // Perubahan dari anggota lain: langsung lewat Reverb; pengecekan berkala tetap jalan sebagai cadangan
    // (tiap 20 detik saat tidak tersambung, tiap 60 detik saat tersambung).
    async function refresh() {
      try {
        const [fresh, recs] = await Promise.all([
          api(`/notebooks/${id}/pages`).then((r) => r.data),
          api(`/notebooks/${id}/recordings`).then((r) => r.data),
        ]);
        if (fresh.map((p) => p.id).join() !== pages.map((p) => p.id).join()) { notebookView(id); return; }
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
      liveBadge.replaceChildren(el('span', { text: on ? 'Langsung' : 'Dicek tiap 20 detik' }));
      liveBadge.title = on ? 'Perubahan dari anggota lain muncul langsung.' : 'Tidak tersambung langsung; perubahan dicek tiap 20 detik.';
      if (on && !was) { refresh(); refreshSettings().catch(() => {}); } // kejar yang terlewat selama putus
    };
    setLive(false);

    let live = null;
    live = subscribeLive(`presence-notebook.${id}`, (event, data) => {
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
          if (me && d.user_id === me.id) errorView('Anda dikeluarkan dari buku ini.');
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
    if (!token || hash === '#/login') { loginView(hash === '#/login' ? '#/' : hash); return; }
    if (!me) {
      try { me = (await api('/me')).data ?? null; } catch (err) { if (err.status === 401) { loginView(hash); return; } }
    }
    const nb = hash.match(/^#\/nb\/([A-Za-z0-9]+)$/);
    if (nb) { notebookView(nb[1]); return; }
    listView();
  }

  window.addEventListener('hashchange', route);
  route();
})();
