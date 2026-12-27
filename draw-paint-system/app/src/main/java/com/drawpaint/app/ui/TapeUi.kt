package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.tr

/** Selotip penutup di halaman ini: warnanya, memasangnya, dan membuka atau menutup semuanya sekaligus. */
@Composable
internal fun TapePanel(color: Int, onColor: (Int) -> Unit, count: Int, open: Int, canCover: Boolean, onCover: () -> Unit, onOpenAll: () -> Unit, onCloseAll: () -> Unit, onDeleteOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PanelNote(tr("Tutupi jawaban atau istilah untuk latihan mengingat. Ketuk selotip dengan jari untuk membuka atau menutupnya."))
        if (canCover) {
            Column {
                PartTitle(tr("Warna"))
                TapeColors(color, onColor)
            }
            AppButton(tr("Pasang selotip"), onCover, Modifier.fillMaxWidth(), icon = "tape")
        }
        if (count > 0) {
            SettingGroup(tr("Di halaman ini"), note = if (open == 0) tr("%1\$s selotip, semuanya tertutup.", count) else tr("%1\$s selotip, %2\$s terbuka.", count, open)) {
                LinkRow(tr("Buka semua"), onOpenAll, icon = "eye", enabled = open < count, trailing = null)
                RowDivider()
                LinkRow(tr("Tutup semua"), onCloseAll, icon = "eye_off", enabled = open > 0, trailing = null)
                if (canCover) {
                    RowDivider()
                    LinkRow(tr("Hapus selotip yang terbuka"), onDeleteOpen, icon = "delete", danger = true, enabled = open > 0, trailing = null)
                }
            }
        }
        PanelNote(tr("Selotip tidak mengubah tulisan dan tidak ikut diekspor."))
    }
}

@Composable
internal fun TapeColors(color: Int, onColor: (Int) -> Unit) {
    Row { Tapes.COLORS.forEach { c -> ColorDot(c, c == color, size = 28.dp, footprint = 44.dp) { onColor(c) } } }
}
