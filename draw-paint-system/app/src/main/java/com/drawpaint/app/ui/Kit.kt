package com.drawpaint.app.ui

import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.tr
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/*
 * Komponen dasar Prima-Notes. Semua yang bisa dipilih memakai aturan yang sama: garis aksen, latar lembut, tanda centang,
 * transisi singkat, dan getaran ringan. Layar tidak menggambar keadaan "terpilih" sendiri-sendiri.
 */

// ---------------------------------------------------------------- gerak & getar

/** Lama animasi (ms). */
object Motion {
    const val PRESS = 100
    const val SELECT = 180
    const val TOOLBAR = 220
    const val PANEL = 240
    const val SCREEN = 260
}

/** true = pengguna mematikan animasi di Android; semua perpindahan langsung jadi. */
val LocalCalm = staticCompositionLocalOf { false }

@Composable
fun rememberCalm(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

@Composable
fun <T> soft(ms: Int): FiniteAnimationSpec<T> = if (LocalCalm.current) snap() else tween(ms, easing = FastOutSlowInEasing)

/** Setelan rasa sentuh, diisi dari pengaturan. */
object Feel {
    var haptics by mutableStateOf(true)
}

/** Getaran ringan saat sebuah pilihan berganti. Android tetap bisa mematikannya untuk semua aplikasi. */
@Composable
fun rememberTick(): () -> Unit {
    val view = LocalView.current
    return remember(view) { { if (Feel.haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
}

/** Kontrol mengecil sedikit selagi ditekan. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, to: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, soft(Motion.PRESS), label = "tekan")
    return graphicsLayer { scaleX = s; scaleY = s }
}

/** Bidang yang melayang di atas kanvas atau layar: bayangan tipis di tema terang, garis tepi di tema gelap. */
@Composable
fun Modifier.floating(shape: Shape, elevation: Dp = 10.dp, color: Color = ChromeColor): Modifier =
    shadow(elevation, shape, ambientColor = Color.Black.copy(alpha = 0.16f), spotColor = Color.Black.copy(alpha = 0.18f))
        .background(color, shape).border(1.dp, ChromeBorder, shape)

/** Bidang di atas kanvas: sentuhan di bagian yang kosong berhenti di sini, tidak menjadi goresan. */
fun Modifier.solid(): Modifier = pointerInput(Unit) {}

// ---------------------------------------------------------------- keadaan terpilih

/**
 * Keadaan sebuah pilihan: garis aksen dan latar lembut saat [selected], sedikit lebih gelap saat kursor atau ujung pena di
 * atasnya, cincin saat difokus dari keyboard. Sekaligus menangani ketukan dan getarannya.
 */
@Composable
fun Modifier.choice(
    selected: Boolean, onClick: () -> Unit, shape: Shape = Radii.button, enabled: Boolean = true, role: Role = Role.RadioButton,
    idle: Color = ChromeRaised, outline: Color = Color.Transparent,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val tick = rememberTick()
    val bg by animateColorAsState(if (selected) AccentSelected else if (hovered) ChromeBorder else idle, soft(Motion.SELECT), label = "latar")
    val line by animateColorAsState(if (selected || focused) Accent else outline, soft(Motion.SELECT), label = "garis")
    val width by animateDpAsState(if (selected || focused) 2.dp else 1.dp, soft(Motion.SELECT), label = "tebal")
    return pressScale(source).clip(shape).background(bg).border(width, line, shape)
        .clickable(source, LocalIndication.current, enabled, role = role) { if (!selected) tick(); onClick() }
        .semantics { this.selected = selected; if (!enabled) disabled() }
}

/** Centang bulat di sudut item yang terpilih. */
@Composable
fun CheckBadge(visible: Boolean, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val grow by animateFloatAsState(if (visible) 1f else 0f, soft(Motion.SELECT), label = "centang")
    if (grow < 0.02f) return
    val ink = OnAccent
    Box(modifier.size(size).graphicsLayer { scaleX = 0.5f + grow / 2; scaleY = 0.5f + grow / 2; alpha = grow }
        .background(AccentFill, CircleShape).border(1.5.dp, ChromeColor, CircleShape)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val p = Path().apply { moveTo(w * 0.30f, w * 0.52f); lineTo(w * 0.44f, w * 0.66f); lineTo(w * 0.71f, w * 0.36f) }
            drawPath(p, ink, style = Stroke(w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Kartu pilihan (kertas, sampul, ukuran, bentuk): garis, latar, bayangan, dan centang berubah bersama. */
@Composable
fun SelectCard(
    selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, shape: Shape = Radii.card, enabled: Boolean = true,
    label: String? = null, badge: Dp = 22.dp, content: @Composable BoxScope.() -> Unit,
) {
    val lift by animateDpAsState(if (selected) 6.dp else 0.dp, soft(Motion.SELECT), label = "angkat")
    Box(
        modifier.shadow(lift, shape, ambientColor = Accent.copy(alpha = 0.25f), spotColor = Accent.copy(alpha = 0.25f))
            .choice(selected, onClick, shape, enabled, idle = ChromeColor, outline = ChromeBorder)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
    ) {
        content()
        CheckBadge(selected, Modifier.align(Alignment.TopEnd).padding(6.dp), badge)
    }
}

/** Pilihan berupa teks. [leading] = gambar kecil di depan namanya. */
@Composable
fun Choice(
    label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, note: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Box(modifier, propagateMinConstraints = true) {
        Row(
            Modifier.heightIn(min = 48.dp).choice(selected, onClick, enabled = enabled).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            leading?.invoke()
            Column(horizontalAlignment = if (leading == null) Alignment.CenterHorizontally else Alignment.Start) {
                val fg = if (!enabled) TextDisabled else if (selected) AccentStrong else TextPrimary
                // Dua baris: huruf besar atau tombol sempit tidak memotong labelnya.
                Text(label, color = fg, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = if (leading == null) TextAlign.Center else TextAlign.Start, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopEnd) { CheckBadge(selected, Modifier.offset(4.dp, (-4).dp), 16.dp) }
    }
}

/** Dua sampai empat pilihan singkat dalam satu bilah; penandanya bergeser ke pilihan yang baru. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit, modifier: Modifier = Modifier, height: Dp = 44.dp, icons: List<String>? = null) {
    val tick = rememberTick()
    val index = options.indexOfFirst { it.first == current }
    Box(modifier.width(IntrinsicSize.Max).height(height).clip(Radii.button).background(ChromeRaised).padding(4.dp)) {
        val at by animateFloatAsState(index.coerceAtLeast(0).toFloat(), soft(Motion.SELECT), label = "geser")
        if (index >= 0) Row(Modifier.fillMaxSize()) {
            // Penanda digambar sebagai sel kosong yang bergeser, jadi lebarnya selalu tepat sama dengan pilihannya.
            if (at > 0f) Spacer(Modifier.weight(at.coerceAtLeast(0.0001f)))
            Box(Modifier.weight(1f).fillMaxHeight().shadow(2.dp, Radii.small, ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.2f))
                .background(if (AppTheme.dark) Palette.Neutral700 else ChromeColor, Radii.small).border(1.5.dp, Accent, Radii.small))
            val rest = options.size - 1 - at
            if (rest > 0.0001f) Spacer(Modifier.weight(rest))
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, (v, label) ->
                val on = v == current
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(Radii.small).clickable(role = Role.RadioButton) { if (!on) tick(); onPick(v) }
                        .semantics { selected = on }.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    val fg = if (on) (if (AppTheme.dark) AccentStrong else Accent) else TextSecondary
                    icons?.getOrNull(i)?.let { Icon(ToolIcons.of(it), null, Modifier.size(18.dp), tint = fg) }
                    if (label.isNotEmpty()) Text(label, color = fg, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Titik warna. Yang terpilih diberi cincin dan centang hitam atau putih, jadi terbaca di warna apa pun dan di kedua tema. */
@Composable
fun ColorDot(color: Int, selected: Boolean, modifier: Modifier = Modifier, size: Dp = 32.dp, footprint: Dp = size + 12.dp, label: String = colorName(color), onClick: () -> Unit) {
    val tick = rememberTick()
    val ring by animateDpAsState(if (selected) 2.5.dp else 0.dp, soft(Motion.SELECT), label = "cincin")
    val source = remember { MutableInteractionSource() }
    val c = Color(color)
    Box(
        modifier.size(footprint).pressScale(source, 0.92f).clip(CircleShape)
            .clickable(source, LocalIndication.current, role = Role.RadioButton) { if (!selected) tick(); onClick() }
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        if (ring > 0.dp) Box(Modifier.size(minOf(size + 8.dp, footprint)).border(ring, Accent, CircleShape))
        Box(Modifier.size(size).clip(CircleShape).background(c.compositeOverChecker()).border(1.dp, ControlBorder.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
            if (selected) {
                val ink = if (c.copy(alpha = 1f).luminance() > 0.42f) Color(0xFF16171B) else Color.White
                Canvas(Modifier.size(size * 0.62f)) {
                    val w = this.size.width
                    val p = Path().apply { moveTo(w * 0.18f, w * 0.52f); lineTo(w * 0.42f, w * 0.75f); lineTo(w * 0.84f, w * 0.27f) }
                    drawPath(p, ink, style = Stroke(w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** Warna tembus pandang ditampilkan seperti di atas kertas putih. */
private fun Color.compositeOverChecker(): Color = if (alpha >= 0.99f) this else
    Color(red * alpha + 1f - alpha, green * alpha + 1f - alpha, blue * alpha + 1f - alpha)

// ---------------------------------------------------------------- tombol

enum class ButtonKind { FILL, SOFT, OUTLINE, TEXT, DANGER }

@Composable
fun AppButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.FILL, icon: String? = null,
    enabled: Boolean = true, loading: Boolean = false, height: Dp = 48.dp,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val active = enabled && !loading
    val bg = when {
        !enabled && kind != ButtonKind.TEXT -> ChromeRaised
        kind == ButtonKind.FILL -> AccentFill
        kind == ButtonKind.DANGER -> Danger
        kind == ButtonKind.SOFT -> AccentSelected
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> TextDisabled
        kind == ButtonKind.FILL -> OnAccent
        kind == ButtonKind.DANGER -> if (AppTheme.dark) Palette.Neutral950 else Color.White
        kind == ButtonKind.OUTLINE -> TextPrimary
        else -> AccentStrong
    }
    val line = if (focused) TextPrimary else if (kind == ButtonKind.OUTLINE) ControlBorder else Color.Transparent
    Row(
        modifier.pressScale(source).heightIn(min = height).clip(Radii.button).background(bg).border(if (focused) 2.dp else 1.dp, line, Radii.button)
            .clickable(source, LocalIndication.current, active, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (kind == ButtonKind.TEXT) 12.dp else if (icon != null) 14.dp else 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = fg, strokeWidth = 2.dp)
        else if (icon != null) Icon(ToolIcons.of(icon), null, Modifier.size(20.dp), tint = fg)
        Text(label, color = fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Tombol ikon 48 dp. [label] dibacakan pembaca layar dan muncul sebagai keterangan saat ditahan atau ditunjuk.
 * Keadaan terpilih ditandai latar, warna, dan garis pendek di bawah ikonnya.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconBtn(
    icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean = false,
    tint: Color? = null, size: Dp = 48.dp, iconSize: Dp = 24.dp, badge: Int = 0,
) {
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(6.dp), { PlainTooltip(containerColor = TextPrimary, contentColor = ChromeColor) { Text(label, fontSize = 12.sp) } },
        rememberTooltipState(), modifier) {
        val source = remember { MutableInteractionSource() }
        val hovered by source.collectIsHoveredAsState()
        val focused by source.collectIsFocusedAsState()
        val bg by animateColorAsState(if (selected) AccentSelected else if (hovered) ChromeRaised else Color.Transparent, soft(Motion.SELECT), label = "latar")
        Box(
            Modifier.size(size).pressScale(source, 0.93f).clip(Radii.button).background(bg).border(2.dp, if (focused) Accent else Color.Transparent, Radii.button)
                .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label; this.selected = selected },
            contentAlignment = Alignment.Center,
        ) {
            Icon(ToolIcons.of(icon), null, Modifier.size(iconSize), tint = if (!enabled) TextDisabled else tint ?: if (selected) AccentStrong else TextPrimary)
            if (selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(14.dp, 2.5.dp).background(Accent, CircleShape))
            if (badge > 0) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).heightIn(min = 16.dp).widthIn(min = 16.dp).background(Danger, CircleShape).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                Text(if (badge > 99) "99+" else "$badge", color = if (AppTheme.dark) Palette.Neutral950 else Color.White, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------- isian

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onDone: (() -> Unit)? = null, label: String? = null) {
    val colors = SliderDefaults.colors(activeTrackColor = AccentFill, inactiveTrackColor = ChromeBorder, activeTickColor = OnAccent.copy(alpha = 0.5f), inactiveTickColor = ControlBorder)
    Slider(
        value.coerceIn(range.start, range.endInclusive), onChange, modifier.height(40.dp).then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
        valueRange = range, steps = steps, onValueChangeFinished = onDone, colors = colors,
        thumb = { Box(Modifier.size(22.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape).border(2.5.dp, AccentFill, CircleShape)) },
        track = { SliderDefaults.Track(it, Modifier.height(6.dp), colors = colors, drawStopIndicator = null, thumbTrackGapSize = 0.dp, trackInsideCornerSize = 0.dp) },
    )
}

/** Seluruh kotak isian bisa diketuk untuk mulai mengetik, bukan hanya baris teksnya yang tipis. */
@Composable
internal fun Modifier.focusOnTap(request: FocusRequester): Modifier {
    val keyboard = LocalSoftwareKeyboardController.current
    return pointerInput(request) { detectTapGestures { runCatching { request.requestFocus() }; keyboard?.show() } }
}

/** Kolom cari berbentuk pil. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, focus: Boolean = false, refocus: Int = 0, onSearch: (() -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    if (focus) LaunchedEffect(Unit) { delay(150); runCatching { request.requestFocus() } }
    if (refocus > 0) LaunchedEffect(refocus) { runCatching { request.requestFocus() } }
    val focused by source.collectIsFocusedAsState()
    val line by animateColorAsState(if (focused) Accent else Color.Transparent, soft(Motion.SELECT), label = "garis")
    Row(
        modifier.height(48.dp).clip(Radii.button).background(ChromeRaised).border(1.5.dp, line, Radii.button).focusOnTap(request).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(ToolIcons.of("search"), null, Modifier.size(20.dp), tint = if (focused) Accent else TextSecondary)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = TextSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth().focusRequester(request).semantics { contentDescription = placeholder }, singleLine = true, interactionSource = source,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary), cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSearch?.invoke() }),
            )
        }
        if (value.isNotEmpty()) IconBtn("close", tr("Hapus pencarian"), { onChange("") }, size = 40.dp, iconSize = 18.dp) else Spacer(Modifier.width(8.dp))
    }
}

// ---------------------------------------------------------------- baris pengaturan

/** Kelompok baris pengaturan dalam satu kartu. */
@Composable
fun SettingGroup(title: String?, modifier: Modifier = Modifier, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) Text(title, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(Modifier.fillMaxWidth().clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card), content = content)
        if (note != null) Text(note, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
    }
}

@Composable
fun RowDivider() { Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(ChromeBorder)) }

@Composable
private fun RowScope.RowText(title: String, note: String?, enabled: Boolean) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = if (enabled) TextPrimary else TextDisabled, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        if (note != null) Text(note, color = if (enabled) TextSecondary else TextDisabled, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, note: String? = null, icon: String? = null, enabled: Boolean = true, inset: Dp = 16.dp) {
    val tick = rememberTick()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, enabled = enabled, role = Role.Switch) { tick(); onChange(it) }.padding(horizontal = inset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon?.let { Icon(ToolIcons.of(it), null, Modifier.size(22.dp), tint = if (enabled) TextSecondary else TextDisabled) }
        RowText(title, note, enabled)
        Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = AccentFill, checkedThumbColor = OnAccent, uncheckedTrackColor = ChromeRaised, uncheckedThumbColor = ControlBorder, uncheckedBorderColor = ControlBorder))
    }
}

/** Baris yang membuka sesuatu. [value] = pilihan yang sedang berlaku. */
@Composable
fun LinkRow(title: String, onClick: () -> Unit, note: String? = null, value: String? = null, icon: String? = null, danger: Boolean = false, enabled: Boolean = true, trailing: String? = "next") {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon?.let { Icon(ToolIcons.of(it), null, Modifier.size(22.dp), tint = if (!enabled) TextDisabled else if (danger) Danger else TextSecondary) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (!enabled) TextDisabled else if (danger) Danger else TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            if (note != null) Text(note, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (value != null) Text(value, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        if (trailing != null) Icon(ToolIcons.of(trailing), null, Modifier.size(18.dp), tint = TextSecondary)
    }
}

/** Baris berisi kontrol bebas di bawah judulnya. */
@Composable
fun FieldRow(title: String, note: String? = null, value: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (value != null) Text(value, color = TextSecondary, fontSize = 13.sp)
        }
        content()
        if (note != null) Text(note, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

// ---------------------------------------------------------------- lain-lain

/** Layar atau daftar yang masih kosong, dengan ajakan langkah pertama. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmptyState(icon: String, title: String, body: String, modifier: Modifier = Modifier, actions: (@Composable RowScope.() -> Unit)? = null) {
    Column(modifier.widthIn(max = 420.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(72.dp).background(AccentSelected, CircleShape), contentAlignment = Alignment.Center) { Icon(ToolIcons.of(icon), null, Modifier.size(32.dp), tint = AccentStrong) }
        Spacer(Modifier.height(4.dp))
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        if (actions != null) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

/** Judul bagian dengan tindakan kecil di kanan (mis. "Lihat semua"). */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) AppButton(action, onAction, kind = ButtonKind.TEXT, height = 40.dp)
    }
}

/** Garis kecil di puncak panel bawah: tandanya bisa digeser. */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.padding(vertical = 10.dp).size(36.dp, 4.dp).background(ChromeBorder, CircleShape))
}

/** Garis pendek pemisah di dalam toolbar. */
@Composable
fun ToolDivider(vertical: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.padding(if (vertical) 0.dp else 6.dp, if (vertical) 6.dp else 0.dp).then(if (vertical) Modifier.size(26.dp, 1.dp) else Modifier.size(1.dp, 26.dp)).background(ChromeBorder))
}

/** Pilihan dari daftar panjang: nama di kiri, yang berlaku di kanan, daftarnya terbuka saat diketuk. */
@Composable
fun <T> DropPick(label: String, options: List<Pair<T, String>>, current: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val now = options.firstOrNull { it.first == current }?.second.orEmpty()
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Radii.small).background(ChromeColor).border(1.dp, if (open) Accent else ChromeBorder, Radii.small)
                .clickable(role = Role.DropdownList) { open = true }.semantics(mergeDescendants = true) {}.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(label, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(now, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
        }
        AppMenu(open, { open = false }) {
            options.forEach { (v, name) ->
                val on = v == current
                DropdownMenuItem(
                    text = { Text(name, color = if (on) AccentStrong else TextPrimary, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) },
                    trailingIcon = if (on) ({ Icon(ToolIcons.of("check"), null, Modifier.size(18.dp), tint = Accent) }) else null,
                    onClick = { open = false; onPick(v) }, modifier = Modifier.semantics { selected = on },
                )
            }
        }
    }
}

/** Menu tarik-turun aplikasi. [keepsKeyboard] = papan ketik di layar tetap terbuka, jadi fokusnya tidak diambil. */
@Composable
internal fun AppMenu(open: Boolean, onDismiss: () -> Unit, keepsKeyboard: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val focus = remember { FocusRequester() }
    DropdownMenu(
        open, onDismiss,
        modifier = Modifier.onPreviewKeyEvent { e -> (e.key == Key.Escape && e.type == KeyEventType.KeyUp).also { if (it) onDismiss() } }.focusRequester(focus).focusable(),
        containerColor = if (AppTheme.dark) ChromeRaised else ChromeColor, shape = Radii.button, properties = PopupProperties(focusable = !keepsKeyboard),
        // Bayangan tidak terlihat di tema gelap: tanpa garis ini menunya menyatu dengan panel di belakangnya.
        border = if (AppTheme.dark) BorderStroke(1.dp, ChromeBorder) else null,
    ) {
        // Tanpa fokus di dalamnya, tombol papan ketik fisik tidak sampai ke menu.
        if (!keepsKeyboard) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        content()
    }
}
