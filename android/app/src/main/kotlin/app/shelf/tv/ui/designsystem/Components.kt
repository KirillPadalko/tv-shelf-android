@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.Canvas
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.shelf.tv.ui.requestFocusWhenReady
import coil3.compose.SubcomposeAsyncImage

// ------------------------------------------------------------------- базовая поверхность
/** Фокусируемая поверхность с заметной рамкой и масштабом при фокусе. */
@Composable
fun ShelfSurface(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
  shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(ShelfRadius.Card),
  container: Color = ShelfColors.Surface,
  focusedContainer: Color = ShelfColors.SurfaceRaised,
  focusedScale: Float = ShelfFocus.Scale,
  content: @Composable BoxScope.() -> Unit,
) {
  Surface(
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    shape = ClickableSurfaceDefaults.shape(shape = shape, focusedShape = shape, pressedShape = shape),
    colors =
      ClickableSurfaceDefaults.colors(
        containerColor = container,
        contentColor = ShelfColors.OnSurface,
        focusedContainerColor = focusedContainer,
        focusedContentColor = ShelfColors.OnSurface,
        pressedContainerColor = focusedContainer,
        pressedContentColor = ShelfColors.OnSurface,
      ),
    scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
    border =
      ClickableSurfaceDefaults.border(
        focusedBorder = Border(BorderStroke(ShelfFocus.BorderWidth, ShelfColors.FocusRing), shape = shape)
      ),
    content = content,
  )
}

// ------------------------------------------------------------------------------ кнопки
@Composable
fun ShelfButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  primary: Boolean = false,
  destructive: Boolean = false,
) {
  val container =
    when {
      primary -> ShelfColors.Accent
      destructive -> ShelfColors.Surface
      else -> ShelfColors.Surface
    }
  val focused = if (primary) ShelfColors.Accent else ShelfColors.SurfaceRaised
  ShelfSurface(
    onClick = onClick,
    modifier = modifier.heightIn(min = ShelfSizes.MinTouchTarget),
    shape = RoundedCornerShape(ShelfRadius.Button),
    container = container,
    focusedContainer = focused,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      color =
        when {
          primary -> ShelfColors.OnAccent
          destructive -> ShelfColors.Danger
          else -> ShelfColors.OnSurface
        },
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).align(Alignment.Center),
      maxLines = 1,
    )
  }
}

@Composable
fun ShelfChip(
  text: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  focusedScale: Float = 1.04f,
) {
  ShelfSurface(
    onClick = onClick,
    focusedScale = focusedScale,
    modifier = modifier.heightIn(min = 44.dp),
    shape = RoundedCornerShape(ShelfRadius.Chip),
    container = if (selected) ShelfColors.Accent.copy(alpha = 0.22f) else ShelfColors.Surface,
    focusedContainer = if (selected) ShelfColors.Accent.copy(alpha = 0.35f) else ShelfColors.SurfaceRaised,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = ShelfSpacing.M, vertical = ShelfSpacing.S).align(Alignment.Center),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (selected) {
        Text("✓ ", color = ShelfColors.Accent, style = MaterialTheme.typography.labelMedium)
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) ShelfColors.Accent else ShelfColors.OnSurface,
        maxLines = 1,
      )
    }
  }
}

// ----------------------------------------------------------------------- постер и заглушка
@Composable
fun PosterPlaceholder(title: String, modifier: Modifier = Modifier) {
  Box(
    modifier =
      modifier.background(
        Brush.verticalGradient(listOf(ShelfColors.PosterPlaceholderA, ShelfColors.PosterPlaceholderB))
      ),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(ShelfSpacing.S)) {
      Text(
        text = title.firstOrNull()?.uppercase() ?: "•",
        fontSize = 40.sp,
        color = ShelfColors.Accent.copy(alpha = 0.7f),
      )
      Text(
        text = "нет постера",
        style = MaterialTheme.typography.labelMedium,
        color = ShelfColors.OnSurfaceMuted,
        textAlign = TextAlign.Center,
      )
    }
  }
}

/** Постер по URL; при отсутствии URL или ошибке загрузки показывает заглушку. */
@Composable
fun PosterImage(url: String?, title: String, modifier: Modifier = Modifier) {
  if (url == null) {
    PosterPlaceholder(title, modifier.testTag("poster-placeholder"))
    return
  }
  SubcomposeAsyncImage(
    model = url,
    contentDescription = title,
    contentScale = ContentScale.Crop,
    modifier = modifier,
    loading = { PosterPlaceholder(title, Modifier.fillMaxSize()) },
    error = { PosterPlaceholder(title, Modifier.fillMaxSize().testTag("poster-placeholder")) },
  )
}

// ------------------------------------------------------------------- прогресс и индикаторы
@Composable
fun ShelfProgressBar(progress: Float, modifier: Modifier = Modifier, height: Dp = 6.dp) {
  Box(
    modifier
      .height(height)
      .clip(RoundedCornerShape(height))
      .background(Color.White.copy(alpha = 0.18f))
  ) {
    Box(
      Modifier.fillMaxHeight()
        .fillMaxWidth(progress.coerceIn(0f, 1f))
        .background(ShelfColors.Success)
    )
  }
}

@Composable
fun ShelfSpinner(modifier: Modifier = Modifier, size: Dp = 56.dp) {
  val transition = rememberInfiniteTransition(label = "spinner")
  val angle by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
      label = "angle",
    )
  Canvas(modifier.size(size).semantics { contentDescription = "Загрузка" }) {
    val stroke = Stroke(width = this.size.minDimension / 10f, cap = StrokeCap.Round)
    drawArc(
      color = ShelfColors.Accent,
      startAngle = angle,
      sweepAngle = 100f,
      useCenter = false,
      style = stroke,
    )
  }
}

@Composable
fun DemoBadge(modifier: Modifier = Modifier) {
  Box(
    modifier
      .border(BorderStroke(1.dp, ShelfColors.Accent), RoundedCornerShape(6.dp))
      .padding(horizontal = 8.dp, vertical = 2.dp)
  ) {
    Text("ДЕМО", color = ShelfColors.Accent, style = MaterialTheme.typography.labelMedium)
  }
}

// ------------------------------------------------------------------------ состояния экрана
@Composable
fun LoadingState(message: String = "Загрузка…", modifier: Modifier = Modifier) {
  Column(
    modifier.fillMaxSize(),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    ShelfSpinner()
    Text(
      message,
      color = ShelfColors.OnSurfaceMuted,
      style = MaterialTheme.typography.bodyLarge,
      modifier = Modifier.padding(top = ShelfSpacing.M),
    )
  }
}

@Composable
fun EmptyState(
  title: String,
  subtitle: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  actionFocusRequester: FocusRequester? = null,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier.fillMaxSize().padding(ShelfSpacing.Xl),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(title, style = MaterialTheme.typography.headlineMedium, color = ShelfColors.OnSurface, textAlign = TextAlign.Center)
    Text(
      subtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = ShelfColors.OnSurfaceMuted,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(top = ShelfSpacing.S, bottom = ShelfSpacing.L).widthIn560(),
    )
    if (actionLabel != null && onAction != null) {
      ShelfButton(
        text = actionLabel,
        onClick = onAction,
        primary = true,
        modifier = Modifier.let { if (actionFocusRequester != null) it.focusRequester(actionFocusRequester) else it },
      )
    }
  }
}

private fun Modifier.widthIn560(): Modifier = this.then(Modifier.width(560.dp))

/** Баннер ошибки: не блокирует навигацию, действие «Повторить» достижимо пультом. */
@Composable
fun ErrorBanner(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
  Row(
    modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(ShelfRadius.Card))
      .background(ShelfColors.Danger.copy(alpha = 0.18f))
      .padding(horizontal = ShelfSpacing.M, vertical = ShelfSpacing.S)
      .testTag("error-banner"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      message,
      color = ShelfColors.OnSurface,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.weight(1f),
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
    if (onRetry != null) ShelfButton("Повторить", onRetry, modifier = Modifier.padding(start = ShelfSpacing.M))
  }
}

// ---------------------------------------------------------------------------- диалог
/** Диалог подтверждения. Начальный фокус — на безопасной кнопке «Отмена». */
@Composable
fun ConfirmDialog(
  title: String,
  message: String,
  confirmLabel: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  destructive: Boolean = false,
) {
  val cancelFocus = remember { FocusRequester() }
  Dialog(onDismissRequest = onDismiss) {
    Column(
      Modifier.clip(RoundedCornerShape(ShelfRadius.Card))
        .background(ShelfColors.SurfaceRaised)
        .padding(ShelfSpacing.L)
        .width(520.dp)
        .testTag("confirm-dialog"),
      verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    ) {
      Text(title, style = MaterialTheme.typography.headlineSmall, color = ShelfColors.OnSurface)
      Text(message, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.OnSurfaceMuted)
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
        ShelfButton("Отмена", onDismiss, modifier = Modifier.focusRequester(cancelFocus))
        ShelfButton(confirmLabel, onConfirm, primary = !destructive, destructive = destructive)
      }
    }
  }
  LaunchedEffect(Unit) { cancelFocus.requestFocus() }
}

// ------------------------------------------------------------------------- поле ввода
/**
 * Поле ввода для пульта. В покое это обычная фокусируемая поверхность с текстом: фокус на ней
 * не открывает клавиатуру (на ТВ она закрывает полэкрана). По OK включается режим ввода —
 * появляется настоящее поле и системная клавиатура; Done/Back возвращают в покой.
 */
@Composable
fun ShelfTextField(
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
  modifier: Modifier = Modifier,
  onDone: () -> Unit = {},
) {
  var editing by remember { mutableStateOf(false) }
  val surfaceFocus = remember { FocusRequester() }
  val inputFocus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  var wasEditing by remember { mutableStateOf(false) }

  BackHandler(enabled = editing) { editing = false }
  LaunchedEffect(editing) {
    if (editing) {
      inputFocus.requestFocusWhenReady()
      keyboard?.show()
    } else if (wasEditing) {
      keyboard?.hide()
      surfaceFocus.requestFocusWhenReady()
    }
    wasEditing = editing
  }

  if (!editing) {
    ShelfSurface(
      onClick = { editing = true },
      modifier = modifier.heightIn(min = 56.dp).focusRequester(surfaceFocus),
      container = ShelfColors.Surface,
      focusedScale = 1f, // поле на всю ширину: масштабирование вышло бы за край экрана
    ) {
      Text(
        text = value.ifEmpty { placeholder },
        style = MaterialTheme.typography.bodyLarge,
        color = if (value.isEmpty()) ShelfColors.OnSurfaceMuted else ShelfColors.OnSurface,
        modifier = Modifier.padding(horizontal = ShelfSpacing.M, vertical = ShelfSpacing.M).align(Alignment.CenterStart),
      )
    }
  } else {
    BasicTextField(
      value = value,
      onValueChange = onValueChange,
      singleLine = true,
      textStyle = MaterialTheme.typography.bodyLarge.copy(color = ShelfColors.OnSurface),
      cursorBrush = SolidColor(ShelfColors.Accent),
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
      keyboardActions =
        KeyboardActions(
          onDone = {
            editing = false
            onDone()
          }
        ),
      modifier =
        modifier
          .focusRequester(inputFocus)
          .heightIn(min = 56.dp)
          .clip(RoundedCornerShape(ShelfRadius.Card))
          .background(ShelfColors.SurfaceRaised)
          .border(BorderStroke(ShelfFocus.BorderWidth, ShelfColors.Accent), RoundedCornerShape(ShelfRadius.Card)),
      decorationBox = { inner ->
        Box(Modifier.padding(horizontal = ShelfSpacing.M, vertical = ShelfSpacing.M)) {
          if (value.isEmpty()) {
            Text(placeholder, color = ShelfColors.OnSurfaceMuted, style = MaterialTheme.typography.bodyLarge)
          }
          inner()
        }
      },
    )
  }
}

// -------------------------------------------------------------------- меню действий
data class MenuAction(val label: String, val destructive: Boolean = false, val onSelect: () -> Unit)

/** Контекстное меню (вызывается удержанием OK). Фокус — на первом пункте, Back закрывает. */
@Composable
fun ActionMenuDialog(title: String, actions: List<MenuAction>, onDismiss: () -> Unit) {
  val firstFocus = remember { FocusRequester() }
  Dialog(onDismissRequest = onDismiss) {
    Column(
      Modifier.clip(RoundedCornerShape(ShelfRadius.Card))
        .background(ShelfColors.SurfaceRaised)
        .padding(ShelfSpacing.L)
        .width(420.dp)
        .testTag("action-menu"),
      verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
    ) {
      Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        color = ShelfColors.OnSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      actions.forEachIndexed { index, action ->
        ShelfButton(
          text = action.label,
          onClick = {
            onDismiss()
            action.onSelect()
          },
          destructive = action.destructive,
          modifier = Modifier.fillMaxWidth().let { if (index == 0) it.focusRequester(firstFocus) else it },
        )
      }
    }
  }
  LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
}
