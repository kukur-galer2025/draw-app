package com.drawpaint.app.ui

import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.data.storageFull
import com.drawpaint.app.tr
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.SyncSession
import java.io.IOException

private val TOKEN = Regex("[A-Za-z0-9]{32}")

/** Ambil token undangan dari link (https://draw.amania.id/i/…, drawpaint://invite/…) atau token mentah. */
fun inviteTokenFrom(text: String?): String? {
    val t = text?.trim().orEmpty()
    if (t.isEmpty()) return null
    Regex("(?:/i/|invite/)([A-Za-z0-9]{32})").find(t)?.let { return it.groupValues[1] }
    return t.takeIf { TOKEN.matches(it) }
}

fun cloudError(e: Throwable): String = when {
    e is ApiException && e.status == 401 -> tr("Sesi masuk berakhir. Masuk lagi, ya.")
    e is ApiException && e.status == 403 -> tr("Kamu tidak punya akses untuk ini.")
    e is ApiException && e.status == 404 -> tr("Tidak ditemukan di server.")
    e is ApiException && e.status == 429 -> tr("Terlalu banyak permintaan. Coba lagi sebentar.")
    e is ApiException -> e.message ?: tr("Server menolak permintaan ini.")
    e is IOException && !storageFull(e) -> tr("Tidak bisa terhubung ke server. Periksa internet.")
    else -> reasonOf(e)
}

private fun hexColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Palette.Neutral500)

internal fun cloudToast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun shareText(context: Context, text: String, title: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
    context.startActivity(Intent.createChooser(i, title))
}

internal fun copyLink(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Link", text))
    cloudToast(context, tr("Link disalin"))
}

@Composable
fun Avatar(name: String, color: String, size: Int = 28) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(hexColor(color)).border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.Bold)
    }
}

// ================================================================ orang di editor

/** Anggota yang sedang online di buku ini. Ketuk: siapa ada di halaman mana, lalu lompat ke sana. */
@Composable
internal fun People(session: SyncSession, pages: List<String>, currentPage: String, onJump: (Int) -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val members by session.members.collectAsState()
    val viewing by session.viewing.collectAsState()
    val others = members.filter { it.id != session.myId }
    if (others.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val here = others.count { viewing[it.id] == currentPage }
    val label = if (here > 0) tr("%1\$s orang online, %2\$s di halaman ini", others.size, here) else tr("%1\$s orang online", others.size)
    Box(modifier) {
        Row(Modifier.clip(Radii.button).clickable(role = Role.Button) { open = true }.semantics(mergeDescendants = true) { contentDescription = label }.heightIn(min = 44.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            others.take(3).forEach { m -> Box(Modifier.clip(CircleShape).background(ChromeColor).padding(2.dp)) { Avatar(m.name, m.color, 26) } }
            if (others.size > 3) Text("+${others.size - 3}", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
        }
        AppMenu(open, { open = false }) {
            others.forEach { m ->
                val idx = viewing[m.id]?.let { pages.indexOf(it) }?.takeIf { it >= 0 }
                DropdownMenuItem(
                    leadingIcon = { Avatar(m.name, m.color, 28) },
                    text = {
                        Column {
                            Text(m.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (idx != null) tr("Di halaman %1\$s", idx + 1) else tr("Belum membuka halaman"), color = TextSecondary, fontSize = 12.sp)
                        }
                    },
                    enabled = idx != null, onClick = { open = false; idx?.let(onJump) },
                )
            }
            HorizontalDivider(color = ChromeBorder)
            DropdownMenuItem(leadingIcon = { Icon(ToolIcons.of("person"), null, Modifier.size(20.dp), tint = TextSecondary) }, text = { Text(tr("Kelola anggota"), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium) }, onClick = { open = false; onManage() })
        }
    }
}
