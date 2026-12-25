package com.drawpaint.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.tr

/** Tulisan yang terakhir disalin; tetap ada saat pindah halaman atau buku, hilang saat aplikasi ditutup. */
object InkClipboard {
    var clip by mutableStateOf<InkClip?>(null)
        private set
    /** Tawaran "Tempel" masih ditampilkan di kanvas. Setelah dipakai atau ditutup, tempel lewat Lainnya. */
    var offered by mutableStateOf(false)
        private set

    fun put(c: InkClip) { clip = c; offered = true }
    fun dismiss() { offered = false }
}

@Composable
internal fun PasteOffer(onPaste: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.padding(horizontal = 8.dp).widthIn(max = 460.dp), color = Overlay, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, ChromeBorder)) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Tulisan disalin. Buka halaman tujuan, lalu tempel."), color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
            TextButton(onClick = onPaste) { Text(tr("Tempel")) }
            TextButton(onClick = onClose) { Text(tr("Tutup"), color = TextSecondary) }
        }
    }
}
