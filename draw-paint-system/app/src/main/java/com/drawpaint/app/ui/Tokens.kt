package com.drawpaint.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Palet bersama aplikasi Android dan web (draw-paint-server/resources/views/partials/theme.blade.php):
 * hijau botol dan kuningan, seperti buku kulit dengan judul foil. Ubah aksen dan warna sampul di kedua tempat
 * bersamaan; netral di web sengaja lebih terang.
 */
object Palette {
    /** Kuningan: aksen tema gelap dan foil judul buku. */
    val Brass200 = Color(0xFFE7CF9A)
    val Brass300 = Color(0xFFD3B36F)
    /** Hijau botol: aksen tema terang. */
    val Green550 = Color(0xFF1F4D3C)
    val Green600 = Color(0xFF173B2E)

    /** Tinta di tema gelap: putih gading, tidak menyilaukan. */
    val Ivory = Color(0xFFF1F0E8)
    /** Tinta di tema terang. */
    val Ink = Color(0xFF101713)

    val Neutral50 = Color(0xFFEDF0EB)
    val Neutral100 = Color(0xFFE4E9E2)
    val Neutral200 = Color(0xFFD0D7CE)
    val Neutral300 = Color(0xFFA6AFA6)
    val Neutral400 = Color(0xFF8A948C)
    val Neutral500 = Color(0xFF6F7B72)
    val Neutral600 = Color(0xFF525E56)
    val Neutral700 = Color(0xFF2F3B34)
    val Neutral800 = Color(0xFF1F2A24)
    val Neutral900 = Color(0xFF141C18)
    val Neutral950 = Color(0xFF0B110E)

    val Success300 = Color(0xFF7FC29B)
    val Success700 = Color(0xFF1E6B41)
    val Warning100 = Color(0xFFF6CD8C)
    val Warning200 = Color(0xFFF0AE5B)
    val Warning700 = Color(0xFF85500A)
    val Danger200 = Color(0xFFF2938C)
    val Danger400 = Color(0xFFE85153)
    val Danger500 = Color(0xFFD13438)
    val Danger700 = Color(0xFFA3262B)

    /** Warna sampul kulit; dipilih dari judul buku ([leatherOf]). Sama dengan LEATHER di public/viewer.js. */
    val Leather = listOf(Color(0xFF1F4035), Color(0xFF5A2328), Color(0xFF22304A), Color(0xFF6E4226), Color(0xFF33393B))
}

/** Pilihan tampilan di pengaturan. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Tema yang sedang dipakai. Diatur di MainActivity; token di bawah ikut berubah dan layar digambar ulang sendiri. */
object AppTheme {
    var dark by mutableStateOf(true)
}

private fun pick(dark: Color, light: Color) = if (AppTheme.dark) dark else light

// ---------------------------------------------------------------- token semantik
// Kontras WCAG terhadap ChromeColor / ChromeRaised.
// Tema gelap: teks 15,2 / 13,0, teks sekunder 7,7 / 6,6, aksen 8,6 / 7,4, danger 7,7 / 6,6, success 8,3 / 7,1, warning 9,0 / 7,7.
// Tema terang: teks 18,2 / 14,8, teks sekunder 6,8 / 5,5, aksen 9,6 / 7,8, danger 7,3 / 5,9, success 6,5 / 5,3, warning 6,7 / 5,4.

/** Latar layar di sekitar kertas dan galeri. */
val AppBackground get() = pick(Palette.Neutral950, Palette.Neutral50)
/** Panel, toolbar, dialog. */
val ChromeColor get() = pick(Palette.Neutral900, Color.White)
/** Kartu dan tombol di atas panel. */
val ChromeRaised get() = pick(Palette.Neutral800, Palette.Neutral100)
/** Garis pemisah dekoratif (bukan satu-satunya penanda kontrol). */
val ChromeBorder get() = pick(Palette.Neutral700, Palette.Neutral200)
/** Garis kontrol yang harus terlihat (kolom input, tombol bergaris): 3,9:1 (gelap) dan 4,4:1 (terang) terhadap panel. */
val ControlBorder get() = Palette.Neutral500
val TextPrimary get() = pick(Palette.Ivory, Palette.Ink)
val TextSecondary get() = pick(Palette.Neutral300, Palette.Neutral600)
/** Elemen nonaktif: tidak wajib memenuhi kontras minimum. */
val TextDisabled get() = pick(Palette.Neutral500, Palette.Neutral400)

/** Aksen untuk teks, ikon, garis pilihan. */
val Accent get() = pick(Palette.Brass300, Palette.Green550)
/** Aksen di atas [AccentSelected]. */
val AccentStrong get() = pick(Palette.Brass200, Palette.Green600)
/** Latar item yang sedang dipilih. */
val AccentSelected get() = pick(Palette.Brass300.copy(alpha = 0.20f), Palette.Green550.copy(alpha = 0.14f))
/** Isian tombol utama; teks di atasnya [OnAccent]. */
val AccentFill get() = pick(Palette.Brass300, Palette.Green550)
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
val CanvasSurround get() = pick(Color(0xFF1A211D), Palette.Neutral200)

/** Skema Material 3 dari token di atas, supaya komponen bawaan (tombol, dialog, slider) ikut palet yang sama. */
val DrawPaintColorScheme: ColorScheme
    get() = (if (AppTheme.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = AccentFill,
        onPrimary = OnAccent,
        primaryContainer = pick(Palette.Neutral800, Palette.Neutral100),
        onPrimaryContainer = TextPrimary,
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
        outline = ControlBorder,
        outlineVariant = ChromeBorder,
        error = Danger,
        onError = pick(Palette.Neutral950, Color.White),
    )
