package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.FocusTimer
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.DueDeck
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OpenQuestion
import com.drawpaint.app.data.Questions
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.StudySummary
import com.drawpaint.app.data.Today
import com.drawpaint.app.data.TodayInfo
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.quietly
import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Hitung isi "Hari ini"; diperbarui tiap menit selama tampil. */
@Composable
fun rememberToday(books: List<Notebook>, notebooks: NotebookStore, version: Int = 0): TodayInfo? {
    val asked by Reminders.version.collectAsState()
    val info by produceState<TodayInfo?>(null, books, version, asked) {
        while (true) {
            value = withContext(Dispatchers.IO) { Today.build(books, ZonedDateTime.now(), { Reminders.load(notebooks.remindersFile(it.id)) }) { Flashcards.load(notebooks.cardsFile(it.id)) } }
            delay(60_000)
        }
    }
    return info
}

/** Pengingat, jadwal hari ini, tanggal penting terdekat, timer fokus, dan kartu yang perlu diulang dari semua buku. */
@Composable
internal fun TodayScreen(store: ArtworkStore, notebooks: NotebookStore, books: List<Notebook>, links: Map<String, CloudLink>, onOpen: (Notebook) -> Unit, onPlace: (NoteRequest.Place) -> Unit, onTasks: () -> Unit, onDismiss: () -> Unit) {
    val tasks = rememberTasks(store, books, links)
    var version by remember { mutableIntStateOf(0) }
    val info = rememberToday(books, notebooks, version)
    var queue by remember { mutableStateOf<List<Flashcard>?>(null) }
    var studying by remember { mutableStateOf(emptyList<Notebook>()) }
    fun bookOf(pageId: String) = studying.firstOrNull { pageId in it.pages }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = ZonedDateTime.now() } }

    val context = LocalContext.current
    // Sesi fokus yang selesai menambah menit hari ini.
    val focusing = FocusTimer.state.collectAsState().value?.phase
    val stats by produceState<StudySummary?>(null, version, now.toLocalDate(), focusing) {
        value = withContext(Dispatchers.IO) { runCatching { StudyStats.of(context).summary(now.toLocalDate()) }.getOrNull() }
    }
    var asking by remember { mutableStateOf(false) }
    val cleared by Questions.version.collectAsState()
    val unclear by produceState<List<OpenQuestion>?>(null, books, asking, cleared) {
        if (!asking) value = withContext(Dispatchers.IO) { Questions.collect(store, notebooks, books) { isActive } }
    }
    fun study(decks: List<DueDeck>) { studying = decks.map { it.book }; queue = Today.queue(decks) }

    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn("back", tr("Kembali"), onDismiss)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(tr("Hari ini"), color = TextPrimary, style = MaterialTheme.typography.headlineSmall)
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", I18n.locale)), color = TextSecondary, fontSize = 13.sp)
                }
            }
            val t = info ?: return@Column
            BoxWithConstraints(Modifier.widthIn(max = 1120.dp).fillMaxWidth().weight(1f)) {
                val wide = maxWidth >= 760.dp
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) { Asked(t, notebooks, now, onPlace); Todo(tasks, onPlace, onTasks); Unclear(unclear) { asking = true }; Agenda(t, now, onOpen) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) { Decks(t, ::study); Rhythm(stats) }
                    } else { Asked(t, notebooks, now, onPlace); Todo(tasks, onPlace, onTasks); Unclear(unclear) { asking = true }; Agenda(t, now, onOpen); Decks(t, ::study); Rhythm(stats) }
                }
            }
        }
    }
    if (asking) QuestionsSheet(store, notebooks, null, { asking = false }) { asking = false; onPlace(it) }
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

/** Pengingat dari tulisan. Yang baru dicentang tetap di tempatnya selama layar ini terbuka, supaya salah ketuk bisa dibatalkan. */
@Composable
private fun Asked(t: TodayInfo, notebooks: NotebookStore, now: ZonedDateTime, onPlace: (NoteRequest.Place) -> Unit) {
    val ticked = remember { mutableStateMapOf<String, Pair<Notebook, Reminder>>() }
    var all by remember { mutableStateOf(false) }
    val clock = now.toLocalDateTime()
    val list = (t.reminders.filter { it.second.id !in ticked } + ticked.values).sortedBy { it.second.at }
    fun write(nb: Notebook, id: String, to: (Reminder) -> Reminder) = DrawPaintApp.ioScope.launch { quietly { Reminders.update(notebooks.remindersFile(nb.id)) { l -> l.map { if (it.id == id) to(it) else it } } } }
    SettingGroup(tr("Pengingat")) {
        if (list.isEmpty()) Quiet(tr("Tulis misalnya \"bayar listrik Jumat 10.00\", lingkari dengan alat Pilih, lalu ketuk Ingatkan."))
        // Selalu terlihat: yang sudah waktunya dan tujuh hari ke depan.
        val near = list.filter { it.second.at.isBefore(clock.plusDays(7)) }.ifEmpty { list.take(3) }
        Rows(if (all) list else near) { (nb, r) ->
            ReminderRow(nb, r, clock, r.id in ticked, onTick = {
                if (r.id in ticked) { ticked.remove(r.id); write(nb, r.id) { r } }
                else { ticked[r.id] = nb to r; write(nb, r.id) { Reminders.finish(it, LocalDateTime.now()) } }
            }) { onPlace(NoteRequest.Place(nb.id, r.pageId, r.box())) }
        }
        if (list.size > near.size) AppButton(if (all) tr("Lebih sedikit") else tr("%1\$s lainnya", list.size - near.size), { all = !all }, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), ButtonKind.TEXT, height = 44.dp)
    }
}

/** Beberapa kotak centang yang belum selesai; sisanya di halaman Tugas. */
@Composable
private fun Todo(desk: TaskDesk, onPlace: (NoteRequest.Place) -> Unit, onAll: () -> Unit) {
    val open = desk.all.orEmpty().filter { !it.row.done }
    SettingGroup(trMany("Tugas")) {
        if (open.isEmpty()) Quiet(if (desk.all == null) tr("Mengumpulkan tugas…") else tr("Ketik daftar centang di halaman mana pun. Yang belum selesai terkumpul di sini."))
        Rows(open.take(4)) { t -> TaskLine(desk, t, t.book.name + " · " + tr("Halaman %1\$s", t.page), onPlace) }
        if (desk.all.orEmpty().isNotEmpty()) AppButton(tr("Semua tugas"), onAll, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), ButtonKind.TEXT, height = 44.dp)
    }
}

/** "?" di pinggir catatan yang belum dijawab. */
@Composable
private fun Unclear(list: List<OpenQuestion>?, onOpen: () -> Unit) {
    SettingGroup(tr("Belum jelas")) {
        when {
            list == null -> Quiet(tr("Mencari tanda tanya di catatanmu…"))
            list.isEmpty() -> Quiet(tr("Tulis ? sendirian di pinggir bagian yang belum kamu mengerti. Semuanya terkumpul di sini."))
            else -> InfoRow("questions", tr("%1\$s bagian belum jelas", list.size), tr("Dari %1\$s buku", list.distinctBy { it.book.id }.size), onOpen)
        }
    }
}

@Composable
private fun Agenda(t: TodayInfo, now: ZonedDateTime, onOpen: (Notebook) -> Unit) {
    SettingGroup(tr("Jadwal")) {
        val next = t.nextClass
        when {
            t.classes.isNotEmpty() -> Rows(t.classes) { (nb, s) ->
                val started = s.minute <= now.hour * 60 + now.minute
                InfoRow("clock", nb.name, "${s.time} · ${Today.startsIn(s, now)}", { onOpen(nb) }, tint = if (started) Success else AccentStrong)
            }
            next != null -> {
                val (nb, s, _) = next
                InfoRow("clock", nb.name, tr("Berikutnya: %1\$s %2\$s", ClassSchedule.DAY_LONG[s.day - 1], s.time), { onOpen(nb) })
            }
            else -> Quiet(tr("Belum ada jadwal. Di rak, buka menu buku lalu pilih Jadwal mingguan."))
        }
    }
    SettingGroup(tr("Tanggal penting")) {
        val today = now.toLocalDate()
        if (t.exams.isEmpty()) Quiet(tr("Belum ada. Di rak, buka menu buku lalu pilih Tanggal penting."))
        else Rows(t.exams) { (nb, e) ->
            InfoRow("target", Exams.countdown(e, today), "${nb.name} · ${Exams.formatDate(e.date)}", { onOpen(nb) }, tint = if (Exams.daysLeft(e, today) <= 7) Warning else AccentStrong)
        }
    }
}

@Composable
private fun Decks(t: TodayInfo, onStudy: (List<DueDeck>) -> Unit) {
    SettingGroup(tr("Kartu hafalan")) {
        if (t.decks.isEmpty()) Quiet(tr("Tidak ada kartu yang perlu diulang sekarang."))
        else {
            Rows(t.decks) { d ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(ToolIcons.of("cards"), null, Modifier.size(20.dp), tint = AccentStrong)
                    Column(Modifier.weight(1f)) {
                        Text(d.book.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tr("%1\$s kartu perlu diulang", d.due.size), color = TextSecondary, fontSize = 12.sp)
                    }
                    AppButton(tr("Latihan"), { onStudy(listOf(d)) }, kind = if (t.decks.size == 1) ButtonKind.SOFT else ButtonKind.TEXT, height = 40.dp)
                }
            }
            if (t.decks.size > 1) AppButton(tr("Ulang semua (%1\$s kartu)", t.dueCount), { onStudy(t.decks) }, Modifier.fillMaxWidth().padding(12.dp), ButtonKind.SOFT, "cards", height = 44.dp)
        }
    }
}

/** Timer fokus dan catatan kebiasaan belajar. */
@Composable
private fun Rhythm(stats: StudySummary?) {
    SettingGroup(tr("Timer fokus")) { FocusCard(Modifier.padding(16.dp)) }
    stats?.takeIf { it.best > 0 }?.let { s -> SettingGroup(tr("Statistik belajar")) { StudyStatsCard(s) } }
}

@Composable
private fun <T> ColumnScope.Rows(items: List<T>, row: @Composable (T) -> Unit) = items.forEachIndexed { i, item -> if (i > 0) RowDivider(); row(item) }

@Composable
private fun Quiet(text: String) = Text(text, color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(16.dp))
