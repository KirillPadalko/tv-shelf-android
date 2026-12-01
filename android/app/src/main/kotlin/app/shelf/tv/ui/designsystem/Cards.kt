@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.ui.filmsCount
import app.shelf.tv.ui.formatDuration
import app.shelf.tv.ui.formatSize
import app.shelf.tv.ui.percent

/** «TMDB 8.2» — рейтинг с указанием источника; null, если подтверждённого рейтинга нет. */
fun CollectionItem.ratingLabel(): String? =
  media.ratings.firstOrNull()?.let { "${it.source.uppercase()} ${"%.1f".format(it.value)}" }

private val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2000000)))

// ------------------------------------------------------------------------ плитка фильма
/**
 * Плитка фильма: крупный постер, под ним название и год. Иконка-глаз («просмотрено») — по
 * желанию. OK на постере открывает фильм, удержание OK — меню.
 */
@Composable
fun PosterTile(
  item: CollectionItem,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onToggleWatched: (() -> Unit)? = null,
  onLongClick: (() -> Unit)? = null,
  width: androidx.compose.ui.unit.Dp? = ShelfSizes.PosterWidth,
) {
  val watched = item.watchStatus == WatchStatus.WATCHED
  val description =
    buildString {
      append(item.media.title)
      item.media.year?.let { append(", $it") }
      if (watched) append(", просмотрено")
    }
  Column(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
    FocusableCard(
      onClick = onClick,
      onLongClick = onLongClick,
      modifier =
        modifier
          .fillMaxWidth()
          .aspectRatio(2f / 3f)
          .semantics { contentDescription = description }
          .testTag("item-${item.id}"),
    ) {
      PosterImage(item.media.posterUrl, item.media.title, Modifier.fillMaxSize())
      if (watched) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
      if (item.isPinned) {
        Text(
          "★",
          color = ShelfColors.Accent,
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.align(Alignment.TopEnd).padding(ShelfSpacing.S),
        )
      }
    }
    Row(Modifier.fillMaxWidth().padding(top = ShelfSpacing.S), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(
          item.media.title,
          style = MaterialTheme.typography.labelLarge,
          color = ShelfColors.OnSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(item.media.year?.toString(), item.ratingLabel()).joinToString(" · ")
        if (meta.isNotEmpty()) {
          Text(meta, style = MaterialTheme.typography.labelMedium, color = ShelfColors.OnSurfaceMuted, maxLines = 1)
        }
      }
      if (onToggleWatched != null) {
        ShelfIconButton(
          onClick = onToggleWatched,
          description = if (watched) "Вернуть в непросмотренные" else "Отметить просмотренным",
          modifier = Modifier.testTag("eye-${item.id}"),
        ) {
          EyeIcon(watched)
        }
      }
    }
  }
}

// ------------------------------------------------------------------- карточка коллекции
/** Крупная портретная карточка: изображение на всю площадь, градиент, название, число фильмов, прогресс. */
@Composable
fun CollectionCard(
  collection: CollectionSummary,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
) {
  val description =
    "${collection.title}, ${filmsCount(collection.itemCount)}, просмотрено ${percent(collection.progress)}"
  FocusableCard(
    onClick = onClick,
    onLongClick = onLongClick,
    modifier =
      modifier
        .width(ShelfSizes.CollectionCardWidth)
        .height(ShelfSizes.CollectionCardHeight)
        .semantics { contentDescription = description }
        .testTag("collection-${collection.id}"),
  ) {
    PosterImage(collection.coverPosters.firstOrNull(), collection.title, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(BottomScrim))
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(ShelfSpacing.M)) {
      Text(
        collection.title,
        style = MaterialTheme.typography.titleMedium,
        color = Color.White,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        filmsCount(collection.itemCount),
        style = MaterialTheme.typography.labelMedium,
        color = ShelfColors.OnSurfaceMuted,
        modifier = Modifier.padding(top = 2.dp),
      )
      Row(
        Modifier.fillMaxWidth().padding(top = ShelfSpacing.S),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S),
      ) {
        ShelfProgressBar(collection.progress, Modifier.weight(1f), height = 4.dp)
        Text(percent(collection.progress), style = MaterialTheme.typography.labelMedium, color = Color.White)
      }
    }
    if (collection.isDemo) DemoBadge(Modifier.align(Alignment.TopStart).padding(ShelfSpacing.S))
    if (collection.isPinned) {
      Text(
        "★",
        color = ShelfColors.Accent,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.align(Alignment.TopEnd).padding(ShelfSpacing.S),
      )
    }
  }
}

/** Компактная карточка «Создать» в конце ленты коллекций. */
@Composable
fun CreateCollectionCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
  FocusableCard(
    onClick = onClick,
    modifier =
      modifier
        .width(ShelfSizes.CollectionCardWidth)
        .height(ShelfSizes.CollectionCardHeight)
        .semantics { contentDescription = "Создать коллекцию" }
        .testTag("create-card"),
    dimWhenUnfocused = false,
  ) {
    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("＋", style = MaterialTheme.typography.displaySmall, color = ShelfColors.Accent)
        Text("Создать", style = MaterialTheme.typography.titleMedium, color = ShelfColors.OnSurface)
      }
    }
  }
}


/** Фильм из библиотеки домашнего сервера: постер-заглушка, название и «1080p · 2,7 ГБ · 2 ч 49 мин». */
@Composable
fun LibraryCard(item: app.shelf.tv.domain.LibraryItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val meta =
    listOfNotNull(
        item.height?.let { "${it}p" } ?: item.quality,
        item.sizeBytes.takeIf { it > 0 }?.let { formatSize(it) },
        item.durationSeconds?.let { formatDuration(it) },
      )
      .joinToString(" · ")
  Column(Modifier.width(ShelfSizes.PosterWidth)) {
    FocusableCard(
      onClick = onClick,
      modifier =
        modifier
          .fillMaxWidth()
          .aspectRatio(2f / 3f)
          .semantics { contentDescription = "${item.displayTitle}, $meta" }
          .testTag("library-${item.id}"),
    ) {
      PosterImage(null, item.displayTitle, Modifier.fillMaxSize())
    }
    Text(
      item.displayTitle,
      style = MaterialTheme.typography.labelLarge,
      color = ShelfColors.OnSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(top = ShelfSpacing.S),
    )
    Text(meta, style = MaterialTheme.typography.labelMedium, color = ShelfColors.OnSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}
