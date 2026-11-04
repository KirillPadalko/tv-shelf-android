package app.shelf.tv.domain

enum class WatchStatus { UNWATCHED, WATCHED, WATCHLIST }

enum class MediaType(val apiValue: String) {
  MOVIE("movie"),
  TV("tv"),
  ANIMATION("animation");

  companion object {
    fun fromApi(value: String): MediaType = entries.firstOrNull { it.apiValue == value } ?: MOVIE
  }
}

data class Rating(val source: String, val value: Double, val scaleMax: Double, val votes: Int?)

data class Media(
  val id: String,
  val title: String,
  val originalTitle: String?,
  val year: Int?,
  val mediaType: MediaType,
  val overview: String?,
  val posterUrl: String?,
  val backdropUrl: String?,
  val genres: List<String>,
  val runtimeMinutes: Int?,
  val countries: List<String>,
  val verified: Boolean,
  val isDemo: Boolean,
  val ratings: List<Rating>,
)

data class CollectionItem(
  val id: String,
  val media: Media,
  val sortOrder: Int,
  val watchStatus: WatchStatus,
  val isPinned: Boolean,
  val relevanceReason: String?,
)

data class CollectionSummary(
  val id: String,
  val title: String,
  val description: String,
  val isPinned: Boolean,
  val sortOrder: Int,
  val isDemo: Boolean,
  val itemCount: Int,
  val watchedCount: Int,
  val coverPosters: List<String>,
  val version: Int,
) {
  val progress: Float
    get() = if (itemCount == 0) 0f else watchedCount.toFloat() / itemCount
}

data class CollectionDetail(
  val summary: CollectionSummary,
  val originalPrompt: String,
  val currentPrompt: String,
  val items: List<CollectionItem>,
) {
  /** Прогресс считается по загруженным активным элементам: исключённых в списке нет. */
  val watchedCount: Int get() = items.count { it.watchStatus == WatchStatus.WATCHED }
  val totalCount: Int get() = items.size
  val progress: Float get() = if (totalCount == 0) 0f else watchedCount.toFloat() / totalCount
}

enum class ItemFilter {
  ALL,
  UNWATCHED,
  WATCHED,
  WATCHLIST;

  fun matches(status: WatchStatus): Boolean =
    when (this) {
      ALL -> true
      UNWATCHED -> status == WatchStatus.UNWATCHED
      WATCHED -> status == WatchStatus.WATCHED
      WATCHLIST -> status == WatchStatus.WATCHLIST
    }
}

fun List<CollectionItem>.filtered(filter: ItemFilter): List<CollectionItem> =
  filter { filter.matches(it.watchStatus) }

enum class Operation(val apiValue: String) {
  CREATE("create"),
  APPEND("append"),
  REFINE("refine"),
  REBUILD("rebuild"),
}

enum class JobStatus { PENDING, RUNNING, READY, FAILED, APPLIED, CANCELLED;
  val isFinished: Boolean get() = this != PENDING && this != RUNNING
}

data class GenerationRequest(
  val operation: Operation,
  val prompt: String,
  val collectionId: String? = null,
  val count: Int? = null,
  val mediaTypes: List<MediaType> = emptyList(),
)

data class PreviewAdded(
  val key: String,
  val title: String,
  val year: Int?,
  val posterUrl: String?,
  val reason: String,
  val verified: Boolean,
)

data class PreviewRemoved(
  val itemId: String,
  val title: String,
  val year: Int?,
  val reason: String,
  val watched: Boolean,
)

data class Preview(
  val title: String,
  val description: String,
  val isDemo: Boolean,
  val added: List<PreviewAdded>,
  val removed: List<PreviewRemoved>,
  val keptCount: Int,
  val warnings: List<String>,
)

data class GenerationJob(
  val id: String,
  val status: JobStatus,
  val operation: Operation,
  val errorCode: String?,
  val errorMessage: String?,
  val preview: Preview?,
)

/** Ошибка слоя данных с понятным для пользователя текстом. */
sealed class ShelfError(message: String) : Exception(message) {
  class Network(message: String = "Нет связи с сервером") : ShelfError(message)
  class Server(val code: String, message: String, val status: Int) : ShelfError(message)
  class Unexpected(message: String = "Что-то пошло не так") : ShelfError(message)
}
