package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.data.StudySummary
import com.drawpaint.app.tr
import java.time.format.TextStyle
import kotlin.math.roundToInt

/** "45 menit" atau "2 jam 5 menit". */
internal fun focusTime(minutes: Int): String =
    if (minutes < 60) tr("%1\$s menit", minutes) else tr("%1\$s jam %2\$s menit", minutes / 60, minutes % 60)

/** Hari belajar berturut-turut, tujuh hari terakhir, jumlah kartu yang diulang, dan waktu fokus. */
@Composable
internal fun StudyStatsCard(s: StudySummary) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (s.streak == 0) tr("Mulai lagi hari ini") else tr("%1\$s hari berturut-turut", s.streak), color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            Text(
                when {
                    s.studiedToday -> listOfNotNull(
                        tr("%1\$s kartu diulang", s.today.reviewed).takeIf { s.today.reviewed > 0 },
                        tr("fokus %1\$s", focusTime(s.today.focus)).takeIf { s.today.focus > 0 },
                    ).joinToString(" · ", prefix = tr("Hari ini: "))
                    s.streak > 0 -> tr("Ulang satu kartu atau jalankan satu sesi fokus hari ini supaya tidak terputus.")
                    else -> tr("Rekormu %1\$s hari berturut-turut.", s.best)
                }, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            s.week.forEachIndexed { i, (date, day) ->
                val today = i == s.week.lastIndex
                val spoken = tr("%1\$s: %2\$s kartu", date.dayOfWeek.getDisplayName(TextStyle.FULL, I18n.locale), day.reviewed) +
                    (if (day.focus > 0) ", " + tr("fokus %1\$s", focusTime(day.focus)) else "")
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(40.dp).clip(Radii.small).background(if (day.studied) AccentSelected else ChromeRaised)
                            .then(if (today) Modifier.border(1.5.dp, Accent, Radii.small) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (day.studied && day.reviewed == 0) Icon(ToolIcons.of("check"), null, Modifier.size(16.dp), tint = AccentStrong)
                        else if (day.studied) Text(if (day.reviewed > 999) "999+" else day.reviewed.toString(), color = AccentStrong, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, I18n.locale), color = if (today) TextPrimary else TextSecondary, fontSize = 11.sp, maxLines = 1,
                        fontWeight = if (today) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        val percent = if (s.month.reviewed > 0) (s.month.remembered * 100f / s.month.reviewed).roundToInt() else 0
        Text(listOfNotNull(
            tr("30 hari: %1\$s kartu, %2\$s%% diingat", s.month.reviewed, percent).takeIf { s.month.reviewed > 0 },
            tr("Fokus 30 hari: %1\$s", focusTime(s.month.focus)).takeIf { s.month.focus > 0 },
            tr("Rekor %1\$s hari", s.best), tr("Total %1\$s kartu", s.total).takeIf { s.total > 0 },
        ).joinToString(" · "), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
    }
}
