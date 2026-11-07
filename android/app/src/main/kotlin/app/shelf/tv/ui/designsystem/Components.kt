@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.tv.material3.Glow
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
  glow: Boolean = true,
  restBorder: Color? = null,
  interactionSource: MutableInteractionSource? = null,
  content: @Composable BoxScope.() -> Unit,
) {
  Surface(
    onClick = onClick,
    onLongClick = onLongClick,
    interactionSource = interactionSource,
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
        border =
          if (restBorder != null) Border(BorderStroke(ShelfFocus.HairlineWidth, restBorder), shape = shape)
          else Border.None,
        focusedBorder =
          Border(BorderStroke(ShelfFocus.BorderWidth, ShelfColors.FocusRing.copy(alpha = 0.9f)), shape = shape)
      ),
    // Мягкое свечение вокруг активного элемента.
    glow =
      ClickableSurfaceDefaults.glow(
        focusedGlow = if (glow) Glow(ShelfColors.Accent.copy(alpha = 0.35f), 16.dp) else Glow.None
      ),
    content = content,
  )
}

// ------------------------------------------------------------------------------ кнопки
/**
 * Кнопка. Главная — почти белая «таблетка» с тёмным текстом; остальные — «стекло»: прозрачная
 * заливка и тонкая кромка, в фокусе светлеют и получают рамку. Ничего тяжёлого и цветного.
 */
@Composable
fun ShelfButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  primary: Boolean = false,
  destructive: Boolean = false,
  leading: (@Composable () -> Unit)? = null,
) {
  ShelfSurface(
    onClick = onClick,
    modifier = modifier.heightIn(min = 52.dp),
    shape = RoundedCornerShape(ShelfRadius.Button),
    container = if (primary) ShelfColors.PrimaryContainer else ShelfColors.Glass,
    focusedContainer = if (primary) Color.White else ShelfColors.GlassFocused,
    focusedScale = 1.03f,
    restBorder = if (primary) null else ShelfColors.Hairline,
  ) {
    Row(
      Modifier.padding(horizontal = 28.dp, vertical = 14.dp).align(Alignment.Center),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      leading?.invoke()
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color =
          when {
            primary -> ShelfColors.OnPrimaryContainer
            destructive -> ShelfColors.Danger
            else -> ShelfColors.OnSurface
          },
        maxLines = 1,
      )
    }
  }
}

/** Тег/переключатель: контурная «таблетка»; выбранный — с акцентной кромкой и лёгкой заливкой. */
@Composable
fun ShelfChip(
  text: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  focusedScale: Float = 1.03f,
) {
  ShelfSurface(
    onClick = onClick,
    focusedScale = focusedScale,
    modifier = modifier.heightIn(min = 44.dp),
    shape = RoundedCornerShape(ShelfRadius.Chip),
    container = if (selected) ShelfColors.Accent.copy(alpha = 0.16f) else Color.Transparent,
    focusedContainer = if (selected) ShelfColors.Accent.copy(alpha = 0.3f) else ShelfColors.GlassFocused,
    restBorder = if (selected) ShelfColors.Accent.copy(alpha = 0.7f) else ShelfColors.Hairline,
    glow = false,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelMedium,
      color = if (selected) ShelfColors.Accent else ShelfColors.OnSurface,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).align(Alignment.Center),
    )
  }
}

// ----------------------------------------------------------------------- постер и заглушка
/** Цвета заглушки зависят от названия: разные фильмы выглядят по-разному, а не одним серым пятном. */
fun placeholderColors(seed: String): Pair<Color, Color> {
  val hue = ((seed.hashCode() and 0x7fffffff) % 360).toFloat()
  return Color.hsv(hue, 0.45f, 0.4f) to Color.hsv((hue + 40f) % 360f, 0.5f, 0.16f)
}

@Composable
fun PosterPlaceholder(title: String, modifier: Modifier = Modifier) {
  val (top, bottom) = placeholderColors(title)
  Box(modifier = modifier.background(Brush.verticalGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
    Text(
      text = title.firstOrNull()?.uppercase() ?: "•",
      fontSize = 44.sp,
      color = Color.White.copy(alpha = 0.55f),
      textAlign = TextAlign.Center,
    )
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

/**
 * Плавно растворяет изображение к левому и нижнему краю (маска по альфе), так что за ним остаётся
 * общий фон приложения без видимых границ.
 */
fun Modifier.fadeEdges(): Modifier =
  this.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    drawRect(
      Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.Black, startX = 0f, endX = size.width),
      blendMode = BlendMode.DstIn,
    )
    drawRect(
      Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent, startY = 0f, endY = size.height),
      blendMode = BlendMode.DstIn,
    )
  }

/**
 * Атмосферное изображение для фона экрана. Нет URL или загрузка не удалась — мягкий градиент,
 * цвет которого зависит от [seed] (названия коллекции).
 */
@Composable
fun BackdropImage(url: String?, seed: String, modifier: Modifier = Modifier) {
  val glow = Brush.radialGradient(listOf(ShelfColors.GlowPurple.copy(alpha = 0.55f), Color.Transparent))
  val fallback: @Composable () -> Unit = {
    Box(modifier.background(glow).testTag("backdrop-placeholder"))
  }
  if (url == null) {
    fallback()
    return
  }
  SubcomposeAsyncImage(
    model = url,
    contentDescription = null,
    contentScale = ContentScale.Crop,
    alignment = Alignment.TopCenter,
    modifier = modifier,
    loading = { Box(Modifier.fillMaxSize().background(glow)) },
    error = { Box(Modifier.fillMaxSize().background(glow).testTag("backdrop-placeholder")) },
  )
}

// ------------------------------------------------------------------- прогресс и индикаторы
@Composable
fun ShelfProgressBar(progress: Float, modifier: Modifier = Modifier, height: Dp = 6.dp) {
  // Заполнение плавно доезжает до нового значения, а не прыгает.
  val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "progress")
  Box(
    modifier
      .height(height)
      .clip(RoundedCornerShape(height))
      .background(Color.White.copy(alpha = 0.18f))
  ) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(animated).background(ShelfColors.Accent))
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
    Text("НЕ ПРОВЕРЕНО", color = ShelfColors.Accent, style = MaterialTheme.typography.labelMedium)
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
  leadingIcon: (@Composable () -> Unit)? = null,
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
      modifier = modifier.heightIn(min = 64.dp).focusRequester(surfaceFocus),
      shape = RoundedCornerShape(50),
      container = Color.White.copy(alpha = 0.10f),
      focusedContainer = Color.White.copy(alpha = 0.18f),
      focusedScale = 1f, // поле на всю ширину: масштабирование вышло бы за край экрана
    ) {
      Row(
        Modifier.padding(horizontal = ShelfSpacing.L, vertical = ShelfSpacing.M).align(Alignment.CenterStart),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
      ) {
        leadingIcon?.invoke()
        Text(
          text = value.ifEmpty { placeholder },
          style = MaterialTheme.typography.bodyLarge,
          color = if (value.isEmpty()) ShelfColors.OnSurfaceMuted else ShelfColors.OnSurface,
          maxLines = 1,
        )
      }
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
          .heightIn(min = 64.dp)
          .clip(RoundedCornerShape(50))
          .background(Color.White.copy(alpha = 0.18f))
          .border(BorderStroke(ShelfFocus.BorderWidth, ShelfColors.Accent), RoundedCornerShape(50)),
      decorationBox = { inner ->
        Row(
          Modifier.padding(horizontal = ShelfSpacing.L, vertical = ShelfSpacing.M),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
        ) {
          leadingIcon?.invoke()
          Box {
            if (value.isEmpty()) {
              Text(placeholder, color = ShelfColors.OnSurfaceMuted, style = MaterialTheme.typography.bodyLarge)
            }
            inner()
          }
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

// ---------------------------------------------------------------------- карточка в ленте
/**
 * Базовая карточка ленты: масштаб и свечение при фокусе, неактивные карточки слегка затемнены.
 * [content] получает признак фокуса для собственных эффектов.
 */
@Composable
fun FocusableCard(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
  shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(ShelfRadius.Card),
  dimWhenUnfocused: Boolean = true,
  content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
  val source = remember { MutableInteractionSource() }
  val focused by source.collectIsFocusedAsState()
  val dim by animateFloatAsState(if (focused || !dimWhenUnfocused) 0f else 0.28f, tween(180), label = "dim")
  ShelfSurface(
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    shape = shape,
    interactionSource = source,
  ) {
    content(focused)
    if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
  }
}

/** Фон приложения: почти чёрный с мягким фиолетовым и синим свечением по углам. */
@Composable
fun ShelfBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
  Box(
    modifier
      .fillMaxSize()
      .background(ShelfColors.Background)
      .background(
        Brush.radialGradient(
          listOf(ShelfColors.GlowPurple.copy(alpha = 0.28f), Color.Transparent),
          center = androidx.compose.ui.geometry.Offset(300f, 100f),
          radius = 1100f,
        )
      )
      .background(
        Brush.radialGradient(
          listOf(ShelfColors.GlowBlue.copy(alpha = 0.22f), Color.Transparent),
          center = androidx.compose.ui.geometry.Offset(1700f, 1000f),
          radius = 1000f,
        )
      ),
    content = content,
  )
}
