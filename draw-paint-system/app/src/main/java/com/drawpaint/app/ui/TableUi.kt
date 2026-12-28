package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.tr

/** Ukuran tabel yang akan disisipkan. */
@Composable
internal fun TableSheet(onDismiss: () -> Unit, onInsert: (rows: Int, cols: Int, head: Boolean) -> Unit) {
    var rows by rememberSaveable { mutableIntStateOf(4) }
    var cols by rememberSaveable { mutableIntStateOf(3) }
    var head by rememberSaveable { mutableStateOf(true) }
    AppSheet(tr("Sisipkan tabel"), onDismiss, width = 420.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Sisipkan"), { onInsert(rows, cols, head) }, icon = "table")
    }) {
        Box(Modifier.fillMaxWidth().height(132.dp).background(AppBackground, Radii.card).border(1.dp, ChromeBorder, Radii.card).padding(16.dp), contentAlignment = Alignment.Center) {
            SpecGlyph(ShapeSpec(ShapeKind.TABLE, 0, 1f, rows = rows, cols = cols, head = head), TextPrimary, Modifier.size(200.dp, 100.dp), slanted = false, thick = 1.dp)
        }
        Stepper(tr("Baris"), rows) { rows = (rows + it).coerceIn(1, Tables.MAX) }
        Stepper(tr("Kolom"), cols) { cols = (cols + it).coerceIn(1, Tables.MAX) }
        ToggleRow(tr("Baris judul"), head, { head = it }, note = tr("Baris pertama tebal dan berlatar"), inset = 0.dp)
    }
}

/** Isi menu susunan tabel selama mengetik di selnya. */
@Composable
internal fun TableMenu(t: TextEditing, table: PageObject, onDismiss: () -> Unit) {
    val s = table.shape!!
    val rows = s.rows < Tables.MAX; val cols = s.cols < Tables.MAX
    IconMenuItems(listOfNotNull(
        ShelfOption("up", tr("Baris di atas")) { t.addRow(below = false) }.takeIf { rows && !(s.head && t.row == 0) },
        ShelfOption("down", tr("Baris di bawah")) { t.addRow(below = true) }.takeIf { rows },
        ShelfOption("prev", tr("Kolom di kiri")) { t.addCol(after = false) }.takeIf { cols },
        ShelfOption("next", tr("Kolom di kanan")) { t.addCol(after = true) }.takeIf { cols },
        ShelfOption("table", tr("Baris judul"), selected = s.head) { t.head(!s.head) },
        ShelfOption("delete", tr("Hapus baris ini"), danger = true) { t.dropRow() }.takeIf { s.rows > 1 },
        ShelfOption("delete", tr("Hapus kolom ini"), danger = true) { t.dropCol() }.takeIf { s.cols > 1 },
    ), onDismiss)
}
