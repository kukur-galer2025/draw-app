package com.drawpaint.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardTemplate
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.Outline
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PageLinks
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PageText
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** Yang bisa dilakukan dari panel halaman. Editor menyimpan halaman yang terbuka dulu sebelum menjalankannya. */
internal class PagesActions(
    val canEdit: Boolean,
    val onGo: (Int) -> Unit,
    /** Halaman baru sesudah halaman ke-[after] (−1 = paling depan). */
    /** start = isi awal, untuk papan tulis. */
    val onAdd: (paper: PaperSpec, template: PageTemplate?, after: Int, start: BoardTemplate?) -> Unit,
    val onDuplicate: (Int) -> Unit,
    val onReorder: (List<String>) -> Unit,
    val onBookmark: (String) -> Unit,
    /** Daftar isi atau tautan berubah. */
    val onNotebook: (Notebook) -> Unit,
    val onPresent: (Int) -> Unit,
    val onSaveTemplate: (pageId: String, name: String) -> Unit,
    /** Pilih kertas lain untuk halaman ini. */
    val onPaper: (pageId: String) -> Unit,
    /** Putar halaman-halaman ini sekian derajat searah jarum jam. */
    val onTurn: (pages: List<String>, degrees: Int) -> Unit,
    val onInsertPdf: () -> Unit,
    /** null = pemindai tidak tersedia di perangkat ini. */
    val onScan: (() -> Unit)?,
    /** Papan tulis: tambah kertas ke kanan atau ke bawah. */
    val onExtendBoard: ((right: Boolean) -> Unit)?,
    val selection: PageSelection,
)

internal enum class PagesTab { PAGES, OUTLINE, MARKS }

/** Panel halaman: gambar kecil semua halaman, daftar isi, dan penanda. */
@Composable
internal fun PagesPanel(session: NoteSession, store: ArtworkStore, refresh: Int, a: PagesActions, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val nb = session.notebook
    var tab by rememberSaveable { mutableStateOf(PagesTab.PAGES) }
    var picked by remember(nb.id) { mutableStateOf<Set<String>?>(null) } // null = bukan mode pilih
    var adding by remember { mutableStateOf<Int?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    var templating by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf<String?>(null) }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = if (onClose != null) 2.dp else 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val now = picked
            if (now != null) {
                Text(if (now.isEmpty()) tr("Ketuk halaman yang mau dipilih") else tr("%1\$s halaman dipilih", nb.pages.count { it in now }), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(vertical = 4.dp))
                AppButton(tr("Selesai"), { picked = null }, kind = ButtonKind.TEXT, height = 40.dp)
            } else Segmented(listOf(PagesTab.PAGES to tr("Halaman"), PagesTab.OUTLINE to tr("Daftar isi"), PagesTab.MARKS to tr("Penanda")), tab, { tab = it }, Modifier.weight(1f), height = 40.dp)
            if (onClose != null && now == null) IconBtn("close", tr("Tutup"), onClose, tint = TextSecondary)
        }
        when (if (picked != null) PagesTab.PAGES else tab) {
            PagesTab.PAGES -> {
                PageGrid(session, store, refresh, a, picked, { picked = it }, Modifier.weight(1f), onAddEnd = { adding = nb.pages.lastIndex }) { i ->
                    val id = nb.pages[i]
                    val marked = id in nb.bookmarks
                    listOfNotNull(
                        if (a.canEdit) ShelfOption(if (marked) "bookmark_fill" else "bookmark", if (marked) tr("Hapus penanda") else tr("Beri penanda")) { a.onBookmark(id) } else null,
                        if (a.canEdit) ShelfOption("outline", if (Outline.entry(nb, id) == null) tr("Beri judul di daftar isi") else tr("Ubah judul")) { naming = id } else null,
                        if (a.canEdit) ShelfOption("add", tr("Sisipkan halaman…")) { adding = i } else null,
                        if (a.canEdit) ShelfOption("copy", tr("Duplikat")) { a.onDuplicate(i) } else null,
                        if (a.canEdit) ShelfOption("template", tr("Ganti kertas…")) { a.onPaper(id) } else null,
                        if (a.canEdit) ShelfOption("rotate", tr("Putar ke kanan")) { a.onTurn(listOf(id), 90) } else null,
                        if (a.canEdit) ShelfOption("rotate_left", tr("Putar ke kiri")) { a.onTurn(listOf(id), 270) } else null,
                        ShelfOption("book", tr("Salin ke buku…")) { sending = id },
                        ShelfOption("export", tr("Ekspor")) { a.selection.onExport(listOf(id)) },
                        ShelfOption("present", tr("Presentasi dari sini")) { a.onPresent(i) },
                        ShelfOption("image_add", tr("Jadikan template…")) { templating = id },
                        ShelfOption("select_many", tr("Pilih beberapa halaman")) { picked = setOf(id) },
                        if (a.canEdit && nb.pages.size > 1) ShelfOption("delete", tr("Hapus halaman"), danger = true) { deleting = id } else null,
                    )
                }
                val now = picked
                if (now != null) PageSelectionBar(nb, now, store, session.notebooks, a.selection, a.onTurn, { picked = it }) { picked = null }
                else PagesFooter(a, onPick = { picked = emptySet() }) { adding = session.pageIndex }
            }
            PagesTab.OUTLINE -> OutlineTab(session, a) { naming = it }
            PagesTab.MARKS -> MarksTab(session, store, refresh, a)
        }
    }

    adding?.let { at -> if (at in nb.pages.indices) AddPageSheet(nb, at, store, { adding = null }) { paper, t, after, start -> adding = null; a.onAdd(paper, t, after, start) } else adding = null }
    naming?.let { id -> OutlineSheet(nb, id, store, { naming = null }) { naming = null; a.onNotebook(it) } }
    templating?.let { id ->
        NameSheet(tr("Simpan sebagai template"), "", tr("Simpan"), { templating = null }, tr("Nama template"),
            note = tr("Seluruh isi halaman ini, termasuk tulisannya, menjadi kertas untuk halaman baru. Halaman ini sendiri tidak berubah.")) { templating = null; a.onSaveTemplate(id, it) }
    }
    deleting?.let { id -> DeletePagesSheet(nb, listOf(id), a.selection.shared, { deleting = null }) { deleting = null; a.selection.onDelete(listOf(id)) } }
    sending?.let { id -> PageTargetSheet(nb, 1, false, a.selection.shared, store, session.notebooks, { sending = null }) { sending = null; a.selection.onSend(listOf(id), it, false) } }
}

@Composable
private fun PagesFooter(a: PagesActions, onPick: () -> Unit, onAdd: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        RowDividerFull()
        a.onExtendBoard?.let { extend ->
            var growing by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                AppButton(tr("Perluas papan"), { growing = true }, Modifier.fillMaxWidth(), ButtonKind.OUTLINE, "expand", height = 40.dp)
                IconMenu(growing, listOf(
                    ShelfOption("next", tr("Ke kanan")) { extend(true) },
                    ShelfOption("down", tr("Ke bawah")) { extend(false) },
                )) { growing = false }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) {
                if (a.canEdit) AppButton(tr("Tambah halaman"), { open = true }, Modifier.fillMaxWidth(), ButtonKind.SOFT, "add", height = 44.dp)
                IconMenu(open, listOfNotNull(
                    ShelfOption("add", tr("Halaman kosong…"), note = tr("Pilih kertas dan letaknya"), onClick = onAdd),
                    ShelfOption("pdf", tr("PDF, PowerPoint, atau Word"), note = tr("Disisipkan setelah halaman yang terbuka"), onClick = a.onInsertPdf),
                    a.onScan?.let { ShelfOption("scan", tr("Pindai dokumen"), note = tr("Dengan kamera, disisipkan setelah halaman yang terbuka"), onClick = it) },
                )) { open = false }
            }
            IconBtn("select_many", tr("Pilih beberapa halaman"), onPick)
        }
    }
}

// ================================================================ gambar kecil

/** Halaman yang sedang diseret: diangkat dari tempatnya dan mengikuti jari sampai dilepas. */
private class PageDrag {
    var id by mutableStateOf<String?>(null)
    /** Letak jari di dalam daftar. */
    var at by mutableStateOf(Offset.Zero)
    /** Titik pada gambar yang dipegang jari. */
    var grab = Offset.Zero
    var start = Offset.Zero
    /** true begitu jarinya benar-benar bergeser; tanpa itu, tahan = buka menu. */
    var moved by mutableStateOf(false)
}

private val GRID_PAD = 12.dp

/** Tahan lalu geser = pindah urutan; tahan lalu lepas = menu halaman itu. */
@Composable
private fun PageGrid(
    session: NoteSession, store: ArtworkStore, refresh: Int, a: PagesActions, picked: Set<String>?, onPicked: (Set<String>) -> Unit, modifier: Modifier,
    onAddEnd: () -> Unit, menu: (Int) -> List<ShelfOption>,
) {
    val nb = session.notebook
    val grid = rememberLazyGridState((session.pageIndex - 2).coerceAtLeast(0))
    var order by remember(nb.pages) { mutableStateOf(nb.pages) }
    val drag = remember { PageDrag() }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val pad = with(LocalDensity.current) { GRID_PAD.toPx() }
    val slop = with(LocalDensity.current) { 10.dp.toPx() }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val tick = rememberTick()
    val canDrag = a.canEdit && picked == null
    val reorder by rememberUpdatedState(a.onReorder)
    val original by rememberUpdatedState(nb.pages)

    // Halaman yang terbuka selalu terlihat di daftar.
    LaunchedEffect(session.pageId) {
        val seen = grid.layoutInfo.visibleItemsInfo
        if (seen.isNotEmpty() && seen.none { it.key == session.pageId }) grid.animateScrollToItem((session.pageIndex - 2).coerceAtLeast(0))
    }
    fun under(p: Offset) = grid.layoutInfo.visibleItemsInfo.firstOrNull { p.x >= it.offset.x && p.x < it.offset.x + it.size.width && p.y >= it.offset.y && p.y < it.offset.y + it.size.height }
    fun follow() {
        val id = drag.id ?: return
        val over = under(drag.at)?.key as? String ?: return
        val to = order.indexOf(over); val from = order.indexOf(id)
        if (over != id && to >= 0 && from >= 0) { order = Order.moved(order, from, to); tick() }
    }
    // Di dekat tepi atas atau bawah, daftarnya bergulir sendiri selama halaman diseret.
    LaunchedEffect(drag.id, drag.moved) {
        while (drag.id != null && drag.moved) {
            withFrameNanos { }
            val h = grid.layoutInfo.viewportSize.height
            val y = drag.at.y
            val v = when { y < edge -> (y - edge) / 6f; y > h - edge -> (y - (h - edge)) / 6f; else -> 0f }
            if (v != 0f) { grid.scrollBy(v.coerceIn(-28f, 28f)); follow() }
        }
    }
    LazyVerticalGrid(
        GridCells.Fixed(2),
        modifier.fillMaxWidth().pointerInput(canDrag) {
            if (!canDrag) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { p ->
                    val at = p - Offset(pad, pad)
                    val item = under(at)
                    val id = item?.key as? String
                    if (id != null && id in order) {
                        drag.at = at; drag.start = at; drag.moved = false
                        drag.grab = at - Offset(item.offset.x.toFloat(), item.offset.y.toFloat())
                        drag.id = id; tick()
                    }
                },
                onDragCancel = { drag.id = null; order = original },
                onDragEnd = {
                    val id = drag.id; drag.id = null
                    if (id != null && !drag.moved) menuFor = id else if (id != null && order != original) reorder(order)
                },
            ) { change, delta ->
                if (drag.id != null) {
                    change.consume(); drag.at += delta
                    if (!drag.moved && (drag.at - drag.start).getDistance() > slop) drag.moved = true
                    if (drag.moved) follow()
                }
            }
        },
        grid, PaddingValues(GRID_PAD), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(order, key = { _, id -> id }) { i, id ->
            val lifted = drag.id == id
            Box((if (lifted) Modifier.zIndex(1f) else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = soft(Motion.SELECT))).lifted(lifted, drag, grid, id)) {
                PageCell(
                    session, store, id, i, refresh, current = id == session.pageId, picked = picked?.let { id in it }, held = lifted,
                    onMenu = if (picked == null && id == session.pageId) ({ menuFor = id }) else null, onHold = if (picked == null) ({ menuFor = id }) else null,
                ) {
                    if (picked != null) onPicked(if (id in picked) picked - id else picked + id) else a.onGo(nb.pages.indexOf(id))
                }
                val at = nb.pages.indexOf(id)
                if (menuFor == id && at >= 0) IconMenu(true, menu(at)) { menuFor = null }
            }
        }
        if (a.canEdit && picked == null) item(key = -1) { AddTile(nb.paper, onAddEnd) }
    }
}

/** Halaman yang diseret mengikuti jari, sedikit membesar, di atas halaman lain. */
private fun Modifier.lifted(on: Boolean, drag: PageDrag, grid: LazyGridState, id: String): Modifier = if (!on) this else graphicsLayer {
    val info = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return@graphicsLayer
    if (drag.moved) { translationX = drag.at.x - drag.grab.x - info.offset.x; translationY = drag.at.y - drag.grab.y - info.offset.y }
    scaleX = 1.05f; scaleY = 1.05f; alpha = 0.94f
}

@Composable
private fun PageCell(
    session: NoteSession, store: ArtworkStore, id: String, index: Int, refresh: Int, current: Boolean, picked: Boolean?, held: Boolean, onMenu: (() -> Unit)?, onHold: (() -> Unit)?, onClick: () -> Unit,
) {
    val nb = session.notebook
    val strong = picked ?: current
    val entry = Outline.entry(nb, id)
    val marked = id in nb.bookmarks
    val name = listOfNotNull(tr("Halaman %1\$s", index + 1), entry?.title, if (marked) tr("Diberi penanda") else null).joinToString(", ")
    val hold = tr("Menu halaman")
    val source = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            // Begitu ditahan, lepasnya jari bukan lagi ketukan melainkan membuka menu.
            Modifier.fillMaxWidth().pressScale(source).clickable(source, LocalIndication.current, enabled = !held, onClick = onClick)
                .semantics { contentDescription = name; selected = strong; if (onHold != null) onLongClick(hold) { onHold(); true } },
        ) {
            PageImage(store, id, refresh, nb.paper, strong, Modifier.fillMaxWidth())
            if (marked) Icon(ToolIcons.of("bookmark_fill"), null, Modifier.align(Alignment.TopEnd).padding(end = 6.dp).size(20.dp), tint = Danger)
            if (picked != null) {
                if (!picked) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).background(Color.White.copy(alpha = 0.85f), CircleShape).border(1.5.dp, Palette.Neutral500, CircleShape))
                CheckBadge(picked, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(if (entry == null) "${index + 1}" else "${index + 1} · ${entry.title}", color = if (current) AccentStrong else TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (onMenu != null) IconBtn("dots", hold, onMenu, size = 28.dp, iconSize = 18.dp, tint = AccentStrong)
        }
    }
}

/** Selembar halaman kecil; yang terbuka atau terpilih bergaris aksen. */
@Composable
private fun PageImage(store: ArtworkStore, id: String, refresh: Int, paper: PaperSpec, strong: Boolean, modifier: Modifier) {
    val image = rememberThumb(File(store.dir(id), "thumb.png"), refresh.toLong())
    val shape = RoundedCornerShape(6.dp)
    val frame = (paper.widthMm / paper.heightMm).coerceIn(0.4f, 2.5f)
    // Halaman yang bentuknya berbeda dari kertas bukunya (diputar, atau dari PDF) digambar menurut bentuknya sendiri.
    val own = image?.let { it.width.toFloat() / it.height }?.coerceIn(0.4f, 2.5f)?.takeIf { abs(it - frame) > 0.02f } ?: frame
    Box(modifier.aspectRatio(frame), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(own, matchHeightConstraintsFirst = own < frame).shadow(if (strong) 5.dp else 2.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
            .background(Color(paper.color.argb), shape).clip(shape).border(if (strong) 2.5.dp else 1.dp, if (strong) Accent else ChromeBorder, shape)) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
    }
}

@Composable
private fun AddTile(paper: PaperSpec, onClick: () -> Unit) {
    val name = tr("Tambah halaman di akhir")
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().aspectRatio((paper.widthMm / paper.heightMm).coerceIn(0.4f, 2.5f)).pressScale(source).clip(RoundedCornerShape(6.dp)).background(ChromeRaised)
            .border(1.5.dp, ChromeBorder, RoundedCornerShape(6.dp)).clickable(source, LocalIndication.current, onClick = onClick).semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { Icon(ToolIcons.of("add"), null, Modifier.size(28.dp), tint = Accent) }
}

// ================================================================ daftar isi & penanda

@Composable
private fun ColumnScope.OutlineTab(session: NoteSession, a: PagesActions, onEdit: (String) -> Unit) {
    val nb = session.notebook
    val entries = Outline.sorted(nb)
    val here = Outline.sectionOf(nb, session.pageIndex)?.pageId
    val links = PageLinks.on(nb, session.pageId)
    val from = PageLinks.to(nb, session.pageId)
    if (entries.isEmpty() && links.isEmpty() && from.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        EmptyState("outline", tr("Belum ada daftar isi"), tr("Beri judul pada halaman awal bab atau topik supaya mudah ditemukan lagi."))
    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        items(entries, key = { it.pageId }) { e -> OutlineRow(nb, e, e.pageId == here, a, onEdit) }
        if (links.isNotEmpty()) item { SideTitle(tr("Tautan di halaman ini")) }
        items(links, key = { it.id }) { l ->
            val at = nb.pages.indexOf(l.target)
            SideRow(Outline.entry(nb, l.target)?.title ?: tr("Halaman %1\$s", at + 1), "${at + 1}", false, 0, "link",
                if (a.canEdit) listOf(ShelfOption("delete", tr("Hapus tautan"), danger = true) { a.onNotebook(PageLinks.remove(nb, l.id)) }) else emptyList()) { a.onGo(at) }
        }
        if (from.isNotEmpty()) item { SideTitle(tr("Ditautkan dari")) }
        items(from, key = { "dari ${it.id}" }) { l ->
            val at = nb.pages.indexOf(l.pageId)
            SideRow(Outline.entry(nb, l.pageId)?.title ?: tr("Halaman %1\$s", at + 1), "${at + 1}", false, 0, "link", emptyList()) { a.onGo(at) }
        }
    }
    if (a.canEdit) FooterButton(if (Outline.entry(nb, session.pageId) == null) tr("Beri judul halaman ini") else tr("Ubah judul halaman ini"), "outline") { onEdit(session.pageId) }
}

@Composable
private fun SideTitle(text: String) =
    Text(text, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, top = 16.dp, bottom = 4.dp).semantics { heading() })

@Composable
private fun OutlineRow(nb: Notebook, e: OutlineEntry, here: Boolean, a: PagesActions, onEdit: (String) -> Unit) {
    val at = nb.pages.indexOf(e.pageId)
    SideRow(e.title, "${at + 1}", here, e.level, null, if (a.canEdit) listOf(
        ShelfOption("rename", tr("Ubah judul")) { onEdit(e.pageId) },
        ShelfOption("delete", tr("Hapus dari daftar isi"), danger = true) { a.onNotebook(Outline.remove(nb, e.pageId)) },
    ) else emptyList()) { a.onGo(at) }
}

/** Baris di panel samping: judul, nomor halaman, dan menu kecil. */
@Composable
private fun SideRow(title: String, number: String, here: Boolean, level: Int, icon: String?, menu: List<ShelfOption>, onClick: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Radii.small).background(if (here) AccentSelected else Color.Transparent).clickable(onClick = onClick)
            .semantics { selected = here }.padding(start = (10 + level * 16).dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let { Icon(ToolIcons.of(it), null, Modifier.size(18.dp), tint = Accent) }
        Text(title, color = if (here) AccentStrong else TextPrimary, fontSize = if (level == 0) 14.sp else 13.sp, lineHeight = 18.sp, fontWeight = if (here) FontWeight.Bold else if (level == 0) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        Text(number, color = TextSecondary, fontSize = 12.sp)
        if (menu.isEmpty()) Box(Modifier.width(8.dp)) else Box {
            IconBtn("dots", tr("Menu %1\$s", title), { open = true }, size = 36.dp, iconSize = 18.dp, tint = TextSecondary)
            IconMenu(open, menu) { open = false }
        }
    }
}

@Composable
private fun FooterButton(label: String, icon: String, onClick: () -> Unit) {
    RowDividerFull()
    AppButton(label, onClick, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), ButtonKind.SOFT, icon, height = 44.dp)
}

@Composable
private fun ColumnScope.MarksTab(session: NoteSession, store: ArtworkStore, refresh: Int, a: PagesActions) {
    val nb = session.notebook
    val marks = nb.pages.filter { it in nb.bookmarks }
    if (marks.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        EmptyState("bookmark", tr("Belum ada penanda"), tr("Tandai halaman yang sering dibuka, lalu lompat ke sana dari sini."))
    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        items(marks, key = { it }) { id ->
            val at = nb.pages.indexOf(id)
            val here = id == session.pageId
            Row(Modifier.fillMaxWidth().clip(Radii.small).background(if (here) AccentSelected else Color.Transparent).clickable { a.onGo(at) }.semantics { selected = here }.padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PageImage(store, id, refresh, nb.paper, here, Modifier.width(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(Outline.entry(nb, id)?.title ?: tr("Halaman %1\$s", at + 1), color = if (here) AccentStrong else TextPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val part = Outline.sectionOf(nb, at)?.takeIf { it.pageId != id }?.title
                    Text(if (Outline.entry(nb, id) != null) tr("Halaman %1\$s", at + 1) else part ?: "", color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (a.canEdit) IconBtn("bookmark_fill", tr("Hapus penanda"), { a.onBookmark(id) }, size = 40.dp, iconSize = 20.dp, tint = Danger)
            }
        }
    }
    if (a.canEdit && session.pageId !in nb.bookmarks) FooterButton(tr("Tandai halaman ini"), "bookmark") { a.onBookmark(session.pageId) }
}

// ================================================================ dialog

/** Halaman baru: letaknya dan kertasnya. */
@Composable
internal fun AddPageSheet(nb: Notebook, at: Int, store: ArtworkStore, onDismiss: () -> Unit, onAdd: (PaperSpec, PageTemplate?, after: Int, BoardTemplate?) -> Unit) {
    var start by remember { mutableStateOf<BoardTemplate?>(null) }
    var where by remember { mutableIntStateOf(1) }
    var board by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(nb.paper.forPage(true)) }
    var paper by remember { mutableStateOf(nb.paper.forPage(false)) }
    val templates by produceState(emptyList<PageTemplate>()) { value = withContext(Dispatchers.IO) { PageTemplates(store).list() } }
    // "" = memakai pola kertas; awalnya template buku ini kalau ada.
    var templateId by remember { mutableStateOf(nb.template) }
    val template = templates.firstOrNull { it.id == templateId }
    AppSheet(tr("Halaman baru"), onDismiss, width = 640.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Tambah halaman"), { onAdd(if (board) open else paper, template.takeIf { !board }, when (where) { 0 -> at - 1; 1 -> at; else -> nb.pages.lastIndex }, start.takeIf { board }) }, icon = "add")
    }) {
        val last = at == nb.pages.lastIndex
        Segmented(listOfNotNull(0 to tr("Sebelum hal. %1\$s", at + 1), 1 to tr("Sesudah hal. %1\$s", at + 1), if (last) null else 2 to tr("Paling akhir")), where, { where = it }, Modifier.fillMaxWidth())
        Segmented(listOf(false to tr("Halaman"), true to tr("Papan tulis")), board, { board = it }, Modifier.fillMaxWidth())
        if (board) { BoardTemplates(open, start) { start = it }; BoardPaper(open) { open = it }; return@AppSheet }
        PartTitle(tr("Kertas"), template?.name ?: paper.pattern.label)
        // Dibangun setelah daftar templatenya terbaca, supaya kelompok yang terbuka sesuai pilihannya.
        if (templateId.isEmpty() || templates.isNotEmpty()) PaperChooser(paper, template, templates, store, { paper = paper.copy(pattern = it, gap = 0f); templateId = "" }) { templateId = it.id }
    }
}

/** Judul halaman di daftar isi. */
@Composable
internal fun OutlineSheet(nb: Notebook, pageId: String, store: ArtworkStore, onDismiss: () -> Unit, onDone: (Notebook) -> Unit) {
    val old = Outline.entry(nb, pageId)
    var title by remember { mutableStateOf(old?.title.orEmpty()) }
    var level by remember { mutableIntStateOf(old?.level ?: 0) }
    val suggestion by produceState("", pageId) { value = withContext(Dispatchers.IO) { Outline.suggest(PageText.load(store.dir(pageId))) } }
    val save = { if (title.isNotBlank()) onDone(Outline.set(nb, pageId, title, level)) }
    AppSheet(tr("Judul halaman %1\$s", nb.pages.indexOf(pageId) + 1), onDismiss, width = 440.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), save, enabled = title.isNotBlank())
    }) {
        AppField(title, { title = it }, tr("Judul di daftar isi"), max = 80, focus = true, onDone = save)
        if (suggestion.isNotEmpty() && suggestion != title) Choice(suggestion, false, { title = suggestion }, note = tr("Dari tulisan di halaman ini"))
        Segmented(listOf(0 to tr("Judul utama"), 1 to tr("Subjudul")), level, { level = it }, Modifier.fillMaxWidth())
    }
}

/** Pilih halaman tujuan tautan dari gambar kecilnya. */
@Composable
internal fun LinkSheet(nb: Notebook, pageId: String, store: ArtworkStore, refresh: Int, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = nb.pages.withIndex().filter { (i, id) -> id != pageId && (q.isEmpty() || "${i + 1}" == q || Outline.entry(nb, id)?.title?.contains(q, ignoreCase = true) == true) }
    AppSheet(tr("Tautkan ke halaman"), onDismiss, width = 560.dp, scroll = false, note = tr("Tulisan yang dipilih menjadi tautan. Ketuk dengan jari untuk melompat ke halamannya.")) {
        if (nb.pages.size > 9) SearchField(query, { query = it }, tr("Nomor atau judul halaman"))
        if (shown.isEmpty()) Text(if (q.isEmpty()) tr("Buku ini baru punya satu halaman. Tambah halaman dulu untuk membuat tautan.") else tr("Tidak ada halaman yang cocok."), color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 16.dp))
        LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.weight(1f, fill = false).heightIn(max = 460.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
            itemsIndexed(shown, key = { _, p -> p.value }) { _, (i, id) ->
                val title = Outline.entry(nb, id)?.title
                val name = tr("Halaman %1\$s", i + 1)
                Column(Modifier.widthIn(min = 80.dp).clip(Radii.small).clickable { onPick(id) }.semantics { contentDescription = name + title?.let { ", $it" }.orEmpty() }.padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PageImage(store, id, refresh, nb.paper, false, Modifier.fillMaxWidth())
                    Text(if (title == null) "${i + 1}" else "${i + 1} · $title", color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
