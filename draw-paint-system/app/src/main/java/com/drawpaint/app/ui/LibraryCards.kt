package com.drawpaint.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ArtworkSummary
import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.FolderNode
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.tr
import kotlin.math.roundToInt
import java.time.LocalDate

/** Kartu yang bisa diketuk, ditahan untuk menu, dan dipilih. [picked] null = tidak sedang memilih. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.card(label: String, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, shape: Shape = Radii.card, idle: Color = Color.Transparent, outline: Color = Color.Transparent): Modifier {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val on = picked == true
    val bg by androidx.compose.animation.animateColorAsState(if (on) AccentSelected else if (hovered) ChromeRaised else idle, soft(Motion.SELECT), label = "latar")
    val line by androidx.compose.animation.animateColorAsState(if (on || focused) Accent else outline, soft(Motion.SELECT), label = "garis")
    return pressScale(source, 0.98f).clip(shape).background(bg).border(if (on || focused) 2.dp else 1.dp, line, shape)
        .combinedClickable(source, LocalIndication.current, role = if (picked != null) Role.Checkbox else Role.Button, onClickLabel = label, onLongClickLabel = tr("Menu %1\$s", label), onLongClick = onLong, onClick = onClick)
        .semantics { if (picked != null) selected = on }
}

/** Ikon kecil di samping keterangan: cloud, kunci, rekaman. */
@Composable
private fun MetaIcons(nb: Notebook, link: CloudLink?) {
    val tint = TextSecondary
    @Composable fun ic(id: String, label: String) = Icon(ToolIcons.of(id), label, Modifier.size(14.dp), tint = tint)
    if (link != null) if (link.role != CloudRole.OWNER || link.shared) ic("person", if (link.role == CloudRole.OWNER) tr("Dibagikan") else link.role.label) else ic("cloud_ok", tr("Di cloud"))
    if (nb.locked) ic("lock", tr("Terkunci"))
    if (nb.recordings.isNotEmpty()) ic("record", tr("%1\$s rekaman", nb.recordings.size))
}

/** "3 buku · 2 papan"; yang tidak ada tidak disebut. */
internal fun booksAndBoards(books: Int, boards: Int) =
    listOfNotNull(tr("%1\$s buku", books).takeIf { books > 0 }, tr("%1\$s papan", boards).takeIf { boards > 0 }).joinToString(" · ")

/** "12 halaman · Kemarin" atau "Papan tulis · Kemarin". [time] menggantikan waktu perubahannya. */
private fun meta(nb: Notebook, time: String?) = (if (nb.isBoard && nb.pages.size == 1) tr("Papan tulis") else tr(if (nb.isBoard) "%1\$s papan" else "%1\$s halaman", nb.pages.size)) + " · " + (time ?: ago(nb.updatedAt))

/** Buku di rak: sampul, judul, dan keterangan singkat. */
@Composable
internal fun BookCard(
    nb: Notebook, store: ArtworkStore, link: CloudLink?, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier,
    menu: (@Composable () -> Unit)? = null, time: String? = null,
) {
    val page = rememberPageThumb(store, nb, nb.pages.firstOrNull())
    Column(modifier.card(nb.name, picked, onClick, onLong).padding(8.dp)) {
        Box {
            BookCover(Covers.of(nb), nb.name, page = page, paper = Color(nb.paper.color.argb), locked = nb.locked, favorite = nb.favorite && picked == null)
            if (picked != null) PickMark(picked, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Caption(nb.name, 2, menu.takeIf { picked == null }) {
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(meta(nb, time), color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                MetaIcons(nb, link)
            }
            NextDate(nb)
        }
    }
}

/** Judul kartu dengan ⋮ di sebelahnya; keterangan di bawahnya memakai lebar penuh. */
@Composable
private fun Caption(title: String, lines: Int, menu: (@Composable () -> Unit)?, detail: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = if (menu != null) 24.dp else 0.dp))
            detail()
        }
        if (menu != null) Box(Modifier.align(Alignment.TopEnd).offset(10.dp, (-11).dp)) { menu() }
    }
}

/** Tanggal penting terdekat buku ini. */
@Composable
private fun NextDate(nb: Notebook) {
    val today = LocalDate.now()
    val e = Exams.upcoming(nb.exams, today).firstOrNull() ?: return
    Text(Exams.countdown(e, today), color = if (Exams.daysLeft(e, today) <= 7) Warning else TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Lingkaran pilih di pojok kartu saat memilih banyak. */
@Composable
private fun PickMark(on: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).background(ChromeColor.copy(alpha = 0.92f), CircleShape).border(2.dp, ControlBorder, CircleShape))
        CheckBadge(on, size = 26.dp)
    }
}

/** Satu baris di tampilan daftar. */
@Composable
internal fun ItemRow(
    title: String, detail: String, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier,
    icons: @Composable () -> Unit = {}, favorite: Boolean = false, menu: (@Composable () -> Unit)? = null, image: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 76.dp).card(title, picked, onClick, onLong, Radii.button).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (picked != null) PickMark(picked)
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { image() }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (favorite) Icon(ToolIcons.of("star_fill"), tr("Favorit"), Modifier.size(15.dp), tint = Favorite)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(detail, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                icons()
            }
        }
        if (menu != null && picked == null) menu()
    }
}

@Composable
internal fun BookRow(nb: Notebook, store: ArtworkStore, link: CloudLink?, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, menu: (@Composable () -> Unit)? = null, time: String? = null) {
    val page = rememberPageThumb(store, nb, nb.pages.firstOrNull())
    val place = nb.folder.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    ItemRow(nb.name, meta(nb, time) + place, picked, onClick, onLong, modifier, { MetaIcons(nb, link) }, nb.favorite, menu) {
        BookCover(Covers.of(nb), nb.name, page = page, paper = Color(nb.paper.color.argb), locked = nb.locked)
    }
}

/** Sketsa: gambarnya sendiri yang jadi kartu. */
@Composable
internal fun SketchCard(s: ArtworkSummary, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, menu: (@Composable () -> Unit)? = null) {
    Column(modifier.card(s.name, picked, onClick, onLong).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(Radii.small).background(ChromeRaised), contentAlignment = Alignment.Center) {
            SketchImage(s, Modifier.fillMaxSize().padding(10.dp))
            if (picked != null) PickMark(picked, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Caption(s.name, 1, menu.takeIf { picked == null }) { Text("${s.width} × ${s.height} · ${ago(s.updatedAt)}", color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
internal fun SketchRow(s: ArtworkSummary, picked: Boolean?, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, menu: (@Composable () -> Unit)? = null) {
    ItemRow(s.name, tr("Sketsa") + " · ${s.width} × ${s.height} · ${ago(s.updatedAt)}", picked, onClick, onLong, modifier, menu = menu) {
        Box(Modifier.size(44.dp, 56.dp).clip(RoundedCornerShape(6.dp)).background(ChromeRaised), contentAlignment = Alignment.Center) { SketchImage(s, Modifier.fillMaxSize().padding(3.dp)) }
    }
}

@Composable
private fun SketchImage(s: ArtworkSummary, modifier: Modifier) {
    val thumb = rememberThumb(s.thumbnail, s.updatedAt)
    Box(modifier, contentAlignment = Alignment.Center) {
        val ratio = (s.width.toFloat() / s.height).coerceIn(0.2f, 5f)
        Box((if (ratio >= 1f) Modifier.fillMaxWidth() else Modifier.fillMaxHeight()).aspectRatio(ratio).shadow(2.dp, RoundedCornerShape(3.dp)).background(Color.White)) {
            thumb?.let { FinePicture(it, null, Modifier.fillMaxSize()) }
        }
    }
}

/** Folder: tumpukan kecil sampul di dalamnya, nama, dan jumlah isinya. */
@Composable
internal fun FolderCard(f: FolderNode, covers: List<Cover>, boards: Int, sub: Int, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, menu: @Composable () -> Unit) {
    Row(modifier.height(84.dp).card(f.name, null, onClick, onLong, idle = ChromeColor, outline = ChromeBorder).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(58.dp, 52.dp), contentAlignment = Alignment.CenterStart) {
            if (covers.isEmpty()) Box(Modifier.size(48.dp).background(ChromeRaised, Radii.small), contentAlignment = Alignment.Center) { Icon(ToolIcons.of("folder"), null, Modifier.size(24.dp), tint = TextSecondary) }
            else covers.take(3).withIndex().reversed().forEach { (i, c) ->
                Canvas(Modifier.offset((i * 11).dp).size((36 - i * 4).dp, (48 - i * 5).dp).shadow(1.dp, RoundedCornerShape(3.dp))) { drawCover(c) }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(f.name, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(booksAndBoards(f.total - boards, boards).ifEmpty { tr("Masih kosong").takeIf { sub == 0 } }, tr("%1\$s folder", sub).takeIf { sub > 0 }).joinToString(" · "),
                color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        menu()
    }
}

/** Halaman terakhir yang dibuka: satu ketukan untuk melanjutkan. */
@Composable
internal fun ContinueCard(nb: Notebook, index: Int, openedAt: Long?, store: ArtworkStore, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val thumb = rememberPageThumb(store, nb, nb.pages.getOrNull(index))
    Row(
        modifier.pressScale(source, 0.99f).clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card)
            .clickable(source, LocalIndication.current, role = Role.Button, onClickLabel = tr("Lanjutkan \"%1\$s\"", nb.name), onClick = onClick).height(IntrinsicSize.Min).heightIn(min = 168.dp),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.38f).background(ChromeRaised), contentAlignment = Alignment.BottomCenter) {
            // Bagian atas halaman terakhir, seperti buku yang terbuka di meja. Digambar sendiri supaya ukuran gambarnya tidak menentukan tinggi kartu.
            val sheet = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
            // Halaman mendatar tampil utuh dari tepi bawah, bukan sebagai kertas tegak yang separuhnya kosong.
            val lying = thumb?.takeIf { !nb.locked && it.width > it.height }
            Box(Modifier.padding(start = if (lying != null) 12.dp else 20.dp, end = if (lying != null) 12.dp else 20.dp, top = 18.dp).fillMaxWidth()
                .then(if (lying != null) Modifier.aspectRatio(lying.width / lying.height.toFloat()) else Modifier.fillMaxHeight()).shadow(4.dp, sheet).background(Color(nb.paper.color.argb), sheet).clip(sheet).drawBehind {
                val t = thumb.takeIf { !nb.locked } ?: return@drawBehind
                drawImage(t, dstSize = IntSize(size.width.roundToInt(), (size.width * t.height / t.width).roundToInt()), filterQuality = FilterQuality.Medium)
            }, contentAlignment = Alignment.Center) { if (nb.locked) Icon(ToolIcons.of("lock"), tr("Terkunci"), Modifier.size(28.dp), tint = Palette.Neutral500) }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Lanjutkan menulis"), color = AccentStrong, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(nb.name, color = TextPrimary, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Halaman %1\$s dari %2\$s", index + 1, nb.pages.size) + " · " + ago(openedAt ?: nb.updatedAt), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.weight(1f))
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(ToolIcons.of("pen"), null, Modifier.size(18.dp), tint = AccentStrong)
                Text(tr("Buka"), color = AccentStrong, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Cara cepat memulai sesuatu dari Beranda. */
@Composable
internal fun QuickTile(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, height: Dp = 96.dp) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    Column(
        modifier.pressScale(source).height(height).clip(Radii.card).background(if (primary) AccentFill else if (hovered) ChromeRaised else ChromeColor)
            .border(if (focused) 2.dp else 1.dp, if (focused) TextPrimary else if (primary) Color.Transparent else ChromeBorder, Radii.card)
            .clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(38.dp).background(if (primary) OnAccent.copy(alpha = 0.16f) else AccentSelected, Radii.small), contentAlignment = Alignment.Center) {
            Icon(ToolIcons.of(icon), null, Modifier.size(21.dp), tint = if (primary) OnAccent else AccentStrong)
        }
        Text(label, color = if (primary) OnAccent else TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Pemberitahuan atau ringkasan satu baris yang bisa diketuk, dalam satu kartu. */
@Composable
internal fun InfoRow(icon: String, title: String, detail: String?, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = AccentStrong, onClose: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clip(Radii.button).clickable(role = Role.Button, onClick = onClick).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClose != null) IconBtn("close", tr("Tutup"), onClose, size = 44.dp, iconSize = 18.dp, tint = TextSecondary)
        else Icon(ToolIcons.of("next"), null, Modifier.padding(end = 10.dp).size(16.dp), tint = TextSecondary)
    }
}
