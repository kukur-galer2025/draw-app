package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.VectorStroke
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDPushButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDVariableText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min

enum class FieldKind { TEXT, CHECK, RADIO, CHOICE, SIGN }

/** Satu kolom isian formulir PDF. [box] = kiri, atas, kanan, bawah dalam piksel halaman. */
class FormField(
    val kind: FieldKind,
    /** Nama kolomnya di PDF; pilihan bulat yang namanya sama hanya boleh satu yang terisi. */
    val name: String,
    /** Keterangan dari pembuat formulirnya, atau kosong. */
    val label: String,
    val box: FloatArray,
    /** Boleh lebih dari satu baris. */
    val lines: Boolean = false,
    /** Ukuran huruf (piksel halaman); 0 = menyesuaikan kotaknya. */
    val size: Float = 0f,
    val options: List<String> = emptyList(),
    /** Isi kolomnya di PDF. */
    val value: String = "",
    /** Isinya ikut tergambar di halaman. Sebagian Android tidak menggambar kolom formulir sama sekali. */
    val printed: Boolean = false,
) {
    val width get() = box[2] - box[0]
    val height get() = box[3] - box[1]

    fun holds(x: Float, y: Float, reach: Float = 0f) = x >= box[0] - reach && x <= box[2] + reach && y >= box[1] - reach && y <= box[3] + reach

    /** Kolom yang sama di kotak lain. */
    fun at(box: FloatArray) = FormField(kind, name, label, box, lines, size, options, value, printed)

    /** Ukuran huruf isiannya; [pt] = piksel halaman per poin. */
    fun textSize(pt: Float): Float =
        if (lines) (if (size > 0f) size else 11f * pt)
        else (if (size > 0f) min(size, height * 0.8f) else min(height * 0.66f, 12f * pt)).coerceAtLeast(4f * pt)

    /** Penutup isi lama yang tergambar di halaman. */
    val cover get() = if (printed && value.isNotEmpty()) 0xFFFFFFFF.toInt() else 0

    fun spec(text: String, pt: Float, color: Int, font: String = ""): TextSpec {
        val size = textSize(pt)
        return TextSpec(RichText.plain(text), size, color, font, wrap = max(size, width - size * 0.3f), pad = size * 0.15f, fill = cover)
    }

    /** Tepi atas isian setinggi [h]: satu baris di tengah kolom, yang banyak baris mulai dari atas. */
    fun top(h: Float) = if (lines) box[1] else (box[1] + box[3] - h) / 2

    fun written(text: String, seed: Long, pt: Float, color: Int, font: String = ""): VectorStroke {
        val o = TextArt.fit(spec(text, pt, color, font))
        return thing(o, box[0], top(o.height), seed)
    }

    /** Tanda di kotak centang atau pilihan bulat; menutup tandanya kalau yang tergambar di halaman sudah tercentang. */
    fun ticked(seed: Long, color: Int): VectorStroke {
        val round = kind == FieldKind.RADIO
        val size = min(width, height) * if (round) 0.8f else 0.95f
        val o = TextArt.fit(if (cover != 0) TextSpec(RichText.plain("\u00A0"), size * 0.5f, color, wrap = width * 0.7f, fill = cover)
            else TextSpec(RichText.plain(if (round) "●" else "✓"), size, color, wrap = size, room = size * 4))
        return thing(o, (box[0] + box[2] - o.width) / 2, (box[1] + box[3] - o.height) / 2, seed)
    }

    private fun thing(o: PageObject, x: Float, y: Float, seed: Long) =
        VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(x, y, o.width, o.height)), seed, obj = o)

    /** Isian di kolom ini: teks ketikan yang titik tengahnya di dalam kotaknya. Tidak dicatat terpisah, jadi tetap cocok setelah disinkron atau digeser. */
    fun filled(s: VectorStroke): Boolean {
        val o: PageObject = s.obj ?: return false
        if (o.text == null || o.shape != null) return false
        val q = s.quad
        // Isian yang lebih tinggi daripada kolomnya tetap mulai di dalamnya.
        val x = (q[0] + q[4]) / 2; val top = min(q[1], q[5]); val bottom = max(q[1], q[5])
        return x in box[0]..box[2] && (min((top + bottom) / 2, top + height / 2) in box[1]..box[3])
    }
}

/**
 * Kolom isian (AcroForm) halaman PDF yang diimpor, di artworks/<page>/form.json. Isiannya sendiri berupa teks ketikan biasa di atas
 * halamannya, jadi ikut tersinkron, terekspor, dan bisa disunting seperti yang lain.
 */
object PdfForm {
    const val FILE = "form.json"
    /** Di folder dokumennya: sudah diperiksa, tidak ada kolom isian. */
    private const val NONE = "form_none"
    private const val MAX_FIELDS = 600
    /** Kolom yang lebih kecil dari ini (piksel) tidak bisa diketuk. */
    private const val TINY = 6f

    fun save(dir: File, fields: List<FormField>) = File(dir, FILE).writeText(encode(fields))

    /** Kosong juga kalau isi PDF-nya sudah diganti kertas lain. */
    fun load(dir: File): List<FormField> {
        val f = File(dir, FILE)
        if (!f.exists() || PagePaper.replaced(dir)) return emptyList()
        return runCatching { decode(f.readText()) }.getOrDefault(emptyList())
    }

    internal fun encode(fields: List<FormField>): String = JSONObject().put("v", 1).put("fields", JSONArray().apply {
        fields.forEach { f ->
            put(JSONObject().put("k", f.kind.name).put("n", f.name).put("b", JSONArray().apply { f.box.forEach { put(it.toDouble()) } }).apply {
                if (f.label.isNotEmpty()) put("t", f.label)
                if (f.lines) put("m", true)
                if (f.size > 0f) put("s", f.size.toDouble())
                if (f.options.isNotEmpty()) put("o", JSONArray(f.options))
                if (f.value.isNotEmpty()) put("v", f.value)
                if (f.printed) put("p", true)
            })
        }
    }).toString()

    internal fun decode(text: String): List<FormField> {
        val a = JSONObject(text).getJSONArray("fields")
        return (0 until min(a.length(), MAX_FIELDS)).mapNotNull { i ->
            val o = a.getJSONObject(i)
            // Jenis dari versi yang lebih baru dilewati.
            val kind = FieldKind.entries.firstOrNull { it.name == o.optString("k") } ?: return@mapNotNull null
            val b = o.optJSONArray("b")?.takeIf { it.length() == 4 } ?: return@mapNotNull null
            FormField(kind, o.optString("n"), o.optString("t"), FloatArray(4) { b.getDouble(it).toFloat() }, o.optBoolean("m"), o.optDouble("s", 0.0).toFloat(),
                o.optJSONArray("o")?.let { l -> List(l.length()) { l.getString(it) } }.orEmpty(), o.optString("v"), o.optBoolean("p"))
        }
    }

    /**
     * Isi kolom yang tidak ikut digambar Android, sebagai ketikan: tanpa ini formulir yang sudah terisi tampak kosong. [pt] = piksel per poin.
     */
    fun values(fields: List<FormField>, pt: Float, color: Int = INK, seed: () -> Long = BoardFill::seed): List<VectorStroke> = fields.filter { it.value.isNotBlank() && !it.printed }.mapNotNull { f ->
        when (f.kind) {
            FieldKind.TEXT, FieldKind.CHOICE -> f.written(f.value, seed(), pt, color)
            FieldKind.CHECK, FieldKind.RADIO -> f.ticked(seed(), color)
            FieldKind.SIGN -> null
        }
    }

    private const val INK = 0xFF17171A.toInt()

    /**
     * Android di perangkat ini menggambar kolom formulir PDF. Berbeda-beda tiap versi, jadi dicoba dengan PDF kecil: kotak hitam di
     * isi halamannya (kiri) dan di sebuah kolom (kanan).
     */
    val drawn: Boolean by lazy { runCatching { probe() }.getOrDefault(false) }

    private fun probe(): Boolean {
        val f = File.createTempFile("kolom", ".pdf")
        try {
            PDDocument().use { d ->
                val page = PDPage(PDRectangle(20f, 10f)); d.addPage(page)
                PDPageContentStream(d, page).use { it.addRect(0f, 0f, 10f, 10f); it.fill() }
                val look = PDAppearanceStream(d).apply { bBox = PDRectangle(10f, 10f); resources = PDResources() }
                look.contentStream.createOutputStream().use { it.write("0 0 10 10 re f".toByteArray()) }
                val form = PDAcroForm(d); d.documentCatalog.acroForm = form
                val field = PDTextField(form).apply { partialName = "a" }
                field.widgets[0].apply { rectangle = PDRectangle(10f, 0f, 10f, 10f); this.page = page; isPrinted = true; appearance = PDAppearanceDictionary().apply { setNormalAppearance(look) }; page.annotations = listOf(this) }
                form.fields = listOf(field)
                d.save(f)
            }
            val b = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { it.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } }
            check(b.getPixel(5, 5) and 0xFF < 100)
            return b.getPixel(15, 5) and 0xFF < 100
        } finally { f.delete() }
    }

    /** Kolom halaman [from] untuk salinannya yang diputar. */
    fun turned(from: File, to: File, t: QuarterTurn) {
        if (!File(from, FILE).exists()) return
        save(to, load(from).map { it.at(t.box(it.box)) })
    }

    /**
     * Kolom halaman [pageId]. Halaman yang diimpor sebelum fitur ini ada dibaca dari PDF aslinya, sekali saja. Memblokir.
     */
    fun of(context: Context, store: ArtworkStore, pageId: String): List<FormField> {
        val dir = store.dir(pageId)
        if (File(dir, FILE).exists()) return load(dir)
        val src = PdfSource.of(dir) ?: return emptyList()
        val pdf = PdfSource.file(store, src.key)?.takeIf { it.exists() } ?: return emptyList()
        val none = File(pdf.parentFile, NONE)
        if (none.exists() || PagePaper.replaced(dir)) return emptyList()
        val found = runCatching { PdfFile.open(context, pdf).use { f -> Reader(f.doc).takeIf { it.any }?.page(src.index, src.width.toFloat()) } }.getOrNull()
        if (found == null) { quietly { none.writeText("") }; return emptyList() }
        val shown = found.map { it.at(src.turned.box(it.box)) }
        quietly { save(dir, shown) }
        return shown
    }

    /** [box] (kiri, bawah, kanan, atas; ruang PDF) di halaman yang tampil: dipotong [crop], diputar [rotation], dikali [scale]. */
    internal fun shown(box: FloatArray, crop: FloatArray, rotation: Int, scale: Float): FloatArray {
        val w = crop[2] - crop[0]; val h = crop[3] - crop[1]
        fun at(x: Float, y: Float): Pair<Float, Float> {
            val a = x - crop[0]; val b = crop[3] - y
            return when (Math.floorMod(rotation, 360)) { 90 -> h - b to a; 180 -> w - a to h - b; 270 -> b to w - a; else -> a to b }
        }
        val (x0, y0) = at(box[0], box[1]); val (x1, y1) = at(box[2], box[3])
        return floatArrayOf(min(x0, x1) * scale, min(y0, y1) * scale, max(x0, x1) * scale, max(y0, y1) * scale)
    }

    /** Ukuran huruf di "/Helv 12 Tf 0 g"; 0 = otomatis. */
    internal fun fontSize(appearance: String?): Float = appearance?.let { Regex("""(-?[\d.]+)\s+Tf\b""").findAll(it).lastOrNull()?.groupValues?.get(1)?.toFloatOrNull() }?.takeIf { it > 0f } ?: 0f

    /** Formulir satu dokumen. Tidak aman dipakai dari dua thread sekaligus. */
    class Reader(private val doc: PDDocument) {
        private val owners = IdentityHashMap<COSDictionary, PDTerminalField>()

        init {
            // Tanpa perbaikan otomatis PDFBox, yang bisa mengubah dokumennya dan membutuhkan huruf tambahan.
            runCatching { doc.documentCatalog.getAcroForm(null)?.fieldTree?.forEach { f -> if (f is PDTerminalField) f.widgets.forEach { owners[it.cosObject] = f } } }
        }

        val any get() = owners.isNotEmpty()

        /** Kolom di halaman [index], dalam piksel halaman yang lebarnya [width]. */
        fun page(index: Int, width: Float): List<FormField> = all(index, width).filter { !it.second }.map { it.first }

        /** Semua kolom halaman [index]; yang bertanda true hanya bisa dibaca. */
        fun all(index: Int, width: Float): List<Pair<FormField, Boolean>> {
            if (!any) return emptyList()
            val page = doc.getPage(index)
            val crop = page.cropBox.let { floatArrayOf(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY) }
            val turn = Math.floorMod(page.rotation, 360)
            val scale = width / max(1f, if (turn % 180 == 0) crop[2] - crop[0] else crop[3] - crop[1])
            return page.annotations.filterIsInstance<PDAnnotationWidget>().mapNotNull { w -> runCatching { field(w, crop, turn, scale) }.getOrNull() }
                // Urut baca, supaya "berikutnya" pindah ke kolom yang diharapkan.
                .sortedWith(compareBy({ (it.first.box[1] + it.first.box[3]).let { y -> (y / 2 / (14f * scale)).toInt() } }, { it.first.box[0] })).take(MAX_FIELDS)
        }

        private fun field(w: PDAnnotationWidget, crop: FloatArray, turn: Int, scale: Float): Pair<FormField, Boolean>? {
            val f = owners[w.cosObject] ?: return null
            if (w.isHidden || w.isNoView) return null
            val r = w.rectangle ?: return null
            val box = shown(floatArrayOf(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), crop, turn, scale)
            if (box[2] - box[0] < TINY || box[3] - box[1] < TINY || box[2] <= 0f || box[3] <= 0f) return null
            val name = f.fullyQualifiedName.orEmpty(); val label = f.alternateFieldName.orEmpty().trim()
            val size = if (f is PDVariableText) fontSize(w.cosObject.getString("DA") ?: runCatching { f.defaultAppearance }.getOrNull()) * scale else 0f
            val printed = drawn && w.normalAppearanceStream != null
            val field = when (f) {
                // Kata sandi tidak ditampilkan.
                is PDTextField -> FormField(FieldKind.TEXT, name, label, box, f.isMultiline, size, value = if (f.isPassword) "" else f.value.orEmpty().replace("\r\n", "\n").replace('\r', '\n'), printed = printed)
                is PDChoice -> {
                    val shown = f.optionsDisplayValues.orEmpty(); val stored = f.optionsExportValues.orEmpty()
                    FormField(FieldKind.CHOICE, name, label, box, false, size, shown.filter { it.isNotBlank() }.take(300), f.value.orEmpty().joinToString(", ") { v -> shown.getOrNull(stored.indexOf(v)) ?: v }, printed)
                }
                is PDSignatureField -> FormField(FieldKind.SIGN, name, label, box)
                is PDPushButton -> null
                is PDButton -> FormField(if (f is PDCheckBox) FieldKind.CHECK else FieldKind.RADIO, name, label, box, value = w.appearanceState?.name?.takeIf { it != "Off" }.orEmpty(), printed = printed)
                else -> null
            } ?: return null
            return field to f.isReadOnly
        }
    }
}
