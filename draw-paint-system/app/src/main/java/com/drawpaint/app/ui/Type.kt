package com.drawpaint.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.R

/** Huruf antarmuka: Manrope (SIL OFL 1.1, lisensinya di assets/licenses). Satu berkas untuk semua ketebalan. */
@OptIn(ExperimentalTextApi::class)
val AppFont = FontFamily(
    listOf(400, 500, 600, 700, 800).map { w ->
        Font(R.font.manrope, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

private fun style(size: Int, line: Int, weight: Int, spacing: Float = 0f) =
    TextStyle(fontFamily = AppFont, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

/** Tingkatan teks. Judul besar sedikit dirapatkan; isi memakai jarak huruf bawaan hurufnya. */
val DrawPaintTypography = Typography(
    displaySmall = style(34, 42, 800, -0.6f),
    headlineLarge = style(30, 38, 800, -0.5f),
    headlineMedium = style(26, 34, 700, -0.4f),
    headlineSmall = style(22, 29, 700, -0.3f),
    titleLarge = style(19, 26, 700, -0.2f),
    titleMedium = style(16, 22, 600, -0.1f),
    titleSmall = style(14, 20, 600),
    bodyLarge = style(15, 22, 400),
    bodyMedium = style(14, 20, 400),
    bodySmall = style(12, 17, 400),
    labelLarge = style(14, 20, 600),
    labelMedium = style(12, 16, 600),
    labelSmall = style(11, 15, 500),
)

/** Sudut membulat. */
object Radii {
    val small = RoundedCornerShape(10.dp)
    val button = RoundedCornerShape(14.dp)
    val card = RoundedCornerShape(18.dp)
    val dialog = RoundedCornerShape(24.dp)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val pill = RoundedCornerShape(percent = 50)
}

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = Radii.small, medium = Radii.button, large = Radii.card, extraLarge = Radii.dialog,
)
