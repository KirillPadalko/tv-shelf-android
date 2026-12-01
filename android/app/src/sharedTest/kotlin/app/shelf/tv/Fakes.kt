package app.shelf.tv

import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.CollectionSummary
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.GenerationRequest
import app.shelf.tv.domain.JobStatus
import app.shelf.tv.domain.Media
import app.shelf.tv.domain.MediaType
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.Preview
import app.shelf.tv.domain.PreviewAdded
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.domain.WatchStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

fun media(title: String, year: Int? = 2000, poster: String? = null) =
  Media(
    id = "m-$title", title = title, originalTitle = null, year = year, mediaType = MediaType.MOVIE,
    overview = null, posterUrl = poster, backdropUrl = null, genres = emptyList(), runtimeMinutes = null,
    countries = emptyList(), verified = false, isDemo = true, ratings = emptyList(),
  )

fun item(
  title: String,
  status: WatchStatus = WatchStatus.UNWATCHED,
  pinned: Boolean = false,
  order: Int = 0,
) = CollectionItem("i-$title", media(title), order, status, pinned, "причина")

fun summary(id: String, title: String = id, pinned: Boolean = false, count: Int = 3, watched: Int = 0) =
  CollectionSummary(id, title, "", pinned, 0, true, count, watched, emptyList(), 1)

fun detail(id: String, items: List<CollectionItem>) =
  CollectionDetail(
    summary(id, count = items.size, watched = items.count { it.watchStatus == WatchStatus.WATCHED }),
    "запрос", "запрос", items,
  )

fun job(
  id: String = "job-1",
  status: JobStatus = JobStatus.READY,
  op: Operation = Operation.CREATE,
  added: List<String> = listOf("A", "B"),
  error: String? = null,
) =
  GenerationJob(
    id, status, op, if (status == JobStatus.FAILED) "ERR" else null, error,
    if (status == JobStatus.READY)
      Preview("Подборка", "описание", true, added.map { PreviewAdded("demo:$it", it, 2000, null, "почему", false) }, emptyList(), 0, emptyList())
    else null,
  )

/** Репозиторий в памяти: хранит состояние во flow и записывает вызовы. */
class FakeRepository : ShelfRepository {
  val collectionsFlow = MutableStateFlow<List<CollectionSummary>>(emptyList())
  val details = MutableStateFlow<Map<String, CollectionDetail>>(emptyMap())
  override val collections: Flow<List<CollectionSummary>> = collectionsFlow

  var refreshResult: Result<Unit> = Result.success(Unit)
  var mutationResult: Result<Unit> = Result.success(Unit)
  val calls = mutableListOf<String>()

  val generationQueue = ArrayDeque<Result<GenerationJob>>()
  var startResult: Result<GenerationJob> = Result.success(job(status = JobStatus.RUNNING))
  var applyResult: Result<String> = Result.success("new-collection")
  var lastRequest: GenerationRequest? = null
  var suggestionsResult: Result<List<String>> = Result.success(listOf("Только до 2000 года", "Без мрачных сюжетов"))
  val suggestCalls = mutableListOf<Triple<String, Operation, String?>>()
  /** Если задан, ответ на подсказки приходит только после его завершения (для проверки «загрузки»). */
  var suggestGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
  var lastAccepted: List<String> = emptyList()
  var lastExcluded: List<String> = emptyList()

  override fun collection(id: String): Flow<CollectionDetail?> = details.map { it[id] }

  override suspend fun refreshCollections(): Result<Unit> {
    calls += "refreshCollections"
    return refreshResult
  }

  override suspend fun refreshCollection(id: String): Result<Unit> {
    calls += "refreshCollection:$id"
    return refreshResult
  }

  override suspend fun setWatchStatus(collectionId: String, itemId: String, status: WatchStatus): Result<Unit> {
    calls += "watch:$itemId:$status"
    if (mutationResult.isSuccess) {
      details.value = details.value.mapValues { (_, d) ->
        d.copy(items = d.items.map { if (it.id == itemId) it.copy(watchStatus = status) else it })
      }
    }
    return mutationResult
  }

  override suspend fun setItemPinned(collectionId: String, itemId: String, pinned: Boolean): Result<Unit> {
    calls += "pin:$itemId:$pinned"
    return mutationResult
  }

  override suspend fun excludeItem(collectionId: String, itemId: String): Result<Unit> {
    calls += "exclude:$itemId"
    if (mutationResult.isSuccess) {
      details.value = details.value.mapValues { (_, d) -> d.copy(items = d.items.filterNot { it.id == itemId }) }
    }
    return mutationResult
  }

  override suspend fun reorderItems(collectionId: String, ids: List<String>): Result<Unit> {
    calls += "reorderItems:${ids.joinToString(",")}"
    return mutationResult
  }

  override suspend fun renameCollection(id: String, title: String): Result<Unit> {
    calls += "rename:$title"
    return mutationResult
  }

  override suspend fun setCollectionPinned(id: String, pinned: Boolean): Result<Unit> {
    calls += "pinCollection:$id:$pinned"
    return mutationResult
  }

  override suspend fun reorderCollections(ids: List<String>): Result<Unit> {
    calls += "reorderCollections:${ids.joinToString(",")}"
    return mutationResult
  }

  override suspend fun deleteCollection(id: String): Result<Unit> {
    calls += "delete:$id"
    return mutationResult
  }

  override suspend fun startGeneration(request: GenerationRequest, idempotencyKey: String): Result<GenerationJob> {
    lastRequest = request
    calls += "start"
    return startResult
  }

  override suspend fun suggestRefinements(
    query: String,
    operation: Operation,
    collectionId: String?,
  ): Result<List<String>> {
    suggestCalls += Triple(query, operation, collectionId)
    suggestGate?.await()
    return suggestionsResult
  }

  override suspend fun generation(id: String): Result<GenerationJob> {
    calls += "poll"
    return generationQueue.removeFirstOrNull() ?: Result.failure(ShelfError.Network())
  }

  override suspend fun cancelGeneration(id: String): Result<Unit> {
    calls += "cancel:$id"
    return Result.success(Unit)
  }

  override suspend fun applyGeneration(id: String, acceptedRemovals: List<String>, excludeAdded: List<String>): Result<String> {
    calls += "apply:$id"
    lastAccepted = acceptedRemovals
    lastExcluded = excludeAdded
    return applyResult
  }
}

fun libItem(
  id: Int,
  title: String,
  resolution: String? = "1920x1080",
  size: Long = 2_000_000_000,
  duration: Double? = 7200.0,
) = app.shelf.tv.domain.LibraryItem(id, title, "$title.mkv", size, "1080P", resolution, duration)

/** Настройки сервера в памяти. */
class FakeServerSettings(initial: String? = null) : app.shelf.tv.data.home.ServerSettings {
  private val state = MutableStateFlow(initial)
  override val serverUrl: kotlinx.coroutines.flow.StateFlow<String?> = state
  override fun setServerUrl(url: String?) { state.value = url }
}

/** Домашний сервер в памяти: список, результат проверки и стриминга задаются тестом. */
class FakeHomeServer(configured: Boolean = true) : app.shelf.tv.data.home.HomeServerRepository {
  private val url = MutableStateFlow(if (configured) "http://192.168.1.50:8000" else null)
  private val items = MutableStateFlow<List<app.shelf.tv.domain.LibraryItem>>(emptyList())
  override val serverUrl: kotlinx.coroutines.flow.StateFlow<String?> = url
  override val library: kotlinx.coroutines.flow.StateFlow<List<app.shelf.tv.domain.LibraryItem>> = items

  var libraryResult: Result<List<app.shelf.tv.domain.LibraryItem>> = Result.success(emptyList())
  var checkResult: Result<Unit> = Result.success(Unit)
  var streamError: ShelfError? = null
  val calls = mutableListOf<String>()
  /** Если задан, `prepareStream` ждёт его завершения (проверка состояния «открываем»). */
  var streamGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

  override suspend fun refreshLibrary(): Result<List<app.shelf.tv.domain.LibraryItem>> {
    calls += "refresh"
    if (url.value == null) return Result.failure(ShelfError.HomeServerNotConfigured())
    return libraryResult.onSuccess { items.value = it }
  }

  override suspend fun checkServer(url: String): Result<Unit> {
    calls += "check:$url"
    return checkResult
  }

  override fun saveServerUrl(url: String?) {
    calls += "save:$url"
    if (url != this.url.value) items.value = emptyList()
    this.url.value = url
  }

  override suspend fun prepareStream(item: app.shelf.tv.domain.LibraryItem): Result<String> {
    calls += "stream:${item.id}"
    streamGate?.await()
    return streamError?.let { Result.failure(it) } ?: Result.success("${url.value}/api/library/${item.id}/stream")
  }
}

/** Плеер-заглушка: запоминает, что запускали. */
class FakePlayer(var available: Boolean = true) : app.shelf.tv.ui.player.PlayerLauncher {
  val played = mutableListOf<Pair<String, String>>()
  override fun play(url: String, title: String): Boolean {
    if (available) played += url to title
    return available
  }
}
