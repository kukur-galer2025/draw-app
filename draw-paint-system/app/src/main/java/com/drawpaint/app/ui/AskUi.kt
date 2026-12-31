package com.drawpaint.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AskNotes
import com.drawpaint.app.data.InkLanguage
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PictureReader
import com.drawpaint.app.data.TextMatch
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.NoteAi
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Satu permintaan ke AI yang sedang berjalan: kemajuannya, dan alasannya kalau gagal. */
@Stable
internal class AiCall(private val scope: CoroutineScope, private val cloud: Cloud) {
    var progress by mutableStateOf<String?>(null)
        private set
    var trouble by mutableStateOf<String?>(null)
    private var job: Job? = null

    fun cancel() { job?.cancel() }

    /** Pekerjaan di perangkat, tanpa mengirim apa pun. */
    fun local(first: String, work: suspend (say: (String) -> Unit) -> Unit) {
        trouble = null; progress = first
        job = scope.launch {
            try { work { progress = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = reasonOf(e) } finally { progress = null }
        }
    }

    /**
     * Kirim [work], kalau server masih memakai layanan yang disetujui pengguna [me] di [agreed]. Layanan yang dipakai server bisa
     * bertambah: kalau begitu persetujuannya ditanyakan lagi sebelum ada yang dikirim. [can] = server mendukung fitur ini.
     */
    fun send(me: Long, agreed: String, can: (NoteAi.Offer) -> Boolean = { true }, work: suspend (say: (String) -> Unit) -> Unit) {
        trouble = null; progress = tr("Menghubungi server…")
        job = scope.launch {
            try {
                cloud.checkAi(again = true)
                val now = cloud.ai.value?.second
                if (now == null || !can(now)) trouble = tr("Fitur AI belum aktif di server ini.")
                else if (now.consent(me) == agreed) work { progress = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Jatah harian juga berstatus 429, tapi menunggu sebentar tidak menolong.
                trouble = if (e is ApiException && e.code?.startsWith("ai_") == true) e.message else cloudError(e)
            } finally {
                progress = null
            }
        }
    }
}

@Composable
internal fun rememberAiCall(cloud: Cloud): AiCall {
    val scope = rememberCoroutineScope()
    return remember(cloud) { AiCall(scope, cloud) }
}

@Composable
internal fun Trouble(text: String?) { if (text != null) Text(text, color = Danger, fontSize = 14.sp, lineHeight = 20.sp) }

// ================================================================ tanya catatanku

/** Pertanyaan dan jawabannya. Disimpan pemanggil, supaya jawabannya masih ada setelah halaman sumbernya dibuka. */
@Stable
internal class AskState {
    var question by mutableStateOf("")
    var everywhere by mutableStateOf(false)
    /** Null = belum dicari. */
    var found by mutableStateOf<List<AskNotes.Found>?>(null)
    var picked by mutableStateOf<Set<String>>(emptySet())
    /** Kata kunci dari AI sudah pernah diminta untuk pertanyaan ini. */
    var widened by mutableStateOf(false)
    var answer by mutableStateOf<Answered?>(null)

    class Answered(val reply: NoteAi.Reply, val sent: List<AskNotes.Found>)

    fun again() { found = null; picked = emptySet(); widened = false; answer = null }
}

/**
 * Bertanya kepada catatan sendiri. Halamannya dicari dulu di perangkat; pengguna melihat dan bisa membuang yang akan dikirim
 * sebelum ada yang berangkat. [here] = buku yang sedang terbuka, [books] = semua buku yang tidak terkunci.
 */
@Composable
internal fun AskSheet(
    offer: NoteAi.Offer, cloud: Cloud, settings: AppSettings, store: ArtworkStore, state: AskState, here: Notebook?, books: () -> List<Notebook>,
    onDismiss: () -> Unit, onOpen: (AskNotes.Found) -> Unit,
) {
    val context = LocalContext.current
    val me = cloud.account.user.collectAsState().value?.id ?: return
    var agreed by remember { mutableStateOf(settings.aiConsent) }
    if (agreed != offer.consent(me)) {
        AiConsent(offer, cloud, onDismiss) { agreed = offer.consent(me); settings.aiConsent = agreed }
        return
    }
    val call = rememberAiCall(cloud)
    val model by rememberUpdatedState(rememberRecognizer(remember { InkLanguage.get(context) }))
    val reader = remember { PictureReader() }
    DisposableEffect(reader) { onDispose { reader.close() } }

    /** Cari halamannya di perangkat, dengan kata dari pertanyaannya dan [more]. */
    suspend fun look(more: List<String>, say: (String) -> Unit) {
        say(tr("Mencari di catatanmu…"))
        // Tanpa model tulisan tangan yang lain tetap dicari.
        val rec = (snapshotFlow { model }.first { it is ModelState.Ready || it is ModelState.Failed } as? ModelState.Ready)?.rec
        val one = here.takeIf { !state.everywhere }
        withContext(Dispatchers.IO) {
            val pages = AskNotes.read(store, if (one != null) listOf(one) else books(), rec, reader) { done, total -> say(tr("Membaca halaman %1\$s dari %2\$s (sekali saja)", done, total)) }
            val ranked = AskNotes.rank(pages, (AskNotes.words(state.question) + more.flatMap(AskNotes::words)).distinct())
            // Buku yang tipis bisa dikirim seluruhnya walaupun tidak ada kata yang sama.
            val whole = ranked.isEmpty() && one != null && pages.size <= offer.maxPages
            val found = if (whole) pages.map { AskNotes.Found(it, 0.0, null) } else ranked.take(offer.maxPages)
            state.picked = if (whole) found.mapTo(HashSet()) { it.page.id } else AskNotes.picked(found)
            state.found = found
        }
    }
    fun widen() = call.send(me, agreed, { it.ask }) { say ->
        say(tr("AI mencarikan kata lain…"))
        val terms = NoteAi.terms(cloud.api, state.question)
        state.widened = true
        look(terms, say)
    }

    call.progress?.let { WorkSheet(tr("Tanya catatanku"), it, null) { call.cancel() }; return }
    val found = state.found
    val answer = state.answer
    val place: (AskNotes.Page) -> String = { p -> tr("Halaman %1\$s", p.index + 1).let { if (here?.id == p.notebook.id) it else p.notebook.name + " · " + it } }
    when {
        answer != null -> AppSheet(state.question, onDismiss, width = 600.dp, footer = {
            AppButton(tr("Pertanyaan baru"), { state.question = ""; state.again() }, kind = ButtonKind.TEXT)
            if (answer.reply.found) AppButton(tr("Salin"), { copyPlain(context, answer.reply.answer) }, kind = ButtonKind.SOFT, icon = "copy")
            else AppButton(tr("Pilih halaman lain"), { state.answer = null }, kind = ButtonKind.SOFT)
        }) {
            if (answer.reply.found) {
                SelectionContainer { Text(answer.reply.answer, color = TextPrimary, fontSize = 16.sp, lineHeight = 24.sp) }
                val from = answer.reply.pages.mapNotNull(answer.sent::getOrNull)
                if (from.isNotEmpty()) SettingGroup(tr("Diambil dari")) {
                    from.forEachIndexed { i, p -> if (i > 0) RowDivider(); LinkRow(place(p.page), { onOpen(p) }, icon = "pages") }
                }
                PanelNote(tr("Dijawab %1\$s dari halaman yang kamu kirim. AI bisa salah, jadi cek halamannya.", answer.reply.by))
            } else PanelNote(tr("Jawabannya tidak ada di halaman yang dikirim. Coba centang halaman lain, atau tulis pertanyaannya dengan kata yang kamu pakai di catatan."))
        }
        found == null -> AppSheet(tr("Tanya catatanku"), onDismiss, width = 560.dp, footer = {
            AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
            AppButton(tr("Cari halamannya"), { call.local(tr("Mencari di catatanmu…")) { look(emptyList(), it) } }, icon = "search", enabled = state.question.isNotBlank())
        }) {
            AppField(state.question, { state.question = it }, tr("Apa yang mau kamu tahu?"), placeholder = tr("Contoh: apa rumus yang kemarin?"), max = NoteAi.MAX_QUESTION, focus = true, lines = 3)
            if (here != null) Segmented(listOf(false to tr("Buku ini"), true to tr("Semua buku")), state.everywhere, { state.everywhere = it }, Modifier.fillMaxWidth())
            PanelNote(tr("Halamannya dicari di perangkat ini dulu. Kamu melihat mana yang akan dikirim sebelum AI menjawab. Buku terkunci tidak ikut dicari."))
            Trouble(call.trouble)
        }
        else -> {
            val sent = found.filter { it.page.id in state.picked }
            AppSheet(state.question, onDismiss, width = 600.dp, note = if (found.isEmpty()) null else tr("Halaman yang mungkin menjawabnya. Buang centang yang tidak mau kamu kirim."), footer = {
                AppButton(tr("Ubah pertanyaan"), { state.again(); call.trouble = null }, kind = ButtonKind.TEXT)
                if (found.isNotEmpty()) AppButton(tr("Kirim dan tanya"), {
                    call.send(me, agreed, { it.ask }) { say -> state.answer = AskState.Answered(NoteAi.answer(cloud.api, store, state.question, sent.map { it.page }, context.cacheDir, say), sent) }
                }, icon = "sparkle", enabled = sent.isNotEmpty())
                else if (!state.widened) AppButton(tr("Minta kata lain ke AI"), ::widen, icon = "sparkle")
            }) {
                if (found.isEmpty()) EmptyState("search", tr("Belum ketemu halamannya"),
                    if (state.widened) tr("Coba tulis pertanyaannya dengan kata yang kamu pakai di catatan.") else tr("Tidak ada catatan yang memakai kata itu. AI bisa mencarikan kata lain yang artinya sama; hanya pertanyaanmu yang dikirim."),
                    Modifier.align(Alignment.CenterHorizontally))
                else {
                    SettingGroup(null) {
                        found.forEachIndexed { i, f ->
                            if (i > 0) RowDivider()
                            val name = place(f.page)
                            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                CheckCircle(f.page.id in state.picked, name) { state.picked = if (f.page.id in state.picked) state.picked - f.page.id else state.picked + f.page.id }
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    (f.line ?: f.page.lines.firstOrNull())?.let { Text(TextMatch.snippet(it.text), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                        if (!state.widened) { RowDivider(); LinkRow(tr("Bukan ini? Minta kata lain ke AI"), ::widen, tr("Hanya pertanyaanmu yang dikirim"), icon = "sparkle", trailing = null) }
                    }
                    PanelNote(tr("Dikirim ke %1\$s: pertanyaanmu, tulisan dan transkrip di halaman yang dicentang, dan gambar %2\$s halaman teratas.", offer.services.first(), NoteAi.PICTURED))
                }
                Trouble(call.trouble)
            }
        }
    }
}

// ================================================================ terjemahkan

/**
 * Bagian yang mau diterjemahkan. [text] = isinya kalau sudah diketahui, [picture] menulis gambarnya, [area] = tempatnya di
 * halaman.
 */
internal class TranslateAsk(val text: String, val picture: ((File) -> Unit)?, val area: FloatArray?)

private fun languageName(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(if (I18n.english) Locale.ENGLISH else Locale.forLanguageTag("id")).replaceFirstChar { it.uppercase() }

/** [onPlace] = taruh terjemahannya di sebelah aslinya; null = halamannya hanya dilihat. */
@Composable
internal fun TranslateSheet(offer: NoteAi.Offer, cloud: Cloud, settings: AppSettings, ask: TranslateAsk, onPlace: ((String) -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val me = cloud.account.user.collectAsState().value?.id ?: return
    var agreed by remember { mutableStateOf(settings.aiConsent) }
    if (agreed != offer.consent(me)) {
        AiConsent(offer, cloud, onDismiss) { agreed = offer.consent(me); settings.aiConsent = agreed }
        return
    }
    val call = rememberAiCall(cloud)
    var to by remember { mutableStateOf(settings.translateTo.ifEmpty { if (I18n.english) "en" else "id" }.takeIf { it in offer.translate } ?: offer.translate.first()) }
    var made by remember { mutableStateOf<NoteAi.Translation?>(null) }
    var text by remember { mutableStateOf("") }

    call.progress?.let { WorkSheet(tr("Menerjemahkan"), it, null) { call.cancel() }; return }
    val done = made
    if (done == null) AppSheet(tr("Terjemahkan"), onDismiss, width = 560.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Terjemahkan"), {
            settings.translateTo = to
            call.send(me, agreed, { to in it.translate }) { say -> NoteAi.translate(cloud.api, ask.text, ask.picture, to, context.cacheDir, say).let { text = it.text; made = it } }
        }, icon = "language")
    }) {
        Text(tr("Ke bahasa"), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        CardGrid(118.dp, offer.translate.size) { i, cell -> offer.translate[i].let { code -> Choice(languageName(code), to == code, { to = code }, cell) } }
        if (ask.text.isNotEmpty()) Quoted(ask.text)
        PanelNote(tr("Hanya bagian yang kamu pilih yang dikirim ke %1\$s.", offer.services.first()))
        Trouble(call.trouble)
    } else if (done.text.isEmpty()) AppSheet(tr("Terjemahkan"), onDismiss, footer = { AppButton(tr("Tutup"), onDismiss) }) {
        PanelNote(tr("Tidak ada tulisan yang terbaca di bagian itu."))
    } else AppSheet(tr("Terjemahan"), onDismiss, width = 600.dp, note = tr("Dibuat %1\$s. AI bisa salah, jadi periksa dulu.", done.by), footer = {
        AppButton(tr("Bahasa lain"), { made = null }, kind = ButtonKind.TEXT)
        AppButton(tr("Salin"), { copyPlain(context, text) }, kind = if (onPlace != null) ButtonKind.SOFT else ButtonKind.FILL, icon = "copy")
        if (onPlace != null) AppButton(tr("Taruh di halaman"), { onPlace(text.trim()) }, enabled = text.isNotBlank())
    }) {
        Quoted(done.source.ifEmpty { ask.text })
        AppField(text, { text = it }, languageName(to), max = 20_000, lines = 5)
    }
}

@Composable
internal fun Quoted(text: String, lines: Int = 8) = SelectionContainer {
    Text(text, Modifier.fillMaxWidth().clip(Radii.button).border(1.dp, ChromeBorder, Radii.button).padding(horizontal = 14.dp, vertical = 10.dp),
        color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}
