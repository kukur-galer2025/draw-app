package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.cloud.CommentThread
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.NoteComment
import com.drawpaint.app.data.cloud.SyncSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFormat get() = DateTimeFormatter.ofPattern("d MMM HH:mm", com.drawpaint.app.I18n.locale)

internal fun commentTime(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(timeFormat) }.getOrDefault("")

private fun toastShort(context: android.content.Context, t: String) =
    android.widget.Toast.makeText(context, t, android.widget.Toast.LENGTH_SHORT).show()

private fun parseColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Palette.Neutral500)

/**
 * Daftar komentar buku bersama: di halaman ini atau semua halaman. Ketuk untuk membuka utasnya
 * (dan pindah ke halamannya); "Tambah komentar" lalu ketuk titik di halaman.
 */
@Composable
fun CommentPanel(
    session: SyncSession,
    pages: List<String>,
    currentPage: String,
    placing: Boolean,
    showResolved: Boolean,
    onPlace: (Boolean) -> Unit,
    onShowResolved: (Boolean) -> Unit,
    onOpen: (CommentThread) -> Unit,
) {
    val comments by session.comments.collectAsState()
    var allPages by remember { mutableStateOf(false) }
    val threads = Comments.threads(comments)
        .filter { (allPages || it.root.pageId == currentPage) && (showResolved || !it.root.resolved) }
        .sortedWith(compareBy<CommentThread> { pages.indexOf(it.root.pageId) }.thenBy { it.root.y }.thenBy { it.root.x })
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(tr("Komentar"))
        ToolButton(if (placing) tr("Ketuk titik di halaman… (batal)") else tr("💬 Tambah komentar"), Modifier.fillMaxWidth(), selected = true) { onPlace(!placing) }
        Text(tr("Komentar tidak mengubah tulisan. Ketuk tanda komentar di halaman dengan jari untuk membukanya."), color = TextSecondary, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Halaman ini"), Modifier.weight(1f), selected = !allPages) { allPages = false }
            ToolButton(tr("Semua halaman"), Modifier.weight(1f), selected = allPages) { allPages = true }
        }
        SwitchRow(tr("Tampilkan yang sudah selesai"), showResolved, onShowResolved)
        if (threads.isEmpty()) Text(if (allPages) tr("Belum ada komentar di buku ini.") else tr("Belum ada komentar di halaman ini."), color = TextSecondary, fontSize = 12.sp)
        threads.forEach { th ->
            val c = th.root
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).clickable { onOpen(th) }.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(c.userColor)))
                    Spacer(Modifier.width(6.dp))
                    Text(c.userName, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (allPages) Text(tr("hal. %1\$s", pages.indexOf(c.pageId) + 1), color = TextSecondary, fontSize = 11.sp)
                }
                Text(commentText(c.body, c.mentions), color = if (c.resolved) TextSecondary else TextPrimary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    if (th.replies.isNotEmpty()) add("${th.replies.size} balasan")
                    if (c.resolved) add(tr("✓ selesai"))
                }
                if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = Accent, fontSize = 11.sp)
            }
        }
    }
}

/** Tulis komentar baru di titik yang diketuk. */
@Composable
fun NewCommentDialog(members: List<com.drawpaint.app.data.cloud.OnlineMember>, onDismiss: () -> Unit, onSend: suspend (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var sending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(tr("Komentar baru")) },
        text = {
            MentionField(body, { body = it }, tr("Tulis komentar"), members, minLines = 3)
        },
        confirmButton = {
            TextButton(enabled = body.text.isNotBlank() && !sending, onClick = {
                sending = true
                scope.launch {
                    try {
                        onSend(body.text.trim()); onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        sending = false; toastShort(context, tr("Gagal mengirim: %1\$s", e.message))
                    }
                }
            }) { Text(if (sending) tr("Mengirim…") else tr("Kirim")) }
        },
        dismissButton = { TextButton(enabled = !sending, onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

/** Satu utas komentar: balas, tandai selesai, ubah atau hapus komentar sendiri. */
@Composable
fun CommentThreadDialog(session: SyncSession, rootId: String, pageNumber: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val comments by session.comments.collectAsState()
    val role by session.role.collectAsState()
    val thread = Comments.threads(comments).firstOrNull { it.root.id == rootId }
    var reply by remember { mutableStateOf(TextFieldValue("")) }
    val members = rememberMentionable(session)
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<NoteComment?>(null) }
    var editText by remember { mutableStateOf(TextFieldValue("")) }
    val me = session.myId

    fun run(op: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                op()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toastShort(context, tr("Gagal: %1\$s", e.message))
            } finally {
                busy = false
            }
        }
    }

    // Juga saat balasan baru masuk ke utas yang sedang dibuka.
    LaunchedEffect(rootId, thread?.replies?.size) { if (thread != null) session.markThreadRead(rootId) }
    if (thread == null) {
        // Utasnya dihapus (oleh kita atau anggota lain).
        AlertDialog(onDismissRequest = onDismiss, title = { Text(tr("Komentar")) }, text = { Text(tr("Komentar ini sudah dihapus.")) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } })
        return
    }
    val root = thread.root
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Komentar · hal. %1\$s", pageNumber)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(root) + thread.replies).forEach { c ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(c.userColor)))
                                Spacer(Modifier.width(6.dp))
                                Text(c.userName, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(commentTime(c.createdAt), color = TextSecondary, fontSize = 11.sp)
                            }
                            if (editing?.id == c.id) {
                                MentionField(editText, { editText = it }, tr("Komentar"), members, minLines = 2)
                                Row {
                                    TextButton(enabled = !busy && editText.text.isNotBlank(), onClick = {
                                        run { session.editComment(c.id, editText.text.trim()); editing = null }
                                    }) { Text(tr("Simpan")) }
                                    TextButton(onClick = { editing = null }) { Text(tr("Batal")) }
                                }
                            } else {
                                Text(commentText(c.body, c.mentions), color = TextPrimary, fontSize = 13.sp)
                                Row {
                                    if (Comments.canEdit(c, me)) TextButton(enabled = !busy, onClick = { editing = c; editText = TextFieldValue(c.body, TextRange(c.body.length)) }) { Text(tr("Ubah")) }
                                    if (Comments.canDelete(c, me, role)) TextButton(enabled = !busy, onClick = {
                                        run { session.deleteComment(c.id) }
                                    }) { Text(tr("Hapus"), color = Danger) }
                                }
                            }
                        }
                    }
                }
                MentionField(reply, { reply = it }, tr("Balas"), members)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("Kirim balasan"), Modifier.weight(1f), enabled = !busy && reply.text.isNotBlank()) {
                        run { session.replyComment(root.id, reply.text.trim()); reply = TextFieldValue("") }
                    }
                    if (Comments.canResolve(root, me, role)) {
                        ToolButton(if (root.resolved) tr("Buka lagi") else tr("✓ Selesai"), enabled = !busy) {
                            run { session.resolveComment(root.id, !root.resolved) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}
