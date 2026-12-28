package com.drawpaint.app.data

import com.drawpaint.app.tr

/** Tepi layar tempat bar alat menempel (tablet). */
enum class Dock {
    TOP, BOTTOM, LEFT, RIGHT;

    val label get() = when (this) { TOP -> tr("Atas"); BOTTOM -> tr("Bawah"); LEFT -> tr("Kiri"); RIGHT -> tr("Kanan") }
    val vertical get() = this == LEFT || this == RIGHT
}

/** Isi bar alat: id tombol, urut dari kiri. Yang tidak dipilih tetap ada di "Lainnya". */
object Tools {
    /** Semua yang bisa ditaruh di bar alat saat menulis di buku. */
    val NOTE = listOf(
        "pen", "pencil", "brushpen", "highlighter", "eraser", "select", "shape", "sticky", "text", "insert", "image", "stickers", "paste", "tape", "cards",
        "laser", "hand", "color", "eyedropper", "transform", "zoombox", "split", "record", "totext", "tidy", "focus", "layers", "guides", "reference",
    )
    val NOTE_DEFAULT = listOf("pen", "pencil", "highlighter", "eraser", "select", "shape", "text", "insert", "laser", "hand")

    /** Semua yang bisa ditaruh di bar alat saat menggambar. */
    val DRAW = listOf(
        "brush", "eraser", "smudge", "blur", "fill", "gradient", "shape", "select", "transform", "eyedropper", "color", "layers", "adjust",
        "guides", "liquify", "vector", "text", "insert", "stickers", "reference", "hand", "laser",
    )
    val DRAW_DEFAULT = listOf("brush", "eraser", "smudge", "fill", "shape", "select", "eyedropper", "color", "layers", "guides", "insert")

    // Susunan awal sampai versi 0.10.
    private val OLD_NOTE = listOf(
        "gallery", "pen", "pencil", "brushpen", "highlighter", "eraser", "color", "select", "shape", "text", "image", "stickers",
        "zoombox", "split", "tape", "cards", "record", "pages", "comments", "search", "totext", "export", "undo", "redo", "settings",
    )
    private val OLD_DRAW = listOf(
        "gallery", "brush", "eraser", "smudge", "eyedropper", "color", "layers", "select", "transform",
        "fill", "guides", "adjust", "import", "export", "undo", "redo", "settings",
    )
    /** Disisipkan sendiri oleh aplikasi ke susunan lama, jadi letaknya bukan pilihan pengguna. */
    private val INSERTED = setOf("comments", "stickers", "tape", "cards", "split")

    fun default(note: Boolean) = if (note) NOTE_DEFAULT else DRAW_DEFAULT
    fun all(note: Boolean) = if (note) NOTE else DRAW

    /**
     * Bar alat dari susunan sebelum 0.11. Yang tidak pernah diubah memakai susunan baru; yang diatur sendiri
     * mempertahankan urutannya, ditambah alat yang belum ada waktu itu.
     */
    fun fromOld(old: List<String>?, note: Boolean): List<String> {
        val before = if (note) OLD_NOTE else OLD_DRAW
        if (old.isNullOrEmpty() || (old.toSet() + INSERTED == before.toSet() + INSERTED && old.filter { it !in INSERTED } == before.filter { it !in INSERTED })) return default(note)
        val kept = clean(old, note)
        val added = (if (note) listOf("insert", "laser", "hand") else listOf("insert")).filter { it !in kept }
        return if (kept.isEmpty()) default(note) else kept + added
    }

    /** Hanya alat yang masih ada, tanpa yang dobel. */
    fun clean(ids: List<String>, note: Boolean): List<String> = ids.map { if (it == "import") "insert" else it }.filter { it in all(note) }.distinct()
}
