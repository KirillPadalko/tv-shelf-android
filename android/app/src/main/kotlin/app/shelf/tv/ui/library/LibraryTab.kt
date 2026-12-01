package app.shelf.tv.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.ui.designsystem.EmptyState
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.LibraryCard
import app.shelf.tv.ui.designsystem.LoadingState
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.filmsCount

/**
 * Вкладка «Библиотека»: фильмы, которые уже лежат на домашнем сервере. OK на карточке запускает
 * просмотр во внешнем плеере.
 */
@Composable
fun LibraryTab(viewModel: LibraryViewModel, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val actionFocus = remember { FocusRequester() }

  Column(modifier.testTag("library-tab"), verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
    when {
      !state.configured ->
        EmptyState(
          title = "Библиотека не подключена",
          subtitle =
            "Укажите адрес домашнего сервера в настройках: фильмы, которые на нём лежат, " +
              "можно смотреть прямо отсюда через VLC или другой плеер.",
          actionLabel = "Открыть настройки",
          onAction = onOpenSettings,
          actionFocusRequester = actionFocus,
          modifier = Modifier.testTag("library-unconfigured"),
        )
      state.isInitialLoading -> LoadingState("Загружаем библиотеку…")
      state.items.isEmpty() ->
        Column(Modifier.testTag("library-empty"), verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
          if (state.error != null) {
            ErrorBanner(state.error.orEmpty(), onRetry = viewModel::refresh)
            ShelfButton("Настройки сервера", onOpenSettings, modifier = Modifier.testTag("library-open-settings"))
          } else {
            EmptyState(
              title = "В библиотеке пока нет фильмов",
              subtitle = "Фильмы появятся здесь, когда окажутся на домашнем сервере.",
              actionLabel = "Обновить",
              onAction = viewModel::refresh,
            )
          }
        }
      else -> {
        Text(
          "Библиотека · ${filmsCount(state.items.size)}",
          style = MaterialTheme.typography.headlineMedium,
          color = ShelfColors.OnSurface,
          modifier = Modifier.padding(start = 16.dp),
        )
        state.error?.let { ErrorBanner("$it Показан последний загруженный список.", onRetry = viewModel::refresh) }
        if (state.opening) {
          Text("Открываем фильм…", style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Accent, modifier = Modifier.padding(start = 16.dp).testTag("library-opening"))
        }
        state.message?.let {
          Text(it, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Danger, modifier = Modifier.padding(start = 16.dp).testTag("library-message"))
        }
        LazyRow(
          modifier = Modifier.testTag("library-row"),
          horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
          contentPadding = PaddingValues(vertical = ShelfSpacing.M, horizontal = 16.dp),
        ) {
          items(state.items, key = { it.id }) { item -> LibraryCard(item, onClick = { viewModel.play(item) }) }
        }
      }
    }
  }
}
