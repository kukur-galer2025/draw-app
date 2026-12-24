// End-to-end realtime test: two "devices" talk through the real API + Reverb.
// Usage: node e2e.mjs http://127.0.0.1:8000
const API = process.argv[2] ?? 'http://127.0.0.1:8000';
const results = [];
let failed = 0;
const check = (name, ok, extra = '') => {
  results.push(`${ok ? 'PASS' : 'FAIL'}  ${name}${extra ? '  ' + extra : ''}`);
  if (!ok) failed++;
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function api(method, path, token, body, headers = {}) {
  const res = await fetch(API + path, {
    method,
    headers: {
      Accept: 'application/json',
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* not json */ }
  return { status: res.status, json, text };
}

class Device {
  constructor(name, token, cfg) {
    this.name = name;
    this.token = token;
    this.cfg = cfg;
    this.events = [];
    this.waiters = [];
  }

  connect() {
    const { host, port, scheme, key } = this.cfg.realtime;
    const url = `${scheme === 'https' ? 'wss' : 'ws'}://${host}:${port}/app/${key}?protocol=7&client=e2e&version=1.0`;
    return new Promise((resolve, reject) => {
      this.ws = new WebSocket(url);
      this.ws.onerror = (e) => reject(new Error('ws error ' + (e.message ?? '')));
      this.ws.onmessage = (m) => {
        const msg = JSON.parse(m.data);
        if (typeof msg.data === 'string') {
          try { msg.data = JSON.parse(msg.data); } catch { /* keep string */ }
        }
        msg.receivedAt = performance.now();
        if (msg.event === 'pusher:connection_established') {
          this.socketId = msg.data.socket_id;
          resolve();
        }
        if (msg.event === 'pusher:ping') this.ws.send(JSON.stringify({ event: 'pusher:pong', data: {} }));
        this.events.push(msg);
        this.waiters = this.waiters.filter((w) => {
          if (w.match(msg)) { w.resolve(msg); return false; }
          return true;
        });
      };
    });
  }

  waitFor(match, ms = 4000) {
    const found = this.events.find(match);
    if (found) return Promise.resolve(found);
    return new Promise((resolve) => {
      const w = { match, resolve };
      this.waiters.push(w);
      setTimeout(() => { this.waiters = this.waiters.filter((x) => x !== w); resolve(null); }, ms);
    });
  }

  async subscribe(channel) {
    const auth = await api('POST', '/api/broadcasting/auth', this.token, { socket_id: this.socketId, channel_name: channel });
    if (auth.status !== 200) return { status: auth.status };
    this.ws.send(JSON.stringify({ event: 'pusher:subscribe', data: { channel, auth: auth.json.auth, channel_data: auth.json.channel_data } }));
    const ok = await this.waitFor((m) => m.event === 'pusher_internal:subscription_succeeded' && m.channel === channel);
    return { status: 200, ok, auth: auth.json };
  }

  whisper(channel, event, data) {
    this.ws.send(JSON.stringify({ event: `client-${event}`, channel, data }));
  }

  clear() { this.events = []; }
  close() { this.ws?.close(); }
}

const uid = Date.now().toString(36);
const op = (page, i, points = 3) => ({
  client_op_id: `${uid}-${i}-${Math.random().toString(36).slice(2, 8)}`,
  type: 'stroke.add',
  page_id: page,
  payload: { brush: 'pen', color: '#1D1B20', size: 4.7, points: Array.from({ length: points }, (_, k) => [k, k * 2, 0.6]) },
});

async function main() {
  const cfg = (await api('GET', '/api/v1/config')).json;
  check('config publik berisi info realtime', !!cfg?.realtime?.key, `ws://${cfg.realtime.host}:${cfg.realtime.port}`);

  const reg = async (name) => (await api('POST', '/api/v1/auth/register', null, {
    name, email: `${name.toLowerCase()}-${uid}@contoh.id`, password: 'rahasia123', device_name: `${name}-e2e`,
  })).json;
  const A = await reg('Prima');
  const B = await reg('Teman');
  const C = await reg('Orang');
  check('registrasi 3 akun', !!(A?.token && B?.token && C?.token));

  const nb = (await api('POST', '/api/v1/notebooks', A.token, { title: 'Kalkulus bareng', pages: 2 })).json.data;
  const pages = (await api('GET', `/api/v1/notebooks/${nb.id}/pages`, A.token)).json.data;
  const page = pages[0].id;
  const inv = (await api('POST', `/api/v1/notebooks/${nb.id}/invites`, A.token, { role: 'editor' })).json.data;
  check('link undangan memakai domain publik', inv.url.startsWith(cfg.public_url + '/i/'), inv.url.replace(inv.token, inv.token.slice(0, 4) + '…'));
  const prev = await api('GET', `/api/v1/invites/${inv.token}`);
  check('pratinjau undangan tanpa login', prev.status === 200 && prev.json.notebook.title === 'Kalkulus bareng');
  const acc = await api('POST', `/api/v1/invites/${inv.token}/accept`, B.token);
  check('teman bergabung lewat undangan', acc.status === 201 && acc.json.role === 'editor');
  const landing = await fetch(`${API}/i/${inv.token}`);
  check('halaman web undangan bisa dibuka', landing.status === 200 && (await landing.text()).includes('intent://invite/'));

  // --- Connect both devices ---
  const devA = new Device('A', A.token, cfg);
  const devB = new Device('B', B.token, cfg);
  const devC = new Device('C', C.token, cfg);
  await Promise.all([devA.connect(), devB.connect(), devC.connect()]);
  check('3 perangkat terhubung ke Reverb', !!(devA.socketId && devB.socketId && devC.socketId));

  const chan = `presence-notebook.${nb.id}`;
  const subB = await devB.subscribe(chan);
  check('B subscribe presence channel buku', subB.status === 200 && !!subB.ok);
  const subBUser = await devB.subscribe(`private-App.Models.User.${B.user.id}`);
  check('B subscribe channel pribadinya', subBUser.status === 200 && !!subBUser.ok);
  const subCWrong = await devC.subscribe(`private-App.Models.User.${B.user.id}`);
  check('C ditolak di channel pribadi B', subCWrong.status === 403);
  const subC = await devC.subscribe(chan);
  check('orang luar ditolak di channel buku', subC.status === 403, `status ${subC.status}`);

  const subA = await devA.subscribe(chan);
  const presence = subA.ok?.data?.presence;
  check('A bergabung, daftar online berisi 2 orang', subA.status === 200 && presence?.count === 2, `count=${presence?.count}`);
  const added = await devB.waitFor((m) => m.event === 'pusher_internal:member_added' && m.channel === chan);
  check('B melihat A online (member_added) dengan nama & warna', added?.data?.user_info?.name === 'Prima' && /^#/.test(added?.data?.user_info?.color ?? ''));

  // --- Ops in realtime ---
  devA.clear(); devB.clear();
  const t0 = performance.now();
  const post = await api('POST', `/api/v1/notebooks/${nb.id}/ops`, A.token, { ops: [op(page, 1), op(page, 2)] }, { 'X-Socket-ID': devA.socketId });
  const got = await devB.waitFor((m) => m.event === 'ops.appended');
  check('goresan A tersimpan (seq 1-2)', post.status === 201 && post.json.head_seq === 2);
  check('B menerima goresan realtime, isi lengkap', got?.data?.inline === true && got.data.ops.length === 2 && got.data.ops[0].payload.brush === 'pen', got ? `${Math.round(got.receivedAt - t0)} ms dari kirim sampai diterima` : 'tidak datang');
  await sleep(300);
  check('A tidak menerima gema goresannya sendiri', !devA.events.some((m) => m.event === 'ops.appended'));

  // Latency over 30 single-stroke posts.
  const lat = [];
  for (let i = 0; i < 30; i++) {
    devB.clear();
    const s = performance.now();
    const r = await api('POST', `/api/v1/notebooks/${nb.id}/ops`, A.token, { ops: [op(page, 100 + i, 20)] }, { 'X-Socket-ID': devA.socketId });
    const m = await devB.waitFor((x) => x.event === 'ops.appended' && x.data.to_seq === r.json.head_seq);
    if (m) lat.push(m.receivedAt - s);
  }
  lat.sort((a, b) => a - b);
  const pct = (p) => Math.round(lat[Math.min(lat.length - 1, Math.floor(p * lat.length))]);
  check('30 goresan beruntun semua sampai ke B', lat.length === 30, `p50 ${pct(0.5)} ms, p95 ${pct(0.95)} ms, maks ${Math.round(lat[lat.length - 1])} ms (lokal)`);

  // Big batch: announced, fetched over HTTP.
  devB.clear();
  const big = await api('POST', `/api/v1/notebooks/${nb.id}/ops`, A.token, { ops: [op(page, 900, 3500)] }, { 'X-Socket-ID': devA.socketId });
  const ann = await devB.waitFor((m) => m.event === 'ops.appended');
  const fetched = await api('GET', `/api/v1/notebooks/${nb.id}/ops?after=${ann?.data?.from_seq - 1}`, B.token);
  check('goresan besar: B diberi tahu lalu mengambil lewat API', big.status === 201 && ann?.data?.inline === false && fetched.json.ops[0]?.payload?.points?.length === 3500);

  // Catch-up after being offline.
  const catchup = await api('GET', `/api/v1/notebooks/${nb.id}/ops?after=0&limit=1000`, B.token);
  const seqs = catchup.json.ops.map((o) => o.seq);
  check('B mengejar semua goresan setelah offline, urut tanpa celah', seqs.length === catchup.json.head_seq && seqs.every((s, i) => s === i + 1), `${seqs.length} ops`);

  // Whisper (live cursor) between members.
  devB.clear();
  devA.whisper(chan, 'cursor', { x: 120, y: 340, page });
  const cur = await devB.waitFor((m) => m.event === 'client-cursor');
  check('kursor live A terlihat di B (client event)', cur?.data?.x === 120);

  // Notebook changes.
  devB.clear();
  await api('POST', `/api/v1/notebooks/${nb.id}/pages`, A.token, {}, { 'X-Socket-ID': devA.socketId });
  const pc = await devB.waitFor((m) => m.event === 'notebook.changed' && m.data.kind === 'pages.changed');
  check('halaman baru dari A muncul di B', pc?.data?.data?.pages?.length === 3);

  // Role change -> viewer.
  devB.clear();
  await api('PATCH', `/api/v1/notebooks/${nb.id}/members/${B.user.id}`, A.token, { role: 'viewer' }, { 'X-Socket-ID': devA.socketId });
  const personal = await devB.waitFor((m) => m.event === 'user.notified' && m.data.kind === 'notebook.role');
  check('B diberi tahu perannya jadi viewer', personal?.data?.data?.role === 'viewer');
  const denied = await api('POST', `/api/v1/notebooks/${nb.id}/ops`, B.token, { ops: [op(page, 5000)] });
  check('viewer tidak bisa menulis', denied.status === 403);

  // Sync with ETag.
  const s1 = await fetch(`${API}/api/v1/notebooks/${nb.id}/sync`, { headers: { Accept: 'application/json', Authorization: `Bearer ${B.token}` } });
  const etag = s1.headers.get('etag');
  const s2 = await fetch(`${API}/api/v1/notebooks/${nb.id}/sync`, { headers: { Accept: 'application/json', Authorization: `Bearer ${B.token}`, 'If-None-Match': etag } });
  check('sync memakai ETag (304 kalau tidak berubah)', s1.status === 200 && s2.status === 304);

  // Chunked upload of a "lecture recording".
  const bytes = new Uint8Array(1_300_000).map((_, i) => (i * 31) % 251);
  const sha = Buffer.from(await crypto.subtle.digest('SHA-256', bytes)).toString('hex');
  const up = (await api('POST', `/api/v1/notebooks/${nb.id}/uploads`, A.token, { kind: 'audio', mime: 'audio/aac', size: bytes.length, sha256: sha, chunk_size: 512 * 1024 })).json;
  for (let i = up.chunk_count - 1; i >= 0; i--) {
    const part = bytes.slice(i * up.chunk_size, (i + 1) * up.chunk_size);
    await fetch(`${API}/api/v1/notebooks/${nb.id}/uploads/${up.id}/chunks/${i}`, { method: 'PUT', headers: { Accept: 'application/json', Authorization: `Bearer ${A.token}` }, body: part });
  }
  devB.clear();
  const done = await api('POST', `/api/v1/notebooks/${nb.id}/uploads/${up.id}/complete`, A.token, {}, { 'X-Socket-ID': devA.socketId });
  const assetEvt = await devB.waitFor((m) => m.event === 'notebook.changed' && m.data.kind === 'asset.added');
  const dl = await fetch(`${API}/api/v1/notebooks/${nb.id}/assets/${done.json.asset.id}/download`, { headers: { Authorization: `Bearer ${B.token}`, Range: 'bytes=1000-1999' } });
  const slice = new Uint8Array(await dl.arrayBuffer());
  check('upload rekaman 1,3 MB per potongan, checksum cocok', done.status === 201 && done.json.asset.sha256 === sha, `${up.chunk_count} potongan`);
  check('B diberi tahu ada file baru', assetEvt?.data?.data?.asset_id === done.json.asset.id);
  check('B bisa memutar dari tengah (HTTP Range 206)', dl.status === 206 && slice.length === 1000 && slice[0] === bytes[1000]);

  // Remove B entirely.
  devB.clear();
  await api('DELETE', `/api/v1/notebooks/${nb.id}/members/${B.user.id}`, A.token, null, { 'X-Socket-ID': devA.socketId });
  const removed = await devB.waitFor((m) => m.event === 'user.notified' && m.data.kind === 'notebook.removed');
  check('B diberi tahu dikeluarkan dari buku', !!removed);
  const after = await api('GET', `/api/v1/notebooks/${nb.id}`, B.token);
  check('B tidak bisa membuka buku lagi', after.status === 404);
  devB.close();
  const left = await devA.waitFor((m) => m.event === 'pusher_internal:member_removed' && m.channel === chan, 5000);
  check('A melihat B offline (member_removed)', !!left);

  const health = await api('GET', '/api/v1/health');
  check('health check: database, cache, realtime', health.status === 200 && health.json.checks.realtime === 'ok', JSON.stringify(health.json.checks));

  devA.close(); devC.close();
  console.log(results.join('\n'));
  console.log(`\n${results.length - failed}/${results.length} lolos`);
  process.exit(failed ? 1 : 0);
}

main().catch((e) => { console.error(results.join('\n')); console.error(e); process.exit(2); });
