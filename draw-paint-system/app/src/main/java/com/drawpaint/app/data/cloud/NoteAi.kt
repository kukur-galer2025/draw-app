package com.drawpaint.app.data.cloud

import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Diagram
import com.drawpaint.app.data.DiagramKind
import com.drawpaint.app.data.DiagramLink
import com.drawpaint.app.data.DiagramNode
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.TypedText
import com.drawpaint.app.data.text
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Ringkasan, kartu hafalan, dan diagram dari halaman yang dipilih atau permintaan yang diketik, dibuat layanan AI dari luar ([Offer.services]) lewat server
 * Prima-Notes. Hanya dipanggil dari tombolnya, sesudah pengguna setuju halamannya dikirim. Kuncinya ada di server;
 * aplikasi tidak pernah memegangnya.
 */
object NoteAi {
    /** Batas yang diumumkan server; tidak ada = fiturnya tidak aktif di sana. */
    data class Offer(val maxPages: Int, val services: List<String>, val diagram: Boolean = false) {
        /** Yang disetujui pengguna: akun ini, halamannya dikirim ke layanan-layanan ini. Layanan baru = ditanya lagi. */
        fun consent(userId: Long) = "$userId:" + services.sorted().joinToString(",")

        companion object {
            fun from(o: JSONObject?): Offer? {
                val names = o?.optJSONArray("services") ?: return null
                return Offer(o.optInt("max_pages"), (0 until names.length()).map(names::getString), o.optBoolean("diagram")).takeIf { it.maxPages > 0 && it.services.isNotEmpty() }
            }
        }
    }

    data class Card(val pageId: String, val front: String, val back: String)

    /** Jawaban AI dan nama layanan yang membuatnya. */
    data class Answer<T>(val content: T, val by: String)

    private const val MAX_TEXT = 20_000
    private val JPEG = "image/jpeg".toMediaType()

    /** Ringkasan [pages] sebagai teks yang bisa diperbaiki; kosong = tidak ada yang bisa diringkas. */
    suspend fun summary(api: CloudApi, store: ArtworkStore, pages: List<String>, cache: File, say: (String) -> Unit): Answer<String> =
        ask(api, "summary", store, pages, cache, say).let { Answer(summaryText(it), it.text("by")) }

    suspend fun cards(api: CloudApi, store: ArtworkStore, pages: List<String>, cache: File, say: (String) -> Unit): Answer<List<Card>> =
        ask(api, "cards", store, pages, cache, say).let { Answer(cardsOf(it, pages), it.text("by")) }

    /** Isi diagram menurut permintaan [prompt] dan [pages] (salah satunya boleh kosong). [kind] null = AI yang memilih jenisnya. */
    suspend fun diagram(api: CloudApi, store: ArtworkStore, prompt: String, kind: DiagramKind?, pages: List<String>, cache: File, say: (String) -> Unit): Answer<Diagram> =
        ask(api, "diagram", store, pages, cache, say, listOf("kind" to (kind?.name?.lowercase() ?: "auto"), "prompt" to prompt.trim().take(MAX_PROMPT)).filter { it.second.isNotEmpty() })
            .let { Answer(diagramOf(it), it.text("by")) }

    const val MAX_PROMPT = 2000

    fun diagramOf(o: JSONObject): Diagram {
        fun list(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()
        val nodes = list("nodes").map { n ->
            DiagramNode(n.text("id"), n.text("text").trim(), DiagramNode.Step.entries.firstOrNull { it.name.equals(n.text("step"), ignoreCase = true) } ?: DiagramNode.Step.STEP, n.text("time").trim())
        }.filter { it.id.isNotEmpty() && it.text.isNotEmpty() }.distinctBy { it.id }
        return Diagram(DiagramKind.entries.firstOrNull { it.name.equals(o.text("kind"), ignoreCase = true) } ?: DiagramKind.FLOW, o.text("title").trim(), nodes,
            list("links").map { DiagramLink(it.text("from"), it.text("to"), it.text("label").trim()) })
    }

    fun summaryText(o: JSONObject): String {
        val points = o.optJSONArray("points")?.let { a -> (0 until a.length()).map { a.optString(it).trim() } }.orEmpty().filter { it.isNotEmpty() }
        return listOf(o.text("overview").trim(), points.joinToString("\n") { "\u2022 $it" }).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    fun cardsOf(o: JSONObject, pages: List<String>): List<Card> {
        val a = o.optJSONArray("cards") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .map { Card(pages[it.optInt("page").coerceIn(pages.indices)], it.text("front").trim(), it.text("back").trim()) }
            .filter { it.front.isNotEmpty() && it.back.isNotEmpty() }
    }

    /** Teks asli PDF dan ketikan ikut dikirim: lebih tepat daripada membacanya dari gambar. */
    fun pageText(lines: List<TextLine>): String = lines.joinToString("\n") { it.text.trim() }.trim().take(MAX_TEXT)

    private suspend fun ask(api: CloudApi, what: String, store: ArtworkStore, pages: List<String>, cache: File, say: (String) -> Unit, extra: List<Pair<String, String>> = emptyList()): JSONObject = withContext(Dispatchers.IO) {
        val images = ArrayList<File>()
        try {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("language", if (I18n.english) "en" else "id")
            extra.forEach { (key, value) -> body.addFormDataPart(key, value) }
            pages.forEachIndexed { i, page ->
                currentCoroutineContext().ensureActive()
                say(if (pages.size == 1) tr("Menyiapkan halaman…") else tr("Menyiapkan halaman %1\$s dari %2\$s…", i + 1, pages.size))
                val image = File(cache, "ai_${UUID.randomUUID()}.jpg").also(images::add)
                PagePreview.render(store, page, image, OpenBoard.frame(store, page))
                body.addFormDataPart("pages[$i][image]", "halaman.jpg", image.asRequestBody(JPEG))
                val text = pageText(TypedText.of(store, page) + PdfText.load(store.dir(page)))
                if (text.isNotEmpty()) body.addFormDataPart("pages[$i][text]", text)
            }
            say(if (pages.isEmpty()) tr("AI sedang menyusun…") else tr("AI sedang membaca…"))
            api.askAi("/api/v1/ai/$what", body.build())
        } finally {
            images.forEach { it.delete() }
        }
    }
}
