package com.drawpaint.app.ui

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.Grade
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.quietly
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Melingkari area di halaman untuk dijadikan kartu, atau ditutup selotip. Berlanjut sampai pengguna selesai. */
internal sealed interface Marking {
    val made: Int

    /** [front] = pertanyaan yang sudah dilingkari dan masih menunggu jawabannya. */
    data class Card(val front: CardSide? = null, override val made: Int = 0) : Marking
    data class Cover(override val made: Int = 0) : Marking

    val step: String get() = when (this) {
        is Card -> when {
            front != null -> tr("Sekarang lingkari jawabannya. Boleh di halaman lain.")
            made > 0 -> tr("%1\$s kartu dibuat. Lingkari pertanyaan berikutnya, atau selesai.", made)
            else -> tr("Lingkari pertanyaannya")
        }
        is Cover -> if (made > 0) tr("%1\$s selotip dipasang. Tarik kotak lagi, atau selesai.", made) else tr("Tarik kotak di atas yang mau ditutup")
    }
    val icon get() = if (this is Card) "cards" else "tape"
    val canStepBack get() = made > 0 || this is Card && front != null
}

internal interface CardActions {
    /** Melingkari pertanyaan dan jawabannya di halaman. */
    fun circle()
    fun save(c: Flashcard)
    /** Kartu dari halaman, dibuat AI; null = tidak tersedia. */
    val ai: (() -> Unit)?
    fun study(cards: List<Flashcard>)
    fun show(side: CardSide)
    fun delete(c: Flashcard)
}

private const val LIST_STEP = 20

/** Kartu hafalan buku ini: latihan, membuat kartu baru, dan daftar kartunya. */
@Composable
internal fun CardsPanel(store: ArtworkStore, cards: List<Flashcard>, pageId: String, pages: List<String>, version: Any?, canMake: Boolean, act: CardActions) {
    val due = remember(cards) { Flashcards.due(cards) }
    /** Kartu yang sedang diperbaiki; tanpa isi = kartu baru. */
    var typing by remember { mutableStateOf<Flashcard?>(null) }
    var typingNew by remember { mutableStateOf(false) }
    if (typingNew) CardEditSheet("", "", { typingNew = false }) { front, back ->
        typingNew = false
        Flashcards.write(listOf(Triple(pageId, front, back))).forEach(act::save)
    }
    typing?.let { c ->
        CardEditSheet(c.front.text.orEmpty(), c.back.text.orEmpty(), { typing = null }) { front, back ->
            typing = null
            act.save(c.copy(front = CardSide.written(c.front.pageId, front), back = CardSide.written(c.back.pageId, back)))
        }
    }
    if (cards.isEmpty()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState("cards", tr("Belum ada kartu"), if (canMake) tr("Lingkari pertanyaan dan jawabannya di halaman, atau ketik sendiri. Tulisan, gambar, dan isi PDF semuanya bisa.") else tr("Kartu bisa dibuat di buku yang boleh kamu edit."))
            if (canMake) MakeButton(act, ButtonKind.FILL) { typingNew = true }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().clip(Radii.card).background(ChromeRaised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(due.size.toString(), color = if (due.isEmpty()) TextSecondary else TextPrimary, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
                Column {
                    Text(if (due.isEmpty()) tr("Semua sudah diulang") else tr("perlu diulang sekarang"), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (due.isEmpty()) nextDue(cards) else tr("dari %1\$s kartu di buku ini", cards.size), color = TextSecondary, fontSize = 13.sp)
                }
            }
            if (due.isNotEmpty()) AppButton(tr("Mulai latihan"), { act.study(due) }, Modifier.fillMaxWidth(), icon = "play")
            if (due.size < cards.size) AppButton(tr("Latih semua kartu"), { act.study(cards.shuffled()) }, Modifier.fillMaxWidth(), ButtonKind.OUTLINE, "swap")
        }
        if (canMake) MakeButton(act, if (due.isEmpty()) ButtonKind.FILL else ButtonKind.SOFT) { typingNew = true }
        val here = remember(cards, pageId) { Flashcards.on(cards, pageId) }
        val pictures = remember(store, version) { CardPictures(store) }
        DisposableEffect(pictures) { onDispose { pictures.clear() } }
        var all by remember { mutableStateOf(false) }
        Segmented(listOf(false to tr("Halaman ini (%1\$s)", here.size), true to tr("Semua (%1\$s)", cards.size)), all, { all = it }, Modifier.fillMaxWidth())
        val list = (if (all) cards else here).sortedWith(compareBy({ pages.indexOf(it.front.pageId) }, { it.front.t }, { it.created }))
        var limit by remember(all, pageId) { mutableIntStateOf(LIST_STEP) }
        if (list.isEmpty()) PanelNote(tr("Belum ada kartu dari halaman ini."))
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.take(limit).forEach { c -> androidx.compose.runtime.key(c.id) { CardRow(pictures, c, pages, act, if (canMake && c.front.text != null && c.back.text != null) ({ typing = c }) else null) } }
            if (list.size > limit) AppButton(tr("Tampilkan %1\$s lagi", min(LIST_STEP, list.size - limit)), { limit += LIST_STEP }, Modifier.fillMaxWidth(), ButtonKind.TEXT, height = 44.dp)
        }
        PanelNote(tr("Kartu yang sering lupa muncul lebih sering. Kartu ini hanya milikmu, juga di buku bersama."))
    }
}

@Composable
private fun MakeButton(act: CardActions, kind: ButtonKind, onType: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        AppButton(tr("Buat kartu"), { menu = true }, Modifier.fillMaxWidth(), kind, "add")
        IconMenu(menu, listOfNotNull(
            ShelfOption("select", tr("Lingkari di halaman"), note = tr("Dari tulisan, gambar, atau isi PDF")) { act.circle() },
            ShelfOption("text", tr("Ketik sendiri"), onClick = onType),
            act.ai?.let { ShelfOption("sparkle", tr("Buat dengan AI"), note = tr("Dari isi halaman yang kamu pilih"), onClick = it) },
        )) { menu = false }
    }
}

private fun nextDue(cards: List<Flashcard>, now: Long = System.currentTimeMillis()): String {
    val next = cards.minOf { it.due } - now
    return if (next < Flashcards.DAY_MS / 24) tr("Berikutnya sebentar lagi") else if (next < Flashcards.DAY_MS) tr("Berikutnya hari ini atau besok")
    else tr("Berikutnya %1\$s lagi", Flashcards.intervalLabel((next / Flashcards.DAY_MS).toInt()))
}

private fun dueLabel(c: Flashcard, now: Long = System.currentTimeMillis()): String = when {
    c.isNew -> tr("Baru")
    c.due <= now -> tr("Perlu diulang")
    else -> tr("Diulang %1\$s lagi", Flashcards.intervalLabel(((c.due - now) / Flashcards.DAY_MS).toInt()))
}

@Composable
private fun CardRow(pictures: CardPictures, c: Flashcard, pages: List<String>, act: CardActions, onEdit: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    val question = c.front.text
    val picture by produceState<Bitmap?>(null, c.id, pictures) { if (question == null) value = pictures.of(c.front) }
    val from = pages.indexOf(c.front.pageId) + 1; val to = pages.indexOf(c.back.pageId) + 1
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(Radii.button).border(1.dp, ChromeBorder, Radii.button).clickable(onClickLabel = tr("Latih kartu ini"), role = Role.Button) { act.study(listOf(c)) }
            .padding(start = if (question == null) 8.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (question == null) Box(Modifier.size(104.dp, 56.dp).clip(Radii.small).background(Color.White).border(1.dp, ChromeBorder, Radii.small), contentAlignment = Alignment.Center) {
            picture?.let { FinePicture(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize().padding(4.dp)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val waiting = c.isNew || c.due <= System.currentTimeMillis()
            if (question != null) Text(question, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(dueLabel(c), color = if (waiting) AccentStrong else TextPrimary, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (from == to) tr("Halaman %1\$s", from) else tr("Halaman %1\$s dan %2\$s", from, to), color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconBtn("dots", tr("Menu kartu halaman %1\$s", from), { menu = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
            IconMenu(menu, listOfNotNull(
                ShelfOption("cards", tr("Latih kartu ini")) { act.study(listOf(c)) },
                onEdit?.let { ShelfOption("pencil", tr("Ubah kartu"), onClick = it) },
                if (c.written) ShelfOption("focus", tr("Buka halamannya")) { act.show(c.front) } else ShelfOption("focus", tr("Lihat pertanyaannya di halaman")) { act.show(c.front) },
                if (c.written) null else ShelfOption("focus", tr("Lihat jawabannya di halaman")) { act.show(c.back) },
                ShelfOption("delete", tr("Hapus kartu"), danger = true) { act.delete(c) },
            )) { menu = false }
        }
    }
}

/** Gambar kecil sisi kartu untuk daftarnya, dibuat satu per satu di belakang layar. */
private class CardPictures(store: ArtworkStore) {
    private val pages = PageCache(store)
    private val worker = Dispatchers.IO.limitedParallelism(1)

    suspend fun of(side: CardSide): Bitmap? = withContext(worker) { runCatching { front(pages.crop(side, 900)) }.getOrNull() }
    fun clear() { DrawPaintApp.ioScope.launch(worker) { pages.clear() } }

    /** Buang tepi kosongnya. Tulisan satu baris yang panjang diambil bagian depannya, supaya masih terbaca sekecil ini. */
    private fun front(b: Bitmap): Bitmap {
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val c = CardTrim.content(px, b.width, b.height) ?: return b
        return Bitmap.createBitmap(b, c[0], c[1], min(c[2] - c[0], ((c[3] - c[1]) * 4f).roundToInt().coerceAtLeast(1)), c[3] - c[1])
    }
}

internal object CardTrim {
    private const val DIFFERENT = 60

    /** Kotak (kiri, atas, kanan, bawah) yang berisi selain warna latarnya, dengan sedikit tepi; null = kosong. Latar = warna pojok kiri atas. */
    fun content(px: IntArray, w: Int, h: Int): IntArray? {
        val back = px[0]
        fun differs(c: Int) = abs((c shr 16 and 0xFF) - (back shr 16 and 0xFF)) + abs((c shr 8 and 0xFF) - (back shr 8 and 0xFF)) + abs((c and 0xFF) - (back and 0xFF)) > DIFFERENT
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (differs(px[y * w + x])) {
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            b = y
        }
        if (r < 0) return null
        val pad = max(4, (b - t) / 6)
        return intArrayOf(max(0, l - pad), max(0, t - pad), min(w, r + 1 + pad), min(h, b + 1 + pad))
    }
}

// ================================================================ latihan

/**
 * Latihan kartu: pertanyaan tampil dulu, ketuk untuk melihat jawaban, lalu nilai seberapa ingat.
 * Kartu yang dinilai "Lupa" diulang lagi di akhir sesi. Keyboard: spasi = tampilkan jawaban, 1–4 = nilai.
 */
@Composable
fun FlashcardReview(
    store: ArtworkStore,
    queue: List<Flashcard>,
    pageNumber: (String) -> Int,
    onGrade: (Flashcard) -> Unit,
    onExit: () -> Unit,
    /** Nama buku kartu ini, bila antrean berisi beberapa buku. */
    bookName: ((Flashcard) -> String?)? = null,
) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf(queue) }
    /** Kartu yang pernah dinilai "Lupa" di sesi ini. */
    var forgotten by remember { mutableStateOf(emptySet<String>()) }
    var revealed by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf<Bitmap?>(null) }
    var back by remember { mutableStateOf<Bitmap?>(null) }
    val pages = remember { PageCache(store) }
    val focus = remember { FocusRequester() }
    val tick = rememberTick()
    val card = pending.firstOrNull()

    DisposableEffect(Unit) { onDispose { pages.clear() } }
    LaunchedEffect(card?.id, card?.due) {
        val c = card ?: return@LaunchedEffect
        fun picture(s: CardSide) = if (s.text != null) null else runCatching { pages.crop(s) }.getOrNull()
        val (f, b) = withContext(Dispatchers.IO) { picture(c.front) to picture(c.back) }
        front = f; back = b
    }

    fun grade(g: Grade) {
        val c = card ?: return
        if (!revealed) return
        tick()
        val next = Flashcards.review(c, g)
        onGrade(next)
        val app = context.applicationContext
        DrawPaintApp.ioScope.launch(Flashcards.writer) { quietly { StudyStats.of(app).record(g != Grade.AGAIN) } }
        if (g == Grade.AGAIN) forgotten = forgotten + c.id
        revealed = false
        front = null; back = null
        pending = if (g == Grade.AGAIN) pending.drop(1) + next else pending.drop(1)
    }

    FullScreenDialog(onDismissRequest = onExit) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(
            Modifier.fillMaxSize().background(AppBackground).focusRequester(focus).focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_SPACE, AndroidKeyEvent.KEYCODE_ENTER -> if (card == null) false else { revealed = true; true }
                        AndroidKeyEvent.KEYCODE_1 -> { grade(Grade.AGAIN); true }
                        AndroidKeyEvent.KEYCODE_2 -> { grade(Grade.HARD); true }
                        AndroidKeyEvent.KEYCODE_3 -> { grade(Grade.GOOD); true }
                        AndroidKeyEvent.KEYCODE_4 -> { grade(Grade.EASY); true }
                        AndroidKeyEvent.KEYCODE_ESCAPE -> { onExit(); true }
                        else -> false
                    }
                }.safeDrawingPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn("close", tr("Akhiri latihan"), onExit)
                Text(card?.let { bookName?.invoke(it) } ?: tr("Latihan kartu"), color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                if (card != null) Text(tr("Tersisa %1\$s", pending.size), color = TextSecondary, fontSize = 13.sp)
            }
            val progress by animateFloatAsState(1f - pending.size.toFloat() / max(1, queue.size), soft(Motion.PANEL), label = "kemajuan")
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(4.dp).clip(CircleShape).background(ChromeBorder)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Accent, CircleShape))
            }
            if (card == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("check", tr("Selesai"), finished(queue.size, forgotten.size)) { AppButton(tr("Tutup"), onExit) }
                }
                return@Column
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val wide = maxWidth >= 760.dp && maxWidth > maxHeight
                val question: @Composable (Modifier) -> Unit = { m -> Side(tr("Pertanyaan"), pageNumber(card.front.pageId), card.front.text, front, m) }
                val answer: @Composable (Modifier) -> Unit = { m ->
                    Crossfade(revealed, m, soft(Motion.PANEL), label = "jawaban") { open ->
                        if (open) Side(tr("Jawaban"), pageNumber(card.back.pageId), card.back.text, back, Modifier.fillMaxWidth()) else Hidden { revealed = true }
                    }
                }
                if (wide) Row(Modifier.widthIn(max = 1400.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    question(Modifier.weight(1f)); answer(Modifier.weight(1f))
                } else Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    question(Modifier.fillMaxWidth())
                    AnimatedVisibility(revealed, enter = fadeIn(soft(Motion.PANEL)) + slideInVertically(soft(Motion.PANEL)) { it / 8 }) { Side(tr("Jawaban"), pageNumber(card.back.pageId), card.back.text, back, Modifier.fillMaxWidth()) }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                if (!revealed) AppButton(tr("Tampilkan jawaban"), { revealed = true }, Modifier.widthIn(max = 480.dp).fillMaxWidth(), height = 52.dp) else Grades(card, ::grade)
            }
        }
    }
}

private fun finished(total: Int, forgotten: Int): String =
    if (forgotten == 0) tr("%1\$s kartu diulang, semuanya ingat. Kartu berikutnya muncul sesuai jadwalnya.", total)
    else tr("%1\$s kartu diulang, %2\$s sempat lupa. Yang sempat lupa akan lebih sering muncul.", total, forgotten)

@Composable
private fun Side(title: String, page: Int, text: String?, picture: Bitmap?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("%1\$s, halaman %2\$s", title, page), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (text != null) Box(Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card).padding(24.dp), contentAlignment = Alignment.Center) {
            val short = text.length <= 160
            Text(text, color = TextPrimary, fontSize = if (short) 22.sp else 17.sp, lineHeight = if (short) 31.sp else 26.sp, fontWeight = FontWeight.Medium, textAlign = if (short) TextAlign.Center else TextAlign.Start)
        }
        // Isinya potongan kertas: latarnya tetap putih juga di tema gelap.
        else Box(Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(Radii.card).background(Color.White).border(1.dp, ChromeBorder, Radii.card).padding(12.dp), contentAlignment = Alignment.Center) {
            if (picture == null) CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 2.dp)
            // Potongan kecil dibesarkan sedikit supaya nyaman dibaca dari jauh.
            else Image(picture.asImageBitmap(), title, Modifier.fillMaxWidth().height(with(LocalDensity.current) { (picture.height * 1.7f).toDp() }.coerceAtMost(560.dp)), contentScale = ContentScale.Fit)
        }
    }
}

/** Tempat jawaban selama belum dibuka. */
@Composable
private fun Hidden(onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Jawaban"), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Column(
            Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(Radii.card).background(AccentSelected).clickable(role = Role.Button, onClick = onOpen).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Icon(ToolIcons.of("eye"), null, Modifier.size(28.dp), tint = AccentStrong)
            Text(tr("Ingat dulu jawabannya, lalu ketuk untuk melihatnya"), color = AccentStrong, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Grades(card: Flashcard, onGrade: (Grade) -> Unit) {
    val grades = listOf(
        Triple(Grade.AGAIN, tr("Lupa"), Danger), Triple(Grade.HARD, tr("Sulit"), Warning),
        Triple(Grade.GOOD, tr("Ingat"), Success), Triple(Grade.EASY, tr("Mudah"), Accent),
    )
    BoxWithConstraints(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        // Huruf besar di layar sempit: 2 × 2, supaya kata dan jedanya tidak terpotong.
        val columns = if (maxWidth / LocalDensity.current.fontScale < 280.dp) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            grades.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (g, label, color) ->
                        val interval = if (g == Grade.AGAIN) 0 else Flashcards.nextInterval(card, g)
                        GradeButton(label, Flashcards.intervalLabel(interval), color, Modifier.weight(1f)) { onGrade(g) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeButton(label: String, interval: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.heightIn(min = 60.dp).pressScale(source).clip(Radii.button).background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.5f), Radii.button)
            .clickable(source, LocalIndication.current, role = Role.Button, onClickLabel = tr("Ulang lagi: %1\$s", interval), onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(label, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(interval, color = TextSecondary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** Gambar halaman terakhir disimpan supaya beberapa potongan dari halaman yang sama tidak digabung berulang kali. */
internal class PageCache(private val store: ArtworkStore) {
    private var id: String? = null
    private var page: Bitmap? = null

    fun crop(side: CardSide, maxSide: Int = 1600): Bitmap = crop(side.pageId, maxSide) { _, _ -> floatArrayOf(side.l, side.t, side.r, side.b) }

    /** Potongan [area] (dihitung dari lebar dan tinggi halamannya). */
    @Synchronized
    fun crop(pageId: String, maxSide: Int, area: (Int, Int) -> FloatArray): Bitmap {
        store.meta(pageId).let { m ->
            if (OpenBoard.has(m)) {
                val a = area(m.width, m.height); val pad = 2
                val f = Rect((a[0].roundToInt() - pad).coerceIn(0, m.width - 1), (a[1].roundToInt() - pad).coerceIn(0, m.height - 1), 0, 0)
                f.right = (a[2].roundToInt() + pad).coerceIn(f.left + 1, m.width); f.bottom = (a[3].roundToInt() + pad).coerceIn(f.top + 1, m.height)
                return OpenBoard.picture(store, pageId, maxSide, f)
            }
        }
        val full = if (id == pageId && page?.isRecycled == false) page!! else {
            page?.recycle()
            Flatten.page(store, pageId).also { page = it; id = pageId }
        }
        val pad = 8
        val a = area(full.width, full.height)
        val l = (a[0].roundToInt() - pad).coerceIn(0, full.width - 1)
        val t = (a[1].roundToInt() - pad).coerceIn(0, full.height - 1)
        val r = (a[2].roundToInt() + pad).coerceIn(l + 1, full.width)
        val b = (a[3].roundToInt() + pad).coerceIn(t + 1, full.height)
        val crop = Bitmap.createBitmap(full, l, t, r - l, b - t)
        val scaled = crop.shrunkTo(maxSide)
        if (scaled === full) return scaled.copy(Bitmap.Config.ARGB_8888, false)
        if (scaled !== crop && crop !== full) crop.recycle()
        return scaled
    }

    @Synchronized
    fun clear() { page?.recycle(); page = null; id = null }
}
