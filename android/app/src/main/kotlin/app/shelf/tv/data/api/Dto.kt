package app.shelf.tv.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RatingDto(
  val source: String,
  val value: Double,
  @SerialName("scale_max") val scaleMax: Double,
  val votes: Int? = null,
)

@Serializable
data class MediaDto(
  val id: String,
  val title: String,
  @SerialName("original_title") val originalTitle: String? = null,
  @SerialName("release_year") val releaseYear: Int? = null,
  @SerialName("media_type") val mediaType: String = "movie",
  val overview: String? = null,
  @SerialName("poster_url") val posterUrl: String? = null,
  @SerialName("backdrop_url") val backdropUrl: String? = null,
  val genres: List<String> = emptyList(),
  val runtime: Int? = null,
  val countries: List<String> = emptyList(),
  val verified: Boolean = false,
  @SerialName("is_demo") val isDemo: Boolean = false,
  val ratings: List<RatingDto> = emptyList(),
)

@Serializable
data class ItemDto(
  val id: String,
  val media: MediaDto,
  @SerialName("sort_order") val sortOrder: Int,
  @SerialName("watch_status") val watchStatus: String,
  @SerialName("is_pinned") val isPinned: Boolean = false,
  @SerialName("is_excluded") val isExcluded: Boolean = false,
  @SerialName("relevance_reason") val relevanceReason: String? = null,
)

@Serializable
data class CollectionSummaryDto(
  val id: String,
  val title: String,
  val description: String = "",
  @SerialName("is_pinned") val isPinned: Boolean = false,
  @SerialName("sort_order") val sortOrder: Int = 0,
  @SerialName("is_demo") val isDemo: Boolean = false,
  @SerialName("item_count") val itemCount: Int = 0,
  @SerialName("watched_count") val watchedCount: Int = 0,
  @SerialName("cover_posters") val coverPosters: List<String> = emptyList(),
  val version: Int = 1,
)

@Serializable
data class CollectionDetailDto(
  val id: String,
  val title: String,
  val description: String = "",
  @SerialName("is_pinned") val isPinned: Boolean = false,
  @SerialName("sort_order") val sortOrder: Int = 0,
  @SerialName("is_demo") val isDemo: Boolean = false,
  @SerialName("item_count") val itemCount: Int = 0,
  @SerialName("watched_count") val watchedCount: Int = 0,
  @SerialName("cover_posters") val coverPosters: List<String> = emptyList(),
  val version: Int = 1,
  @SerialName("original_prompt") val originalPrompt: String = "",
  @SerialName("current_prompt") val currentPrompt: String = "",
  val items: List<ItemDto> = emptyList(),
)

@Serializable
data class PageDto<T>(
  val items: List<T>,
  @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class CollectionPatchDto(
  val title: String? = null,
  val description: String? = null,
  @SerialName("is_pinned") val isPinned: Boolean? = null,
)

@Serializable
data class ItemPatchDto(
  @SerialName("watch_status") val watchStatus: String? = null,
  @SerialName("is_pinned") val isPinned: Boolean? = null,
  @SerialName("is_excluded") val isExcluded: Boolean? = null,
)

@Serializable data class ReorderDto(val ids: List<String>)

@Serializable
data class GenerationRequestDto(
  val operation: String,
  @SerialName("collection_id") val collectionId: String? = null,
  val prompt: String = "",
  val count: Int? = null,
  @SerialName("media_types") val mediaTypes: List<String> = emptyList(),
)

@Serializable
data class SuggestionRequestDto(
  val operation: String,
  @SerialName("collection_id") val collectionId: String? = null,
  val query: String = "",
  val count: Int = 5,
)

@Serializable data class SuggestionsDto(val suggestions: List<String> = emptyList())

@Serializable
data class PreviewEntryDto(
  val title: String,
  @SerialName("release_year") val releaseYear: Int? = null,
  @SerialName("poster_url") val posterUrl: String? = null,
  val verified: Boolean = false,
)

@Serializable
data class PreviewAddedDto(
  val key: String,
  @SerialName("relevance_reason") val relevanceReason: String = "",
  val entry: PreviewEntryDto,
)

@Serializable
data class PreviewRemovedDto(
  @SerialName("item_id") val itemId: String,
  val title: String,
  val year: Int? = null,
  val reason: String = "",
  val watched: Boolean = false,
)

@Serializable
data class PreviewDto(
  @SerialName("collection_title") val collectionTitle: String = "",
  val description: String = "",
  @SerialName("is_demo") val isDemo: Boolean = false,
  val added: List<PreviewAddedDto> = emptyList(),
  val removed: List<PreviewRemovedDto> = emptyList(),
  @SerialName("kept_count") val keptCount: Int = 0,
  val warnings: List<String> = emptyList(),
)

@Serializable
data class GenerationDto(
  val id: String,
  val status: String,
  val operation: String,
  @SerialName("error_code") val errorCode: String? = null,
  @SerialName("error_message") val errorMessage: String? = null,
  val preview: PreviewDto? = null,
)

@Serializable
data class ApplyDto(
  @SerialName("accepted_removals") val acceptedRemovals: List<String> = emptyList(),
  @SerialName("exclude_added") val excludeAdded: List<String> = emptyList(),
)

@Serializable
data class ErrorEnvelope(val error: ErrorBody)

@Serializable
data class ErrorBody(val code: String = "UNKNOWN", val message: String = "")
