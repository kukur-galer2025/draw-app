package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.ClassSlot
import com.drawpaint.app.data.Notebook

/**
 * Jadwal kuliah satu buku: tiap jadwal = hari + jam mulai + berapa menit sebelumnya diingatkan.
 * Notifikasinya membuka buku ini.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDialog(nb: Notebook, onDismiss: () -> Unit, onSave: (List<ClassSlot>) -> Unit) {
    var slots by remember { mutableStateOf(nb.schedule) }
    var adding by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(setOf<Int>()) }
    var remind by remember { mutableStateOf(10) }
    val time = rememberTimePickerState(initialHour = 8, initialMinute = 0, is24Hour = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Jadwal kuliah · %1\$s", nb.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Pengingat muncul sebelum kuliah; ketuk notifikasinya untuk langsung membuka buku ini."), color = TextSecondary, fontSize = 12.sp)
                if (slots.isEmpty() && !adding) Text(tr("Belum ada jadwal."), color = TextSecondary, fontSize = 13.sp)
                slots.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text("${ClassSchedule.DAY_LONG[s.day - 1]}, ${s.time}", color = TextPrimary, fontSize = 14.sp)
                            Text(if (s.remindBefore == 0) tr("Diingatkan saat mulai") else tr("Diingatkan %1\$s menit sebelumnya", s.remindBefore), color = TextSecondary, fontSize = 11.sp)
                        }
                        TextButton(onClick = { slots = slots - s }) { Text(tr("Hapus")) }
                    }
                }
                if (adding) {
                    Text(tr("Hari"), color = TextSecondary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ClassSchedule.DAY_SHORT.forEachIndexed { i, d ->
                            val day = i + 1
                            ToolButton(d, selected = day in days) { days = if (day in days) days - day else days + day }
                        }
                    }
                    Text(tr("Jam mulai"), color = TextSecondary, fontSize = 12.sp)
                    TimeInput(state = time)
                    Text(tr("Ingatkan"), color = TextSecondary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ClassSchedule.REMIND_OPTIONS.forEach { m ->
                            ToolButton(if (m == 0) tr("Saat mulai") else "$m mnt", selected = remind == m) { remind = m }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolButton(tr("Tambahkan"), Modifier.weight(1f), enabled = days.isNotEmpty(), selected = true) {
                            val minute = time.hour * 60 + time.minute
                            val added = days.map { ClassSlot(it, minute, remind) }
                            slots = (slots + added).distinctBy { it.day to it.minute }
                                .sortedWith(compareBy({ it.day }, { it.minute })).take(ClassSchedule.MAX_SLOTS)
                            adding = false; days = emptySet()
                        }
                        ToolButton(tr("Batal")) { adding = false }
                    }
                } else if (slots.size < ClassSchedule.MAX_SLOTS) {
                    ToolButton(tr("＋ Tambah jadwal"), Modifier.fillMaxWidth()) { adding = true }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(slots) }) { Text(tr("Simpan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}
