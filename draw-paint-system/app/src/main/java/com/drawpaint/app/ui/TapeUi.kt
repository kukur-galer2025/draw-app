package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Tapes

/** Selotip penutup: pasang di area terpilih, buka/tutup semua, hapus yang sedang terbuka. */
@Composable
fun TapeDialog(
    color: Int,
    onColor: (Int) -> Unit,
    count: Int,
    revealedCount: Int,
    onCover: () -> Unit,
    onRevealAll: () -> Unit,
    onCoverAll: () -> Unit,
    onDeleteRevealed: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Selotip penutup")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Tutupi jawaban atau istilah untuk latihan mengingat. Ketuk selotip dengan jari untuk membuka atau menutupnya. ") +
                    tr("Selotip tidak mengubah tulisan dan tidak ikut diekspor."), color = TextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tapes.COLORS.forEach { c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, TextPrimary, CircleShape)
                                .clickable { onColor(c) },
                        )
                    }
                }
                ToolButton(tr("▬ Tutup area terpilih"), Modifier.fillMaxWidth(), onClick = onCover)
                Text(tr("Pilih dulu tulisan dengan alat Seleksi (kotak atau laso), lalu ketuk tombol di atas."), color = TextSecondary, fontSize = 11.sp)
                if (count > 0) {
                    Text(tr("Di halaman ini: %1\$s selotip, %2\$s terbuka", count, revealedCount), color = TextPrimary, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton(tr("Buka semua"), Modifier.weight(1f), onClick = onRevealAll)
                        ToolButton(tr("Tutup semua"), Modifier.weight(1f), onClick = onCoverAll)
                    }
                    if (revealedCount > 0) ToolButton(tr("Hapus selotip yang terbuka (%1\$s)", revealedCount), Modifier.fillMaxWidth(), onClick = onDeleteRevealed)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}
