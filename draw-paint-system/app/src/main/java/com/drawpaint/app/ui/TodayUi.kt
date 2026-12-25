package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Today
import com.drawpaint.app.data.TodayInfo
import com.drawpaint.app.data.quietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Hitung isi "Hari ini"; diperbarui tiap menit selama tampil. */
@Composable
fun rememberToday(books: List<Notebook>, notebooks: NotebookStore, version: Int = 0): TodayInfo? {
    val info by produceState<TodayInfo?>(null, books, version) {
        while (true) {
            value = withContext(Dispatchers.IO) { Today.build(books, ZonedDateTime.now()) { Flashcards.load(notebooks.cardsFile(it.id)) } }
            delay(60_000)
        }
    }
    return info
}

/** Ringkasan di atas rak; ketuk untuk membuka layar "Hari ini". */
@Composable
internal fun TodayStrip(info: TodayInfo, onClick: () -> Unit) {
    val text = Today.summary(info, java.time.LocalDate.now()) ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ChromeColor).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(ToolIcons.of("today"), null, Modifier.size(24.dp), tint = Accent)
        Column(Modifier.weight(1f)) {
            Text(tr("Hari ini"), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(ToolIcons.of("next"), null, Modifier.size(20.dp), tint = TextSecondary)
    }
}

/** Kuliah hari ini, ujian terdekat, dan kartu yang perlu diulang dari semua buku. */
@Composable
fun TodayScreen(store: ArtworkStore, notebooks: NotebookStore, books: List<Notebook>, onOpen: (Notebook) -> Unit, onDismiss: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val info = rememberToday(books, notebooks, version)
    var queue by remember { mutableStateOf<List<Flashcard>?>(null) }
    var studying by remember { mutableStateOf(emptyList<Notebook>()) }
    fun bookOf(pageId: String) = studying.firstOrNull { pageId in it.pages }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = ZonedDateTime.now() } }

    val context = androidx.compose.ui.platform.LocalContext.current
    // Sesi fokus yang selesai menambah menit hari ini.
    val focusing = com.drawpaint.app.FocusTimer.state.collectAsState().value?.phase
    val stats by produceState<com.drawpaint.app.data.StudySummary?>(null, version, now.toLocalDate(), focusing) {
        value = withContext(Dispatchers.IO) { runCatching { com.drawpaint.app.data.StudyStats.of(context).summary(now.toLocalDate()) }.getOrNull() }
    }

    fun study(t: TodayInfo, book: Notebook?) {
        val chosen = t.decks.filter { book == null || it.book.id == book.id }
        studying = chosen.map { it.book }
        queue = Today.queue(chosen)
    }
    fun name(nb: Notebook) = (if (nb.locked) "🔒 " else "") + nb.name

    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Hari ini"), color = TextPrimary, fontSize = 26.sp, fontFamily = DisplayFont)
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", I18n.locale)), color = TextSecondary, fontSize = 14.sp)
                }
                IconAction("close", tr("Tutup"), onClick = onDismiss)
            }
            val t = info ?: return@Column
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Section(tr("Kuliah")) {
                    t.classes.forEach { (nb, s) ->
                        TodayRow("clock", name(nb), "${s.time} · ${Today.startsIn(s, now)}", if (s.minute <= now.hour * 60 + now.minute) Accent else TextSecondary) { onOpen(nb) }
                    }
                    if (t.classes.isEmpty()) {
                        val n = t.nextClass
                        if (n == null) Hint(tr("Belum ada jadwal. Atur lewat menu ⋮ di kartu buku → Jadwal kuliah."))
                        else {
                            Hint(tr("Tidak ada kuliah lagi hari ini."))
                            TodayRow("clock", name(n.first), tr("Berikutnya: %1\$s %2\$s", ClassSchedule.DAY_LONG[n.second.day - 1], n.second.time)) { onOpen(n.first) }
                        }
                    }
                }
                Section(tr("Ujian")) {
                    val today = now.toLocalDate()
                    t.exams.forEach { (nb, e) ->
                        TodayRow("target", Exams.countdown(e, today), "${name(nb)} · ${Exams.formatDate(e.date)}", if (Exams.daysLeft(e, today) <= 7) Warning else TextSecondary) { onOpen(nb) }
                    }
                    if (t.exams.isEmpty()) Hint(tr("Belum ada ujian. Tambahkan lewat menu ⋮ di kartu buku → Tanggal ujian."))
                }
                Section(tr("Timer fokus")) { FocusCard() }
                Section(tr("Kartu hafalan")) {
                    if (t.decks.isEmpty()) Hint(tr("Tidak ada kartu yang perlu diulang sekarang."))
                    if (t.decks.size > 1) Button(onClick = { study(t, null) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentFill, contentColor = OnAccent)) { Text(tr("Ulang semua (%1\$s kartu)", t.dueCount), fontSize = 15.sp) }
                    t.decks.forEach { d -> TodayRow("cards", d.book.name, tr("%1\$s kartu perlu diulang", d.due.size), action = tr("Latihan")) { study(t, d.book) } }
                }
                stats?.takeIf { it.best > 0 }?.let { s -> Section(tr("Statistik belajar")) { StudyStatsCard(s) } }
                t.last?.let { nb ->
                    Section(tr("Lanjutkan")) { TodayRow("book", name(nb), tr("%1\$s halaman", nb.pages.size)) { onOpen(nb) } }
                }
            }
        }
    }
    queue?.let { q ->
        FlashcardReview(
            store = store, queue = q, pageNumber = { p -> (bookOf(p)?.pages?.indexOf(p) ?: -1) + 1 },
            bookName = if (studying.size > 1) ({ c -> bookOf(c.front.pageId)?.name }) else null,
            onGrade = { next ->
                val book = bookOf(next.front.pageId) ?: return@FlashcardReview
                DrawPaintApp.ioScope.launch(Flashcards.writer) {
                    quietly {
                        val f = notebooks.cardsFile(book.id)
                        val before = Flashcards.load(f)
                        Flashcards.commit(f, before, before.map { if (it.id == next.id) next else it })
                    }
                }
            },
            onExit = {
                queue = null
                // Setelah semua nilai tertulis, hitung ulang yang tersisa.
                DrawPaintApp.ioScope.launch(Flashcards.writer) { withContext(Dispatchers.Main) { version++ } }
            },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = TextSecondary, fontSize = 14.sp)

@Composable
private fun TodayRow(icon: String, title: String, detail: String, color: Color = TextSecondary, action: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(12.dp)).background(ChromeColor).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(ToolIcons.of(icon), null, Modifier.size(22.dp), tint = if (color == TextSecondary) Accent else color)
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, color = color, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) Box(Modifier.clip(RoundedCornerShape(10.dp)).background(AccentSelected).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(action, color = TextPrimary, fontSize = 13.sp)
        } else Icon(ToolIcons.of("next"), null, Modifier.size(18.dp), tint = TextSecondary)
    }
}
