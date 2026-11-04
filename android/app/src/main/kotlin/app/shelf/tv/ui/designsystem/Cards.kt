@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/** «TMDB 8.2» — рейтинг с указанием источника; null, если подтверждённого рейтинга нет. */
fun CollectionItem.ratingLabel(): String? =
  media.ratings.firstOrNull()?.let { "${it.source.uppercase()} ${"%.1f".format(it.value)}" }

private val BottomScrim =
  Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))

/**
 * Плитка произведения: крупный постер, под ним название и иконка-глаз «просмотрено».
 * OK на постере открывает детали, OK на глазе переключает отметку, удержание OK на постере — меню.
 */
@Composable
fun PosterTile(
  item: CollectionItem,
  onClick: () -> Unit,
  onToggleWatched: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
) {
  val watched = item.watchStatus == WatchStatus.WATCHED
  val description =
    buildString {
      append(item.media.title)
      item.media.year?.let { append(", $it") }
      if (watched) append(", просмотрено")
    }
  Column(Modifier.width(ShelfSizes.PosterWidth)) {
    ShelfSurface(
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
    Row(
      Modifier.fillMaxWidth().padding(top = ShelfSpacing.S),
      verticalAlignment = Alignment.CenterVertically,
    ) {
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

/** Обложка коллекции из 2–3 постеров разного масштаба или нейтральная заглушка. */
@Composable
fun CollectionCover(posters: List<String>, title: String, modifier: Modifier = Modifier) {
  Box(
    modifier.background(
      Brush.horizontalGradient(listOf(ShelfColors.PosterPlaceholderA, ShelfColors.PosterPlaceholderB))
    ),
    contentAlignment = Alignment.BottomCenter,
  ) {
    if (posters.isEmpty()) {
      Text(
        text = title.firstOrNull()?.uppercase() ?: "•",
        color = ShelfColors.Accent.copy(alpha = 0.55f),
        style = MaterialTheme.typography.displaySmall,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp).testTag("cover-placeholder"),
      )
    } else {
      // Высоты 62% / 90% / 76%: центральный постер крупнее боковых.
      val heights = listOf(0.62f, 0.9f, 0.76f)
      val ordered = if (posters.size == 1) listOf(posters[0]) else posters.take(3)
      val order = if (ordered.size == 3) listOf(1, 0, 2) else ordered.indices.toList()
      Row(
        Modifier.fillMaxSize().padding(top = ShelfSpacing.S, bottom = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
      ) {
        order.forEachIndexed { slot, idx ->
          val h = if (ordered.size == 3) heights[slot] else if (ordered.size == 1) 0.95f else 0.85f - 0.1f * slot
          Box(Modifier.fillMaxHeightFraction(h).aspectRatio23().clip(RoundedCornerShape(6.dp))) {
            PosterImage(ordered[idx], title, Modifier.fillMaxSize())
          }
        }
      }
    }
  }
}

private fun Modifier.fillMaxHeightFraction(f: Float): Modifier = this.then(Modifier.fillMaxHeight(f))

private fun Modifier.aspectRatio23(): Modifier = this.then(Modifier.aspectRatio(2f / 3f))

@Composable
fun CollectionCard(
  collection: CollectionSummary,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
) {
  val description =
    "${collection.title}, ${collection.itemCount} произведений, просмотрено ${collection.watchedCount}"
  ShelfSurface(
    onClick = onClick,
    onLongClick = onLongClick,
    modifier =
      modifier
        .width(ShelfSizes.CollectionCardWidth)
        .height(ShelfSizes.CollectionCardHeight)
        .semantics { contentDescription = description }
        .testTag("collection-${collection.id}"),
  ) {
    CollectionCover(collection.coverPosters, collection.title, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(BottomScrim))
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(ShelfSpacing.M)) {
      Text(
        collection.title,
        style = MaterialTheme.typography.titleMedium,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        "${collection.itemCount} · просмотрено ${collection.watchedCount}",
        style = MaterialTheme.typography.labelMedium,
        color = ShelfColors.OnSurfaceMuted,
      )
      ShelfProgressBar(collection.progress, Modifier.fillMaxWidth().padding(top = ShelfSpacing.S), height = 4.dp)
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
