package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.DisposableEffect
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
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Notebook
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Tanggal ujian satu buku: hitung mundur di rak dan pengingat H-7 dan H-1. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDialog(nb: Notebook, onDismiss: () -> Unit, onSave: (List<Exam>) -> Unit) {
    val today = remember { LocalDate.now() }
    var exams by remember { mutableStateOf(nb.exams) }
    var title by remember { mutableStateOf("UTS") }
    var picking by remember { mutableStateOf(false) }

    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Tanggal ujian · %1\$s", nb.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Sisa harinya tampil di rak buku dan widget. Pengingat muncul 7 hari dan 1 hari sebelumnya, jam 08.00."), color = TextSecondary, fontSize = 12.sp)
                if (exams.isEmpty()) Text(tr("Belum ada tanggal ujian."), color = TextSecondary, fontSize = 13.sp)
                exams.forEach { e ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChromeRaised).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(Exams.countdown(e, today), color = TextPrimary, fontSize = 14.sp)
                            Text(Exams.formatDate(e.date), color = TextSecondary, fontSize = 11.sp)
                        }
                        TextButton(onClick = { exams = exams - e }) { Text(tr("Hapus")) }
                    }
                }
                if (exams.size < Exams.MAX) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("UTS", "UAS", tr("Kuis"), tr("Tugas")).forEach { t -> ToolButton(t, selected = title == t) { title = t } }
                    }
                    OutlinedTextField(title, { title = it.take(Exams.MAX_TITLE) }, singleLine = true, label = { Text(tr("Nama ujian")) }, modifier = Modifier.fillMaxWidth())
                    ToolButton(tr("＋ Pilih tanggal"), Modifier.fillMaxWidth(), enabled = title.isNotBlank()) { picking = true }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(exams) }) { Text(tr("Simpan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
    if (picking && (shortScreen() || LocalConfiguration.current.screenWidthDp < 360)) {
        // Kalender Material butuh ruang 360×570 dp. Di layar yang lebih kecil: pemilih tanggal bawaan Android yang menyesuaikan diri.
        val context = LocalContext.current
        DisposableEffect(Unit) {
            val style = if (AppTheme.dark) com.drawpaint.app.R.style.PickerDark else com.drawpaint.app.R.style.PickerLight
            val dialog = android.app.DatePickerDialog(context, style,
                { _, y, m, d -> exams = Exams.add(exams, title, LocalDate.of(y, m + 1, d)) }, today.year, today.monthValue - 1, today.dayOfMonth)
            dialog.datePicker.minDate = System.currentTimeMillis() - 1000
            dialog.setOnDismissListener { picking = false }
            dialog.show()
            onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
        }
    } else if (picking) {
        // Pemilih tanggal memakai tengah malam UTC, jadi konversinya juga lewat UTC supaya harinya tidak bergeser.
        val state = rememberDatePickerState(selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !utcDate(utcTimeMillis).isBefore(today)
            override fun isSelectableYear(year: Int) = year in today.year..today.year + 5
        })
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let { exams = Exams.add(exams, title, utcDate(it)) }
                    picking = false
                }) { Text(tr("Tambahkan")) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(tr("Batal")) } },
        ) { DatePicker(state) }
    }
}

private fun utcDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
