package com.drawpaint.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.drawpaint.app.tr

/**
 * Warna dasar Prima-Notes: netral sejuk dengan satu aksen. Nilai netral dan aksen nila dipakai juga oleh web
 * (draw-paint-server/resources/views/partials/theme.blade.php); ubah di kedua tempat bersamaan.
 *
 * Ini hanya warna aplikasi. Warna kertas ada di data/PaperTemplates.kt, warna tinta dan stabilo di engine/Brush.kt:
 * mengganti tema tidak pernah menyentuh isi catatan.
 */
object Palette {
    val Ink = Color(0xFF191A1E)
    val Snow = Color(0xFFF5F5F7)

    val Neutral50 = Color(0xFFF6F7F9)
    val Neutral100 = Color(0xFFEFF1F5)
    val Neutral200 = Color(0xFFE4E6EC)
    val Neutral300 = Color(0xFFB1B4BF)
    val Neutral400 = Color(0xFF9BA0AC)
    val Neutral500 = Color(0xFF7B8090)
    val Neutral600 = Color(0xFF686D79)
    val Neutral700 = Color(0xFF363840)
    val Neutral800 = Color(0xFF25262D)
    val Neutral900 = Color(0xFF1B1C21)
    val Neutral950 = Color(0xFF101114)

    val Success300 = Color(0xFF63D49C)
    val Success700 = Color(0xFF137C46)
    val Warning300 = Color(0xFFF0B35F)
    val Warning700 = Color(0xFFA94E08)
    val Danger300 = Color(0xFFFF8E98)
    val Danger500 = Color(0xFFE0435A)
    val Danger700 = Color(0xFFC93445)
    val Star300 = Color(0xFFFFCB66)
    val Star600 = Color(0xFFB97A0A)
}

/** Satu nada aksen: [main] teks, ikon, garis pilihan, dan isian; [strong] teks di atas [soft]; [soft] latar pilihan. */
class AccentTone(val main: Color, val strong: Color, val soft: Color)

/** Warna aksen pilihan pengguna. Kontras tiap nada terhadap latarnya minimal 4,5:1 (diuji di PaletteTest). */
enum class AccentChoice(val label: String, val light: AccentTone, val dark: AccentTone) {
    INDIGO(tr("Nila"), AccentTone(Color(0xFF5856D6), Color(0xFF4543B5), Color(0xFFECECFF)), AccentTone(Color(0xFFA6A4FF), Color(0xFFC5C4FF), Color(0xFF302F4B))),
    BLUE(tr("Biru"), AccentTone(Color(0xFF1B68C6), Color(0xFF1656A2), Color(0xFFE3EEFC)), AccentTone(Color(0xFF8DBBFF), Color(0xFFB5D3FF), Color(0xFF22344F))),
    TEAL(tr("Toska"), AccentTone(Color(0xFF0A7873), Color(0xFF086661), Color(0xFFDFF3F1)), AccentTone(Color(0xFF6FD6CD), Color(0xFFA2E8E1), Color(0xFF1D3D3B))),
    GREEN(tr("Hijau"), AccentTone(Color(0xFF2C7738), Color(0xFF24642E), Color(0xFFE4F3E6)), AccentTone(Color(0xFF8FD598), Color(0xFFB6E7BC), Color(0xFF24402A))),
    ROSE(tr("Mawar"), AccentTone(Color(0xFFBE306C), Color(0xFFA0265A), Color(0xFFFCE6EF)), AccentTone(Color(0xFFFF9CC2), Color(0xFFFFC0D9), Color(0xFF4A2636))),
    GRAPHITE(tr("Grafit"), AccentTone(Color(0xFF4A4F5C), Color(0xFF33373F), Color(0xFFE2E5EB)), AccentTone(Color(0xFFC3C7D2), Color(0xFFDEE1E8), Color(0xFF363840))),
}

/** Pilihan tampilan di pengaturan. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Tema yang sedang dipakai. Diatur di MainActivity; token di bawah ikut berubah dan layar digambar ulang sendiri. */
object AppTheme {
    var dark by mutableStateOf(true)
    var accent by mutableStateOf(AccentChoice.INDIGO)
}

private fun pick(dark: Color, light: Color) = if (AppTheme.dark) dark else light
private val tone get() = if (AppTheme.dark) AppTheme.accent.dark else AppTheme.accent.light

// ---------------------------------------------------------------- token semantik

/** Latar layar di belakang panel dan rak buku. */
val AppBackground get() = pick(Palette.Neutral950, Palette.Neutral50)
/** Panel, toolbar, dialog, kartu. */
val ChromeColor get() = pick(Palette.Neutral900, Color.White)
/** Kontrol dan bidang kedua di atas panel. */
val ChromeRaised get() = pick(Palette.Neutral800, Palette.Neutral100)
/** Garis pemisah dekoratif (bukan satu-satunya penanda kontrol). */
val ChromeBorder get() = pick(Palette.Neutral700, Palette.Neutral200)
/** Garis kontrol yang harus terlihat (kolom input, tombol bergaris): minimal 3:1. */
val ControlBorder get() = Palette.Neutral500
val TextPrimary get() = pick(Palette.Snow, Palette.Ink)
val TextSecondary get() = pick(Palette.Neutral300, Palette.Neutral600)
/** Elemen nonaktif: tidak wajib memenuhi kontras minimum. */
val TextDisabled get() = pick(Color(0xFF6C707D), Palette.Neutral400)

/** Aksen untuk teks, ikon, garis pilihan. */
val Accent get() = tone.main
/** Aksen di atas [AccentSelected]. */
val AccentStrong get() = tone.strong
/** Latar item yang sedang dipilih. */
val AccentSelected get() = tone.soft
/** Isian tombol utama; teks di atasnya [OnAccent]. */
val AccentFill get() = tone.main
val OnAccent get() = pick(Color(0xFF15141F), Color.White)

val Success get() = pick(Palette.Success300, Palette.Success700)
val Warning get() = pick(Palette.Warning300, Palette.Warning700)
val Danger get() = pick(Palette.Danger300, Palette.Danger700)
/** Titik merah tanda sedang merekam. */
val RecordingDot get() = Palette.Danger500
val Favorite get() = pick(Palette.Star300, Palette.Star600)

/** Kotak melayang di atas kanvas (toolbar, status sinkron, info). */
val Overlay get() = ChromeColor.copy(alpha = 0.97f)

/** Latar kanvas di sekitar kertas: kertas putih tetap terlihat tepinya di kedua tema. */
val CanvasSurround get() = pick(Color(0xFF15161A), Color(0xFFE7E9EF))

/** Skema Material 3 dari token di atas, supaya komponen bawaan (tombol, dialog, slider) ikut palet yang sama. */
val DrawPaintColorScheme: ColorScheme
    get() = (if (AppTheme.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = AccentFill,
        onPrimary = OnAccent,
        primaryContainer = AccentSelected,
        onPrimaryContainer = AccentStrong,
        secondary = AccentStrong,
        onSecondary = OnAccent,
        // Sisa jalur slider dan chip terpilih; bawaan Material ungu.
        secondaryContainer = ChromeBorder,
        onSecondaryContainer = TextPrimary,
        background = AppBackground,
        onBackground = TextPrimary,
        surface = ChromeColor,
        onSurface = TextPrimary,
        surfaceVariant = ChromeRaised,
        onSurfaceVariant = TextSecondary,
        surfaceContainerLowest = AppBackground,
        surfaceContainerLow = ChromeColor,
        surfaceContainer = ChromeColor,
        surfaceContainerHigh = ChromeColor,
        surfaceContainerHighest = ChromeRaised,
        surfaceTint = Color.Transparent,
        inverseSurface = TextPrimary,
        inverseOnSurface = ChromeColor,
        outline = ControlBorder,
        outlineVariant = ChromeBorder,
        error = Danger,
        onError = pick(Palette.Neutral950, Color.White),
    )
