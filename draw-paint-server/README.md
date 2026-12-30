# Prima-Notes: server kolaborasi

Backend kolaborasi buku catatan untuk aplikasi Prima-Notes (Android). Dibangun dengan Laravel 13, Sanctum (token login), dan Reverb (websocket realtime). Target produksi: **https://draw.amania.id** di VPS Hostinger KVM 2.

## Isi

| Fitur | Keterangan |
|---|---|
| Akun | Daftar, masuk, masuk dengan Google (ID token), hubungkan akun lama ke Google, keluar, lupa/ganti kata sandi, daftar perangkat yang login dan cabut sesi, hapus akun |
| Buku catatan | Buat (idempoten lewat `client_ref`), daftar milik sendiri + dibagikan (cari, filter, cursor pagination), ubah dengan `version` (anti-tabrakan), sampah + pulihkan, serah kepemilikan, keluar dari buku |
| Anggota | Peran `owner` / `editor` / `viewer`, ubah peran, keluarkan anggota, batas anggota per buku |
| Undangan | Link `https://draw.amania.id/i/{token}` dengan peran, masa berlaku, batas pemakaian, cabut. Hanya hash token yang disimpan. Halaman web membuka aplikasi lewat `drawpaint://invite/{token}` |
| Halaman | Tambah di posisi mana pun, urutkan ulang, ubah kertas, hapus + pulihkan |
| Goresan (ops) | Log operasi per buku dengan nomor urut `seq` tanpa celah, idempoten per `client_op_id`, ambil sejak `after=seq`, filter per halaman |
| Realtime | Presence channel per buku: goresan baru, perubahan halaman/anggota/file, siapa yang online, kursor live dan goresan setengah jadi (client event). Channel pribadi per user |
| Snapshot | Gambar halaman sampai `seq` tertentu, jadi perangkat baru tidak perlu memutar ulang semua goresan. Juga jadi riwayat versi halaman |
| File | Gambar, audio, snapshot, thumbnail, font. Disimpan sekali per isi (SHA-256). Tipe dicek dari isi file. Unduh dengan HTTP Range (audio bisa diputar dari tengah) |
| Upload besar | Upload per potongan yang bisa dilanjutkan, untuk rekaman berjam-jam (maks 512 MB) |
| Rekaman | Rekaman suara + tanda waktu tiap tulisan, ditambah bertahap saat merekam |
| Penampil web | `https://draw.amania.id/app`: masuk/daftar, daftar buku, lihat halaman, daftar isi, tautan antarhalaman, putar rekaman dengan sorotan tulisan dan transkrip (editor bisa memperbaiki kalimatnya), serta komentar (tambah, balas, selesai). Ada pencarian (teks halaman + transkrip) dan daftar siapa sedang di halaman mana. Berlangganan `presence-notebook.{id}` lewat Reverb dengan token login yang sama, jadi perubahan muncul langsung; kalau websocket putus, kembali mengecek tiap 20 detik. Untuk anggota tanpa Android (iPhone, laptop). Pemilik dan editor punya tombol **Tulis**: pena, stabilo, penghapus, teks, urungkan, dan tambah halaman (`public/editor.js`, digambar oleh `public/page-art.js`). Goresan dikirim sebagai op yang sama dengan aplikasi; teks disimpan sebagai snapshot baru di atas snapshot terakhir. Yang belum terkirim disimpan di `localStorage`. Halaman undangan punya tombol "Buka di browser". Gambar halaman dikirim aplikasi sebagai pratinjau |
| AI (opsional) | Ringkasan dan kartu hafalan dari halaman yang dikirim aplikasi, dibuat Google Gemini, dengan Groq dan OpenRouter sebagai cadangan otomatis kalau kuotanya habis atau sedang ramai. Halamannya hanya diteruskan, tidak disimpan dan tidak masuk log. Aktif kalau salah satu dari `GEMINI_API_KEY`, `GROQ_API_KEY`, `OPENROUTER_API_KEY` terisi; kuncinya tidak pernah keluar dari server. Batas `AI_DAILY_PER_USER` (30) per orang per hari. `GEMINI_MODELS`, `GROQ_MODELS`, `OPENROUTER_MODELS` = urutan modelnya. Kuota gratis berlaku untuk seluruh server; Groq menerima paling banyak 3 halaman sekali kirim, jadi pilihan yang lebih banyak langsung ke OpenRouter. Isi halaman di versi gratis Google dan OpenRouter boleh dipakai untuk mengembangkan AI mereka |
| Halaman bercerita | Link publik `https://draw.amania.id/c/{token}` yang memutar ulang goresan bersama rekaman suara, dibuat dari aplikasi. Isinya disimpan di `storage/app/private/stories/{id}` (gambar halaman awal dan akhir, urutan goresan, potongan audio), terpisah dari buku asalnya. Dihapus saat dicabut, saat akun dihapus, atau oleh `collab:prune` setelah masa berlakunya (maks. 30 hari). Batas ukuran per link: `COLLAB_STORY_MAX_MB` (150) |
| Kebijakan privasi | `/privasi` (alias `/privacy`), wajib untuk Google Play. Bagian `#hapus-akun` menjelaskan cara menghapus akun. Kontak diambil dari `PRIVACY_CONTACT` di `.env` (kosong = disembunyikan). Semua halaman web punya tautan ke sini |
| Notifikasi komentar | Sebutan `@nama`, balasan, dan komentar di buku sendiri dicatat per pengguna. Langsung muncul di penampil web; aplikasi mengambilnya berkala (tanpa Firebase) |
| Halaman depan dan unduhan | `/` memperkenalkan aplikasi, `/unduh` menyajikan APK dari `storage/app/release` (`draw-paint.apk` + `release.json`). Rilis yang tidak lengkap tidak ditawarkan |
| Aktivitas | Riwayat siapa mengubah apa |
| Perawatan | `collab:compact` (pangkas goresan yang sudah tercakup snapshot), `collab:prune` (sampah lama, isi halaman lama, upload terbengkalai, undangan mati, cerita kedaluwarsa), terjadwal tiap malam. Dari isi halaman yang lama disimpan semua salinan 24 jam terakhir dan satu per hari selama `COLLAB_TRASH_DAYS` (30); isi yang sekarang tidak pernah dihapus |

## Menjalankan di PC (Laragon)

Pakai PHP 8.4 (Composer lock butuh PHP ≥ 8.4.1):

```bash
PHP=/d/laragon/bin/php/php-8.4.12-nts-Win32-vs17-x64/php.exe
$PHP artisan migrate
$PHP artisan reverb:start            # websocket, port 8080
$PHP artisan serve --host=0.0.0.0    # API, port 8000
```

Agar tablet di Wi-Fi yang sama bisa tersambung, isi `.env`: `APP_URL=http://IP-PC:8000`, `COLLAB_WS_HOST=IP-PC`, `COLLAB_WS_PORT=8080`, `COLLAB_WS_SCHEME=http`.

PHP 8.4 di Laragon tidak memuat OPcache sehingga setiap request ±400 ms. Untuk uji kecepatan, aktifkan `zend_extension=opcache` dan `opcache.enable=1` di `php.ini` (turun ke ±40 ms).

## Tes

```bash
$PHP artisan test                    # SQLite di memori
DB_CONNECTION=mysql DB_DATABASE=drawpaint_test DB_USERNAME=root $PHP vendor/bin/phpunit   # sama, di MySQL
```

## API (prefix `/api/v1`, header `Authorization: Bearer <token>`)

| Metode | Path | Fungsi |
|---|---|---|
| GET | `/config` | Info server untuk aplikasi: alamat websocket, key, batas, jenis op, `app` = versi aplikasi yang tersedia di `/unduh` (atau null), dan `convert` = `{extensions, max_mb}` impor PowerPoint/Word (atau null) (publik) |
| GET | `/health` | Status database, cache, realtime |
| POST | `/auth/register`, `/auth/login` | Dapat `token` (+ `device_name`) |
| POST | `/auth/google` | `{id_token, device_name}` dari Google → `token`. Kalau email itu sudah punya akun dengan kata sandi yang emailnya belum terbukti: 409 `{code: "password_needed", email}`; kirim ulang dengan `password` untuk menghubungkannya. Client ID untuk meminta token ada di `/config` → `google.client_id` (null = tidak aktif) |
| POST | `/auth/forgot-password`, `/auth/reset-password` | Reset password lewat email |
| POST | `/auth/logout` | Cabut token perangkat ini |
| GET/PATCH/DELETE | `/me` | Profil (`has_password` = false untuk akun dari Google yang belum punya kata sandi), ubah nama/warna, hapus akun dengan `password`, atau `id_token` baru dari Google. `open_tabs` (maks 8 id buku) + `open_tabs_updated_at` (ms) = tab buku terbuka, disinkron antar perangkat pengguna; perubahan yang lebih lama diabaikan. Hanya terlihat oleh pengguna itu sendiri |
| PUT | `/me/password` | Ganti password (perangkat lain ikut keluar) |
| GET/PUT | `/me/study-days` | Statistik belajar `{device, days:{"2026-12-25":[diulang, diingat, menit fokus]}}` (angka ketiga boleh tidak ada), disimpan per perangkat (maks. 20 perangkat, 400 hari) dan dijumlahkan aplikasi |
| POST | `/conversions` | PowerPoint/Word → PDF: `{extension, size}` (pptx, ppt, docx, doc, odp, odt; maks. 100 MB, 3 sekaligus) |
| PUT | `/conversions/{id}/content?offset=N` | Isi file mentah berurutan, maks. 8 MB per potongan. Mengulang potongan aman; potongan terakhir memulai konversi |
| GET/DELETE | `/conversions/{id}` | `status` (`uploading`, `queued`, `running`, `done`, `failed`), `ahead`, `error` / hapus dokumen dan hasilnya |
| GET | `/conversions/{id}/pdf` | Hasilnya. Yang tidak dihapus aplikasi dibersihkan server |
| POST | `/ai/summary`, `/ai/cards` | Multipart: `language` (`id`, `en`), `pages[i][image]` (JPEG/PNG/WebP, maks. 2 MB), `pages[i][text]`; maks. 10 halaman, 6 permintaan per menit. Jawaban `{overview, points[], by, left}` atau `{cards: [{page, front, back}], by, left}` (`page` dari 0, `by` = layanan yang menjawab). Gagal: `code` = `ai_off`, `ai_busy`, `ai_quota`, `ai_daily`, `ai_blocked`, `ai_incomplete` |
| POST | `/ai/ask` | Seperti di atas, ditambah `question` (maks. 500 huruf). Jawaban `{found, answer, pages[], by, left}`; `pages` dari 0, `found` = false kalau jawabannya tidak ada di halaman yang dikirim |
| POST | `/ai/terms` | `language`, `question`, tanpa halaman. Jawaban `{terms[], by, left}`: kata untuk dicari di perangkat |
| POST | `/ai/translate` | Tepat satu halaman (bagian yang dipilih) dan `to` (salah satu `ai.translate` di `/config`). Jawaban `{source, translation, by, left}` |
| GET/POST | `/stories` | Link cerita yang masih berlaku / mulai membuat: `{title, days, pages, length_ms, voice, files:{nama: ukuran}}`. Nama file: `cerita` (JSON goresan), `{n}-awal` dan `{n}-akhir` (WebP per halaman, `n` dari 0), `suara` (MP4/AAC, kalau `voice`). `/config` memuat `stories` = `{max_pages, max_mb}` |
| PUT | `/stories/{id}/files/{nama}?offset=N` | Isi file mentah berurutan, maks. 8 MB per potongan. Mengulang potongan aman |
| POST | `/stories/{id}/publish` | Isinya diperiksa, lalu link mulai berlaku. Jawaban memuat `url` |
| DELETE | `/stories/{id}` | Cabut link dan hapus isinya |
| GET | `/alerts?after=&unread=` | 50 notifikasi komentar terbaru dan jumlah `unread` |
| POST | `/alerts/read` | Tandai dibaca: `{ids:[...]}`, `{thread_id}`, atau `{all:true}` |
| GET/DELETE | `/me/sessions[/{id}]` | Perangkat yang login |
| GET/POST | `/notebooks` | Daftar (`q`, `scope=all/owned/shared`, `cursor`) / buat |
| GET/PATCH/DELETE | `/notebooks/{id}` | Detail / ubah (`version` wajib) / ke sampah |
| GET | `/notebooks/{id}/sync` | Semua yang dibutuhkan untuk membuka buku (mendukung `If-None-Match`) |
| GET, POST, DELETE | `/notebooks-trash`, `/notebooks-trash/{id}/restore`, `/notebooks-trash/{id}` | Sampah |
| POST | `/notebooks/{id}/leave`, `/transfer`, `/seen` | Keluar, serah kepemilikan, tandai sudah dibaca |
| GET/PATCH/DELETE | `/notebooks/{id}/members[/{userId}]` | Anggota |
| GET/POST/DELETE | `/notebooks/{id}/invites[/{inviteId}]` | Link undangan (token hanya muncul sekali saat dibuat) |
| GET | `/invites/{token}` | Pratinjau undangan (publik) |
| POST | `/invites/{token}/accept` | Gabung |
| GET/POST | `/notebooks/{id}/pages` | Halaman. Halaman yang diputar dikirim sebagai halaman baru dengan `turned` (opsional) `{from, turn, width, height}`: `from` = halaman lama, `turn` = 0, 90, 180, atau 270, ukuran = sebelum diputar. Komentar dan penanda rekaman dari halaman lama ikut pindah. Di jawaban, `turned` berisi daftar `[{from, turn}]` |
| PUT | `/notebooks/{id}/pages/order` | Urutan lengkap `{order:[...]}` |
| PATCH/DELETE | `/notebooks/{id}/pages/{pageId}`, POST `.../restore` | Ubah / hapus / pulihkan |
| PUT | `/notebooks/{id}/pages/{pageId}/preview` | Gambar halaman untuk penampil web `{asset_id,width,height,updated_at,text?,keep_text?}`. `keep_text: true` (dikirim browser) mempertahankan baris teks yang sudah ada dan hanya menambah yang baru, karena browser tidak bisa membaca tulisan tangan. `text` (opsional, maks. 3.000 baris) = baris teks halaman `[{t, b:[l,t,r,b]}]` untuk pencarian; disimpan di kolom `pages.text` dan tidak ikut di daftar halaman. Aset berjenis `thumbnail`; `width`/`height` = ukuran halaman dalam piksel (untuk menskalakan kotak tanda rekaman dan tautan). Versi yang lebih lama dari yang tersimpan diabaikan; gambar lama dihapus bila tidak dipakai lagi. Muncul sebagai `preview` di daftar halaman |
| GET/POST | `/notebooks/{id}/pages/{pageId}/snapshots` | Riwayat / simpan snapshot. `base_asset_id` (opsional) = snapshot asal perubahan; kalau sudah ada snapshot lain, jawab 409 `snapshot_conflict` berisi snapshot terbaru untuk digabung |
| GET | `/notebooks/{id}/ops?after=&limit=&page_id=` | Ambil goresan |
| POST | `/notebooks/{id}/ops` | Kirim goresan `{ops:[{client_op_id,type,page_id,payload}]}` |
| GET/POST | `/notebooks/{id}/assets` | Daftar / upload langsung (≤ 20 MB) |
| GET/DELETE | `/notebooks/{id}/assets/{assetId}`, GET `.../download` | Info / hapus / unduh |
| POST, GET, PUT, POST, DELETE | `/notebooks/{id}/uploads`, `/uploads/{u}`, `/uploads/{u}/chunks/{n}`, `/uploads/{u}/complete`, `/uploads/{u}` | Upload per potongan |
| GET/POST/PATCH/DELETE | `/notebooks/{id}/recordings[/{recId}]`, POST `.../marks` | Rekaman dan tanda waktunya. Rekaman yang masih berjalan punya `segments` (daftar id aset audio, berurutan) |
| POST | `/notebooks/{id}/recordings/{recId}/segments` | Tambah potongan audio rekaman yang masih berjalan `{asset_id,index,duration_ms?}`. `index` harus = jumlah potongan sekarang; kirim ulang potongan yang sama aman, indeks loncat dijawab 422, aset lain di indeks yang sudah terisi dijawab 409 |
| PUT | `/notebooks/{id}/recordings/{recId}/transcript` | Transkrip ucapan rekaman `{updated_at,language,segments:[{start_ms,end_ms,text}]}` (editor). Yang lebih lama dari yang tersimpan diabaikan. Daftar rekaman hanya memuat `transcript_updated_at`; isi `transcript` ada di detail rekaman |
| GET | `/notebooks/{id}/search?q=` | Cari di teks halaman dan transkrip (huruf besar/kecil, aksen, dan spasi ganda diabaikan; `q` 2–80 huruf). Hasil `[{type:"page",page_id,position,text,bounds} \| {type:"transcript",recording_id,title,start_ms,text}]`, paling banyak 200 (`truncated`) |
| GET, POST | `/notebooks/{id}/comments` | Komentar buku (`?page_id=` opsional). Buat: komentar utama `{page_id,x,y,body}` (koordinat piksel halaman) atau balasan `{parent_id,body}`. Semua anggota, termasuk viewer, boleh berkomentar. `@Nama Anggota` di `body` dikenali server dan dikembalikan sebagai `mentions` |
| PATCH, DELETE | `/notebooks/{id}/comments/{commentId}` | Ubah `body` (penulis saja) atau `resolved` (komentar utama; penulis atau editor). Hapus: penulis atau pemilik buku; balasan ikut terhapus. Setiap perubahan disiarkan sebagai `comment.changed` |
| PUT | `/notebooks/{id}/shelf` | Rak pribadi pengguna untuk buku ini `{favorite,folder,tags,updated_at}` (ms). Perubahan yang lebih lama dari yang tersimpan diabaikan. Ikut muncul sebagai `shelf` di daftar dan detail buku, hanya untuk pengguna itu sendiri |
| GET/PUT | `/notebooks/{id}/tapes` | Selotip pribadi `{tapes:[{id,page,l,t,r,b,color}], updated_at}` (maks 2000). Disimpan per anggota, yang terbaru menang. Daftar/detail buku hanya membawa `tapes_updated_at` |
| GET/PUT | `/notebooks/{id}/study` | Data belajar pribadi `{cards,typed,exams,moments,reminders,cleared,version}`: kartu dari potongan halaman (`cards`), kartu bertulisan (`typed`, sisi = `{page,text}`; PUT tanpa `typed` membiarkannya, untuk aplikasi 0.10 ke bawah), tanggal ujian, tanda ★ rekaman (`moments` = `{recordingId:[ms]}`), pengingat dari tulisan (`reminders`), dan tanda tanya yang sudah jelas (`cleared`). PUT tanpa `reminders` atau `cleared` membiarkannya, untuk aplikasi 0.11 ke bawah. PUT mengirim `base_version` = versi yang dipakai saat menggabung; kalau perangkat lain sudah menyimpan lebih dulu, jawab 409 `study_conflict` berisi data terbaru untuk digabung ulang. Daftar/detail buku hanya membawa `study_version` |
| GET/POST, DELETE | `/templates`, `/templates/{id}`, GET `/templates/{id}/image` | Template kertas milik pengguna (maks. 100). Buat: multipart `id` (`tpl_…` dari perangkat), `name`, `paper` (JSON), `created_at`, `file` (gambar). Kirim ulang aman; id yang sudah dihapus dijawab 410. Daftar juga memuat `deleted` supaya perangkat lain ikut menghapus |
| GET | `/notebooks/{id}/activity` | Riwayat aktivitas |

Websocket (protokol Pusher, jadi bisa memakai library Pusher untuk Android):
- URL: `wss://draw.amania.id/app/{key}?protocol=7`
- Otorisasi channel: `POST /api/broadcasting/auth` dengan token yang sama.
- `presence-notebook.{id}`: event `ops.appended`, `notebook.changed`, member_added/removed, dan client event `client-*` (kursor, goresan setengah jadi). `client-viewing` `{user_id, page_id}` = halaman server yang sedang dibuka anggota itu (`page_id` null = tidak di halaman mana pun); dikirim saat pindah halaman dan saat ada anggota baru bergabung.
- `private-App.Models.User.{userId}`: event `user.notified` (ditambahkan, dikeluarkan, peran berubah, buku dihapus, dan `alert` = notifikasi komentar baru).

### Alur sinkronisasi untuk aplikasi

1. Buka buku: `GET /sync`, lalu untuk tiap halaman muat snapshot terbaru, kemudian `GET /ops?after=<replay_from_seq>` sampai `has_more=false`.
2. Subscribe ke `presence-notebook.{id}`. Untuk tiap `ops.appended`:
   - kalau `from_seq` = seq lokal + 1, terapkan `ops`;
   - kalau ada celah atau `inline=false`, ambil `GET /ops?after=<seq lokal>`.
3. Menulis: simpan goresan ke antrean lokal dengan `client_op_id` (UUID), kirim per 100–250 ms dengan header `X-Socket-ID`. Kirim ulang aman. Hasil `rejected: page_deleted` dibuang dari antrean.
4. Saat pena masih menempel, kirim `client-stroke` lewat websocket supaya teman melihat goresan sedang dibuat.
5. Kalau `snapshot_required` berisi halaman, muat ulang snapshot halaman itu.
6. Sesekali (misal tiap 500 goresan) unggah snapshot halaman. Server lalu memangkas goresan lama.

## Deploy ke VPS CloudPanel (draw.amania.id)

Untuk VPS yang juga dipakai situs lain. Skripnya tidak mengubah Nginx, firewall, PHP, Redis, atau situs lain. Setelan ada di `deploy/cloudpanel/config.sh` (user situs, folder, port Reverb 6010).

1. DNS: record `A` `draw` → IP VPS.
2. CloudPanel: Create a PHP Site (Laravel, PHP 8.4), lalu SSL/TLS → Let's Encrypt.
3. CloudPanel → situs → Databases: buat database `drawpaint` dengan user `drawpaint`.
4. CloudPanel → situs → Vhost: tempel isi `deploy/cloudpanel/vhost-websocket.conf` tepat sebelum `location / {` yang pertama, lalu simpan.
5. Terminal VPS sebagai user situs:
   ```bash
   cd ~ && git clone https://github.com/kukur-galer2025/draw-app.git
   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/pasang.sh
   ```
6. Sekali saja sebagai root (server realtime dan antrean lewat Supervisor):
   ```bash
   bash /home/amania-draw/draw-app/draw-paint-server/deploy/cloudpanel/layanan-root.sh
   ```
7. Email lupa sandi lewat Gmail, sebagai user situs. App password diketik di terminal, dicoba, lalu disimpan di `.env`:
   ```bash
   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/email.sh
   ```
8. Impor PowerPoint dan Word (opsional), sekali sebagai root. Memasang LibreOffice sebagai layanan terkurung: tanpa jaringan, tidak bisa membaca `/home`, memori dan waktu dibatasi, hanya hidup saat ada dokumen. `--hapus` mematikannya lagi:
   ```bash
   bash /home/amania-draw/draw-app/draw-paint-server/deploy/cloudpanel/konversi-root.sh
   ```
9. Fitur AI (opsional), sebagai user situs. Buat kunci gratis di [Google AI Studio](https://aistudio.google.com/apikey), dan kalau mau cadangan juga di [Groq](https://console.groq.com/keys) dan [OpenRouter](https://openrouter.ai/settings/keys). Setiap kunci ditempel di terminal, dicoba, lalu disimpan di `.env`; Enter saja melewatinya. `--hapus` mematikannya lagi:
   ```bash
   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/ai.sh
   ```
10. Masuk dengan Google (opsional). Di [Google Cloud Console](https://console.cloud.google.com/auth/clients) buat dua Client ID: jenis **Web** dengan origin `https://draw.amania.id`, dan jenis **Android** dengan paket `com.drawpaint.app` serta SHA-1 kunci penanda tangan APK. Client ID Web diisi ke `GOOGLE_CLIENT_ID`; client secret tidak dipakai. Untuk draw.amania.id nilainya sudah diisi `pasang.sh`. Di **Audience**, tekan **Publish app** supaya semua orang bisa masuk.
11. Isi `PRIVACY_CONTACT` di `.env`, lalu `php8.4 artisan config:cache`.

Memperbarui: push ke GitHub, lalu jalankan `pasang.sh` lagi. Skrip yang sama mengambil APK dari branch `release` (kalau ada) untuk halaman `/unduh`. Kalau gagal di tengah jalan, versi lama dipasang kembali. Cadangan harian ada di `~/drawpaint-backups` (7 hari).

## Deploy ke VPS kosong

**Jangan dipakai di VPS yang sudah berisi situs lain:** `setup-server.sh` mengubah Nginx, firewall, dan PHP.

1. DNS: record `A` `draw` → IP VPS.
2. Pastikan `ssh root@IP-VPS` dari PC masuk dengan SSH key (tanpa password).
3. Sekali saja:
   ```bash
   scp deploy/setup-server.sh root@IP-VPS:/root/ && ssh root@IP-VPS "bash /root/setup-server.sh email@anda"
   ```
4. Dari PC (Git Bash), setiap ada perubahan:
   ```bash
   bash deploy/deploy.sh root@IP-VPS
   ```
5. Sekali setelah deploy pertama, di VPS: `certbot --nginx -d draw.amania.id -m email@anda --agree-tos --redirect -n`
6. Isi `PRIVACY_CONTACT` di `.env` VPS (email atau URL kontak untuk halaman `/privasi`), lalu `php artisan config:cache`.

Server memakai Nginx, PHP-FPM 8.4 + OPcache, MySQL, Redis (cache, kunci, antrean, rate limit), Supervisor (Reverb + 2 queue worker), cron scheduler, dan backup harian ke `/var/backups/drawpaint` (disimpan 14 hari). Firewall hanya membuka SSH, 80, 443.

## Skalabilitas

Sudah tertanam:
- Nomor urut per buku dengan kunci baris. Teruji 8 penulis paralel di MySQL: 1.600 op tanpa dobel atau celah.
- Kirim ulang aman (idempoten) untuk op, buku, halaman, rekaman.
- Websocket membawa goresan kecil langsung; yang besar hanya pemberitahuan dan isinya diambil lewat HTTP, sehingga Reverb tetap ringan.
- Snapshot + pemadatan menjaga tabel `ops` tetap kecil.
- File disimpan berdasarkan isi (tanpa duplikat) dan bisa dipindah ke R2/S3 dengan `COLLAB_ASSET_DISK=s3`.
- Index untuk semua query utama, cursor pagination, ETag di `/sync`, satu query peran untuk daftar buku.
- Rate limit per user untuk API, goresan, upload, login, pratinjau undangan.

Kalau pengguna bertambah banyak:
1. Pindahkan file ke object storage (Cloudflare R2 tidak memungut biaya egress).
2. Aktifkan `REVERB_SCALING_ENABLED=true` (Redis pub/sub) dan jalankan beberapa proses Reverb, atau beberapa VPS di belakang load balancer.
3. Pasang ekstensi `uv` (pecl) untuk Reverb di atas ±1.000 koneksi bersamaan.
4. Set `COLLAB_BROADCAST_NOW=false` supaya broadcast lewat antrean saat beban sangat tinggi. Jalankan worker tersendiri untuk antrean `broadcasts`, karena satu konversi PowerPoint/Word bisa menahan worker `default` sampai tiga menit.
5. Pisahkan MySQL ke server sendiri atau managed database.

## Batasan yang diketahui

- Anggota yang dikeluarkan tetap menerima event sampai websocket-nya putus. Aplikasi menerima `notebook.removed` lalu harus unsubscribe; Reverb tidak bisa memutus satu langganan dari sisi server.
- Tanda waktu rekaman disimpan sebagai satu kolom JSON; batasnya 50.000 tanda per rekaman.
- Menulis dari browser: bentuk, gambar, laso, dan layer tidak bisa diubah, hanya dilihat. Teks butuh halaman yang sudah punya snapshot. Halaman berlapis tinta piksel (aplikasi versi lama) hanya bisa dilihat. Huruf Google pilihan pengguna tampil dengan huruf pengganti. Halaman yang belum pernah diubah atau dibuka di aplikasi sejak versi ini belum punya pratinjau, jadi tampil sebagai kotak kosong berketerangan. Token login browser disimpan di `localStorage`.
- Daftar isi dan tautan antarhalaman disimpan di `settings` buku (`outline`, `links`, `outline_updated_at`); server tidak memeriksa isinya.
