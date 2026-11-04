@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.collection

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.ItemFilter
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.ui.designsystem.ActionMenuDialog
import app.shelf.tv.ui.designsystem.ConfirmDialog
import app.shelf.tv.ui.designsystem.DemoBadge
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.LoadingState
import app.shelf.tv.ui.designsystem.MenuAction
import app.shelf.tv.ui.designsystem.PosterCard
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfChip
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfProgressBar
import app.shelf.tv.ui.designsystem.ShelfSizes
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.designsystem.ShelfTextField
import app.shelf.tv.ui.requestFocusWhenReady
import app.shelf.tv.ui.scrollToAndFocus

/** Служебных элементов перед постерами в сетке: шапка, действия с фильтрами, подсказка/ошибка. */
private const val HEADER_ITEMS = 3

private fun ItemFilter.label(): String =
  when (this) {
    ItemFilter.ALL -> "Все"
    ItemFilter.UNWATCHED -> "Не смотрел"
    ItemFilter.WATCHED -> "Просмотрено"
    ItemFilter.WATCHLIST -> "Отложено"
  }

/**
 * На ТВ Compose по умолчанию удерживает сфокусированную строку на 30% высоты и прокручивает шапку.
 * Здесь нужна минимальная прокрутка: двигаем сетку только если элемент не виден целиком.
 */
@OptIn(ExperimentalFoundationApi::class)
private val MinimalScrollSpec =
  object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
      val trailing = offset + size
      return when {
        offset >= 0f && trailing <= containerSize -> 0f
        offset < 0f && trailing > containerSize -> 0f // элемент больше контейнера
        kotlin.math.abs(offset) < kotlin.math.abs(trailing - containerSize) -> offset
        else -> trailing - containerSize
      }
    }
  }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionScreen(
  viewModel: CollectionViewModel,
  onOpenItem: (CollectionItem) -> Unit,
  onEdit: () -> Unit,
  onBack: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.refresh() }
  LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

  val detail = state.detail
  if (detail == null) {
    Column(Modifier.fillMaxSize().padding(ShelfSpacing.ScreenHorizontal)) {
      if (state.error != null) {
        ErrorBanner(state.error.orEmpty(), onRetry = viewModel::refresh)
        ShelfButton("Назад", onBack, modifier = Modifier.padding(top = ShelfSpacing.M))
      } else {
        LoadingState("Открываем коллекцию…")
      }
    }
    return
  }

  var menuFor by remember { mutableStateOf<CollectionItem?>(null) }
  var excludeFor by remember { mutableStateOf<CollectionItem?>(null) }
  var showRename by remember { mutableStateOf(false) }
  var showDelete by remember { mutableStateOf(false) }

  val gridState = rememberLazyGridState()
  val requesters = remember { mutableMapOf<String, FocusRequester>() }
  fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
  val actionFocus = remember { FocusRequester() }

  val visible = state.visibleItems
  var initialFocusDone by remember { mutableStateOf(false) }
  LaunchedEffect(visible.isNotEmpty()) {
    if (initialFocusDone) return@LaunchedEffect
    if (visible.isEmpty()) {
      initialFocusDone = actionFocus.requestFocusWhenReady()
      return@LaunchedEffect
    }
    val restoreIndex = visible.indexOfFirst { it.id == state.lastFocusedItemId }
    initialFocusDone =
      if (restoreIndex >= 0) {
        // Возврат с экрана деталей: возвращаем фокус на постер, на котором остановились;
        // прокручиваем сетку только если этот постер сейчас не скомпонован.
        val requester = requesterFor(visible[restoreIndex].id)
        requester.requestFocusWhenReady(attempts = 3) ||
          gridState.scrollToAndFocus(restoreIndex + HEADER_ITEMS, requester)
      } else {
        // Первый вход: фокус на первый постер, но шапку (название, прогресс) оставляем на виду.
        requesterFor(visible.first().id).requestFocusWhenReady()
      }
  }

  CompositionLocalProvider(LocalBringIntoViewSpec provides MinimalScrollSpec) {
  LazyVerticalGrid(
    state = gridState,
    columns = GridCells.Adaptive(ShelfSizes.PosterWidth),
    horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    contentPadding =
      PaddingValues(
        horizontal = ShelfSpacing.ScreenHorizontal,
        vertical = ShelfSpacing.ScreenVertical,
      ),
    modifier = Modifier.fillMaxSize().testTag("collection-screen"),
  ) {
    item(span = { GridItemSpan(maxLineSpan) }, key = "header") { Header(detail) }
    item(span = { GridItemSpan(maxLineSpan) }, key = "controls") {
      Column(verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S), modifier = Modifier.testTag("controls")) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
          ShelfButton(
            "Изменить",
            onEdit,
            primary = true,
            modifier = Modifier.focusRequester(actionFocus).testTag("edit-button"),
          )
          ShelfButton("Переименовать", { showRename = true })
          ShelfButton("Удалить…", { showDelete = true }, destructive = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S), modifier = Modifier.testTag("filters")) {
          ItemFilter.entries.forEach { f ->
            val count = detail.items.count { f.matches(it.watchStatus) }
            ShelfChip("${f.label()} · $count", state.filter == f, { viewModel.setFilter(f) })
          }
        }
      }
    }
    item(span = { GridItemSpan(maxLineSpan) }, key = "notice") {
      when {
        state.error != null -> ErrorBanner(state.error.orEmpty(), onRetry = viewModel::refresh)
        visible.isEmpty() ->
          Text(
            if (detail.items.isEmpty()) "В коллекции пока нет произведений. Нажмите «Изменить подборку», чтобы дополнить её."
            else "В этом разделе ничего нет.",
            style = MaterialTheme.typography.bodyLarge,
            color = ShelfColors.OnSurfaceMuted,
            modifier = Modifier.testTag("no-items"),
          )
        else ->
          Text(
            "Удерживайте OK на постере: отметить, закрепить, переместить, исключить",
            style = MaterialTheme.typography.labelMedium,
            color = ShelfColors.OnSurfaceMuted,
          )
      }
    }
    items(visible, key = { it.id }) { item ->
      PosterCard(
        item = item,
        onClick = { onOpenItem(item) },
        onLongClick = { menuFor = item },
        modifier = Modifier.focusRequester(requesterFor(item.id)).onFocusChanged { if (it.isFocused) viewModel.onFocused(item.id) },
      )
    }
  }
  }

  menuFor?.let { item ->
    ActionMenuDialog(
      title = item.media.title,
      actions =
        buildList {
          add(MenuAction("Открыть") { onOpenItem(item) })
          if (item.watchStatus == WatchStatus.WATCHED) {
            add(MenuAction("Вернуть в непросмотренные") { viewModel.setWatchStatus(item, WatchStatus.UNWATCHED) })
          } else {
            add(MenuAction("Отметить просмотренным") { viewModel.setWatchStatus(item, WatchStatus.WATCHED) })
          }
          if (item.watchStatus == WatchStatus.WATCHLIST) {
            add(MenuAction("Убрать из отложенных") { viewModel.setWatchStatus(item, WatchStatus.UNWATCHED) })
          } else if (item.watchStatus == WatchStatus.UNWATCHED) {
            add(MenuAction("Отложить") { viewModel.setWatchStatus(item, WatchStatus.WATCHLIST) })
          }
          add(MenuAction(if (item.isPinned) "Открепить" else "Закрепить") { viewModel.togglePinned(item) })
          if (state.filter == ItemFilter.ALL) {
            val index = detail.items.indexOfFirst { it.id == item.id }
            if (index > 0) add(MenuAction("Сдвинуть влево") { viewModel.move(item, -1) })
            if (index in 0 until detail.items.lastIndex) add(MenuAction("Сдвинуть вправо") { viewModel.move(item, +1) })
          }
          add(MenuAction("Исключить из коллекции…", destructive = true) { excludeFor = item })
        },
      onDismiss = { menuFor = null },
    )
  }
  excludeFor?.let { item ->
    ConfirmDialog(
      title = "Исключить из коллекции?",
      message = "«${item.media.title}» исчезнет из подборки и не будет предложен снова при уточнении.",
      confirmLabel = "Исключить",
      destructive = true,
      onConfirm = {
        viewModel.exclude(item)
        excludeFor = null
      },
      onDismiss = { excludeFor = null },
    )
  }
  if (showDelete) {
    ConfirmDialog(
      title = "Удалить коллекцию?",
      message = "«${detail.summary.title}» будет удалена вместе с отметками о просмотре.",
      confirmLabel = "Удалить",
      destructive = true,
      onConfirm = {
        showDelete = false
        viewModel.deleteCollection()
      },
      onDismiss = { showDelete = false },
    )
  }
  if (showRename) {
    RenameDialog(
      initial = detail.summary.title,
      onConfirm = {
        showRename = false
        viewModel.rename(it)
      },
      onDismiss = { showRename = false },
    )
  }
}

@Composable
private fun Header(detail: CollectionDetail) {
  Column(verticalArrangement = Arrangement.spacedBy(ShelfSpacing.Xs)) {
    Row(
      Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    ) {
      Text(
        detail.summary.title,
        style = MaterialTheme.typography.headlineMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false).testTag("collection-title"),
      )
      if (detail.summary.isDemo) DemoBadge()
      Spacer(Modifier.weight(1f))
      ShelfProgressBar(detail.progress, Modifier.width(160.dp))
      Text(
        "Просмотрено ${detail.watchedCount} из ${detail.totalCount}",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.testTag("progress-text"),
      )
    }
    val subtitle =
      listOf(detail.summary.description.takeIf { it.isNotBlank() }, "Запрос: ${detail.originalPrompt}")
        .filterNotNull()
        .joinToString(" · ")
    Text(
      subtitle,
      style = MaterialTheme.typography.bodyMedium,
      color = ShelfColors.OnSurfaceMuted,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun RenameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
  var value by remember { mutableStateOf(initial) }
  val inputFocus = remember { FocusRequester() }
  Dialog(onDismissRequest = onDismiss) {
    Column(
      Modifier.width(560.dp)
        .background(ShelfColors.SurfaceRaised, RoundedCornerShape(12.dp))
        .padding(ShelfSpacing.L),
      verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    ) {
      Text("Название коллекции", style = MaterialTheme.typography.headlineSmall)
      ShelfTextField(
        value = value,
        onValueChange = { value = it },
        placeholder = "Название",
        onDone = { onConfirm(value) },
        modifier = Modifier.fillMaxWidth().focusRequester(inputFocus),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
        ShelfButton("Отмена", onDismiss)
        ShelfButton("Сохранить", { onConfirm(value) }, primary = true)
      }
    }
  }
  LaunchedEffect(Unit) { inputFocus.requestFocusWhenReady() }
}
