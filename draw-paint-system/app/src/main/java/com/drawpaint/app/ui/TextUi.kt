package com.drawpaint.app.ui

import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.drawpaint.app.I18n
import com.drawpaint.app.data.FontChoice
import com.drawpaint.app.data.FontSource
import com.drawpaint.app.data.Fonts
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import android.graphics.RectF
import android.os.SystemClock

/** Matriks px kotak teks -> px kanvas di layar. */
private fun screenMatrix(engine: PaintEngine, t: TextEditing): Matrix {
    val m = ObjectMath.matrix(t.quad, t.thing.width, t.thing.height)
    return Matrix().apply { setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f)); postConcat(engine.viewTransform()) }
}

/** Kotak teks yang sedang diketik, bingkainya, dan pegangannya, di atas kanvas. [reserve] = tinggi bar di atas papan ketik. */
@Composable
internal fun TextOverlay(editing: TextEditing, engine: PaintEngine, reserve: Dp, topReserve: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var view by remember { mutableIntStateOf(0) }
    DisposableEffect(engine, editing) {
        val stop = engine.watchView { view++; editing.field?.place(screenMatrix(engine, editing)) }
        onDispose { stop() }
    }
    val fonts by Fonts.get(LocalContext.current).state.collectAsState()
    LaunchedEffect(fonts) { editing.refit() }

    // Kursor selalu terlihat di atas papan ketik. Halamannya kembali ke tempat semula begitu selesai, kecuali sudah digeser sendiri.
    val ime = WindowInsets.ime.getBottom(density)
    val window = LocalView.current
    /** Tepi atas dan bawah kanvas di jendela; tepi atasnya turun kalau ada baris tab. */
    var top by remember { mutableIntStateOf(0) }
    var bottom by remember { mutableIntStateOf(0) }
    LaunchedEffect(editing, editing.caret, ime, top, bottom) {
        val c = editing.caret ?: return@LaunchedEffect
        if (bottom == 0) return@LaunchedEffect
        val r = RectF(c)
        screenMatrix(engine, editing).mapRect(r)
        val floor = minOf(bottom, window.rootView.height - ime) - top - with(density) { (reserve + 20.dp).toPx() }
        val ceiling = with(density) { (topReserve + 12.dp).toPx() }
        val dy = when {
            r.bottom > floor -> floor - r.bottom
            r.top < ceiling && r.bottom + (ceiling - r.top) <= floor -> ceiling - r.top
            else -> 0f
        }
        if (kotlin.math.abs(dy) > 1f) engine.raise(dy)
    }
    DisposableEffect(editing) { onDispose { engine.lower() } }

    Box(modifier.onGloballyPositioned { it.boundsInWindow().let { b -> top = b.top.roundToInt(); bottom = b.bottom.roundToInt() } }) {
        AndroidView({ ctx ->
            TextStage(ctx).also { stage ->
                val f = PageField(ctx, editing)
                editing.field = f
                stage.addView(f)
                f.place(screenMatrix(engine, editing))
            }
        }, Modifier.fillMaxSize(), onRelease = { if (editing.field?.parent === it) editing.field = null })

        val m = remember(view, editing.thing, editing.quad) { screenMatrix(engine, editing) }
        LaunchedEffect(m) { editing.field?.place(m) }
        val w = editing.thing.width; val h = editing.thing.height
        val gap = with(density) { 7.dp.toPx() } / Matrix().let { FloatArray(9).also(m::getValues) }.let { kotlin.math.hypot(it[0], it[3]) }.coerceAtLeast(1e-3f)
        val p = floatArrayOf(-gap, -gap, w + gap, -gap, w + gap, h + gap, -gap, h + gap, w + gap, h / 2, w / 2, -gap).also(m::mapPoints)
        val line = Accent
        val cell = editing.cellQuad
        if (cell != null) {
            val c = cell.copyOf().also(engine.viewTransform()::mapPoints)
            Canvas(Modifier.fillMaxSize()) {
                drawPath(Path().apply { moveTo(c[0], c[1]); lineTo(c[2], c[3]); lineTo(c[4], c[5]); lineTo(c[6], c[7]); close() }, line, style = Stroke(2.dp.toPx()))
            }
        }
        if (editing.inShape) return@Box
        Canvas(Modifier.fillMaxSize()) {
            drawPath(Path().apply { moveTo(p[0], p[1]); lineTo(p[2], p[3]); lineTo(p[4], p[5]); lineTo(p[6], p[7]); close() }, line, style = Stroke(1.5.dp.toPx()))
        }
        // Geser kotak, atau ubah lebarnya. Jaraknya dihitung dalam ukuran kertas supaya mengikuti jari di semua zoom.
        fun toPage(d: Offset): FloatArray = floatArrayOf(d.x, d.y).also { v -> Matrix().apply { engine.viewTransform().invert(this) }.mapVectors(v) }
        // Pojok atasnya tertutup bar: pegangannya pindah ke pojok bawah.
        val low = p[1] < with(density) { (topReserve + 28.dp).toPx() }
        Grip("move", tr("Geser kotak teks"), if (low) Offset(p[6], p[7]) else Offset(p[0], p[1]), Offset(-10f, if (low) 10f else -10f), { editing.beginDrag() }) { d -> toPage(d).let { editing.move(it[0], it[1]) } }
        val start = remember { floatArrayOf(0f) }
        Grip(null, tr("Ubah lebar kotak teks"), Offset(p[8], p[9]), Offset.Zero, { editing.beginDrag(); start[0] = editing.thing.width }) { d ->
            val v = floatArrayOf(d.x, d.y).also { v -> Matrix().apply { screenMatrix(engine, editing).invert(this) }.mapVectors(v) }
            start[0] += v[0]
            editing.width(start[0])
        }
    }
}

/** Pegangan bulat berpusat di [at] (px kanvas); [icon] null = titik kecil. */
@Composable
private fun Grip(icon: String?, label: String, at: Offset, shift: Offset, onStart: () -> Unit, onDrag: (Offset) -> Unit) {
    val size = 44.dp
    val drag by rememberUpdatedState(onDrag); val begin by rememberUpdatedState(onStart)
    val half = with(LocalDensity.current) { size.toPx() / 2 }
    val d = LocalDensity.current.density
    Box(
        Modifier.offset { IntOffset((at.x + shift.x * d - half).roundToInt(), (at.y + shift.y * d - half).roundToInt()) }.size(size)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectDragGestures(onDragStart = { begin() }) { change, by -> change.consume(); drag(by) } },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Box(Modifier.size(28.dp).background(AccentFill, CircleShape), contentAlignment = Alignment.Center) { Icon(ToolIcons.of(icon), null, Modifier.size(17.dp), tint = OnAccent) }
        else Box(Modifier.size(8.dp, 26.dp).background(ChromeColor, CircleShape).border(2.dp, Accent, CircleShape))
    }
}

/** Menu kecil yang tidak merebut papan ketik dari halaman. */
@Composable
private fun TextMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) =
    AppMenu(open, onDismiss, keepsKeyboard = true) { content() }

private val SIZES = listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 32, 40, 48, 64, 80, 96)
private val SPACINGS = listOf(1f, 1.15f, 1.5f, 2f)
/** Warna latar kotak dan stabilo huruf: lembut supaya tulisannya tetap terbaca. */
private val SOFT_FILLS = listOf(0xFFFFF3B0, 0xFFFFD9C7, 0xFFFAD1E0, 0xFFE4DAFF, 0xFFD3E6FF, 0xFFCFF0E1, 0xFFE8ECEF).map { it.toInt() }

/** Gaya teks di sebelah bar alat. [editing] null = belum ada kotak yang disunting; pilihannya berlaku untuk kotak berikutnya. */
@Composable
internal fun TextOptions(
    editing: TextEditing?, font: String, points: Float, color: Int, colors: List<Int>,
    onFont: () -> Unit, onPoints: (Float) -> Unit, onColor: (Int) -> Unit, onPalette: () -> Unit, onDone: (() -> Unit)?,
) {
    val fonts = Fonts.get(LocalContext.current)
    var menu by remember { mutableStateOf<String?>(null) }
    // Ketukan di luar menu sudah menutupnya; kalau jatuhnya di tombolnya sendiri, jangan langsung dibuka lagi.
    val last = remember { arrayOf<Pair<String?, Long>>(null to 0L) }
    val close = { last[0] = menu to SystemClock.uptimeMillis(); menu = null }
    fun toggle(id: String) {
        val (was, at) = last[0]
        menu = if (menu == id || was == id && SystemClock.uptimeMillis() - at < 400) null else id
        last[0] = null to 0L
    }

    editing?.table?.let { table ->
        Box {
            IconAction("table", tr("Baris dan kolom"), selected = menu == "table") { toggle("table") }
            TextMenu(menu == "table", close) { TableMenu(editing, table, close) }
        }
        IconAction("next", tr("Sel berikutnya")) { editing.step(1) }
        ToolDivider(false)
    }
    Label(fonts.label(font), tr("Huruf: %1\$s", fonts.label(font)), Modifier.width(100.dp), onFont)
    Box {
        val shown = if (points == points.roundToInt().toFloat()) points.roundToInt().toString() else String.format(I18n.locale, "%.1f", points)
        Label(shown, tr("Ukuran huruf %1\$s", shown), Modifier.width(56.dp)) { toggle("size") }
        TextMenu(menu == "size", close) {
            Column {
                SIZES.chunked(5).forEach { row ->
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        row.forEach { s -> Box(Modifier.size(48.dp, 44.dp).padding(2.dp).choice(s.toFloat() == points, { onPoints(s.toFloat()); close() }, Radii.small, true), contentAlignment = Alignment.Center) {
                            Text("$s", color = if (s.toFloat() == points) AccentStrong else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        } }
                    }
                }
            }
        }
    }
    Box {
        ColorDot(color, false, size = 26.dp, footprint = 44.dp, label = tr("Warna huruf")) { toggle("color") }
        TextMenu(menu == "color", close) { RecolorMenu(colors, color, { onColor(it); close() }) { close(); onPalette() } }
    }
    if (editing == null) {
        ToolDivider(false)
        OptionHint(tr("Ketuk halaman untuk mulai mengetik"))
        return
    }
    ToolDivider(false)
    IconAction("bold", tr("Tebal"), selected = editing.on { it.bold }) { val on = editing.on { it.bold }; editing.restyle { it.copy(bold = !on) } }
    IconAction("italic", tr("Miring"), selected = editing.on { it.italic }) { val on = editing.on { it.italic }; editing.restyle { it.copy(italic = !on) } }
    IconAction("underline", tr("Garis bawah"), selected = editing.on { it.underline }) { val on = editing.on { it.underline }; editing.restyle { it.copy(underline = !on) } }
    Box {
        val marker = editing.style.marker
        IconAction("highlighter", tr("Stabilo huruf"), selected = marker != null) { toggle("marker") }
        TextMenu(menu == "marker", close) { SoftColors(marker) { c -> editing.restyle { it.copy(marker = c) }; close() } }
    }
    ToolDivider(false)
    Box {
        val para = editing.para
        val icon = when (para.list) { ListKind.NONE, ListKind.BULLET -> "bullets"; ListKind.NUMBER -> "numbers"; else -> "checklist" }
        IconAction(icon, tr("Daftar"), selected = para.list != ListKind.NONE) { toggle("list") }
        TextMenu(menu == "list", close) {
            IconMenuItems(listOf(
                ShelfOption("bullets", tr("Daftar butir"), selected = para.list == ListKind.BULLET) { editing.list(ListKind.BULLET) },
                ShelfOption("numbers", tr("Daftar bernomor"), selected = para.list == ListKind.NUMBER) { editing.list(ListKind.NUMBER) },
                ShelfOption("checklist", tr("Daftar centang"), selected = para.list.checkable, note = tr("Ketuk kotaknya untuk mencentang")) { editing.list(ListKind.CHECK) },
                ShelfOption("indent", tr("Lebih menjorok"), stay = true) { editing.indent(1) },
                ShelfOption("outdent", tr("Kurangi jorokan"), stay = true) { editing.indent(-1) },
            ), close)
        }
    }
    Box {
        val side = editing.para.side
        IconAction(sideIcon(side), tr("Perataan"), selected = false) { toggle("side") }
        TextMenu(menu == "side", close) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextSide.entries.forEach { s -> IconAction(sideIcon(s), sideName(s), selected = s == side) { editing.side(s); close() } }
            }
        }
    }
    Box {
        IconAction("dots", tr("Pilihan teks lain")) { toggle("more") }
        TextMenu(menu == "more", close) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Di dalam bentuk, latarnya adalah isi bentuk itu.
                if (!editing.inShape) {
                    Text(tr("Latar kotak"), color = TextSecondary, fontSize = 12.sp)
                    SoftColors(editing.spec.fill.takeIf { it != 0 }) { editing.fill(it ?: 0) }
                }
                Text(tr("Jarak baris"), color = TextSecondary, fontSize = 12.sp)
                Row { SPACINGS.forEach { v -> MiniChoice(String.format(I18n.locale, if (v == 1.15f) "%.2f" else "%.1f", v), v == editing.spec.spacing) { editing.spacing(v) } } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiniChoice(tr("Coret"), editing.on { it.strike }, "strike") { val on = editing.on { it.strike }; editing.restyle { it.copy(strike = !on) } }
                }
            }
        }
    }
    if (onDone != null) IconAction("check", tr("Selesai"), tint = Accent, onClick = onDone)
}

private fun sideIcon(s: TextSide) = when (s) { TextSide.START -> "align_start"; TextSide.CENTER -> "align_center"; TextSide.END -> "align_end" }
private fun sideName(s: TextSide) = when (s) { TextSide.START -> tr("Rata kiri"); TextSide.CENTER -> tr("Rata tengah"); TextSide.END -> tr("Rata kanan") }

@Composable
private fun SoftColors(now: Int?, onPick: (Int?) -> Unit) = Row(Modifier.padding(horizontal = 8.dp)) {
    IconAction("close", tr("Tanpa warna"), selected = now == null) { onPick(null) }
    SOFT_FILLS.forEach { c -> ColorDot(c, c == now, size = 28.dp, footprint = 40.dp) { onPick(c) } }
}

@Composable
private fun Label(text: String, about: String, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.height(40.dp).clip(Radii.small).border(1.dp, ChromeBorder, Radii.small).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }.padding(start = 10.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Icon(ToolIcons.of("down"), null, Modifier.size(15.dp), tint = TextSecondary)
}

/** Pilih huruf; tiap nama ditulis dengan hurufnya sendiri. */
@Composable
internal fun FontSheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val fonts = Fonts.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    val state by fonts.state.collectAsState()
    val failed by fonts.failed.collectAsState()
    var query by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val f = withContext(Dispatchers.IO) { fonts.import(uri) }
            if (f == null) wrong = true else onPick(f.id)
        }
    }
    fun pick(id: String) {
        if (fonts.has(id)) return onPick(id)
        loading = id
        scope.launch {
            val ok = withContext(Dispatchers.IO) { fonts.await(id) }
            if (loading != id) return@launch
            loading = null
            if (ok) onPick(id)
        }
    }
    val mine = remember(state) { fonts.imported() }
    val q = query.trim()
    fun match(f: FontChoice) = q.isEmpty() || f.label.contains(q, true) || f.note?.contains(q, true) == true
    AppSheet(tr("Pilih huruf"), onDismiss, scroll = false) {
        SearchField(query, { query = it.take(60) }, tr("Cari, misalnya Times atau Poppins"), Modifier.fillMaxWidth().padding(bottom = 8.dp))
        if (wrong) Text(tr("Berkas itu bukan huruf .ttf atau .otf"), color = Danger, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        LazyColumn(Modifier.heightIn(max = 440.dp)) {
            val groups = listOf(tr("Punyamu") to mine.filter(::match), tr("Bawaan perangkat") to fonts.system.filter(::match), "Google Fonts" to Fonts.GOOGLE.filter(::match))
            groups.forEach { (title, list) ->
                if (list.isEmpty()) return@forEach
                item(title) { Text(title, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)) }
                items(list, { it.id }) { f -> FontRow(f, f.id == current, loading == f.id, f.id in failed, fonts.has(f.id), state) { pick(f.id) } }
            }
            // Google Fonts punya ribuan huruf lain: namanya boleh diketik langsung.
            if (q.length >= 3 && groups.flatMap { it.second }.none { it.label.equals(q, true) }) item("lain") {
                val id = "google:$q"
                FontRow(FontChoice(id, q, FontSource.GOOGLE, tr("Coba unduh dari Google Fonts")), false, loading == id, id in failed, false, state) { pick(id) }
            }
        }
        AppButton(tr("Tambah berkas huruf"), { wrong = false; importer.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().padding(top = 10.dp), ButtonKind.OUTLINE, "add")
    }
}

@Composable
private fun FontRow(f: FontChoice, selected: Boolean, loading: Boolean, failed: Boolean, here: Boolean, state: Int, onClick: () -> Unit) {
    val face = remember(f.id, here, state) { if (here) FontFamily(TextArt.typeface(f.id)) else null }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(Radii.small).background(if (selected) AccentSelected else Color.Transparent).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }.heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(f.label, color = if (selected) AccentStrong else TextPrimary, fontSize = 17.sp, fontFamily = face, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val about = when {
                loading -> tr("Mengunduh…")
                failed -> tr("Belum bisa diunduh. Periksa internet, lalu ketuk lagi.")
                f.source == FontSource.GOOGLE && f.note != null && Fonts.GOOGLE.any { it.id == f.id } -> tr("Seperti %1\$s", f.note)
                else -> f.note
            }
            if (about != null) Text(about, color = if (failed && !loading) Danger else TextSecondary, fontSize = 12.sp)
        }
        when {
            loading -> CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
            selected -> Icon(ToolIcons.of("check"), null, Modifier.size(20.dp), tint = Accent)
            !here -> Icon(ToolIcons.of("import"), tr("Perlu diunduh"), Modifier.size(18.dp), tint = TextSecondary)
        }
    }
}
