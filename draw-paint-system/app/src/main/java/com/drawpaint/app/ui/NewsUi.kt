package com.drawpaint.app.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.News
import com.drawpaint.app.data.NewsScene
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke

/** "Budi", "Budi dan Sari", "Budi dan 2 lainnya", "teman". */
internal fun newsFrom(pages: List<News.Page>, names: Map<Long, String>): String {
    val who = pages.flatMap { it.authors }.distinct().map { names[it] }
    val known = who.filterNotNull().distinct()
    val all = known.size + if (null in who) 1 else 0
    return when {
        known.isEmpty() -> tr("teman")
        all == 1 -> known[0]
        all == 2 && known.size == 2 -> tr("%1\$s dan %2\$s", known[0], known[1])
        else -> tr("%1\$s dan %2\$s lainnya", known[0], all - 1)
    }
}

/** "halaman 4", "halaman 2, 4, 7", "5 halaman". */
internal fun newsPlaces(pages: List<News.Page>): String =
    if (pages.size > 3) tr("%1\$s halaman", pages.size) else tr("halaman %1\$s", pages.joinToString { it.number.toString() })

/** Halaman utuh dulu, lalu mendekat ke tempat yang baru; sesudahnya kembali utuh. */
private const val LEAD = 650f
private const val REST = 500f
private const val OUT = 600f
/** Tidak lebih dekat dari ini, supaya gambarnya tetap tajam dan halamannya tetap dikenali. */
private const val CLOSER = 2.4f

/** Kotak halaman yang terlihat: letak dan perbesarannya di layar. */
private class View(val scale: Float, val x: Float, val y: Float)

private fun whole(w: Float, h: Float, pw: Float, ph: Float): View = min(w / pw, h / ph).let { View(it, (w - pw * it) / 2, (h - ph * it) / 2) }

/** Mendekat ke [a] tanpa menyisakan ruang kosong yang tidak perlu di tepi halaman. */
private fun near(a: FloatArray, w: Float, h: Float, pw: Float, ph: Float): View {
    val fit = min(w / pw, h / ph)
    val margin = max(pw, ph) * 0.06f
    val s = min(w / (a[2] - a[0] + margin * 2), h / (a[3] - a[1] + margin * 2)).coerceIn(fit, fit * CLOSER)
    // Selisih kecil hanya terasa seperti goyangan.
    if (s < fit * 1.15f) return whole(w, h, pw, ph)
    fun place(view: Float, page: Float, middle: Float) = if (page * s <= view) (view - page * s) / 2 else (view / 2 - middle * s).coerceIn(view - page * s, 0f)
    return View(s, place(w, pw, (a[0] + a[2]) / 2), place(h, ph, (a[1] + a[3]) / 2))
}

private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** Yang ditulis teman sejak buku ini terakhir dibuka, diputar ulang halaman demi halaman. */
@Composable
internal fun NewsScreen(store: ArtworkStore, load: suspend () -> List<News.Page>, names: Map<Long, String>, onSeen: (News.Page) -> Unit, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    var pages by remember { mutableStateOf<List<News.Page>?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var scene by remember { mutableStateOf<NewsScene?>(null) }
    var failed by remember { mutableStateOf(false) }
    var time by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(true) }
    val seen by rememberUpdatedState(onSeen)
    val focus = remember { FocusRequester() }
    val page = pages?.getOrNull(index)
    val end = (scene?.length ?: 0) + LEAD + REST + OUT
    val done by remember(scene) { derivedStateOf { scene != null && time >= (scene?.length ?: 0) + LEAD } }

    LaunchedEffect(Unit) { pages = runCatching { load() }.getOrDefault(emptyList()) }
    LaunchedEffect(page?.id) {
        val p = page ?: return@LaunchedEffect
        scene = null; failed = false; time = 0f
        val s = withContext(Dispatchers.Default) { runCatching { NewsScene.of(store, p) }.getOrNull() }
        scene = s; failed = s == null; playing = true
    }
    DisposableEffect(scene) { val s = scene; onDispose { s?.close() } }
    LaunchedEffect(scene, playing) {
        if (scene == null || !playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (time < end) withFrameNanos { now -> time = min(end, time + (now - last) / 1_000_000f); last = now }
        playing = false
    }
    LaunchedEffect(done) { if (done) page?.let { seen(it) } }

    fun toggle() { if (time >= end) time = 0f; playing = !playing }
    fun go(to: Int) { if (to in (pages ?: return).indices) { page?.let { seen(it) }; index = to } }

    FullScreenDialog(onDismissRequest = onDismiss) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(
            Modifier.fillMaxSize().background(AppBackground).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_SPACE -> { toggle(); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { go(index + 1); true }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { go(index - 1); true }
                    AndroidKeyEvent.KEYCODE_ESCAPE -> { onDismiss(); true }
                    else -> false
                }
            }.safeDrawingPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn("close", tr("Tutup"), onDismiss)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(if (page == null) tr("Yang baru dari teman") else tr("Yang baru di halaman %1\$s", page.number), color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (page != null) Text("${newsFrom(listOf(page), names).replaceFirstChar { it.uppercase() }} · ${ago(page.last)}", color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                pages?.let { if (it.size > 1) Text("${index + 1}/${it.size}", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }
            if (pages?.isEmpty() == true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("news", tr("Belum ada yang baru"), tr("Yang ditulis teman selagi kamu tidak membuka buku ini bisa diputar ulang di sini.")) { AppButton(tr("Tutup"), onDismiss) }
                }
                return@Column
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(Radii.card).clipToBounds(), contentAlignment = Alignment.Center) {
                val s = scene
                when {
                    failed -> EmptyState("warning", tr("Halaman ini tidak bisa diputar"), tr("Buka halamannya untuk melihat isinya."))
                    s == null -> CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 3.dp)
                    else -> Stage(s, { time }, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), names, tr("Halaman %1\$s, yang baru dari %2\$s", s.page.number, newsFrom(listOf(s.page), names)), ::toggle)
                }
            }
            LinearProgressIndicator({ if (scene == null) 0f else (time / end).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp).height(4.dp), color = AccentFill, trackColor = ChromeBorder, drawStopIndicator = {})
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                val many = (pages?.size ?: 0) > 1
                if (many) IconBtn("prev", tr("Halaman baru sebelumnya"), { go(index - 1) }, enabled = index > 0)
                IconBtn(if (playing) "pause" else if (time >= end) "replay" else "play", if (playing) tr("Jeda") else if (time >= end) tr("Putar lagi") else tr("Putar"), ::toggle, enabled = scene != null)
                val last = index >= (pages?.lastIndex ?: 0)
                AppButton(tr("Buka halaman ini"), { page?.let { seen(it); onOpen(it.number - 1) } }, Modifier.weight(1f, fill = false).widthIn(max = 280.dp), if (last) ButtonKind.FILL else ButtonKind.OUTLINE, enabled = page != null)
                if (many) {
                    if (last) IconBtn("next", tr("Halaman baru berikutnya"), {}, enabled = false)
                    else IconBtn("next", tr("Halaman baru berikutnya"), { go(index + 1) }, selected = done)
                }
            }
        }
    }
}

/** Panggung putar ulangnya. Ketuk = jeda atau lanjut. */
@Composable
private fun Stage(s: NewsScene, time: () -> Float, w: Float, h: Float, names: Map<Long, String>, label: String, onTap: () -> Unit) {
    val pw = s.before.width / s.scale; val ph = s.before.height / s.scale
    val all = remember(s, w, h) { whole(w, h, pw, ph) }
    val close = remember(s, w, h) { near(s.area, w, h, pw, ph) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val edge = ChromeBorder
    fun view(t: Float): View {
        val k = if (t < LEAD) ease(t / LEAD) else 1f - ease((t - LEAD - s.length - REST) / OUT)
        return View(all.scale + (close.scale - all.scale) * k, all.x + (close.x - all.x) * k, all.y + (close.y - all.y) * k)
    }
    Canvas(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onTap).semantics { contentDescription = label }) {
        val t = time(); val v = view(t)
        drawIntoCanvas { c ->
            val n = c.nativeCanvas
            n.save(); n.translate(v.x, v.y); n.scale(v.scale, v.scale); n.clipRect(0f, 0f, pw, ph)
            s.draw(n, t - LEAD, paint)
            n.restore()
        }
        drawRect(edge, Offset(v.x, v.y), Size(pw * v.scale, ph * v.scale), style = DrawStroke(1.dp.toPx()))
    }
    // Nama penulisnya ikut di dekat ujung pena.
    val who by remember(s) { derivedStateOf { val t = time() - LEAD; if (t < 0f || t >= s.length) null else names[s.page.found[s.tip(t, FloatArray(2))].ink.by] } }
    who?.let { name ->
        val at = remember(s) { FloatArray(2) }
        Box(Modifier.fillMaxSize()) {
            Text(
                name, color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.offset {
                    val t = time(); val v = view(t); s.tip(t - LEAD, at)
                    IntOffset((v.x + at[0] * v.scale + 14.dp.toPx()).roundToInt().coerceIn(0, max(0, w.roundToInt() - 90.dp.roundToPx())), (v.y + at[1] * v.scale - 34.dp.toPx()).roundToInt().coerceAtLeast(0))
                }.widthIn(max = 160.dp).clip(CircleShape).background(AccentFill).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
