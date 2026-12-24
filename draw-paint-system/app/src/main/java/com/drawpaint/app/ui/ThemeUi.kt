package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp
import com.drawpaint.app.tr

/** Tema yang dipilih dan cara mengubahnya; disediakan MainActivity. */
class ThemeSetting(val mode: ThemeMode, val set: (ThemeMode) -> Unit)

val LocalThemeSetting = compositionLocalOf { ThemeSetting(ThemeMode.SYSTEM) {} }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemePicker() {
    val theme = LocalThemeSetting.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(ThemeMode.SYSTEM to tr("Ikuti sistem"), ThemeMode.LIGHT to tr("Mode terang"), ThemeMode.DARK to tr("Mode gelap")).forEach { (mode, label) ->
            ToolButton(label, selected = theme.mode == mode) { theme.set(mode) }
        }
    }
}

@Composable
internal fun ThemeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Tampilan")) },
        text = { ThemePicker() },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Selesai")) } },
    )
}
