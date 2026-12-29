package com.drawpaint.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardPlan
import com.drawpaint.app.data.DiagramKind
import com.drawpaint.app.data.DiagramLayout
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.PageSpan
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.NoteAi
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AiTask { SUMMARY, CARDS }

/** Batas AI di server ini, atau null bila fiturnya tidak aktif atau belum masuk akun. Ditanyakan saat buku dibuka. */
@Composable
internal fun rememberAiOffer(cloud: Cloud): NoteAi.Offer? {
    val user by cloud.account.user.collectAsState()
    val known by cloud.ai.collectAsState()
    LaunchedEffect(user?.id) {
        try { cloud.checkAi() } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Tanpa internet tombolnya tidak muncul. */ }
    }
    return known?.takeIf { user != null && it.first == cloud.account.server }?.second
}

private enum class AiPages { HERE, SOME, ALL }

private sealed interface AiResult {
    val by: String

    data class Summary(override val by: String) : AiResult
    data class Cards(override val by: String) : AiResult
}

/**
 * Ringkasan atau kartu hafalan dari halaman yang dipilih. Sebelum pemakaian pertama selalu ditanya dulu, karena halamannya
 * dikirim ke layanan di luar Prima-Notes. [known] = pertanyaan kartu yang sudah ada, supaya tidak dibuat dua kali.
 */
@Composable
internal fun AiSheet(
    task: AiTask, offer: NoteAi.Offer, cloud: Cloud, settings: AppSettings, store: ArtworkStore, pages: List<String>, pageId: String, known: Set<String>,
    /** Taruh ringkasannya sesudah halaman ke-n; null = bukunya hanya dilihat. */
    onPlace: ((String, Int) -> Unit)?,
    onCards: (List<NoteAi.Card>) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = cloud.account.user.collectAsState().value?.id ?: return
    var agreed by remember { mutableStateOf(settings.aiConsent) }
    val here = pages.indexOf(pageId).coerceAtLeast(0)
    var span by remember { mutableStateOf(AiPages.HERE) }
    var some by remember { mutableStateOf(PageSpan.format((here until minOf(pages.size, here + 3)).toList())) }
    var progress by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<AiResult?>(null) }
    var text by remember { mutableStateOf("") }
    val cards = remember { mutableStateListOf<NoteAi.Card>() }

    if (agreed != offer.consent(me)) {
        AiConsent(offer, cloud, onDismiss) { agreed = offer.consent(me); settings.aiConsent = agreed }
        return
    }
    val chosen = when (span) { AiPages.HERE -> listOf(here); AiPages.SOME -> PageSpan.parse(some, pages.size); AiPages.ALL -> pages.indices.toList() }
    val tooMany = (chosen?.size ?: 0) > offer.maxPages

    fun run() {
        val list = chosen?.map(pages::get) ?: return
        trouble = null
        progress = tr("Menghubungi server…")
        job = scope.launch {
            try {
                // Layanan yang dipakai server bisa bertambah: kalau begitu persetujuannya ditanyakan lagi sebelum ada yang dikirim.
                cloud.checkAi(again = true)
                val now = cloud.ai.value?.second
                if (now?.consent(me) != agreed) {
                    if (now == null) trouble = tr("Fitur AI belum aktif di server ini.")
                    return@launch
                }
                if (task == AiTask.SUMMARY) NoteAi.summary(cloud.api, store, list, context.cacheDir) { progress = it }.let { text = it.content; result = AiResult.Summary(it.by) }
                else NoteAi.cards(cloud.api, store, list, context.cacheDir) { progress = it }.let { a ->
                    cards.clear(); cards.addAll(a.content.filterNot { it.front.lowercase() in known })
                    result = AiResult.Cards(a.by)
                }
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

    progress?.let { say ->
        WorkSheet(if (task == AiTask.SUMMARY) tr("Meringkas") else tr("Membuat kartu"), say, null) { job?.cancel() }
        return
    }
    val title = if (task == AiTask.SUMMARY) tr("Ringkas dengan AI") else tr("Buat kartu dengan AI")
    val done = result
    val made = done?.let { r -> tr("Dibuat %1\$s dari halaman %2\$s. AI bisa salah, jadi periksa dulu.", r.by, PageSpan.format(chosen.orEmpty())) }
    when {
        done == null -> AppSheet(title, onDismiss, footer = {
            AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
            AppButton(if (task == AiTask.SUMMARY) tr("Ringkas") else tr("Buat kartu"), ::run, icon = "sparkle", enabled = chosen != null && !tooMany)
        }) {
            if (pages.size > 1) {
                Segmented(listOfNotNull(AiPages.HERE to tr("Halaman ini"), AiPages.SOME to tr("Rentang"), (AiPages.ALL to tr("Semua")).takeIf { pages.size <= offer.maxPages }), span, { span = it }, Modifier.fillMaxWidth())
                if (span == AiPages.SOME) AppField(some, { some = it }, tr("Nomor halaman"), placeholder = tr("Contoh: 1-3, 5"))
            }
            when {
                tooMany -> PanelNote(tr("Paling banyak %1\$s halaman sekali kirim.", offer.maxPages))
                chosen == null -> PanelNote(tr("Tulis nomor antara 1 dan %1\$s, misalnya 1-3, 5.", pages.size))
                task == AiTask.SUMMARY -> PanelNote(tr("Tulisan tangan, ketikan, dan isi PDF ikut dibaca. Hasilnya bisa kamu perbaiki sebelum dipakai."))
                else -> PanelNote(tr("Kamu bisa memeriksa, mengubah, dan membuang kartunya sebelum disimpan."))
            }
            trouble?.let { Text(it, color = Danger, fontSize = 14.sp, lineHeight = 20.sp) }
        }
        text.isBlank() && done is AiResult.Summary || cards.isEmpty() && done is AiResult.Cards -> AppSheet(title, onDismiss, footer = {
            AppButton(tr("Tutup"), onDismiss, kind = ButtonKind.TEXT)
            AppButton(tr("Pilih halaman lain"), { result = null }, kind = ButtonKind.SOFT)
        }) { PanelNote(if (done is AiResult.Summary) tr("Belum ada tulisan yang bisa diringkas di halaman itu.") else tr("Tidak ada kartu baru dari halaman itu.")) }
        done is AiResult.Summary -> AppSheet(tr("Ringkasan"), onDismiss, width = 600.dp, note = made, footer = {
            AppButton(tr("Bagikan"), { shareText(context, text, tr("Ringkasan")) }, kind = ButtonKind.TEXT, icon = "share")
            AppButton(tr("Salin"), { copyPlain(context, text) }, kind = if (onPlace != null) ButtonKind.SOFT else ButtonKind.FILL, icon = "copy")
            if (onPlace != null) AppButton(tr("Ke halaman baru"), { onPlace(text.trim(), chosen?.lastOrNull() ?: here) })
        }) { AppField(text, { text = it }, tr("Bisa diperbaiki"), max = 20_000, lines = 10) }
        else -> CardDrafts(cards, made.orEmpty(), onDismiss) { onCards(cards.toList()) }
    }
}

/** Kartu buatan AI yang belum disimpan. */
@Composable
private fun CardDrafts(cards: MutableList<NoteAi.Card>, note: String, onDismiss: () -> Unit, onSave: () -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    AppSheet(tr("Kartu baru"), onDismiss, width = 600.dp, note = note, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan %1\$s kartu", cards.size), onSave)
    }) {
        cards.forEachIndexed { i, c ->
            Row(
                Modifier.fillMaxWidth().clip(Radii.button).border(1.dp, ChromeBorder, Radii.button).clickable(role = Role.Button, onClickLabel = tr("Ubah kartu")) { editing = i }.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.front, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(c.back, color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
                }
                IconBtn("delete", tr("Buang kartu %1\$s", i + 1), { cards.removeAt(i) }, tint = TextSecondary, iconSize = 20.dp)
            }
        }
    }
    editing?.let { i ->
        val c = cards.getOrNull(i) ?: return@let
        CardEditSheet(c.front, c.back, { editing = null }) { front, back -> cards[i] = c.copy(front = front, back = back); editing = null }
    }
}

/** Mengetik atau memperbaiki satu kartu. */
@Composable
internal fun CardEditSheet(front: String, back: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var q by remember { mutableStateOf(front) }
    var a by remember { mutableStateOf(back) }
    // Berdampingan di layar lebar: papan ketik tablet menutup separuh layar, dan jawabannya harus tetap terlihat.
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    AppSheet(if (front.isEmpty()) tr("Ketik kartu") else tr("Ubah kartu"), onDismiss, width = 680.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), { onSave(q.trim(), a.trim()) }, enabled = q.isNotBlank() && a.isNotBlank())
    }) {
        val question: @Composable (Modifier) -> Unit = { AppField(q, { q = it }, tr("Pertanyaan"), it, max = Flashcards.MAX_TEXT, focus = front.isEmpty(), lines = 4) }
        val answer: @Composable (Modifier) -> Unit = { AppField(a, { a = it }, tr("Jawaban"), it, max = Flashcards.MAX_TEXT, lines = 4) }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { question(Modifier.weight(1f)); answer(Modifier.weight(1f)) }
        else { question(Modifier); answer(Modifier) }
    }
}

/**
 * Diagram menurut permintaan yang diketik, bila perlu dari isi halaman yang terbuka. Hasilnya [BoardPlan]: benda biasa yang bisa
 * digeser dan diubah.
 */
@Composable
internal fun DiagramSheet(offer: NoteAi.Offer, cloud: Cloud, settings: AppSettings, store: ArtworkStore, pageId: String, onDismiss: () -> Unit, onDone: (BoardPlan) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = cloud.account.user.collectAsState().value?.id ?: return
    var agreed by remember { mutableStateOf(settings.aiConsent) }
    var prompt by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<DiagramKind?>(null) }
    var here by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    if (agreed != offer.consent(me)) {
        AiConsent(offer, cloud, onDismiss) { agreed = offer.consent(me); settings.aiConsent = agreed }
        return
    }
    fun run() {
        trouble = null
        progress = tr("Menghubungi server…")
        job = scope.launch {
            try {
                // Layanan yang dipakai server bisa bertambah: kalau begitu persetujuannya ditanyakan lagi sebelum ada yang dikirim.
                cloud.checkAi(again = true)
                val now = cloud.ai.value?.second
                if (now?.consent(me) != agreed || !now.diagram) {
                    if (now?.diagram != true) trouble = tr("Fitur AI belum aktif di server ini.")
                    return@launch
                }
                val made = NoteAi.diagram(cloud.api, store, prompt, kind, if (here) listOf(pageId) else emptyList(), context.cacheDir) { progress = it }.content
                if (made.nodes.size < 2) trouble = tr("AI tidak menemukan yang bisa digambar. Coba tulis permintaannya lebih rinci.")
                else onDone(withContext(Dispatchers.Default) { DiagramLayout.of(made, DiagramLayout.measured) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trouble = if (e is ApiException && e.code?.startsWith("ai_") == true) e.message else cloudError(e)
            } finally {
                progress = null
            }
        }
    }
    progress?.let { say -> WorkSheet(tr("Membuat diagram"), say, null) { job?.cancel() }; return }
    AppSheet(tr("Diagram dari AI"), onDismiss, width = 560.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Buat diagram"), ::run, icon = "sparkle", enabled = prompt.isNotBlank() || here)
    }) {
        AppField(prompt, { prompt = it }, tr("Diagram apa yang kamu butuhkan?"), placeholder = tr("Contoh: langkah mengurus paspor baru"), max = NoteAi.MAX_PROMPT, focus = true, lines = 3)
        // Dua baris di HP: empat pilihan dalam satu baris terpotong.
        CardGrid(118.dp, 4) { i, cell ->
            val k = listOf(null, DiagramKind.FLOW, DiagramKind.MIND, DiagramKind.TIMELINE)[i]
            Choice(when (k) { null -> tr("Otomatis"); DiagramKind.FLOW -> tr("Alur kerja"); DiagramKind.MIND -> tr("Peta pikiran"); DiagramKind.TIMELINE -> tr("Garis waktu") }, kind == k, { kind = k }, cell)
        }
        SettingGroup(null) { ToggleRow(tr("Pakai isi halaman ini"), here, { here = it }, tr("Halaman yang terbuka ikut dikirim sebagai bahannya.")) }
        PanelNote(tr("Yang kamu tulis dikirim ke %1\$s. Jangan tulis hal rahasia, dan periksa hasilnya karena AI bisa salah.", offer.services.first()))
        trouble?.let { Text(it, color = Danger, fontSize = 14.sp, lineHeight = 20.sp) }
    }
}

/** Persetujuan sebelum halaman pertama kali dikirim. Menyebut layanan yang benar-benar aktif di server. */
@Composable
private fun AiConsent(offer: NoteAi.Offer, cloud: Cloud, onDismiss: () -> Unit, onAgree: () -> Unit) {
    val context = LocalContext.current
    val backup = offer.services.drop(1)
    AppSheet(tr("Sebelum memakai AI"), onDismiss, width = 560.dp, footer = {
        AppButton(tr("Jangan sekarang"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Setuju dan lanjut"), onAgree)
    }) {
        Column(Modifier.fillMaxWidth().clip(Radii.card).border(1.dp, ChromeBorder, Radii.card)) {
            InfoLine("pages", tr("Yang dikirim"), tr("Hanya halaman yang kamu pilih (gambarnya, teks PDF, dan ketikannya) dan permintaan yang kamu tulis. Nama, email, dan judul bukumu tidak ikut."))
            RowDivider()
            InfoLine("cloud", tr("Dikirim ke %1\$s", offer.services.first()),
                if (backup.isEmpty()) tr("Lewat server Prima-Notes, yang tidak menyimpannya.") else tr("Lewat server Prima-Notes, yang tidak menyimpannya. Kalau sedang penuh, dikirim ke %1\$s.", backup.joinToString(tr(" atau "))))
            RowDivider()
            InfoLine("eye", tr("Isinya tidak privat di sana"), tr("Layanannya gratis. Sebagai gantinya, isi halaman bisa dipakai untuk mengembangkan AI dan bisa dibaca peninjau manusia. Jangan kirim catatan rahasia atau data pribadi."))
            RowDivider()
            InfoLine("person", tr("Untuk 18 tahun ke atas"), tr("Itu syarat dari penyedia AI-nya."))
        }
        LinkRow(tr("Baca kebijakan privasi"), { openPrivacy(context, cloud, "#ai") }, icon = "shield")
        PanelNote(tr("Bisa ditarik kapan saja di Pengaturan, bagian Akun & privasi."))
    }
}

internal fun openPrivacy(context: android.content.Context, cloud: Cloud, part: String = "") {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cloud.api.base + "/privasi" + part))) }
        .onFailure { cloudToast(context, tr("Tidak ada browser di perangkat ini")) }
}
