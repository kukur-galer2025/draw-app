package com.drawpaint.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudUser
import com.drawpaint.app.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

/** Satu pekerjaan ke server pada satu waktu, beserta pesan hasilnya. */
internal class CloudTask(private val scope: CoroutineScope) {
    var busy by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)

    fun run(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label; error = null
        scope.launch {
            runCatching { block() }.onFailure { if (it is CancellationException) throw it; error = cloudError(it) }
            busy = null
        }
    }
}

@Composable
internal fun rememberCloudTask(): CloudTask {
    val scope = rememberCoroutineScope()
    return remember { CloudTask(scope) }
}

@Composable
internal fun BusyLine(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
    Text(text, color = TextSecondary, fontSize = 14.sp)
}

/** Yang sedang dikerjakan, atau kenapa gagal. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TaskStatus(task: CloudTask) {
    task.busy?.let { BusyLine(it) }
    task.error?.let { said ->
        // Saat keyboard terbuka, baris terakhir lembar ini ada di luar pandangan.
        val view = remember { BringIntoViewRequester() }
        LaunchedEffect(said) { withFrameNanos {}; view.bringIntoView() }
        StatusLine("warning", said, Danger, Modifier.bringIntoViewRequester(view))
    }
}

/** Kolom kata sandi dengan tombol untuk melihat yang diketik. */
@Composable
internal fun PasswordField(value: String, onChange: (String) -> Unit, label: String, focus: Boolean = false, onDone: (() -> Unit)? = null) {
    var shown by remember { mutableStateOf(false) }
    AppField(value, onChange, label, max = 100, focus = focus, onDone = onDone, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password),
        transform = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        trailing = { IconBtn(if (shown) "eye_off" else "eye", if (shown) tr("Sembunyikan kata sandi") else tr("Lihat kata sandi"), { shown = !shown }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary) })
}

@Composable
internal fun AccountSheet(cloud: Cloud, onDismiss: () -> Unit, onSyncNow: () -> Unit, onBooks: () -> Unit) {
    val user by cloud.account.user.collectAsState()
    val u = user
    if (u == null) SignIn(cloud, onDismiss) else Profile(cloud, u, onDismiss, onSyncNow, onBooks)
}

/** [LINK]: akun lama dengan email yang sama dihubungkan ke Google, sekali saja dengan kata sandinya. */
private enum class Entry { LOGIN, REGISTER, FORGOT, LINK }

@Composable
private fun SignIn(cloud: Cloud, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val task = rememberCloudTask()
    var entry by remember { mutableStateOf(Entry.LOGIN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(cloud.account.server) }
    var showServer by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<String?>(null) }
    var googleToken by remember { mutableStateOf("") }
    /** Tombol Google hanya tampil bila server yang dipilih memakainya. */
    val googleClient by produceState(cloud.knownGoogleClient(server), server) {
        value = cloud.knownGoogleClient(server)
        if (server != cloud.account.server) delay(700) // alamatnya mungkin masih diketik
        value = try { cloud.googleClient(server) } catch (e: CancellationException) { throw e } catch (_: Exception) { value }
    }
    fun go(to: Entry) { entry = to; task.error = null; sent = null }
    fun withGoogle(client: String) {
        cloud.account.server = server
        sent = null
        task.run(tr("Menunggu Google…")) {
            val token = GoogleSignIn.ask(context, client) ?: return@run
            try {
                cloud.loginGoogle(token)
                cloudToast(context, tr("Berhasil masuk"))
            } catch (e: ApiException) {
                if (e.code != Cloud.PASSWORD_NEEDED) throw e
                googleToken = token; email = e.body?.optString("email").orEmpty(); password = ""
                go(Entry.LINK)
            }
        }
    }
    val ready = email.contains('@') && when (entry) {
        Entry.LOGIN, Entry.LINK -> password.isNotEmpty()
        Entry.REGISTER -> password.length >= 8 && name.isNotBlank()
        Entry.FORGOT -> true
    }
    fun submit() {
        if (!ready) return
        cloud.account.server = server
        sent = null
        task.run(tr("Menghubungi server…")) {
            when (entry) {
                Entry.LOGIN -> { cloud.login(email, password); cloudToast(context, tr("Berhasil masuk")) }
                Entry.REGISTER -> { cloud.register(name.trim(), email, password); cloudToast(context, tr("Akun dibuat")) }
                Entry.LINK -> { cloud.loginGoogle(googleToken, password); cloudToast(context, tr("Akunmu terhubung dengan Google")) }
                Entry.FORGOT -> { cloud.forgotPassword(email); sent = tr("Kalau email terdaftar, link atur ulang sudah dikirim.") }
            }
        }
    }
    AppSheet(
        when (entry) { Entry.LOGIN -> tr("Masuk"); Entry.REGISTER -> tr("Buat akun"); Entry.FORGOT -> tr("Lupa kata sandi"); Entry.LINK -> tr("Hubungkan dengan Google") }, onDismiss, width = 440.dp,
        note = when (entry) {
            Entry.FORGOT -> tr("Link untuk membuat kata sandi baru dikirim ke emailmu.")
            Entry.LINK -> tr("%1\$s sudah punya akun. Masukkan kata sandinya sekali, dan berikutnya cukup dengan Google.", email)
            else -> tr("Untuk menulis bersama teman dan membuka buku di perangkat lain. Tanpa akun, semuanya tetap tersimpan di perangkat ini.")
        },
    ) {
        val choosing = entry == Entry.LOGIN || entry == Entry.REGISTER
        AnimatedVisibility(choosing && googleClient != null, enter = fadeIn(soft(Motion.PANEL)) + expandVertically(soft(Motion.PANEL)), exit = fadeOut(soft(Motion.PRESS)) + shrinkVertically(soft(Motion.TOOLBAR))) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GoogleButton({ googleClient?.let(::withGoogle) }, Modifier.fillMaxWidth(), enabled = task.busy == null)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(1.dp).background(ChromeBorder))
                    Text(tr("atau pakai email"), color = TextSecondary, fontSize = 13.sp)
                    Box(Modifier.weight(1f).height(1.dp).background(ChromeBorder))
                }
            }
        }
        if (choosing) Segmented(listOf(Entry.LOGIN to tr("Masuk"), Entry.REGISTER to tr("Buat akun")), entry, { entry = it; task.error = null }, Modifier.fillMaxWidth())
        if (entry == Entry.REGISTER) AppField(name, { name = it }, tr("Nama"), placeholder = tr("Nama yang dilihat teman"))
        if (entry != Entry.LINK) AppField(email, { email = it.trim() }, tr("Email"), max = 120, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email), onDone = if (entry == Entry.FORGOT) ::submit else null)
        if (entry != Entry.FORGOT) PasswordField(password, { password = it }, if (entry == Entry.REGISTER) tr("Kata sandi, minimal 8 karakter") else tr("Kata sandi"), onDone = ::submit)
        TaskStatus(task)
        sent?.let { StatusLine("check", it, Success) }
        AppButton(when (entry) { Entry.LOGIN -> tr("Masuk"); Entry.REGISTER -> tr("Buat akun"); Entry.FORGOT -> tr("Kirim link"); Entry.LINK -> tr("Hubungkan dan masuk") }, ::submit, Modifier.fillMaxWidth(), enabled = ready, loading = task.busy != null)
        if (entry != Entry.REGISTER) Row(Modifier.align(Alignment.CenterHorizontally)) {
            if (!choosing) AppButton(tr("Kembali masuk"), { if (entry == Entry.LINK) password = ""; go(Entry.LOGIN) }, kind = ButtonKind.TEXT, height = 44.dp)
            if (entry != Entry.FORGOT) AppButton(tr("Lupa kata sandi?"), { go(Entry.FORGOT) }, kind = ButtonKind.TEXT, height = 44.dp)
        }
        if (entry != Entry.LINK) SettingGroup(null) {
            LinkRow(tr("Server"), { showServer = !showServer }, value = if (showServer) null else server.removePrefix("https://"), icon = "cloud", trailing = if (showServer) "up" else "down")
            if (showServer) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                AppField(server, { server = it.trim() }, tr("Alamat server"), max = 200, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Text(tr("Bawaannya https://draw.amania.id. Ganti hanya kalau memakai server sendiri."), color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun Profile(cloud: Cloud, u: CloudUser, onDismiss: () -> Unit, onSyncNow: () -> Unit, onBooks: () -> Unit) {
    val context = LocalContext.current
    val task = rememberCloudTask()
    var autoSync by remember { mutableStateOf(cloud.account.autoSync) }
    var changing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    AppSheet(tr("Akun"), onDismiss, width = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(u.name, u.color, 52)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(u.name, color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(u.email, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SettingGroup(null, note = tr("Buku catatan ikut tersimpan di akunmu dan bisa dibuka di perangkat lain. Rekaman suaranya menyusul lewat Wi-Fi. Sketsa tidak ikut.")) {
            ToggleRow(tr("Sinkronkan semua buku"), autoSync, { autoSync = it; cloud.account.autoSync = it }, icon = "cloud")
            RowDivider()
            LinkRow(tr("Sinkronkan sekarang"), { onSyncNow(); onDismiss() }, icon = "restore", trailing = null)
            RowDivider()
            LinkRow(tr("Buku di cloud"), { onDismiss(); onBooks() }, note = tr("Unduh buku yang belum ada di perangkat ini"), icon = "book")
        }
        SettingGroup(null, note = tr("Server: %1\$s", cloud.account.server.removePrefix("https://"))) {
            if (u.hasPassword) LinkRow(tr("Ganti kata sandi"), { changing = true }, icon = "lock")
            else LinkRow(tr("Buat kata sandi"), { changing = true }, note = tr("Supaya bisa masuk dengan email juga"), icon = "lock")
            RowDivider()
            LinkRow(tr("Keluar"), { task.run(tr("Keluar…")) { cloud.logout(); GoogleSignIn.forget(context); cloudToast(context, tr("Keluar dari akun")); onDismiss() } }, note = tr("Buku di perangkat ini tetap ada."), icon = "logout", trailing = null, enabled = task.busy == null)
            RowDivider()
            LinkRow(tr("Hapus akun…"), { deleting = true }, icon = "delete", danger = true)
        }
        TaskStatus(task)
    }
    if (changing) { if (u.hasPassword) ChangePassword(cloud) { changing = false } else CreatePassword(cloud, u.email) { changing = false } }
    if (deleting) DeleteAccount(cloud, u.hasPassword, onDeleted = onDismiss) { deleting = false }
}

@Composable
private fun ChangePassword(cloud: Cloud, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val task = rememberCloudTask()
    var now by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    fun save() { if (now.isNotEmpty() && next.length >= 8) task.run(tr("Menyimpan…")) { cloud.changePassword(now, next); cloudToast(context, tr("Kata sandi sudah diganti.")); onDismiss() } }
    AppSheet(tr("Ganti kata sandi"), onDismiss, width = 440.dp, note = tr("Perangkat lain akan keluar dan perlu masuk lagi dengan kata sandi baru."), footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), ::save, enabled = now.isNotEmpty() && next.length >= 8, loading = task.busy != null)
    }) {
        PasswordField(now, { now = it }, tr("Kata sandi sekarang"), focus = true)
        PasswordField(next, { next = it }, tr("Kata sandi baru, minimal 8 karakter"), onDone = ::save)
        TaskStatus(task)
    }
}

/** Akun dari Google belum punya kata sandi. Link lewat email membuktikan bahwa yang membuatnya memang pemilik alamat itu. */
@Composable
private fun CreatePassword(cloud: Cloud, email: String, onDismiss: () -> Unit) {
    val task = rememberCloudTask()
    var sent by remember { mutableStateOf(false) }
    AppSheet(tr("Buat kata sandi"), onDismiss, width = 440.dp, note = tr("Masuk dengan Google tetap bisa seperti biasa."), footer = {
        if (sent) AppButton(tr("Selesai"), onDismiss)
        else {
            AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
            AppButton(tr("Kirim link"), { task.run(tr("Menghubungi server…")) { cloud.forgotPassword(email); sent = true } }, loading = task.busy != null)
        }
    }) {
        Text(tr("Link untuk membuat kata sandi dikirim ke %1\$s. Setelah kata sandinya dibuat, semua perangkat perlu masuk lagi.", email), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        if (sent) StatusLine("check", tr("Linknya sudah dikirim. Periksa emailmu."), Success)
        TaskStatus(task)
    }
}

@Composable
private fun DeleteAccount(cloud: Cloud, hasPassword: Boolean, onDeleted: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val task = rememberCloudTask()
    var password by remember { mutableStateOf("") }
    AppSheet(tr("Hapus akun permanen?"), onDismiss, width = 460.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Hapus akun"), {
            task.run(if (hasPassword) tr("Menghapus…") else tr("Menunggu Google…")) {
                // Tanpa kata sandi, pemiliknya memilih akun Google-nya sekali lagi.
                val token = if (hasPassword) null else {
                    val client = cloud.googleClient() ?: throw GoogleSignIn.Failed(tr("Masuk dengan Google belum aktif di server ini."))
                    GoogleSignIn.ask(context, client) ?: return@run
                }
                cloud.deleteAccount(password, token) { withContext(Dispatchers.IO) { Cloud.unlinkAll(ArtworkStore(context)) } }
                GoogleSignIn.forget(context)
                cloudToast(context, tr("Akun dihapus")); onDeleted()
            }
        }, kind = ButtonKind.DANGER, enabled = !hasPassword || password.isNotEmpty(), loading = task.busy != null)
    }) {
        Text(tr("Akunmu, buku yang kamu miliki di cloud (termasuk di perangkat anggota), rekaman, transkrip, dan komentarmu dihapus dari server dan tidak bisa dikembalikan."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        Text(tr("Buku di perangkat ini tetap ada, tapi tidak tersinkron lagi."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        if (hasPassword) PasswordField(password, { password = it }, tr("Kata sandi untuk konfirmasi"), focus = true)
        else Text(tr("Untuk memastikan ini kamu, Google akan memintamu memilih akunmu sekali lagi."), color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp)
        TaskStatus(task)
    }
}
