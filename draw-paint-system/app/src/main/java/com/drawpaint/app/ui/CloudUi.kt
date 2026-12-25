package com.drawpaint.app.ui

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.InviteLink
import com.drawpaint.app.data.cloud.InvitePreview
import com.drawpaint.app.data.cloud.RemoteMember
import com.drawpaint.app.data.cloud.RemoteNotebook
import com.drawpaint.app.data.cloud.SyncSession
import com.drawpaint.app.data.cloud.SyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    e is ApiException && e.status == 401 -> tr("Sesi login berakhir. Masuk lagi.")
    e is ApiException && e.status == 403 -> tr("Anda tidak punya akses untuk ini.")
    e is ApiException && e.status == 404 -> tr("Tidak ditemukan di server.")
    e is ApiException && e.status == 429 -> tr("Terlalu banyak permintaan. Coba lagi sebentar.")
    e is ApiException -> e.message ?: tr("Server menolak permintaan")
    e is IOException -> tr("Tidak bisa terhubung ke server. Periksa internet.")
    else -> e.message ?: tr("Terjadi kesalahan")
}

private fun hexColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Palette.Green550)

private fun cloudToast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun shareText(context: Context, text: String, title: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
    context.startActivity(Intent.createChooser(i, title))
}

private fun copyText(context: Context, text: String) {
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

// ================================================================ akun

/** Kolom kata sandi dengan tombol untuk melihat yang diketik. */
@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(value, { onChange(it.take(100)) }, singleLine = true, label = { Text(label) },
        visualTransformation = if (shown) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { TextButton(onClick = { shown = !shown }) { Text(if (shown) tr("Tutupi") else tr("Lihat")) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
}

@Composable
fun AccountDialog(cloud: Cloud, onDismiss: () -> Unit, onSyncNow: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by cloud.account.user.collectAsState()
    var mode by remember { mutableStateOf("login") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(user?.email ?: "") }
    var password by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(cloud.account.server) }
    var showServer by remember { mutableStateOf(false) }
    var autoSync by remember { mutableStateOf(cloud.account.autoSync) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf(false) }
    var newPassword by remember { mutableStateOf("") }

    fun run(block: suspend () -> Unit) {
        busy = true; error = null; info = null
        scope.launch {
            runCatching { block() }.onFailure { error = cloudError(it) }
            busy = false
        }
    }

    val u = user
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(if (u != null) tr("Akun cloud") else if (mode == "register") tr("Daftar akun") else if (mode == "forgot") tr("Lupa kata sandi") else tr("Masuk")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (u != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(u.name, u.color, 40)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(u.name, fontWeight = FontWeight.Medium)
                            Text(u.email, fontSize = 12.sp, color = TextSecondary)
                        }
                    }
                    SwitchRow(tr("Sinkron otomatis semua buku catatan"), autoSync) { autoSync = it; cloud.account.autoSync = it }
                    Text(tr("Buku catatan baru ikut diunggah, dan buku dari perangkat lain ikut diunduh. Gambar (mode melukis) tidak disinkronkan."),
                        fontSize = 12.sp, color = TextSecondary)
                    Text("Server: ${cloud.account.server}", fontSize = 11.sp, color = TextSecondary)
                    if (changing) {
                        Text(tr("Ganti kata sandi"), fontWeight = FontWeight.Medium)
                        PasswordField(password, { password = it }, tr("Kata sandi sekarang"))
                        PasswordField(newPassword, { newPassword = it }, tr("Kata sandi baru, minimal 8 karakter"))
                        Text(tr("Perangkat lain akan keluar dan perlu masuk lagi dengan kata sandi baru."), fontSize = 12.sp, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(enabled = !busy, onClick = { changing = false; password = ""; newPassword = ""; error = null }) { Text(tr("Batal")) }
                            TextButton(enabled = !busy && password.isNotEmpty() && newPassword.length >= 8, onClick = {
                                run {
                                    cloud.changePassword(password, newPassword)
                                    password = ""; newPassword = ""; changing = false
                                    info = tr("Kata sandi sudah diganti.")
                                }
                            }) { Text(if (busy) tr("Tunggu…") else tr("Simpan")) }
                        }
                    } else if (!deleting) TextButton(onClick = { changing = true; password = ""; error = null; info = null }) { Text(tr("Ganti kata sandi")) }
                    if (!deleting) TextButton(onClick = { deleting = true; changing = false; error = null }) { Text(tr("Hapus akun…"), color = Danger) }
                    else {
                        Text(tr("Hapus akun permanen?"), fontWeight = FontWeight.Medium, color = Danger)
                        Text(tr("Akun, buku yang Anda miliki di cloud (termasuk di perangkat anggota), rekaman, transkrip, dan komentar Anda ") +
                            tr("dihapus dari server dan tidak bisa dikembalikan. Buku di perangkat ini tetap ada, tapi tidak tersinkron lagi."),
                            fontSize = 12.sp, color = TextSecondary)
                        PasswordField(deletePassword, { deletePassword = it }, tr("Kata sandi untuk konfirmasi"))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(enabled = !busy, onClick = { deleting = false; deletePassword = "" }) { Text(tr("Batal")) }
                            TextButton(enabled = !busy && deletePassword.isNotEmpty(), onClick = {
                                run {
                                    cloud.deleteAccount(deletePassword) {
                                        val store = com.drawpaint.app.data.ArtworkStore(context)
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Cloud.unlinkAll(store) }
                                    }
                                    deletePassword = ""; deleting = false
                                    cloudToast(context, tr("Akun dihapus"))
                                }
                            }) { Text(if (busy) tr("Menghapus…") else tr("Hapus akun permanen"), color = Danger) }
                        }
                    }
                } else {
                    if (mode == "register") {
                        OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text(tr("Nama")) }, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(email, { email = it.trim().take(120) }, singleLine = true, label = { Text("Email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                    if (mode != "forgot") {
                        PasswordField(password, { password = it }, tr("Kata sandi"))
                    }
                    if (mode == "register") Text(tr("Minimal 8 karakter."), fontSize = 11.sp, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (mode != "login") TextButton(onClick = { mode = "login"; error = null }) { Text(tr("Sudah punya akun")) }
                        if (mode != "register") TextButton(onClick = { mode = "register"; error = null }) { Text(tr("Daftar")) }
                        if (mode == "login") TextButton(onClick = { mode = "forgot"; error = null }) { Text(tr("Lupa sandi")) }
                    }
                    TextButton(onClick = { showServer = !showServer }) { Text(if (showServer) tr("Sembunyikan server") else tr("Atur server")) }
                    if (showServer) {
                        OutlinedTextField(server, { server = it.trim() }, singleLine = true, label = { Text(tr("Alamat server")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                        Text(tr("Bawaan: https://draw.amania.id. Untuk uji di Wi-Fi rumah: http://IP-PC:8000 (hanya versi debug)."),
                            fontSize = 11.sp, color = TextSecondary)
                    }
                }
                info?.let { Text(it, color = Success, fontSize = 13.sp) }
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            if (u != null) {
                Row {
                    if (onSyncNow != null) TextButton(enabled = !busy, onClick = { onSyncNow(); onDismiss() }) { Text(tr("Sinkron sekarang")) }
                    TextButton(enabled = !busy, onClick = { run { cloud.logout(); cloudToast(context, tr("Keluar dari akun")) } }) { Text(tr("Keluar")) }
                }
            } else {
                TextButton(
                    enabled = !busy && email.contains('@') && (mode == "forgot" || password.length >= (if (mode == "register") 8 else 1)) &&
                        (mode != "register" || name.isNotBlank()),
                    onClick = {
                        cloud.account.server = server
                        run {
                            when (mode) {
                                "register" -> { cloud.register(name.trim(), email, password); cloudToast(context, tr("Akun dibuat")) }
                                "forgot" -> info = cloud.forgotPassword(email).ifEmpty { tr("Kalau email terdaftar, link atur ulang sudah dikirim.") }
                                else -> { cloud.login(email, password); cloudToast(context, tr("Berhasil masuk")) }
                            }
                        }
                    },
                ) { Text(if (busy) tr("Tunggu…") else when (mode) { "register" -> tr("Daftar"); "forgot" -> tr("Kirim link"); else -> tr("Masuk") }) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

// ================================================================ bagikan (kolaborasi)

/**
 * Bagikan buku catatan: unggah ke cloud, buat link undangan, atur anggota.
 * [onLinkChanged] dipanggil bila buku baru tersambung atau sambungannya diputus.
 */
@Composable
fun ShareDialog(
    cloud: Cloud,
    store: ArtworkStore,
    notebooks: NotebookStore,
    notebook: Notebook,
    onLinkChanged: () -> Unit,
    onNeedAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by cloud.account.user.collectAsState()
    var link by remember { mutableStateOf(CloudLink.load(store, notebook.id)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var members by remember { mutableStateOf<List<RemoteMember>>(emptyList()) }
    var invites by remember { mutableStateOf<List<InviteLink>>(emptyList()) }
    var newRole by remember { mutableStateOf(CloudRole.EDITOR) }
    var days by remember { mutableStateOf<Int?>(7) }
    var created by remember { mutableStateOf<InviteLink?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    fun run(label: String, block: suspend () -> Unit) {
        busy = label; error = null
        scope.launch {
            runCatching { block() }.onFailure { error = cloudError(it) }
            busy = null
        }
    }

    val l = link
    val isOwner = l?.role == CloudRole.OWNER
    LaunchedEffect(l?.remoteId, reload, user?.id) {
        if (l == null || user == null) return@LaunchedEffect
        runCatching {
            members = cloud.members(l.remoteId)
            if (l.role == CloudRole.OWNER) invites = cloud.invites(l.remoteId).filter { it.status == "active" }
        }.onFailure { error = cloudError(it) }
    }

    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Bagikan \"%1\$s\"", notebook.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    user == null -> {
                        Text(tr("Masuk ke akun cloud dulu untuk berbagi dan menulis bersama teman."))
                        ToolButton(tr("Masuk / daftar"), selected = true) { onNeedAccount() }
                    }
                    l == null -> {
                        Text(tr("Unggah buku ini ke cloud. Setelah itu Anda bisa membuat link undangan, dan goresan semua anggota muncul langsung di layar masing-masing."))
                        Text(tr("%1\$s halaman akan diunggah. Rekaman suara ikut diunggah.", notebook.pages.size), fontSize = 12.sp, color = TextSecondary)
                        ToolButton(tr("Unggah ke cloud"), selected = true, enabled = busy == null) {
                            run(tr("Mengunggah %1\$s halaman…", notebook.pages.size)) {
                                val r = withContext(Dispatchers.IO) { CloudSync.publish(cloud, store, notebooks, notebook) }
                                link = r
                                onLinkChanged()
                            }
                        }
                    }
                    else -> {
                        Text(tr("Peran Anda: %1\$s", l.role.label), fontSize = 12.sp, color = TextSecondary)
                        if (isOwner) {
                            Text(tr("Link undangan"), fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ToolButton(tr("Bisa mengedit"), selected = newRole == CloudRole.EDITOR) { newRole = CloudRole.EDITOR }
                                ToolButton(tr("Hanya melihat"), selected = newRole == CloudRole.VIEWER) { newRole = CloudRole.VIEWER }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1 to tr("1 hari"), 7 to tr("7 hari"), 30 to tr("30 hari"), null to tr("Selamanya")).forEach { (d, label) ->
                                    ToolButton(label, selected = days == d) { days = d }
                                }
                            }
                            ToolButton(tr("Buat link"), selected = true, enabled = busy == null) {
                                run(tr("Membuat link…")) {
                                    created = cloud.createInvite(l.remoteId, newRole, days, null)
                                    reload++
                                }
                            }
                            created?.url?.let { url ->
                                Surface(color = ChromeRaised, shape = RoundedCornerShape(10.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(url, fontSize = 12.sp, color = TextPrimary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                                            ToolButton(tr("Bagikan"), selected = true) {
                                                shareText(context, tr("Ayo menulis bersama di \"%1\$s\": %2\$s", notebook.name, url), tr("Undangan buku catatan"))
                                            }
                                            ToolButton(tr("Salin")) { copyText(context, url) }
                                        }
                                        Text(tr("Link lengkap hanya tampil sekali. Simpan atau bagikan sekarang."), fontSize = 11.sp, color = TextSecondary)
                                    }
                                }
                            }
                            if (invites.isNotEmpty()) {
                                Text(tr("Link aktif"), fontSize = 12.sp, color = TextSecondary)
                                invites.forEach { inv ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("${inv.hint}… · ${inv.role.label}", fontSize = 13.sp)
                                            Text(tr("Dipakai %1\$s%2\$s kali", inv.uses, inv.maxUses?.let { "/$it" } ?: "") +
                                                (inv.expiresAt?.let { tr(" · berlaku s/d %1\$s", it.take(10)) } ?: tr(" · tanpa batas waktu")),
                                                fontSize = 11.sp, color = TextSecondary)
                                        }
                                        TextButton(onClick = { run(tr("Mencabut link…")) { cloud.revokeInvite(l.remoteId, inv.id); reload++ } }) { Text(tr("Cabut")) }
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                        Text(tr("Anggota (%1\$s)", members.size), fontWeight = FontWeight.Medium)
                        members.forEach { m ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Avatar(m.name, m.color)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(m.name + if (m.userId == user?.id) " (Anda)" else "", fontSize = 13.sp)
                                    Text(m.role.label, fontSize = 11.sp, color = TextSecondary)
                                }
                                if (isOwner && m.role != CloudRole.OWNER) {
                                    TextButton(onClick = {
                                        val r = if (m.role == CloudRole.EDITOR) CloudRole.VIEWER else CloudRole.EDITOR
                                        run(tr("Mengubah peran…")) { cloud.setRole(l.remoteId, m.userId, r); reload++ }
                                    }) { Text(if (m.role == CloudRole.EDITOR) tr("Jadikan pelihat") else tr("Izinkan edit")) }
                                    TextButton(onClick = { run(tr("Mengeluarkan…")) { cloud.removeMember(l.remoteId, m.userId); reload++ } }) { Text(tr("Keluarkan")) }
                                }
                            }
                        }
                        HorizontalDivider()
                        if (isOwner) {
                            TextButton(onClick = { confirm = "delete" }) { Text(tr("Hapus dari cloud (salinan di perangkat ini tetap ada)")) }
                        } else {
                            TextButton(onClick = { confirm = "leave" }) { Text(tr("Keluar dari buku ini")) }
                        }
                    }
                }
                busy?.let { Text(it, color = TextSecondary, fontSize = 13.sp) }
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Selesai")) } },
    )

    confirm?.let { what ->
        val lk = link ?: return@let
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "delete") tr("Hapus dari cloud?") else tr("Keluar dari buku?")) },
            text = {
                Text(if (what == "delete") tr("Semua anggota kehilangan akses dan data di server dihapus. Salinan di perangkat ini tetap bisa dibuka.")
                else tr("Anda tidak menerima perubahan lagi. Salinan di perangkat ini tetap ada."))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    run(if (what == "delete") tr("Menghapus…") else tr("Keluar…")) {
                        if (what == "delete") cloud.deleteRemote(lk.remoteId) else cloud.leave(lk.remoteId)
                        withContext(Dispatchers.IO) { CloudLink.delete(store, notebook.id) }
                        cloud.account.ignored = cloud.account.ignored + lk.remoteId
                        link = null
                        onLinkChanged()
                    }
                }) { Text(if (what == "delete") tr("Hapus") else tr("Keluar dari buku")) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Batal")) } },
        )
    }
}

// ================================================================ gabung lewat link

@Composable
fun JoinDialog(
    cloud: Cloud,
    store: ArtworkStore,
    notebooks: NotebookStore,
    initialToken: String?,
    onNeedAccount: () -> Unit,
    onJoined: (Notebook) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val user by cloud.account.user.collectAsState()
    var text by remember { mutableStateOf(initialToken.orEmpty()) }
    var preview by remember { mutableStateOf<InvitePreview?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val token = inviteTokenFrom(text)

    LaunchedEffect(token, user?.id) {
        preview = null
        if (token == null || user == null) return@LaunchedEffect
        busy = tr("Memeriksa undangan…"); error = null
        runCatching { preview = cloud.previewInvite(token) }.onFailure { error = cloudError(it) }
        busy = null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Gabung ke buku catatan")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initialToken == null) {
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(tr("Tempel link undangan")) }, modifier = Modifier.fillMaxWidth())
                }
                if (user == null) {
                    Text(tr("Masuk ke akun cloud dulu untuk menerima undangan."))
                    ToolButton(tr("Masuk / daftar"), selected = true) { onNeedAccount() }
                }
                preview?.let { p ->
                    Surface(color = ChromeRaised, shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.padding(12.dp).fillMaxWidth()) {
                            Text(p.title.ifEmpty { tr("Buku catatan") }, fontWeight = FontWeight.Medium)
                            Text(tr("Dari %1\$s · %2\$s anggota", p.ownerName, p.membersCount), fontSize = 12.sp, color = TextSecondary)
                            Text(tr("Anda akan: %1\$s", p.role.label), fontSize = 12.sp, color = TextSecondary)
                        }
                    }
                    when (p.status) {
                        "active" -> Unit
                        "expired" -> Text(tr("Link ini sudah kedaluwarsa. Minta link baru ke pemilik."), color = Danger)
                        "revoked" -> Text(tr("Link ini sudah dicabut pemiliknya."), color = Danger)
                        "used_up" -> Text(tr("Link ini sudah mencapai batas pemakaian."), color = Danger)
                        "notebook_gone" -> Text(tr("Buku ini sudah dihapus pemiliknya."), color = Danger)
                        else -> Text(tr("Status undangan: %1\$s", p.status), fontSize = 13.sp)
                    }
                }
                if (text.isNotBlank() && token == null) Text(tr("Link undangan tidak dikenali."), color = Danger, fontSize = 13.sp)
                busy?.let { Text(it, color = TextSecondary, fontSize = 13.sp) }
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            val p = preview
            TextButton(
                enabled = busy == null && token != null && user != null && p != null && p.status == "active",
                onClick = {
                    val t = token ?: return@TextButton
                    busy = tr("Mengunduh buku…"); error = null
                    scope.launch {
                        runCatching {
                            val remoteId = cloud.acceptInvite(t)
                            cloud.account.ignored = cloud.account.ignored - remoteId
                            withContext(Dispatchers.IO) { CloudSync.download(cloud, store, notebooks, remoteId) }
                        }.onSuccess { onJoined(it) }.onFailure { error = cloudError(it) }
                        busy = null
                    }
                },
            ) { Text(tr("Gabung")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

// ================================================================ buku di cloud (sinkron antar perangkat)

@Composable
fun CloudLibraryDialog(
    cloud: Cloud,
    store: ArtworkStore,
    notebooks: NotebookStore,
    onOpen: (Notebook) -> Unit,
    onSyncAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<RemoteNotebook>?>(null) }
    var local by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            local = withContext(Dispatchers.IO) { CloudSync.linkedRemoteIds(store, notebooks) }
            list = cloud.listRemote()
        }.onFailure { error = cloudError(it) }
    }

    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Buku di cloud")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val l = list
                when {
                    l == null && error == null -> Text(tr("Memuat…"), color = TextSecondary)
                    l != null && l.isEmpty() -> Text(tr("Belum ada buku di cloud. Buka buku catatan lalu ketuk \"Bagikan\" untuk mengunggah."))
                }
                l?.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).clickable(enabled = busy == null) {
                            busy = tr("Membuka \"%1\$s\"…", r.title); error = null
                            scope.launch {
                                runCatching {
                                    cloud.account.ignored = cloud.account.ignored - r.id
                                    withContext(Dispatchers.IO) { CloudSync.download(cloud, store, notebooks, r.id) }
                                }.onSuccess { onOpen(it) }.onFailure { error = cloudError(it) }
                                busy = null
                            }
                        }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title.ifEmpty { tr("Tanpa judul") }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tr("%1\$s hal · %2\$s anggota · %3\$s", r.pagesCount, r.membersCount, r.role.label) +
                                if (r.role != CloudRole.OWNER) tr(" · dari %1\$s", r.ownerName) else "", fontSize = 11.sp, color = TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(if (r.id in local) tr("Di perangkat") else tr("Unduh"), fontSize = 12.sp,
                            color = if (r.id in local) TextSecondary else Accent)
                    }
                }
                busy?.let { Text(it, color = TextSecondary, fontSize = 13.sp) }
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(onClick = { onSyncAll(); onDismiss() }) { Text(tr("Sinkron semua")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

// ================================================================ bar kehadiran di editor

@Composable
fun PresenceBar(
    session: SyncSession?, signedIn: Boolean, onShare: () -> Unit, modifier: Modifier = Modifier,
    pages: List<String> = emptyList(), currentPage: String? = null, onJump: (Int) -> Unit = {},
    /** Di dalam bar atas: tanpa latar dan tanpa tombol Bagikan (sudah ada di bar itu). */
    inline: Boolean = false,
) {
    val status = session?.status?.collectAsState()?.value
    val members = session?.members?.collectAsState()?.value.orEmpty()
    val viewing = session?.viewing?.collectAsState()?.value.orEmpty()
    val role = session?.role?.collectAsState()?.value
    var whoOpen by remember { mutableStateOf(false) }
    val others = members.filter { it.id != session?.myId }
    Surface(modifier, color = if (inline) Color.Transparent else Overlay, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (status != null) {
                val (dot, label) = when (status.state) {
                    SyncState.CONNECTING -> Warning to tr("Menyambung")
                    SyncState.SYNCING -> Warning to tr("Menyinkron")
                    SyncState.SYNCED -> Success to if (status.pending > 0) tr("Mengirim %1\$s", status.pending) else tr("Tersinkron")
                    SyncState.OFFLINE -> TextSecondary to tr("Offline%1\$s", if (status.pending > 0) " · ${status.pending} tertunda" else "")
                    SyncState.ERROR -> Danger to (status.message ?: tr("Gagal sinkron"))
                }
                Box(Modifier.padding(start = 6.dp).size(9.dp).clip(CircleShape).background(dot))
                Text(label, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                if (role == CloudRole.VIEWER) Text(tr("· Hanya melihat"), color = TextSecondary, fontSize = 12.sp)
                // Ketuk foto anggota: lihat siapa di halaman mana, lalu lompat ke sana.
                Box {
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = others.isNotEmpty()) { whoOpen = true }.padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        members.take(5).forEach { m -> Avatar(m.name, m.color, 24) }
                        if (members.size > 5) Text("+${members.size - 5}", color = TextSecondary, fontSize = 12.sp)
                        val here = others.count { viewing[it.id] != null && viewing[it.id] == currentPage }
                        if (here > 0) Text(tr("· %1\$s di sini", here), color = TextSecondary, fontSize = 12.sp)
                    }
                    DropdownMenu(expanded = whoOpen, onDismissRequest = { whoOpen = false }) {
                        others.forEach { m ->
                            val idx = viewing[m.id]?.let { pages.indexOf(it) }?.takeIf { it >= 0 }
                            DropdownMenuItem(
                                leadingIcon = { Avatar(m.name, m.color, 24) },
                                text = { Text(if (idx != null) tr("%1\$s · hal. %2\$s", m.name, idx + 1) else tr("%1\$s · belum membuka halaman", m.name)) },
                                enabled = idx != null,
                                onClick = { whoOpen = false; idx?.let(onJump) },
                            )
                        }
                    }
                }
            }
            if (!inline) ToolButton(if (session == null) (if (signedIn) tr("Bagikan") else tr("Kolaborasi")) else tr("Anggota")) { onShare() }
        }
    }
}
