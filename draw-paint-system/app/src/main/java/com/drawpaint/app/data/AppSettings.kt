package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.Context
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.InputMode
import com.drawpaint.app.engine.PalmGuard
import com.drawpaint.app.engine.PressureProfile
import com.drawpaint.app.engine.Smoothing
import com.drawpaint.app.engine.StabilizerMode
import org.json.JSONArray
import org.json.JSONObject
import com.drawpaint.app.data.cloud.TabPrefs
import com.drawpaint.app.engine.PageFlow
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec

/** UX-04: workspace tersimpan (alat di toolbar, brush, stabilizer). */
data class Workspace(
    val name: String,
    val toolbar: List<String>,
    val brushId: String,
    val stabilizer: StabilizerMode,
    val stabilizerStrength: Float,
    val quickShape: Boolean,
)

/** Halaman terakhir sebuah buku dan kapan dibuka. [index] dipakai kalau halamannya sudah tidak ada. */
data class LastPage(val pageId: String, val index: Int, val at: Long) {
    fun indexIn(nb: Notebook): Int = nb.pages.indexOf(pageId).takeIf { it >= 0 } ?: index.coerceIn(0, maxOf(0, nb.pages.lastIndex))

    companion object {
        /** Buku untuk "Lanjut": yang terakhir dibuka di perangkat ini, atau yang terakhir berubah kalau belum pernah ada. */
        fun latest(books: List<Notebook>, pages: Map<String, LastPage>): Notebook? =
            books.filter { it.id in pages }.maxByOrNull { pages.getValue(it.id).at } ?: books.maxByOrNull { it.updatedAt }
    }
}

/** Pengaturan aplikasi di SharedPreferences. */
class AppSettings(context: Context) : TabPrefs {
    private val prefs = context.getSharedPreferences("draw_paint", Context.MODE_PRIVATE)

    /** Tempat terakhir di papan tulis [page] (x, y, zoom) di perangkat ini. */
    fun boardSpot(page: String): FloatArray? = prefs.getString("spot_$page", null)?.split(' ')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 3 }?.toFloatArray()
    fun setBoardSpot(page: String, at: FloatArray) = prefs.edit().putString("spot_$page", at.joinToString(" ")).apply()
    /** Peta kecil papan tulis ditampilkan. */
    var boardMap: Boolean
        get() = prefs.getBoolean("board_map", true)
        set(v) = prefs.edit().putBoolean("board_map", v).apply()

    /** Siapa yang menulis di kanvas. Sebelum 0.11 hanya ada sakelar "jari ikut menggambar"; pilihan lamanya tetap berlaku. */
    var inputMode: InputMode
        get() = InputMode.entries.firstOrNull { it.name == prefs.getString("input_mode", null) } ?: when {
            !prefs.contains("finger_draws") -> InputMode.AUTO
            prefs.getBoolean("finger_draws", false) -> InputMode.PEN_FINGER
            else -> InputMode.PEN_NAVIGATE
        }
        set(v) = prefs.edit().putString("input_mode", v.name).apply()

    /** Kepekaan penolakan telapak. */
    var palmGuard: PalmGuard
        get() = PalmGuard.entries.firstOrNull { it.name == prefs.getString("palm_guard", null) } ?: PalmGuard.NORMAL
        set(v) = prefs.edit().putString("palm_guard", v.name).apply()

    /** Siapa yang setuju halamannya dikirim ke layanan AI mana (NoteAi.Offer.consent); kosong = belum. */
    var aiConsent: String
        get() = prefs.getString("ai_consent", "").orEmpty()
        set(v) = prefs.edit().putString("ai_consent", v).apply()

    /** Bahasa tujuan terjemahan yang terakhir dipilih; kosong = bahasa aplikasinya. */
    var translateTo: String
        get() = prefs.getString("translate_to", "").orEmpty()
        set(v) = prefs.edit().putString("translate_to", v).apply()

    /** Lingkaran ujung pena saat pen melayang. */
    var hoverCursor: Boolean
        get() = prefs.getBoolean("hover_cursor", true)
        set(v) = prefs.edit().putBoolean("hover_cursor", v).apply()

    /** Pen pernah dipakai di perangkat ini. */
    var penSeen: Boolean
        get() = prefs.getBoolean("pen_seen", false)
        set(v) = prefs.edit().putBoolean("pen_seen", v).apply()

    /** Tampilan: SYSTEM, LIGHT, atau DARK. */
    var theme: String
        get() = prefs.getString("theme", null) ?: "SYSTEM"
        set(v) = prefs.edit().putString("theme", v).apply()

    /** Warna aksen aplikasi (nama ui.AccentChoice). */
    var accent: String
        get() = prefs.getString("accent", null) ?: "INDIGO"
        set(v) = prefs.edit().putString("accent", v).apply()

    /** Getaran ringan saat memilih sesuatu. */
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(v) = prefs.edit().putBoolean("haptics", v).apply()

    var prediction: Boolean
        get() = prefs.getBoolean("prediction", true)
        set(v) = prefs.edit().putBoolean("prediction", v).apply()

    var showLatency: Boolean
        get() = prefs.getBoolean("show_latency", false)
        set(v) = prefs.edit().putBoolean("show_latency", v).apply()

    /** Karya yang sedang dibuka; dipakai untuk pemulihan setelah crash atau dimatikan sistem (FL-02). */
    var openArtworkId: String?
        get() = prefs.getString("open_artwork", null)
        set(v) = prefs.edit().putString("open_artwork", v).apply()

    var lastBrushId: String
        get() = prefs.getString("last_brush", "pencil") ?: "pencil"
        set(v) = prefs.edit().putString("last_brush", v).apply()

    var lastColor: Int
        get() = prefs.getInt("last_color", 0xFF1B1B1F.toInt())
        set(v) = prefs.edit().putInt("last_color", v).apply()

    /** CL-03: 20 warna terakhir. */
    var recentColors: List<Int>
        get() = prefs.getString("recent_colors", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getInt(it) } } }.getOrNull()
        } ?: emptyList()
        set(v) = prefs.edit().putString("recent_colors", JSONArray(v.take(20)).toString()).apply()

    fun brushSize(id: String, default: Float) = prefs.getFloat("size_$id", default)
    fun setBrushSize(id: String, size: Float) = prefs.edit().putFloat("size_$id", size).apply()
    fun brushFlow(id: String, default: Float) = prefs.getFloat("flow_$id", default)
    fun setBrushFlow(id: String, flow: Float) = prefs.edit().putFloat("flow_$id", flow).apply()

    // ---------------------------------------------------------------- profil tekanan (IN-05)

    /** Pilihan bawaan, lalu hasil kalibrasi pengguna. */
    var pressureProfiles: List<PressureProfile>
        get() {
            val s = prefs.getString("pressure_profiles", null) ?: return PressureProfile.presets
            val list = runCatching {
                val a = JSONArray(s)
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    PressureProfile(o.getString("id"), o.getString("name"),
                        o.getDouble("min").toFloat(), o.getDouble("max").toFloat(), o.optDouble("gamma", 1.0).toFloat())
                }
            }.getOrDefault(emptyList())
            return PressureProfile.presets + list.filter { p -> PressureProfile.presets.none { it.id == p.id } }
        }
        set(v) {
            val a = JSONArray()
            v.filter { p -> PressureProfile.presets.none { it.id == p.id } }.forEach { p ->
                a.put(JSONObject().put("id", p.id).put("name", p.name).put("min", p.min.toDouble())
                    .put("max", p.max.toDouble()).put("gamma", p.gamma.toDouble()))
            }
            prefs.edit().putString("pressure_profiles", a.toString()).apply()
        }

    var activeProfileId: String
        get() = prefs.getString("active_profile", PressureProfile.Default.id) ?: PressureProfile.Default.id
        set(v) = prefs.edit().putString("active_profile", v).apply()

    /** Pena (deskriptor InputDevice) yang selalu mengirim tekanan yang sama. */
    var fixedPens: Set<String>
        get() = prefs.getStringSet("fixed_pens", null)?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("fixed_pens", v).apply()

    /** Huruf ([com.drawpaint.app.engine.TextArt.fonts]), ukuran (pt), dan warna teks ketikan berikutnya. */
    /** Gaya bentuk di buku catatan; tebal garisnya dalam milimeter, warna [QuickPen.PAPER_INK] mengikuti kertas. */
    var shapeStyle: ShapeSpec
        get() = prefs.getString("shape_style", null)?.let { runCatching { ObjectCodec.shape(JSONObject(it)) }.getOrNull() }
            ?: ShapeSpec(ShapeKind.RECT, QuickPen.PAPER_INK, 0.5f)
        set(v) = prefs.edit().putString("shape_style", ObjectCodec.shape(v).toString()).apply()
    /** Format ekspor terakhir, untuk buku dan untuk sketsa. */
    fun exportFormat(book: Boolean): String? = prefs.getString(if (book) "export_book" else "export_sketch", null)
    fun setExportFormat(book: Boolean, v: String) = prefs.edit().putString(if (book) "export_book" else "export_sketch", v).apply()
    var straightMarker: Boolean
        get() = prefs.getBoolean("straight_marker", false)
        set(v) = prefs.edit().putBoolean("straight_marker", v).apply()
    var textFont: String
        get() = prefs.getString("text_font", null).orEmpty()
        set(v) = prefs.edit().putString("text_font", v).apply()
    var textSize: Float
        get() = prefs.getFloat("text_size", 14f)
        set(v) = prefs.edit().putFloat("text_size", v).apply()
    var textColor: Int
        get() = prefs.getInt("text_color", QuickPen.PAPER_INK)
        set(v) = prefs.edit().putInt("text_color", v).apply()

    /** Jenis pena dan pensil yang terakhir dipakai di buku catatan. */
    var penType: String
        get() = prefs.getString("pen_type", null) ?: BrushPresets.notePen.id
        set(v) = prefs.edit().putString("pen_type", v).apply()
    var pencilType: String
        get() = prefs.getString("pencil_type", null) ?: BrushPresets.notePencil.id
        set(v) = prefs.edit().putString("pencil_type", v).apply()

    var smoothing: Smoothing
        get() = Smoothing.entries.firstOrNull { it.name == prefs.getString("smoothing", null) } ?: Smoothing.LOW
        set(v) = prefs.edit().putString("smoothing", v.name).apply()

    // ---------------------------------------------------------------- input & gestur (IN-06, IN-07, UX-02)

    var penButton: PenButtonAction
        get() = PenButtonAction.entries.firstOrNull { it.name == prefs.getString("pen_button", null) } ?: PenButtonAction.ERASER
        set(v) = prefs.edit().putString("pen_button", v.name).apply()
    var penButton2: PenButtonAction
        get() = PenButtonAction.entries.firstOrNull { it.name == prefs.getString("pen_button2", null) } ?: PenButtonAction.SELECT
        set(v) = prefs.edit().putString("pen_button2", v.name).apply()
    /** Tombol keyboard yang dikirim pena Bluetooth -> tombol pena (1 atau 2), hasil "ajari tombol". */
    var penKeys: Map<Int, Int>
        get() = runCatching {
            val o = JSONObject(prefs.getString("pen_keys", null) ?: "{}")
            o.keys().asSequence().associate { it.toInt() to o.getInt(it) }
        }.getOrDefault(emptyMap())
        set(v) = prefs.edit().putString("pen_keys", JSONObject(v.mapKeys { it.key.toString() }).toString()).apply()
    var gestureUndo: Boolean
        get() = prefs.getBoolean("g_undo", true)
        set(v) = prefs.edit().putBoolean("g_undo", v).apply()
    var gestureRedo: Boolean
        get() = prefs.getBoolean("g_redo", true)
        set(v) = prefs.edit().putBoolean("g_redo", v).apply()
    /** Mati dari awal: telapak yang menempel diam setengah detik tidak boleh mengganti warna pena. */
    var longPressPick: Boolean
        get() = prefs.getBoolean("g_hold_pick", false)
        set(v) = prefs.edit().putBoolean("g_hold_pick", v).apply()
    var rotateCanvas: Boolean
        get() = prefs.getBoolean("g_rotate", true)
        set(v) = prefs.edit().putBoolean("g_rotate", v).apply()
    /** Cara berpindah halaman di buku. */
    var pageFlow: PageFlow
        get() = runCatching { PageFlow.valueOf(prefs.getString("page_flow", "DOWN")!!) }.getOrDefault(PageFlow.DOWN)
        set(v) = prefs.edit().putString("page_flow", v.name).apply()
    /** Ketuk dua kali dengan jari untuk memperbesar dan kembali. */
    var doubleTapZoom: Boolean
        get() = prefs.getBoolean("g_double_tap", true)
        set(v) = prefs.edit().putBoolean("g_double_tap", v).apply()
    var stabilizerMode: StabilizerMode
        get() = runCatching { StabilizerMode.valueOf(prefs.getString("stab_mode", "OFF")!!) }.getOrDefault(StabilizerMode.OFF)
        set(v) = prefs.edit().putString("stab_mode", v.name).apply()
    var stabilizerStrength: Float
        get() = prefs.getFloat("stab_strength", 0.5f)
        set(v) = prefs.edit().putFloat("stab_strength", v).apply()
    var postCorrection: Float
        get() = prefs.getFloat("post_correction", 0f)
        set(v) = prefs.edit().putFloat("post_correction", v).apply()
    var quickShape: Boolean
        get() = prefs.getBoolean("quick_shape", true)
        set(v) = prefs.edit().putBoolean("quick_shape", v).apply()

    /** Benda yang digeser menempel rata ke benda lain. */
    var alignThings: Boolean
        get() = prefs.getBoolean("g_align", true)
        set(v) = prefs.edit().putBoolean("g_align", v).apply()

    /** Coret bolak-balik di atas tulisan untuk menghapusnya. */
    var scribbleErase: Boolean
        get() = prefs.getBoolean("g_scribble", true)
        set(v) = prefs.edit().putBoolean("g_scribble", v).apply()
    /** Lingkari tulisan, lalu ketuk di dalamnya untuk memilihnya. */
    var loopSelect: Boolean
        get() = prefs.getBoolean("g_loop", true)
        set(v) = prefs.edit().putBoolean("g_loop", v).apply()

    // ---------------------------------------------------------------- penghapus di buku catatan

    var eraseTarget: EraseTarget
        get() = EraseTarget.entries.firstOrNull { it.name == prefs.getString("erase_target", null) } ?: EraseTarget.INK
        set(v) = prefs.edit().putString("erase_target", v.name).apply()
    var erasePartial: Boolean
        get() = prefs.getBoolean("erase_partial", false)
        set(v) = prefs.edit().putBoolean("erase_partial", v).apply()
    /** Alat kembali ke pen setelah satu usapan penghapus. */
    var eraseOnce: Boolean
        get() = prefs.getBoolean("erase_once", false)
        set(v) = prefs.edit().putBoolean("erase_once", v).apply()

    /** Petunjuk singkat [id] masih perlu ditampilkan? Hanya beberapa kali pertama, supaya tidak mengganggu yang sudah terbiasa. */
    fun hint(id: String, times: Int = 3): Boolean {
        val shown = prefs.getInt("hint_$id", 0)
        if (shown < times) prefs.edit().putInt("hint_$id", shown + 1).apply()
        return shown < times
    }

    // ---------------------------------------------------------------- tampilan (UX-01, UX-03)

    var leftHanded: Boolean
        get() = prefs.getBoolean("left_handed", false)
        set(v) = prefs.edit().putBoolean("left_handed", v).apply()

    private fun ids(key: String) = prefs.getString(key, null)?.split(",")?.filter { it.isNotBlank() }
    /** Susunan awal tidak disimpan, supaya pengguna yang tidak pernah mengubahnya ikut susunan versi berikutnya. */
    private fun saveTools(key: String, old: String, v: List<String>, note: Boolean) =
        prefs.edit().remove(old).apply { if (v == Tools.default(note)) remove(key) else putString(key, v.joinToString(",")) }.apply()

    /** Warna kertas tempel yang terakhir dipakai. */
    var stickyColor: Int
        get() = prefs.getInt("sticky_color", 0xFFFFF1A6.toInt())
        set(v) = prefs.edit().putInt("sticky_color", v).apply()

    /** Alat di bar alat saat menulis di buku, urut. */
    var noteTools: List<String>
        get() = ids("note_tools") ?: Tools.fromOld(ids("note_toolbar"), note = true)
        set(v) = saveTools("note_tools", "note_toolbar", v, note = true)

    /** Alat di bar alat saat menggambar, urut. */
    var drawTools: List<String>
        get() = ids("draw_tools") ?: Tools.fromOld(ids("toolbar"), note = false)
        set(v) = saveTools("draw_tools", "toolbar", v, note = false)

    /** Tepi tempat bar alat menempel di tablet. */
    var toolDock: Dock
        get() = Dock.entries.firstOrNull { it.name == prefs.getString("tool_dock", null) } ?: Dock.TOP
        set(v) = prefs.edit().putString("tool_dock", v.name).apply()

    // ---------------------------------------------------------------- pilihan cepat pena

    /** Tiga tebal garis pena [id] di buku catatan (mm). */
    fun penWidths(id: String): PenWidths {
        PenWidths.parse(prefs.getString("mm_$id", null))?.let { return it }
        val defaults = QuickPen.widths(id)
        // Sebelum 0.11 ukurannya disimpan dalam piksel halaman 200 dpi, satu untuk tiap pena.
        val old = if (id == QuickPen.ERASER) 0f else prefs.getFloat("size_$id", 0f)
        return if (old <= 0f) PenWidths(defaults, 1) else PenWidths.adopt(defaults, old * 25.4f / 200f)
    }
    fun setPenWidths(id: String, w: PenWidths) = prefs.edit().putString("mm_$id", w.toString()).apply()

    /** Pengaruh tekanan dan kepekatan pena [id] yang diubah pengguna. */
    fun penTweak(id: String): PenTweak = PenTweak.parse(prefs.getString("tweak_$id", null))
    fun setPenTweak(id: String, t: PenTweak) = prefs.edit().apply { if (t == PenTweak()) remove("tweak_$id") else putString("tweak_$id", t.toString()) }.apply()

    private fun colors(key: String, default: List<Int>) = prefs.getString(key, null)?.let { s ->
        runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getInt(it) } } }.getOrNull()
    }?.takeIf { it.isNotEmpty() } ?: default

    /** Warna tinta di bar alat; [QuickPen.PAPER_INK] mengikuti kertas. */
    var quickInks: List<Int>
        get() = colors("quick_inks", QuickPen.INKS)
        set(v) = prefs.edit().putString("quick_inks", JSONArray(v).toString()).apply()
    var quickHighlights: List<Int>
        get() = colors("quick_highlights", BrushPresets.highlightColors)
        set(v) = prefs.edit().putString("quick_highlights", JSONArray(v).toString()).apply()

    /** Pena favorit, urut. */
    var favPens: List<FavPen>
        get() = prefs.getString("fav_pens", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> FavPen(o.getString("b"), o.getDouble("mm").toFloat(), o.getInt("c")) } } } }.getOrNull()
        } ?: emptyList()
        set(v) = prefs.edit().putString("fav_pens", JSONArray().apply { v.forEach { put(JSONObject().put("b", it.brushId).put("mm", it.mm.toDouble()).put("c", it.color)) } }.toString()).apply()

    var laserColor: Int
        get() = prefs.getInt("laser_color", 0xFFFF3B30.toInt())
        set(v) = prefs.edit().putInt("laser_color", v).apply()

    /** Buku catatan yang sedang dibuka dan halamannya (pemulihan setelah crash). */
    var openNotebookId: String?
        get() = prefs.getString("open_notebook", null)
        set(v) = prefs.edit().putString("open_notebook", v).apply()
    /** Tinta vektor untuk halaman catatan baru (penghapus per goresan, warnai ulang). */
    var vectorInk: Boolean
        get() = prefs.getBoolean("vector_ink", true)
        set(v) = prefs.edit().putBoolean("vector_ink", v).apply()

    /** Kecepatan putar rekaman terakhir. */
    var playbackSpeed: Float
        get() = Playback.valid(prefs.getFloat("playback_speed", 1f))
        set(v) = prefs.edit().putFloat("playback_speed", Playback.valid(v)).apply()

    /** Lewati bagian hening saat memutar rekaman. */
    var skipSilence: Boolean
        get() = prefs.getBoolean("skip_silence", false)
        set(v) = prefs.edit().putBoolean("skip_silence", v).apply()

    /** Buku untuk catatan cepat; null = belum pernah dipakai. */
    var quickNoteId: String?
        get() = prefs.getString("quick_note", null)
        set(v) = prefs.edit().putString("quick_note", v).apply()

    // ---------------------------------------------------------------- rak

    /** Halaman terakhir tiap buku (id buku -> halaman). Hanya [MAX_LAST_PAGES] buku terakhir yang diingat. */
    var lastPages: Map<String, LastPage>
        get() = runCatching {
            val o = JSONObject(prefs.getString("last_pages", null) ?: "{}")
            o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { LastPage(it.getString("p"), it.optInt("i"), it.optLong("t")) } }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            v.entries.sortedByDescending { it.value.at }.take(MAX_LAST_PAGES)
                .forEach { (id, p) -> o.put(id, JSONObject().put("p", p.pageId).put("i", p.index).put("t", p.at)) }
            prefs.edit().putString("last_pages", o.toString()).apply()
        }

    /** Catat halaman yang sedang dibuka. */
    fun visited(nb: Notebook, index: Int) {
        val page = nb.pages.getOrNull(index) ?: return
        lastPages = lastPages + (nb.id to LastPage(page, index, System.currentTimeMillis()))
    }

    /** Rak ditampilkan sebagai daftar, bukan sampul. */
    var shelfList: Boolean
        get() = prefs.getBoolean("shelf_list", false)
        set(v) = prefs.edit().putBoolean("shelf_list", v).apply()
    var shelfSort: ShelfSort
        get() = ShelfSort.entries.firstOrNull { it.name == prefs.getString("shelf_sort", null) } ?: ShelfSort.RECENT
        set(v) = prefs.edit().putString("shelf_sort", v.name).apply()
    /** Panel samping rak dibuka penuh (tablet); kalau tidak, hanya ikon. */
    var sidebarOpen: Boolean
        get() = prefs.getBoolean("sidebar_open", true)
        set(v) = prefs.edit().putBoolean("sidebar_open", v).apply()

    /** Panduan awal sudah dilihat. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    /** Tab buku yang terbuka (id buku, urut). */
    override var openTabs: List<String>
        get() = prefs.getString("open_tabs", null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        set(v) = prefs.edit().putString("open_tabs", v.joinToString(",")).apply()
    override var openTabsUpdatedAt: Long
        get() = prefs.getLong("open_tabs_at", 0L)
        set(v) = prefs.edit().putLong("open_tabs_at", v).apply()
    override var openTabsSentAt: Long
        get() = prefs.getLong("open_tabs_sent", 0L)
        set(v) = prefs.edit().putLong("open_tabs_sent", v).apply()

    /** Perubahan tab dari pengguna di perangkat ini (ikut tersinkron ke perangkat lain). */
    fun changeTabs(v: List<String>) {
        if (v == openTabs) return
        openTabs = v
        openTabsUpdatedAt = maxOf(System.currentTimeMillis(), openTabsUpdatedAt + 1)
    }

    var openNotebookPage: Int
        get() = prefs.getInt("open_notebook_page", 0)
        set(v) = prefs.edit().putInt("open_notebook_page", v).apply()

    var penColor: Int
        get() = prefs.getInt("pen_color", 0)
        set(v) = prefs.edit().putInt("pen_color", v).apply()
    var highlightColor: Int
        get() = prefs.getInt("hl_color", 0xFFFFF176.toInt())
        set(v) = prefs.edit().putInt("hl_color", v).apply()

    var timelapse: Boolean
        get() = prefs.getBoolean("timelapse", true)
        set(v) = prefs.edit().putBoolean("timelapse", v).apply()
    /** Timelapse juga di halaman buku. Mati dari awal: tiap halaman menyimpan ratusan gambar dan jarang ada yang membuka videonya. */
    var timelapseNotes: Boolean
        get() = prefs.getBoolean("timelapse_notes", false)
        set(v) = prefs.edit().putBoolean("timelapse_notes", v).apply()

    // ---------------------------------------------------------------- cadangan (FL-08)

    /** Cadangan ke satu file (misal di Google Drive) yang ditimpa setiap kali mencadangkan. */
    var backupFile: String?
        get() = prefs.getString("backup_file", null)
        set(v) = prefs.edit().putString("backup_file", v).apply()
    var backupTree: String?
        get() = prefs.getString("backup_tree", null)
        set(v) = prefs.edit().putString("backup_tree", v).apply()
    var autoBackup: Boolean
        get() = prefs.getBoolean("auto_backup", false)
        set(v) = prefs.edit().putBoolean("auto_backup", v).apply()
    /** Kapan cadangan terakhir berhasil ditulis; 0 = belum pernah. */
    var backupAt: Long
        get() = prefs.getLong("backup_at", 0L)
        set(v) = prefs.edit().putLong("backup_at", v).apply()

    /** Seluruh aplikasi dikunci dengan kunci layar perangkat. */
    var appLock: Boolean
        get() = prefs.getBoolean("app_lock", false)
        set(v) = prefs.edit().putBoolean("app_lock", v).apply()

    /** Kertas awal untuk buku baru. */
    var defaultPaper: PaperSpec
        get() = prefs.getString("default_paper", null)?.let { s -> runCatching { PaperSpec.fromJson(JSONObject(s)) }.getOrNull() } ?: PaperSpec()
        set(v) = prefs.edit().putString("default_paper", v.toJson().toString()).apply()

    // ---------------------------------------------------------------- brush kustom (BR-06) dan palet (CL-04)

    var customBrushes: List<BrushSettings>
        get() = prefs.getString("custom_brushes", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> (0 until a.length()).map { BrushCodec.fromJson(a.getJSONObject(it)) } } }.getOrNull()
        } ?: emptyList()
        set(v) = prefs.edit().putString("custom_brushes", JSONArray().apply { v.forEach { put(BrushCodec.toJson(it)) } }.toString()).apply()

    var palettes: List<SavedPalette>
        get() = prefs.getString("palettes", null)?.let { s ->
            runCatching {
                JSONArray(s).let { a ->
                    (0 until a.length()).map { i ->
                        val o = a.getJSONObject(i)
                        val c = o.getJSONArray("colors")
                        SavedPalette(o.getString("id"), o.getString("name"), (0 until c.length()).map { c.getInt(it) })
                    }
                }
            }.getOrNull()
        } ?: emptyList()
        set(v) = prefs.edit().putString("palettes", JSONArray().apply {
            v.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("colors", JSONArray(it.colors))) }
        }.toString()).apply()

    var activePaletteId: String?
        get() = prefs.getString("active_palette", null)
        set(v) = prefs.edit().putString("active_palette", v).apply()

    var workspaces: List<Workspace>
        get() = prefs.getString("workspaces", null)?.let { s ->
            runCatching {
                JSONArray(s).let { a ->
                    (0 until a.length()).map { i ->
                        val o = a.getJSONObject(i)
                        Workspace(o.getString("name"), o.getString("toolbar").split(",").filter { it.isNotBlank() },
                            o.optString("brush", "pencil"),
                            runCatching { StabilizerMode.valueOf(o.optString("stab", "OFF")) }.getOrDefault(StabilizerMode.OFF),
                            o.optDouble("stabStrength", 0.5).toFloat(), o.optBoolean("quickShape", true))
                    }
                }
            }.getOrNull()
        } ?: DEFAULT_WORKSPACES
        set(v) = prefs.edit().putString("workspaces", JSONArray().apply {
            v.forEach {
                put(JSONObject().put("name", it.name).put("toolbar", it.toolbar.joinToString(",")).put("brush", it.brushId)
                    .put("stab", it.stabilizer.name).put("stabStrength", it.stabilizerStrength.toDouble()).put("quickShape", it.quickShape))
            }
        }.toString()).apply()

    companion object {
        const val MAX_LAST_PAGES = 200

        val DEFAULT_WORKSPACES = listOf(
            Workspace(tr("Sketsa"), listOf("brush", "eraser", "eyedropper", "color", "layers", "transform", "reference", "insert"),
                "pencil", StabilizerMode.OFF, 0.3f, true),
            Workspace(tr("Garis bersih"), listOf("brush", "eraser", "color", "layers", "vector", "shape", "guides", "fill"),
                "ink", StabilizerMode.SMOOTH, 0.6f, true),
            Workspace(tr("Melukis"), listOf("brush", "eraser", "smudge", "blur", "eyedropper", "color", "layers", "select", "gradient", "adjust"),
                "oil", StabilizerMode.OFF, 0.3f, false),
        )
    }
}
