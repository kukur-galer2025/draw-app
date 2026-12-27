package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OpenQuestion
import com.drawpaint.app.data.Questions
import com.drawpaint.app.data.quietly
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Semua "?" yang ditulis sendirian di pinggir catatan. Ketuk potongannya untuk membuka halamannya, tombol putar untuk mendengar
 * lagi yang dikatakan saat itu, dan centang kalau sudah jelas. [current] = buku yang sedang dibuka.
 */
@Composable
internal fun QuestionsSheet(store: ArtworkStore, notebooks: NotebookStore, current: Notebook?, onDismiss: () -> Unit, onOpen: (NoteRequest.Place) -> Unit) {
    var everywhere by remember { mutableStateOf(current == null) }
    val pages = remember { PageCache(store) }
    DisposableEffect(Unit) { onDispose { DrawPaintApp.ioScope.launch { pages.clear() } } }
    val list by produceState<List<OpenQuestion>?>(null, everywhere) {
        value = null
        value = withContext(Dispatchers.IO) {
            val books = if (everywhere) runCatching { notebooks.list() }.getOrDefault(emptyList()) else listOfNotNull(current)
            Questions.collect(store, notebooks, books, current?.id) { isActive }
        }
    }
    val clear = remember { mutableStateMapOf<String, Boolean>() }
    fun mark(q: OpenQuestion) {
        val on = q.question.key !in clear
        if (on) clear[q.question.key] = true else clear.remove(q.question.key)
        DrawPaintApp.ioScope.launch { quietly { Questions.updateCleared(notebooks.clearedFile(q.book.id)) { all -> if (on) all + q.question.key else all - q.question.key } } }
    }
    fun open(q: OpenQuestion, play: Boolean) =
        onOpen(NoteRequest.Place(q.book.id, q.pageId, q.question.box(), q.mark?.takeIf { play }?.let { it.recordingId to Moments.playFrom(it.timeMs) }))

    val note = list?.takeIf { it.isNotEmpty() }?.count { it.question.key !in clear }?.let { if (it == 0) tr("Semuanya sudah jelas") else tr("%1\$s bagian belum jelas", it) }
    AppSheet(tr("Tanda tanya"), onDismiss, width = 640.dp, scroll = false, note = note) {
        if (current != null) Segmented(listOf(false to tr("Buku ini"), true to tr("Semua buku")), everywhere, { everywhere = it }, Modifier.fillMaxWidth())
        val all = list
        when {
            all == null -> Working(tr("Mencari tanda tanya di catatanmu…"))
            all.isEmpty() -> EmptyState("questions", tr("Tidak ada yang belum jelas"), tr("Tulis ? sendirian di pinggir bagian yang belum kamu mengerti, saat mencatat atau membaca. Semuanya terkumpul di sini."))
            else -> LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(all, key = { it.pageId + it.question.key }) { q ->
                    QuestionCard(q, pages, everywhere, q.question.key in clear, onClear = { mark(q) }, onPlay = q.mark?.let { { open(q, true) } }) { open(q, false) }
                }
            }
        }
    }
}

@Composable
private fun QuestionCard(q: OpenQuestion, pages: PageCache, showBook: Boolean, clear: Boolean, onClear: () -> Unit, onPlay: (() -> Unit)?, onOpen: () -> Unit) {
    val picture by produceState<Bitmap?>(null, q) {
        value = withContext(Dispatchers.IO) { runCatching {
            pages.crop(q.pageId, 900) { w, h -> Questions.around(q.question, w, h) }
        }.getOrNull() }
    }
    val heard = tr("Putar rekaman dari %1\$s", formatMs(q.mark?.timeMs ?: 0L))
    val where = tr("Halaman %1\$s", q.pageIndex + 1) + if (showBook) " · " + q.book.name else ""
    Column(Modifier.fillMaxWidth().clip(Radii.card).border(1.dp, ChromeBorder, Radii.card)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3.4f).background(ChromeRaised).clickable(onClickLabel = tr("Buka halamannya"), role = Role.Button, onClick = onOpen)) {
            picture?.let { Image(it.asImageBitmap(), where, Modifier.fillMaxSize().alpha(if (clear) 0.4f else 1f), contentScale = ContentScale.Crop) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckCircle(clear, if (clear) tr("Belum jelas") else tr("Sudah jelas"), onClear)
            Text(if (clear) tr("Sudah jelas") else where, color = if (clear) TextSecondary else TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            if (onPlay != null && !clear) AppButton(formatMs(q.mark?.timeMs ?: 0L), onPlay, Modifier.semantics { contentDescription = heard }, ButtonKind.SOFT, "play", height = 40.dp)
        }
    }
}
