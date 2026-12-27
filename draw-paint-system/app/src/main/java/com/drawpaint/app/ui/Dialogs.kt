package com.drawpaint.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.drawpaint.app.tr

/**
 * Panel dialog Prima-Notes: lembar dari bawah di HP, kartu di tengah pada tablet. [footer] = tombol yang selalu terlihat;
 * isinya bisa digulir kecuali [scroll] = false (isinya punya gulir sendiri).
 */
@Composable
internal fun AppSheet(
    title: String?, onDismiss: () -> Unit, width: Dp = 520.dp, scroll: Boolean = true, note: String? = null,
    footer: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) = FullScreenDialog(onDismiss) {
    val phone = LocalConfiguration.current.screenWidthDp < 600
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val t by animateFloatAsState(if (shown) 1f else 0f, soft(Motion.PANEL), label = "lembar")
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f * t)).pointerInput(Unit) { detectTapGestures { onDismiss() } }.safeDrawingPadding().imePadding(),
        contentAlignment = if (phone) Alignment.BottomCenter else Alignment.Center) {
        val shape = if (phone) Radii.sheet else Radii.dialog
        Column(
            Modifier.padding(if (phone) 0.dp else 24.dp).widthIn(max = if (phone) 640.dp else width).fillMaxWidth()
                .graphicsLayer { alpha = t; translationY = (1f - t) * (if (phone) 64.dp else 20.dp).toPx() }
                .floating(shape, 24.dp).clip(shape).pointerInput(Unit) { detectTapGestures { } }
                .semantics { if (title != null) paneTitle = title },
        ) {
            if (phone) SheetHandle(Modifier.align(Alignment.CenterHorizontally))
            if (title != null) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = if (phone) 0.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (note != null) Text(note, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
                }
                IconBtn("close", tr("Tutup"), onDismiss, tint = TextSecondary)
            }
            val state = rememberScrollState()
            Column(Modifier.weight(1f, fill = false).then(if (scroll) Modifier.verticalScroll(state) else Modifier).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = if (footer == null) 24.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            if (footer != null) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = footer)
        }
    }
}

/**
 * Pekerjaan yang lama. Hanya berhenti lewat tombolnya, tidak karena layarnya tersentuh di luar lembar. [progress] 0..1, atau null
 * bila lamanya belum diketahui.
 */
@Composable
internal fun WorkSheet(title: String, message: String, progress: Float?, onCancel: () -> Unit) {
    // Layar yang mati menghentikan aplikasi di latar belakang, dan pekerjaannya ikut berhenti.
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    AppSheet(null, {}, width = 440.dp, footer = { AppButton(tr("Batal"), onCancel, kind = ButtonKind.TEXT) }) {
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Text(message, color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
        val bar = Modifier.fillMaxWidth().height(6.dp).clip(Radii.pill)
        if (progress == null) LinearProgressIndicator(bar, color = Accent, trackColor = ChromeRaised) else LinearProgressIndicator({ progress }, bar, color = Accent, trackColor = ChromeRaised, drawStopIndicator = {})
    }
}

/** Kolom isian bergaya kit. */
@Composable
internal fun AppField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, placeholder: String = "", max: Int = 60, focus: Boolean = false, onDone: (() -> Unit)? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, lines: Int = 1,
    transform: VisualTransformation = VisualTransformation.None, trailing: (@Composable () -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val request = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { request.requestFocus() } }
    // Isi yang sudah ada terpilih saat kotaknya langsung aktif, jadi mengetik menggantinya; selain itu kursor mulai dari belakang.
    // Teks yang dibaca dulu sebelum diperbaiki (kotak tinggi, belum aktif) mulai dari atas: kotaknya bergulir mengikuti kursor.
    var typed by remember { mutableStateOf(TextFieldValue(value, if (!focus && lines >= 6) TextRange.Zero else TextRange(if (focus && lines == 1) 0 else value.length, value.length))) }
    Column(modifier.focusOnTap(request)) {
        Text(label, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(ChromeRaised, Radii.button).border(1.5.dp, if (focused) Accent else ChromeBorder, Radii.button), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.padding(start = 14.dp, end = if (trailing != null) 52.dp else 14.dp, top = 12.dp, bottom = 12.dp), contentAlignment = if (lines > 1) Alignment.TopStart else Alignment.CenterStart) {
            if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = TextSecondary, fontSize = 15.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
            BasicTextField(typed.copy(text = value), { next -> typed = next; if (next.text != value) onChange(next.text.take(max)) }, Modifier.fillMaxWidth().focusRequester(request).semantics { contentDescription = label }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else maxOf(lines, 8), interactionSource = source,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary), cursorBrush = SolidColor(Accent), visualTransformation = transform,
                keyboardOptions = if (onDone != null) keyboard.copy(imeAction = ImeAction.Done) else keyboard, keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }))
            }
            if (trailing != null) Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) { trailing() }
        }
    }
}

/** Satu pilihan dalam daftar: baris penuh dengan centang di kanan. */
@Composable
internal fun PickRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null, note: String? = null, indent: Int = 0, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).choice(selected, onClick, Radii.small, enabled, idle = Color.Transparent).padding(start = 12.dp + (16 * indent).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        icon?.let { Icon(ToolIcons.of(it), null, Modifier.size(20.dp), tint = if (!enabled) TextDisabled else if (selected) Accent else TextSecondary) }
        Column(Modifier.weight(1f)) {
            Text(label, color = if (!enabled) TextDisabled else if (selected) AccentStrong else TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            if (note != null) Text(note, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        CheckBadge(selected, size = 20.dp)
    }
}

/** Layar setinggi ini atau kurang (dp) = HP mendatar: judul dan jarak harus hemat. */
internal const val SHORT_SCREEN_DP = 480

@Composable
internal fun shortScreen() = LocalConfiguration.current.screenHeightDp <= SHORT_SCREEN_DP

/**
 * Dialog standar aplikasi. Di HP mendatar: judul kecil dan lebih lebar, supaya isinya tetap terlihat.
 * Isinya bisa digulir bila tidak muat (HP mendatar, huruf besar); [scrollable] = false bila isinya sudah punya gulir sendiri.
 */
@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    scrollable: Boolean = true,
) {
    val short = shortScreen()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = if (short) modifier.fillMaxWidth(0.92f) else modifier,
        dismissButton = dismissButton,
        title = title?.let { t -> { if (short) ProvideTextStyle(MaterialTheme.typography.titleMedium) { t() } else t() } },
        text = text?.let { t ->
            {
                val scroll = rememberScrollState()
                if (scrollable) Box(Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0)) { t() } else t()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = !short),
    )
}
