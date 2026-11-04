@file:OptIn(ExperimentalLayoutApi::class, ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.create

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import app.shelf.tv.ui.designsystem.ShelfRadius
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.PreviewAdded
import app.shelf.tv.ui.designsystem.DemoBadge
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.PosterImage
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfChip
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfSizes
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.designsystem.SearchIcon
import app.shelf.tv.ui.designsystem.FocusableCard
import app.shelf.tv.ui.designsystem.ShelfTextField
import app.shelf.tv.ui.requestFocusWhenReady

/** Популярные запросы: короткие теги вместо длинных предложений. */
val PopularQueries =
  listOf("Классика кино", "Фильмы про космос", "Что-то смешное", "Фильмы как Inception", "Победители Канн")

@Composable
fun CreateScreen(
  viewModel: CreateViewModel,
  collectionTitle: String?,
  onFinished: (String) -> Unit,
  onClose: () -> Unit,
) {
  val state by viewModel.state.collectAsStateWithLifecycle()

  LaunchedEffect(state.finishedCollectionId) { state.finishedCollectionId?.let(onFinished) }
  // Back во время генерации и предпросмотра отменяет задачу, а не закрывает экран.
  BackHandler(enabled = state.stage != CreateStage.Form) { viewModel.cancel() }

  Box(
    Modifier.fillMaxSize()
      .padding(horizontal = ShelfSpacing.ScreenHorizontal, vertical = ShelfSpacing.ScreenVertical)
      .testTag("create-screen")
  ) {
    when (val stage = state.stage) {
      CreateStage.Form -> FormStage(state, viewModel, collectionTitle, onClose)
      CreateStage.Running ->
        ProgressStage(
          title = "Подбираем произведения…",
          hint = "Проверяем каждое по каталогу — это может занять до минуты",
          onCancel = viewModel::cancel,
        )
      CreateStage.Applying -> ProgressStage(title = "Сохраняем…", hint = null, onCancel = null)
      is CreateStage.Preview -> PreviewStage(state, stage, viewModel)
    }
  }
}

// -------------------------------------------------------------------------------- форма
@Composable
private fun FormStage(
  state: CreateUiState,
  vm: CreateViewModel,
  collectionTitle: String?,
  onClose: () -> Unit,
) {
  val focusManager = LocalFocusManager.current
  val inputFocus = remember { FocusRequester() }
  val submitFocus = remember { FocusRequester() }
  val firstTagFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { inputFocus.requestFocusWhenReady() }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = ShelfSpacing.L, bottom = ShelfSpacing.L),
    verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
  ) {
    Text(
      if (collectionTitle == null) "Что бы вы хотели посмотреть?" else "Изменить «$collectionTitle»",
      style = MaterialTheme.typography.displaySmall,
      color = ShelfColors.OnSurface,
    )

    if (state.collectionId != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
        OperationChip("Дополнить", Operation.APPEND, state, vm)
        OperationChip("Уточнить", Operation.REFINE, state, vm)
        OperationChip("Пересобрать", Operation.REBUILD, state, vm)
      }
      Text(
        when (state.operation) {
          Operation.APPEND -> "Добавим новые произведения, не трогая существующие."
          Operation.REFINE -> "Применим уточнение к новым результатам. Убрать что-то можно только с вашего подтверждения."
          Operation.REBUILD -> "Соберём новую версию. Закреплённые и исключённые вами остаются, изменения покажем до применения."
          Operation.CREATE -> ""
        },
        style = MaterialTheme.typography.bodyMedium,
        color = ShelfColors.OnSurfaceMuted,
      )
    }

    if (state.operation != Operation.REBUILD) {
      ShelfTextField(
        value = state.query,
        onValueChange = vm::setQuery,
        placeholder =
          when (state.operation) {
            Operation.CREATE -> "Например: что-то доброе из 80-х"
            Operation.REFINE -> "Что уточнить? Например: «только до 2000 года»"
            else -> "Что именно добавить? (необязательно)"
          },
        onDone = { focusManager.moveFocus(FocusDirection.Down) },
        leadingIcon = { SearchIcon(tint = ShelfColors.OnSurfaceMuted) },
        // «Вниз» из поля всегда ведёт на первый тег, а не на ближайший к центру.
        modifier =
          Modifier.fillMaxWidth()
            .focusRequester(inputFocus)
            .focusProperties { down = if (state.operation == Operation.CREATE) firstTagFocus else FocusRequester.Default }
            .testTag("query-input"),
      )
    }

    if (state.operation == Operation.CREATE) {
      Text("Популярные запросы", style = MaterialTheme.typography.titleMedium, color = ShelfColors.OnSurfaceMuted)
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
        verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
      ) {
        PopularQueries.forEachIndexed { index, example ->
          ShelfChip(
            example,
            modifier = if (index == 0) Modifier.focusRequester(firstTagFocus) else Modifier,
            selected = state.query == example,
            onClick = {
              vm.setQuery(example)
              // Запрос выбран — сразу к главному действию.
              focusManager.clearFocus()
              submitFocus.requestFocus()
            },
          )
        }
      }
    }

    state.error?.let { ErrorBanner(it, onRetry = null) }

    Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M), verticalAlignment = Alignment.CenterVertically) {
      ShelfButton(
        text =
          when (state.operation) {
            Operation.CREATE -> "Составить подборку"
            Operation.APPEND -> "Дополнить"
            Operation.REFINE -> "Уточнить"
            Operation.REBUILD -> "Пересобрать"
          },
        onClick = vm::submit,
        primary = state.canSubmit,
        modifier = Modifier.focusRequester(submitFocus).testTag("submit-button"),
      )
      if (!state.canSubmit) {
        Text(
          "Введите хотя бы ${state.minLength} символа или выберите запрос выше",
          style = MaterialTheme.typography.labelMedium,
          color = ShelfColors.OnSurfaceMuted,
        )
      }
    }
  }
}

@Composable
private fun OperationChip(label: String, op: Operation, state: CreateUiState, vm: CreateViewModel) {
  ShelfChip(label, state.operation == op, { vm.setOperation(op) })
}

// ---------------------------------------------------------------------------- прогресс
/** Пока коллекция собирается, пять «постеров» мягко пульсируют по очереди. */
@Composable
private fun FormingCollection() {
  val transition = rememberInfiniteTransition(label = "forming")
  Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
    repeat(5) { index ->
      val alpha by
        transition.animateFloat(
          initialValue = 0.25f,
          targetValue = 0.8f,
          animationSpec =
            infiniteRepeatable(tween(900, delayMillis = index * 140, easing = LinearEasing), RepeatMode.Reverse),
          label = "poster$index",
        )
      Box(
        Modifier.width(88.dp)
          .height(132.dp)
          .clip(RoundedCornerShape(ShelfRadius.Card))
          .background(Color.White.copy(alpha = alpha * 0.25f))
      )
    }
  }
}

@Composable
private fun ProgressStage(title: String, hint: String?, onCancel: (() -> Unit)?) {
  val cancelFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { if (onCancel != null) cancelFocus.requestFocusWhenReady() }
  Column(
    Modifier.fillMaxSize().testTag("progress-stage"),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    FormingCollection()
    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = ShelfSpacing.L))
    hint?.let {
      Text(it, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.OnSurfaceMuted, modifier = Modifier.padding(top = ShelfSpacing.S))
    }
    if (onCancel != null) {
      ShelfButton("Отмена", onCancel, modifier = Modifier.padding(top = ShelfSpacing.L).focusRequester(cancelFocus))
    }
  }
}

// ------------------------------------------------------------------------- предпросмотр
@Composable
private fun PreviewStage(state: CreateUiState, stage: CreateStage.Preview, vm: CreateViewModel) {
  val preview = stage.job.preview
  val acceptFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { acceptFocus.requestFocusWhenReady() }
  if (preview == null) {
    EmptyPreview(vm)
    return
  }
  val keptAdded = preview.added.filterNot { it.key in state.dropped }
  val nothing = keptAdded.isEmpty() && state.acceptedRemovals.isEmpty()
  var focusedReason by remember { mutableStateOf<String?>(null) }
  val isCreate = stage.job.operation == Operation.CREATE

  LazyColumn(
    Modifier.fillMaxSize().testTag("preview-stage"),
    verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    contentPadding = PaddingValues(bottom = ShelfSpacing.L),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
          Text(
            if (isCreate) preview.title else "Предлагаемые изменения",
            style = MaterialTheme.typography.displaySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (preview.isDemo) DemoBadge()
        }
        if (isCreate) {
          Text(preview.description, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.OnSurfaceMuted, maxLines = 2)
        }
        preview.warnings.forEach {
          Text(it, style = MaterialTheme.typography.bodyMedium, color = ShelfColors.Accent)
        }
        if (preview.isDemo) {
          Text(
            "Демо-режим: подбор по простым меткам, не LLM; данные не подтверждены каталогом.",
            style = MaterialTheme.typography.bodyMedium,
            color = ShelfColors.OnSurfaceMuted,
          )
        }
      }
    }
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
        ShelfButton(
          text =
            when {
              nothing -> "Нечего применять"
              isCreate -> "Сохранить коллекцию (${keptAdded.size})"
              else -> "Применить (+${keptAdded.size}, −${state.acceptedRemovals.size})"
            },
          onClick = { if (!nothing) vm.accept() },
          primary = !nothing,
          modifier = Modifier.focusRequester(acceptFocus).testTag("accept-button"),
        )
        ShelfButton("Отмена", vm::cancel)
      }
    }
    state.error?.let { item { ErrorBanner(it, onRetry = null) } }

    if (preview.added.isNotEmpty()) {
      item {
        Text(
          if (isCreate) "Нажмите OK на произведении, чтобы убрать его из подборки"
          else "Будет добавлено · OK — убрать из добавления",
          style = MaterialTheme.typography.titleMedium,
          color = ShelfColors.OnSurfaceMuted,
        )
      }
      item {
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
          contentPadding = PaddingValues(vertical = ShelfSpacing.M, horizontal = 4.dp),
        ) {
          items(preview.added, key = { it.key }) { added ->
            PreviewTile(
              added = added,
              dropped = added.key in state.dropped,
              onToggle = { vm.toggleDropped(added.key) },
              modifier = Modifier.onFocusChanged { if (it.isFocused) focusedReason = added.reason },
            )
          }
        }
      }
      item {
        Text(
          focusedReason ?: " ",
          style = MaterialTheme.typography.bodyLarge,
          color = ShelfColors.OnSurface,
          modifier = Modifier.height(56.dp),
          maxLines = 2,
        )
      }
    }

    if (preview.removed.isNotEmpty()) {
      item {
        Text(
          "Предлагается убрать из коллекции · OK — подтвердить удаление",
          style = MaterialTheme.typography.titleMedium,
          color = ShelfColors.OnSurfaceMuted,
        )
      }
      items(preview.removed, key = { it.itemId }) { removed ->
        val accepted = removed.itemId in state.acceptedRemovals
        ShelfChip(
          text =
            "${removed.title}${removed.year?.let { " ($it)" } ?: ""} — ${removed.reason}" +
              if (removed.watched) " · уже просмотрено" else "",
          selected = accepted,
          onClick = { vm.toggleRemoval(removed.itemId) },
          modifier = Modifier.fillMaxWidth(),
          focusedScale = 1.01f,
        )
      }
    }
    if (preview.added.isEmpty() && preview.removed.isEmpty()) {
      item { Text("Ничего нового не нашлось. Попробуйте уточнить запрос.", style = MaterialTheme.typography.bodyLarge) }
    }
  }
}

@Composable
private fun EmptyPreview(vm: CreateViewModel) {
  Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
    Text("Результат пуст", style = MaterialTheme.typography.headlineMedium)
    ShelfButton("Назад", vm::cancel, modifier = Modifier.padding(top = ShelfSpacing.L))
  }
}

@Composable
private fun PreviewTile(
  added: PreviewAdded,
  dropped: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(Modifier.width(ShelfSizes.PosterWidth)) {
    FocusableCard(
      onClick = onToggle,
      modifier = modifier.fillMaxWidth().aspectRatio(2f / 3f).testTag("preview-${added.key}"),
    ) {
      PosterImage(added.posterUrl, added.title, Modifier.fillMaxSize())
      if (dropped) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)))
        Text(
          "Убрано",
          style = MaterialTheme.typography.titleMedium,
          color = ShelfColors.Danger,
          textAlign = TextAlign.Center,
          modifier = Modifier.align(Alignment.Center),
        )
      }
    }
    Text(
      added.title,
      style = MaterialTheme.typography.labelLarge,
      color = if (dropped) ShelfColors.OnSurfaceMuted else ShelfColors.OnSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(top = ShelfSpacing.S),
    )
    added.year?.let { Text(it.toString(), style = MaterialTheme.typography.labelMedium, color = ShelfColors.OnSurfaceMuted) }
  }
}
