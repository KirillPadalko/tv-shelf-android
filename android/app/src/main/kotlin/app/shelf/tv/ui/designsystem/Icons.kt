@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api

/** Глаз: контур — не просмотрено, залитый зелёный — просмотрено. */
@Composable
fun EyeIcon(watched: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp) {
  val tint = if (watched) ShelfColors.Success else ShelfColors.OnSurfaceMuted
  Canvas(modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val cy = h / 2f
    val lid = Path().apply {
      moveTo(w * 0.04f, cy)
      quadraticTo(w / 2f, cy - h * 0.78f, w * 0.96f, cy)
      quadraticTo(w / 2f, cy + h * 0.78f, w * 0.04f, cy)
      close()
    }
    if (watched) drawPath(lid, tint, style = Fill) else drawPath(lid, tint, style = Stroke(width = w * 0.09f, cap = StrokeCap.Round))
    drawCircle(
      color = if (watched) ShelfColors.Background else tint,
      radius = w * 0.17f,
      center = Offset(w / 2f, cy),
      style = if (watched) Fill else Stroke(width = w * 0.09f),
    )
  }
}

/** Три вертикальные точки — символ меню действий. */
@Composable
fun MoreIcon(modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = ShelfColors.OnSurface) {
  Canvas(modifier.size(size)) {
    val r = this.size.width * 0.09f
    val x = this.size.width / 2f
    listOf(0.2f, 0.5f, 0.8f).forEach { f -> drawCircle(tint, r, Offset(x, this.size.height * f)) }
  }
}

/** Круглая иконка-кнопка без фона в покое; в фокусе получает рамку и подсветку. */
@Composable
fun ShelfIconButton(
  onClick: () -> Unit,
  description: String,
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  ShelfSurface(
    onClick = onClick,
    modifier = modifier.size(44.dp).semantics { contentDescription = description },
    shape = CircleShape,
    container = ShelfColors.Glass,
    focusedContainer = ShelfColors.GlassFocused,
    focusedScale = 1.08f,
    restBorder = ShelfColors.Hairline,
    glow = false,
  ) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center, content = content)
  }
}

/** Лупа. */
@Composable
fun SearchIcon(modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = ShelfColors.OnSurface) {
  Canvas(modifier.size(size)) {
    val w = this.size.width
    drawCircle(tint, radius = w * 0.3f, center = Offset(w * 0.42f, w * 0.42f), style = Stroke(width = w * 0.1f))
    drawLine(tint, Offset(w * 0.64f, w * 0.64f), Offset(w * 0.9f, w * 0.9f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
  }
}

/** Стрелка «назад». */
@Composable
fun BackIcon(modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = ShelfColors.OnSurface) {
  Canvas(modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.09f
    drawLine(tint, Offset(w * 0.86f, w * 0.5f), Offset(w * 0.16f, w * 0.5f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.16f, w * 0.5f), Offset(w * 0.46f, w * 0.2f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.16f, w * 0.5f), Offset(w * 0.46f, w * 0.8f), strokeWidth = sw, cap = StrokeCap.Round)
  }
}

/** Треугольник «play» для кнопки «Смотреть». */
@Composable
fun PlayIcon(modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = ShelfColors.OnPrimaryContainer) {
  Canvas(modifier.size(size)) {
    val w = this.size.width
    val path = Path().apply {
      moveTo(w * 0.22f, w * 0.12f)
      lineTo(w * 0.88f, w * 0.5f)
      lineTo(w * 0.22f, w * 0.88f)
      close()
    }
    drawPath(path, tint, style = Fill)
  }
}

/** Логотип Shelf: скруглённый квадрат с «play» и слово. */
@Composable
fun ShelfLogo(name: String, modifier: Modifier = Modifier) {
  androidx.compose.foundation.layout.Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.size(32.dp).androidxClip(),
      contentAlignment = Alignment.Center,
    ) {
      PlayIcon(size = 16.dp, tint = ShelfColors.OnAccent)
    }
    androidx.tv.material3.Text(
      name,
      style = androidx.tv.material3.MaterialTheme.typography.headlineSmall,
      color = ShelfColors.OnSurface,
      modifier = Modifier.padding(start = 10.dp),
    )
  }
}

private fun Modifier.androidxClip(): Modifier =
  this.then(
    Modifier.background(ShelfColors.Accent, androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
  )
