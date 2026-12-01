package app.shelf.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.ui.designsystem.ActionMenuDialog
import app.shelf.tv.ui.designsystem.CollectionCard
import app.shelf.tv.ui.designsystem.CreateCollectionCard
import app.shelf.tv.ui.designsystem.ConfirmDialog
import app.shelf.tv.ui.designsystem.EmptyState
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.LoadingState
import app.shelf.tv.ui.designsystem.MenuAction
import app.shelf.tv.ui.designsystem.MoreIcon
import app.shelf.tv.ui.designsystem.ShelfChip
import app.shelf.tv.ui.designsystem.ShelfIconButton
import app.shelf.tv.ui.designsystem.ShelfLogo
import app.shelf.tv.ui.library.LibraryTab
import app.shelf.tv.ui.library.LibraryViewModel
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.requestFocusWhenReady

@Composable
fun HomeScreen(
  viewModel: HomeViewModel,
  libraryViewModel: LibraryViewModel,
  appName: String,
  onOpenCollection: (String) -> Unit,
  onCreate: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) {
    viewModel.refresh()
    libraryViewModel.refresh() // библиотека нужна и экранам фильмов: «Смотреть» ищет там
  }
  var tab by rememberSaveable { mutableStateOf(HomeTab.Collections) }
  var showMenu by remember { mutableStateOf(false) }

  var menuFor by remember { mutableStateOf<CollectionSummary?>(null) }
  var deleteFor by remember { mutableStateOf<CollectionSummary?>(null) }

  // Фокус на карточках восстанавливается по id: после возврата с экрана коллекции
  // пользователь оказывается на той же карточке.
  val requesters = remember { mutableMapOf<String, FocusRequester>() }
  fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
  val emptyActionFocus = remember { FocusRequester() }
  val listState = rememberLazyListState()

  val hasCollections = state.collections.isNotEmpty()
  var initialFocusDone by remember { mutableStateOf(false) }
  LaunchedEffect(hasCollections, state.isInitialLoading) {
    if (initialFocusDone || state.isInitialLoading) return@LaunchedEffect
    initialFocusDone =
      if (hasCollections) {
        val target = state.lastFocusedId?.takeIf { id -> state.collections.any { it.id == id } }
          ?: state.collections.first().id
        requesterFor(target).requestFocusWhenReady()
      } else {
        emptyActionFocus.requestFocusWhenReady()
      }
  }

  Column(
    Modifier.fillMaxSize()
      .padding(horizontal = ShelfSpacing.ScreenHorizontal, vertical = ShelfSpacing.ScreenVertical)
      .testTag("home-screen")
  ) {
    // Одна точка входа в создание — карточка «＋ Создать» в ленте: поиска по коллекциям пока нет,
    // поэтому отдельной лупы в шапке нет (она вела бы туда же).
    Row(verticalAlignment = Alignment.CenterVertically) {
      ShelfLogo(appName, Modifier.padding(start = FocusOverflow))
      Spacer(Modifier.width(ShelfSpacing.Xl))
      // Вкладка переключается и по фокусу: стрелками вправо-влево видно оба раздела без нажатий.
      ShelfChip(
        "Коллекции",
        selected = tab == HomeTab.Collections,
        onClick = { tab = HomeTab.Collections },
        modifier = Modifier.onFocusChanged { if (it.isFocused) tab = HomeTab.Collections }.testTag("tab-collections"),
      )
      Spacer(Modifier.width(ShelfSpacing.S))
      ShelfChip(
        "Библиотека",
        selected = tab == HomeTab.Library,
        onClick = { tab = HomeTab.Library },
        modifier = Modifier.onFocusChanged { if (it.isFocused) tab = HomeTab.Library }.testTag("tab-library"),
      )
      Spacer(Modifier.weight(1f))
      ShelfIconButton(onClick = { showMenu = true }, description = "Меню", modifier = Modifier.testTag("home-menu")) { MoreIcon() }
    }
    Spacer(Modifier.height(ShelfSpacing.L))
    state.error?.takeIf { tab == HomeTab.Collections }?.let {
      ErrorBanner(it, onRetry = viewModel::refresh)
      Spacer(Modifier.height(ShelfSpacing.M))
    }

    when {
      tab == HomeTab.Library -> LibraryTab(libraryViewModel, onOpenSettings)
      state.isInitialLoading -> LoadingState("Загружаем ваши коллекции…")
      !hasCollections ->
        EmptyState(
          title = "Здесь пока пусто",
          subtitle = "Опишите, что хотите посмотреть, и мы соберём для вас подборку. " +
            "Например: «что-нибудь доброе из американских фильмов 80–90-х».",
          actionLabel = "＋ Создать коллекцию",
          onAction = onCreate,
          actionFocusRequester = emptyActionFocus,
          modifier = Modifier.testTag("empty-state"),
        )
      else ->
        Column(verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
          Text(
            "Мои коллекции",
            style = MaterialTheme.typography.headlineMedium,
            color = ShelfColors.OnSurface,
            modifier = Modifier.padding(start = FocusOverflow),
          )
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
            // Запас под увеличение и свечение карточки при фокусе, чтобы они не обрезались.
            contentPadding = PaddingValues(vertical = ShelfSpacing.L, horizontal = FocusOverflow),
          ) {
            items(state.collections, key = { it.id }) { c ->
              CollectionCard(
                collection = c,
                onClick = { onOpenCollection(c.id) },
                onLongClick = { menuFor = c },
                modifier =
                  Modifier.focusRequester(requesterFor(c.id)).onFocusChanged { if (it.isFocused) viewModel.onFocused(c.id) },
              )
            }
            item(key = "create") { CreateCollectionCard(onCreate) }
          }
        }
    }
  }

  if (showMenu) {
    ActionMenuDialog(
      title = appName,
      actions =
        buildList {
          if (tab == HomeTab.Library) add(MenuAction("Обновить библиотеку") { libraryViewModel.refresh() })
          add(MenuAction("Настройки сервера") { onOpenSettings() })
        },
      onDismiss = { showMenu = false },
    )
  }
  menuFor?.let { c ->
    val group = if (c.isPinned) state.pinned else state.others
    val index = group.indexOfFirst { it.id == c.id }
    ActionMenuDialog(
      title = c.title,
      actions =
        buildList {
          add(MenuAction("Открыть") { onOpenCollection(c.id) })
          add(MenuAction(if (c.isPinned) "Открепить" else "Закрепить") { viewModel.togglePin(c) })
          if (index > 0) add(MenuAction("Сдвинуть влево") { viewModel.move(c, -1) })
          if (index in 0 until group.lastIndex) add(MenuAction("Сдвинуть вправо") { viewModel.move(c, +1) })
          add(MenuAction("Удалить…", destructive = true) { deleteFor = c })
        },
      onDismiss = { menuFor = null },
    )
  }
  deleteFor?.let { c ->
    ConfirmDialog(
      title = "Удалить коллекцию?",
      message = "«${c.title}» будет удалена вместе с отметками о просмотре.",
      confirmLabel = "Удалить",
      destructive = true,
      onConfirm = {
        viewModel.delete(c)
        deleteFor = null
      },
      onDismiss = { deleteFor = null },
    )
  }
}

private enum class HomeTab { Collections, Library }

/** Запас по бокам ряда под увеличение карточки при фокусе, иначе рамка обрезается. */
private val FocusOverflow = 16.dp
