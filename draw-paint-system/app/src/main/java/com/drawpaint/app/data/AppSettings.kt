package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.Context
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.PressureProfile
import com.drawpaint.app.engine.StabilizerMode
import org.json.JSONArray
import org.json.JSONObject

/** UX-04: workspace tersimpan (alat di toolbar, brush, stabilizer). */
data class Workspace(
    val name: String,
    val toolbar: List<String>,
    val brushId: String,
    val stabilizer: StabilizerMode,
    val stabilizerStrength: Float,
    val quickShape: Boolean,
)

/** Pengaturan aplikasi di SharedPreferences. */
class AppSettings(context: Context) : com.drawpaint.app.data.cloud.TabPrefs {
    private val prefs = context.getSharedPreferences("draw_paint", Context.MODE_PRIVATE)

    var fingerDraws: Boolean
        // Belum diatur: jari boleh menulis sampai pen pertama kali dipakai, supaya HP tanpa pen langsung bisa mencatat.
        get() = prefs.getBoolean("finger_draws", !penSeen)
        set(v) { if (v != fingerDraws) prefs.edit().putBoolean("finger_draws", v).apply() }

    /** Pengguna sudah memilih sendiri apakah jari menggambar. */
    val fingerDrawsChosen get() = prefs.contains("finger_draws")

    /** Pen pernah dipakai di perangkat ini. */
    var penSeen: Boolean
        get() = prefs.getBoolean("pen_seen", false)
        set(v) = prefs.edit().putBoolean("pen_seen", v).apply()

    /** Tampilan: SYSTEM, LIGHT, atau DARK. */
    var theme: String
        get() = prefs.getString("theme", null) ?: "SYSTEM"
        set(v) = prefs.edit().putString("theme", v).apply()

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

    var pressureProfiles: List<PressureProfile>
        get() {
            val s = prefs.getString("pressure_profiles", null) ?: return listOf(PressureProfile.Default)
            val list = runCatching {
                val a = JSONArray(s)
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    PressureProfile(o.getString("id"), o.getString("name"),
                        o.getDouble("min").toFloat(), o.getDouble("max").toFloat(), o.optDouble("gamma", 1.0).toFloat())
                }
            }.getOrDefault(emptyList())
            return if (list.none { it.id == PressureProfile.Default.id }) listOf(PressureProfile.Default) + list else list
        }
        set(v) {
            val a = JSONArray()
            v.forEach { p ->
                a.put(JSONObject().put("id", p.id).put("name", p.name).put("min", p.min.toDouble())
                    .put("max", p.max.toDouble()).put("gamma", p.gamma.toDouble()))
            }
            prefs.edit().putString("pressure_profiles", a.toString()).apply()
        }

    var activeProfileId: String
        get() = prefs.getString("active_profile", PressureProfile.Default.id) ?: PressureProfile.Default.id
        set(v) = prefs.edit().putString("active_profile", v).apply()

    fun activeProfile(): PressureProfile =
        pressureProfiles.firstOrNull { it.id == activeProfileId } ?: PressureProfile.Default

    // ---------------------------------------------------------------- input & gestur (IN-06, IN-07, UX-02)

    var penButton: PenButtonAction
        get() = runCatching { PenButtonAction.valueOf(prefs.getString("pen_button", "EYEDROPPER")!!) }.getOrDefault(PenButtonAction.EYEDROPPER)
        set(v) = prefs.edit().putString("pen_button", v.name).apply()
    var gestureUndo: Boolean
        get() = prefs.getBoolean("g_undo", true)
        set(v) = prefs.edit().putBoolean("g_undo", v).apply()
    var gestureRedo: Boolean
        get() = prefs.getBoolean("g_redo", true)
        set(v) = prefs.edit().putBoolean("g_redo", v).apply()
    var longPressPick: Boolean
        get() = prefs.getBoolean("g_pick", true)
        set(v) = prefs.edit().putBoolean("g_pick", v).apply()
    var rotateCanvas: Boolean
        get() = prefs.getBoolean("g_rotate", true)
        set(v) = prefs.edit().putBoolean("g_rotate", v).apply()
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

    // ---------------------------------------------------------------- tampilan (UX-01, UX-03)

    var leftHanded: Boolean
        get() = prefs.getBoolean("left_handed", false)
        set(v) = prefs.edit().putBoolean("left_handed", v).apply()

    var toolbar: List<String>
        get() = prefs.getString("toolbar", null)?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_TOOLBAR
        set(v) = prefs.edit().putString("toolbar", v.joinToString(",")).apply()

    /** NT: toolbar mode catatan. */
    var noteToolbar: List<String>
        get() {
            val saved = prefs.getString("note_toolbar", null)?.split(",")?.filter { it.isNotBlank() } ?: return DEFAULT_NOTE_TOOLBAR
            // Toolbar yang sudah diatur sebelum ada fitur baru: tombolnya ditambahkan sekali (kalau dihapus lagi, tidak kembali).
            var list = saved
            list = addOnce(list, "comments", before = "settings")
            list = addOnce(list, "stickers", after = "image")
            list = addOnce(list, "tape", after = "stickers")
            list = addOnce(list, "cards", after = "tape")
            list = addOnce(list, "split", after = "zoombox")
            return list
        }
        set(v) = prefs.edit().putString("note_toolbar", v.joinToString(",")).apply()

    private fun addOnce(list: List<String>, id: String, before: String? = null, after: String? = null): List<String> {
        val flag = "note_toolbar_$id"
        if (prefs.getBoolean(flag, false)) return list
        val out = if (id in list) list else list.toMutableList().apply {
            val a = after?.let { indexOf(it) }?.takeIf { it >= 0 }?.plus(1)
            val b = before?.let { indexOf(it) }?.takeIf { it >= 0 }
            add(a ?: b ?: (indexOf("settings").takeIf { it >= 0 } ?: size), id)
        }
        prefs.edit().putString("note_toolbar", out.joinToString(",")).putBoolean(flag, true).apply()
        return out
    }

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

    /** Tab rak yang terakhir dibuka: true = Catatan, false = Karya. */
    var shelfNotes: Boolean
        get() = prefs.getBoolean("shelf_notes", true)
        set(v) = prefs.edit().putBoolean("shelf_notes", v).apply()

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
        /** Id aksi toolbar; urutan = urutan tampil. */
        val ALL_ACTIONS = listOf(
            "gallery", "brush", "eraser", "smudge", "blur", "eyedropper", "color", "layers", "select", "transform",
            "fill", "gradient", "shape", "liquify", "vector", "text", "guides", "adjust", "import", "export",
            "reference", "undo", "redo", "settings",
        )
        val DEFAULT_TOOLBAR = listOf(
            "gallery", "brush", "eraser", "smudge", "eyedropper", "color", "layers", "select", "transform",
            "fill", "guides", "adjust", "import", "export", "undo", "redo", "settings",
        )
        val NOTE_ACTIONS = listOf(
            "gallery", "pen", "pencil", "brushpen", "highlighter", "eraser", "select", "shape", "text", "image", "stickers", "paste", "tape", "cards",
            "color", "zoombox", "split", "record", "focus", "pages", "layers", "transform", "eyedropper", "export", "reference",
            "guides", "search", "totext", "share", "comments", "undo", "redo", "settings",
        )
        val DEFAULT_NOTE_TOOLBAR = listOf(
            "gallery", "pen", "pencil", "brushpen", "highlighter", "eraser", "color", "select", "shape", "text", "image", "stickers",
            "zoombox", "split", "tape", "cards", "record", "pages", "comments", "search", "totext", "export", "undo", "redo", "settings",
        )
        val DEFAULT_WORKSPACES = listOf(
            Workspace(tr("Sketsa"), listOf("gallery", "brush", "eraser", "eyedropper", "color", "layers", "transform", "reference", "undo", "redo", "settings"),
                "pencil", StabilizerMode.OFF, 0.3f, true),
            Workspace("Lineart", listOf("gallery", "brush", "eraser", "color", "layers", "vector", "shape", "guides", "fill", "undo", "redo", "settings"),
                "ink", StabilizerMode.SMOOTH, 0.6f, true),
            Workspace("Painting", listOf("gallery", "brush", "eraser", "smudge", "blur", "eyedropper", "color", "layers", "select", "gradient", "adjust", "undo", "redo", "settings"),
                "oil", StabilizerMode.OFF, 0.3f, false),
        )
    }
}
