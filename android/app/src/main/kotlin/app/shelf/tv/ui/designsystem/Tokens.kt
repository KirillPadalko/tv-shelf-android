package app.shelf.tv.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Единые дизайн-токены. Размеры рассчитаны на ТВ 1080p (≈1280×720 dp). */
object ShelfColors {
  val Background = Color(0xFF0B0D12)
  val Surface = Color(0xFF151922)
  val SurfaceRaised = Color(0xFF1E2430)
  val OnSurface = Color(0xFFEDEFF4)
  val OnSurfaceMuted = Color(0xFF9AA3B2)
  val Accent = Color(0xFFE8B84A)
  val OnAccent = Color(0xFF1A1405)
  val FocusRing = Color(0xFFFFFFFF)
  val Success = Color(0xFF5BC27A)
  val Danger = Color(0xFFE5646A)
  val Scrim = Color(0xCC000000)
  val PosterPlaceholderA = Color(0xFF2A3142)
  val PosterPlaceholderB = Color(0xFF171B26)
}

object ShelfSpacing {
  val Xs = 4.dp
  val S = 8.dp
  val M = 16.dp
  val L = 24.dp
  val Xl = 32.dp

  // Безопасные поля телевизора (overscan): текст не должен прилипать к краю экрана.
  val ScreenHorizontal = 48.dp
  val ScreenVertical = 28.dp
}

object ShelfRadius {
  val Card = 12.dp
  val Chip = 10.dp
  val Button = 10.dp
}

object ShelfSizes {
  val PosterWidth = 128.dp
  val PosterHeight = 192.dp // 2:3
  val CollectionCardWidth = 264.dp
  val CollectionCardHeight = 149.dp // 16:9
  val DetailPosterWidth = 220.dp
  val DetailPosterHeight = 330.dp
  val MinTouchTarget = 48.dp // минимальная высота интерактивного элемента
}

object ShelfFocus {
  const val Scale = 1.06f
  val BorderWidth = 3.dp
}
