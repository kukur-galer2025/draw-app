package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.ClassSlot
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.tr

/**
 * Jadwal mingguan sebuah buku (kelas, rapat, latihan): hari, jam mulai, dan kapan diingatkan. Ketuk notifikasinya
 * untuk langsung membuka buku ini.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleSheet(nb: Notebook, onDismiss: () -> Unit, onSave: (List<ClassSlot>) -> Unit) {
    var slots by remember { mutableStateOf(nb.schedule) }
    var adding by remember { mutableStateOf(nb.schedule.isEmpty()) }
    var days by remember { mutableStateOf(setOf<Int>()) }
    var remind by remember { mutableIntStateOf(10) }
    var minute by remember { mutableIntStateOf(8 * 60) }
    var picking by remember { mutableStateOf(false) }
    fun withNew(): List<ClassSlot> =
        (slots + days.map { ClassSlot(it, minute, remind) }).distinctBy { it.day to it.minute }
            .sortedWith(compareBy({ it.day }, { it.minute })).take(ClassSchedule.MAX_SLOTS)

    AppSheet(tr("Jadwal mingguan"), onDismiss, note = nb.name, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        // Hari yang sudah dipilih tapi belum ditekan "Tambahkan" ikut tersimpan.
        AppButton(tr("Simpan"), { onSave(if (adding) withNew() else slots) }, enabled = slots != nb.schedule || (adding && days.isNotEmpty()))
    }) {
        Text(tr("Kamu diingatkan sebelum mulai. Ketuk notifikasinya untuk langsung membuka buku ini."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        if (slots.isNotEmpty()) SettingGroup(null) {
            slots.forEachIndexed { i, s ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val at = tr("%1\$s, %2\$s", ClassSchedule.DAY_LONG[s.day - 1], s.time)
                        Text(at, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(if (s.remindBefore == 0) tr("Diingatkan saat mulai") else tr("Diingatkan %1\$s menit sebelumnya", s.remindBefore), color = TextSecondary, fontSize = 12.sp)
                    }
                    IconBtn("delete", tr("Hapus jadwal %1\$s %2\$s", ClassSchedule.DAY_LONG[s.day - 1], s.time), { slots = slots - s }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                }
            }
        }
        if (adding) SettingGroup(if (slots.isEmpty()) null else tr("Jadwal baru")) {
            FieldRow(tr("Hari"), note = tr("Boleh lebih dari satu.")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClassSchedule.DAY_SHORT.forEachIndexed { i, d ->
                        val day = i + 1
                        Choice(d, day in days, { days = if (day in days) days - day else days + day })
                    }
                }
            }
            RowDivider()
            LinkRow(tr("Jam mulai"), { picking = true }, value = ClassSlot(1, minute).time)
            RowDivider()
            FieldRow(tr("Ingatkan")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClassSchedule.REMIND_OPTIONS.forEach { m -> Choice(if (m == 0) tr("Saat mulai") else tr("%1\$s menit", m), remind == m, { remind = m }) }
                }
            }
            if (slots.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                AppButton(tr("Tidak jadi"), { adding = false; days = emptySet() }, kind = ButtonKind.TEXT, height = 44.dp)
                AppButton(tr("Tambahkan"), { slots = withNew(); adding = false; days = emptySet() }, kind = ButtonKind.SOFT, enabled = days.isNotEmpty(), height = 44.dp)
            }
        } else if (slots.size < ClassSchedule.MAX_SLOTS) AppButton(tr("Tambah jadwal"), { adding = true }, Modifier.fillMaxWidth(), ButtonKind.SOFT, "add")
    }
    if (picking) TimeSheet(minute, { picking = false }) { picking = false; minute = it }
}

/** Pilih jam di muka jam. [minute] = menit sejak tengah malam. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeSheet(minute: Int, onDismiss: () -> Unit, title: String = tr("Jam mulai"), onPick: (Int) -> Unit) {
    val time = rememberTimePickerState(initialHour = minute / 60, initialMinute = minute % 60, is24Hour = true)
    AppSheet(title, onDismiss, width = 620.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Pilih"), { onPick(time.hour * 60 + time.minute) })
    }) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TimePicker(time, colors = TimePickerDefaults.colors(
                clockDialColor = ChromeRaised, clockDialSelectedContentColor = OnAccent, clockDialUnselectedContentColor = TextPrimary, selectorColor = Accent,
                timeSelectorSelectedContainerColor = AccentSelected, timeSelectorSelectedContentColor = AccentStrong,
                timeSelectorUnselectedContainerColor = ChromeRaised, timeSelectorUnselectedContentColor = TextPrimary,
            ))
        }
    }
}
