package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardTemplate
import com.drawpaint.app.data.ArtworkSummary
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.Folders
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.tr

/** Tanya sekali sebelum tindakan yang menghapus sesuatu. */
@Composable
internal fun ConfirmSheet(title: String, text: String, action: String, onDismiss: () -> Unit, danger: Boolean = true, onConfirm: () -> Unit) =
    AppSheet(title, onDismiss, width = 440.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(action, onConfirm, kind = if (danger) ButtonKind.DANGER else ButtonKind.FILL)
    }) { Text(text, color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp) }

/** Satu baris teks: nama buku, nama folder, dan sejenisnya. */
@Composable
internal fun NameSheet(title: String, initial: String, action: String, onDismiss: () -> Unit, label: String = tr("Nama"), max: Int = 60, note: String? = null, check: (String) -> String? = { null }, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val error = if (text.isBlank()) null else check(text.trim())
    val ok = text.isNotBlank() && error == null
    AppSheet(title, onDismiss, width = 440.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(action, { onDone(text.trim()) }, enabled = ok)
    }) {
        AppField(text, { text = it }, label, max = max, focus = true, onDone = { if (ok) onDone(text.trim()) })
        (error ?: note)?.let { Text(it, color = if (error != null) Danger else TextSecondary, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

/** Pohon folder untuk memindahkan buku atau folder. [hidden] = folder yang tidak boleh dipilih (dirinya sendiri dan isinya). */
@Composable
internal fun FolderPickerSheet(title: String, folders: List<String>, current: String?, onDismiss: () -> Unit, note: String? = null, hidden: (String) -> Boolean = { false }, onPick: (String) -> Unit) {
    var picked by remember { mutableStateOf(current) }
    var made by remember { mutableStateOf(emptyList<String>()) }
    var naming by remember { mutableStateOf(false) }
    val all = remember(folders, made) { Folders.all(folders + made, emptyList()) }
    AppSheet(title, onDismiss, width = 460.dp, note = note, footer = {
        AppButton(tr("Folder baru"), { naming = true }, kind = ButtonKind.TEXT, icon = "folder_add")
        Box(Modifier.weight(1f))
        AppButton(tr("Pilih"), { onPick(picked.orEmpty()) }, enabled = picked != null)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PickRow(tr("Di luar folder"), picked == "", { picked = "" }, icon = "notes")
            all.filterNot(hidden).forEach { f -> PickRow(Folders.name(f), picked == f, { picked = f }, icon = if (picked == f) "folder_open" else "folder", indent = Folders.depth(f) - 1) }
        }
    }
    if (naming) {
        val parent = picked.orEmpty().takeIf { Folders.depth(it) < Folders.MAX_DEPTH }.orEmpty()
        FolderNameSheet(parent, all, { naming = false }) { path -> naming = false; made = made + path; picked = path }
    }
}

/** Pilih buku dan papan yang sudah ada untuk dimasukkan ke sebuah folder. */
@Composable
internal fun FillFolderSheet(title: String, store: ArtworkStore, books: List<Notebook>, links: Map<String, CloudLink>, onDismiss: () -> Unit, onDone: (List<Notebook>) -> Unit) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    AppSheet(title, onDismiss, scroll = false, note = tr("Buku dan papan yang sudah di folder lain ikut pindah ke sini."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(if (picked.isEmpty()) tr("Masukkan") else tr("Masukkan %1\$s", picked.size), { onDone(books.filter { it.id in picked }) }, enabled = picked.isNotEmpty())
    }) {
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(books, key = { it.id }) { nb ->
                val flip = { picked = if (nb.id in picked) picked - nb.id else picked + nb.id }
                BookRow(nb, store, links[nb.id], nb.id in picked, flip, flip)
            }
        }
    }
}

/** Nama folder baru di dalam [parent]. Hasilnya jalur lengkap. */
@Composable
internal fun FolderNameSheet(parent: String, folders: List<String>, onDismiss: () -> Unit, onDone: (String) -> Unit) = NameSheet(
    tr("Folder baru"), "", tr("Buat"), onDismiss, max = Shelf.MAX_NAME, note = if (parent.isEmpty()) null else tr("Di dalam \"%1\$s\"", Folders.name(parent)),
    check = { name -> folderError(parent, name, folders, null) },
) { onDone(Folders.child(parent, it)) }

/** Alasan sebuah nama folder tidak bisa dipakai. [self] = folder yang sedang diganti namanya. */
internal fun folderError(parent: String, name: String, folders: List<String>, self: String?): String? {
    if (Folders.SEP in " $name ") return tr("Nama folder tidak boleh berisi \" / \".")
    val path = Folders.child(parent, name)
    return when {
        path == parent || path.isEmpty() -> tr("Nama itu tidak bisa dipakai.")
        Folders.existing(folders, path).let { it != null && it != self } -> tr("Folder dengan nama itu sudah ada di sini.")
        else -> null
    }
}

/** Atur tag: ketik dipisah koma, atau ketuk tag yang sudah dipakai buku lain. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagsSheet(nb: Notebook, known: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var tags by remember { mutableStateOf(nb.tags) }
    var text by remember { mutableStateOf("") }
    fun add() { val more = Shelf.parseTags(text); if (more.isNotEmpty()) tags = (tags + more).distinct().take(Shelf.MAX_TAGS); text = "" }
    AppSheet(tr("Tag"), onDismiss, width = 460.dp, note = nb.name, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), { add(); onSave((tags + Shelf.parseTags(text)).distinct().take(Shelf.MAX_TAGS)) })
    }) {
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { t -> Choice("#$t", true, { tags = tags - t }) }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppField(text, { v -> if (v.endsWith(",")) { text = v; add() } else text = v }, tr("Tambah tag"), Modifier.weight(1f), placeholder = tr("Contoh: kerja, resep, ide"), max = 80, onDone = { add() })
            AppButton(tr("Tambah"), { add() }, kind = ButtonKind.SOFT, enabled = text.isNotBlank() && tags.size < Shelf.MAX_TAGS)
        }
        if (tags.size >= Shelf.MAX_TAGS) Text(tr("Maksimal %1\$s tag per buku.", Shelf.MAX_TAGS), color = TextSecondary, fontSize = 12.sp)
        val others = known.filter { it !in tags }.take(24)
        if (others.isNotEmpty()) {
            Text(tr("Sudah dipakai di buku lain"), color = TextSecondary, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                others.forEach { t -> Choice("#$t", false, { tags = (tags + t).take(Shelf.MAX_TAGS) }) }
            }
        }
    }
}

/** Ganti sampul dengan pratinjau langsung. */
@Composable
internal fun CoverSheet(nb: Notebook, store: ArtworkStore, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var cover by remember { mutableStateOf(Covers.of(nb)) }
    val page = rememberPageThumb(store, nb, nb.pages.firstOrNull())
    AppSheet(tr("Ganti sampul"), onDismiss, width = 620.dp, note = nb.name, footer = {
        if (nb.cover.isNotEmpty()) AppButton(tr("Otomatis"), { onSave("") }, kind = ButtonKind.TEXT)
        Box(Modifier.weight(1f))
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Pakai"), { onSave(cover.code()) })
    }) {
        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { BookCover(cover, nb.name, Modifier.width(126.dp), page = page, paper = Color(nb.paper.color.argb), locked = nb.locked) }
        CoverPicker(cover, nb.name, { cover = it }, page = page, paper = Color(nb.paper.color.argb))
    }
}

/** Hapus buku dan sketsa: selalu lewat Sampah. Buku milik sendiri di cloud bisa dihapus di semua perangkat. */
@Composable
internal fun DeleteSheet(books: List<Notebook>, sketches: List<ArtworkSummary>, links: Map<String, CloudLink>, onDismiss: () -> Unit, onDelete: (alsoRemote: Boolean) -> Unit) {
    val n = books.size + sketches.size
    val name = (books.map { it.name } + sketches.map { it.name }).singleOrNull()
    val owned = books.any { links[it.id]?.role == CloudRole.OWNER }
    val member = books.any { links[it.id].let { l -> l != null && l.role != CloudRole.OWNER } }
    var remote by remember { mutableStateOf(false) }
    AppSheet(if (name != null) tr("Hapus \"%1\$s\"?", name) else tr("Hapus %1\$s item?", n), onDismiss, width = 480.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(if (remote) tr("Hapus di semua perangkat") else tr("Pindahkan ke Sampah"), { onDelete(remote) }, kind = ButtonKind.DANGER)
    }) {
        Text(tr("Isinya dipindah ke Sampah dan bisa dipulihkan selama 30 hari."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        if (owned) {
            PickRow(tr("Di perangkat ini saja"), !remote, { remote = false }, note = tr("Tetap ada di cloud dan di perangkat lain."))
            PickRow(tr("Di semua perangkat"), remote, { remote = true }, note = tr("Termasuk di cloud dan perangkat anggota lain."))
        }
        if (member) Text(tr("Buku milik orang lain hanya hilang dari perangkat ini. Kamu tetap anggota dan bisa mengunduhnya lagi dari cloud."), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

/** Papan tulis baru: nama, pola, dan warna latarnya. */
@Composable
internal fun NewBoardSheet(name: String, onDismiss: () -> Unit, onCreate: (String, PaperSpec, BoardTemplate?) -> Unit) {
    var text by remember { mutableStateOf(name) }
    var paper by remember { mutableStateOf(PaperSpec.board()) }
    var template by remember { mutableStateOf<BoardTemplate?>(null) }
    AppSheet(tr("Papan tulis baru"), onDismiss, width = 600.dp, note = tr("Ruang tanpa batas untuk menulis, menempel gambar, dan menyambung ide. Tidak ada tepi halaman."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Buat papan"), { onCreate(text.trim(), paper, template) }, enabled = text.isNotBlank())
    }) {
        AppField(text, { text = it }, tr("Nama"))
        BoardTemplates(paper, template) { template = it }
        BoardPaper(paper) { paper = it }
    }
}

/** Pola dan warna latar papan tulis. */
@Composable
internal fun BoardPaper(paper: PaperSpec, onChange: (PaperSpec) -> Unit) {
    PartTitle(tr("Pola latar"), paper.pattern.label)
    val patterns = PaperSpec.BOARD_PATTERNS
    CardGrid(96.dp, patterns.size) { i, cell ->
        val p = patterns[i]
        PaperCard(p.label, paper.pattern == p, { onChange(PaperSpec.board(paper.color, p)) }, cell) { PaperPreview(PaperSpec(PaperSize.A5, landscape = true, pattern = p, color = paper.color, gap = if (p == PaperPattern.BLANK) 0f else 16f, margin = 0f, lineStrength = 1.6f)) }
    }
    PaperColors(paper.color) { onChange(paper.copy(color = it)) }
}

/** Kanvas sketsa baru: nama dan ukuran. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewSketchSheet(name: String, onDismiss: () -> Unit, onCreate: (String, Int, Int) -> Unit) {
    val m = LocalContext.current.resources.displayMetrics
    val long = maxOf(m.widthPixels, m.heightPixels).coerceAtMost(MAX_CANVAS); val short = minOf(m.widthPixels, m.heightPixels).coerceAtMost(MAX_CANVAS)
    val sizes = listOf(
        Triple(tr("Layar, mendatar"), long, short), Triple(tr("Layar, tegak"), short, long), Triple(tr("A4 cetak"), 2480, 3508),
        Triple(tr("Persegi"), 2048, 2048), Triple(tr("Persegi besar"), 4096, 4096), Triple(tr("Cerita, 9:16"), 1080, 1920),
    )
    // Pilihan awal mengikuti cara perangkat dipegang.
    var at by remember { mutableIntStateOf(if (m.heightPixels > m.widthPixels) 1 else 0) }
    var text by remember { mutableStateOf(name) }
    AppSheet(tr("Sketsa baru"), onDismiss, width = 540.dp, note = tr("Kanvas bebas dengan layer, kuas, dan alat lukis."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Buat sketsa"), { onCreate(text.trim(), sizes[at].second, sizes[at].third) }, enabled = text.isNotBlank())
    }) {
        AppField(text, { text = it }, tr("Nama"))
        Text(tr("Ukuran kanvas"), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 3) {
            sizes.forEachIndexed { i, (label, w, h) ->
                SelectCard(at == i, { at = i }, Modifier.weight(1f), Radii.button, label = label, badge = 20.dp) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val side = 400f / maxOf(w, h)
                        Box(Modifier.fillMaxWidth().height(64.dp)) { SheetShape(w * side, h * side, at == i) }
                        Text(label, color = if (at == i) AccentStrong else TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
                        Text("$w × $h", color = TextSecondary, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}
