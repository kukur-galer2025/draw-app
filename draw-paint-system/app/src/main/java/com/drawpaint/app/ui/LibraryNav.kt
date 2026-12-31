package com.drawpaint.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Folders
import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource

/** Lambang Prima-Notes, sama dengan ikon aplikasinya: buku catatan dengan huruf P satu goresan pena. Warnanya tetap di kedua tema. */
@Composable
internal fun BrandMark(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFF6765E2), Color(0xFF413FA8)), end = Offset(w * 0.7f, w)), cornerRadius = CornerRadius(w * 0.28f))
        // Koordinatnya mengikuti ic_launcher_foreground.xml; di sini hanya bagian tengahnya yang tampil.
        scale(w / 62f, Offset.Zero) {
            translate(-23f, -22f) {
                val book = Path().apply { addRoundRect(RoundRect(34f, 30f, 74f, 76f, topLeftCornerRadius = CornerRadius(3f), topRightCornerRadius = CornerRadius(7f), bottomRightCornerRadius = CornerRadius(7f), bottomLeftCornerRadius = CornerRadius(3f))) }
                drawPath(book, Color.White)
                clipPath(book) { drawRect(Color(0xFFC9C8FF), Offset(34f, 30f), Size(7f, 46f)) }
                val p = Path().apply { moveTo(50.5f, 66f); lineTo(50.5f, 41.5f); cubicTo(56f, 38.8f, 66f, 39.2f, 66f, 47f); cubicTo(66f, 54.8f, 57f, 56.6f, 50.5f, 55f) }
                drawPath(p, Color(0xFF4543B5), style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** Baris tujuan di panel samping. Yang sedang dibuka ditandai latar, warna, huruf tebal, dan garis di tepi kirinya. */
@Composable
private fun NavRow(
    icon: String, label: String, selected: Boolean, onClick: () -> Unit, count: Int? = null, indent: Int = 0,
    fold: Boolean? = null, onFold: () -> Unit = {}, trailing: (@Composable () -> Unit)? = null,
) {
    val bg by androidx.compose.animation.animateColorAsState(if (selected) AccentSelected else Color.Transparent, soft(Motion.SELECT), label = "latar")
    val fg = if (selected) AccentStrong else TextPrimary
    Box(Modifier.fillMaxWidth().height(44.dp).clip(Radii.small).background(bg).clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected }) {
        if (selected) Box(Modifier.align(Alignment.CenterStart).size(3.dp, 20.dp).background(Accent, CircleShape))
        Row(Modifier.fillMaxSize().padding(start = 12.dp + (14 * indent).dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = if (selected) Accent else TextSecondary)
            Text(label, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (count != null && count > 0) Text("$count", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = if (fold == null && trailing == null) 10.dp else 0.dp))
            if (fold != null) {
                val turn by animateFloatAsState(if (fold) 0f else 90f, soft(Motion.SELECT), label = "lipat")
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = if (fold) tr("Buka folder") else tr("Tutup folder"), onClick = onFold), contentAlignment = Alignment.Center) {
                    Icon(ToolIcons.of("next"), if (fold) tr("Buka folder") else tr("Tutup folder"), Modifier.size(16.dp).rotate(turn), tint = TextSecondary)
                }
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun NavHeader(title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

/** Tujuan utama, folder, dan tag. Dipakai panel samping dan halaman "Jelajah" di HP. */
@Composable
internal fun LibraryDestinations(lib: Library, data: LibraryData, onNewFolder: () -> Unit, main: Boolean = true) {
    val s = lib.state
    fun on(p: Place) = s.place == p && s.query.isEmpty()
    if (main) {
        listOf(Place.Home to null, Place.All to data.books.size, Place.Recent to null, Place.Favorites to data.books.count { it.favorite }, Place.Books to null, Place.Boards to data.books.count { it.isBoard },
            Place.Documents to data.books.count { it.isDocument }, Place.Sketches to data.sketches.size, Place.Tasks to null, Place.Templates to null)
            .forEach { (p, n) -> NavRow(p.icon, p.title, on(p), { s.go(p) }, count = n) }
        Spacer(Modifier.height(8.dp))
    }
    NavHeader(trMany("Folder")) { IconBtn("folder_add", tr("Folder baru"), onNewFolder, size = 40.dp, iconSize = 20.dp, tint = TextSecondary) }
    if (data.folders.isEmpty()) Text(tr("Kelompokkan buku dan papan tulis dalam folder. Folder bisa berisi folder lagi."), color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
    data.folders.filter { f -> Folders.trail(f.path).dropLast(1).none { it in s.closed } }.forEach { f ->
        val p = Place.Folder(f.path); val folded = f.path in s.closed
        NavRow(if (on(p)) "folder_open" else "folder", f.name, on(p), { s.go(p) }, count = f.total, indent = f.depth - 1,
            fold = if (f.hasChildren) folded else null, onFold = { s.closed = if (folded) s.closed - f.path else s.closed + f.path })
    }
    if (data.tags.isNotEmpty()) {
        var all by remember { mutableStateOf(false) }
        Spacer(Modifier.height(8.dp))
        NavHeader(tr("Tag"))
        data.tags.take(if (all) data.tags.size else 6).forEach { (name, n) -> NavRow("tag", name, on(Place.Tag(name)), { s.go(Place.Tag(name)) }, count = n) }
        if (data.tags.size > 6) AppButton(if (all) tr("Lebih sedikit") else tr("Semua tag (%1\$s)", data.tags.size), { all = !all }, kind = ButtonKind.TEXT, height = 40.dp)
    }
}

/** Akun di dasar panel: nama dan keadaan sinkron, atau ajakan masuk. */
@Composable
internal fun AccountRow(lib: Library) {
    val user = lib.cloud.account.user.collectAsState().value
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(Radii.small).clickable(role = Role.Button, onClick = lib.actions.account).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (user != null) Avatar(user.name, user.color, 30) else Icon(ToolIcons.of("cloud"), null, Modifier.size(20.dp), tint = TextSecondary)
        Column(Modifier.weight(1f)) {
            Text(user?.name ?: tr("Masuk ke cloud"), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (user != null) (if (lib.cloud.account.autoSync) tr("Sinkron otomatis aktif") else tr("Sinkron manual")) else tr("Tanpa akun pun semua fitur menulis jalan"),
                color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Panel samping penuh. [onHide] = tombol menyembunyikan; null = tidak ada (halaman Jelajah). */
@Composable
internal fun Sidebar(lib: Library, data: LibraryData, onNewFolder: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val s = lib.state
    Column(modifier.fillMaxHeight().background(ChromeColor).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(72.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BrandMark()
            Text("Prima-Notes", color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
            IconBtn("sidebar", tr("Kecilkan panel samping"), onHide, size = 44.dp, iconSize = 22.dp, tint = TextSecondary)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) { LibraryDestinations(lib, data, onNewFolder) }
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).height(1.dp).background(ChromeBorder))
            NavRow("delete", tr("Sampah"), s.place == Place.Trash, { s.go(Place.Trash) })
            NavRow("settings", tr("Pengaturan"), s.place == Place.Settings, { s.go(Place.Settings) })
            AccountRow(lib)
        }
    }
}

/** Halaman "Jelajah" di HP: isi panel samping sebagai satu halaman. */
@Composable
internal fun BrowsePane(lib: Library, data: LibraryData, onNewFolder: () -> Unit) {
    val s = lib.state
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(Place.Browse.title, color = TextPrimary, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        listOf(Place.Tasks to null, Place.Recent to null, Place.Favorites to data.books.count { it.favorite }, Place.Books to null, Place.Boards to data.books.count { it.isBoard }, Place.Documents to data.books.count { it.isDocument }, Place.Templates to null)
            .forEach { (p, n) -> NavRow(p.icon, p.title, false, { s.go(p) }, count = n) }
        Spacer(Modifier.height(8.dp))
        LibraryDestinations(lib, data, onNewFolder, main = false)
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(ChromeBorder))
        NavRow("delete", tr("Sampah"), false, { s.go(Place.Trash) })
        NavRow("settings", tr("Pengaturan"), false, { s.go(Place.Settings) })
        AccountRow(lib)
        Spacer(Modifier.height(24.dp))
    }
}

/** Panel samping ringkas: ikon dan nama pendek. */
@Composable
internal fun Rail(lib: Library, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val s = lib.state
    Column(modifier.width(88.dp).fillMaxHeight().background(ChromeColor), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) { IconBtn("sidebar", tr("Buka panel samping"), onExpand) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(Place.Home to null, Place.All to tr("Catatan"), Place.Recent to null, Place.Favorites to null, Place.Documents to tr("Dokumen"), Place.Sketches to null, Place.Tasks to null, Place.Templates to null)
                .forEach { (p, short) -> RailItem(p.icon, short ?: p.title, s.place == p && s.query.isEmpty()) { s.go(p) } }
        }
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            RailItem("delete", tr("Sampah"), s.place == Place.Trash) { s.go(Place.Trash) }
            RailItem("settings", tr("Pengaturan"), s.place == Place.Settings) { s.go(Place.Settings) }
        }
    }
}

@Composable
private fun RailItem(icon: String, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by androidx.compose.animation.animateColorAsState(if (selected) AccentSelected else Color.Transparent, soft(Motion.SELECT), label = "latar")
    Column(modifier.height(58.dp).clip(Radii.small).clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(56.dp, 30.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
            Icon(ToolIcons.of(icon), null, Modifier.size(21.dp), tint = if (selected) AccentStrong else TextSecondary)
        }
        Text(label, color = if (selected) AccentStrong else TextSecondary, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Navigasi bawah HP; tombol tengah membuat sesuatu yang baru. */
@Composable
internal fun BottomNav(lib: Library, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    val s = lib.state
    val browsing = s.place is Place.Folder || s.place is Place.Tag || s.place in setOf(Place.Browse, Place.Recent, Place.Favorites, Place.Books, Place.Boards, Place.Documents, Place.Tasks, Place.Templates, Place.Trash, Place.Settings)
    Column(modifier.fillMaxWidth().background(ChromeColor)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))
        Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RailItem("home", tr("Beranda"), s.place == Place.Home, Modifier.weight(1f)) { s.go(Place.Home) }
            RailItem("notes", tr("Catatan"), s.place == Place.All, Modifier.weight(1f)) { s.go(Place.All) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val source = remember { MutableInteractionSource() }
                Box(Modifier.pressScale(source, 0.93f).size(52.dp).clip(Radii.card).background(AccentFill).clickable(source, LocalIndication.current, role = Role.Button, onClickLabel = tr("Buat baru"), onClick = onCreate),
                    contentAlignment = Alignment.Center) { Icon(ToolIcons.of("add"), tr("Buat baru"), Modifier.size(26.dp), tint = OnAccent) }
            }
            RailItem("sketchbook", trMany("Sketsa"), s.place == Place.Sketches, Modifier.weight(1f)) { s.go(Place.Sketches) }
            RailItem("sidebar", tr("Jelajah"), browsing, Modifier.weight(1f)) { s.go(Place.Browse) }
        }
    }
}
