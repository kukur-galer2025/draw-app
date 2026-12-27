package com.drawpaint.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.cloud.CommentThread
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.NoteComment
import com.drawpaint.app.data.cloud.OnlineMember
import com.drawpaint.app.data.cloud.SyncSession
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat get() = DateTimeFormatter.ofPattern("d MMM ${I18n.clock}", I18n.locale)

internal fun commentTime(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(timeFormat) }.getOrDefault("")

/** Tanggal dari server, mis. "2 Jan 2027". */
internal fun dayOf(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", I18n.locale)) }.getOrDefault(iso.take(10))

private fun toast(context: Context, t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

/**
 * Daftar komentar buku bersama: di halaman ini atau semua halaman. Ketuk untuk membuka utasnya
 * (dan pindah ke halamannya); "Tambah komentar" lalu ketuk titik di halaman.
 */
@Composable
internal fun CommentPanel(
    session: SyncSession, pages: List<String>, currentPage: String, placing: Boolean, showResolved: Boolean,
    onPlace: (Boolean) -> Unit, onShowResolved: (Boolean) -> Unit, onOpen: (CommentThread) -> Unit,
) {
    val comments by session.comments.collectAsState()
    var allPages by remember { mutableStateOf(false) }
    val all = Comments.threads(comments)
    val threads = all.filter { (allPages || it.root.pageId == currentPage) && (showResolved || !it.root.resolved) }
        .sortedWith(compareBy<CommentThread> { pages.indexOf(it.root.pageId) }.thenBy { it.root.y }.thenBy { it.root.x })
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AppButton(if (placing) tr("Batal menambah") else tr("Tambah komentar"), { onPlace(!placing) }, Modifier.fillMaxWidth(), if (placing) ButtonKind.OUTLINE else ButtonKind.FILL, icon = if (placing) "close" else "comments")
        PanelNote(if (placing) tr("Ketuk titik di halaman yang mau dikomentari.") else tr("Komentar tidak mengubah tulisan. Tandanya bisa diketuk langsung di halaman."))
        if (all.isNotEmpty()) {
            Segmented(listOf(false to tr("Halaman ini"), true to tr("Semua halaman")), allPages, { allPages = it }, Modifier.fillMaxWidth())
            if (all.any { it.root.resolved }) SettingGroup(null) { ToggleRow(tr("Tampilkan yang sudah selesai"), showResolved, onShowResolved) }
        }
        if (threads.isEmpty()) {
            val open = all.count { showResolved || !it.root.resolved }
            PanelNote(
                if (all.isEmpty()) tr("Belum ada komentar di buku ini.")
                else if (open == 0) tr("Semua komentar sudah selesai.")
                else tr("Belum ada komentar di halaman ini. Ada %1\$s di halaman lain.", open),
            )
        }
        threads.forEach { th -> ThreadCard(th, if (allPages) pages.indexOf(th.root.pageId) + 1 else null) { onOpen(th) } }
    }
}

@Composable
private fun ThreadCard(th: CommentThread, page: Int?, onClick: () -> Unit) {
    val c = th.root
    Column(
        Modifier.fillMaxWidth().clip(Radii.card).border(1.dp, ChromeBorder, Radii.card).clickable(role = Role.Button, onClick = onClick).padding(12.dp).alpha(if (c.resolved) 0.75f else 1f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Writer(c.userName, c.userColor, listOfNotNull(commentTime(c.createdAt), page?.let { tr("Halaman %1\$s", it) }).joinToString(" · "))
        Text(commentText(c.body, c.mentions), color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (th.replies.isNotEmpty() || c.resolved) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (th.replies.isNotEmpty()) Fact("comments", tr("%1\$s balasan", th.replies.size))
            if (c.resolved) Fact("check", tr("Selesai"))
        }
    }
}

@Composable
private fun Fact(icon: String, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    Icon(ToolIcons.of(icon), null, Modifier.size(15.dp), tint = AccentStrong)
    Text(text, color = AccentStrong, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

/** Nama penulis, waktunya, dan tombol di ujung baris. */
@Composable
private fun Writer(name: String, color: String, detail: String, trailing: (@Composable () -> Unit)? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
    Avatar(name, color, 30)
    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        Text(name, color = TextPrimary, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    trailing?.invoke()
}

/** Tulis komentar baru di titik yang diketuk. */
@Composable
internal fun NewCommentSheet(members: List<OnlineMember>, onDismiss: () -> Unit, onSend: suspend (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var sending by remember { mutableStateOf(false) }
    AppSheet(tr("Komentar baru"), { if (!sending) onDismiss() }, width = 460.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT, enabled = !sending)
        AppButton(tr("Kirim"), {
            sending = true
            scope.launch {
                try {
                    onSend(body.text.trim()); onDismiss()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    sending = false; toast(context, tr("Gagal mengirim: %1\$s", cloudError(e)))
                }
            }
        }, enabled = body.text.isNotBlank(), loading = sending)
    }) { MentionField(body, { body = it }, tr("Tulis komentar"), members, lines = 3, focus = true) }
}

/** Satu utas komentar: balas, tandai selesai, ubah atau hapus komentar sendiri. */
@Composable
internal fun CommentThreadSheet(session: SyncSession, rootId: String, pageNumber: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val comments by session.comments.collectAsState()
    val role by session.role.collectAsState()
    val thread = Comments.threads(comments).firstOrNull { it.root.id == rootId }
    var reply by remember { mutableStateOf(TextFieldValue("")) }
    val members = rememberMentionable(session)
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf(TextFieldValue("")) }
    var deleting by remember { mutableStateOf<NoteComment?>(null) }
    val me = session.myId

    fun run(op: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                op()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, tr("Gagal: %1\$s", cloudError(e)))
            } finally {
                busy = false
            }
        }
    }

    // Juga saat balasan baru masuk ke utas yang sedang dibuka.
    LaunchedEffect(rootId, thread?.replies?.size) { if (thread != null) session.markThreadRead(rootId) }
    if (thread == null) {
        // Utasnya dihapus (oleh kita atau anggota lain).
        AppSheet(tr("Komentar"), onDismiss, width = 440.dp) { Text(tr("Komentar ini sudah dihapus."), color = TextSecondary, fontSize = 14.sp) }
        return
    }
    val root = thread.root
    AppSheet(tr("Komentar"), onDismiss, note = tr("Halaman %1\$s", pageNumber), footer = {
        MentionField(reply, { reply = it }, tr("Balas"), members, Modifier.weight(1f))
        AppButton(tr("Kirim"), { run { session.replyComment(root.id, reply.text.trim()); reply = TextFieldValue("") } }, enabled = reply.text.isNotBlank(), loading = busy && reply.text.isNotBlank())
    }) {
        (listOf(root) + thread.replies).forEachIndexed { i, c ->
            Column(Modifier.fillMaxWidth().padding(start = if (i == 0) 0.dp else 24.dp).clip(Radii.card).background(if (i == 0) AccentSelected else ChromeRaised).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val menu = listOfNotNull(
                    if (Comments.canEdit(c, me)) ShelfOption("rename", tr("Ubah")) { editing = c.id; editText = TextFieldValue(c.body, TextRange(c.body.length)) } else null,
                    if (Comments.canDelete(c, me, role)) ShelfOption("delete", tr("Hapus"), danger = true) { deleting = c } else null,
                )
                Writer(c.userName, c.userColor, commentTime(c.createdAt)) {
                    if (menu.isNotEmpty() && editing != c.id) Box {
                        var open by remember { mutableStateOf(false) }
                        IconBtn("dots", tr("Menu komentar"), { open = true }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary)
                        IconMenu(open, menu) { open = false }
                    }
                }
                if (editing == c.id) {
                    MentionField(editText, { editText = it }, tr("Tulis komentar"), members, lines = 2, focus = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        AppButton(tr("Batal"), { editing = null }, kind = ButtonKind.TEXT, height = 40.dp)
                        AppButton(tr("Simpan"), { run { session.editComment(c.id, editText.text.trim()); editing = null } }, enabled = !busy && editText.text.isNotBlank(), height = 40.dp)
                    }
                } else Text(commentText(c.body, c.mentions), color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp)
            }
        }
        if (Comments.canResolve(root, me, role)) AppButton(if (root.resolved) tr("Buka lagi") else tr("Tandai selesai"), { run { session.resolveComment(root.id, !root.resolved) } },
            Modifier.align(Alignment.End), if (root.resolved) ButtonKind.OUTLINE else ButtonKind.SOFT, icon = if (root.resolved) "undo" else "check", enabled = !busy, height = 44.dp)
        else if (root.resolved) Fact("check", tr("Selesai"))
    }
    deleting?.let { c ->
        ConfirmSheet(tr("Hapus komentar?"), if (c.id == root.id && thread.replies.isNotEmpty()) tr("Balasannya ikut dihapus.") else tr("Ini tidak bisa dibatalkan."), tr("Hapus"), { deleting = null }) {
            deleting = null; run { session.deleteComment(c.id) }
        }
    }
}
