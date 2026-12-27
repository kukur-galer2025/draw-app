package com.drawpaint.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.SpeechTranscriber
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.data.TranscriptSearch
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast
import com.drawpaint.app.I18n
import java.text.DateFormat
import java.util.Date

/**
 * Transkrip yang sedang dibuat, per id rekaman. Berjalan di scope aplikasi, jadi panel boleh ditutup;
 * hasil sementara tersimpan tiap potongan, jadi bisa dilanjutkan kalau terputus.
 */
object TranscriptJobs {
    data class State(val progress: Float = 0f, val running: Boolean = false, val error: String? = null, val version: Int = 0)

    private val _states = MutableStateFlow<Map<String, State>>(emptyMap())
    val states: StateFlow<Map<String, State>> = _states
    private val jobs = HashMap<String, Job>()

    private fun update(id: String, f: (State) -> State) {
        _states.value = _states.value + (id to f(_states.value[id] ?: State()))
    }

    fun start(context: Context, notebooks: NotebookStore, nb: Notebook, rec: Recording, language: String, onDevice: Boolean, onDone: () -> Unit) {
        if (jobs[rec.id]?.isActive == true) return
        val app = context.applicationContext
        update(rec.id) { it.copy(running = true, error = null) }
        jobs[rec.id] = DrawPaintApp.ioScope.launch {
            try {
                SpeechTranscriber.transcribe(app, notebooks, nb, rec, language, onDevice) { p -> update(rec.id) { it.copy(progress = p) } }
                update(rec.id) { it.copy(running = false, progress = 1f, version = it.version + 1) }
                withContext(Dispatchers.Main) { onDone() }
            } catch (e: CancellationException) {
                update(rec.id) { it.copy(running = false, version = it.version + 1) }
            } catch (e: Exception) {
                update(rec.id) { it.copy(running = false, error = reasonOf(e), version = it.version + 1) }
            }
        }
    }

    fun cancel(recId: String) { jobs.remove(recId)?.cancel() }
}

/**
 * Transkrip di bawah satu rekaman: buat, lanjutkan, atau batal; kalimat yang sedang diucapkan saat diputar;
 * dan seluruh transkripnya.
 */
@Composable
internal fun TranscriptSection(
    notebooks: NotebookStore, nb: Notebook, rec: Recording, playback: PlaybackState,
    canEdit: Boolean, onPlayAt: (Long) -> Unit, onChanged: () -> Unit, moments: List<Long>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val jobs by TranscriptJobs.states.collectAsState()
    val job = jobs[rec.id] ?: TranscriptJobs.State()
    var edits by remember { mutableStateOf(0) }
    val transcript by produceState<Transcript?>(null, rec.id, job.version, job.running, edits) {
        value = withContext(Dispatchers.IO) { Transcript.load(notebooks, nb, rec.id) }
    }
    var asking by remember { mutableStateOf(false) }
    var showing by remember { mutableStateOf(false) }
    val t = transcript

    // Sejajar dengan nama rekamannya, di sebelah tombol putar.
    val under = Modifier.padding(start = 44.dp)
    Column {
        when {
            job.running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Membuat transkrip, %1\$s%%", (job.progress * 100).toInt()), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    AppButton(tr("Batal"), { TranscriptJobs.cancel(rec.id) }, kind = ButtonKind.TEXT, height = 40.dp)
                }
                LinearProgressIndicator({ job.progress }, Modifier.fillMaxWidth(), color = AccentFill, trackColor = ChromeBorder)
            }
            t != null && t.complete -> {
                if (playback.recordingId == rec.id) t.at(playback.positionMs)?.let { seg ->
                    Text("“${seg.text}”", color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 56.dp, bottom = 4.dp))
                }
                AppButton(tr("Transkrip, %1\$s kalimat", t.segments.size), { showing = true }, under, ButtonKind.TEXT, "text", height = 40.dp)
            }
            t != null -> {
                val pct = if (rec.durationMs > 0) (t.doneMs * 100 / rec.durationMs).coerceIn(0, 99) else 0
                AppButton(tr("Lanjutkan transkrip, %1\$s%%", pct), { asking = true }, under, ButtonKind.TEXT, "text", enabled = canEdit, height = 40.dp)
            }
            canEdit && rec.durationMs > 0 -> AppButton(tr("Buat transkrip"), { asking = true }, under, ButtonKind.TEXT, "text", height = 40.dp)
        }
        job.error?.let { Text(it, color = Danger, fontSize = 13.sp, lineHeight = 18.sp) }
    }

    if (asking) TranscribeSheet(replacing = t != null && t.complete, onDismiss = { asking = false }) { language, onDevice ->
        asking = false
        // Buat ulang: transkrip lama dihapus supaya mulai dari awal.
        if (t != null && t.complete) Transcript.file(notebooks, nb, rec.id).delete()
        TranscriptJobs.start(context, notebooks, nb, rec, language, onDevice, onChanged)
    }
    if (showing && t != null) TranscriptSheet(
        t, rec.label, rec.startedAt, moments,
        onSave = if (!canEdit || job.running) null else ({ updated ->
            scope.launch {
                withContext(Dispatchers.IO) { Transcript.save(notebooks, nb, rec.id, updated) }
                edits++
                onChanged()
            }
        }),
        onRedo = if (canEdit && !job.running) ({ showing = false; asking = true }) else null,
        onDismiss = { showing = false },
    ) { ms -> showing = false; onPlayAt(ms) }
}

/** Pilih bahasa, dan pastikan pengenal suara di perangkat siap (unduh modelnya bila perlu). */
@Composable
private fun TranscribeSheet(replacing: Boolean, onDismiss: () -> Unit, onStart: (language: String, onDevice: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var language by remember { mutableStateOf(Transcript.LANGUAGE_ID) }
    var check by remember { mutableStateOf(0) }
    val support by produceState<SpeechTranscriber.Support?>(null, language, check) {
        value = null
        value = SpeechTranscriber.support(context, language)
    }
    // Audio hanya keluar dari perangkat setelah disetujui, untuk tiap transkrip.
    var sendAudio by remember(language) { mutableStateOf(false) }
    val s = support
    AppSheet(tr("Buat transkrip"), onDismiss, width = 480.dp, note = tr("Ucapan di rekaman menjadi teks yang bisa dicari."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Mulai"), { onStart(language, s == SpeechTranscriber.Support.OnDevice) }, enabled = s == SpeechTranscriber.Support.OnDevice || (s == SpeechTranscriber.Support.Online && sendAudio))
    }) {
        if (replacing) StatusLine("warning", tr("Transkrip yang ada, termasuk kalimat yang sudah diperbaiki, akan diganti."), Warning)
        Text(tr("Bahasa yang diucapkan"), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Segmented(listOf(Transcript.LANGUAGE_ID to tr("Indonesia"), Transcript.LANGUAGE_EN to "English"), language, { language = it }, Modifier.fillMaxWidth())
        when (s) {
            null -> StatusLine("info", tr("Memeriksa pengenal suara…"), TextSecondary)
            SpeechTranscriber.Support.OnDevice -> StatusLine("shield", tr("Dikenali di perangkat ini, tanpa internet."), Success)
            SpeechTranscriber.Support.Online -> SettingGroup(null) {
                ToggleRow(tr("Kirim audio ke pengenal suara Google"), sendAudio, { sendAudio = it }, tr("Bahasa ini belum bisa dikenali di perangkat. Nyalakan hanya jika kamu setuju rekaman ini dikirim lewat internet."), "cloud")
            }
            SpeechTranscriber.Support.Downloading -> {
                StatusLine("import", tr("Model bahasa sedang diunduh. Tunggu sebentar, lalu periksa lagi."), Warning)
                AppButton(tr("Periksa lagi"), { check++ }, kind = ButtonKind.OUTLINE, height = 44.dp)
            }
            SpeechTranscriber.Support.NeedsDownload -> {
                StatusLine("import", tr("Model bahasanya perlu diunduh sekali. Setelah itu transkrip berjalan tanpa internet."), Warning)
                AppButton(tr("Unduh model bahasa"), { scope.launch { runCatching { SpeechTranscriber.download(context, language) }; check++ } }, kind = ButtonKind.OUTLINE, height = 44.dp)
            }
            is SpeechTranscriber.Support.Unsupported -> StatusLine("warning", s.message, Danger)
        }
        PanelNote(tr("Lamanya bisa sepanjang rekamannya. Panel boleh ditutup, tapi biarkan aplikasi terbuka."))
    }
}

/** Keterangan keadaan dengan ikon; warnanya bukan satu-satunya penanda. */
@Composable
internal fun StatusLine(icon: String, text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(Radii.button).background(ChromeRaised).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = color)
        Text(text, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
    }
}

/**
 * Seluruh transkrip: cari kata, ketuk kalimat untuk memutar dari situ. Bila [onSave] ada, tiap kalimat bisa
 * diperbaiki atau dihapus, karena pengenal suara sering salah dengar nama dan istilah.
 */
@Composable
private fun TranscriptSheet(original: Transcript, title: String, startedAt: Long, moments: List<Long>, onSave: ((Transcript) -> Unit)?, onRedo: (() -> Unit)?, onDismiss: () -> Unit, onPlayAt: (Long) -> Unit) {
    val context = LocalContext.current
    var t by remember { mutableStateOf(original) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Int?>(null) }
    val starred = remember(t, moments) { Moments.segments(t.segments, moments) }
    var onlyStarred by remember { mutableStateOf(false) }
    // Indeks asli dipakai supaya dua kalimat yang isinya sama tidak tertukar saat diubah.
    val shown = remember(t, query, onlyStarred, starred) {
        val found = if (query.trim().length >= 2) TranscriptSearch.matches(t, query).toHashSet() else null
        t.segments.withIndex().filter { (i, seg) -> (found == null || seg in found) && (!onlyStarred || i in starred) }
    }
    AppSheet(tr("Transkrip"), onDismiss, width = 640.dp, scroll = false, note = title, footer = {
        if (onRedo != null) AppButton(tr("Buat ulang"), onRedo, kind = ButtonKind.TEXT)
        Box(Modifier.weight(1f))
        AppButton(tr("Bagikan teks"), {
            runCatching {
                val recorded = if (startedAt > 0) DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, I18n.locale).format(Date(startedAt)) else null
                val file = Exporter.exportFile(context, tr("Transkrip %1\$s", title), "txt")
                file.writeText(t.toText(title, recorded, starred))
                context.startActivity(Exporter.shareFile(context, file, "text/plain"))
            }.onFailure { Toast.makeText(context, tr("Gagal membagikan: %1\$s", reasonOf(it)), Toast.LENGTH_SHORT).show() }
        }, kind = ButtonKind.OUTLINE, icon = "share", enabled = t.segments.isNotEmpty())
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchField(query, { query = it.take(80) }, tr("Cari di transkrip"), Modifier.weight(1f))
            if (starred.isNotEmpty()) IconBtn(if (onlyStarred) "star_fill" else "star", tr("Hanya bagian penting"), { onlyStarred = !onlyStarred }, selected = onlyStarred)
        }
        if (t.segments.isEmpty()) Text(tr("Tidak ada ucapan yang dikenali di rekaman ini."), color = TextSecondary, fontSize = 14.sp)
        else if (shown.isEmpty()) Text(tr("Tidak ditemukan."), color = TextSecondary, fontSize = 14.sp)
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(shown, key = { it.index }) { (i, seg) ->
                Row(Modifier.fillMaxWidth().clip(Radii.small).clickable { onPlayAt(maxOf(0L, seg.startMs - 500)) }.heightIn(min = 48.dp).padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)) {
                    Text(formatMs(seg.startMs), color = AccentStrong, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp).padding(top = 6.dp))
                    if (i in starred) Icon(ToolIcons.of("star_fill"), tr("Bagian penting"), Modifier.padding(top = 8.dp, end = 6.dp).size(16.dp), tint = Favorite)
                    Text(marked(seg.text, query.trim()), color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
                    if (onSave != null) IconBtn("rename", tr("Perbaiki kalimat"), { editing = i }, size = 40.dp, iconSize = 18.dp, tint = TextSecondary)
                }
            }
        }
    }
    val index = editing
    if (index != null && onSave != null && index in t.segments.indices) {
        var text by remember(index) { mutableStateOf(t.segments[index].text) }
        fun done(v: String) { editing = null; t = t.edit(index, v, System.currentTimeMillis()); onSave(t) }
        AppSheet(tr("Perbaiki kalimat"), { editing = null }, width = 480.dp, note = formatMs(t.segments[index].startMs), footer = {
            AppButton(tr("Hapus kalimat"), { done("") }, kind = ButtonKind.TEXT)
            Box(Modifier.weight(1f))
            AppButton(tr("Simpan"), { done(text) }, enabled = text.isNotBlank())
        }) { AppField(text, { text = it }, tr("Kalimat"), Modifier.fillMaxWidth(), max = Transcript.MAX_TEXT, focus = true, lines = 3) }
    }
}

/** [text] dengan semua [query] disorot. */
@Composable
private fun marked(text: String, query: String) = buildAnnotatedString {
    var from = 0
    while (query.length >= 2) {
        val at = text.indexOf(query, from, ignoreCase = true)
        if (at < 0) break
        append(text.substring(from, at))
        withStyle(SpanStyle(background = AccentSelected, color = AccentStrong, fontWeight = FontWeight.SemiBold)) { append(text.substring(at, at + query.length)) }
        from = at + query.length
    }
    append(text.substring(from))
}
