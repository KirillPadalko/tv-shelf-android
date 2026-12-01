package app.shelf.tv

import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.JobStatus
import app.shelf.tv.domain.Operation

class FakeContainer(
  override val repository: ShelfRepository,
  override val homeServer: FakeHomeServer = FakeHomeServer(configured = false),
  val player: FakePlayer = FakePlayer(),
) : AppContainer {
  override val playback: app.shelf.tv.ui.player.Playback = app.shelf.tv.ui.player.Playback(homeServer, player)
}

/**
 * Репозиторий для UI-тестов: поведение [FakeRepository] плюс «настоящее» применение
 * генерации — сохранённая подборка появляется на витрине.
 */
class ScriptedRepository(
  val inner: FakeRepository = FakeRepository(),
  private val newCollectionId: String = "new-collection",
) : ShelfRepository by inner {

  init {
    inner.startResult = Result.success(readyJob())
  }

  fun readyJob(titles: List<String> = listOf("Альфа", "Бета")): GenerationJob =
    job(status = JobStatus.READY, op = Operation.CREATE, added = titles)

  /** Предпросмотр пересборки: два новых произведения и одно предлагаемое к удалению. */
  fun rebuildJob(): GenerationJob =
    GenerationJob(
      id = "job-rebuild", status = JobStatus.READY, operation = Operation.REBUILD,
      errorCode = null, errorMessage = null,
      preview = app.shelf.tv.domain.Preview(
        title = "Подборка", description = "описание", isDemo = true,
        added = listOf("Дельта", "Эпсилон").map {
          app.shelf.tv.domain.PreviewAdded("demo:$it", it, 2001, null, "почему", false)
        },
        removed = listOf(app.shelf.tv.domain.PreviewRemoved("i-Бета", "Бета", 1999, "нет в новой версии", false)),
        keptCount = 2, warnings = emptyList(),
      ),
    )

  fun seed(id: String, title: String, items: List<app.shelf.tv.domain.CollectionItem>, pinned: Boolean = false) {
    val d = detail(id, items)
    inner.details.value += id to d.copy(summary = d.summary.copy(title = title, isPinned = pinned))
    inner.collectionsFlow.value += d.summary.copy(title = title, isPinned = pinned)
  }

  override suspend fun applyGeneration(
    id: String,
    acceptedRemovals: List<String>,
    excludeAdded: List<String>,
  ): Result<String> {
    val titles =
      (inner.startResult.getOrNull()?.preview?.added ?: emptyList())
        .filterNot { it.key in excludeAdded }
        .map { it.title }
    seed(newCollectionId, "Подборка", titles.map { item(it) })
    inner.calls += "apply:$id"
    inner.lastExcluded = excludeAdded
    inner.lastAccepted = acceptedRemovals
    return Result.success(newCollectionId)
  }
}
