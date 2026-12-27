package com.drawpaint.app.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.Playback
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.quietly
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import com.drawpaint.app.I18n

class PlaybackState(val recordingId: String? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

/** Rekaman yang sedang berjalan di buku yang terbuka. */
internal class LiveRecording(val id: String, val elapsedMs: Long, val paused: Boolean, val stars: Int)

/** [quietMs] = lama bagian hening di rekaman yang diputar; null = masih dicari. */
internal class PlayOptions(val speed: Float, val skipSilence: Boolean, val quietMs: Long?, val tapToPlay: Boolean, val follow: Boolean)

internal interface RecordActions {
    fun start()
    fun stop()
    fun pause()
    fun resume()
    fun star()
    fun import()
    fun play(r: Recording)
    fun hold()
    fun seek(ms: Long)
    fun skip(ms: Long)
    fun speed(v: Float)
    fun skipSilence(on: Boolean)
    fun tapToPlay(on: Boolean)
    fun follow(on: Boolean)
    fun rename(r: Recording, name: String)
    fun share(r: Recording)
    /** Kirim rekaman beserta tulisannya sebagai halaman bercerita. */
    fun tell(r: Recording)
    fun delete(r: Recording)
}

/** Angka yang berubah tiap detik tidak bergoyang lebarnya. */
private val DIGITS = TextStyle(fontFeatureSettings = "tnum")

// ================================================================ panel

/** Rekam suara sambil mencatat, dan semua rekaman buku ini. [detail] = penanda dan transkrip di bawah satu rekaman. */
@Composable
internal fun RecordPanel(recordings: List<Recording>, live: LiveRecording?, busyElsewhere: Boolean, playback: PlaybackState, options: PlayOptions, canEdit: Boolean, act: RecordActions, detail: @Composable (Recording) -> Unit) {
    var renaming by remember { mutableStateOf<Recording?>(null) }
    var deleting by remember { mutableStateOf<Recording?>(null) }
    val done = recordings.filter { it.id != live?.id }.asReversed()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (live != null) LiveCard(live, act)
        else if (canEdit) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(tr("Mulai merekam"), { act.start() }, Modifier.fillMaxWidth(), icon = "record", enabled = !busyElsewhere)
            AppButton(tr("Impor audio"), { act.import() }, Modifier.fillMaxWidth(), ButtonKind.OUTLINE, "import")
            if (busyElsewhere) PanelNote(tr("Rekaman di buku lain masih berjalan. Hentikan dulu untuk merekam di sini."))
        }
        if (done.isEmpty()) { if (live == null) PanelNote(if (canEdit) tr("Tulisan yang dibuat selama merekam tersambung dengan suaranya: ketuk tulisannya nanti untuk mendengar lagi bagian itu. Rekaman dari HP lain atau file MP3 bisa diimpor.") else tr("Belum ada rekaman di buku ini.")) }
        else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                done.forEach { r -> RecordingCard(r, playback, options, canEdit, act, { renaming = r }, { deleting = r }) { detail(r) } }
            }
            SettingGroup(null) {
                ToggleRow(tr("Ketuk tulisan untuk memutar"), options.tapToPlay, act::tapToPlay, tr("Diputar dari saat tulisan itu dibuat."))
                RowDivider()
                ToggleRow(tr("Ikuti tulisannya"), options.follow, act::follow, tr("Tulisan yang dibuat saat itu disorot, dan halamannya ikut berpindah."))
            }
        }
    }
    renaming?.let { r -> NameSheet(tr("Ganti nama rekaman"), r.label, tr("Simpan"), { renaming = null }, max = 80) { renaming = null; act.rename(r, it) } }
    deleting?.let { r ->
        ConfirmSheet(tr("Hapus rekaman ini?"), tr("“%1\$s” beserta penanda dan transkripnya dihapus. Tulisanmu tetap ada.", r.label), tr("Hapus"), { deleting = null }, danger = true) { deleting = null; act.delete(r) }
    }
}

@Composable
private fun LiveCard(live: LiveRecording, act: RecordActions) {
    Column(Modifier.fillMaxWidth().clip(Radii.card).background(ChromeRaised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiveDot(live)
            Text(if (live.paused) tr("Dijeda") else tr("Merekam"), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (live.stars > 0) { Icon(ToolIcons.of("star_fill"), null, Modifier.size(16.dp), tint = Favorite); Text(tr("%1\$s penanda", live.stars), color = TextSecondary, fontSize = 13.sp) }
        }
        Text(formatMs(live.elapsedMs), color = TextPrimary, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, style = DIGITS)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (live.paused) AppButton(tr("Lanjutkan"), { act.resume() }, Modifier.weight(1f), ButtonKind.OUTLINE, "record", height = 44.dp)
            else AppButton(tr("Jeda"), { act.pause() }, Modifier.weight(1f), ButtonKind.OUTLINE, "pause", height = 44.dp)
            AppButton(tr("Tandai"), { act.star() }, Modifier.weight(1f), ButtonKind.OUTLINE, "star", enabled = !live.paused, height = 44.dp)
        }
        AppButton(tr("Selesai merekam"), { act.stop() }, Modifier.fillMaxWidth(), icon = "stop")
        PanelNote(tr("Tetap merekam saat layar terkunci. Lamanya terlihat di notifikasi."))
    }
}

/** Titik merah yang berkedip tiap detik; diam dan berongga saat dijeda. */
@Composable
private fun LiveDot(live: LiveRecording, size: Dp = 10.dp) {
    val dim = !live.paused && (live.elapsedMs / 1000) % 2 == 1L
    Box(if (live.paused) Modifier.size(size).border(2.dp, TextSecondary, CircleShape) else Modifier.size(size).background(RecordingDot.copy(alpha = if (dim) 0.35f else 1f), CircleShape))
}

@Composable
private fun RecordingCard(r: Recording, playback: PlaybackState, options: PlayOptions, canEdit: Boolean, act: RecordActions, onRename: () -> Unit, onDelete: () -> Unit, detail: @Composable () -> Unit) {
    val active = playback.recordingId == r.id
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(Radii.card).background(ChromeColor).border(if (active) 2.dp else 1.dp, if (active) Accent else ChromeBorder, Radii.card).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val playing = active && playback.playing
            PlayButton(playing, if (playing) tr("Jeda") else tr("Putar %1\$s", r.label)) { if (playing) act.hold() else act.play(r) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(r.label, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // Nama bawaan sudah berisi tanggalnya.
                val date = if (r.startedAt > 0 && r.label != recordingLabel(r.startedAt)) SimpleDateFormat("d MMM yyyy", I18n.locale).format(Date(r.startedAt)) else null
                val meta = listOfNotNull(if (r.durationMs > 0) formatMs(r.durationMs) else null, date).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = TextSecondary, fontSize = 12.sp, style = DIGITS)
            }
            Box {
                IconBtn("dots", tr("Menu rekaman %1\$s", r.label), { menu = true }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                IconMenu(menu, listOfNotNull(
                    if (canEdit) ShelfOption("rename", tr("Ganti nama"), onClick = onRename) else null,
                    ShelfOption("replay", tr("Bagikan bersama tulisannya")) { act.tell(r) },
                    ShelfOption("share", tr("Bagikan audio")) { act.share(r) },
                    if (canEdit) ShelfOption("delete", tr("Hapus"), danger = true, onClick = onDelete) else null,
                )) { menu = false }
            }
        }
        if (active && playback.durationMs > 0) Timeline(playback, options, act)
        Box(Modifier.padding(end = 8.dp)) { detail() }
    }
}

/** Tombol putar bulat; satu-satunya isian warna di kartu rekaman. */
@Composable
private fun PlayButton(playing: Boolean, label: String, size: Dp = 44.dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(Modifier.size(size).pressScale(source, 0.93f).clip(CircleShape).background(AccentFill).clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(ToolIcons.of(if (playing) "pause" else "play_fill"), null, Modifier.size(22.dp), tint = OnAccent)
    }
}

/** Garis waktu rekaman yang sedang diputar, lompat 10 detik, dan kecepatannya. */
@Composable
private fun Timeline(p: PlaybackState, o: PlayOptions, act: RecordActions) {
    Column(Modifier.padding(end = 8.dp)) {
        AppSlider((p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f), { act.seek((it * p.durationMs).toLong()) }, Modifier.fillMaxWidth(), label = tr("Posisi rekaman"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatMs(p.positionMs), color = TextSecondary, fontSize = 12.sp, style = DIGITS)
            Text("−" + formatMs(Playback.remaining(p.positionMs, p.durationMs, o.speed)), color = TextSecondary, fontSize = 12.sp, style = DIGITS)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SkipButton(false) { act.skip(-Playback.SKIP_MS) }
            SkipButton(true) { act.skip(Playback.SKIP_MS) }
            Spacer(Modifier.weight(1f))
            SpeedButton(o, act)
        }
        if (o.skipSilence) Box(Modifier.padding(top = 6.dp)) {
            PanelNote(when {
                o.quietMs == null -> tr("Mencari bagian hening…")
                o.quietMs < 1000 -> tr("Tidak ada bagian hening yang jelas di rekaman ini.")
                else -> tr("%1\$s hening dilewati.", formatMs(o.quietMs))
            })
        }
    }
}

@Composable
private fun SkipButton(ahead: Boolean, onClick: () -> Unit) {
    val name = if (ahead) tr("Maju 10 detik") else tr("Mundur 10 detik")
    Box(Modifier.size(48.dp, 44.dp).clip(Radii.button).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        Text(if (ahead) "+10" else "−10", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SpeedButton(o: PlayOptions, act: RecordActions) {
    var open by remember { mutableStateOf(false) }
    val name = tr("Kecepatan %1\$s", Playback.label(o.speed))
    Box {
        Row(Modifier.height(44.dp).clip(Radii.button).clickable(role = Role.Button) { open = true }.semantics { contentDescription = name }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(Playback.label(o.speed), color = if (o.speed == 1f) TextPrimary else AccentStrong, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
        }
        AppMenu(open, { open = false }) {
            Column(Modifier.width(260.dp).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Playback.SPEEDS.forEach { s -> PickRow(Playback.label(s), s == o.speed, { open = false; act.speed(s) }) }
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(ChromeBorder))
                PickRow(tr("Lewati bagian hening"), o.skipSilence, { act.skipSilence(!o.skipSilence) })
            }
        }
    }
}

// ================================================================ penanda

/** Bagian penting di satu rekaman, ikut berubah saat ditandai dari editor atau notifikasi. */
@Composable
fun rememberMoments(file: File): List<Long> {
    val version by Moments.version.collectAsState()
    val moments by produceState(emptyList<Long>(), file.path, version) { value = withContext(Dispatchers.IO) { Moments.load(file) } }
    return moments
}

/** Penanda satu rekaman: ketuk untuk memutar dari sana. Saat rekamannya diputar, detik itu juga bisa ditandai. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MomentsRow(file: File, moments: List<Long>, playingAt: Long?, canEdit: Boolean, onPlayAt: (Long) -> Unit) {
    var removing by remember { mutableStateOf(false) }
    fun change(op: (List<Long>) -> List<Long>) { DrawPaintApp.ioScope.launch { quietly { Moments.update(file, op) } } }
    if (moments.isEmpty() && (playingAt == null || !canEdit)) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        moments.forEach { ms ->
            val at = formatMs(ms)
            if (removing) Chip(at, "close", Danger, tr("Hapus penanda %1\$s", at)) { change { it - ms } }
            else Chip(at, "star_fill", Favorite, tr("Putar dari penanda %1\$s", at)) { onPlayAt(Moments.playFrom(ms)) }
        }
        if (!canEdit) return@FlowRow
        if (playingAt != null && !removing) Chip(tr("Tandai"), "add", Accent, tr("Tandai detik ini")) { change { Moments.add(it, playingAt) } }
        if (moments.isNotEmpty()) AppButton(if (removing) tr("Selesai") else tr("Hapus"), { removing = !removing }, kind = ButtonKind.TEXT, height = 40.dp)
    }
}

@Composable
private fun Chip(label: String, icon: String, tint: Color, name: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.height(40.dp).pressScale(source).clip(Radii.pill).background(ChromeRaised).clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick).semantics { contentDescription = name }.padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(ToolIcons.of(icon), null, Modifier.size(16.dp), tint = tint)
        Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = DIGITS)
    }
}

// ================================================================ melayang di atas halaman

/** Selama merekam: lamanya, tandai, jeda, dan berhenti. Ketuk waktunya untuk membuka panel. */
@Composable
internal fun RecordingPill(live: LiveRecording, act: RecordActions, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.floating(Radii.card).clip(Radii.card).solid().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val name = if (live.paused) tr("Rekaman dijeda, %1\$s", formatMs(live.elapsedMs)) else tr("Sedang merekam, %1\$s", formatMs(live.elapsedMs))
        Row(Modifier.height(48.dp).clip(Radii.button).clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = name }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveDot(live)
            Text(formatMs(live.elapsedMs), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = DIGITS, modifier = Modifier.widthIn(min = 40.dp))
        }
        ToolDivider(false, Modifier)
        IconBtn(if (live.stars > 0) "star_fill" else "star", tr("Tandai bagian penting"), { act.star() }, enabled = !live.paused, tint = if (live.stars > 0 && !live.paused) Favorite else null, iconSize = 22.dp)
        if (live.paused) IconBtn("record", tr("Lanjutkan merekam"), { act.resume() }, iconSize = 22.dp) else IconBtn("pause", tr("Jeda rekaman"), { act.pause() }, iconSize = 22.dp)
        IconBtn("stop", tr("Selesai merekam"), { act.stop() }, tint = RecordingDot, iconSize = 22.dp)
    }
}

/** Pemutar kecil saat panel rekaman tertutup: rekaman tetap bisa dijeda sambil membaca catatan. */
@Composable
internal fun MiniPlayer(playback: PlaybackState, options: PlayOptions, act: RecordActions, onPlay: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.floating(Radii.card).clip(Radii.card).solid().heightIn(min = 52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayButton(playback.playing, if (playback.playing) tr("Jeda") else tr("Putar"), 40.dp) { if (playback.playing) act.hold() else onPlay() }
        Text(formatMs(playback.positionMs), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = DIGITS, modifier = Modifier.padding(start = 10.dp, end = 4.dp))
        SkipButton(false) { act.skip(-Playback.SKIP_MS) }
        SkipButton(true) { act.skip(Playback.SKIP_MS) }
        SpeedButton(options, act)
        IconBtn("close", tr("Tutup pemutar"), onClose, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
    }
}
