package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.R
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Tanggal penting sebuah buku (tenggat, ujian, presentasi): hitung mundur di rak dan pengingat H-7 dan H-1. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DatesSheet(nb: Notebook, onDismiss: () -> Unit, onSave: (List<Exam>) -> Unit) {
    val today = remember { LocalDate.now() }
    val ideas = listOf(tr("Tenggat"), tr("Ujian"), tr("Rapat"), tr("Presentasi"))
    var list by remember { mutableStateOf(nb.exams) }
    var title by remember { mutableStateOf(ideas[0]) }
    var picking by remember { mutableStateOf(false) }

    AppSheet(tr("Tanggal penting"), onDismiss, note = nb.name, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Simpan"), { onSave(list) }, enabled = list != nb.exams)
    }) {
        Text(tr("Sisa harinya tampil di Beranda dan widget. Pengingat muncul 7 hari dan 1 hari sebelumnya, jam 08.00."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
        if (list.isNotEmpty()) SettingGroup(null) {
            list.forEachIndexed { i, e ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val near = Exams.daysLeft(e, today) in 0..7
                        Text(Exams.countdown(e, today), color = if (near) Warning else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(Exams.formatDate(e.date), color = TextSecondary, fontSize = 12.sp)
                    }
                    IconBtn("delete", tr("Hapus %1\$s", e.title), { list = list - e }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
                }
            }
        }
        if (list.size < Exams.MAX) SettingGroup(if (list.isEmpty()) null else tr("Tanggal baru")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppField(title, { title = it }, tr("Untuk apa"), max = Exams.MAX_TITLE)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ideas.forEach { t -> Choice(t, title == t, { title = t }) }
                }
                AppButton(tr("Pilih tanggal"), { picking = true }, Modifier.fillMaxWidth(), ButtonKind.SOFT, "today", enabled = title.isNotBlank())
            }
        }
    }
    if (picking) PickDate(today, { picking = false }) { list = Exams.add(list, title, it); picking = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickDate(today: LocalDate, onDismiss: () -> Unit, start: LocalDate? = null, confirm: String = tr("Tambahkan"), onPick: (LocalDate) -> Unit) {
    if (shortScreen() || LocalConfiguration.current.screenWidthDp < 360) {
        // Kalender Material butuh ruang 360×570 dp. Di layar yang lebih kecil: pemilih tanggal bawaan Android yang menyesuaikan diri.
        val context = LocalContext.current
        DisposableEffect(Unit) {
            val style = if (AppTheme.dark) R.style.PickerDark else R.style.PickerLight
            val dialog = android.app.DatePickerDialog(context, style, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, (start ?: today).year, (start ?: today).monthValue - 1, (start ?: today).dayOfMonth)
            dialog.datePicker.minDate = System.currentTimeMillis() - 1000
            dialog.setOnDismissListener { onDismiss() }
            dialog.show()
            onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
        }
        return
    }
    // Pemilih tanggal memakai tengah malam UTC, jadi konversinya juga lewat UTC supaya harinya tidak bergeser.
    val state = rememberDatePickerState(initialSelectedDateMillis = start?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = !utcDate(utcTimeMillis).isBefore(today)
        override fun isSelectableYear(year: Int) = year in today.year..today.year + 5
    })
    val colors = DatePickerDefaults.colors(containerColor = ChromeColor, selectedDayContainerColor = AccentFill, selectedDayContentColor = OnAccent, todayDateBorderColor = Accent, todayContentColor = AccentStrong)
    DatePickerDialog(
        onDismissRequest = onDismiss, shape = Radii.dialog, colors = colors,
        confirmButton = { AppButton(confirm, { state.selectedDateMillis?.let { onPick(utcDate(it)) } }, Modifier.padding(end = 12.dp, bottom = 8.dp), enabled = state.selectedDateMillis != null, height = 44.dp) },
        dismissButton = { AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT, height = 44.dp) },
    ) { DatePicker(state, colors = colors, showModeToggle = false) }
}

private fun utcDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
