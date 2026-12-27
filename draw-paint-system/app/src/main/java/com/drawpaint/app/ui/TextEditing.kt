package com.drawpaint.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.text.LineBreaker
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.TextWatcher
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
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeLines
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
internal class TextEditing(private val engine: PaintEngine, start: VectorStroke?, private var layerId: String?, first: PageObject, firstQuad: FloatArray, cursor: Int, host: VectorStroke? = null) {
    private val seed = start?.seed ?: engine.newObjectSeed()
    private val session = System.nanoTime()
    private val main = Handler(Looper.getMainLooper())

    var thing by mutableStateOf(first)
        private set
    var quad by mutableStateOf(firstQuad)
        private set
    var from by mutableIntStateOf(cursor)
        private set
    var to by mutableIntStateOf(cursor)
        private set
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

    init { hide() }

    private fun hide() { layerId?.let { engine.conceal(it, seed, words = host != null) } }

    // ---------------------------------------------------------------- ketikan

    fun typed(start: Int, removed: Int, added: String) {
        val t = TextTyping.type(body, start, removed, added, typing)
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
    val style: CharStyle get() = typing ?: if (from == to) body.typingStyle(from) else body.styleAt(from)
    val para: Para get() = body.paras[body.paraAt(from)]
    val font get() = style.font ?: spec.font
    val size get() = style.size ?: spec.size
    val color get() = style.color ?: spec.color

    fun on(test: (CharStyle) -> Boolean) = typing?.let(test) ?: body.all(from, to, test)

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

    private class Snap(val thing: PageObject, val quad: FloatArray, val from: Int, val to: Int)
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
            past.add(Snap(thing, quad, from, to))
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
        b.add(Snap(thing, quad, from, to))
        lastKind = 0; typing = null
        thing = s.thing; quad = s.quad; from = s.from; to = s.to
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

        /** Sunting [s] di [layerId]; kursornya di huruf yang diketuk ([x], [y]), atau di akhir. */
        fun open(engine: PaintEngine, layerId: String, s: VectorStroke, x: Float? = null, y: Float? = null): TextEditing {
            val own = TextArt.words(s)!!
            val o = own.obj!!
            val spec = o.text!!
            val at = if (x == null || y == null) null else ObjectMath.inside(own.quad, o.width, o.height, x, y)
            val cursor = if (at == null) spec.body.length else TextArt.layout(spec).let { l -> l.getOffsetForHorizontal(l.getLineForVertical((at[1] - spec.pad).roundToInt()), at[0] - spec.pad) }
            return TextEditing(engine, s, layerId, o, own.quad.copyOf(), cursor, s.takeIf { it.obj!!.shape != null })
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

/** Kolom isian yang tampil persis seperti teks di kertas: ditata dalam px dokumen, lalu digeser, diputar, dan diperbesar seperti halamannya. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class PageField(context: Context, private val model: TextEditing) : EditText(context, null, 0) {
    private var own = false
    private var shownScale = 0f

    init {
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
        filters = arrayOf(InputFilter.LengthFilter(RichText.MAX_LENGTH))
        highlightColor = (Accent.toArgbInt() and 0xFFFFFF) or 0x44000000
        pivotX = 0f; pivotY = 0f
        val ink = TextArt.paint(model.spec)
        paint.flags = ink.flags
        paint.hinting = ink.hinting
        isElegantTextHeight = false
        letterSpacing = 0f
        addTextChangedListener(object : TextWatcher {
            private var start = 0; private var before = 0; private var added = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (own) return
                this.start = start; this.before = before; added = s.subSequence(start, start + count).toString()
            }
            override fun afterTextChanged(s: Editable) {
                if (own) return
                model.typed(start, before, added)
                if (s.length == model.body.length) TextArt.dress(s, model.spec)
                fitBox()
                report()
            }
        })
        show()
    }

    /** Samakan dengan isi model: hanya huruf yang berbeda yang diganti, supaya papan ketik tidak kehilangan tempatnya. */
    fun show(fresh: Boolean = false) {
        val spec = model.spec
        own = true
        setTextSize(TypedValue.COMPLEX_UNIT_PX, spec.size)
        setTextColor(spec.color)
        typeface = TextArt.typeface(spec.font)
        setLineSpacing(0f, spec.spacing)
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
    fun open() = run { post { if (!model.closed && isAttachedToWindow) { requestFocus(); input()?.showSoftInput(this, 0) } } }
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
        if (code == KeyEvent.KEYCODE_TAB) { model.indent(if (shift) -1 else 1); return true }
        if (code == KeyEvent.KEYCODE_DEL && selectionStart == 0 && selectionEnd == 0 && model.eraseAtStart()) return true
        return super.onKeyDown(code, e)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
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
