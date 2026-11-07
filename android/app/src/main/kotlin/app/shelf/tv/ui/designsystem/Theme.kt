package app.shelf.tv.ui.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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

// Текст рассчитан на просмотр с расстояния: ничего мельче 14sp.
private val ShelfTypography =
  Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp),
    headlineMedium = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.SemiBold, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
  )

@Composable
fun ShelfTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = ShelfColorScheme, typography = ShelfTypography) {
    // Без этого Text вне Surface берёт тёмный цвет по умолчанию и пропадает на тёмном фоне.
    CompositionLocalProvider(LocalContentColor provides ShelfColors.OnSurface, content = content)
  }
}
