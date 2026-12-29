package com.drawpaint.app.ui

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.Tape
import com.drawpaint.app.data.Tapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Kontrol (nomor halaman, tombol) disembunyikan setelah tidak disentuh selama ini. */
private const val CONTROLS_HIDE_MS = 3000L
private val LaserColor = Palette.Danger500

/**
 * Mode presentasi: halaman tampil penuh, tanpa alat dan tanpa bisa tercoret. Pen menjadi laser pointer yang memudar.
 * Jari menggeser untuk pindah halaman, ketuk sisi kiri/kanan untuk mundur/maju, ketuk tengah untuk kontrol.
 * Remote presentasi dan keyboard (panah, Page Up/Down, spasi; B = layar hitam) juga bisa.
 *
 * Kalau ada layar kedua (HDMI, USB-C, layar nirkabel), halaman tampil di sana dan perangkat ini menjadi tampilan presenter:
 * halaman sekarang (untuk laser), halaman berikutnya, waktu, dan kontrol. [onExit] menerima indeks halaman terakhir.
 *
 * Selotip penutup tetap menutup di semua layar sampai diketuk (dengan jari atau pen).
 *
 * Satu papan tulis bisa ditampilkan sebagian demi sebagian: isinya [pages] lalu berupa [slideId], dan [areas] = bagian tiap tampilan.
 */
@Composable
fun PresentationScreen(store: ArtworkStore, pages: List<String>, start: Int, title: String, tapes: List<Tape>, areas: Map<String, Rect> = emptyMap(), onExit: (Int) -> Unit) {
    var index by remember { mutableStateOf(start.coerceIn(0, pages.lastIndex)) }
    var fingerLaser by remember { mutableStateOf(false) }
    var controlsAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val startedAt = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val laser = remember { mutableStateListOf<LaserPoint>() }
    val cache = remember { HashMap<String, Bitmap>() }
    val renderedFor = remember { HashMap<String, Long>() }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    /** Halaman milik [bitmap]: selotip mengikuti gambar yang sedang tampil, bukan halaman yang masih disiapkan. */
    var shownPage by remember { mutableStateOf<String?>(null) }
    var nextBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var nextPageId by remember { mutableStateOf<String?>(null) }
    var blank by remember { mutableStateOf(false) }
    /** Selotip yang sudah dibuka selama presentasi ini. */
    var revealed by remember { mutableStateOf(emptySet<String>()) }
    /** Ukuran halaman (piksel dokumen), untuk menempatkan selotip. */
    var docSizes by remember { mutableStateOf(emptyMap<String, Rect>()) }
    var useExternal by remember { mutableStateOf(true) }
    val focus = remember { FocusRequester() }
    val density = LocalDensity.current
    val swipe = with(density) { 80.dp.toPx() }
    val view = LocalView.current
    val context = LocalContext.current
    val display = rememberPresentationDisplay()
    val external = display?.takeIf { useExternal }
    var projector by remember { mutableStateOf<ProjectorPresentation?>(null) }

    fun go(to: Int) {
        val i = to.coerceIn(0, pages.lastIndex)
        if (i != index) { index = i; laser.clear() }
    }
    fun coversOf(page: String?): List<Tape> {
        val f = docSizes[page ?: return emptyList()] ?: return emptyList()
        return Tapes.fractions(tapes.map { it.copy(l = it.l - f.left, t = it.t - f.top, r = it.r - f.left, b = it.b - f.top) }, pageOfSlide(page), f.width(), f.height())
    }
    val pageTapes = coversOf(shownPage)
    val covers = pageTapes.filter { it.id !in revealed }
    fun toggleTape(id: String) { revealed = if (id in revealed) revealed - id else revealed + id }
    /** Buka semua selotip di halaman ini; kalau sudah terbuka semua, tutup lagi. */
    fun toggleAllTapes() {
        val ids = pageTapes.map { it.id }.toSet()
        revealed = if (covers.isEmpty()) revealed - ids else revealed + ids
    }
    fun showControls() { controlsAt = System.currentTimeMillis() }

    // Layar tetap menyala selama presentasi; gambar halaman dilepas saat keluar.
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            cache.values.forEach { it.recycle() }
            cache.clear()
        }
    }

    // Layar kedua: halaman tampil di sana selama tersambung (dilepas dulu sebelum gambar halaman dibuang).
    DisposableEffect(external?.displayId) {
        val p = external?.let { d -> runCatching { ProjectorPresentation(context, d).also { it.show() } }.getOrNull() }
        projector = p
        onDispose { runCatching { p?.dismiss() }; projector = null }
    }

    // Halaman ini dan tetangganya disiapkan setajam layar terbesar; yang lain dilepas supaya memori tetap kecil.
    LaunchedEffect(index, projector) {
        val (pw, ph) = projector?.let { runCatching { it.size }.getOrNull() } ?: (0 to 0)
        val tw = max(view.width, pw); val th = max(view.height, ph)
        val wanted = listOf(index, index + 1, index - 1).filter { it in pages.indices }.map { pages[it] }
        for (id in wanted) {
            val have = cache[id]
            // Disiapkan ulang kalau layar kedua baru tersambung dan lebih besar dari ukuran saat gambar dibuat.
            if (have == null || (renderedFor[id] ?: 0L) < tw.toLong() * th) {
                // Ukuran dulu, baru gambarnya: halaman tidak pernah sempat tampil tanpa selotip.
                if (id !in docSizes) withContext(Dispatchers.IO) { runCatching { areas[id] ?: store.meta(id).let { m -> OpenBoard.frame(store, id, m) ?: Rect(0, 0, m.width, m.height) } }.getOrNull() }
                    ?.let { docSizes = docSizes + (id to it) }
                val bmp = withContext(Dispatchers.IO) { runCatching { renderForScreen(store, pageOfSlide(id), tw, th, areas[id]) }.getOrNull() }
                if (bmp != null) {
                    cache[id] = bmp; renderedFor[id] = tw.toLong() * th
                    if (have != null && have !== bitmap && have !== nextBitmap) have.recycle()
                }
            }
            if (id == pages[index]) { bitmap = cache[id]; shownPage = id }
        }
        nextPageId = pages.getOrNull(index + 1)
        nextBitmap = nextPageId?.let { cache[it] }
        cache.keys.filter { it !in wanted }.forEach { k -> renderedFor.remove(k); cache.remove(k)?.let { if (it !== bitmap && it !== nextBitmap) it.recycle() } }
    }
    LaunchedEffect(projector, bitmap, blank, covers) {
        projector?.view?.let { it.covers = covers; it.page = bitmap; it.blank = blank; it.laserColor = LaserColor.toArgb() }
    }

    // Animasi jejak laser, waktu presentasi, dan penyembunyian kontrol.
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { }
            now = System.currentTimeMillis()
            laser.removeAll { now - it.at > LASER_FADE_MS }
            projector?.view?.setLaser(laser.toList(), now)
            if (laser.isEmpty()) delay(100)
        }
    }

    fun onKey(code: Int): Boolean {
        when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN,
            AndroidKeyEvent.KEYCODE_SPACE, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> go(index + 1)
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_PAGE_UP,
            AndroidKeyEvent.KEYCODE_DEL, AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> go(index - 1)
            AndroidKeyEvent.KEYCODE_MOVE_HOME -> go(0)
            AndroidKeyEvent.KEYCODE_MOVE_END -> go(pages.lastIndex)
            AndroidKeyEvent.KEYCODE_B, AndroidKeyEvent.KEYCODE_PERIOD -> blank = !blank
            AndroidKeyEvent.KEYCODE_T -> toggleAllTapes()
            AndroidKeyEvent.KEYCODE_ESCAPE -> onExit(index)
            else -> return false
        }
        return true
    }

    FullScreenDialog(onDismissRequest = { onExit(index) }) {
        // Fokus untuk tombol keyboard / remote presentasi; diminta setelah isi dialog terpasang.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val stage: @Composable (Modifier) -> Unit = { mod ->
            PageStage(bitmap, index, pageTapes, revealed, laser, now, fingerLaser, swipe, mod,
                onLaser = { laser.add(it) }, onTape = { toggleTape(it) }, onGo = { go(it) }, onCenterTap = { showControls() })
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .focusRequester(focus).focusable()
                .onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && onKey(e.nativeKeyEvent.keyCode) },
        ) {
            if (projector != null) {
                // Tampilan presenter: halaman sekarang untuk laser, halaman berikutnya, waktu, dan kontrol.
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                    val wide = maxWidth > maxHeight
                    val nextPage: @Composable (Modifier) -> Unit = { mod ->
                        Box(mod.clip(Radii.small).background(Color.Black), contentAlignment = Alignment.Center) {
                            val nb = nextBitmap
                            if (nb != null && !nb.isRecycled) {
                                FinePicture(remember(nb) { nb.asImageBitmap() }, tr("Halaman berikutnya"), Modifier.fillMaxSize())
                                TapeCovers(coversOf(nextPageId), emptySet(), nb.width, nb.height, Modifier.fillMaxSize())
                            } else if (index >= pages.lastIndex) Text(tr("Halaman terakhir"), color = Palette.Neutral300, fontSize = 13.sp)
                        }
                    }
                    val header: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(ToolIcons.of("screen"), null, Modifier.size(18.dp), tint = Success)
                            Text(tr("Tampil di %1\$s", display?.name ?: "-"), color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatMs(now - startedAt.longValue), color = TextPrimary, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconBtn("restore", tr("Mulai waktu dari nol"), { startedAt.longValue = System.currentTimeMillis() }, size = 44.dp, iconSize = 20.dp)
                        }
                        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val buttons: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(tr("Mundur"), { go(index - 1) }, Modifier.weight(1f), kind = ButtonKind.OUTLINE, icon = "prev", enabled = index > 0)
                            Text("${index + 1} / ${pages.size}", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            AppButton(tr("Maju"), { go(index + 1) }, Modifier.weight(1f), icon = "next", enabled = index < pages.lastIndex)
                        }
                        SettingGroup(null) {
                            ToggleRow(tr("Layar hitam"), blank, { blank = it }, icon = "moon")
                            RowDivider()
                            ToggleRow(tr("Laser dengan jari"), fingerLaser, { fingerLaser = it }, icon = "laser")
                            if (pageTapes.isNotEmpty()) { RowDivider(); ToggleRow(tr("Buka semua selotip"), covers.isEmpty(), { toggleAllTapes() }, icon = "tape") }
                            RowDivider()
                            LinkRow(tr("Tampilkan di perangkat ini saja"), { useExternal = false; blank = false }, icon = "shrink")
                        }
                        AppButton(tr("Selesai"), { onExit(index) }, Modifier.fillMaxWidth(), kind = ButtonKind.SOFT, icon = "close")
                    }
                    if (wide) Row(Modifier.fillMaxSize()) {
                        stage(Modifier.weight(0.66f).fillMaxHeight())
                        Column(Modifier.weight(0.34f).fillMaxHeight().background(AppBackground).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            header()
                            if (this@BoxWithConstraints.maxHeight > 480.dp) {
                                SectionTitle(tr("Berikutnya"))
                                nextPage(Modifier.fillMaxWidth().aspectRatio(1.3f))
                            }
                            buttons()
                        }
                    } else Column(Modifier.fillMaxSize()) {
                        stage(Modifier.weight(1f).fillMaxWidth())
                        Column(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.5f).background(AppBackground).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { header() }
                                nextPage(Modifier.weight(0.6f).aspectRatio(1.3f))
                            }
                            buttons()
                        }
                    }
                }
            } else {
                stage(Modifier.fillMaxSize())
                if (blank) Box(Modifier.fillMaxSize().background(Color.Black).clickable { blank = false })
                // Saat jari menjadi laser, ketukan tidak bisa memunculkan kontrol, jadi kontrol selalu tampil.
                if (fingerLaser || now - controlsAt < CONTROLS_HIDE_MS) {
                    // Di HP tombolnya tidak muat sebaris: baris ini bisa digeser.
                    Row(
                        Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).floating(Radii.card).clip(Radii.card).solid().horizontalScroll(rememberScrollState()).padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconBtn("prev", tr("Halaman sebelumnya"), { showControls(); go(index - 1) }, enabled = index > 0)
                        Text("${index + 1} / ${pages.size}", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                        IconBtn("next", tr("Halaman berikutnya"), { showControls(); go(index + 1) }, enabled = index < pages.lastIndex)
                        ToolDivider(false)
                        IconBtn("laser", tr("Laser dengan jari"), { showControls(); fingerLaser = !fingerLaser }, selected = fingerLaser)
                        if (pageTapes.isNotEmpty()) IconBtn("tape", if (covers.isEmpty()) tr("Tutup selotip") else tr("Buka selotip"), { showControls(); toggleAllTapes() }, selected = covers.isEmpty())
                        IconBtn("moon", tr("Layar hitam"), { blank = true })
                        if (display != null) IconBtn("screen", tr("Tampilkan di layar kedua"), { showControls(); useExternal = true })
                        ToolDivider(false)
                        AppButton(tr("Selesai"), { onExit(index) }, kind = ButtonKind.TEXT)
                    }
                }
            }
        }
    }
}

/**
 * Halaman yang dipresentasikan beserta laser. Laser disimpan dalam koordinat halaman supaya sama di layar kedua.
 * Ketuk selotip (jari atau pen) untuk membuka/menutupnya.
 * Jari: geser untuk pindah halaman, ketuk sepertiga kiri/kanan untuk mundur/maju, ketuk tengah untuk [onCenterTap].
 */
@Composable
private fun PageStage(
    bitmap: Bitmap?, index: Int, tapes: List<Tape>, revealed: Set<String>, laser: List<LaserPoint>, now: Long, fingerLaser: Boolean, swipe: Float, modifier: Modifier,
    onLaser: (LaserPoint) -> Unit, onTape: (String) -> Unit, onGo: (Int) -> Unit, onCenterTap: () -> Unit,
) {
    val bw = bitmap?.width ?: 0; val bh = bitmap?.height ?: 0
    val pageTapes by rememberUpdatedState(tapes)
    Box(
        modifier.pointerInput(fingerLaser, bw, bh, index) {
            awaitPointerEventScope {
                var downX = 0f; var downY = 0f; var downAt = 0L; var tracking = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    val pen = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                    val pos = change.position
                    if (event.type == PointerEventType.Press) { downX = pos.x; downY = pos.y; downAt = System.currentTimeMillis() }
                    val tap = event.type == PointerEventType.Release && event.changes.size == 1 &&
                        abs(pos.x - downX) < swipe / 4 && abs(pos.y - downY) < swipe / 4 && System.currentTimeMillis() - downAt < 500
                    if (tap && bw > 0) {
                        val p = FitRect.of(bw, bh, size.width.toFloat(), size.height.toFloat()).toPage(pos.x, pos.y)
                        val hit = pageTapes.lastOrNull { it.contains(p[0], p[1]) }
                        if (hit != null) { onTape(hit.id); tracking = false; change.consume(); continue }
                    }
                    if (pen || (fingerLaser && change.type == PointerType.Touch)) {
                        // Laser: tekan, geser, atau melayang (pen yang mendukung hover).
                        if (bw > 0 && event.type != PointerEventType.Exit && (change.pressed || event.type == PointerEventType.Move)) {
                            val p = FitRect.of(bw, bh, size.width.toFloat(), size.height.toFloat()).toPage(pos.x, pos.y)
                            onLaser(LaserPoint(p[0], p[1], System.currentTimeMillis()))
                        }
                        change.consume()
                        continue
                    }
                    when (event.type) {
                        PointerEventType.Press -> tracking = event.changes.size == 1
                        PointerEventType.Move -> if (event.changes.size > 1) tracking = false
                        PointerEventType.Release -> if (tracking) {
                            tracking = false
                            val dx = pos.x - downX; val dy = pos.y - downY
                            when {
                                abs(dx) > swipe && abs(dx) > abs(dy) -> onGo(if (dx < 0) index + 1 else index - 1)
                                tap -> {
                                    val third = size.width / 3f
                                    when {
                                        pos.x < third -> onGo(index - 1)
                                        pos.x > third * 2 -> onGo(index + 1)
                                        else -> onCenterTap()
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }
                    change.consume()
                }
            }
        },
    ) {
        if (bitmap != null && !bitmap.isRecycled) Image(bitmap.asImageBitmap(), tr("Halaman %1\$s", index + 1), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Palette.Neutral300, strokeWidth = 2.dp)

        if (bw > 0) TapeCovers(tapes, revealed, bw, bh, Modifier.fillMaxSize())
        val trail = remember { LaserTrail() }
        Canvas(Modifier.fillMaxSize()) {
            if (bw <= 0) return@Canvas
            val fit = FitRect.of(bw, bh, size.width, size.height)
            drawIntoCanvas { trail.draw(it.nativeCanvas, laser.toList(), now, LaserColor.toArgb(), 6.dp.toPx()) { p -> fit.fromPage(p.x, p.y) } }
        }
    }
}

/** Selotip di atas halaman [bw]×[bh] yang dipasang pas; yang sudah dibuka tinggal garis tepi tipis supaya bisa ditutup lagi. */
@Composable
private fun TapeCovers(tapes: List<Tape>, revealed: Set<String>, bw: Int, bh: Int, modifier: Modifier) {
    if (tapes.isEmpty()) return
    Canvas(modifier) {
        val fit = FitRect.of(bw, bh, size.width, size.height)
        for (t in tapes) {
            val a = fit.fromPage(t.l, t.t); val b = fit.fromPage(t.r, t.b)
            val at = Offset(a[0], a[1]); val box = Size(b[0] - a[0], b[1] - a[1])
            val c = Color(t.color).copy(alpha = 1f)
            if (t.id in revealed) drawRect(c, at, box, style = Stroke(1.5.dp.toPx())) else drawRect(c, at, box)
        }
    }
}

/** Tampilan ke-[n] dari halaman [page]. */
internal fun slideId(page: String, n: Int) = "$page#$n"
private fun pageOfSlide(id: String) = id.substringBefore('#')

/** Halaman digabung seperti ekspor PDF, lalu diperkecil seukuran layar supaya hemat memori. */
private fun renderForScreen(store: ArtworkStore, pageId: String, screenW: Int, screenH: Int, area: Rect? = null): Bitmap {
    val sw = max(1, screenW); val sh = max(1, screenH)
    (area ?: OpenBoard.frame(store, pageId))?.let { f ->
        return OpenBoard.picture(store, pageId, (max(f.width(), f.height()) * min(sw.toFloat() / f.width(), sh.toFloat() / f.height()) * 1.25f).toInt().coerceIn(1, 4096), f)
    }
    val full = Flatten.page(store, pageId)
    val s = min(1f, min(sw.toFloat() / full.width, sh.toFloat() / full.height) * 1.25f)
    return full.shrunkBy(s).also { if (it !== full) full.recycle() }
}
