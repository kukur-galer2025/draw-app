package com.drawpaint.app.ui

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.CommentAlerts
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.HandwritingRecognizer
import com.drawpaint.app.data.InkLanguage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Repeat
import com.drawpaint.app.data.WhenFound
import com.drawpaint.app.data.WhenText
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.engine.PagePin
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Bagian halaman yang mau diingatkan. [text] null = tulisan tangan yang harus dibaca dulu; [mask] = bentuk lasonya. */
internal class RemindDraft(val pageId: String, val box: FloatArray, val text: String?, val mask: Triple<ByteArray, Int, Int>?)

/** Pengingat dan tanda tanya di buku yang sedang dibuka, dan lembar yang sedang tampil untuknya. */
@Stable
internal class ReminderDesk {
    var all by mutableStateOf(emptyList<Reminder>())
    var draft by mutableStateOf<RemindDraft?>(null)
    var open by mutableStateOf<Reminder?>(null)
    /** Daftar tanda tanya sedang tampil. */
    var questions by mutableStateOf(false)
    /** Memutar ulang yang ditulis teman. */
    var news by mutableStateOf(false)
    /** Membuat link halaman bercerita. */
    var story by mutableStateOf<StoryAsk?>(null)

    /** Yang belum selesai di halaman ini, urut seperti penandanya di [pins]. */
    fun on(pageId: String) = Reminders.on(all, pageId).filterNot { it.done }

    /** Jam kecil di sudut kanan atas tulisannya. [width] = lebar halaman, supaya tidak keluar dari kertas. */
    fun pins(pageId: String, width: Int) = on(pageId).map { PagePin(minOf(it.r, width * 0.96f), it.t, clock = true) }
}

/** Membaca pengingat buku [nb] dan menampilkan lembarnya. [onSaved] dipanggil setelah pengingat baru tersimpan. */
@Composable
internal fun ReminderHost(desk: ReminderDesk, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Reminders.version.collectAsState()
    val file = remember(nb.id) { notebooks.remindersFile(nb.id) }
    LaunchedEffect(nb.id, version) { desk.all = withContext(Dispatchers.IO) { Reminders.load(file) } }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) say(context, tr("Tanpa izin notifikasi, pengingatnya hanya terlihat di Hari ini"), long = true)
    }

    fun change(done: String, block: () -> Unit) {
        scope.launch {
            val r = DrawPaintApp.ioScope.async { runCatching(block) }.await()
            r.onSuccess { say(context, done) }.onFailure { say(context, tr("Pengingat gagal disimpan: %1\$s", reasonOf(it)), long = true) }
        }
    }
    fun saved(at: LocalDateTime) {
        val late = !ClassReminders.exactAllowed(context)
        if (Build.VERSION.SDK_INT >= 33 && !CommentAlerts.permitted(context)) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else if (late) say(context, tr("Izin alarm tepat waktu belum aktif, jadi pengingat bisa telat sampai 10 menit."), long = true)
        else say(context, tr("Diingatkan %1\$s", Reminders.whenLabel(at, LocalDate.now())))
    }

    fun picture(pageId: String, area: FloatArray): () -> Bitmap = { PageCache(store).run { try { crop(pageId, 1200) { _, _ -> area } } finally { clear() } } }
    desk.draft?.let { d ->
        ReminderSheet(null, d.text, read = if (d.text != null) null else ({ rec -> read(store, d, rec) }), picture = if (d.text != null) null else picture(d.pageId, d.box), onDismiss = { desk.draft = null }) { text, at, repeat ->
            desk.draft = null
            onSaved()
            scope.launch {
                val r = DrawPaintApp.ioScope.async {
                    runCatching { Reminders.update(file) { all -> Reminders.tidy(all, LocalDateTime.now()) + Reminders.create(text, at, repeat, d.pageId, d.box) }.any { it.at == at } }
                }.await()
                when {
                    r.getOrNull() == true -> saved(at)
                    r.isSuccess -> say(context, tr("Buku ini sudah punya %1\$s pengingat. Hapus yang lama dulu.", Reminders.MAX), long = true)
                    else -> say(context, tr("Pengingat gagal disimpan: %1\$s", reasonOf(r.exceptionOrNull()!!)), long = true)
                }
            }
        }
    }
    desk.open?.let { r ->
        ReminderSheet(r, r.text, read = null, picture = if (r.pageId in nb.pages) picture(r.pageId, floatArrayOf(r.l, r.t, r.r, r.b)) else null, onDismiss = { desk.open = null },
            onDone = { desk.open = null; change(tr("Selesai")) { Reminders.update(file) { all -> all.map { if (it.id == r.id) Reminders.finish(it, LocalDateTime.now()) else it } } } },
            onDelete = { desk.open = null; change(tr("Pengingat dihapus")) { Reminders.update(file) { all -> all.filterNot { it.id == r.id } } } },
        ) { text, at, repeat ->
            desk.open = null
            // Hanya namanya yang diperbaiki: jadwal asal yang berulang tidak ikut bergeser.
            val from = if (at == r.at && repeat == r.repeat) r.from else at
            change(tr("Diingatkan %1\$s", Reminders.whenLabel(at, LocalDate.now()))) { Reminders.put(file, r.copy(text = Reminders.clean(text), at = at, repeat = repeat, from = from)) }
        }
    }
}

private suspend fun read(store: ArtworkStore, d: RemindDraft, rec: HandwritingRecognizer): WhenFound {
    val region: ((Float, Float) -> Boolean)? = d.mask?.let { (mask, w, h) -> { x, y -> val xi = x.toInt(); val yi = y.toInt(); xi in 0 until w && yi in 0 until h && mask[yi * w + xi].toInt() != 0 } }
    val (lines, _) = HandwritingIndex.regionLines(store, d.pageId, rec, region)
    return WhenText.read(lines.map { it.candidates }, LocalDateTime.now())
}

private fun say(context: Context, text: String, long: Boolean = false) = Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

private enum class Picking { DATE, TIME }

/**
 * Isi pengingat: apa, kapan, dan berulang atau tidak. [edited] null = pengingat baru; [read] membaca tulisan tangannya. Yang
 * terbaca hanya usulan, jadi baru disimpan setelah tombolnya ditekan. [picture] = potongan halamannya, untuk dicocokkan.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReminderSheet(
    edited: Reminder?, given: String?, read: (suspend (HandwritingRecognizer) -> WhenFound)?, picture: (() -> Bitmap)?, onDismiss: () -> Unit,
    onDone: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, onSave: (String, LocalDateTime, Repeat) -> Unit,
) {
    val context = LocalContext.current
    val now = remember { LocalDateTime.now().withSecond(0).withNano(0) }
    val typed = remember { if (edited == null && given != null) WhenText.read(given.replace('\n', ' '), now) else null }
    var text by remember { mutableStateOf(edited?.text ?: typed?.text.orEmpty()) }
    var at by remember { mutableStateOf(edited?.at ?: typed?.at) }
    var repeat by remember { mutableStateOf(edited?.repeat ?: typed?.repeat ?: Repeat.NONE) }
    /** Waktunya sudah dipilih sendiri: mengubah tulisannya tidak menggantinya lagi. */
    var chosen by remember { mutableStateOf(edited != null) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    var working by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(read == null) }
    var language by remember { mutableStateOf(InkLanguage.get(context)) }
    /** Semua kemungkinan bacaannya, yang dipakai lebih dulu. */
    var guesses by remember { mutableStateOf(emptyList<String>()) }

    val past = at?.isAfter(LocalDateTime.now()) == false
    val title = if (edited == null) tr("Ingatkan") else tr("Pengingat")
    AppSheet(title, onDismiss, note = if (edited == null) tr("Dari tulisanmu. Periksa dulu sebelum disimpan.") else null, footer = {
        if (edited != null && onDone != null) AppButton(tr("Selesai"), onDone, kind = ButtonKind.SOFT, icon = "check")
        else AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), {
            at?.let { t ->
                // Waktu yang diketik di kalimatnya sudah tersimpan sebagai jadwal, jadi tidak diulang di namanya.
                val f = if (chosen) null else WhenText.read(text, now)
                onSave(f?.takeIf { it.at == t && it.text.isNotBlank() }?.text ?: text, t, repeat)
            }
        }, enabled = text.isNotBlank() && at != null && !past && !working)
    }) {
        if (picture != null) {
            val shown by produceState<Bitmap?>(null) { value = withContext(Dispatchers.IO) { runCatching(picture).getOrNull() } }
            Box(Modifier.fillMaxWidth().height(72.dp).clip(Radii.card).background(ChromeRaised).border(1.dp, ChromeBorder, Radii.card), contentAlignment = Alignment.Center) {
                shown?.let { Image(it.asImageBitmap(), tr("Tulisan aslinya"), Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) }
            }
        }
        if (read != null) {
            val model = rememberRecognizer(language)
            LaunchedEffect(model) {
                if (model is ModelState.Failed) tried = true
                val rec = (model as? ModelState.Ready)?.rec ?: return@LaunchedEffect
                working = true
                val r = runCatching { withContext(Dispatchers.IO) { read(rec) } }
                working = false; tried = true
                r.onSuccess { f ->
                    guesses = (listOf(f.text) + f.others).map { g -> Reminders.clean(g).replaceFirstChar { it.titlecase(I18n.locale) } }.filter { it.isNotEmpty() }.distinct()
                    guesses.firstOrNull()?.let { text = it }
                    if (!chosen) { at = f.at; repeat = f.repeat }
                }.onFailure { if (it is CancellationException) throw it; say(context, tr("Gagal mengenali: %1\$s", reasonOf(it))) }
            }
            ModelStatus(model)
            if (working) Working(tr("Mengenali tulisan…"))
        }
        AppField(text, { v ->
            text = v
            // Diketik sendiri: "besok jam 5" juga dimengerti.
            if (!chosen) WhenText.read(v, now).let { f -> if (f.at != null) { at = f.at; repeat = f.repeat } }
        }, tr("Ingatkan tentang"), max = Reminders.MAX_TEXT, lines = if (text.length > 48) 2 else 1)
        if (guesses.size > 1 && text in guesses) {
            PanelNote(tr("Salah baca? Pilih yang lain:"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                guesses.forEach { g -> if (g != text) Choice(g, false, { text = g }) }
            }
        }
        val t = at
        if (t == null && tried && !working) {
            PanelNote(tr("Tanggal atau jamnya tidak terbaca. Pilih sendiri:"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val tonight = now.with(LocalTime.of(19, 0))
                listOfNotNull(
                    tr("%1\$s jam lagi", 1) to now.plusHours(1),
                    tonight.takeIf { it.isAfter(now.plusHours(1)) }?.let { Reminders.whenLabel(it, now.toLocalDate()) to it },
                    now.plusDays(1).with(WhenText.DAY_START).let { Reminders.whenLabel(it, now.toLocalDate()) to it },
                ).forEach { (label, v) -> Choice(label, false, { at = v; chosen = true }) }
            }
        }
        SettingGroup(null) {
            LinkRow(tr("Tanggal"), { picking = Picking.DATE }, value = t?.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", I18n.locale)) ?: tr("Pilih"), icon = "today")
            RowDivider()
            LinkRow(tr("Jam"), { picking = Picking.TIME }, value = t?.format(DateTimeFormatter.ofPattern(I18n.clock, I18n.locale)) ?: tr("Pilih"), icon = "clock")
        }
        if (past) StatusLine("info", tr("Waktu ini sudah lewat. Pilih waktu lain."), Warning)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Repeat.entries.forEach { r -> Choice(Reminders.repeatLabel(r), repeat == r, { repeat = r }) }
        }
        if (read != null) LanguagePick(language) { language = it }
        if (onDelete != null) AppButton(tr("Hapus pengingat"), onDelete, Modifier.fillMaxWidth(), ButtonKind.TEXT, "delete")
    }
    val base = at ?: now.plusDays(1).with(WhenText.DAY_START)
    when (picking) {
        Picking.DATE -> PickDate(now.toLocalDate(), { picking = null }, base.toLocalDate(), tr("Pilih")) { d -> at = d.atTime(base.toLocalTime()); chosen = true; picking = null }
        Picking.TIME -> TimeSheet(base.hour * 60 + base.minute, { picking = null }, tr("Jam")) { m ->
            // Belum ada tanggalnya: jam yang dipilih berikutnya, hari ini atau besok.
            val clock = LocalTime.of(m / 60, m % 60)
            at = if (at != null) base.with(clock) else now.with(clock).let { if (it.isAfter(now)) it else it.plusDays(1) }
            chosen = true; picking = null
        }
        null -> Unit
    }
}

/** Lingkaran untuk mencentang sesuatu; bidang sentuhnya 48 dp. */
@Composable
internal fun CheckCircle(checked: Boolean, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).toggleable(checked, role = Role.Checkbox) { onClick() }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).background(if (checked) AccentFill else Color.Transparent, CircleShape).border(2.dp, if (checked) AccentFill else ControlBorder, CircleShape), contentAlignment = Alignment.Center) {
            if (checked) Icon(ToolIcons.of("check"), null, Modifier.size(16.dp), tint = OnAccent)
        }
    }
}

/** Satu pengingat di Hari ini: centang untuk menyelesaikan, ketuk untuk membuka tempatnya. [ticked] = baru saja dicentang. */
@Composable
internal fun ReminderRow(nb: Notebook, r: Reminder, now: LocalDateTime, ticked: Boolean, onTick: () -> Unit, onOpen: () -> Unit) {
    val late = !ticked && !r.at.isAfter(now)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(ticked, if (ticked) tr("Batalkan selesai") else tr("Tandai selesai"), onTick)
        Column(Modifier.weight(1f).clip(Radii.button).clickable(role = Role.Button, onClick = onOpen).padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
            Text(if (nb.locked) tr("Pengingat di buku terkunci") else r.text, color = if (ticked) TextSecondary else TextPrimary, fontSize = 14.sp, lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (ticked) TextDecoration.LineThrough else null)
            val again = if (r.repeat == Repeat.NONE) "" else " · " + Reminders.repeatLabel(r.repeat)
            Text(Reminders.whenLabel(r.at, now.toLocalDate()) + again + " · " + nb.name, color = if (late) Warning else TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
