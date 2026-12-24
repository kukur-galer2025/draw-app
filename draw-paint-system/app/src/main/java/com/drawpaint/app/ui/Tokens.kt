package com.drawpaint.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Palet bersama aplikasi Android dan web (draw-paint-server/resources/views/layout.blade.php).
 * Dibuat dengan UI Color Palette: preset Tailwind, OKLCH, sumber primary #4F46E5, neutral #6E6E78,
 * success #1F9D55, warning #F59E0B, danger #E5484D. Ubah warna di sini dan di layout web bersamaan.
 */
object Palette {
    val Primary200 = Color(0xFF9FACFF)
    val Primary300 = Color(0xFF8790FF)
    val Primary500 = Color(0xFF5B58F4)
    /** Warna sumber; aksen tema terang. */
    val Primary550 = Color(0xFF4F46E5)
    val Primary600 = Color(0xFF483DD7)

    val Neutral50 = Color(0xFFF1F1F9)
    val Neutral100 = Color(0xFFE9E9F2)
    val Neutral200 = Color(0xFFD6D6E0)
    val Neutral300 = Color(0xFFA3A3AD)
    val Neutral400 = Color(0xFF8B8B95)
    val Neutral500 = Color(0xFF73737D)
    val Neutral600 = Color(0xFF5D5D66)
    val Neutral700 = Color(0xFF47474F)
    val Neutral800 = Color(0xFF32323A)
    val Neutral900 = Color(0xFF1F1E25)
    val Neutral950 = Color(0xFF0D0D12)

    val Success300 = Color(0xFF55BD78)
    val Success700 = Color(0xFF007330)
    val Warning100 = Color(0xFFFFC76D)
    val Warning200 = Color(0xFFF9AB45)
    val Warning700 = Color(0xFF8A4B00)
    val Danger200 = Color(0xFFFF8C89)
    val Danger400 = Color(0xFFE85153)
    val Danger500 = Color(0xFFD13438)
    val Danger700 = Color(0xFFAF0B24)
}

/** Pilihan tampilan di pengaturan. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Tema yang sedang dipakai. Diatur di MainActivity; token di bawah ikut berubah dan layar digambar ulang sendiri. */
object AppTheme {
    var dark by mutableStateOf(true)
}

private fun pick(dark: Color, light: Color) = if (AppTheme.dark) dark else light

// ---------------------------------------------------------------- token semantik
// Kontras WCAG tema gelap terhadap ChromeColor: teks 14,7:1, teks sekunder 6,6:1, aksen 5,9:1, danger 7,4:1,
// success 7,0:1, warning 8,6:1. Terhadap ChromeRaised: teks sekunder 5,1:1, aksen 4,5:1.
// Tema terang terhadap ChromeColor / ChromeRaised: teks 19,4 / 16,1, teks sekunder 6,5 / 5,4, aksen 6,3 / 5,2,
// danger 7,3 / 6,0, success 6,0 / 5,0, warning 6,8 / 5,6.

/** Latar layar di sekitar kertas dan galeri. */
val AppBackground get() = pick(Palette.Neutral950, Palette.Neutral50)
/** Panel, toolbar, dialog. */
val ChromeColor get() = pick(Palette.Neutral900, Color.White)
/** Kartu dan tombol di atas panel. */
val ChromeRaised get() = pick(Palette.Neutral800, Palette.Neutral100)
/** Garis pemisah dekoratif (bukan satu-satunya penanda kontrol). */
val ChromeBorder get() = pick(Palette.Neutral700, Palette.Neutral200)
/** Garis kontrol yang harus terlihat (kolom input, tombol bergaris): 3,5:1 (gelap) dan 4,7:1 (terang) terhadap panel. */
val ControlBorder get() = Palette.Neutral500
val TextPrimary get() = pick(Palette.Neutral50, Palette.Neutral950)
val TextSecondary get() = pick(Palette.Neutral300, Palette.Neutral600)
/** Elemen nonaktif: tidak wajib memenuhi kontras minimum. */
val TextDisabled get() = pick(Palette.Neutral500, Palette.Neutral400)

/** Aksen untuk teks, ikon, garis pilihan. */
val Accent get() = pick(Palette.Primary300, Palette.Primary550)
/** Aksen di atas [AccentSelected]. */
val AccentStrong get() = pick(Palette.Primary200, Palette.Primary600)
/** Latar item yang sedang dipilih. */
val AccentSelected get() = pick(Palette.Primary300.copy(alpha = 0.28f), Palette.Primary550.copy(alpha = 0.14f))
/** Isian tombol utama; teks di atasnya [OnAccent]. */
val AccentFill get() = pick(Palette.Primary300, Palette.Primary550)
val OnAccent get() = pick(Palette.Neutral950, Color.White)

val Success get() = pick(Palette.Success300, Palette.Success700)
val Warning get() = pick(Palette.Warning200, Palette.Warning700)
val Danger get() = pick(Palette.Danger200, Palette.Danger700)
/** Titik merah tanda sedang merekam. */
val RecordingDot get() = pick(Palette.Danger400, Palette.Danger500)
val Favorite get() = pick(Palette.Warning100, Palette.Warning700)

/** Kotak melayang di atas kanvas (status sinkron, info). */
val Overlay get() = pick(Palette.Neutral900, Color.White).copy(alpha = 0.92f)

/** Latar kanvas di sekitar kertas: kertas putih tetap terlihat tepinya di kedua tema. */
val CanvasSurround get() = pick(Color(0xFF1F1F22), Palette.Neutral200)

/** Skema Material 3 dari token di atas, supaya komponen bawaan (tombol, dialog, slider) ikut palet yang sama. */
val DrawPaintColorScheme: ColorScheme
    get() = (if (AppTheme.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = AccentFill,
        onPrimary = OnAccent,
        primaryContainer = pick(Palette.Primary600, Palette.Neutral100),
        onPrimaryContainer = TextPrimary,
        secondary = AccentStrong,
        onSecondary = OnAccent,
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
        outline = ControlBorder,
        outlineVariant = ChromeBorder,
        error = Danger,
        onError = pick(Palette.Neutral950, Color.White),
    )
