package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

/** Ajakan masuk, untuk hal yang memerlukan akun. */
@Composable
internal fun NeedAccount(text: String, onNeedAccount: () -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    EmptyState("person", tr("Masuk dulu"), text) { AppButton(tr("Masuk atau buat akun"), onNeedAccount) }
}

/**
 * Bagikan buku catatan: unggah ke cloud, buat link undangan, atur anggota.
 * [onLinkChanged] dipanggil bila buku baru tersambung atau sambungannya diputus.
 */
@Composable
internal fun ShareSheet(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, notebook: Notebook, onLinkChanged: () -> Unit, onNeedAccount: () -> Unit, onDismiss: () -> Unit) {
    val user by cloud.account.user.collectAsState()
    var link by remember { mutableStateOf(CloudLink.load(store, notebook.id)) }
    val task = rememberCloudTask()
    var leaving by remember { mutableStateOf(false) }
    /** Bukunya sudah dihapus dari server, atau kita bukan anggotanya lagi. */
    var gone by remember { mutableStateOf(false) }
    val l = link
    /** Bukunya tetap ada di perangkat ini, tapi tidak lagi tersambung. [first] = yang dikerjakan di server lebih dulu. */
    fun unlink(busy: String, first: suspend () -> Unit = {}) = task.run(busy) {
        try { first() } catch (e: ApiException) { if (!e.noAccess) throw e }
        withContext(Dispatchers.IO) { CloudSync.detach(cloud.account, store, notebook) }
        link = null; gone = false
        onLinkChanged()
    }
    AppSheet(tr("Menulis bersama"), onDismiss, note = notebook.name) {
        when {
            user == null -> NeedAccount(tr("Dengan akun, goresan semua anggota muncul langsung di layar masing-masing."), onNeedAccount)
            l == null -> {
                Text(tr("Unggah buku ini, lalu kirim link ke temanmu. Goresan semua anggota muncul langsung di layar masing-masing."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                AppButton(tr("Unggah buku"), {
                    task.run(tr("Mengunggah %1\$s halaman…", notebook.pages.size)) {
                        link = withContext(Dispatchers.IO) { CloudSync.publish(cloud, store, notebooks, notebook) }
                        onLinkChanged()
                    }
                }, Modifier.fillMaxWidth(), icon = "cloud", loading = task.busy != null)
                PanelNote(tr("%1\$s halaman dan rekaman suaranya disimpan di server. Bisa dihapus lagi kapan saja.", notebook.pages.size))
            }
            gone -> {
                Text(tr("Buku ini sudah dihapus pemiliknya, atau kamu bukan anggotanya lagi. Salinannya tetap ada di perangkat ini."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                AppButton(tr("Jadikan bukuku sendiri"), { unlink(tr("Menyimpan…")) }, Modifier.fillMaxWidth(), icon = "notes", loading = task.busy != null)
                PanelNote(tr("Setelah itu bisa diunggah dan dibagikan lagi dengan akunmu."))
            }
            else -> {
                val owner = l.role == CloudRole.OWNER
                if (owner) InvitePart(cloud, notebook, l, task)
                Members(cloud, l, user?.id, owner, task) { gone = true }
                SettingGroup(null) {
                    LinkRow(if (owner) tr("Hapus dari cloud…") else tr("Keluar dari buku ini…"), { leaving = true }, icon = if (owner) "cloud_off" else "back", danger = true, note = tr("Salinan di perangkat ini tetap ada."), trailing = null)
                }
            }
        }
        TaskStatus(task)
    }
    if (leaving && l != null) {
        val owner = l.role == CloudRole.OWNER
        ConfirmSheet(
            if (owner) tr("Hapus dari cloud?") else tr("Keluar dari buku?"),
            if (owner) tr("Semua anggota kehilangan akses dan data di server dihapus. Salinan di perangkat ini tetap bisa dibuka.") else tr("Perubahan dari anggota lain tidak diterima lagi. Salinan di perangkat ini tetap ada."),
            if (owner) tr("Hapus") else tr("Keluar dari buku"), { leaving = false },
        ) {
            leaving = false
            unlink(if (owner) tr("Menghapus…") else tr("Keluar…")) { if (owner) cloud.deleteRemote(l.remoteId) else cloud.leave(l.remoteId) }
        }
    }
}

/** Buat link undangan, dan daftar link yang masih berlaku. */
@Composable
private fun InvitePart(cloud: Cloud, notebook: Notebook, l: CloudLink, task: CloudTask) {
    val context = LocalContext.current
    var role by remember { mutableStateOf(CloudRole.EDITOR) }
    var days by remember { mutableStateOf<Int?>(7) }
    var created by remember { mutableStateOf<InviteLink?>(null) }
    var active by remember { mutableStateOf<List<InviteLink>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(l.remoteId, version) { runCatching { active = cloud.invites(l.remoteId).filter { it.status == "active" } }.onFailure { task.error = cloudError(it) } }
    SettingGroup(tr("Undang teman")) {
        FieldRow(tr("Yang membuka link ini")) { Segmented(listOf(CloudRole.EDITOR to CloudRole.EDITOR.label, CloudRole.VIEWER to CloudRole.VIEWER.label), role, { role = it; created = null }, Modifier.fillMaxWidth()) }
        RowDivider()
        FieldRow(tr("Berlaku")) {
            Segmented(listOf(1 to tr("1 hari"), 7 to tr("7 hari"), 30 to tr("30 hari"), null to tr("Selamanya")), days, { days = it; created = null }, Modifier.fillMaxWidth())
        }
        val url = created?.url
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (url == null) AppButton(tr("Buat link"), { task.run(tr("Membuat link…")) { created = cloud.createInvite(l.remoteId, role, days, null); version++ } }, Modifier.fillMaxWidth(), icon = "link", enabled = task.busy == null)
            else {
                SelectionContainer { Text(url, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().clip(Radii.small).background(ChromeRaised).padding(12.dp)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(tr("Kirim"), { shareText(context, tr("Ayo menulis bersama di \"%1\$s\": %2\$s", notebook.name, url), tr("Undangan buku catatan")) }, Modifier.weight(1f), icon = "share")
                    AppButton(tr("Salin"), { copyLink(context, url) }, Modifier.weight(1f), ButtonKind.OUTLINE, icon = "copy")
                }
                PanelNote(tr("Link lengkapnya hanya tampil sekali, jadi kirim atau salin sekarang."))
            }
        }
    }
    if (active.isNotEmpty()) SettingGroup(tr("Link yang masih berlaku")) {
        active.forEachIndexed { i, inv ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${inv.hint}… · ${inv.role.label}", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    val until = inv.expiresAt?.let { tr("sampai %1\$s", dayOf(it)) } ?: tr("tanpa batas waktu")
                    Text(tr("Dipakai %1\$s kali · %2\$s", "${inv.uses}${inv.maxUses?.let { "/$it" } ?: ""}", until), color = TextSecondary, fontSize = 12.sp)
                }
                AppButton(tr("Cabut"), { task.run(tr("Mencabut link…")) { cloud.revokeInvite(l.remoteId, inv.id); if (created?.id == inv.id) created = null; version++ } }, kind = ButtonKind.TEXT, enabled = task.busy == null, height = 40.dp)
            }
        }
    }
}

@Composable
private fun Members(cloud: Cloud, l: CloudLink, me: Long?, owner: Boolean, task: CloudTask, onGone: () -> Unit) {
    var members by remember { mutableStateOf<List<RemoteMember>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(l.remoteId, version) { runCatching { members = cloud.members(l.remoteId) }.onFailure { if (it is ApiException && it.noAccess) onGone() else task.error = cloudError(it) } }
    if (members.isEmpty()) return
    SettingGroup(tr("Anggota (%1\$s)", members.size)) {
        members.forEachIndexed { i, m ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(m.name, m.color, 34)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(if (m.userId == me) tr("%1\$s (kamu)", m.name) else m.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.role.label, color = TextSecondary, fontSize = 12.sp)
                }
                if (owner && m.role != CloudRole.OWNER) Box {
                    var open by remember { mutableStateOf(false) }
                    IconBtn("dots", tr("Menu %1\$s", m.name), { open = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                    IconMenu(open, listOf(
                        listOf(CloudRole.EDITOR, CloudRole.VIEWER).map { r ->
                            ShelfOption(if (r == CloudRole.EDITOR) "pen" else "eye", r.label, selected = m.role == r) { if (m.role != r) task.run(tr("Mengubah peran…")) { cloud.setRole(l.remoteId, m.userId, r); version++ } }
                        },
                        listOf(ShelfOption("close", tr("Keluarkan"), danger = true) { task.run(tr("Mengeluarkan…")) { cloud.removeMember(l.remoteId, m.userId); version++ } }),
                    ).flatten()) { open = false }
                }
            }
        }
    }
}

// ================================================================ gabung lewat link

@Composable
internal fun JoinSheet(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, initialToken: String?, onNeedAccount: () -> Unit, onJoined: (Notebook) -> Unit, onDismiss: () -> Unit) {
    val user by cloud.account.user.collectAsState()
    val task = rememberCloudTask()
    var text by remember { mutableStateOf(initialToken.orEmpty()) }
    var preview by remember { mutableStateOf<InvitePreview?>(null) }
    var checking by remember { mutableStateOf(false) }
    val token = inviteTokenFrom(text)
    LaunchedEffect(token, user?.id) {
        preview = null
        if (token == null || user == null) return@LaunchedEffect
        checking = true; task.error = null
        runCatching { preview = cloud.previewInvite(token) }.onFailure { if (it is CancellationException) throw it; task.error = cloudError(it) }
        checking = false
    }
    val p = preview
    AppSheet(tr("Gabung ke buku"), onDismiss, width = 460.dp, footer = if (user == null) null else ({
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Gabung"), {
            val t = token
            if (t != null) task.run(tr("Mengunduh buku…")) {
                val remoteId = cloud.acceptInvite(t)
                cloud.account.ignored = cloud.account.ignored - remoteId
                onJoined(withContext(Dispatchers.IO) { CloudSync.download(cloud, store, notebooks, remoteId) })
            }
        }, enabled = token != null && p?.status == "active", loading = task.busy != null)
    })) {
        if (user == null) NeedAccount(tr("Undangan diterima dengan akunmu, supaya buku ini juga bisa dibuka di perangkat lain."), onNeedAccount)
        else {
            if (initialToken == null) AppField(text, { text = it }, tr("Link undangan"), placeholder = "https://draw.amania.id/i/…", max = 300, focus = true)
            if (p != null) Row(Modifier.fillMaxWidth().clip(Radii.card).background(ChromeRaised).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(ToolIcons.of("notes"), null, Modifier.size(28.dp), tint = AccentStrong)
                Column(Modifier.weight(1f)) {
                    Text(p.title.ifEmpty { tr("Buku catatan") }, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(tr("Dari %1\$s · %2\$s anggota", p.ownerName, p.membersCount), color = TextSecondary, fontSize = 13.sp)
                    Text(tr("Kamu: %1\$s", p.role.label), color = TextSecondary, fontSize = 13.sp)
                }
            }
            when (p?.status) {
                null, "active" -> Unit
                "expired" -> StatusLine("warning", tr("Link ini sudah kedaluwarsa. Minta link baru ke pemiliknya."), Danger)
                "revoked" -> StatusLine("warning", tr("Link ini sudah dicabut pemiliknya."), Danger)
                "used_up" -> StatusLine("warning", tr("Link ini sudah mencapai batas pemakaian."), Danger)
                "notebook_gone" -> StatusLine("warning", tr("Buku ini sudah dihapus pemiliknya."), Danger)
                else -> StatusLine("info", tr("Status undangan: %1\$s", p.status), TextSecondary)
            }
            if (text.isNotBlank() && token == null) StatusLine("warning", tr("Link undangan tidak dikenali."), Danger)
        }
        if (checking) BusyLine(tr("Memeriksa undangan…"))
        TaskStatus(task)
    }
}

// ================================================================ buku di cloud (sinkron antar perangkat)

@Composable
internal fun CloudBooksSheet(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, onOpen: (Notebook) -> Unit, onSyncAll: () -> Unit, onDismiss: () -> Unit) {
    val task = rememberCloudTask()
    var list by remember { mutableStateOf<List<RemoteNotebook>?>(null) }
    var local by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(Unit) {
        runCatching {
            local = withContext(Dispatchers.IO) { CloudSync.linkedRemoteIds(store, notebooks) }
            list = cloud.listRemote()
        }.onFailure { if (it is CancellationException) throw it; task.error = cloudError(it) }
    }
    val l = list
    AppSheet(tr("Buku di cloud"), onDismiss, footer = if (l.isNullOrEmpty()) null else ({ AppButton(tr("Sinkronkan semua"), { onSyncAll(); onDismiss() }, kind = ButtonKind.SOFT, icon = "restore") })) {
        TaskStatus(task)
        if (l == null && task.error == null) BusyLine(tr("Memuat…"))
        if (l != null && l.isEmpty()) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EmptyState("cloud", tr("Belum ada buku di cloud"), tr("Buka sebuah buku lalu ketuk Bagikan untuk mengunggahnya, atau nyalakan sinkron semua buku di halaman Akun."))
        }
        if (!l.isNullOrEmpty()) SettingGroup(null) {
            l.forEachIndexed { i, r ->
                if (i > 0) RowDivider()
                val here = r.id in local
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = task.busy == null, role = Role.Button) {
                        task.run(tr("Membuka \"%1\$s\"…", r.title)) {
                            cloud.account.ignored = cloud.account.ignored - r.id
                            onOpen(withContext(Dispatchers.IO) { CloudSync.download(cloud, store, notebooks, r.id) })
                        }
                    }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(ToolIcons.of("notes"), null, Modifier.size(22.dp), tint = TextSecondary)
                    Column(Modifier.weight(1f)) {
                        Text(r.title.ifEmpty { tr("Tanpa judul") }, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(tr("%1\$s halaman", r.pagesCount), if (r.membersCount > 1) tr("%1\$s anggota", r.membersCount) else null, if (r.role != CloudRole.OWNER) tr("dari %1\$s", r.ownerName) else null)
                        Text(facts.joinToString(" · "), color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (here) tr("Di perangkat ini") else tr("Unduh"), color = if (here) TextSecondary else AccentStrong, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
