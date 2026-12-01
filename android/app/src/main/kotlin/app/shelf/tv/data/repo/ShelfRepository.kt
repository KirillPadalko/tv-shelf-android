package app.shelf.tv.data.repo

import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.GenerationRequest
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.WatchStatus
import kotlinx.coroutines.flow.Flow

/**
 * Единая точка доступа к данным для UI. Реализация хранит кэш в Room и синхронизируется с
 * сервером; ViewModel'и зависят только от этого интерфейса.
 */
interface ShelfRepository {
  val collections: Flow<List<CollectionSummary>>

  fun collection(id: String): Flow<CollectionDetail?>

  suspend fun refreshCollections(): Result<Unit>

  suspend fun refreshCollection(id: String): Result<Unit>

  suspend fun setWatchStatus(collectionId: String, itemId: String, status: WatchStatus): Result<Unit>

  suspend fun setItemPinned(collectionId: String, itemId: String, pinned: Boolean): Result<Unit>

  suspend fun excludeItem(collectionId: String, itemId: String): Result<Unit>

  /** Новый порядок элементов коллекции (id элементов в желаемой последовательности). */
  suspend fun reorderItems(collectionId: String, ids: List<String>): Result<Unit>

  suspend fun renameCollection(id: String, title: String): Result<Unit>

  suspend fun setCollectionPinned(id: String, pinned: Boolean): Result<Unit>

  /** Новый порядок коллекций на витрине (id в желаемой последовательности). */
  suspend fun reorderCollections(ids: List<String>): Result<Unit>

  suspend fun deleteCollection(id: String): Result<Unit>

  suspend fun startGeneration(request: GenerationRequest, idempotencyKey: String): Result<GenerationJob>

  /**
   * Варианты, как дополнить или уточнить введённый запрос (один короткий вызов LLM на сервере).
   * Вызывается только по кнопке пользователя, не на каждый символ.
   */
  suspend fun suggestRefinements(
    query: String,
    operation: Operation,
    collectionId: String?,
  ): Result<List<String>>

  suspend fun generation(id: String): Result<GenerationJob>

  suspend fun cancelGeneration(id: String): Result<Unit>

  /** Принимает результат; возвращает id коллекции. */
  suspend fun applyGeneration(
    id: String,
    acceptedRemovals: List<String>,
    excludeAdded: List<String>,
  ): Result<String>
}
