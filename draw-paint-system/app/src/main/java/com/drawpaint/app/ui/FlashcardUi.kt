package com.drawpaint.app.ui

import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.Grade
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Kartu hafalan: tandai area pertanyaan lalu area jawaban (boleh di halaman lain), lalu latihan.
 * [pendingPage] = nomor halaman pertanyaan yang sudah ditandai tapi belum punya jawaban (null = tidak ada).
 */
@Composable
fun FlashcardDialog(
    total: Int,
    dueCount: Int,
    onThisPage: List<Flashcard>,
    pendingPage: Int?,
    pageNumber: (String) -> Int,
    onMarkFront: () -> Unit,
    onMarkBack: () -> Unit,
    onCancelPending: () -> Unit,
    onStudy: (dueOnly: Boolean) -> Unit,
    onStudyOne: (Flashcard) -> Unit,
    onDelete: (Flashcard) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Kartu hafalan")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Pilih tulisan dengan alat Seleksi sebagai pertanyaan, lalu pilih area lain sebagai jawabannya (boleh di halaman berbeda). ") +
                    tr("Kartu yang sering lupa muncul lebih sering. Kartu buku cloud ikut tersinkron di akun Anda."), color = TextSecondary, fontSize = 12.sp)
                if (pendingPage == null) {
                    ToolButton(tr("1. Jadikan area terpilih pertanyaan"), Modifier.fillMaxWidth(), onClick = onMarkFront)
                } else {
                    Text(tr("Pertanyaan sudah ditandai di hal. %1\$s. Sekarang pilih jawabannya.", pendingPage), color = Accent, fontSize = 13.sp)
                    ToolButton(tr("2. Jadikan area terpilih jawaban"), Modifier.fillMaxWidth(), onClick = onMarkBack)
                    TextButton(onClick = onCancelPending) { Text(tr("Batalkan pertanyaan")) }
                }
                HorizontalDivider()
                Text(tr("Di buku ini: %1\$s kartu, %2\$s perlu diulang sekarang", total, dueCount), color = TextPrimary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolButton(tr("Latihan (%1\$s)", dueCount), Modifier.weight(1f), enabled = dueCount > 0) { onStudy(true) }
                    ToolButton(tr("Latih semua"), Modifier.weight(1f), enabled = total > 0) { onStudy(false) }
                }
                if (onThisPage.isNotEmpty()) {
                    Text(tr("Kartu yang memakai halaman ini"), color = TextSecondary, fontSize = 12.sp)
                    onThisPage.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Hal. %1\$s → hal. %2\$s · %3\$s", pageNumber(c.front.pageId), pageNumber(c.back.pageId), dueLabel(c)),
                                color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onStudyOne(c) }) { Text(tr("Lihat")) }
                            TextButton(onClick = { onDelete(c) }) { Text(tr("Hapus"), color = Danger) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

private fun dueLabel(c: Flashcard, now: Long = System.currentTimeMillis()): String = when {
    c.isNew -> tr("baru")
    c.due <= now -> tr("perlu diulang")
    else -> tr("ulang %1\$s lagi", Flashcards.intervalLabel(((c.due - now) / Flashcards.DAY_MS).toInt()))
}

/**
 * Latihan kartu: pertanyaan tampil dulu, ketuk untuk melihat jawaban, lalu nilai seberapa ingat.
 * Kartu yang dinilai "Lupa" diulang lagi di akhir sesi. Keyboard: spasi = tampilkan jawaban, 1–4 = nilai.
 */
@Composable
fun FlashcardReview(
    store: ArtworkStore,
    queue: List<Flashcard>,
    pageNumber: (String) -> Int,
    onGrade: (Flashcard) -> Unit,
    onExit: () -> Unit,
    /** Nama buku kartu ini, bila antrean berisi beberapa buku. */
    bookName: ((Flashcard) -> String?)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var pending by remember { mutableStateOf(queue) }
    var done by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf<Bitmap?>(null) }
    var back by remember { mutableStateOf<Bitmap?>(null) }
    val pages = remember { PageCache(store) }
    val focus = remember { FocusRequester() }
    val card = pending.firstOrNull()

    DisposableEffect(Unit) { onDispose { pages.clear() } }
    LaunchedEffect(card?.id, card?.due) {
        val c = card ?: return@LaunchedEffect
        val (f, b) = withContext(Dispatchers.IO) {
            runCatching { pages.crop(c.front) }.getOrNull() to runCatching { pages.crop(c.back) }.getOrNull()
        }
        front = f; back = b
    }

    fun grade(g: Grade) {
        val c = card ?: return
        if (!revealed) return
        val next = Flashcards.review(c, g)
        onGrade(next)
        val app = context.applicationContext
        com.drawpaint.app.DrawPaintApp.ioScope.launch(Flashcards.writer) { com.drawpaint.app.data.quietly { com.drawpaint.app.data.StudyStats.of(app).record(g != Grade.AGAIN) } }
        done++
        revealed = false
        front = null; back = null
        pending = if (g == Grade.AGAIN) pending.drop(1) + next else pending.drop(1)
    }

    FullScreenDialog(onDismissRequest = onExit) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(
            Modifier.fillMaxSize().background(AppBackground).focusRequester(focus).focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_SPACE, AndroidKeyEvent.KEYCODE_ENTER -> { revealed = true; true }
                        AndroidKeyEvent.KEYCODE_1 -> { grade(Grade.AGAIN); true }
                        AndroidKeyEvent.KEYCODE_2 -> { grade(Grade.HARD); true }
                        AndroidKeyEvent.KEYCODE_3 -> { grade(Grade.GOOD); true }
                        AndroidKeyEvent.KEYCODE_4 -> { grade(Grade.EASY); true }
                        AndroidKeyEvent.KEYCODE_ESCAPE -> { onExit(); true }
                        else -> false
                    }
                }.safeDrawingPadding().padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Kartu hafalan"), color = TextPrimary, fontSize = 22.sp, fontFamily = DisplayFont, modifier = Modifier.weight(1f))
                if (card != null) Text(tr("%1\$s diulang · %2\$s tersisa", done, pending.size), color = TextSecondary, fontSize = 13.sp)
                TextButton(onClick = onExit) { Text(tr("Selesai")) }
            }
            if (card == null) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Selesai!"), color = TextPrimary, fontSize = 28.sp, fontFamily = DisplayFont)
                    Text(tr("%1\$s kartu diulang. Kartu berikutnya muncul sesuai jadwalnya.", done), color = TextSecondary, fontSize = 14.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    Button(onClick = onExit, modifier = Modifier.padding(top = 20.dp)) { Text(tr("Tutup")) }
                }
                return@Column
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                bookName?.invoke(card)?.let { Text(it, color = TextPrimary, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp)) }
                Text(tr("Pertanyaan · hal. %1\$s", pageNumber(card.front.pageId)), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                CardImage(front)
                if (revealed) {
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text(tr("Jawaban · hal. %1\$s", pageNumber(card.back.pageId)), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                    CardImage(back)
                }
            }
            Spacer(Modifier.size(8.dp))
            if (!revealed) {
                Button(onClick = { revealed = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(tr("Tampilkan jawaban"), fontSize = 16.sp) }
            } else {
                val grades = listOf(
                    Triple(Grade.AGAIN, tr("Lupa"), Danger), Triple(Grade.HARD, tr("Sulit"), Warning),
                    Triple(Grade.GOOD, tr("Ingat"), Success), Triple(Grade.EASY, tr("Mudah"), Accent),
                )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Huruf besar di layar sempit: 2 × 2, supaya kata dan jedanya tidak terpotong.
                    val columns = if (maxWidth / LocalDensity.current.fontScale < 280.dp) 2 else 4
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        grades.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (g, label, color) ->
                                    val interval = if (g == Grade.AGAIN) 0 else Flashcards.nextInterval(card, g)
                                    GradeButton(label, Flashcards.intervalLabel(interval), color, Modifier.weight(1f)) { grade(g) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardImage(bmp: Bitmap?) {
    Surface(color = Color.White, shape = RoundedCornerShape(10.dp), modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth()) {
        Box(Modifier.heightIn(min = 120.dp).padding(8.dp), contentAlignment = Alignment.Center) {
            if (bmp == null) CircularProgressIndicator(Modifier.size(28.dp))
            else Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 520.dp), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun GradeButton(label: String, interval: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.2f), contentColor = TextPrimary)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 15.sp, maxLines = 1)
            Text(interval, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
        }
    }
}

/** Gambar halaman terakhir disimpan supaya dua sisi kartu di halaman yang sama tidak digabung dua kali. */
private class PageCache(private val store: ArtworkStore) {
    private var id: String? = null
    private var page: Bitmap? = null

    @Synchronized
    fun crop(side: CardSide, maxSide: Int = 1600): Bitmap {
        val full = if (id == side.pageId && page?.isRecycled == false) page!! else {
            page?.recycle()
            Flatten.page(store, side.pageId).also { page = it; id = side.pageId }
        }
        val pad = 8
        val l = (side.l.roundToInt() - pad).coerceIn(0, full.width - 1)
        val t = (side.t.roundToInt() - pad).coerceIn(0, full.height - 1)
        val r = (side.r.roundToInt() + pad).coerceIn(l + 1, full.width)
        val b = (side.b.roundToInt() + pad).coerceIn(t + 1, full.height)
        val crop = Bitmap.createBitmap(full, l, t, r - l, b - t)
        val s = min(1f, maxSide.toFloat() / max(crop.width, crop.height))
        if (s >= 1f) return if (crop === full) crop.copy(Bitmap.Config.ARGB_8888, false) else crop
        val scaled = Bitmap.createScaledBitmap(crop, max(1, (crop.width * s).roundToInt()), max(1, (crop.height * s).roundToInt()), true)
        if (scaled !== crop && crop !== full) crop.recycle()
        return scaled
    }

    @Synchronized
    fun clear() { page?.recycle(); page = null; id = null }
}
