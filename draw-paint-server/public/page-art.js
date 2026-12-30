// Isi halaman Prima-Notes di browser: membaca dan menulis berkas halaman dari aplikasi (zip berisi meta.json, layer
// piksel, goresan, dan benda), menata teks, dan menggambarnya di kanvas. Aturannya sama dengan aplikasi Android; nama
// berkas Kotlin padanannya disebut di tiap bagian. Tidak menyentuh jaringan dan antarmuka, lihat editor.js.
(() => {
  'use strict';

  const TILE = 256;
  const STRIDE = 5; // x, y, tekanan, kemiringan, waktu
  const PAPER = 'Kertas';
  const MARKER = 'Stabilo';
  const INK = 'Tinta';
  const OBJECTS = { objek: 'Objek', objek_depan: 'Objek depan' };
  const BOARD_SIDE = 3200;

  // ------------------------------------------------------------------ JSON dengan bilangan 64-bit

  // Benih goresan lebih besar daripada yang bisa disimpan angka JavaScript dengan tepat, jadi dibaca sebagai teks bertanda.
  const TOKENS = /"(?:[^"\\]|\\.)*"|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
  const parse = (text) => JSON.parse(text.replace(TOKENS, (t) => (t[0] !== '"' && /^-?\d{16,}$/.test(t) ? `"\\u0001${t}"` : t)));
  const stringify = (value) => JSON.stringify(value).replace(/"\\u0001(-?\d+)"/g, '$1');
  /** Bilangan 64-bit dari parse() sebagai teks, dan sebaliknya. */
  const longText = (v) => (typeof v === 'string' ? v.replace('\u0001', '') : String(v ?? 0));
  const longJson = (text) => (text.length >= 16 ? `\u0001${text}` : Number(text));

  // ------------------------------------------------------------------ zip

  const through = async (bytes, stream) => new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(stream)).arrayBuffer());
  const inflate = (bytes) => through(bytes, new DecompressionStream('deflate'));
  const deflate = (bytes) => through(bytes, new CompressionStream('deflate'));

  const CRC = Uint32Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  function crc32(bytes) {
    let c = 0xFFFFFFFF;
    for (let i = 0; i < bytes.length; i++) c = CRC[(c ^ bytes[i]) & 255] ^ (c >>> 8);
    return (c ^ 0xFFFFFFFF) >>> 0;
  }

  /** Isi zip: nama -> { method, crc, size, raw }. Isinya baru dibuka saat dibaca lewat unpack(). */
  function readZip(bytes) {
    const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let end = bytes.length - 22;
    while (end >= 0 && v.getUint32(end, true) !== 0x06054b50) end--;
    if (end < 0) throw new Error('Berkas halaman rusak');
    const files = new Map();
    let at = v.getUint32(end + 16, true);
    for (let n = v.getUint16(end + 10, true); n > 0; n--) {
      if (v.getUint32(at, true) !== 0x02014b50) throw new Error('Berkas halaman rusak');
      const [method, crc, packed, size] = [v.getUint16(at + 10, true), v.getUint32(at + 16, true), v.getUint32(at + 20, true), v.getUint32(at + 24, true)];
      const [nameLen, extra, note, local] = [v.getUint16(at + 28, true), v.getUint16(at + 30, true), v.getUint16(at + 32, true), v.getUint32(at + 42, true)];
      const name = new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + nameLen));
      const start = local + 30 + v.getUint16(local + 26, true) + v.getUint16(local + 28, true);
      if (!name.endsWith('/')) files.set(name, { method, crc, size, raw: bytes.subarray(start, start + packed) });
      at += 46 + nameLen + extra + note;
    }
    return files;
  }

  const unpack = async (file) => (file.method === 0 ? file.raw : through(file.raw, new DecompressionStream('deflate-raw')));
  const stored = (bytes) => ({ method: 0, crc: crc32(bytes), size: bytes.length, raw: bytes });

  function writeZip(files) {
    const parts = [];
    const index = [];
    let at = 0;
    const push = (b) => { parts.push(b); at += b.length; };
    const head = (size, fields) => { const b = new Uint8Array(size); const v = new DataView(b.buffer); fields.forEach(([o, n, wide]) => (wide ? v.setUint32(o, n, true) : v.setUint16(o, n, true))); return b; };
    for (const [name, f] of files) {
      const label = new TextEncoder().encode(name);
      const common = (o) => [[o, 20], [o + 2, 0x800], [o + 4, f.method], [o + 6, 0], [o + 8, 0x21], [o + 10, f.crc, 1], [o + 14, f.raw.length, 1], [o + 18, f.size, 1], [o + 22, label.length]];
      index.push(head(46, [[0, 0x02014b50, 1], [4, 20], ...common(6), [42, at, 1]]), label);
      push(head(30, [[0, 0x04034b50, 1], ...common(4)]));
      push(label);
      push(f.raw);
    }
    const start = at;
    index.forEach(push);
    push(head(22, [[0, 0x06054b50, 1], [8, files.size], [10, files.size], [12, at - start, 1], [16, start, 1]]));
    return new Blob(parts, { type: 'application/zip' });
  }

  // ------------------------------------------------------------------ vector.bin (data/VectorFile.kt)

  const MAGIC = 0x44505643;

  /** Teks dari DataOutput.writeUTF: tiap satuan UTF-16 ditulis sendiri-sendiri, jadi emoji bukan UTF-8 biasa. */
  function readUtf(b) {
    let plain = true;
    for (let i = 0; i < b.length; i++) if (b[i] === 0xED || b[i] === 0xC0) { plain = false; break; }
    if (plain) return new TextDecoder().decode(b);
    const out = [];
    for (let i = 0; i < b.length;) {
      const c = b[i];
      if (c < 0x80) { out.push(c); i += 1; } else if (c < 0xE0) { out.push(((c & 31) << 6) | (b[i + 1] & 63)); i += 2; } else { out.push(((c & 15) << 12) | ((b[i + 1] & 63) << 6) | (b[i + 2] & 63)); i += 3; }
    }
    let s = '';
    for (let i = 0; i < out.length; i += 4096) s += String.fromCharCode(...out.slice(i, i + 4096));
    return s;
  }

  function writeUtf(s) {
    const out = [];
    for (let i = 0; i < s.length; i++) {
      const c = s.charCodeAt(i);
      if (c && c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xC0 | (c >> 6), 0x80 | (c & 63));
      else out.push(0xE0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
    }
    return Uint8Array.from(out);
  }

  /** Isi vector.bin apa adanya: [{ head, seed, erase, points, bytes }]. Yang tidak diubah ditulis kembali dari bytes-nya. */
  async function readVectors(file) {
    const raw = await inflate(file);
    const v = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
    if (v.getInt32(0) !== MAGIC) throw new Error('Berkas goresan rusak');
    const out = [];
    let at = 8;
    for (let n = v.getInt32(4); n > 0; n--) {
      const start = at;
      const len = v.getUint16(at);
      const head = readUtf(raw.subarray(at + 2, at + 2 + len));
      at += 2 + len;
      const seed = v.getBigInt64(at).toString();
      const erase = raw[at + 8] !== 0;
      const count = v.getInt32(at + 9);
      at += 13;
      const points = new Float32Array(count);
      for (let i = 0; i < count; i++) points[i] = v.getFloat32(at + i * 4);
      at += count * 4;
      out.push({ head, seed, erase, points, bytes: raw.subarray(start, at) });
    }
    return out;
  }

  function vectorEntry({ head, seed, erase = false, points }) {
    const text = writeUtf(head);
    if (text.length > 65535) throw new Error('Teksnya terlalu panjang');
    const out = new Uint8Array(2 + text.length + 13 + points.length * 4);
    const v = new DataView(out.buffer);
    v.setUint16(0, text.length);
    out.set(text, 2);
    const at = 2 + text.length;
    v.setBigInt64(at, BigInt(seed));
    out[at + 8] = erase ? 1 : 0;
    v.setInt32(at + 9, points.length);
    points.forEach((p, i) => v.setFloat32(at + 13 + i * 4, p));
    return out;
  }

  function writeVectors(entries) {
    const all = entries.map((e) => e.bytes || vectorEntry(e));
    const out = new Uint8Array(all.reduce((n, b) => n + b.length, 8));
    const v = new DataView(out.buffer);
    v.setInt32(0, MAGIC);
    v.setInt32(4, all.length);
    let at = 8;
    for (const b of all) { out.set(b, at); at += b.length; }
    return deflate(out);
  }

  // ------------------------------------------------------------------ warna

  const argb = (n) => { const u = n >>> 0; return [u >>> 24, (u >> 16) & 255, (u >> 8) & 255, u & 255]; };
  const css = (n, fade = 1) => { const [a, r, g, b] = argb(n); return `rgba(${r},${g},${b},${(a / 255) * fade})`; };
  /** "#rrggbb" menjadi angka ARGB bertanda seperti di aplikasi. */
  const colorInt = (hex) => (0xFF000000 | parseInt(hex.slice(1), 16)) | 0;
  const hexOf = (n) => `#${(n & 0xFFFFFF).toString(16).padStart(6, '0')}`;
  const isDark = (n) => { const [, r, g, b] = argb(n); return 0.299 * r + 0.587 * g + 0.114 * b < 110; };

  // ------------------------------------------------------------------ goresan (engine/Brush.kt, InkFilter.kt, InkOutline.kt)

  const num = (v, d) => (typeof v === 'number' && Number.isFinite(v) ? v : d);

  /** Kuas siap pakai dari JSON-nya; json aslinya disimpan supaya bisa dikirim lagi tanpa ada yang hilang. */
  function brushOf(json) {
    const b = {
      json, id: json.id, size: num(json.size, 10), color: num(json.color, -14935009), hardness: num(json.hardness, 0.85), least: num(json.minSizeRatio, 0.08),
      byPressure: json.sizePressure !== false, aspect: Math.min(1, Math.max(0.05, num(json.aspect, 1))), angle: num(json.angle, 0), curve: json.curve === true,
      opacity: num(json.opacity, 1), px: json.px > 0 && json.px <= 1 ? json.px : 1, tilt: num(json.tilt, 0),
    };
    b.edge = (1 + Math.min(1, Math.max(0, b.hardness))) / 2;
    b.solid = num(json.flow, 1) >= 0.99 && b.hardness >= 0.88 && !json.pressureOpacity && !b.tilt && !json.tipId
      && ['grain', 'grainPressure', 'dual', 'wet', 'scatter', 'sizeJitter', 'opacityJitter', 'angleJitter'].every((k) => !json[k]);
    return b;
  }

  const radiusAt = (b, p) => Math.max(0.5 * b.px, (b.size / 2) * (b.byPressure ? b.least + (1 - b.least) * p : 1)) * b.edge;

  function segmentDistance(px, py, ax, ay, bx, by) {
    const [dx, dy] = [bx - ax, by - ay];
    const len = dx * dx + dy * dy;
    const t = len < 1e-9 ? 0 : Math.min(1, Math.max(0, ((px - ax) * dx + (py - ay) * dy) / len));
    return Math.hypot(px - ax - dx * t, py - ay - dy * t);
  }

  class InkStroke {
    /** pts = x, y, tekanan per titik; tilt = kemiringan per titik atau null. */
    constructor(seed, brush, pts, tilt = null, erase = false) {
      Object.assign(this, { seed, brush, pts, tilt, erase, n: pts.length / 3 });
      let [l, t, r, b] = [Infinity, Infinity, -Infinity, -Infinity];
      for (let i = 0; i < pts.length; i += 3) { l = Math.min(l, pts[i]); r = Math.max(r, pts[i]); t = Math.min(t, pts[i + 1]); b = Math.max(b, pts[i + 1]); }
      const m = radiusAt(brush, 1) + brush.px;
      this.box = [l - m, t - m, r + m, b + m];
    }

    static fromVector(e, brush) {
      const n = Math.floor(e.points.length / STRIDE);
      const pts = new Float32Array(n * 3);
      const tilt = brush.tilt > 0 ? new Float32Array(n) : null;
      for (let i = 0; i < n; i++) { pts.set(e.points.subarray(i * STRIDE, i * STRIDE + 3), i * 3); if (tilt) tilt[i] = e.points[i * STRIDE + 3]; }
      return new InkStroke(e.seed, brush, pts, tilt, e.erase);
    }

    /** Goresan yang sama walau titiknya sudah dibulatkan saat dikirim. */
    matches(seed, x, y, n) { return this.seed === seed && this.n === n && Math.abs(this.pts[0] - x) <= 0.6 && Math.abs(this.pts[1] - y) <= 0.6; }
    is(other) { return this.matches(other.seed, other.pts[0], other.pts[1], other.n); }

    touches(ax, ay, bx, by, reach) {
      const m = reach;
      if (Math.max(ax, bx) + m < this.box[0] || Math.min(ax, bx) - m > this.box[2] || Math.max(ay, by) + m < this.box[1] || Math.min(ay, by) - m > this.box[3]) return false;
      const p = this.pts;
      const cross = (ux, uy, vx, vy, wx, wy) => (vx - ux) * (wy - uy) - (vy - uy) * (wx - ux);
      for (let i = 0; i < Math.max(1, this.n - 1); i++) {
        const a = i * 3;
        const b = Math.min(this.n - 1, i + 1) * 3;
        const far = reach + radiusAt(this.brush, p[a + 2]);
        if (segmentDistance(p[a], p[a + 1], ax, ay, bx, by) <= far || segmentDistance(p[b], p[b + 1], ax, ay, bx, by) <= far
          || segmentDistance(ax, ay, p[a], p[a + 1], p[b], p[b + 1]) <= far || segmentDistance(bx, by, p[a], p[a + 1], p[b], p[b + 1]) <= far) return true;
        if (cross(ax, ay, bx, by, p[a], p[a + 1]) * cross(ax, ay, bx, by, p[b], p[b + 1]) < 0 && cross(p[a], p[a + 1], p[b], p[b + 1], ax, ay) * cross(p[a], p[a + 1], p[b], p[b + 1], bx, by) < 0) return true;
      }
      return false;
    }

    /** Bentuknya sekali hitung: garis tengah bertebal tetap, atau bidang bertepi. Ujung pipih dihitung di ruang yang dimiringkan. */
    get shape() { return (this.cached ??= shapeOf(this.brush, this.pts, this.n)); }

    draw(c, fade = 1) {
      const { path, width, skew } = this.shape;
      const b = this.brush;
      c.save();
      c.globalAlpha *= b.opacity * (b.solid ? 1 : 0.8) * fade;
      if (skew) c.transform(...skew);
      const color = css(b.color);
      if (width) { c.strokeStyle = color; c.lineWidth = width; c.lineCap = c.lineJoin = 'round'; c.stroke(path); } else { c.fillStyle = color; c.fill(path); }
      c.restore();
    }
  }

  /** Titik kendali Bezier ruas 1 -> 2 (kurva Catmull-Rom sentripetal, sama dengan InkCurve). */
  function controls(p0, p1, p2, p3) {
    const d2 = Math.hypot(p2[0] - p1[0], p2[1] - p1[1]);
    const handle = (p, q, to) => {
      const b = Math.hypot(q[0] - p[0], q[1] - p[1]);
      const sharp = b < 1e-3 || d2 < 1e-3 || ((q[0] - p[0]) * (to[0] - q[0]) + (q[1] - p[1]) * (to[1] - q[1])) / (b * d2) < -0.17;
      if (sharp) return [q[0] + (to[0] - q[0]) / 3, q[1] + (to[1] - q[1]) / 3, false];
      const [sb, sd] = [Math.sqrt(b), Math.sqrt(d2)];
      const w = 3 * sb * (sb + sd);
      const k = 2 * b + 3 * sb * sd + d2;
      return [(b * to[0] - d2 * p[0] + k * q[0]) / w, (b * to[1] - d2 * p[1] + k * q[1]) / w, true];
    };
    // Ujung goresan dan sudut tajam mengikuti pegangan di seberangnya.
    const follow = (q, to, h) => { const x = to[0] + 1.5 * (h[0] - to[0]); const y = to[1] + 1.5 * (h[1] - to[1]); return [q[0] + ((x - q[0]) * 2) / 3, q[1] + ((y - q[1]) * 2) / 3]; };
    let a = handle(p0, p1, p2);
    let b = handle(p3, p2, p1);
    if (!a[2] && b[2]) a = follow(p1, p2, b);
    else if (!b[2] && a[2]) b = follow(p2, p1, a);
    return [a, b];
  }

  function shapeOf(brush, pts, count) {
    const path = new Path2D();
    const flat = brush.aspect < 0.999;
    const rad = (brush.angle * Math.PI) / 180;
    const [cos, sin] = [Math.cos(rad), Math.sin(rad)];
    const skew = flat ? [cos, sin, -brush.aspect * sin, brush.aspect * cos, 0, 0] : null;
    const at = (x, y) => (flat ? [x * cos + y * sin, (-x * sin + y * cos) / brush.aspect] : [x, y]);

    // Titik yang hampir bertumpuk adalah pen yang diam; tekanannya yang terbesar yang dipakai.
    const knots = [];
    for (let i = 0; i < count; i++) {
      const [x, y, p] = [pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2]];
      const last = knots[knots.length - 1];
      if (last && Math.hypot(x - last.x, y - last.y) < 0.3 * brush.px) last.p = Math.max(last.p, p);
      else knots.push({ x, y, p });
    }
    if (!knots.length) return { path, width: 0, skew };
    if (knots.length === 1) {
      const [x, y] = at(knots[0].x, knots[0].y);
      path.arc(x, y, radiusAt(brush, Math.max(knots[0].p, 0.5)), 0, Math.PI * 2);
      return { path, width: 0, skew };
    }
    const xy = knots.map((k) => [k.x, k.y]);
    const bends = brush.curve ? knots.slice(1).map((_, i) => controls(xy[Math.max(0, i - 1)], xy[i], xy[i + 1], xy[Math.min(xy.length - 1, i + 2)])) : null;
    const radii = knots.map((k) => radiusAt(brush, k.p));
    const [thin, thick] = [Math.min(...radii), Math.max(...radii)];
    if (thick - thin < Math.max(0.06 * brush.px, thick * 0.03)) {
      path.moveTo(...at(...xy[0]));
      xy.slice(1).forEach((q, i) => (bends ? path.bezierCurveTo(...at(...bends[i][0]), ...at(...bends[i][1]), ...at(...q)) : path.lineTo(...at(...q))));
      return { path, width: thick + thin, skew };
    }

    const samples = [[...at(...xy[0]), radii[0]]];
    for (let i = 1; i < knots.length; i++) {
      const [a, b] = [xy[i - 1], xy[i]];
      let pieces = 1;
      if (bends) {
        const d = Math.max(1e-6, Math.hypot(b[0] - a[0], b[1] - a[1]));
        const off = (h) => Math.abs((h[0] - a[0]) * (b[1] - a[1]) - (h[1] - a[1]) * (b[0] - a[0])) / d;
        const bend = Math.max(off(bends[i - 1][0]), off(bends[i - 1][1]));
        if (bend >= 0.05 * brush.px) pieces = Math.min(24, Math.max(2, Math.floor(2 + Math.sqrt(bend / brush.px) * 3 + d / brush.px / 24)));
      }
      for (let k = 1; k <= pieces; k++) {
        const t = k / pieces;
        const u = 1 - t;
        const mix = (j) => (pieces === 1 ? b[j] : u * u * u * a[j] + 3 * u * u * t * bends[i - 1][0][j] + 3 * u * t * t * bends[i - 1][1][j] + t * t * t * b[j]);
        samples.push([...at(mix(0), mix(1)), radiusAt(brush, knots[i - 1].p + (knots[i].p - knots[i - 1].p) * t)]);
      }
    }
    outline(path, thinned(samples, 0.1 * brush.px), brush.px);
    return { path, width: 0, skew };
  }

  /** Buang titik yang bisa ditebak dari tetangganya (Douglas-Peucker di x, y, dan jari-jari). */
  function thinned(p, tolerance) {
    const keep = new Uint8Array(p.length);
    keep[0] = keep[p.length - 1] = 1;
    const stack = [[0, p.length - 1]];
    while (stack.length) {
      const [a, b] = stack.pop();
      const [dx, dy, dr] = [p[b][0] - p[a][0], p[b][1] - p[a][1], p[b][2] - p[a][2]];
      const len = dx * dx + dy * dy;
      let worst = tolerance;
      let at = -1;
      for (let i = a + 1; i < b; i++) {
        const [ex, ey] = [p[i][0] - p[a][0], p[i][1] - p[a][1]];
        const t = len > 0 ? Math.min(1, Math.max(0, (ex * dx + ey * dy) / len)) : 0;
        const d = Math.hypot(ex - dx * t, ey - dy * t) + Math.abs(p[i][2] - p[a][2] - dr * t);
        if (d > worst) { worst = d; at = i; }
      }
      if (at >= 0) { keep[at] = 1; stack.push([a, at], [at, b]); }
    }
    return p.filter((_, i) => keep[i]);
  }

  /** Lingkaran-lingkaran di p yang dihubungkan garis singgungnya. Semua potongan searah jarum jam, jadi gabungannya tidak berlubang. */
  function outline(path, p, px) {
    for (let i = 0; i < p.length; i++) {
      const [x, y, r] = p[i];
      let joint = i === 0 || i === p.length - 1;
      if (!joint) {
        const [ax, ay, bx, by] = [x - p[i - 1][0], y - p[i - 1][1], p[i + 1][0] - x, p[i + 1][1] - y];
        const [la, lb] = [Math.hypot(ax, ay), Math.hypot(bx, by)];
        if (la <= Math.abs(r - p[i - 1][2]) + 1e-4 || lb <= Math.abs(p[i + 1][2] - r) + 1e-4) joint = true;
        else joint = r * (1 - Math.cos(Math.acos(Math.min(1, Math.max(-1, (ax * bx + ay * by) / (la * lb)))) / 2)) > 0.04 * px;
      }
      if (joint) { path.moveTo(x + r, y); path.arc(x, y, r, 0, Math.PI * 2); }
      if (i === 0) continue;
      const [x0, y0, r0] = p[i - 1];
      const d = Math.hypot(x - x0, y - y0);
      if (d <= Math.abs(r - r0) + 1e-4) continue;
      const [ux, uy] = [(x - x0) / d, (y - y0) / d];
      const c = (r0 - r) / d;
      const s = Math.sqrt(Math.max(0, 1 - c * c));
      const [lx, ly, rx, ry] = [ux * c + uy * s, uy * c - ux * s, ux * c - uy * s, uy * c + ux * s];
      path.moveTo(x0 + lx * r0, y0 + ly * r0);
      path.lineTo(x + lx * r, y + ly * r);
      path.lineTo(x + rx * r, y + ry * r);
      path.lineTo(x0 + rx * r0, y0 + ry * r0);
      path.closePath();
    }
  }

  // ------------------------------------------------------------------ teks ketikan (engine/TextArt.kt)

  const FALLBACK = 'Roboto, "Helvetica Neue", Arial, sans-serif';
  const SYSTEM = { serif: 'Georgia, "Times New Roman", serif', monospace: '"Roboto Mono", Consolas, monospace', cursive: '"Dancing Script", cursive', casual: '"Coming Soon", cursive' };
  function family(id = '') {
    const [kind, name = ''] = id.split(/:(.*)/s);
    if (kind === 'google') return `"${name.replace(/["\\]/g, '')}", ${FALLBACK}`;
    if (kind === 'system') return SYSTEM[name] || (name.startsWith('sans') ? FALLBACK : `${FALLBACK}`);
    return FALLBACK;
  }
  const BASE = 100; // huruf diukur dan digambar pada ukuran ini lalu diskalakan, supaya huruf sekecil apa pun tetap teliti
  const ruler = document.createElement('canvas').getContext('2d');
  const widths = new Map();
  const fontOf = (s) => `${s.i ? 'italic ' : ''}${s.b ? '700 ' : '400 '}${BASE}px ${family(s.f)}`;
  function measure(text, s) {
    const font = fontOf(s);
    const key = `${font}|${text}`;
    let w = widths.get(key);
    if (w === undefined) {
      if (widths.size > 20000) widths.clear();
      ruler.font = font;
      w = ruler.measureText(text).width / BASE;
      widths.set(key, w);
    }
    return w * s.z;
  }
  document.fonts?.addEventListener?.('loadingdone', () => widths.clear());

  const SIDES = ['left', 'center', 'right'];
  const [BULLET, NUMBER, CHECK, DONE] = [1, 2, 3, 4];
  const LINKS = /\b(?:https?:\/\/|www\.)[^\s<>"']+[^\s<>"'.,;:!?)\]]/gi;

  /** Gaya tiap potongan dan tiap paragraf; yang tidak cocok dengan tulisannya dianggap tidak ada. */
  function runsOf(t) {
    const text = t.s || '';
    const runs = (t.r || []).filter(Array.isArray).map(([n, s]) => [n, s && !Array.isArray(s) ? s : {}]);
    return runs.length && runs.every(([n]) => n > 0) && runs.reduce((n, r) => n + r[0], 0) === text.length ? runs : text ? [[text.length, {}]] : [];
  }
  function parasOf(t) {
    const count = (t.s || '').split('\n').length;
    return Array.isArray(t.p) && t.p.length === count ? t.p : Array.from({ length: count }, () => [0, 0, 0]);
  }

  function roman(n) {
    const signs = [[1000, 'm'], [900, 'cm'], [500, 'd'], [400, 'cd'], [100, 'c'], [90, 'xc'], [50, 'l'], [40, 'xl'], [10, 'x'], [9, 'ix'], [5, 'v'], [4, 'iv'], [1, 'i']];
    let out = '';
    for (const [v, s] of signs) while (n >= v) { out += s; n -= v; }
    return out;
  }
  function numeral(n, level) {
    if (level % 3 === 1) { let out = ''; for (let k = n; k > 0; k = Math.floor((k - 1) / 26)) out = String.fromCharCode(97 + ((k - 1) % 26)) + out; return `${out}.`; }
    return `${level % 3 === 2 ? roman(n) : n}.`;
  }

  /** Susunan baris teks t selebar width: { lines, width, height }. */
  function layText(t, width) {
    const text = t.s || '';
    const base = { z: t.z || 33, c: t.c ?? -15066594, f: t.f || '' };
    const spacing = Math.min(4, Math.max(0.5, t.l || 1));
    const styles = [];
    runsOf(t).forEach(([n, s]) => { const full = { ...base, ...s }; for (let i = 0; i < n; i++) styles.push(full); });
    for (const m of text.matchAll(LINKS)) for (let i = m.index; i < m.index + m[0].length; i++) styles[i] = { ...styles[i], u: 1, c: isDark(styles[i].c) || (styles[i].c & 0xFFFFFF) === 0 ? 0xFF1A5FD0 | 0 : 0xFF8AB8FF | 0 };
    const paras = parasOf(t);
    const counts = [];
    const numbers = paras.map(([, list, level = 0]) => { counts.length = level + 1; if (list !== NUMBER) { counts[level] = 0; return 0; } counts[level] = (counts[level] || 0) + 1; return counts[level]; });
    const column = Math.max(0, ...numbers.map((n, i) => (n ? measure(numeral(n, paras[i][2] || 0), base) : 0)));

    const lines = [];
    let at = 0;
    let y = 0;
    text.split('\n').forEach((para, index) => {
      const [side = 0, list = 0, level = 0] = paras[index];
      const sign = list ? Math.max(1.55 * base.z, column + 0.55 * base.z) : 0;
      const margin = Math.round(1.55 * base.z * level + sign);
      const room = Math.max(base.z * 0.5, width - margin);
      const edge = styles[Math.min(at, styles.length - 1)] || base;
      let row = { from: at, to: at, w: 0 };
      const rows = [row];
      const span = (a, b) => { let w = 0; for (let i = a; i < b;) { let j = i + 1; while (j < b && styles[j] === styles[i]) j++; w += measure(text.slice(i, j), styles[i]); i = j; } return w; };
      const next = (a) => { row = { from: a, to: a, w: 0 }; rows.push(row); };
      for (const m of para.matchAll(/\S+\s*|\s+/g)) {
        const a = at + m.index;
        const end = a + m[0].length;
        const solid = a + m[0].trimEnd().length;
        if (row.to > row.from && row.w + span(a, solid) > room + 0.01) next(a);
        if (span(a, solid) > room + 0.01) { // satu kata lebih lebar daripada barisnya
          for (let i = a; i < solid; i++) { const w = span(i, i + 1); if (row.to > row.from && row.w + w > room) next(i); row.to = i + 1; row.w += w; }
        }
        row.w += span(Math.max(a, row.to), end);
        row.to = end;
      }
      rows.forEach((r, k) => {
        const mine = r.to > r.from ? styles.slice(r.from, r.to) : [edge];
        const up = Math.max(...mine.map((s) => Math.round(s.z * 0.9277)));
        const down = Math.max(...mine.map((s) => Math.round(s.z * 0.2441)));
        const seen = r.from + text.slice(r.from, r.to).trimEnd().length;
        const w = span(r.from, seen);
        const x = margin + (side === 1 ? (room - w) / 2 : side === 2 ? room - w : 0);
        const pieces = [];
        for (let i = r.from, px = x; i < r.to;) { let j = i + 1; while (j < r.to && styles[j] === styles[i]) j++; const s = text.slice(i, j); pieces.push({ text: s, style: styles[i], x: px }); px += measure(s, styles[i]); i = j; }
        lines.push({ y, base: y + up, up, down, x, w, side, pieces, sign: k === 0 && list ? { list, level, number: numbers[index], style: { ...base, c: edge.c, b: edge.b } } : null, faded: list === DONE });
        y += (up + down) * spacing;
      });
      at += para.length + 1;
    });
    const last = lines[lines.length - 1];
    return { lines, height: Math.ceil(last.y + last.up + last.down), widest: Math.max(...lines.map((l) => l.x + l.w)) };
  }

  /** Kotak yang pas untuk teks t: { w, h, t }. Lebarnya mengikuti isi bila t.m (lebar terbesarnya) diisi. */
  function fitText(t) {
    const pad = t.d || 0;
    if (!(t.m > 0)) { const l = layText(t, t.w); return { w: Math.ceil(t.w) + pad * 2, h: l.height + pad * 2, t }; }
    const l = layText({ ...t, p: parasOf(t).map(([, list = 0, level = 0]) => [0, list, level]) }, t.m);
    // Huruf di aplikasi bisa sedikit lebih lebar daripada di sini; tanpa kelonggaran, kata terakhirnya turun ke baris baru.
    const w = Math.min(Math.max(Math.ceil(l.widest * 1.05 + t.z * 0.3), Math.ceil(t.z * 0.5)), Math.max(t.m, Math.ceil(t.z * 0.5)));
    return { w: Math.ceil(w) + pad * 2, h: l.height + pad * 2, t: { ...t, w } };
  }

  function drawText(c, t, w, h) {
    const pad = t.d || 0;
    if ((t.g || 0) >>> 24) { const r = Math.min(Math.min(w, h) / 2, pad * 0.6); c.fillStyle = css(t.g); c.beginPath(); c.roundRect(0, 0, w, h, r); c.fill(); }
    if (!t.s) return;
    const auto = t.m > 0;
    const l = layText(t, auto ? Math.max(t.m, t.w) : t.w);
    c.save();
    c.translate(pad, pad);
    if (auto) {
      // Barisnya disusun menurut lebar terbesarnya, lalu rata tengah dan kanannya dihitung di kotak yang sebenarnya.
      const squeeze = l.widest > t.w && l.lines.every((x) => x.side === 0) ? t.w / l.widest : 1;
      c.scale(squeeze, 1);
      const shift = Math.max(t.m, t.w) - t.w;
      l.lines.forEach((x) => { const dx = x.side === 1 ? shift / 2 : x.side === 2 ? shift : 0; x.pieces.forEach((p) => { p.x -= dx; }); x.x -= dx; });
    }
    const space = h - pad * 2;
    if (l.height > space * 1.02 && space > 0) c.scale(space / l.height, space / l.height);
    for (const line of l.lines) drawLine(c, line);
    c.restore();
  }

  function drawLine(c, line) {
    c.save();
    c.textBaseline = 'alphabetic';
    c.textAlign = 'left';
    if (line.sign) drawSign(c, line);
    if (line.faded) c.globalAlpha *= 0.5;
    for (const { text, style: s, x } of line.pieces) {
      const w = measure(text.trimEnd() || text, s);
      if (s.m) { c.fillStyle = css(s.m); c.fillRect(x, line.y, measure(text, s), line.up + line.down); }
      c.fillStyle = css(s.c);
      c.save();
      c.translate(x, line.base);
      c.scale(s.z / BASE, s.z / BASE);
      c.font = fontOf(s);
      c.fillText(text, 0, 0);
      c.restore();
      if (s.u) c.fillRect(x, line.base + s.z * 0.09, w, s.z * 0.055);
      if (s.s || line.faded) c.fillRect(x, line.base - s.z * 0.3, w, s.z * 0.055);
    }
    c.restore();
  }

  function drawSign(c, line) {
    const { list, level, number, style: s } = line.sign;
    const right = line.x - 0.45 * s.z;
    const mid = line.base - s.z * 0.35;
    c.save();
    c.fillStyle = c.strokeStyle = css(s.c);
    if (list === BULLET) {
      const r = s.z * 0.13;
      const x = right - s.z * 0.12 - r;
      c.beginPath();
      if (level % 3 === 2) c.rect(x - r * 0.85, mid - r * 0.85, r * 1.7, r * 1.7); else c.arc(x, mid, r, 0, Math.PI * 2);
      if (level % 3 === 1) { c.lineWidth = s.z * 0.06; c.stroke(); } else c.fill();
    } else if (list === NUMBER) {
      c.translate(right, line.base);
      c.scale(s.z / BASE, s.z / BASE);
      c.textAlign = 'right';
      c.font = fontOf(s);
      c.fillText(numeral(number, level), 0, 0);
    } else {
      const side = s.z * 0.92;
      const [l, t] = [right - side, mid - side / 2];
      c.beginPath();
      if (list === CHECK) { const m = s.z * 0.045; c.globalAlpha *= 0.7; c.lineWidth = s.z * 0.09; c.roundRect(l + m, t + m, side - m * 2, side - m * 2, s.z * 0.2); c.stroke(); } else {
        c.roundRect(l, t, side, side, s.z * 0.2);
        c.fill();
        c.strokeStyle = isDark(s.c) ? '#fff' : '#000';
        c.lineWidth = s.z * 0.12;
        c.lineCap = c.lineJoin = 'round';
        c.beginPath();
        c.moveTo(l + side * 0.26, t + side * 0.53);
        c.lineTo(l + side * 0.43, t + side * 0.7);
        c.lineTo(l + side * 0.75, t + side * 0.32);
        c.stroke();
      }
    }
    c.restore();
  }

  /** Teks t setelah tulisannya diganti; gaya huruf dan paragraf yang tidak tersentuh tetap. */
  function retext(t, next) {
    const old = t.s || '';
    let head = 0;
    while (head < old.length && head < next.length && old[head] === next[head]) head++;
    let tail = 0;
    while (tail < old.length - head && tail < next.length - head && old[old.length - 1 - tail] === next[next.length - 1 - tail]) tail++;
    const out = { ...t, s: next };
    delete out.r;
    delete out.p;
    const styles = runsOf(t).flatMap(([n, s]) => Array(n).fill(s));
    if (styles.some((s) => Object.keys(s).length)) {
      const like = (head > 0 && old[head - 1] !== '\n' ? styles[head - 1] : styles[head]) || styles[Math.max(0, head - 1)] || {};
      const all = [...styles.slice(0, head), ...Array(next.length - head - tail).fill(like), ...styles.slice(old.length - tail)];
      const runs = [];
      all.forEach((s) => { const last = runs[runs.length - 1]; if (last && last[1] === s) last[0]++; else runs.push([1, s]); });
      if (runs.length) out.r = runs;
    }
    const paras = parasOf(t);
    if (paras.some((p) => p.some(Boolean))) {
      const breaks = (s) => s.split('\n').length - 1;
      const first = breaks(old.slice(0, head));
      const gone = breaks(old.slice(head, old.length - tail));
      const like = paras[first];
      const fresh = like[1] === DONE ? [like[0], CHECK, like[2]] : like;
      out.p = [...paras.slice(0, first + 1), ...Array(breaks(next.slice(head, next.length - tail))).fill(fresh), ...paras.slice(first + 1 + gone)];
    }
    return out;
  }

  // ------------------------------------------------------------------ bentuk dan tabel (engine/ShapeSpec.kt, ShapeArt.kt, Elbow.kt, Tables.kt)

  const ROUND = 240;
  const shut = (p) => [...p, p[0]];
  const pairs = (...n) => Array.from({ length: n.length / 2 }, (_, i) => [n[i * 2], n[i * 2 + 1]]);
  const arc = (cx, cy, rx, ry, from, to) => { const n = Math.max(8, Math.floor((ROUND * Math.abs(to - from)) / (2 * Math.PI))); return Array.from({ length: n + 1 }, (_, i) => { const t = from + ((to - from) * i) / n; return [cx + Math.cos(t) * rx, cy + Math.sin(t) * ry]; }); };
  function fitted(p, w, h) {
    const [xs, ys] = [p.map((q) => q[0]), p.map((q) => q[1])];
    const [l, t] = [Math.min(...xs), Math.min(...ys)];
    const [sx, sy] = [w / Math.max(1e-6, Math.max(...xs) - l), h / Math.max(1e-6, Math.max(...ys) - t)];
    return p.map(([x, y]) => [(x - l) * sx, (y - t) * sy]);
  }
  const regular = (n, inner, w, h) => { const m = inner < 1 ? n * 2 : n; return fitted(Array.from({ length: m }, (_, i) => { const t = -Math.PI / 2 + (2 * Math.PI * i) / m; const r = inner < 1 && i % 2 ? inner : 1; return [Math.cos(t) * r, Math.sin(t) * r]; }), w, h); };

  function rounded(p, radius, sharp = []) {
    if (radius < 0.5) return shut(p);
    const n = p.length;
    const out = [];
    p.forEach(([x, y], i) => {
      if (sharp.includes(i)) { out.push([x, y]); return; }
      const [ax, ay] = [p[(i + n - 1) % n][0] - x, p[(i + n - 1) % n][1] - y];
      const [bx, by] = [p[(i + 1) % n][0] - x, p[(i + 1) % n][1] - y];
      const [la, lb] = [Math.hypot(ax, ay), Math.hypot(bx, by)];
      if (la < 1e-4 || lb < 1e-4) return;
      const half = Math.acos(Math.min(0.9999, Math.max(-0.9999, (ax * bx + ay * by) / (la * lb)))) / 2;
      const cut = Math.min(radius / Math.tan(half), Math.min(la, lb) / 2);
      const [sx, sy, ex, ey] = [x + (ax / la) * cut, y + (ay / la) * cut, x + (bx / lb) * cut, y + (by / lb) * cut];
      const k = Math.min(1, Math.max(0, (4 / 3) * Math.tan((Math.PI - 2 * half) / 4) * Math.tan(half)));
      const [c1x, c1y, c2x, c2y] = [sx + (x - sx) * k, sy + (y - sy) * k, ex + (x - ex) * k, ey + (y - ey) * k];
      for (let j = 0; j <= 24; j++) { const t = j / 24; const u = 1 - t; out.push([u * u * u * sx + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * ex, u * u * u * sy + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * ey]); }
    });
    return shut(out);
  }

  /** Awan: busur-busur di sekeliling elips. */
  function cloud() {
    const puffs = [-90, -38, 8, 52, 100, 145, 185, 222, 270].map((d) => (d * Math.PI) / 180);
    return puffs.slice(0, -1).flatMap((a, i) => {
      const [x0, y0, x1, y1] = [Math.cos(a), Math.sin(a) * 0.62, Math.cos(puffs[i + 1]), Math.sin(puffs[i + 1]) * 0.62];
      const [cx, cy, r] = [(x0 + x1) / 2, (y0 + y1) / 2, Math.hypot(x1 - x0, y1 - y0) / 2];
      const from = Math.atan2(y0 - cy, x0 - cx);
      return Array.from({ length: 24 }, (_, k) => [cx + Math.cos(from + (Math.PI * k) / 24) * r, cy + Math.sin(from + (Math.PI * k) / 24) * r]);
    });
  }

  function bodyOf(q, w, h) {
    const corner = (Math.min(1, Math.max(0, q.r || 0)) * Math.min(w, h)) / 2;
    const c = Math.min(w, h) * 0.293;
    const lean = Math.min(w * 0.25, h * 0.5);
    const slope = Math.min(w * 0.22, h * 0.5);
    switch (q.k) {
      case 'ELLIPSE': return arc(w / 2, h / 2, w / 2, h / 2, 0, 2 * Math.PI);
      case 'PILL': return rounded(pairs(0, 0, w, 0, w, h, 0, h), Math.min(w, h) / 2);
      case 'HEART': return shut(fitted(Array.from({ length: ROUND }, (_, i) => { const t = (2 * Math.PI * i) / ROUND; return [16 * Math.sin(t) ** 3, -(13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t))]; }), w, h));
      case 'CLOUD': return shut(fitted(cloud(), w, h));
      case 'DOCUMENT': { const a = Math.min(h * 0.09, w * 0.12); return shut([[0, 0], [w, 0], ...Array.from({ length: 121 }, (_, i) => [w * (1 - i / 120), h - a - a * Math.sin((2 * Math.PI * i) / 120)])]); }
      case 'SPEECH': { const b = h * 0.78; return rounded(pairs(0, 0, w, 0, w, b, w * 0.46, b, w * 0.24, h, w * 0.24, b, 0, b), (Math.max(q.r || 0, 0.3) * Math.min(w, b)) / 2, [3, 4, 5]); }
      case 'TRIANGLE': return rounded(pairs(w / 2, 0, w, h, 0, h), corner);
      case 'RIGHT_TRIANGLE': return rounded(pairs(0, 0, w, h, 0, h), corner);
      case 'DIAMOND': return rounded(pairs(w / 2, 0, w, h / 2, w / 2, h, 0, h / 2), corner);
      case 'PARALLELOGRAM': return rounded(pairs(lean, 0, w, 0, w - lean, h, 0, h), corner);
      case 'TRAPEZOID': return rounded(pairs(slope, 0, w - slope, 0, w, h, 0, h), corner);
      case 'PENTAGON': return rounded(regular(5, 1, w, h), corner);
      case 'HEXAGON': return rounded(pairs(w * 0.25, 0, w * 0.75, 0, w, h / 2, w * 0.75, h, w * 0.25, h, 0, h / 2), corner);
      case 'OCTAGON': return rounded(pairs(c, 0, w - c, 0, w, c, w, h - c, w - c, h, c, h, 0, h - c, 0, c), corner);
      case 'STAR': return rounded(regular(5, 0.42, w, h), corner);
      case 'PLUS': { const a = Math.min(w, h) / 3; const [l, t] = [(w - a) / 2, (h - a) / 2]; return rounded(pairs(l, 0, l + a, 0, l + a, t, w, t, w, t + a, l + a, t + a, l + a, h, l, h, l, t + a, 0, t + a, 0, t, l, t), corner); }
      case 'BLOCK_ARROW': { const x = w - Math.min(w * 0.5, h * 0.6); const a = h * 0.27; return rounded(pairs(0, a, x, a, x, 0, w, h / 2, x, h, x, h - a, 0, h - a), corner); }
      default: return rounded(pairs(0, 0, w, 0, w, h, 0, h), corner);
    }
  }

  function edges(weights, n, total) {
    const w = Array.isArray(weights) && weights.length === n && weights.every((v) => v > 0) ? weights : Array(n).fill(1);
    const sum = w.reduce((a, b) => a + b, 0);
    const out = [0];
    w.forEach((v) => out.push(out[out.length - 1] + (total * v) / sum));
    return out;
  }
  const rowsOf = (q) => Math.min(20, Math.max(1, q.y || 3));
  const colsOf = (q) => Math.min(20, Math.max(1, q.x || 3));

  function smoothElbow(p, radius) {
    if (p.length <= 2) return p;
    const out = [p[0]];
    for (let i = 1; i < p.length - 1; i++) {
      const [x, y] = p[i];
      const [ax, ay, bx, by] = [p[i - 1][0] - x, p[i - 1][1] - y, p[i + 1][0] - x, p[i + 1][1] - y];
      const [la, lb] = [Math.hypot(ax, ay), Math.hypot(bx, by)];
      const r = Math.min(radius, Math.min(la, lb) / 2);
      if (r < 0.05) { out.push([x, y]); continue; }
      for (let k = 0; k <= 10; k++) { const t = k / 10; const [u, v] = [((1 - t) ** 2 * r) / la, (t * t * r) / lb]; out.push([x + ax * u + bx * v, y + ay * u + by * v]); }
    }
    return [...out, p[p.length - 1]];
  }

  /** Garis-garis bentuk q di kotak w x h; yang pertama garis tepinya. */
  function linesOf(q, w, h) {
    switch (q.k) {
      case 'LINE': case 'ARROW': {
        if (Array.isArray(q.p) && q.p.length) return [smoothElbow([[0, h / 2], ...pairs(...q.p).map(([x, y]) => [x * w, h / 2 + y * w]), [w, h / 2]], (q.l || 4) * 2 + 9 * (q.q || 1))];
        const off = q.p ? 0 : (q.n || 0) * w;
        return [Math.abs(off) < 0.01 ? [[0, h / 2], [w, h / 2]] : Array.from({ length: 97 }, (_, i) => { const t = i / 96; return [w * t, h / 2 + 4 * off * t * (1 - t)]; })];
      }
      case 'AXES': return [[[0, h / 2], [w, h / 2]], [[w / 2, h], [w / 2, 0]]];
      case 'CYLINDER': { const r = Math.min(h * 0.16, w * 0.22); return [shut([...arc(w / 2, h - r, w / 2, r, 0, Math.PI), ...arc(w / 2, r, w / 2, r, Math.PI, 2 * Math.PI)]), arc(w / 2, r, w / 2, r, 0, Math.PI)]; }
      case 'CUBE': { const d = Math.min(w, h) * 0.26; return [shut(pairs(0, d, d, 0, w, 0, w, h - d, w - d, h, 0, h)), pairs(0, d, w - d, d, w - d, h), pairs(w - d, d, w, 0)]; }
      case 'TABLE': return [bodyOf({ ...q, k: 'RECT' }, w, h), ...edges(q.H, rowsOf(q), h).slice(1, -1).map((y) => [[0, y], [w, y]]), ...edges(q.W, colsOf(q), w).slice(1, -1).map((x) => [[x, 0], [x, h]])];
      default: return [bodyOf(q, w, h)];
    }
  }

  const OPEN_SHAPES = ['LINE', 'ARROW', 'AXES'];
  const tipLength = (line, length, px) => Math.min(line * 4 + 13 * px, Math.max(line, length * 0.45));
  const [NO_TIP, ARROW, SOLID, DOT, BAR] = [0, 1, 2, 3, 4];

  function trace(c, p, close = false) {
    c.beginPath();
    p.forEach(([x, y], i) => (i ? c.lineTo(x, y) : c.moveTo(x, y)));
    if (close) c.closePath();
  }

  function cutLine(p, by) {
    let left = by;
    for (let i = 0; i < p.length - 1; i++) {
      const [dx, dy] = [p[i + 1][0] - p[i][0], p[i + 1][1] - p[i][1]];
      const len = Math.hypot(dx, dy);
      if (len > left) return [[p[i][0] + (dx * left) / len, p[i][1] + (dy * left) / len], ...p.slice(i + 1)];
      left -= len;
    }
    return p.slice(-2);
  }

  function drawShape(c, q, w, h) {
    const [line, px] = [Math.min(400, Math.max(0.05, q.l || 4)), q.q > 0 && q.q <= 1 ? q.q : 1];
    const closed = !OPEN_SHAPES.includes(q.k);
    const straight = q.k === 'LINE' || q.k === 'ARROW';
    const lines = linesOf(q, w, h);
    const tip = q.k === 'AXES' ? Math.min(tipLength(line, w, px), w * 0.2, h * 0.2) : tipLength(line, w, px);
    const color = css(q.c ?? -15066594);
    c.save();
    c.lineJoin = 'round';
    if (closed && q.f) { trace(c, lines[0], true); c.fillStyle = css(q.f); c.fill(); }
    if (q.k === 'TABLE' && q.e) { c.save(); trace(c, lines[0], true); c.clip(); c.fillStyle = css(q.c ?? -15066594, 0.12); c.fillRect(0, 0, w, edges(q.H, rowsOf(q), h)[1]); c.restore(); }
    c.strokeStyle = c.fillStyle = color;
    c.lineWidth = line;
    lines.forEach((p, i) => {
      const start = straight ? q.a || 0 : 0;
      const end = straight ? q.b || 0 : q.k === 'AXES' ? SOLID : 0;
      let body = p;
      if (!closed && start === SOLID) body = cutLine(body, tip * 0.7);
      if (!closed && end === SOLID) body = cutLine([...body].reverse(), tip * 0.7).reverse();
      c.lineCap = q.s === 1 ? 'butt' : 'round';
      c.setLineDash(q.s === 1 ? [line * 2.5 + 5 * px, line * 1.6 + 4 * px] : q.s === 2 ? [0.01 * px, line * 1.9 + 2.5 * px] : []);
      trace(c, body, i === 0 && closed);
      c.stroke();
      c.setLineDash([]);
      c.lineCap = 'round';
      if (start !== NO_TIP) drawTip(c, start, [...p].reverse(), tip);
      if (end !== NO_TIP) drawTip(c, end, p, tip);
    });
    c.restore();
  }

  function drawTip(c, kind, p, tip) {
    const [x, y] = p[p.length - 1];
    let from = p[0];
    for (let i = p.length - 2; i >= 0; i--) { from = p[i]; if (Math.hypot(x - from[0], y - from[1]) >= tip * 0.8) break; }
    const len = Math.max(1e-4, Math.hypot(x - from[0], y - from[1]));
    const [ux, uy] = [(x - from[0]) / len, (y - from[1]) / len];
    const wide = tip * 0.42;
    const at = (back, side) => [x - ux * back - uy * side, y - uy * back + ux * side];
    if (kind === ARROW) { trace(c, [at(tip * 0.85, wide), [x, y], at(tip * 0.85, -wide)]); c.stroke(); } else if (kind === SOLID) { trace(c, [at(tip, wide), [x, y], at(tip, -wide), at(tip * 0.82, 0)], true); c.fill(); } else if (kind === DOT) { c.beginPath(); c.arc(x, y, tip * 0.32, 0, Math.PI * 2); c.fill(); } else if (kind === BAR) { trace(c, [at(0, wide), at(0, -wide)]); c.stroke(); }
  }

  /** Tempat tulisan di dalam bentuk: lebar, tinggi, lalu titik tengahnya, bagian dari kotaknya. */
  const ROOMS = {
    ELLIPSE: [0.76, 0.76, 0.5, 0.5], DIAMOND: [0.58, 0.55, 0.5, 0.5], TRIANGLE: [0.52, 0.5, 0.5, 0.7], RIGHT_TRIANGLE: [0.5, 0.5, 0.3, 0.7], PENTAGON: [0.7, 0.66, 0.5, 0.56],
    HEXAGON: [0.74, 0.9, 0.5, 0.5], TRAPEZOID: [0.74, 0.9, 0.5, 0.5], PARALLELOGRAM: [0.74, 0.9, 0.5, 0.5], OCTAGON: [0.86, 0.86, 0.5, 0.5], PILL: [0.86, 0.86, 0.5, 0.5],
    STAR: [0.46, 0.36, 0.5, 0.54], HEART: [0.66, 0.5, 0.5, 0.42], CLOUD: [0.72, 0.62, 0.5, 0.52], PLUS: [0.9, 0.34, 0.5, 0.5], BLOCK_ARROW: [0.8, 0.46, 0.45, 0.5],
    CYLINDER: [1, 0.62, 0.5, 0.6], DOCUMENT: [1, 0.76, 0.5, 0.42], SPEECH: [1, 0.74, 0.5, 0.39], CUBE: [0.7, 0.7, 0.37, 0.63],
  };

  /** Tulisan di dalam bentuk atau tabel o: [{ t, x, y, w, h }]. */
  function wordsIn(o) {
    const q = o.q;
    const line = q.l || 4;
    const plain = (t, wrap) => { const s = { ...t, w: Math.max(t.z || 33, wrap), m: 0, d: 0, g: 0 }; return { t: s, w: s.w, h: layText(s, s.w).height }; };
    if (q.k === 'TABLE') {
      const [xs, ys] = [edges(q.W, colsOf(q), o.w), edges(q.H, rowsOf(q), o.h)];
      return (o.k || []).filter((k) => Array.isArray(k) && k[1]?.s && k[0] < colsOf(q) * rowsOf(q)).map(([i, t]) => {
        const [col, row] = [i % colsOf(q), Math.floor(i / colsOf(q))];
        const [px, py] = [line / 2 + t.z * 0.35, line / 2 + t.z * 0.2];
        const b = plain(t, xs[col + 1] - xs[col] - px * 2);
        const room = ys[row + 1] - ys[row] - py * 2;
        if (b.h > room * 1.02 && room > 0) return { ...b, h: room, x: xs[col] + px, y: ys[row] + py };
        return { ...b, x: xs[col] + px, y: Math.max(ys[row] + py, (ys[row] + ys[row + 1] - b.h) / 2) };
      });
    }
    if (!o.t?.s) return [];
    const r = ROOMS[q.k] || [1, 0.94, 0.5, 0.5];
    const b = plain(o.t, o.w * r[0] - line - o.t.z * 0.7);
    if (q.F) return [{ ...b, x: line + o.t.z * 0.4, y: line + o.t.z * 0.25 }];
    return [{ ...b, x: o.w * r[2] - b.w / 2, y: o.h * r[3] - b.h / 2 }];
  }

  // ------------------------------------------------------------------ benda halaman

  const matrixOf = (q, w, h) => [(q[2] - q[0]) / w, (q[3] - q[1]) / w, (q[6] - q[0]) / h, (q[7] - q[1]) / h, q[0], q[1]];
  const boxOf = (q) => [Math.min(q[0], q[2], q[4], q[6]), Math.min(q[1], q[3], q[5], q[7]), Math.max(q[0], q[2], q[4], q[6]), Math.max(q[1], q[3], q[5], q[7])];

  /** Foto, teks, bentuk, atau tabel. head = JSON-nya persis seperti di berkas. */
  class Thing {
    constructor({ head, seed, points, bytes = null }) {
      Object.assign(this, { head, seed, points, bytes });
      this.obj = parse(head).obj || {};
      this.obj.w = Math.max(1, num(this.obj.w, 1));
      this.obj.h = Math.max(1, num(this.obj.h, 1));
      this.quad = Array.from({ length: 8 }, (_, i) => points[Math.floor(i / 2) * STRIDE + (i % 2)]);
      let b = boxOf(this.quad);
      const q = this.obj.q;
      let out = 0;
      if (q) {
        const open = OPEN_SHAPES.includes(q.k);
        if (open) { // garis melengkung dan siku bisa keluar dari kotaknya
          const [m0, m1, m2, m3, e, f] = this.matrix;
          b = linesOf(q, this.obj.w, this.obj.h).flat().reduce((box, [x, y]) => { const [px, py] = [m0 * x + m2 * y + e, m1 * x + m3 * y + f]; return join(box, [px, py, px, py]); }, null);
        }
        out = ((q.l || 4) * (open ? 2.5 : 1) + (open ? 7 : 1) * (q.q || 1)) * (Math.hypot(this.quad[2] - this.quad[0], this.quad[3] - this.quad[1]) / this.obj.w);
      }
      this.box = [b[0] - out, b[1] - out, b[2] + out, b[3] + out];
    }

    static make(obj, quad, seed) {
      const points = new Float32Array(4 * STRIDE);
      for (let i = 0; i < 4; i++) { points[i * STRIDE] = quad[i * 2]; points[i * STRIDE + 1] = quad[i * 2 + 1]; }
      return new Thing({ head: stringify({ id: 'object', obj }), seed, points });
    }

    get isText() { return !!this.obj.t && !this.obj.q && !this.obj.i; }
    get matrix() { return matrixOf(this.quad, this.obj.w, this.obj.h); }

    /** Titik halaman dalam ukuran asli bendanya. */
    inside(x, y) {
      const [a, b, c, d, e, f] = this.matrix;
      const det = a * d - b * c;
      if (Math.abs(det) < 1e-9) return null;
      return [(d * (x - e) - c * (y - f)) / det, (a * (y - f) - b * (x - e)) / det];
    }

    draw(c, pictures) {
      const o = this.obj;
      c.save();
      c.transform(...this.matrix);
      c.globalAlpha *= Math.min(1, Math.max(0, num(o.a, 1)));
      if (o.q) {
        drawShape(c, o.q, o.w, o.h);
        for (const b of wordsIn(o)) { c.save(); c.translate(b.x, b.y); drawText(c, b.t, b.w, b.h); c.restore(); }
      } else if (o.t) drawText(c, o.t, o.w, o.h);
      else {
        const img = pictures.get(o.i);
        if (img) { const [l, t, r, b] = o.c?.length === 4 ? o.c : [0, 0, 1, 1]; c.imageSmoothingQuality = 'high'; c.drawImage(img, l * img.width, t * img.height, (r - l) * img.width, (b - t) * img.height, 0, 0, o.w, o.h); } else { c.fillStyle = '#d9dbe1'; c.fillRect(0, 0, o.w, o.h); }
      }
      c.restore();
    }
  }

  // ------------------------------------------------------------------ kertas (data/Paper.kt, PaperTemplates.kt)

  const SIZES = { A6: [105, 148], A5: [148, 210], A4: [210, 297], A3: [297, 420], LETTER: [215.9, 279.4], SQUARE: [210, 210], BOARD: [420, 420], OPEN: [2540, 2540] };
  /** Warna kertas: latar, garis, tinta. */
  const COLORS = {
    WHITE: ['#ffffff', '#c5d0de', '#1b1b1f'], SOFT: ['#fafaf7', '#cbd1d8', '#1b1b1f'], IVORY: ['#fcf8ea', '#dad1b6', '#24201a'], CREAM: ['#f7efd9', '#d6c7a1', '#2b2118'], GREY: ['#eff0f2', '#c2c6ce', '#1b1b1f'],
    BLUE: ['#eaf2fb', '#b6cbe3', '#18222e'], GREEN: ['#eaf5ec', '#b4d2bb', '#172319'], PINK: ['#fceef2', '#e3beca', '#2b181e'], BLACK: ['#1c1c1f', '#3c3c44', '#f2f2f2'],
  };
  const GAPS = { LINED: 8, NARROW: 6, WIDE: 10, DOT: 5, GRID: 5, ISOMETRIC: 7 };
  const channels = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));

  function paperColor(name) {
    if (COLORS[name]) return COLORS[name];
    if (!/^#[0-9a-f]{6}$/i.test(name || '')) return COLORS.WHITE;
    const known = Object.values(COLORS).find((c) => c[0] === name.toLowerCase());
    if (known) return known;
    const dark = isDark(colorInt(name));
    const to = dark ? 255 : 0;
    return [name, `#${channels(name).map((v) => Math.round(v + (to - v) * 0.22).toString(16).padStart(2, '0')).join('')}`, dark ? '#f2f2f2' : '#1b1b1f'];
  }

  function strength(line, ink, s) {
    if (s <= 1) return `rgba(${channels(line)},${Math.max(0, s)})`;
    const t = Math.min(1, (s - 1) * 0.7);
    const [a, b] = [channels(line), channels(ink)];
    return `rgb(${a.map((v, i) => Math.round(v + (b[i] - v) * t))})`;
  }

  /** Kertas dari JSON-nya, dengan ukuran dalam piksel halaman. */
  function paperOf(json) {
    const p = json || {};
    const [short, long] = SIZES[p.size] || (p.w > 0 && p.h > 0 ? [p.w, p.h].map((v) => Math.min(420, Math.max(50, v))) : SIZES.A4);
    const dpi = p.dpi || 200;
    const mm = dpi / 25.4;
    const pattern = p.pattern || 'LINED';
    const [ground, line, ink] = paperColor(p.color);
    return {
      open: p.size === 'OPEN', mm, dpi, pattern, ground, ink, gap: (GAPS[pattern] ? (p.gap > 0 ? p.gap : GAPS[pattern]) : 0) * mm, margin: num(p.margin, 25) * mm, tone: strength(line, ink, num(p.lines, 1)), red: strength('#e89a9a', '#b03a3a', num(p.lines, 1)),
      plain: pattern === 'BLANK' && (!p.texture || p.texture === 'SMOOTH'), smooth: !p.texture || p.texture === 'SMOOTH', width: Math.round((p.landscape ? long : short) * mm), height: Math.round((p.landscape ? short : long) * mm),
    };
  }

  /** Pola papan tulis yang tidak bertepi, memenuhi seluruh layar; jaraknya dilipatduakan saat dilihat dari jauh. */
  function drawBoardPaper(c, paper, view, w, h) {
    if (paper.pattern === 'BLANK' || !(paper.gap > 0)) return;
    let gap = paper.gap;
    while (gap * view.k < 13) gap *= 2;
    const start = paper.pattern === 'LINED' ? 22 * paper.mm : 0;
    const [step, phaseX, phaseY] = [gap * view.k, view.x, view.y + start * view.k];
    const first = (phase) => ((phase % step) + step) % step;
    c.fillStyle = paper.tone;
    if (paper.pattern === 'DOT') {
      const r = Math.max(0.7, 0.35 * paper.mm * view.k);
      c.beginPath();
      for (let y = first(phaseY); y <= h + r; y += step) for (let x = first(phaseX); x <= w + r; x += step) { c.moveTo(x + r, y); c.arc(x, y, r, 0, Math.PI * 2); }
      c.fill();
      return;
    }
    const thick = Math.max(1, (paper.pattern === 'GRID' ? 0.18 : 0.25) * paper.mm * view.k);
    for (let y = first(phaseY); y <= h; y += step) c.fillRect(0, y - thick / 2, w, thick);
    if (paper.pattern === 'GRID') for (let x = first(phaseX); x <= w; x += step) c.fillRect(x - thick / 2, 0, thick, h);
  }

  /** Pola dasar kertas biasa di halaman yang isinya belum pernah dikirim aplikasi. */
  function drawSheetPaper(c, p, w, h) {
    c.fillStyle = p.tone;
    const { gap, mm } = p;
    if (['LINED', 'NARROW', 'WIDE'].includes(p.pattern)) {
      for (let y = 22 * mm; y < h - 10 * mm; y += gap) c.fillRect(0, y - 0.125 * mm, w, 0.25 * mm);
      if (p.margin > 0) { c.fillStyle = p.red; c.fillRect(p.margin - 0.125 * mm, 0, 0.25 * mm, h); }
    } else if (p.pattern === 'DOT') {
      c.beginPath();
      for (let y = gap; y <= h; y += gap) for (let x = gap; x <= w; x += gap) { c.moveTo(x + 0.35 * mm, y); c.arc(x, y, 0.35 * mm, 0, Math.PI * 2); }
      c.fill();
    } else if (p.pattern === 'GRID') {
      for (let x = gap; x <= w; x += gap) c.fillRect(x - 0.09 * mm, 0, 0.18 * mm, h);
      for (let y = gap; y <= h; y += gap) c.fillRect(0, y - 0.09 * mm, w, 0.18 * mm);
    }
  }

  // ------------------------------------------------------------------ halaman

  const BLENDS = { MULTIPLY: 'multiply', SCREEN: 'screen', OVERLAY: 'overlay', SOFT_LIGHT: 'soft-light', HARD_LIGHT: 'hard-light', DARKEN: 'darken', LIGHTEN: 'lighten', COLOR_DODGE: 'color-dodge', COLOR_BURN: 'color-burn', ADD: 'lighter', DIFFERENCE: 'difference', HUE: 'hue', SATURATION: 'saturation', COLOR: 'color', LUMINOSITY: 'luminosity', EXCLUSION: 'exclusion' };
  const meets = (a, b) => a[0] < b[2] && a[2] > b[0] && a[1] < b[3] && a[3] > b[1];
  const canvasOf = (w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; return c; };

  class Page {
    constructor({ width, height, background, layers, paper, pictures = new Map(), complete = true }) {
      Object.assign(this, { width, height, background, layers, paper, pictures, complete, simple: true, copyable: null });
      this.open = paper.open;
      this.dark = isDark(background);
      /** Kerapatan halaman; ujung kuas di papan tulis dihaluskan sebanding. */
      this.mm = paper.mm;
      const f = paper.mm / (200 / 25.4);
      this.fine = f > 0 && f < 0.35 ? f : 1;
    }

    /** Halaman yang belum punya isi di server: kertasnya saja. */
    static blank(paperJson) {
      const paper = paperOf(paperJson);
      const layers = [];
      if (!paper.open && !paper.plain) {
        const canvas = canvasOf(paper.width, paper.height);
        drawSheetPaper(canvas.getContext('2d'), paper, paper.width, paper.height);
        layers.push({ id: PAPER, name: PAPER, type: 'RASTER', opacity: 1, blend: 'NORMAL', visible: true, locked: true, canvas });
      }
      const dark = isDark(colorInt(paper.ground));
      layers.push({ id: MARKER, name: MARKER, type: 'VECTOR', opacity: dark ? 0.4 : 0.85, blend: dark ? 'SCREEN' : 'MULTIPLY', visible: true, ink: [] }, { id: INK, name: INK, type: 'VECTOR', opacity: 1, blend: 'NORMAL', visible: true, ink: [] });
      return new Page({ width: paper.width, height: paper.height, background: colorInt(paper.ground), layers, paper, complete: false });
    }

    /** Dari berkas halaman aplikasi. fallback = kertas halaman atau bukunya bila berkasnya tidak mencatat kertasnya. */
    static async read(bytes, fallback) {
      const files = readZip(bytes);
      const text = async (name) => (files.has(name) ? new TextDecoder().decode(await unpack(files.get(name))) : null);
      const meta = JSON.parse(await text('meta.json'));
      const noted = await text('paper.json').then((t) => (t ? JSON.parse(t) : null)).catch(() => null);
      const isBoard = meta.width === BOARD_SIDE && meta.height === BOARD_SIDE && meta.layers.some((l) => [PAPER, INK].includes(l.name) || OBJECTS[l.id]);
      const known = (noted && !noted.template && !noted.turn && noted.paper) || fallback || {};
      const paperJson = isBoard ? (known.size === 'OPEN' ? known : { size: 'OPEN', dpi: 32, pattern: 'DOT', gap: 8, margin: 0 }) : known.size === 'OPEN' ? {} : known;
      const paper = paperOf(paperJson);
      const drawnBoard = isBoard && ['DOT', 'GRID', 'LINED', 'BLANK'].includes(paper.pattern) && paper.smooth;
      const pictures = new Map();
      const groups = new Map((meta.groups || []).map((g) => [g.id, g]));
      const brushes = new Map();
      const layers = await Promise.all(meta.layers.map(async (l) => {
        const g = l.group ? groups.get(l.group) : null;
        const layer = {
          id: l.id, name: l.name, type: OBJECTS[l.id] ? 'OBJECT' : l.type || 'RASTER', opacity: num(l.opacity, 1) * num(g?.opacity, 1), blend: l.blend || 'NORMAL', visible: l.visible !== false && g?.visible !== false, locked: l.locked === true,
        };
        // Sampai versi 0.10 stabilo di kertas gelap disimpan terlalu pekat (NotebookStore.dimmed).
        if ((meta.version || 0) < 3 && l.name === MARKER && l.blend === 'SCREEN' && l.opacity === 0.85) layer.opacity = 0.4;
        const at = `layers/${l.id}/`;
        const mine = [...files.keys()].filter((n) => n.startsWith(at));
        if (layer.type === 'VECTOR' || layer.type === 'OBJECT') {
          const file = files.get(`${at}vector.bin`);
          const entries = file ? await readVectors(await unpack(file)) : [];
          if (layer.type === 'VECTOR') {
            layer.ink = entries.map((e) => { if (!brushes.has(e.head)) brushes.set(e.head, brushOf(parse(e.head))); return InkStroke.fromVector(e, brushes.get(e.head)); });
          } else {
            layer.things = entries.filter((e) => e.points.length === 4 * STRIDE).map((e) => new Thing(e));
            await Promise.all(mine.filter((n) => n.endsWith('.img')).map(async (n) => {
              try { pictures.set(n.slice(at.length, -4), await createImageBitmap(new Blob([await unpack(files.get(n))]))); } catch { /* gambar yang tidak dikenal tampil abu-abu */ }
            }));
          }
        } else if (layer.type !== 'ADJUST' && !(drawnBoard && l.name === PAPER)) {
          const tiles = mine.map((n) => /^(\d+)_(\d+)\.bin$/.exec(n.slice(at.length))).filter(Boolean);
          if (tiles.length) layer.canvas = await tilesCanvas(files, at, tiles, meta);
        }
        return layer;
      }));
      if (isBoard) paper.open = true;
      else if (paper.width !== meta.width || paper.height !== meta.height) Object.assign(paper, known.size === 'BOARD' ? {} : { mm: 200 / 25.4, dpi: 200 });
      const page = new Page({ width: meta.width, height: meta.height, background: meta.background ?? -1, layers, paper, pictures });
      /** Semua layernya bisa digambar di sini; kalau tidak, gambar halamannya dibuat aplikasi saja. */
      page.simple = !meta.layers.some((l) => l.visible !== false && (l.type === 'ADJUST' || l.clip || (l.hasMask && l.maskEnabled !== false)));
      /** Kertasnya bisa disalin utuh ke halaman baru: polanya digambar aplikasi, bukan dari PDF atau foto. */
      page.copyable = !!noted && !noted.was && !noted.template && !noted.turn ? paperJson : null;
      return page;
    }

    layer(id, name) { return this.layers.find((l) => l.id === id) || [...this.layers].reverse().find((l) => l.name === name); }
    get ink() { return this.layers.filter((l) => l.type === 'VECTOR'); }
    /** Halaman lama menyimpan tulisan sebagai piksel; di sana goresan tidak bisa dihapus satu per satu. */
    get writable() { return this.layer(null, INK)?.type === 'VECTOR'; }
    get things() { return this.layers.filter((l) => l.type === 'OBJECT' && l.visible).flatMap((l) => l.things); }

    /** Tempat benda: layer Objek, dibuat di atas kertas bila belum ada (ArtworkStore.fill). */
    objects() {
      let l = this.layers.find((x) => x.id === 'objek');
      if (!l) {
        l = { id: 'objek', name: OBJECTS.objek, type: 'OBJECT', opacity: 1, blend: 'NORMAL', visible: true, locked: false, things: [] };
        this.layers.splice(Math.max(0, this.layers.findIndex((x) => x.name !== PAPER)), 0, l);
      }
      return l;
    }

    /** Pasang (thing) atau hapus (null) benda ber-benih seed; mengembalikan yang digantikannya. */
    putThing(seed, thing) {
      for (const l of this.layers) {
        const at = l.type === 'OBJECT' ? l.things.findIndex((t) => t.seed === seed) : -1;
        if (at >= 0) return thing ? l.things.splice(at, 1, thing)[0] : l.things.splice(at, 1)[0];
      }
      if (thing) this.objects().things.push(thing);
      return null;
    }

    /** Terapkan satu perubahan goresan dari server; mengembalikan kotak yang berubah atau null. */
    apply(type, payload) {
      if (!payload) return null;
      const layer = this.layer(payload.l, payload.ln);
      if (!layer || layer.type !== 'VECTOR') return null;
      let box = null;
      const drop = (s) => { box = join(box, s.box); };
      if (type === 'stroke.remove') {
        const keys = (payload.k || []).map(([seed, x, y, n]) => [longText(seed), x, y, n]);
        const seeds = new Set(keys.map((k) => k[0]));
        layer.ink = layer.ink.filter((s) => { const hit = seeds.has(s.seed) && keys.some((k) => s.matches(...k)); if (hit) drop(s); return !hit; });
        return box;
      }
      if (type !== 'stroke.add' || !Array.isArray(payload.p) || payload.p.length < 3) return null;
      const s = new InkStroke(longText(payload.s), brushOf(payload.b || {}), Float32Array.from(payload.p), payload.t ? Float32Array.from(payload.t) : null);
      if (payload.e === 1) { // penghapus versi lama: goresan yang dilewatinya hilang
        const reach = s.brush.size / 2;
        layer.ink = layer.ink.filter((o) => { let hit = false; for (let i = 0; i < s.n && !hit; i++) { const [a, b] = [i * 3, Math.min(s.n - 1, i + 1) * 3]; hit = o.touches(s.pts[a], s.pts[a + 1], s.pts[b], s.pts[b + 1], reach); } if (hit) drop(o); return !hit; });
        return box;
      }
      if (layer.ink.some((o) => o.is(s))) return null;
      layer.ink.push(s);
      return s.box;
    }

    /** Kotak semua isi yang terlihat; null = kosong. */
    get content() {
      let box = null;
      for (const l of this.layers) if (l.visible) { (l.ink || []).forEach((s) => { if (!s.erase) box = join(box, s.box); }); (l.things || []).forEach((t) => { box = join(box, t.box); }); }
      return box;
    }

    /** Bagian halaman untuk pratinjau: seluruhnya, atau bagian papan yang terisi (engine/BoardFrame.kt). */
    get frame() {
      if (!this.open) return [0, 0, this.width, this.height];
      const mm = BOARD_SIDE / 2540;
      const c = this.content || [BOARD_SIDE / 2, BOARD_SIDE / 2, BOARD_SIDE / 2, BOARD_SIDE / 2];
      let wide = Math.max(297 * mm, c[2] - c[0] + 20 * mm);
      let tall = Math.max(210 * mm, c[3] - c[1] + 20 * mm);
      wide = Math.max(wide, tall * 0.7);
      tall = Math.max(tall, wide / 2);
      const [l, t] = [(c[0] + c[2] - wide) / 2, (c[1] + c[3] - tall) / 2];
      return [Math.floor(l), Math.floor(t), Math.ceil(l + wide), Math.ceil(t + tall)];
    }

    /**
     * Gambar halaman di c. view = { k, x, y } piksel kanvas per piksel halaman dan letak sudutnya; area = kotak halaman yang
     * perlu digambar; hidden = benih benda yang sedang disunting; scratch(w, h) = kanvas bantu untuk layer tembus pandang.
     */
    draw(c, view, area, { hidden = null, scratch, desk = null } = {}) {
      const [w, h] = [c.canvas.width, c.canvas.height];
      const place = (g) => g.setTransform(view.k, 0, 0, view.k, view.x, view.y);
      c.save();
      c.setTransform(1, 0, 0, 1, 0, 0);
      if (this.open) { c.fillStyle = css(this.background); c.fillRect(0, 0, w, h); drawBoardPaper(c, this.paper, view, w, h); } else {
        if (desk) { c.fillStyle = desk; c.fillRect(0, 0, w, h); }
        place(c);
        c.beginPath();
        c.rect(0, 0, this.width, this.height);
        c.clip();
        c.fillStyle = css(this.background);
        c.fillRect(0, 0, this.width, this.height);
      }
      place(c);
      for (const l of this.layers) {
        if (!l.visible || l.opacity <= 0) continue;
        if (l.canvas) { c.save(); c.globalAlpha = l.opacity; c.globalCompositeOperation = BLENDS[l.blend] || 'source-over'; c.imageSmoothingQuality = 'high'; c.drawImage(l.canvas, 0, 0); c.restore(); continue; }
        const list = (l.ink || l.things || []).filter((s) => meets(s.box, area) && !(hidden && hidden.has(s.seed)));
        if (!list.length) continue;
        const paint = (g) => list.forEach((s) => { if (s.erase) { g.save(); g.globalCompositeOperation = 'destination-out'; s.draw(g); g.restore(); } else s.draw(g, l.things ? this.pictures : 1); });
        if (l.opacity >= 1 && !BLENDS[l.blend] && !list.some((s) => s.erase)) { paint(c); continue; }
        const g = scratch(w, h).getContext('2d');
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, w, h);
        place(g);
        paint(g);
        c.save();
        c.setTransform(1, 0, 0, 1, 0, 0);
        c.globalAlpha = l.opacity;
        c.globalCompositeOperation = BLENDS[l.blend] || 'source-over';
        c.drawImage(g.canvas, 0, 0);
        c.restore();
      }
      c.restore();
    }

    /** Gambar utuh halaman (atau bagian papan yang terisi) bersisi terpanjang side piksel. */
    picture(side) {
      const f = this.frame;
      const [fw, fh] = [f[2] - f[0], f[3] - f[1]];
      const k = this.open ? Math.min((200 / 32) * 1.5, side / Math.max(fw, fh)) : Math.min(1, side / Math.max(fw, fh));
      const canvas = canvasOf(Math.max(1, Math.round(fw * k)), Math.max(1, Math.round(fh * k)));
      let extra = null;
      this.draw(canvas.getContext('2d'), { k, x: -f[0] * k, y: -f[1] * k }, f, { scratch: (w, h) => (extra ??= canvasOf(w, h)) });
      return { canvas, frame: f };
    }

    /** Baris teks ketikan untuk pencarian: [{ t, b }]. */
    get textLines() {
      const out = [];
      for (const thing of this.things) {
        const o = thing.obj;
        const texts = o.q ? [o.t, ...(o.k || []).map((k) => k?.[1])] : [o.t];
        for (const t of texts) for (const s of (t?.s || '').split('\n')) if (s.trim()) out.push({ t: s.trim().slice(0, 1000), b: boxOf(thing.quad).map((v) => Math.round(v * 10) / 10) });
      }
      return out;
    }
  }

  const join = (a, b) => (a ? [Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.max(a[3], b[3])] : [...b]);

  /** Layer piksel dari ubin-ubinnya. Isinya RGBA yang sudah dikali alfa, dan baris pertamanya yang terbawah. */
  async function tilesCanvas(files, at, tiles, meta) {
    const canvas = canvasOf(meta.width, meta.height);
    const c = canvas.getContext('2d');
    await Promise.all(tiles.map(async ([name, tx, ty]) => {
      const [x, y] = [tx * TILE, ty * TILE];
      const [w, h] = [Math.min(TILE, meta.width - x), Math.min(TILE, meta.height - y)];
      if (w <= 0 || h <= 0) return;
      let px;
      try { px = await inflate(await unpack(files.get(at + name))); } catch { return; }
      if (px.length !== w * h * 4) return;
      const img = c.createImageData(w, h);
      const d = img.data;
      for (let row = 0; row < h; row++) {
        let from = (h - 1 - row) * w * 4;
        let to = row * w * 4;
        for (let i = 0; i < w; i++, from += 4, to += 4) {
          const a = px[from + 3];
          if (!a) continue;
          const f = a === 255 ? 1 : 255 / a;
          d[to] = px[from] * f; d[to + 1] = px[from + 1] * f; d[to + 2] = px[from + 2] * f; d[to + 3] = a;
        }
      }
      c.putImageData(img, x, y);
    }));
    return canvas;
  }

  // ------------------------------------------------------------------ mengubah berkas halaman

  const jsonFile = (value) => stored(new TextEncoder().encode(stringify(value)));

  /**
   * Berkas halaman bytes dengan benda yang diubah: changes = [{ seed, thing }], thing null = dihapus. Semua yang lain ditulis
   * kembali persis seperti semula. thumb = gambar mini baru (PNG) atau null.
   */
  async function withThings(bytes, changes, thumb = null) {
    const files = readZip(bytes);
    const meta = parse(new TextDecoder().decode(await unpack(files.get('meta.json'))));
    const lists = new Map();
    for (const l of meta.layers) {
      if (!OBJECTS[l.id]) continue;
      const file = files.get(`layers/${l.id}/vector.bin`);
      lists.set(l.id, file ? await readVectors(await unpack(file)) : []);
    }
    const touched = new Set();
    for (const { seed, thing } of changes) {
      const entry = thing && { head: thing.head, seed, points: thing.points };
      const [id] = [...lists].find(([, list]) => list.some((e) => e.seed === seed)) || [];
      if (id) {
        const list = lists.get(id);
        const at = list.findIndex((e) => e.seed === seed);
        if (entry) list.splice(at, 1, entry); else list.splice(at, 1);
        touched.add(id);
      } else if (entry) {
        if (!lists.has('objek')) {
          lists.set('objek', []);
          const above = meta.layers.findIndex((l) => l.name !== PAPER);
          meta.layers.splice(Math.max(0, above), 0, { id: 'objek', name: OBJECTS.objek, visible: true, opacity: 1, locked: false, type: 'OBJECT', blend: 'NORMAL', clip: false, alphaLock: false, group: '', hasMask: false, maskEnabled: true });
        }
        lists.get('objek').push(entry);
        touched.add('objek');
      }
    }
    for (const id of touched) files.set(`layers/${id}/vector.bin`, stored(await writeVectors(lists.get(id))));
    meta.updatedAt = Date.now();
    files.set('meta.json', jsonFile(meta));
    if (thumb) files.set('thumb.png', stored(thumb));
    return writeZip(files);
  }

  /** Halaman kosong berkertas sama dengan halaman di bytes: kertasnya disalin, tulisan dan bendanya tidak. */
  async function emptyLike(bytes, name) {
    const files = readZip(bytes);
    const old = parse(new TextDecoder().decode(await unpack(files.get('meta.json'))));
    const out = new Map();
    const layer = (l) => ({ id: crypto.randomUUID(), name: INK, visible: true, opacity: 1, locked: false, type: 'VECTOR', blend: 'NORMAL', clip: false, alphaLock: false, group: '', hasMask: false, maskEnabled: true, ...l });
    const layers = [];
    const sheet = old.layers.find((l) => l.name === PAPER && (l.type || 'RASTER') === 'RASTER');
    if (sheet) {
      const mine = layer({ name: PAPER, type: 'RASTER', locked: true });
      layers.push(mine);
      for (const [n, f] of files) if (/^\d+_\d+\.bin$/.test(n.slice(`layers/${sheet.id}/`.length)) && n.startsWith(`layers/${sheet.id}/`)) out.set(n.replace(sheet.id, mine.id), f);
    }
    const dark = isDark(old.background ?? -1);
    const ink = layer({});
    layers.push(layer({ name: MARKER, opacity: dark ? 0.4 : 0.85, blend: dark ? 'SCREEN' : 'MULTIPLY' }), ink);
    for (const l of layers) if (l.type === 'VECTOR') out.set(`layers/${l.id}/vector.bin`, stored(await writeVectors([])));
    if (files.has('paper.json')) {
      const { paper, month } = JSON.parse(new TextDecoder().decode(await unpack(files.get('paper.json'))));
      out.set('paper.json', jsonFile({ paper, month }));
    }
    const now = Date.now();
    out.set('meta.json', jsonFile({ version: 3, name, width: old.width, height: old.height, background: old.background ?? -1, bitDepth: 8, colorProfile: 'sRGB', createdAt: now, updatedAt: now, activeLayerId: ink.id, layers, groups: [] }));
    return { files: out, blob: () => writeZip(out) };
  }

  window.PrimaArt = {
    INK, MARKER, STRIDE, Page, InkStroke, Thing, brushOf, radiusAt, fitText, layText, retext, matrixOf, boxOf, join, meets, canvasOf, stored, withThings, emptyLike,
    parse, stringify, longText, longJson, colorInt, hexOf, isDark, css, family,
    supported: typeof DecompressionStream === 'function' && typeof CompressionStream === 'function' && typeof Path2D === 'function' && typeof PointerEvent === 'function' && !!CanvasRenderingContext2D.prototype.roundRect,
  };
})();
