package com.drawpaint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pilihan di menu atau layar kosong: ikon + teks. */
internal class ShelfOption(val icon: String, val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/** Tab bersisian dalam satu bingkai, misal Catatan | Karya. */
@Composable
internal fun SegmentedTabs(tabs: List<Pair<String, String>>, current: Int, onSelect: (Int) -> Unit) {
    // HP sempit: tanpa ikon, supaya tombol cari, akun, dan menu di sebelahnya tetap muat.
    val config = LocalConfiguration.current
    val narrow = config.screenWidthDp < 400
    // Huruf sangat besar di layar sempit: ukuran label dibatasi supaya kedua tab terbaca utuh.
    val size = if (narrow && config.screenWidthDp / config.fontScale < 300) with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toSp() } else 15.sp
    val side = if (!narrow) 16.dp else if (config.screenWidthDp / config.fontScale < 300) 8.dp else 12.dp
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(ChromeColor).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.forEachIndexed { i, (icon, label) ->
            val on = i == current
            Row(
                Modifier.height(44.dp).clip(RoundedCornerShape(11.dp)).background(if (on) AccentSelected else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }.semantics { selected = on }.padding(horizontal = side),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!narrow) Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = if (on) Accent else TextSecondary)
                Text(label, maxLines = 1, color = if (on) TextPrimary else TextSecondary, fontSize = size, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun IconMenu(expanded: Boolean, options: List<ShelfOption>, onDismiss: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = if (AppTheme.dark) ChromeRaised else ChromeColor, shape = RoundedCornerShape(14.dp)) {
        options.forEach { o ->
            val fg = if (o.danger) Danger else TextPrimary
            DropdownMenuItem(
                leadingIcon = { Icon(ToolIcons.of(o.icon), null, Modifier.size(20.dp), tint = if (o.danger) Danger else TextSecondary) },
                text = { Text(o.label, color = fg, fontSize = 15.sp) },
                onClick = { onDismiss(); o.onClick() },
                contentPadding = PaddingValues(start = 14.dp, end = 22.dp),
            )
        }
    }
}

/** Kolom kartu rak: selalu minimal dua di HP (sekecil apa pun), selebihnya selebar [min]. */
internal fun cardGrid(min: Dp) = object : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val n = maxOf(2, (availableSize + spacing) / (min.roundToPx() + spacing))
        val space = availableSize - spacing * (n - 1)
        return List(n) { space / n + if (it < space % n) 1 else 0 }
    }
}

/** Tombol utama di pojok kanan bawah; ketuk untuk memilih cara mulai. */
@Composable
internal fun NewButton(label: String, options: List<ShelfOption>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ExtendedFloatingActionButton(
            onClick = { open = true }, containerColor = AccentFill, contentColor = OnAccent,
            icon = { Icon(ToolIcons.of("add"), label, Modifier.size(24.dp)) }, text = { Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        )
        IconMenu(open, options) { open = false }
    }
}

/** Layar kosong: jelaskan apa ini dan beri langkah pertama yang bisa langsung diketuk. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyState(icon: String, title: String, body: String, primary: ShelfOption, others: List<ShelfOption> = emptyList(), modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(ChromeColor), contentAlignment = Alignment.Center) {
            Icon(ToolIcons.of(icon), null, Modifier.size(44.dp), tint = Accent)
        }
        Text(title, color = TextPrimary, fontSize = 24.sp, lineHeight = 30.sp, fontFamily = DisplayFont, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
        Text(body, color = TextSecondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp).widthIn(max = 440.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = primary.onClick, colors = ButtonDefaults.buttonColors(containerColor = AccentFill, contentColor = OnAccent)) { OptionLabel(primary) }
            others.forEach { o ->
                OutlinedButton(onClick = o.onClick, colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)) { OptionLabel(o) }
            }
        }
    }
}

@Composable
private fun OptionLabel(o: ShelfOption) {
    Icon(ToolIcons.of(o.icon), null, Modifier.padding(end = 8.dp).size(20.dp))
    Text(o.label, fontSize = 15.sp)
}

/** Lencana kecil (dibagikan, terkunci, hitung mundur) di kartu buku. */
@Composable
internal fun CardLine(icon: String, text: String, color: Color = TextSecondary) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 3.dp)) {
        Icon(ToolIcons.of(icon), null, Modifier.size(14.dp), tint = color)
        Text(text, color = color, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
