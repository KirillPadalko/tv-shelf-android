package app.shelf.tv.data.repo

import app.shelf.tv.data.api.CollectionDetailDto
import app.shelf.tv.data.api.CollectionSummaryDto
import app.shelf.tv.data.api.GenerationDto
import app.shelf.tv.data.api.ItemDto
import app.shelf.tv.data.api.RatingDto
import app.shelf.tv.data.api.ShelfJson
import app.shelf.tv.data.db.CollectionEntity
import app.shelf.tv.data.db.ItemEntity
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.JobStatus
import app.shelf.tv.domain.Media
import app.shelf.tv.domain.MediaType
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.Preview
import app.shelf.tv.domain.PreviewAdded
import app.shelf.tv.domain.PreviewRemoved
import app.shelf.tv.domain.Rating
import app.shelf.tv.domain.WatchStatus
import kotlinx.serialization.builtins.ListSerializer

private const val LIST_SEP = "\n"
private const val GENRE_SEP = "|"

private fun watchStatusOf(value: String): WatchStatus =
  runCatching { WatchStatus.valueOf(value) }.getOrDefault(WatchStatus.UNWATCHED)

// ----------------------------------------------------------------------- DTO -> Room
fun CollectionSummaryDto.toEntity(position: Int) =
  CollectionEntity(
    id = id, position = position, title = title, description = description, isPinned = isPinned,
    sortOrder = sortOrder, isDemo = isDemo, itemCount = itemCount, watchedCount = watchedCount,
    coverPosters = coverPosters.joinToString(LIST_SEP), version = version,
  )

fun CollectionDetailDto.toEntity() =
  CollectionEntity(
    id = id, position = 0, title = title, description = description, isPinned = isPinned,
    sortOrder = sortOrder, isDemo = isDemo, itemCount = itemCount, watchedCount = watchedCount,
    coverPosters = coverPosters.joinToString(LIST_SEP), version = version,
    originalPrompt = originalPrompt, currentPrompt = currentPrompt, detailLoaded = true,
  )

fun ItemDto.toEntity(collectionId: String) =
  ItemEntity(
    id = id, collectionId = collectionId, sortOrder = sortOrder, watchStatus = watchStatus,
    isPinned = isPinned, relevanceReason = relevanceReason, mediaId = media.id, title = media.title,
    originalTitle = media.originalTitle, year = media.releaseYear, mediaType = media.mediaType,
    overview = media.overview, posterUrl = media.posterUrl, backdropUrl = media.backdropUrl,
    genres = media.genres.joinToString(GENRE_SEP), runtime = media.runtime,
    countries = media.countries.joinToString(GENRE_SEP), verified = media.verified,
    isDemo = media.isDemo,
    ratingsJson = ShelfJson.encodeToString(ListSerializer(RatingDto.serializer()), media.ratings),
  )

// ---------------------------------------------------------------- Room -> domain
fun CollectionEntity.toSummary() =
  CollectionSummary(
    id = id, title = title, description = description, isPinned = isPinned, sortOrder = sortOrder,
    isDemo = isDemo, itemCount = itemCount, watchedCount = watchedCount,
    coverPosters = if (coverPosters.isEmpty()) emptyList() else coverPosters.split(LIST_SEP),
    version = version,
  )

fun ItemEntity.toDomain(): CollectionItem {
  val ratings =
    runCatching { ShelfJson.decodeFromString(ListSerializer(RatingDto.serializer()), ratingsJson) }
      .getOrDefault(emptyList())
      .map { Rating(it.source, it.value, it.scaleMax, it.votes) }
  return CollectionItem(
    id = id,
    media =
      Media(
        id = mediaId, title = title, originalTitle = originalTitle, year = year,
        mediaType = MediaType.fromApi(mediaType), overview = overview, posterUrl = posterUrl,
        backdropUrl = backdropUrl, genres = genres.split(GENRE_SEP).filter { it.isNotBlank() },
        runtimeMinutes = runtime, countries = countries.split(GENRE_SEP).filter { it.isNotBlank() },
        verified = verified, isDemo = isDemo, ratings = ratings,
      ),
    sortOrder = sortOrder,
    watchStatus = watchStatusOf(watchStatus),
    isPinned = isPinned,
    relevanceReason = relevanceReason,
  )
}

fun CollectionEntity.toDetail(items: List<ItemEntity>) =
  CollectionDetail(
    summary = toSummary(), originalPrompt = originalPrompt, currentPrompt = currentPrompt,
    items = items.map { it.toDomain() },
  )

// ------------------------------------------------------------------ generations
fun GenerationDto.toDomain(): GenerationJob =
  GenerationJob(
    id = id,
    status = runCatching { JobStatus.valueOf(status) }.getOrDefault(JobStatus.FAILED),
    operation = Operation.entries.firstOrNull { it.apiValue == operation } ?: Operation.CREATE,
    errorCode = errorCode,
    errorMessage = errorMessage,
    preview =
      preview?.let { p ->
        Preview(
          title = p.collectionTitle, description = p.description, isDemo = p.isDemo,
          added =
            p.added.map {
              PreviewAdded(
                key = it.key, title = it.entry.title, year = it.entry.releaseYear,
                posterUrl = it.entry.posterUrl, reason = it.relevanceReason,
                verified = it.entry.verified,
              )
            },
          removed =
            p.removed.map { PreviewRemoved(it.itemId, it.title, it.year, it.reason, it.watched) },
          keptCount = p.keptCount,
          warnings = p.warnings,
        )
      },
  )
