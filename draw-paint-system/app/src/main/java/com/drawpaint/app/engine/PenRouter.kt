package com.drawpaint.app.engine

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * Menyalurkan sentuhan di tingkat jendela, sebelum Compose. Pen selalu didahulukan:
 * - di mana pun pen mendarat, sentuhan jari yang sudah menempel dan yang menyusul dianggap telapak sampai diangkat. Telapak
 *   tidak sampai ke kanvas maupun ke tombol. Tanpa ini Compose membatalkan ketukan pen, karena event dari dua perangkat
 *   masukan datang bergantian;
 * - begitu pen mulai menulis di kanvas, event-nya langsung dikirim ke kanvas tanpa lewat Compose, supaya lebih cepat.
 *
 * Sentuhan sisanya tetap lewat Compose, dengan telapak dikeluarkan dari event-nya.
 */
object PenRouter {
    private class Claim(val view: View, val engine: PaintEngine, val device: Int, val pointer: Int)

    private val canvases = LinkedHashMap<View, PaintEngine>()
    private var claim: Claim? = null
    private var fresh = false
    private val active = LinkedHashSet<Long>()
    private val palms = HashSet<Long>()
    /** Pen yang sedang menyentuh layar, di kanvas atau di tombol. */
    private var pen: Long? = null
    private var penUpAt = -BUSY_MS

    fun attach(view: View, engine: PaintEngine) { canvases[view] = engine }

    fun detach(view: View) {
        val engine = canvases.remove(view)
        if (last === engine) last = null
        if (claim?.view === view) claim = null
        if (doubt?.engine === engine) { main.removeCallbacks(doubt!!); doubt = null }
    }

    /** Dipanggil kanvas saat pen mulai menulis. */
    fun claim(view: View, engine: PaintEngine, device: Int, pointer: Int) {
        if (view !in canvases) return
        claim = Claim(view, engine, device, pointer)
        last = engine
        fresh = true
    }

    /** Event untuk [engine] sedang dikirim langsung; yang datang lewat Compose hanya sisa pembatalan. */
    fun holds(engine: PaintEngine) = claim?.engine === engine && !fresh

    fun dispatch(e: MotionEvent, ui: (MotionEvent) -> Boolean): Boolean {
        val action = e.actionMasked
        val idx = e.actionIndex
        val key = TouchArbiter.key(e.deviceId, e.getPointerId(idx))
        probe?.pen(e)
        if (action == MotionEvent.ACTION_DOWN) {
            doubt?.settle(keep = e.deviceId != doubt?.device && e.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER)
            forget(e.deviceId)
            if (claim?.device == e.deviceId) claim = null
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            when (e.getToolType(idx)) {
                MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> {
                    // Tombol yang tertekan telapak dan gestur jari yang sedang jalan dibatalkan.
                    if (active.any { it !in palms }) cancelUi(e, ui)
                    palms.addAll(active)
                    pen = key
                }
                MotionEvent.TOOL_TYPE_FINGER, TOOL_TYPE_PALM -> if (pen != null || e.eventTime - penUpAt < BUSY_MS) palms.add(key)
            }
            active.add(key)
        }

        val held = claim
        var handled = false
        if (held != null && held.device == e.deviceId && action == MotionEvent.ACTION_CANCEL) {
            // Dibatalkan karena telapak datang, atau karena sistem mengambil alih? Event berikutnya yang menjawab.
            doubt = Doubt(held.engine, e).also { main.postDelayed(it, DOUBT_MS) }
            claim = null
            handled = true
        } else if (held != null && held.device == e.deviceId) {
            only(e) { it == held.pointer }?.let { own ->
                held.view.getLocationInWindow(at)
                val local = if (own === e) MotionEvent.obtain(e) else own
                local.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
                held.engine.onTouchEvent(local)
                local.recycle()
                handled = true
            }
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) && e.getPointerId(idx) == held.pointer) claim = null
        }

        only(e) { id -> TouchArbiter.key(e.deviceId, id) !in palms && !(held != null && held.device == e.deviceId && held.pointer == id) }?.let { rest ->
            handled = ui(rest) || handled
            if (rest !== e) rest.recycle()
        }
        if (fresh) {
            // Mulai sekarang pen ini dikirim langsung; Compose tidak akan melihat akhirnya.
            fresh = false
            cancelUi(e, ui)
        } else if (key == pen && held == null && action != MotionEvent.ACTION_MOVE) {
            canvases.forEach { (view, engine) ->
                view.getLocationInWindow(at)
                engine.onPenElsewhere(e.getX(idx) - at[0], e.getY(idx) - at[1], e.eventTime)
            }
        }

        val ignored = rest(e)
        when (action) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pen?.let { TouchArbiter.deviceOf(it) } == e.deviceId) penUpAt = e.eventTime
                forget(e.deviceId)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (key == pen) { pen = null; penUpAt = e.eventTime }
                active.remove(key); palms.remove(key)
            }
        }
        return handled || ignored
    }

    private val at = IntArray(2)
    private val main = Handler(Looper.getMainLooper())
    private var doubt: Doubt? = null

    /**
     * Goresan pen yang aliran sentuhnya dibatalkan sistem. Bila sentuhan jari langsung menyusul dari perangkat lain, pembatalan
     * itu karena telapak dan goresannya disimpan. Kalau tidak, sistem memang mengambil alih dan goresannya dibuang.
     */
    private class Doubt(val engine: PaintEngine, cancel: MotionEvent) : Runnable {
        val device = cancel.deviceId
        private val event = MotionEvent.obtain(cancel)
        override fun run() = settle(keep = false)

        fun settle(keep: Boolean) {
            main.removeCallbacks(this)
            if (doubt === this) doubt = null
            if (keep) engine.interrupted() else engine.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun cancelUi(e: MotionEvent, ui: (MotionEvent) -> Boolean) {
        val cancel = MotionEvent.obtain(e.downTime, e.eventTime, MotionEvent.ACTION_CANCEL, e.x, e.y, 0)
        ui(cancel)
        cancel.recycle()
    }

    /** Event pena yang tidak menyentuh layar: melayang, atau tombolnya ditekan. True = sudah dipakai. */
    fun generic(e: MotionEvent): Boolean {
        val type = e.getToolType(0)
        if (type != MotionEvent.TOOL_TYPE_STYLUS && type != MotionEvent.TOOL_TYPE_ERASER) return false
        probe?.pen(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT -> Unit
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                val which = when (e.actionButton) {
                    MotionEvent.BUTTON_STYLUS_PRIMARY, MotionEvent.BUTTON_SECONDARY -> 1
                    MotionEvent.BUTTON_STYLUS_SECONDARY -> 2
                    else -> return false
                }
                return probe == null && !covered && target()?.onPenButton(which, e.actionMasked == MotionEvent.ACTION_BUTTON_PRESS, asKey = false) == true
            }
            else -> return false
        }
        if (covered) return false
        for ((view, engine) in canvases) {
            view.getLocationInWindow(at)
            val x = e.x - at[0]; val y = e.y - at[1]
            val inside = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT && x >= 0 && y >= 0 && x < view.width && y < view.height
            if (inside) last = engine
            engine.onHover(x, y, e.eventTime, inside, type == MotionEvent.TOOL_TYPE_ERASER)
        }
        return false
    }

    /** Halaman uji pena ikut melihat event pena dan tombolnya, tanpa menjalankan tugas tombolnya. */
    interface Probe {
        fun pen(e: MotionEvent) {}
        /** True = tombol ini sudah dipakai halaman uji. */
        fun key(e: KeyEvent): Boolean = false
    }
    var probe: Probe? = null

    /** Kanvas sedang tertutup layar lain (pengaturan): kursor dan tombol pena tidak diteruskan ke sana. */
    var covered = false

    /** Kanvas yang terakhir disentuh atau dilayangi pena (layar bisa menampilkan dua buku). */
    private var last: PaintEngine? = null
    private fun target() = last?.takeIf { it in canvases.values } ?: canvases.values.lastOrNull()

    /** Tombol pena standar Android 14 ke atas. */
    val DEFAULT_KEYS = mapOf(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY to 1, KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY to 2)
    /** Kode tombol keyboard -> tombol pena (1 atau 2), untuk pena Bluetooth yang mengirim tombolnya seperti keyboard. */
    var keys: Map<Int, Int> = DEFAULT_KEYS

    fun key(e: KeyEvent): Boolean {
        if (probe?.key(e) == true) return true
        val which = keys[e.keyCode] ?: return false
        if (covered) return false
        val engine = target() ?: return false
        return if (e.repeatCount > 0) true else engine.onPenButton(which, e.action == KeyEvent.ACTION_DOWN, asKey = true)
    }


    /** Semua sentuhan di event ini telapak: sudah ditangani dengan diabaikan. */
    private fun rest(e: MotionEvent) = (0 until e.pointerCount).all { TouchArbiter.key(e.deviceId, e.getPointerId(it)) in palms }

    private fun forget(device: Int) {
        if (pen?.let { TouchArbiter.deviceOf(it) } == device) pen = null
        active.removeAll { TouchArbiter.deviceOf(it) == device }
        palms.removeAll { TouchArbiter.deviceOf(it) == device }
    }

    /**
     * Event yang hanya berisi pointer pilihan [keep], dengan aksi yang disesuaikan (pointer pertama yang tersisa = DOWN,
     * yang terakhir = UP). Null bila tidak ada yang relevan; event aslinya bila semuanya dipakai.
     */
    private fun only(e: MotionEvent, keep: (Int) -> Boolean): MotionEvent? {
        val kept = (0 until e.pointerCount).filter { keep(e.getPointerId(it)) }
        if (kept.isEmpty()) return null
        if (kept.size == e.pointerCount) return e
        val action = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val at = kept.indexOf(e.actionIndex)
                if (at < 0) return null
                val down = e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN
                when {
                    kept.size == 1 -> if (down) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP
                    else -> (if (down) MotionEvent.ACTION_POINTER_DOWN else MotionEvent.ACTION_POINTER_UP) or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
            }
            else -> e.actionMasked
        }
        // Koordinat layar dipertahankan: Compose memakainya untuk mencari komponen yang disentuh.
        val dx = e.rawX - e.x; val dy = e.rawY - e.y
        val props = Array(kept.size) { MotionEvent.PointerProperties().also { p -> e.getPointerProperties(kept[it], p) } }
        fun coords(h: Int) = Array(kept.size) {
            MotionEvent.PointerCoords().also { c ->
                if (h < 0) e.getPointerCoords(kept[it], c) else e.getHistoricalPointerCoords(kept[it], h, c)
                c.x += dx; c.y += dy
            }
        }
        val hist = e.historySize
        val out = MotionEvent.obtain(
            e.downTime, if (hist > 0) e.getHistoricalEventTime(0) else e.eventTime, action, kept.size, props, coords(if (hist > 0) 0 else -1),
            e.metaState, e.buttonState, e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags,
        )
        for (h in 1 until hist) out.addBatch(e.getHistoricalEventTime(h), coords(h), e.metaState)
        if (hist > 0) out.addBatch(e.eventTime, coords(-1), e.metaState)
        out.offsetLocation(-dx, -dy)
        return out
    }

    /** MotionEvent.TOOL_TYPE_PALM; tidak tersedia untuk umum di SDK. */
    private const val TOOL_TYPE_PALM = 5
    /** Jari yang menyentuh sesaat setelah pen diangkat hampir pasti telapak yang bergeser. */
    private const val BUSY_MS = 120L
    private const val DOUBT_MS = 48L
}
