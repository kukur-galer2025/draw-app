package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.drawpaint.app.tr

/** Anggota buku yang bisa disebut di komentar (tanpa diri sendiri). */
@Composable
internal fun rememberMentionable(session: SyncSession): List<OnlineMember> {
    val list by produceState(emptyList<OnlineMember>(), session) { value = session.mentionable() }
    return list
}

/** Kolom komentar: mengetik "@" menampilkan nama anggota yang bisa dipilih. */
@Composable
internal fun MentionField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, hint: String, members: List<OnlineMember>, modifier: Modifier = Modifier, lines: Int = 1, focus: Boolean = false) {
    val query = if (value.selection.collapsed) Mentions.query(value.text, value.selection.start) else null
    val names = query?.let { Mentions.suggest(members.map { m -> m.name }, it) }.orEmpty()
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val request = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { request.requestFocus() } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Di atas kolom: di bawahnya tertutup keyboard.
        if (names.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(Radii.button).background(ChromeColor).border(1.dp, ChromeBorder, Radii.button).padding(vertical = 4.dp)) {
            names.forEach { n ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                        val (t, at) = Mentions.insert(value.text, value.selection.start, n)
                        onChange(TextFieldValue(t.take(Comments.MAX_BODY), TextRange(at.coerceAtMost(Comments.MAX_BODY))))
                    }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Avatar(n, members.firstOrNull { it.name == n }?.color ?: "#73737D", 28)
                    Text(n, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(ChromeRaised, Radii.button).border(1.5.dp, if (focused) Accent else ChromeBorder, Radii.button).focusOnTap(request).padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = if (lines > 1) Alignment.TopStart else Alignment.CenterStart,
        ) {
            if (value.text.isEmpty()) Text(if (members.isEmpty()) hint else tr("%1\$s. Ketik @ untuk menyebut teman.", hint), color = TextSecondary, fontSize = 15.sp, lineHeight = 21.sp)
            BasicTextField(value, { if (it.text.length <= Comments.MAX_BODY) onChange(it) }, Modifier.fillMaxWidth().focusRequester(request).semantics { contentDescription = hint },
                minLines = lines, maxLines = 6, interactionSource = source, textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary), cursorBrush = SolidColor(Accent))
        }
    }
}

@Composable
internal fun commentText(body: String, names: List<String>) = buildAnnotatedString {
    append(body)
    Mentions.spans(body, names).forEach { addStyle(SpanStyle(color = AccentStrong, fontWeight = FontWeight.SemiBold), it.first, it.last + 1) }
}
