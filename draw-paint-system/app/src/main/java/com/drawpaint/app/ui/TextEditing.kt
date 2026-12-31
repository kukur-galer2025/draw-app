package com.drawpaint.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.text.LineBreaker
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.SuggestionSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import com.drawpaint.app.data.FormField
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeLines
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.TextTyping
import com.drawpaint.app.engine.VectorStroke
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import android.view.Menu
import androidx.compose.ui.graphics.Color

/**
 * Satu kotak teks yang sedang diketik langsung di halaman. Isinya disimpan di sini; [PageField] hanya menampilkannya dan
 * meneruskan ketikan. Selama disunting, kotak yang sama di kertas disembunyikan, dan isinya dipasang ke halaman tiap kali
 * ketikan berhenti sebentar, jadi tidak ada yang hilang kalau aplikasinya ditutup.
 */
@Stable
internal class TextEditing(private val engine: PaintEngine, start: VectorStroke?, private var layerId: String?, first: PageObject, firstQuad: FloatArray, cursor: Int, host: VectorStroke? = null, cell: Int = -1) {
    private val seed = start?.seed ?: engine.newObjectSeed()
    private var session = System.nanoTime()
    private val main = Handler(Looper.getMainLooper())

    var thing by mutableStateOf(first)
        private set
    var quad by mutableStateOf(firstQuad)
        private set
    var from by mutableIntStateOf(cursor)
        private set
    var to by mutableIntStateOf(cursor)
        private set
    /** Gambar dari papan ketik atau clipboard yang masuk saat mengetik, dan pemegang izin bacanya. */
    var onPicture: ((Uri, Any) -> Unit)? = null
    /** Gaya untuk huruf berikutnya, dipilih selagi tidak ada huruf yang terpilih. */
    private var typing by mutableStateOf<CharStyle?>(null)
    /** Kursor (px kotak teks), untuk menjaganya tetap terlihat di atas papan ketik. */
    var caret by mutableStateOf<RectF?>(null)
    var closed = false
        private set
    var field: PageField? = null

    val spec get() = thing.text!!
    val body get() = spec.body
    val blank get() = body.text.all { it == RichText.MARK || it.isWhitespace() }
    /** Px dokumen per px kotak teks. */
    val scale get() = ObjectMath.scaleX(quad, thing.width)

    private var sent: VectorStroke? = start
    /** Bentuk yang ditulisi di dalamnya; null = kotak teks biasa. */
    private var host: VectorStroke? = host
    /** Letak dan lebarnya mengikuti bentuknya, jadi tidak diatur sendiri. */
    val inShape get() = host != null

    /** Sel tabel yang sedang diisi; -1 = bukan tabel. */
    var cell by mutableIntStateOf(cell)
        private set
    /** Tabel yang sedang diisi. */
    var table by mutableStateOf(host?.obj?.takeIf { cell >= 0 })
        private set

    init { hide() }

    private fun hide() { layerId?.let { engine.conceal(it, seed, words = host != null, cell = cell) } }

    // ---------------------------------------------------------------- tabel

    val row get() = cell / (table?.shape?.cols ?: 1)
    val col get() = cell % (table?.shape?.cols ?: 1)
    /** Sudut-sudut sel ini di halaman. */
    val cellQuad: FloatArray? get() = table?.let { t ->
        val r = Tables.rect(t, cell); val m = ObjectMath.matrix(host!!.quad, t.width, t.height)
        FloatArray(8) { i -> val x = r[if (i / 2 == 1 || i / 2 == 2) 2 else 0]; val y = r[if (i / 2 >= 2) 3 else 1]; if (i % 2 == 0) m[0] * x + m[2] * y + m[4] else m[1] * x + m[3] * y + m[5] }
    }
    /** Panjang tulisan yang masih boleh di sini. */
    val limit get() = table?.let { Tables.roomIn(it, cell) } ?: RichText.MAX_LENGTH
    private val heading get() = table != null && row == 0 && table?.shape?.head == true
    /** Huruf pertama di baris judul langsung tebal. */
    private val opening get() = if (heading && body.text.isEmpty()) CharStyle(bold = true) else null

    /** Pindah ke sel [next]; papan ketiknya tetap terbuka. */
    private fun enter(next: Int, x: Float? = null, y: Float? = null) {
        val h = host ?: return
        cell = next; table = h.obj
        session = System.nanoTime()
        lastKind = 0; typing = null
        val w = TextArt.cell(h, next, Tables.text(h.obj!!, next) ?: blankFor(h, next, spec), typing = true)!!
        thing = w.obj!!; quad = w.quad
        from = cursorAt(w, x, y); to = from
        hide()
        field?.show(fresh = true)
    }

    /** Sel sesudah atau sebelum ini; di sel terakhir, sesudahnya berarti baris baru. */
    fun step(by: Int) {
        if (table == null || closed) return
        commit()
        val t = host!!.obj!!
        val next = cell + by
        if (next < 0) return
        if (next < Tables.count(t)) return enter(next)
        if (t.shape!!.rows < Tables.MAX) reshape(cell + 1) { Tables.insertRow(it, it.shape!!.rows) }
    }

    /** Ketukan di ([x], [y]) mengenai sel lain di tabel yang sama. */
    fun tapped(x: Float, y: Float): Boolean {
        val h = host?.takeIf { table != null } ?: return false
        if (!ObjectMath.hit(h.quad, x, y, 0f)) return false
        commit()
        val s = host!!; val o = s.obj!!
        val p = ObjectMath.inside(s.quad, o.width, o.height, x, y) ?: return false
        enter(Tables.at(o, p[0], p[1]), x, y)
        return true
    }

    /** Ubah susunan tabelnya ([change]), lalu lanjut mengetik di sel [next]. */
    fun reshape(next: Int, change: (PageObject) -> PageObject) {
        if (table == null || closed) return
        commit()
        val h = host!!; val o = h.obj!!
        val n = TextArt.fitted(change(o))
        if (n == o) return
        val s = h.with(n, ObjectMath.resized(h.quad, o.width, o.height, n.width, n.height))
        remember(0)
        engine.putShape(layerId!!, h, s, System.nanoTime())
        host = s
        enter(next.coerceIn(0, Tables.count(n) - 1))
    }

    fun addRow(below: Boolean) = reshape(if (below) cell + table!!.shape!!.cols else cell) { Tables.insertRow(it, if (below) row + 1 else row) }
    fun addCol(after: Boolean) = reshape(row * (table!!.shape!!.cols + 1) + col + if (after) 1 else 0) { Tables.insertCol(it, if (after) col + 1 else col) }
    fun dropRow() = reshape(min(row, table!!.shape!!.rows - 2) * table!!.shape!!.cols + col) { Tables.removeRow(it, row) }
    fun dropCol() = reshape(row * (table!!.shape!!.cols - 1) + min(col, table!!.shape!!.cols - 2)) { Tables.removeCol(it, col) }
    fun head(on: Boolean) = reshape(cell) { Tables.headed(it, on) }

    // ---------------------------------------------------------------- ketikan

    fun typed(start: Int, removed: Int, added: String) {
        val t = TextTyping.type(body, start, removed, added, typing ?: opening)
        remember(if (added.length >= removed) 1 else 2, pause = added.any { it.isWhitespace() })
        typing = null
        put(spec.copy(body = t.body))
        from = t.cursor; to = t.cursor
        if (t.body.text != field?.text?.toString()) field?.show()
    }

    /** Hapus di awal teks; false = biarkan papan ketik yang menanganinya. */
    fun eraseAtStart(): Boolean {
        val t = TextTyping.eraseAtStart(body) ?: return false
        remember(0)
        change(t.body, 0, 0)
        return true
    }

    fun selected(a: Int, b: Int) {
        if (a != b || a != from) typing = null
        from = min(a, b); to = max(a, b)
    }

    // ---------------------------------------------------------------- gaya

    /** Gaya huruf di kursor atau di seluruh pilihan. */
    val style: CharStyle get() = typing ?: opening ?: if (from == to) body.typingStyle(from) else body.styleAt(from)
    val para: Para get() = body.paras[body.paraAt(from)]
    val font get() = style.font ?: spec.font
    val size get() = style.size ?: spec.size
    val color get() = style.color ?: spec.color

    fun on(test: (CharStyle) -> Boolean) = (typing ?: opening)?.let(test) ?: body.all(from, to, test)

    /** Tanpa pilihan, gayanya berlaku untuk huruf berikutnya. */
    fun restyle(change: (CharStyle) -> CharStyle) {
        if (from == to) { typing = change(style); return }
        remember(0)
        change(body.restyle(from, to, change), from, to)
    }

    /** Huruf, ukuran, dan warna: tanpa pilihan berlaku untuk seluruh kotak. */
    private fun restyleAll(all: (TextSpec) -> TextSpec, change: (CharStyle) -> CharStyle) {
        remember(0)
        if (from != to && !(from == 0 && to == body.length)) return change(body.restyle(from, to, change), from, to)
        typing = typing?.let(change)
        put(all(spec).let { it.copy(body = it.body.restyle(0, it.body.length, change)) })
        field?.show()
    }
    fun font(id: String) = restyleAll({ it.copy(font = id) }) { s -> s.copy(font = if (from != to && !whole()) id else null) }
    fun size(px: Float) = restyleAll({ it.copy(size = px, pad = if (it.fill != 0) px * PAD else 0f) }) { s -> s.copy(size = if (from != to && !whole()) px else null) }
    fun color(c: Int) = restyleAll({ it.copy(color = c) }) { s -> s.copy(color = if (from != to && !whole()) c else null) }
    private fun whole() = from == 0 && to == body.length

    fun repara(change: (Para) -> Para) {
        remember(0)
        val t = TextTyping.repara(body, from, to, change)
        change(t.body, if (from == to) t.cursor else from, if (from == to) t.cursor else to)
    }
    fun side(s: TextSide) = repara { it.copy(side = s) }
    /** Jenis daftar yang sama mematikannya. */
    fun list(k: ListKind) { val off = para.list == k || k == ListKind.CHECK && para.list == ListKind.DONE; repara { it.copy(list = if (off) ListKind.NONE else k, level = if (off) 0 else it.level) } }
    fun indent(by: Int) = repara { if (it.list == ListKind.NONE && by > 0 && it.level == 0) it.copy(level = 1) else it.copy(level = (it.level + by).coerceIn(0, RichText.MAX_LEVEL)) }

    fun fill(c: Int) { remember(0); put(spec.copy(fill = c, pad = if (c != 0) spec.size * PAD else 0f)); field?.show() }
    fun spacing(v: Float) { remember(0); put(spec.copy(spacing = v)); field?.show() }

    // ---------------------------------------------------------------- letak

    fun move(dx: Float, dy: Float) { quad = FloatArray(8) { quad[it] + if (it % 2 == 0) dx else dy }; later() }

    /** Lebar kotak ditentukan pengguna: barisnya terlipat di sana. */
    fun width(px: Float) { put(spec.copy(wrap = max(px - spec.pad * 2, spec.size * 2), room = 0f)); field?.show() }
    fun beginDrag() = remember(0)

    // ---------------------------------------------------------------- urungkan

    /** [host] dan [cell]: keadaan tabelnya saat itu, supaya baris yang terhapus bisa kembali selagi masih mengetik. */
    private class Snap(val thing: PageObject, val quad: FloatArray, val from: Int, val to: Int, val host: VectorStroke?, val cell: Int)
    private fun snap() = Snap(thing, quad, from, to, host, cell)
    private val past = ArrayList<Snap>()
    private val future = ArrayList<Snap>()
    private var lastKind = 0
    private var lastAt = 0L
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Catat keadaan sebelum perubahan. Ketikan yang bersambung ([kind] sama) menjadi satu langkah sampai ada jeda. */
    private fun remember(kind: Int, pause: Boolean = false) {
        val now = System.currentTimeMillis()
        if (kind == 0 || kind != lastKind || now - lastAt > 1200) {
            past.add(snap())
            if (past.size > 200) past.removeAt(0)
        }
        lastKind = if (pause) 0 else kind
        lastAt = now
        future.clear()
        canUndo = true; canRedo = false
    }

    fun undo() = travel(past, future)
    fun redo() = travel(future, past)
    private fun travel(a: ArrayList<Snap>, b: ArrayList<Snap>) {
        val s = a.removeLastOrNull() ?: return
        if (table != null) commit()
        b.add(snap())
        lastKind = 0; typing = null
        val h = host; val was = s.host
        if (table != null && h != null && was != null) {
            if (was.obj != h.obj) { engine.putShape(layerId!!, h, was, System.nanoTime()); host = was; table = was.obj }
            val moved = cell != s.cell
            cell = s.cell
            put(s.thing.text!!)
            if (moved) hide()
        } else { thing = s.thing; quad = s.quad }
        from = s.from; to = s.to
        canUndo = past.isNotEmpty(); canRedo = future.isNotEmpty()
        field?.show()
        later()
    }

    // ---------------------------------------------------------------- isi -> halaman

    private fun change(b: RichText, from: Int, to: Int) {
        put(spec.copy(body = b))
        this.from = from; this.to = to
        field?.show()
    }

    private fun put(next: TextSpec) {
        host?.takeIf { table != null }?.let { h ->
            val w = TextArt.cell(h, cell, next, typing = true)!!
            thing = w.obj!!; quad = w.quad
            // Tulisannya melewati barisnya: tabelnya tumbuh sekarang juga.
            val r = Tables.rect(h.obj!!, cell)
            if (w.obj.height + h.obj.shape!!.line > r[3] - r[1]) commit()
            return later()
        }
        host?.let { h ->
            val w = TextArt.words(h, next, typing = true)!!
            thing = w.obj!!; quad = w.quad
            return later()
        }
        val o = TextArt.fit(next, typing = true).copy(opacity = thing.opacity)
        quad = ObjectMath.resized(quad, thing.width, thing.height, o.width, o.height)
        thing = o
        later()
    }

    /** Huruf yang baru terunduh mengubah lebar tulisannya. */
    fun refit() { put(spec); field?.show(fresh = true) }

    private val save = Runnable { commit() }
    private fun later() { main.removeCallbacks(save); if (!closed) main.postDelayed(save, IDLE_MS) }

    /** Pasang isinya ke halaman sekarang; semua pemasangan selama kotak ini disunting menjadi satu urungan. */
    fun commit() {
        main.removeCallbacks(save)
        if (closed) return
        val clean = body.clean()
        host?.takeIf { table != null }?.let { h ->
            val old = h.obj!!
            val o = TextArt.fitted(Tables.put(old, cell, if (clean.text.isBlank()) null else spec.copy(body = clean)))
            if (o == old) return
            val next = h.with(o, ObjectMath.resized(h.quad, old.width, old.height, o.width, o.height))
            engine.putShape(layerId!!, h, next, session)
            host = next; table = o
            val w = TextArt.cell(next, cell, spec, typing = true)!!
            thing = w.obj!!; quad = w.quad
            return
        }
        host?.let { h ->
            var o = h.obj!!.copy(text = if (clean.text.isBlank()) null else spec.copy(body = clean))
            if (o == h.obj) return
            // Bentuknya meninggi kalau tulisannya tidak muat lagi.
            val tall = TextArt.roomFor(o); val by = (tall - o.height) / 2
            val q = if (by <= 0f) h.quad else ShapeLines.taller(h.quad, by * ObjectMath.scaleY(h.quad, o.height))
            o = o.copy(height = tall)
            val next = h.with(o, q)
            engine.putShape(layerId!!, h, next, session)
            host = next
            return
        }
        val next = if (clean.text.isBlank()) null else {
            val o = TextArt.fit(spec.copy(body = clean)).copy(opacity = thing.opacity, locked = sent?.obj?.locked == true)
            VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.resized(quad, thing.width, thing.height, o.width, o.height)), seed, obj = o)
        }
        val old = sent
        if (next == null && layerId == null || next != null && old != null && next.obj == old.obj && next.points.contentEquals(old.points)) return
        val new = layerId == null
        layerId = engine.putObject(layerId, seed, next, session)
        sent = next
        if (new) hide()
    }

    /** Halamannya dimuat ulang: kotak di kertas disembunyikan lagi. */
    fun hideAgain() { if (layerId != null) { engine.conceal(null); hide() } }

    /** Selesai menyunting: isinya terpasang dan tampil di kertas. */
    fun finish() {
        if (closed) return
        commit()
        closed = true
        main.removeCallbacks(save)
        engine.conceal(null)
        field?.leave()
    }

    companion object {
        /** Kotak kosong yang baris pertamanya di titik ([x], [y]) dokumen; melebar sampai [right], lalu terlipat. */
        fun fresh(engine: PaintEngine, x: Float, y: Float, right: Float, size: Float, color: Int, font: String): TextEditing {
            val o = TextArt.fit(TextSpec(RichText.plain(""), size, color, font, wrap = size, room = max(size * 4, right - x)), typing = true)
            val top = y - o.height / 2
            return TextEditing(engine, null, null, o, floatArrayOf(x, top, x + o.width, top, x + o.width, top + o.height, x, top + o.height), 0)
        }

        /**
         * Ketikan baru selebar kolom formulir [f], mulai dari isinya di PDF; [pt] = piksel halaman per poin.
         */
        fun form(engine: PaintEngine, f: FormField, pt: Float, color: Int, font: String): TextEditing {
            val value = f.value
            val o = TextArt.fit(f.spec(value, pt, color, font), typing = true)
            val top = f.top(o.height)
            return TextEditing(engine, null, null, o, floatArrayOf(f.box[0], top, f.box[0] + o.width, top, f.box[0] + o.width, top + o.height, f.box[0], top + o.height), value.length)
        }

        /** Sunting [s] di [layerId]; kursornya di huruf yang diketuk ([x], [y]), atau di akhir. */
        fun open(engine: PaintEngine, layerId: String, s: VectorStroke, x: Float? = null, y: Float? = null): TextEditing {
            val own = TextArt.words(s)!!
            return TextEditing(engine, s, layerId, own.obj!!, own.quad.copyOf(), cursorAt(own, x, y), s.takeIf { it.obj!!.shape != null })
        }

        /** Isi sel tabel [s] yang diketuk di ([x], [y]), atau sel pertamanya. [size] = px dokumen, untuk tabel yang masih kosong. */
        fun cell(engine: PaintEngine, layerId: String, s: VectorStroke, x: Float?, y: Float?, size: Float, color: Int, font: String): TextEditing {
            val o = s.obj!!
            val p = if (x == null || y == null) null else ObjectMath.inside(s.quad, o.width, o.height, x, y)
            val cell = if (p == null) 0 else Tables.at(o, p[0], p[1])
            val first = TextSpec(RichText.plain(""), size / ObjectMath.scaleX(s.quad, o.width), color, font, wrap = 1f)
            val w = TextArt.cell(s, cell, Tables.text(o, cell) ?: blankFor(s, cell, first), typing = true)!!
            return TextEditing(engine, s, layerId, w.obj!!, w.quad, cursorAt(w, x, y), s, cell)
        }

        /** Tulisan kosong untuk sel [cell]: gayanya seperti sel berisi terdekat di atas atau di kirinya, atau seperti [like]. */
        private fun blankFor(s: VectorStroke, cell: Int, like: TextSpec): TextSpec {
            val o = s.obj!!; val cols = o.shape!!.cols
            val near = generateSequence(cell - cols) { it - cols }.takeWhile { it >= 0 }.firstNotNullOfOrNull { Tables.text(o, it) }
                ?: (cell - 1 downTo 0).firstNotNullOfOrNull { Tables.text(o, it) } ?: like
            return near.copy(body = RichText.plain("", Para(side = near.body.paras.firstOrNull()?.side ?: TextSide.START)))
        }

        private fun cursorAt(own: VectorStroke, x: Float?, y: Float?): Int {
            val o = own.obj!!; val spec = o.text!!
            val at = (if (x == null || y == null) null else ObjectMath.inside(own.quad, o.width, o.height, x, y)) ?: return spec.body.length
            return TextArt.layout(spec).let { l -> l.getOffsetForHorizontal(l.getLineForVertical((at[1] - spec.pad).roundToInt()), at[0] - spec.pad) }
        }

        /** Mulai menulis di dalam bentuk [s] yang masih kosong. */
        fun inside(engine: PaintEngine, layerId: String, s: VectorStroke, size: Float, color: Int, font: String): TextEditing {
            val spec = TextSpec(RichText.plain("", Para(side = TextSide.CENTER)), size / ObjectMath.scaleX(s.quad, s.obj!!.width), color, font, wrap = size)
            val w = TextArt.words(s, spec, typing = true)!!
            return TextEditing(engine, s, layerId, w.obj!!, w.quad, 0, s)
        }

        private const val IDLE_MS = 1200L
        /** Jarak tepi kotak berwarna ke tulisannya, kali ukuran huruf. */
        const val PAD = 0.45f
    }
}

/** Wadah [PageField] selebar kanvas. Sentuhan di luar kotak teksnya diteruskan ke kanvas di bawahnya. */
internal class TextStage(context: Context) : FrameLayout(context) {
    init { clipChildren = false; clipToPadding = false }
}

/** Gambar yang diterima dari papan ketik dan clipboard. */
private val PICTURES = arrayOf("image/gif", "image/png", "image/webp", "image/jpeg")

/** Kolom isian yang tampil persis seperti teks di kertas: ditata dalam px dokumen, lalu digeser, diputar, dan diperbesar seperti halamannya. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class PageField(context: Context, private val model: TextEditing) : EditText(context, null, 0) {
    /** Perubahan dari sini sendiri, bukan ketikan. Menyala sejak dibuat: kolom yang masih kosong melaporkan kursor 0. */
    private var own = true
    private var shownScale = 0f

    init {
        setEditableFactory(object : Editable.Factory() { override fun newEditable(source: CharSequence): Editable = Marked(source) })
        setText("", BufferType.EDITABLE)
        background = null
        includeFontPadding = false
        isFallbackLineSpacing = true
        breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        gravity = Gravity.TOP or Gravity.START
        isFocusable = true; isFocusableInTouchMode = true; isClickable = true; isLongClickable = true
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        highlightColor = (Accent.toArgbInt() and 0xFFFFFF) or 0x44000000
        pivotX = 0f; pivotY = 0f
        val ink = TextArt.paint(model.spec)
        paint.flags = ink.flags
        paint.hinting = ink.hinting
        isElegantTextHeight = false
        letterSpacing = 0f
        ViewCompat.setOnReceiveContentListener(this, PICTURES) { _, all ->
            val parts = all.partition { it.uri != null }
            val take = model.onPicture
            parts.first?.let { p -> if (take != null) p.clip.getItemAt(0).uri?.let { uri -> post { take(uri, p) } } }
            parts.second
        }
        addTextChangedListener(object : TextWatcher {
            private var start = 0; private var before = 0; private var added = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (own) return
                this.start = start; this.before = before; added = s.subSequence(start, start + count).toString()
            }
            override fun afterTextChanged(s: Editable) {
                if (own) return
                thinTyping(s)
                model.typed(start, before, added)
                if (s.length == model.body.length) TextArt.dress(s, model.spec)
                fitBox()
                report()
            }
        })
        show()
    }

    /** Tanda ejaan dan garis kata yang sedang diketik setebal di layar biasa, seberapa pun kolom ini diperbesar. */
    private inner class Marked(source: CharSequence) : SpannableStringBuilder(source) {
        override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) =
            super.setSpan(if (what is SuggestionSpan && what !is Mark) Mark(what) else if (what is UnderlineSpan && what !is Typing) Typing() else what, start, end, flags)
    }

    private inner class Typing : UnderlineSpan() {
        override fun updateDrawState(p: TextPaint) { p.underlineColor = p.color; p.underlineThickness = resources.displayMetrics.density / max(1f, shownScale) }
    }

    /** Garis dari papan ketik yang masuk bersama hurufnya, tidak lewat [Marked.setSpan]. */
    private fun thinTyping(s: Editable) = s.getSpans(0, s.length, UnderlineSpan::class.java).forEach {
        if (it !is Typing) { val a = s.getSpanStart(it); val b = s.getSpanEnd(it); val f = s.getSpanFlags(it); s.removeSpan(it); s.setSpan(it, a, b, f) }
    }

    private inner class Mark(s: SuggestionSpan) : SuggestionSpan(context, s.localeObject, s.suggestions, s.flags, null) {
        override fun updateDrawState(p: TextPaint) {
            super.updateDrawState(p)
            if (p.underlineColor != 0) p.underlineThickness = 2f * resources.displayMetrics.density / max(1f, shownScale)
        }
    }

    /** Samakan dengan isi model: hanya huruf yang berbeda yang diganti, supaya papan ketik tidak kehilangan tempatnya. */
    fun show(fresh: Boolean = false) {
        val spec = model.spec
        own = true
        if (filters.firstOrNull()?.let { (it as? InputFilter.LengthFilter)?.max } != model.limit) filters = arrayOf(InputFilter.LengthFilter(model.limit))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, spec.size)
        setTextColor(spec.color)
        typeface = TextArt.typeface(spec.font)
        setLineSpacing(0f, spec.spacing)
        // Selama masih kosong belum ada paragraf yang diratakan: kursornya mengikuti ini.
        val side = when (spec.body.paras.firstOrNull()?.side) { TextSide.CENTER -> Gravity.CENTER_HORIZONTAL; TextSide.END -> Gravity.END; else -> Gravity.START }
        if (gravity != Gravity.TOP or side) gravity = Gravity.TOP or side
        val now = text
        val want = spec.body.text
        if (now.toString() != want) {
            val head = now.toString().commonPrefixWith(want).length
            val tail = now.substring(head).commonSuffixWith(want.substring(head)).length
            now.replace(head, now.length - tail, want, head, want.length - tail)
            input()?.restartInput(this)
        }
        if (fresh) now.getSpans(0, now.length, TextArt.Mine::class.java).forEach(now::removeSpan)
        TextArt.dress(now, spec)
        setSelection(model.from.coerceIn(0, now.length), model.to.coerceIn(0, now.length))
        own = false
        fitBox()
        invalidate()
        report()
    }

    private fun fitBox() {
        val pad = model.spec.pad.roundToInt()
        if (paddingLeft != pad) setPadding(pad, pad, pad, pad)
        val w = ceil(model.spec.wrap).toInt() + pad * 2; val h = ceil(model.thing.height).toInt()
        val lp = layoutParams
        if (lp == null) layoutParams = FrameLayout.LayoutParams(w, h) else if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; requestLayout() }
    }

    /** [m] = px kotak teks -> px wadahnya. */
    fun place(m: Matrix) {
        val v = FloatArray(9).also(m::getValues)
        val sx = max(1e-4f, hypot(v[0], v[3]))
        scaleX = sx
        scaleY = (v[0] * v[4] - v[1] * v[3]) / sx
        rotation = Math.toDegrees(atan2(v[3].toDouble(), v[0].toDouble())).toFloat()
        translationX = v[2]; translationY = v[5]
        if (kotlin.math.abs(sx - shownScale) > shownScale * 0.05f) {
            shownScale = sx
            // Tebal kursor di layar tetap, berapa pun zoom-nya.
            textCursorDrawable = GradientDrawable().apply { setColor(Accent.toArgbInt()); setSize(max(1, (2f * resources.displayMetrics.density / sx).roundToInt()), 0) }
        }
    }

    /** Fokusnya baru diminta setelah terpasang di jendela: sebelum itu Compose tidak tahu dan tombol papan ketik fisik lari ke tempat lain. */
    fun open() = run {
        post {
            if (model.closed || !isAttachedToWindow) return@post
            requestFocus()
            // Selama lembar lain masih menutup, Android mengabaikan permintaan ini: diulang begitu jendelanya aktif lagi.
            late = !hasWindowFocus()
            if (!late) input()?.showSoftInput(this, 0)
        }
    }
    private var late = false
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && late) open()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); open() }

    fun leave() { input()?.hideSoftInputFromWindow(windowToken, 0) }

    private fun input() = context.getSystemService(InputMethodManager::class.java)

    private fun report() = post {
        val l = layout ?: return@post
        val at = selectionEnd.coerceIn(0, l.text.length)
        val line = l.getLineForOffset(at)
        val x = l.getPrimaryHorizontal(at) + paddingLeft
        model.caret = RectF(x, l.getLineTop(line).toFloat() + paddingTop, x, l.getLineBottom(line).toFloat() + paddingTop)
    }

    /** Android memindahkan kursornya ke depan begitu fokusnya didapat; letak yang diminta dipertahankan. */
    override fun onFocusChanged(focused: Boolean, direction: Int, previous: Rect?) {
        own = true
        super.onFocusChanged(focused, direction, previous)
        val n = text.length
        if (focused) setSelection(model.from.coerceIn(0, n), model.to.coerceIn(0, n))
        own = false
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        // Dipanggil juga dari konstruktor kelas induknya, sebelum [model] terisi.
        @Suppress("SENSELESS_COMPARISON")
        if (model == null || own || start < 0) return
        model.selected(start, end)
        report()
    }

    override fun onDraw(canvas: Canvas) {
        TextArt.background(canvas, model.spec, width.toFloat(), height.toFloat())
        super.onDraw(canvas)
    }

    // Kotaknya selalu sebesar isinya dan halamannya digeser sendiri oleh editor, jadi tidak ada yang perlu digulir.
    override fun scrollTo(x: Int, y: Int) = super.scrollTo(0, 0)
    override fun bringPointIntoView(offset: Int) = false
    override fun requestRectangleOnScreen(rectangle: Rect?, immediate: Boolean) = false

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        android.R.id.undo -> { model.undo(); true }
        android.R.id.redo -> { model.redo(); true }
        // Gaya dari aplikasi lain tidak ikut: hurufnya mengikuti kotak ini.
        android.R.id.paste -> super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        else -> super.onTextContextMenuItem(id)
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val shift = e.isShiftPressed
        if (e.isCtrlPressed) when (code) {
            KeyEvent.KEYCODE_Z -> { if (shift) model.redo() else model.undo(); return true }
            KeyEvent.KEYCODE_Y -> { model.redo(); return true }
            KeyEvent.KEYCODE_B -> { model.on { it.bold }.let { on -> model.restyle { it.copy(bold = !on) } }; return true }
            KeyEvent.KEYCODE_I -> { model.on { it.italic }.let { on -> model.restyle { it.copy(italic = !on) } }; return true }
            KeyEvent.KEYCODE_U -> { model.on { it.underline }.let { on -> model.restyle { it.copy(underline = !on) } }; return true }
        }
        if (code == KeyEvent.KEYCODE_TAB && model.table != null) { model.step(if (shift) -1 else 1); return true }
        if (code == KeyEvent.KEYCODE_TAB) { model.indent(if (shift) -1 else 1); return true }
        if (code == KeyEvent.KEYCODE_DEL && selectionStart == 0 && selectionEnd == 0 && model.eraseAtStart()) return true
        return super.onKeyDown(code, e)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs)?.let {
            // Sejak Android 12, TextView menerima gambar dari papan ketik tanpa bantuan.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return@let it
            EditorInfoCompat.setContentMimeTypes(outAttrs, PICTURES)
            InputConnectionCompat.createWrapper(this, it, outAttrs)
        } ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun deleteSurroundingText(before: Int, after: Int) =
                before > 0 && selectionStart == 0 && selectionEnd == 0 && model.eraseAtStart() || super.deleteSurroundingText(before, after)
        }
    }

    /** Menu salin-tempel sistem tidak tahu kotak ini diperkecil dan diputar: letaknya dihitungkan. */
    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? = super.startActionMode(object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu) = callback.onCreateActionMode(mode, menu)
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = callback.onPrepareActionMode(mode, menu)
        override fun onActionItemClicked(mode: ActionMode, item: android.view.MenuItem) = callback.onActionItemClicked(mode, item)
        override fun onDestroyActionMode(mode: ActionMode) = callback.onDestroyActionMode(mode)
        override fun onGetContentRect(mode: ActionMode, view: View, out: Rect) {
            if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, out) else super.onGetContentRect(mode, view, out)
            val r = RectF(out)
            Matrix().apply { setScale(scaleX, scaleY); postRotate(rotation) }.mapRect(r)
            r.roundOut(out)
        }
    }, type)
}

private fun Color.toArgbInt() = (alpha * 255).roundToInt() shl 24 or ((red * 255).roundToInt() shl 16) or ((green * 255).roundToInt() shl 8) or (blue * 255).roundToInt()
