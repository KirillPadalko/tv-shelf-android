package app.shelf.tv.ui.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.shelf.tv.R
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

private val ShelfColorScheme =
  darkColorScheme(
    primary = ShelfColors.Accent,
    onPrimary = ShelfColors.OnAccent,
    background = ShelfColors.Background,
    onBackground = ShelfColors.OnSurface,
    surface = ShelfColors.Surface,
    onSurface = ShelfColors.OnSurface,
    surfaceVariant = ShelfColors.SurfaceRaised,
    onSurfaceVariant = ShelfColors.OnSurfaceMuted,
    error = ShelfColors.Danger,
  )

/**
 * Manrope (SIL OFL): современный геометрический гротеск с полной кириллицей. Один вариативный файл
 * на все начертания; вариативные оси поддерживаются с Android 8 (minSdk 26).
 */
@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: Int, style: FontWeight) =
  Font(R.font.manrope, weight = style, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val ShelfFontFamily =
  FontFamily(
    manrope(400, FontWeight.Normal),
    manrope(500, FontWeight.Medium),
    manrope(600, FontWeight.SemiBold),
    manrope(700, FontWeight.Bold),
    manrope(800, FontWeight.ExtraBold),
  )

// Текст рассчитан на просмотр с расстояния: ничего мельче 14sp.
private fun style(size: Int, weight: FontWeight, line: Int, spacing: Double = 0.0) =
  TextStyle(
    fontFamily = ShelfFontFamily,
    fontSize = size.sp,
    fontWeight = weight,
    lineHeight = line.sp,
    letterSpacing = spacing.sp,
  )

private val ShelfTypography =
  Typography(
    displaySmall = style(38, FontWeight.ExtraBold, 44, -0.6),
    headlineMedium = style(29, FontWeight.Bold, 36, -0.4),
    headlineSmall = style(23, FontWeight.Bold, 30, -0.2),
    titleMedium = style(17, FontWeight.SemiBold, 24),
    bodyLarge = style(17, FontWeight.Medium, 26),
    bodyMedium = style(15, FontWeight.Medium, 22),
    labelLarge = style(15, FontWeight.SemiBold, 20, 0.2),
    labelMedium = style(13, FontWeight.SemiBold, 18, 0.2),
  )

@Composable
fun ShelfTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = ShelfColorScheme, typography = ShelfTypography) {
    // Без этого Text вне Surface берёт тёмный цвет по умолчанию и пропадает на тёмном фоне.
    CompositionLocalProvider(LocalContentColor provides ShelfColors.OnSurface, content = content)
  }
}
