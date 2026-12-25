package com.drawpaint.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Tab buku yang sedang dibuka. Ketuk = pindah buku (halaman terakhirnya diingat), ✕ = tutup tab. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebookTabs(tabs: List<Pair<String, String>>, current: String?, onSelect: (String) -> Unit, onClose: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(ChromeColor).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (id, name) -> key(id) {
            val active = id == current
            // Tab yang dibuka selalu terlihat utuh, juga saat baru muncul di ujung daftar.
            val visible = remember { BringIntoViewRequester() }
            LaunchedEffect(active, tabs.size) { if (active) visible.bringIntoView() }
            Row(
                Modifier.bringIntoViewRequester(visible).clip(RoundedCornerShape(8.dp)).background(if (active) ChromeRaised else ChromeColor)
                    .clickable(enabled = !active) { onSelect(id) }.padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, color = if (active) TextPrimary else TextSecondary, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp).padding(vertical = 8.dp))
                Text("✕", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .clickable { onClose(id) }.padding(horizontal = 8.dp, vertical = 8.dp))
            }
        } }
    }
}

/** Logika daftar tab (tanpa UI) supaya bisa dites. */
object Tabs {
    const val MAX = 8

    /** Buku [id] dibuka: masuk ke daftar (di akhir) kalau belum ada; kalau penuh, tab terlama selain [id] dibuang. */
    fun opened(tabs: List<String>, id: String): List<String> {
        if (id in tabs) return tabs
        val out = tabs + id
        return if (out.size <= MAX) out else out.drop(out.size - MAX)
    }

    /** Tab [id] ditutup saat [current] terbuka: daftar baru + buku yang dibuka berikutnya (null = kembali ke galeri / tetap). */
    fun closed(tabs: List<String>, id: String, current: String?): Pair<List<String>, String?> {
        val i = tabs.indexOf(id)
        if (i < 0) return tabs to null
        val out = tabs - id
        if (id != current) return out to null
        return out to out.getOrNull(i.coerceAtMost(out.lastIndex))
    }
}
