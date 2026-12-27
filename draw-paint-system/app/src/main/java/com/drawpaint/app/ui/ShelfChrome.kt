package com.drawpaint.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pilihan di menu: ikon + teks. [selected] = pilihan yang sedang berlaku. [stay] = menunya tetap terbuka, untuk yang diketuk berkali-kali. */
internal class ShelfOption(
    val icon: String, val label: String, val danger: Boolean = false, val selected: Boolean = false, val note: String? = null, val stay: Boolean = false, val onClick: () -> Unit,
)

/** Menu tarik-turun berikon; pilihan yang sedang berlaku diberi centang. */
@Composable
internal fun IconMenu(expanded: Boolean, options: List<ShelfOption>, onDismiss: () -> Unit) {
    AppMenu(expanded, onDismiss) {
        IconMenuItems(options, onDismiss)
    }
}

/** Isi [IconMenu], untuk menu yang dibuka dari tempat lain. */
@Composable
internal fun IconMenuItems(options: List<ShelfOption>, onDismiss: () -> Unit) {
    Column {
        options.forEach { o ->
            val fg = if (o.danger) Danger else if (o.selected) AccentStrong else TextPrimary
            DropdownMenuItem(
                leadingIcon = { Icon(ToolIcons.of(o.icon), null, Modifier.size(20.dp), tint = if (o.danger) Danger else if (o.selected) Accent else TextSecondary) },
                trailingIcon = if (o.selected) ({ Icon(ToolIcons.of("check"), null, Modifier.size(18.dp), tint = Accent) }) else null,
                text = {
                    Column(Modifier.padding(vertical = if (o.note != null) 6.dp else 0.dp)) {
                        Text(o.label, color = fg, fontSize = 14.sp, fontWeight = if (o.selected) FontWeight.Bold else FontWeight.Medium)
                        if (o.note != null) Text(o.note, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                },
                onClick = { if (!o.stay) onDismiss(); o.onClick() },
                modifier = Modifier.semantics { if (o.selected) selected = true },
                contentPadding = PaddingValues(start = 14.dp, end = 20.dp),
            )
        }
    }
}
