package com.drawpaint.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.Mentions
import com.drawpaint.app.data.cloud.OnlineMember
import com.drawpaint.app.data.cloud.SyncSession

/** Anggota buku yang bisa disebut di komentar (tanpa diri sendiri). */
@Composable
internal fun rememberMentionable(session: SyncSession): List<OnlineMember> {
    val list by produceState(emptyList<OnlineMember>(), session) { value = session.mentionable() }
    return list
}

/** Kolom komentar: mengetik "@" menampilkan nama anggota yang bisa dipilih. */
@Composable
internal fun MentionField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, label: String, members: List<OnlineMember>, minLines: Int = 1) {
    val query = if (value.selection.collapsed) Mentions.query(value.text, value.selection.start) else null
    val names = query?.let { Mentions.suggest(members.map { m -> m.name }, it) }.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Di atas kolom: di bawahnya tertutup keyboard.
        if (names.isNotEmpty()) Surface(color = ChromeRaised, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                names.forEach { n ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable {
                            val (t, at) = Mentions.insert(value.text, value.selection.start, n)
                            onChange(TextFieldValue(t.take(Comments.MAX_BODY), TextRange(at.coerceAtMost(Comments.MAX_BODY))))
                        }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Avatar(n, members.firstOrNull { it.name == n }?.color ?: "#73737D", 26)
                        Text(n, color = TextPrimary, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
        }
        OutlinedTextField(value, { if (it.text.length <= Comments.MAX_BODY) onChange(it) }, label = { Text(label) },
            placeholder = if (members.isEmpty()) null else ({ Text(com.drawpaint.app.tr("Ketik @ untuk menyebut teman"), color = TextSecondary, fontSize = 14.sp) }),
            minLines = minLines, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun commentText(body: String, names: List<String>) = buildAnnotatedString {
    append(body)
    Mentions.spans(body, names).forEach { addStyle(SpanStyle(color = Accent, fontWeight = FontWeight.SemiBold), it.first, it.last + 1) }
}
