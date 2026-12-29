package com.drawpaint.app.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.PaintEngine.PaperView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Satu per satu: PdfRenderer tidak boleh dipakai atau ditutup selagi menggambar. */
private val painter = Dispatchers.IO.limitedParallelism(1)

/** Tampilan harus diam selama ini sebelum kertasnya digambar ulang. */
private const val REST_MS = 110L

/**
 * Isi PDF dan garis kertas halaman [page] digambar ulang setajam layar begitu halamannya berhenti digeser atau diperbesar.
 * [version] = [com.drawpaint.app.engine.DocState.paper] yang sudah tersimpan: gambar ulangnya dibuat dari isi penyimpanan.
 */
@Composable
internal fun SharpPaper(engine: PaintEngine, store: ArtworkStore, page: String, paper: PaperSpec, version: Int) {
    LaunchedEffect(engine, page, version) {
        if (paper.size.open) {
            // Pola papan tulis digambar langsung oleh mesinnya; di sini cukup dipastikan bahwa kertasnya memang polos dari pola itu.
            engine.putSheet(withContext(painter) { PagePaper.guess(store, page, paper) })
            engine.putSheet(withContext(painter) { runCatching { PagePaper.of(store, page, paper)?.let { p -> p.look.also { p.close() } } }.getOrNull() })
            return@LaunchedEffect
        }
        val moves = Channel<Unit>(Channel.CONFLATED)
        val stop = engine.watchView { moves.trySend(Unit) }
        var sheet: PagePaper? = null
        var shown: PaperView? = null
        try {
            moves.trySend(Unit)
            while (true) {
                moves.receive()
                do delay(REST_MS) while (moves.tryReceive().isSuccess || engine.penDown)
                val at = engine.paperView() ?: continue
                if (at.scale < 1f) { shown?.let { engine.putPaper(it, version, null) }; shown = null; continue }
                val s = sheet ?: withContext(painter) { runCatching { PagePaper.of(store, page, paper) }.getOrNull() }?.also { sheet = it } ?: break
                if (at.scale < s.from) { shown?.let { engine.putPaper(it, version, null) }; shown = null; continue }
                if (shown?.enoughFor(at) == true) continue
                val image = withContext(painter) { s.paint(at).also { if (!isActive) it?.recycle() } } ?: continue
                while (engine.penDown) delay(REST_MS)
                engine.putPaper(at, version, image, s.from)
                shown = at
            }
        } finally {
            stop()
            sheet?.let { s -> DrawPaintApp.ioScope.launch(painter) { runCatching { s.close() } } }
        }
    }
}

/** Gambar yang lebih besar dari perlunya masih tajam; yang lebih kecil tidak. */
private fun PaperView.enoughFor(at: PaperView): Boolean =
    scale / at.scale in 0.998f..1.4f && at.seen[0] >= box[0] - 1f && at.seen[1] >= box[1] - 1f && at.seen[2] <= box[2] + 1f && at.seen[3] <= box[3] + 1f

private fun PagePaper.paint(at: PaperView): Bitmap? = try {
    Bitmap.createBitmap(at.width, at.height, Bitmap.Config.ARGB_8888).also { draw(it, at.box[0], at.box[1], at.scale) }
} catch (e: OutOfMemoryError) {
    null
} catch (e: Exception) {
    Log.w("SharpPaper", "Kertas tidak bisa digambar ulang", e); null
}
