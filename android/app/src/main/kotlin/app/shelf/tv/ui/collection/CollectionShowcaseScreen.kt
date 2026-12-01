@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.ui.designsystem.ActionMenuDialog
import app.shelf.tv.ui.designsystem.BackIcon
import app.shelf.tv.ui.designsystem.BackdropImage
import app.shelf.tv.ui.designsystem.ConfirmDialog
import app.shelf.tv.ui.designsystem.DemoBadge
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.fadeEdges
import app.shelf.tv.ui.designsystem.FocusableCard
import app.shelf.tv.ui.designsystem.LoadingState
import app.shelf.tv.ui.designsystem.MenuAction
import app.shelf.tv.ui.designsystem.MoreIcon
import app.shelf.tv.ui.designsystem.PlayIcon
import app.shelf.tv.ui.designsystem.PosterTile
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfIconButton
import app.shelf.tv.ui.designsystem.ShelfProgressBar
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.filmsCount
import app.shelf.tv.ui.percent
import app.shelf.tv.ui.requestFocusWhenReady

private val ShowcasePosterWidth = 104.dp

/**
 * Экран коллекции: слева название, описание и прогресс, справа атмосферный backdrop,
 * ниже лента постеров. Все фильмы — отдельной сеткой («Все фильмы» в конце ленты).
 */
@Composable
fun CollectionShowcaseScreen(
  viewModel: CollectionViewModel,
  onOpenItem: (CollectionItem) -> Unit,
  onOpenAll: () -> Unit,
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

  var showMore by remember { mutableStateOf(false) }
  var showRename by remember { mutableStateOf(false) }
  var showDelete by remember { mutableStateOf(false) }

  val requesters = remember { mutableMapOf<String, FocusRequester>() }
  fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
  val watchFocus = remember { FocusRequester() }

  val items = state.visibleItems
  var initialFocusDone by remember { mutableStateOf(false) }
  LaunchedEffect(items.isNotEmpty()) {
    if (initialFocusDone) return@LaunchedEffect
    val restore = items.firstOrNull { it.id == state.lastFocusedItemId }
    initialFocusDone =
      if (restore != null) requesterFor(restore.id).requestFocusWhenReady()
      else watchFocus.requestFocusWhenReady()
  }

  // Фон: backdrop первого фильма с backdrop (или закреплённого), иначе постер, иначе градиент.
  val backdropUrl =
    (items.firstOrNull { it.isPinned && it.media.backdropUrl != null }
        ?: items.firstOrNull { it.media.backdropUrl != null })
      ?.media?.backdropUrl ?: items.firstOrNull { it.media.posterUrl != null }?.media?.posterUrl

  Box(Modifier.fillMaxSize().testTag("collection-showcase")) {
    // Изображение растворяется к левому и нижнему краю: текст читается, границ не видно.
    BackdropImage(
      backdropUrl,
      detail.summary.title,
      Modifier.align(Alignment.TopEnd).fillMaxWidth(0.75f).fillMaxHeight(0.9f).fadeEdges(),
    )

    Column(
      Modifier.fillMaxSize()
        .padding(horizontal = ShelfSpacing.ScreenHorizontal, vertical = ShelfSpacing.ScreenVertical)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
        ShelfIconButton(onClick = onBack, description = "Назад", modifier = Modifier.testTag("back-button")) { BackIcon() }
        Text("Мои коллекции", style = MaterialTheme.typography.titleMedium, color = ShelfColors.OnSurfaceMuted)
      }
      Spacer(Modifier.height(ShelfSpacing.M))

      Column(Modifier.fillMaxWidth(0.55f), verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
        Text(
          detail.summary.title,
          style = MaterialTheme.typography.displaySmall,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("collection-title"),
        )
        if (detail.summary.description.isNotBlank()) {
          Text(
            detail.summary.description,
            style = MaterialTheme.typography.bodyLarge,
            color = ShelfColors.OnSurface.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
          Text(
            "${filmsCount(detail.totalCount)} • ${percent(detail.progress)} просмотрено",
            style = MaterialTheme.typography.labelLarge,
            color = ShelfColors.OnSurfaceMuted,
            modifier = Modifier.testTag("progress-text"),
          )
          if (detail.summary.isDemo) DemoBadge()
        }
        ShelfProgressBar(detail.progress, Modifier.width(240.dp), height = 4.dp)
      }

      Spacer(Modifier.height(ShelfSpacing.M))
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S), verticalAlignment = Alignment.CenterVertically) {
        // Запускает первый непросмотренный фильм подборки из библиотеки домашнего сервера.
        ShelfButton(
          text = if (state.opening) "Открываем…" else "Смотреть",
          onClick = viewModel::watch,
          primary = true,
          leading = { PlayIcon() },
          modifier = Modifier.focusRequester(watchFocus).testTag("watch-button"),
        )
        ShelfIconButton(onClick = { showMore = true }, description = "Меню коллекции", modifier = Modifier.testTag("more-button")) {
          MoreIcon()
        }
      }

      state.message?.let {
        Spacer(Modifier.height(ShelfSpacing.S))
        Text(it, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Danger, modifier = Modifier.testTag("watch-message"))
      }
      state.error?.let {
        Spacer(Modifier.height(ShelfSpacing.S))
        ErrorBanner(it, onRetry = viewModel::refresh)
      }

      Spacer(Modifier.weight(1f))
      if (items.isEmpty()) {
        Text(
          "В коллекции пока нет произведений. Откройте «⋯» → «Изменить подборку», чтобы дополнить её.",
          style = MaterialTheme.typography.bodyLarge,
          color = ShelfColors.OnSurfaceMuted,
          modifier = Modifier.testTag("no-items"),
        )
      } else {
        LazyRow(
          modifier = Modifier.testTag("poster-row"),
          horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
          contentPadding = PaddingValues(vertical = ShelfSpacing.S, horizontal = 8.dp),
        ) {
          items(items, key = { it.id }) { item ->
            PosterTile(
              item = item,
              width = ShowcasePosterWidth,
              onClick = { onOpenItem(item) },
              modifier = Modifier.focusRequester(requesterFor(item.id)).onFocusChanged { if (it.isFocused) viewModel.onFocused(item.id) },
            )
          }
          item(key = "all") {
            FocusableCard(
              onClick = onOpenAll,
              modifier = Modifier.width(ShowcasePosterWidth).height(ShowcasePosterWidth * 3 / 2).testTag("all-films"),
              dimWhenUnfocused = false,
            ) {
              Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Text("Все", style = MaterialTheme.typography.titleMedium)
                  Text("фильмы", style = MaterialTheme.typography.titleMedium)
                  Text("→", style = MaterialTheme.typography.headlineSmall, color = ShelfColors.Accent)
                }
              }
            }
          }
        }
      }
    }
  }

  if (showMore) {
    ActionMenuDialog(
      title = detail.summary.title,
      actions =
        listOf(
          MenuAction("Изменить подборку", onSelect = onEdit),
          MenuAction("Переименовать") { showRename = true },
          MenuAction("Удалить коллекцию…", destructive = true) { showDelete = true },
        ),
      onDismiss = { showMore = false },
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
