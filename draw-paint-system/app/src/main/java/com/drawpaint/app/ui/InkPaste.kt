package com.drawpaint.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
internal fun PasteOffer(onPaste: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) =
    Banner(tr("Tersalin. Buka halaman tujuan, lalu tempel."), modifier, icon = "copy") {
        AppButton(tr("Tempel"), onPaste, kind = ButtonKind.SOFT, icon = "paste", height = 40.dp)
        IconBtn("close", tr("Tutup"), onClose, size = 40.dp, iconSize = 18.dp)
    }
