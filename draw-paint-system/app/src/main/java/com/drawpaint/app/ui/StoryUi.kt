package com.drawpaint.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Story
import com.drawpaint.app.data.StoryMaker
import com.drawpaint.app.data.audioDurationMs
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.Stories
import com.drawpaint.app.data.cloud.StoryLink
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Permintaan membuat halaman bercerita; [recording] = dari kartu rekaman ini, null = dari menu Bagikan. */
internal class StoryAsk(val recording: String? = null)

/** Rekaman yang bisa diceritakan: suaranya ada di perangkat ini dan ada yang ditulis selama merekam. */
private class Voice(val rec: Recording, val file: File, val length: Long, val marks: List<AudioMark>, val pages: List<String>)

/**
 * Halaman bercerita: link ke halaman yang menulis dirinya sendiri lagi di browser, bersama suara penulisnya. Yang membukanya
 * tidak perlu akun, jadi sebelum link dibuat selalu disebutkan apa saja yang terlihat dan terdengar.
 */
@Composable
internal fun StorySheet(ask: StoryAsk, cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, pageId: String, /** Rekaman yang belum selesai. */ live: String?, shared: Boolean, onNeedAccount: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by cloud.account.user.collectAsState()
    val stories = remember { Stories(cloud.api) }
    val task = rememberCloudTask()
    var voices by remember { mutableStateOf<List<Voice>?>(null) }
    var voice by remember { mutableStateOf<Voice?>(null) }
    var whole by remember { mutableStateOf(ask.recording != null) }
    var days by remember { mutableIntStateOf(7) }
    var title by remember { mutableStateOf(nb.name.take(TITLE)) }
    /** Cerita menurut pilihan sekarang; Result.success(null) = tidak ada tulisan yang bisa diputar. */
    var plan by remember { mutableStateOf<Result<Story.Plan?>?>(null) }
    var made by remember { mutableStateOf<StoryLink?>(null) }
    var active by remember { mutableStateOf<List<StoryLink>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    var supported by remember { mutableStateOf(true) }
    var work by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(nb.id) {
        val found = withContext(Dispatchers.IO) {
            val marks = notebooks.marks(nb).filter { it.pageId in nb.pages }.groupBy { it.recordingId }
            nb.recordings.filter { it.id != live }.asReversed().mapNotNull { r ->
                val mine = marks[r.id] ?: return@mapNotNull null
                val f = notebooks.audioFile(nb, r.id)
                val length = r.durationMs.takeIf { it > 0 && f.length() > 0 } ?: audioDurationMs(f)
                if (length <= 0) null else Voice(r, f, length, mine, Story.pagesOf(mine))
            }
        }
        voice = if (ask.recording != null) found.firstOrNull { it.rec.id == ask.recording } else found.firstOrNull { pageId in it.pages }
        voices = found
    }
    LaunchedEffect(user?.id, version) {
        if (user == null) return@LaunchedEffect
        try { supported = stories.limit() != null; if (supported) active = stories.list() } catch (e: CancellationException) { throw e } catch (e: Exception) { task.error = cloudError(e) }
    }
    val v = voice
    val here = v == null || pageId in v.pages
    val all = !here || whole
    LaunchedEffect(voices, v, all) {
        if (voices == null) return@LaunchedEffect
        plan = null; made = null
        plan = withContext(Dispatchers.IO) {
            runCatching {
                if (v != null) Story.spoken(v.marks, v.length, pageId.takeIf { !all }, nb.pages) { StoryMaker.strokes(store, it) }
                else Story.silent(if (all) nb.pages else listOf(pageId)) { StoryMaker.strokes(store, it) }
            }
        }
    }

    val ready = plan?.getOrNull()
    fun create() {
        val p = ready ?: return
        task.error = null
        work = tr("Menyiapkan halaman…") to 0f
        job = scope.launch {
            try { made = stories.create(context, store, p, v?.file, title.trim().ifEmpty { tr("Buku catatan") }, days) { text, part -> work = text to part }; version++ }
            catch (e: CancellationException) { throw e } catch (e: Exception) { task.error = cloudError(e) }
            finally { work = null }
        }
    }
    work?.let { (text, part) -> WorkSheet(tr("Membuat link"), text, part) { job?.cancel(); work = null }; return }

    val link = made
    AppSheet(tr("Halaman bercerita"), onDismiss, width = 560.dp, note = tr("Tulisanmu muncul lagi goresan demi goresan di browser, bersama suaramu."), footer = if (user == null || link != null) null else ({
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Buat link"), { create() }, icon = "link", enabled = supported && ready != null && task.busy == null)
    })) {
        if (user == null) { NeedAccount(tr("Halamannya disimpan di server supaya bisa dibuka temanmu, dan hanya kamu yang bisa mencabutnya."), onNeedAccount); return@AppSheet }
        if (!supported) StatusLine("warning", tr("Server ini belum mendukung halaman bercerita."), Danger)
        if (link != null) Ready(context, link) { made = null }
        else {
            SettingGroup(null) {
                FieldRow(tr("Suara")) {
                    val list = voices.orEmpty()
                    if (list.size > FEW) DropPick(tr("Rekaman"), list.map { it to it.rec.label } + (null to tr("Tanpa suara")), v, Modifier.fillMaxWidth()) { voice = it }
                    else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        list.forEach { x -> PickRow(x.rec.label, v === x, { voice = x }, icon = "record", note = tr("%1\$s, ditulis di %2\$s halaman", formatMs(x.length), x.pages.size)) }
                        PickRow(tr("Tanpa suara"), voices != null && v == null, { voice = null }, icon = "pen", note = tr("Tulisannya muncul berurutan dengan cepat."))
                    }
                }
                val count = minOf(v?.pages?.size ?: nb.pages.size, Story.MAX_PAGES)
                if (count > 1 || !here) {
                    RowDivider()
                    FieldRow(tr("Halaman"), note = if ((v?.pages?.size ?: nb.pages.size) > Story.MAX_PAGES && all) tr("Paling banyak %1\$s halaman, jadi yang diambil %1\$s halaman pertama.", Story.MAX_PAGES) else null) {
                        if (here) Segmented(listOf(false to tr("Halaman ini"), true to if (v == null) tr("Seluruh buku") else tr("Semua (%1\$s)", count)), all, { whole = it }, Modifier.fillMaxWidth())
                        else Text(tr("Semua halaman yang ditulis selama rekaman ini (%1\$s)", count), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
                RowDivider()
                FieldRow(tr("Berlaku"), value = ready?.let { tr("Lamanya %1\$s", formatMs(it.length)) }) { Segmented(listOf(1 to tr("1 hari"), 7 to tr("7 hari"), 30 to tr("30 hari")), days, { days = it }, Modifier.fillMaxWidth()) }
            }
            AppField(title, { title = it }, tr("Judul yang terlihat"), max = TITLE)
            plan?.let { p ->
                if (p.isFailure) StatusLine("warning", tr("Halamannya tidak bisa dibaca."), Danger)
                else if (p.getOrNull() == null) StatusLine("warning", if (v != null) tr("Tulisan yang dibuat selama rekaman ini sudah tidak ada di halamannya.") else tr("Belum ada tulisan pena di sini. Teks ketikan dan gambar saja tidak bisa diputar."), Danger)
            }
            Column(Modifier.fillMaxWidth().clip(Radii.card).border(1.dp, ChromeBorder, Radii.card)) {
                InfoLine("eye", tr("Siapa pun yang punya link bisa membukanya"), listOfNotNull(
                    if (v != null) tr("Tanpa akun, mereka bisa melihat tulisannya, mendengar suaranya, dan melihat namamu (%1\$s).", user?.name.orEmpty()) else tr("Tanpa akun, mereka bisa melihat tulisannya dan namamu (%1\$s).", user?.name.orEmpty()),
                    if (shared) tr("Ini buku bersama: pastikan temanmu setuju.") else null,
                ).joinToString(" "))
            }
        }
        TaskStatus(task)
        if (active.isNotEmpty()) SettingGroup(tr("Link yang masih berlaku")) {
            active.forEachIndexed { i, s ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(formatMs(s.lengthMs), if (s.voice) tr("dengan suara") else tr("tanpa suara"), tr("sampai %1\$s", dayOf(s.expiresAt))).joinToString(" · "), color = TextSecondary, fontSize = 12.sp)
                    }
                    Box {
                        var open by remember { mutableStateOf(false) }
                        IconBtn("dots", tr("Menu %1\$s", s.title), { open = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                        IconMenu(open, listOf(
                            ShelfOption("eye", tr("Lihat")) { openLink(context, s.url) },
                            ShelfOption("copy", tr("Salin link")) { copyLink(context, s.url) },
                            ShelfOption("share", tr("Kirim")) { send(context, s) },
                            ShelfOption("close", tr("Cabut link"), danger = true) { task.run(tr("Mencabut link…")) { stories.revoke(s.id); if (made?.id == s.id) made = null; version++ } },
                        )) { open = false }
                    }
                }
            }
        }
    }
}

/** Link yang baru jadi. */
@Composable
private fun Ready(context: Context, s: StoryLink, onAgain: () -> Unit) {
    StatusLine("check", tr("Link siap dikirim. Berlaku sampai %1\$s.", dayOf(s.expiresAt)), Success)
    SelectionContainer { Text(s.url, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().clip(Radii.small).background(ChromeRaised).padding(12.dp)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton(tr("Kirim"), { send(context, s) }, Modifier.weight(1f), icon = "share")
        AppButton(tr("Salin"), { copyLink(context, s.url) }, Modifier.weight(1f), ButtonKind.OUTLINE, icon = "copy")
        AppButton(tr("Lihat"), { openLink(context, s.url) }, Modifier.weight(1f), ButtonKind.OUTLINE, icon = "eye")
    }
    AppButton(tr("Buat link lain"), onAgain, kind = ButtonKind.TEXT)
}

private fun send(context: Context, s: StoryLink) = shareText(context, "${s.title}: ${s.url}", tr("Halaman bercerita"))

private fun openLink(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { cloudToast(context, tr("Tidak ada browser di perangkat ini")) }
}

/** Sama dengan batas server. */
private const val TITLE = 120
/** Lebih dari ini rekamannya dipilih dari menu. */
private const val FEW = 3
