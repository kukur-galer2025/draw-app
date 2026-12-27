package com.drawpaint.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.tr

/** Satu tab: buku, warna sampulnya, dan apakah terkunci. */
data class TabInfo(val id: String, val name: String, val color: Int, val locked: Boolean) {
    companion object { fun of(nb: Notebook) = TabInfo(nb.id, nb.name, Covers.of(nb).color, nb.locked) }
}

/** Tab buku yang sedang dibuka. Ketuk = pindah buku (halaman terakhirnya diingat), silang = tutup tab. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebookTabs(tabs: List<TabInfo>, current: String?, onSelect: (String) -> Unit, onClose: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).background(ChromeRaised).horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom,
    ) {
        tabs.forEach { t -> key(t.id) {
            val active = t.id == current
            // Tab yang dibuka selalu terlihat utuh, juga saat baru muncul di ujung daftar.
            val visible = remember { BringIntoViewRequester() }
            LaunchedEffect(active, tabs.size) { if (active) visible.bringIntoView() }
            val bg by animateColorAsState(if (active) ChromeColor else Color.Transparent, soft(Motion.SELECT), label = "tab")
            Row(
                Modifier.bringIntoViewRequester(visible).height(38.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(bg)
                    .clickable(enabled = !active, role = Role.Tab) { onSelect(t.id) }.semantics { selected = active }.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(9.dp, 14.dp).background(Color(t.color), RoundedCornerShape(topStart = 1.dp, topEnd = 3.dp, bottomEnd = 3.dp, bottomStart = 1.dp)))
                if (t.locked) Icon(ToolIcons.of("lock"), tr("Terkunci"), Modifier.size(13.dp), tint = TextSecondary)
                Text(t.name, color = if (active) TextPrimary else TextSecondary, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                IconBtn("close", tr("Tutup tab %1\$s", t.name), { onClose(t.id) }, size = 36.dp, iconSize = 14.dp, tint = TextSecondary)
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
