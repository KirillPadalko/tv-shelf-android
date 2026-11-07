package app.shelf.tv.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Единые дизайн-токены. Размеры рассчитаны на ТВ 1080p (≈1280×720 dp). */
object ShelfColors {
  // Тёмная палитра: почти чёрный с синевой; единственный акцент — лавандовый.
  val Background = Color(0xFF090A11)
  val Surface = Color(0xFF14161F)
  val SurfaceRaised = Color(0xFF1E2130)
  val OnSurface = Color(0xFFF4F4FA)
  val OnSurfaceMuted = Color(0xFF9CA0B5)
  val Accent = Color(0xFFA394FF)
  val OnAccent = Color(0xFF14102E)
  val PrimaryContainer = Color(0xFFF6F4FF) // главная кнопка — почти белая «таблетка»
  val Hairline = Color(0x24FFFFFF) // тонкая кромка в покое (14% белого)
  val Glass = Color(0x14FFFFFF) // «стекло»: заливка вторичных кнопок (8%)
  val GlassFocused = Color(0x2EFFFFFF) // она же в фокусе (18%)
  val OnPrimaryContainer = Color(0xFF17132F)
  val FocusRing = Color(0xFFFFFFFF)
  val Success = Accent // «просмотрено» тоже акцентом: второго цвета нет
  val Danger = Color(0xFFFF7A86)
  val Scrim = Color(0xCC000000)
  val GlowPurple = Color(0xFF5B3FD6)
  val GlowBlue = Color(0xFF1E3A8A)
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
  val Card = 16.dp
  val Chip = 22.dp
  val Button = 28.dp
}

object ShelfSizes {
  val PosterWidth = 152.dp
  val PosterHeight = 228.dp // 2:3
  val CollectionCardWidth = 196.dp // портретные карточки главной: 4–5 в видимой области
  val CollectionCardHeight = 268.dp
  val DetailPosterWidth = 220.dp
  val DetailPosterHeight = 330.dp
  val MinTouchTarget = 48.dp // минимальная высота интерактивного элемента
}

object ShelfFocus {
  const val Scale = 1.04f
  val BorderWidth = 2.dp
  val HairlineWidth = 1.dp // тонкая кромка «стеклянных» кнопок в покое
}
