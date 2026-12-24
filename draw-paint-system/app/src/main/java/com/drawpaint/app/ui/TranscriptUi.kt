package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.SpeechTranscriber
import com.drawpaint.app.data.TextMatch
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.data.TranscriptSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                update(rec.id) { it.copy(running = false, error = e.message ?: tr("Transkrip gagal"), version = it.version + 1) }
            }
        }
    }

    fun cancel(recId: String) { jobs.remove(recId)?.cancel() }
}

/**
 * Bagian transkrip di bawah satu rekaman: buat / lanjutkan / batal, teks yang sedang diucapkan saat diputar,
 * dan tombol untuk membuka seluruh transkrip.
 */
@Composable
fun TranscriptSection(
    notebooks: NotebookStore, nb: Notebook, rec: Recording, playback: PlaybackState, recordingNow: Boolean,
    canEdit: Boolean, onPlayAt: (Long) -> Unit, onChanged: () -> Unit, moments: List<Long> = emptyList(),
) {
    val context = LocalContext.current
    val jobs by TranscriptJobs.states.collectAsState()
    val job = jobs[rec.id] ?: TranscriptJobs.State()
    var edits by remember { mutableStateOf(0) }
    val transcript by produceState<Transcript?>(null, rec.id, job.version, job.running, edits) {
        value = withContext(Dispatchers.IO) { Transcript.load(notebooks, nb, rec.id) }
    }
    var asking by remember { mutableStateOf(false) }
    var showing by remember { mutableStateOf(false) }
    val t = transcript

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            job.running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Mentranskrip %1\$s%%", (job.progress * 100).toInt()), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { TranscriptJobs.cancel(rec.id) }) { Text(tr("Batal")) }
                }
                LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth())
            }
            t != null && t.complete -> {
                if (playback.recordingId == rec.id) {
                    t.at(playback.positionMs)?.let { seg ->
                        Text("“${seg.text}”", color = TextPrimary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("📝 Transkrip (%1\$s)", t.segments.size), Modifier.weight(1f)) { showing = true }
                    if (canEdit) ToolButton(tr("Buat ulang")) { asking = true }
                }
            }
            t != null -> {
                val pct = if (rec.durationMs > 0) (t.doneMs * 100 / rec.durationMs).coerceIn(0, 99) else 0
                ToolButton(tr("📝 Lanjutkan transkrip (%1\$s%%)", pct), Modifier.fillMaxWidth(), enabled = !recordingNow && canEdit) { asking = true }
            }
            canEdit -> ToolButton(tr("📝 Buat transkrip"), Modifier.fillMaxWidth(), enabled = !recordingNow && rec.durationMs > 0) { asking = true }
        }
        job.error?.let { Text(it, color = Danger, fontSize = 12.sp) }
    }

    if (asking) {
        TranscribeDialog(replacing = t != null && t.complete, onDismiss = { asking = false }) { language, onDevice ->
            asking = false
            // Buat ulang: transkrip lama dihapus supaya mulai dari awal.
            if (t != null && t.complete) Transcript.file(notebooks, nb, rec.id).delete()
            TranscriptJobs.start(context, notebooks, nb, rec, language, onDevice, onChanged)
        }
    }
    if (showing && t != null) {
        val scope = rememberCoroutineScope()
        TranscriptDialog(
            t, rec.label, rec.startedAt, moments,
            onSave = if (!canEdit || job.running) null else ({ updated ->
                scope.launch {
                    withContext(Dispatchers.IO) { Transcript.save(notebooks, nb, rec.id, updated) }
                    edits++
                    onChanged()
                }
            }),
            onDismiss = { showing = false },
        ) { ms -> showing = false; onPlayAt(ms) }
    }
}

/** Pilih bahasa dan cek apakah pengenal suara di perangkat siap (unduh model bila perlu). */
@Composable
private fun TranscribeDialog(replacing: Boolean, onDismiss: () -> Unit, onStart: (language: String, onDevice: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var language by remember { mutableStateOf(Transcript.LANGUAGE_ID) }
    var check by remember { mutableStateOf(0) }
    val support by produceState<SpeechTranscriber.Support?>(null, language, check) {
        value = null
        value = SpeechTranscriber.support(context, language)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Transkrip rekaman")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Ucapan di rekaman diubah menjadi teks yang bisa dicari dan diketuk untuk memutar dari detik itu. ") +
                    tr("Prosesnya bisa sampai sepanjang rekaman; boleh menutup panel, tapi biarkan aplikasi terbuka."),
                    color = TextSecondary, fontSize = 12.sp)
                if (replacing) Text(tr("Transkrip yang ada, termasuk kalimat yang sudah diperbaiki, akan diganti."), color = Warning, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("Indonesia"), Modifier.weight(1f), selected = language == Transcript.LANGUAGE_ID) { language = Transcript.LANGUAGE_ID }
                    ToolButton("English", Modifier.weight(1f), selected = language == Transcript.LANGUAGE_EN) { language = Transcript.LANGUAGE_EN }
                }
                when (val s = support) {
                    null -> Text(tr("Memeriksa pengenal suara…"), color = TextSecondary, fontSize = 12.sp)
                    SpeechTranscriber.Support.OnDevice -> Text(tr("Siap. Dikenali di perangkat, tanpa internet."), color = Success, fontSize = 12.sp)
                    SpeechTranscriber.Support.Online -> Text(tr("Model di perangkat tidak tersedia, jadi memakai pengenal online: butuh internet, dan audio dikirim ke layanan pengenal suara Google."),
                        color = Warning, fontSize = 12.sp)
                    SpeechTranscriber.Support.Downloading -> {
                        Text(tr("Model bahasa sedang diunduh. Tunggu sebentar, lalu periksa lagi."), color = Warning, fontSize = 12.sp)
                        ToolButton(tr("Periksa lagi")) { check++ }
                    }
                    SpeechTranscriber.Support.NeedsDownload -> {
                        Text(tr("Model bahasa perlu diunduh sekali (butuh internet), setelah itu transkrip berjalan tanpa internet."), color = Warning, fontSize = 12.sp)
                        ToolButton(tr("Unduh model bahasa")) { scope.launch { runCatching { SpeechTranscriber.download(context, language) }; check++ } }
                    }
                    is SpeechTranscriber.Support.Unsupported -> Text(s.message, color = Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            val s = support
            TextButton(
                enabled = s == SpeechTranscriber.Support.OnDevice || s == SpeechTranscriber.Support.Online,
                onClick = { onStart(language, s == SpeechTranscriber.Support.OnDevice) },
            ) { Text(tr("Mulai")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

/**
 * Seluruh transkrip: cari kata, ketuk kalimat untuk memutar dari situ. Bila [onSave] ada, tiap kalimat bisa
 * diperbaiki atau dihapus (pengenal suara sering salah dengar istilah kuliah).
 */
@Composable
private fun TranscriptDialog(original: Transcript, title: String, startedAt: Long, moments: List<Long>, onSave: ((Transcript) -> Unit)?, onDismiss: () -> Unit, onPlayAt: (Long) -> Unit) {
    val context = LocalContext.current
    var t by remember { mutableStateOf(original) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Int?>(null) }
    val starred = remember(t, moments) { com.drawpaint.app.data.Moments.segments(t.segments, moments) }
    var onlyStarred by remember { mutableStateOf(false) }
    val found = if (query.trim().length >= 2) TranscriptSearch.matches(t, query).toHashSet() else null
    // Indeks asli dipakai supaya dua kalimat yang isinya sama tidak tertukar saat diubah.
    val shown = t.segments.withIndex().filter { (i, seg) -> (found == null || seg in found) && (!onlyStarred || i in starred) }
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Transkrip · %1\$s", title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it.take(80) }, singleLine = true, label = { Text(tr("Cari di transkrip")) }, modifier = Modifier.fillMaxWidth())
                if (starred.isNotEmpty()) SwitchRow(tr("★ Bagian penting saja (%1\$s)", starred.size), onlyStarred) { onlyStarred = it }
                if (t.segments.isEmpty()) Text(tr("Tidak ada ucapan yang dikenali di rekaman ini."), color = TextSecondary, fontSize = 13.sp)
                else if (shown.isEmpty()) Text(tr("Tidak ditemukan."), color = TextSecondary, fontSize = 13.sp)
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    shown.forEach { (i, seg) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPlayAt(maxOf(0L, seg.startMs - 500)) }
                                .background(Color.Transparent).padding(horizontal = 6.dp, vertical = 6.dp),
                        ) {
                            Text(formatMs(seg.startMs), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(52.dp))
                            Text((if (i in starred) "★ " else "") + if (query.isBlank()) seg.text else TextMatch.snippet(seg.text), color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (onSave != null) TextButton(onClick = { editing = i }) { Text(tr("Ubah"), fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
        dismissButton = {
            TextButton(onClick = {
                runCatching {
                    val recorded = if (startedAt > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT,
                        com.drawpaint.app.I18n.locale).format(java.util.Date(startedAt)) else null
                    val file = com.drawpaint.app.data.Exporter.exportFile(context, tr("Transkrip %1\$s", title), "txt")
                    file.writeText(t.toText(title, recorded, starred))
                    context.startActivity(com.drawpaint.app.data.Exporter.shareFile(context, file, "text/plain"))
                }.onFailure { android.widget.Toast.makeText(context, tr("Gagal membagikan: %1\$s", it.message), android.widget.Toast.LENGTH_SHORT).show() }
            }) { Text(tr("Bagikan TXT")) }
        },
    )
    val index = editing
    if (index != null && onSave != null && index in t.segments.indices) {
        var text by remember(index) { mutableStateOf(t.segments[index].text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr("Perbaiki kalimat · %1\$s", formatMs(t.segments[index].startMs))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(text, { text = it.take(Transcript.MAX_TEXT) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Text(tr("Kosongkan untuk menghapus kalimat ini."), color = TextSecondary, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    t = t.edit(index, text, System.currentTimeMillis())
                    onSave(t)
                }) { Text(tr("Simpan")) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr("Batal")) } },
        )
    }
}
