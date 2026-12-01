package app.shelf.tv.data.repo

import app.shelf.tv.data.api.ApplyDto
import app.shelf.tv.data.api.CollectionPatchDto
import app.shelf.tv.data.api.ErrorEnvelope
import app.shelf.tv.data.api.GenerationRequestDto
import app.shelf.tv.data.api.SuggestionRequestDto
import app.shelf.tv.data.api.ItemPatchDto
import app.shelf.tv.data.api.ReorderDto
import app.shelf.tv.data.api.ShelfApi
import app.shelf.tv.data.api.ShelfJson
import app.shelf.tv.data.db.ShelfDao
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.GenerationRequest
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.domain.WatchStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

class DefaultShelfRepository(
  private val api: ShelfApi,
  private val dao: ShelfDao,
) : ShelfRepository {

  override val collections: Flow<List<CollectionSummary>> =
    dao.observeCollections().map { list -> list.map { it.toSummary() } }

  override fun collection(id: String): Flow<CollectionDetail?> =
    combine(dao.observeCollection(id), dao.observeItems(id)) { c, items ->
      c?.takeIf { it.detailLoaded }?.toDetail(items)
    }

  override suspend fun refreshCollections(): Result<Unit> = call {
    val all = buildList {
      var cursor: String? = null
      do {
        val page = api.collections(cursor = cursor)
        addAll(page.items)
        cursor = page.nextCursor
      } while (cursor != null)
    }
    dao.replaceCollections(all.mapIndexed { index, dto -> dto.toEntity(index) })
  }

  override suspend fun refreshCollection(id: String): Result<Unit> = call {
    try {
      val dto = api.collection(id)
      dao.replaceDetail(dto.toEntity(), dto.items.map { it.toEntity(dto.id) })
    } catch (e: HttpException) {
      if (e.code() == 404) dao.deleteCollection(id) // удалена на сервере
      throw e
    }
  }

  override suspend fun setWatchStatus(
    collectionId: String,
    itemId: String,
    status: WatchStatus,
  ): Result<Unit> = call {
    // Оптимистичное обновление: пульт должен отзываться мгновенно; при ошибке откатываем.
    val previous = dao.item(itemId)?.watchStatus
    dao.setWatchStatus(itemId, status.name)
    try {
      api.patchItem(collectionId, itemId, ItemPatchDto(watchStatus = status.name))
      Unit
    } catch (e: Exception) {
      if (previous != null) dao.setWatchStatus(itemId, previous)
      throw e
    }
  }

  override suspend fun setItemPinned(
    collectionId: String,
    itemId: String,
    pinned: Boolean,
  ): Result<Unit> = call {
    val previous = dao.item(itemId)?.isPinned
    dao.setItemPinned(itemId, pinned)
    try {
      api.patchItem(collectionId, itemId, ItemPatchDto(isPinned = pinned))
      Unit
    } catch (e: Exception) {
      if (previous != null) dao.setItemPinned(itemId, previous)
      throw e
    }
  }

  override suspend fun excludeItem(collectionId: String, itemId: String): Result<Unit> = call {
    api.excludeItem(collectionId, itemId)
    dao.deleteItem(itemId)
    refreshCollection(collectionId) // подтянуть счётчики; сбой сети здесь не отменяет исключение
    Unit
  }

  override suspend fun reorderItems(collectionId: String, ids: List<String>) = call {
    api.reorderItems(collectionId, ReorderDto(ids))
    refreshCollection(collectionId).getOrThrow()
  }

  override suspend fun renameCollection(id: String, title: String) = call {
    api.patchCollection(id, CollectionPatchDto(title = title))
    dao.setTitle(id, title)
  }

  override suspend fun setCollectionPinned(id: String, pinned: Boolean) = call {
    api.patchCollection(id, CollectionPatchDto(isPinned = pinned))
    refreshCollections().getOrThrow()
  }

  override suspend fun reorderCollections(ids: List<String>) = call {
    api.reorderCollections(ReorderDto(ids))
    refreshCollections().getOrThrow()
  }

  override suspend fun deleteCollection(id: String) = call {
    api.deleteCollection(id)
    dao.deleteCollection(id)
  }

  override suspend fun startGeneration(request: GenerationRequest, idempotencyKey: String) = call {
    api
      .startGeneration(
        GenerationRequestDto(
          operation = request.operation.apiValue,
          collectionId = request.collectionId,
          prompt = request.prompt,
          count = request.count,
          mediaTypes = request.mediaTypes.map { it.apiValue },
        ),
        idempotencyKey,
      )
      .toDomain()
  }

  override suspend fun suggestRefinements(
    query: String,
    operation: Operation,
    collectionId: String?,
  ): Result<List<String>> = call {
    api.suggestions(SuggestionRequestDto(operation.apiValue, collectionId, query.trim(), count = 5)).suggestions
  }

  override suspend fun generation(id: String): Result<GenerationJob> = call { api.generation(id).toDomain() }

  override suspend fun cancelGeneration(id: String) = call { api.cancelGeneration(id); Unit }

  override suspend fun applyGeneration(
    id: String,
    acceptedRemovals: List<String>,
    excludeAdded: List<String>,
  ): Result<String> = call {
    val dto = api.applyGeneration(id, ApplyDto(acceptedRemovals, excludeAdded))
    dao.replaceDetail(dto.toEntity(), dto.items.map { it.toEntity(dto.id) })
    refreshCollections() // подтянуть порядок и счётчики витрины
    dto.id
  }

  /** Превращает исключения Retrofit/сети в [ShelfError]; отмену корутины не глотает. */
  private suspend fun <T> call(block: suspend () -> T): Result<T> =
    try {
      Result.success(block())
    } catch (e: CancellationException) {
      throw e
    } catch (e: HttpException) {
      Result.failure(e.toShelfError())
    } catch (e: IOException) {
      Result.failure(ShelfError.Network())
    } catch (e: SerializationException) {
      Result.failure(ShelfError.Unexpected("Сервер вернул непонятный ответ"))
    } catch (e: ShelfError) {
      Result.failure(e)
    } catch (e: Exception) {
      Result.failure(ShelfError.Unexpected(e.message ?: "Что-то пошло не так"))
    }
}

internal fun HttpException.toShelfError(): ShelfError {
  val body = runCatching { response()?.errorBody()?.string() }.getOrNull()
  val parsed =
    body?.let { runCatching { ShelfJson.decodeFromString<ErrorEnvelope>(it).error }.getOrNull() }
  return ShelfError.Server(
    code = parsed?.code ?: "HTTP_${code()}",
    message = parsed?.message?.ifBlank { null } ?: "Ошибка сервера (${code()})",
    status = code(),
  )
}
