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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ChromeColor).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text(if (s.streak == 0) tr("Mulai lagi hari ini") else tr("%1\$s hari berturut-turut", s.streak), color = TextPrimary, fontSize = 22.sp, fontFamily = DisplayFont)
            Text(
                when {
                    s.studiedToday -> listOfNotNull(
                        tr("%1\$s kartu diulang", s.today.reviewed).takeIf { s.today.reviewed > 0 },
                        tr("fokus %1\$s", focusTime(s.today.focus)).takeIf { s.today.focus > 0 },
                    ).joinToString(" · ", prefix = tr("Hari ini: "))
                    s.streak > 0 -> tr("Ulang satu kartu atau jalankan satu sesi fokus hari ini supaya tidak terputus")
                    else -> tr("Rekor Anda %1\$s hari berturut-turut", s.best)
                }, color = TextSecondary, fontSize = 13.sp,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            s.week.forEachIndexed { i, (date, day) ->
                val name = date.dayOfWeek.getDisplayName(TextStyle.SHORT, I18n.locale)
                val spoken = tr("%1\$s: %2\$s kartu", date.dayOfWeek.getDisplayName(TextStyle.FULL, I18n.locale), day.reviewed) +
                    (if (day.focus > 0) ", " + tr("fokus %1\$s", focusTime(day.focus)) else "")
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val shape = RoundedCornerShape(10.dp)
                    val studied = day.studied
                    Box(
                        Modifier.fillMaxWidth().height(36.dp).clip(shape)
                            .then(if (studied) Modifier.background(AccentFill) else Modifier.border(1.dp, ChromeBorder, shape)),
                        contentAlignment = Alignment.Center,
                    ) { if (studied) Text(if (day.reviewed > 999) "999+" else if (day.reviewed == 0) "✓" else day.reviewed.toString(), color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                    Text(name, color = if (i == s.week.lastIndex) TextPrimary else TextSecondary, fontSize = 11.sp, maxLines = 1,
                        fontWeight = if (i == s.week.lastIndex) FontWeight.SemiBold else FontWeight.Normal)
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
