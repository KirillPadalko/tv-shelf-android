@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.MediaType
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.ui.designsystem.ConfirmDialog
import app.shelf.tv.ui.designsystem.DemoBadge
import app.shelf.tv.ui.designsystem.ErrorBanner
import app.shelf.tv.ui.designsystem.LoadingState
import app.shelf.tv.ui.designsystem.PosterImage
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfSizes
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.designsystem.statusLabel
import app.shelf.tv.ui.requestFocusWhenReady

private fun MediaType.label() =
  when (this) {
    MediaType.MOVIE -> "Фильм"
    MediaType.TV -> "Сериал"
    MediaType.ANIMATION -> "Анимация"
  }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(viewModel: DetailViewModel, onBack: () -> Unit) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val item = state.item

  // Элемент пропал (исключён) — возвращаемся к коллекции.
  LaunchedEffect(state.loaded, item == null) { if (state.loaded && item == null) onBack() }
  if (item == null) {
    LoadingState("Загрузка…")
    return
  }

  var confirmExclude by remember { mutableStateOf(false) }
  val primaryFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { primaryFocus.requestFocusWhenReady() }

  Box(Modifier.fillMaxSize().testTag("detail-screen")) {
    item.media.backdropUrl?.let { url ->
      PosterImage(url, item.media.title, Modifier.fillMaxSize().alpha(0.18f))
    }
    Row(
      Modifier.fillMaxSize()
        .padding(horizontal = ShelfSpacing.ScreenHorizontal, vertical = ShelfSpacing.ScreenVertical),
      horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.Xl),
    ) {
      PosterImage(
        item.media.posterUrl,
        item.media.title,
        Modifier.width(ShelfSizes.DetailPosterWidth)
          .height(ShelfSizes.DetailPosterHeight)
          .clip(RoundedCornerShape(12.dp)),
      )
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
          Text(
            item.media.title,
            style = MaterialTheme.typography.displaySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).testTag("detail-title"),
          )
          if (item.media.isDemo) DemoBadge()
        }
        item.media.originalTitle?.takeIf { it != item.media.title }?.let {
          Text(it, style = MaterialTheme.typography.titleMedium, color = ShelfColors.OnSurfaceMuted)
        }
        val meta =
          listOfNotNull(
              item.media.year?.toString(),
              item.media.mediaType.label(),
              item.media.runtimeMinutes?.let { "$it мин" },
              item.media.countries.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
            .joinToString(" · ")
        Text(meta, style = MaterialTheme.typography.titleMedium)
        if (item.media.genres.isNotEmpty()) {
          Text(item.media.genres.joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Accent)
        }
        item.media.overview?.let {
          Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        // Рейтинги — только подтверждённые, с указанием источника. Нет данных — блока нет.
        if (item.media.ratings.isNotEmpty()) {
          Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.L)) {
            item.media.ratings.forEach { r ->
              Text(
                "${r.source.uppercase()} ${"%.1f".format(r.value)}/${r.scaleMax.toInt()}" +
                  (r.votes?.let { " · $it голосов" } ?: ""),
                style = MaterialTheme.typography.titleMedium,
                color = ShelfColors.OnSurface,
              )
            }
          }
        }
        item.relevanceReason?.let {
          Text("Почему в подборке: $it", style = MaterialTheme.typography.bodyMedium, color = ShelfColors.OnSurfaceMuted, maxLines = 3)
        }
        Text("Статус: ${statusLabel(item.watchStatus)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("status-text"))
        state.error?.let { ErrorBanner(it, onRetry = null) }
        Spacer(Modifier.height(ShelfSpacing.S))
        Actions(item, viewModel, primaryFocus, onExclude = { confirmExclude = true })
      }
    }
  }

  if (confirmExclude) {
    ConfirmDialog(
      title = "Исключить из коллекции?",
      message = "«${item.media.title}» исчезнет из подборки и не будет предложен снова при уточнении.",
      confirmLabel = "Исключить",
      destructive = true,
      onConfirm = {
        confirmExclude = false
        viewModel.exclude()
      },
      onDismiss = { confirmExclude = false },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
  item: CollectionItem,
  vm: DetailViewModel,
  primaryFocus: FocusRequester,
  onExclude: () -> Unit,
) {
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
    verticalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
  ) {
    // Одна и та же кнопка меняет текст: фокус остаётся на ней после нажатия.
    val watched = item.watchStatus == WatchStatus.WATCHED
    ShelfButton(
      text = if (watched) "Вернуть в непросмотренные" else "Просмотрено",
      onClick = { vm.setStatus(if (watched) WatchStatus.UNWATCHED else WatchStatus.WATCHED) },
      primary = !watched,
      modifier = Modifier.focusRequester(primaryFocus).testTag(if (watched) "action-unwatch" else "action-watched"),
    )
    if (item.watchStatus == WatchStatus.WATCHLIST) {
      ShelfButton("Убрать из отложенных", { vm.setStatus(WatchStatus.UNWATCHED) })
    } else if (item.watchStatus == WatchStatus.UNWATCHED) {
      ShelfButton("Отложить", { vm.setStatus(WatchStatus.WATCHLIST) }, modifier = Modifier.testTag("action-watchlist"))
    }
    ShelfButton(if (item.isPinned) "Открепить" else "Закрепить", { vm.togglePinned(item) })
    ShelfButton("Исключить…", onExclude, destructive = true)
  }
}
