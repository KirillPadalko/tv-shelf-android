package app.shelf.tv.ui.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.GenerationJob
import app.shelf.tv.domain.GenerationRequest
import app.shelf.tv.domain.JobStatus
import app.shelf.tv.domain.MediaType
import app.shelf.tv.domain.Operation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class TypeChoice(val label: String, val types: List<MediaType>) {
  ALL("Всё", emptyList()),
  MOVIES("Фильмы", listOf(MediaType.MOVIE)),
  SERIES("Сериалы", listOf(MediaType.TV)),
  ANIMATION("Анимация", listOf(MediaType.ANIMATION)),
}

sealed interface CreateStage {
  data object Form : CreateStage

  data object Running : CreateStage

  data class Preview(val job: GenerationJob) : CreateStage

  data object Applying : CreateStage
}

data class CreateUiState(
  val operation: Operation = Operation.CREATE,
  val collectionId: String? = null,
  val query: String = "",
  val typeChoice: TypeChoice = TypeChoice.ALL,
  val count: Int = 12,
  val stage: CreateStage = CreateStage.Form,
  /** Ключи добавляемых произведений, которые пользователь убрал из предпросмотра. */
  val dropped: Set<String> = emptySet(),
  /** id существующих элементов, удаление которых пользователь подтвердил. */
  val acceptedRemovals: Set<String> = emptySet(),
  val error: String? = null,
  val finishedCollectionId: String? = null,
  /** Варианты, как дополнить запрос (по кнопке «Подсказать уточнения»). */
  val suggestions: List<String> = emptyList(),
  val suggesting: Boolean = false,
  val suggestError: String? = null,
) {
  /** Подсказки доступны, пока идёт ввод; при пересборке текста нет, подсказывать нечего. */
  val canSuggest: Boolean get() = stage == CreateStage.Form && !suggesting && operation != Operation.REBUILD
  val needsText: Boolean get() = operation == Operation.CREATE || operation == Operation.REFINE
  val minLength: Int get() = if (operation == Operation.CREATE) 3 else 1
  val canSubmit: Boolean get() = !needsText || query.trim().length >= minLength
}

private const val MIN_REBUILD_COUNT = 6
private const val MAX_SUGGESTIONS = 6

private val detachedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class CreateViewModel(
  private val repository: ShelfRepository,
  collectionId: String?,
  private val pollIntervalMs: Long = 1_000,
  private val timeoutMs: Long = 150_000,
) : ViewModel() {
  private val _state =
    MutableStateFlow(
      CreateUiState(
        operation = if (collectionId == null) Operation.CREATE else Operation.APPEND,
        collectionId = collectionId,
        count = if (collectionId == null) 12 else 5,
      )
    )
  val state: StateFlow<CreateUiState> = _state.asStateFlow()

  private var pollJob: Job? = null
  private var suggestJob: Job? = null
  private var jobId: String? = null
  private var pendingKey: String? = null

  fun setQuery(value: String) = _state.update { it.copy(query = value, error = null) }

  fun setType(choice: TypeChoice) = _state.update { it.copy(typeChoice = choice) }

  fun setCount(count: Int) = _state.update { it.copy(count = count) }

  fun setOperation(op: Operation) =
    _state.update { it.copy(operation = op, error = null, suggestions = emptyList(), suggestError = null) }

  /**
   * Просит у сервера 4–6 вариантов уточнения. Один запрос за раз и только по нажатию кнопки: каждый
   * вызов стоит денег и времени, поэтому на каждый символ подсказки не запрашиваем.
   */
  fun suggest() {
    val s = _state.value
    if (!s.canSuggest) return
    _state.update { it.copy(suggesting = true, suggestError = null, suggestions = emptyList()) }
    suggestJob =
      viewModelScope.launch {
        val result = repository.suggestRefinements(s.query.trim(), s.operation, s.collectionId)
        _state.update {
          result.fold(
            onSuccess = { list -> it.copy(suggesting = false, suggestions = list.take(MAX_SUGGESTIONS)) },
            onFailure = { e -> it.copy(suggesting = false, suggestError = e.message ?: "Не удалось получить подсказки") },
          )
        }
      }
  }

  /** Выбранный вариант целиком заменяет текст запроса. */
  fun applySuggestion(text: String) =
    _state.update { it.copy(query = text, suggestions = emptyList(), suggestError = null, error = null) }

  fun submit() {
    val s = _state.value
    if (!s.canSubmit || s.stage != CreateStage.Form) return
    val key = pendingKey ?: UUID.randomUUID().toString().also { pendingKey = it }
    _state.update { it.copy(stage = CreateStage.Running, error = null) }
    pollJob =
      viewModelScope.launch {
        val request =
          GenerationRequest(
            operation = s.operation,
            prompt = s.query.trim(),
            collectionId = s.collectionId,
            count = requestedCount(s),
            mediaTypes = s.typeChoice.types,
          )
        val job =
          repository.startGeneration(request, key).getOrElse {
            fail(it.message ?: "Не удалось начать генерацию")
            return@launch
          }
        jobId = job.id
        pendingKey = null
        poll(job)
      }
  }

  /** Для пересборки размер новой версии равен текущему размеру коллекции. */
  private suspend fun requestedCount(s: CreateUiState): Int? {
    if (s.operation != Operation.REBUILD || s.collectionId == null) return s.count
    val size = repository.collection(s.collectionId).first()?.totalCount ?: return null
    return size.coerceAtLeast(MIN_REBUILD_COUNT)
  }

  private suspend fun poll(first: GenerationJob) {
    var job = first
    var waited = 0L
    var failures = 0
    while (!job.status.isFinished) {
      if (waited >= timeoutMs) {
        fail("Генерация занимает слишком долго. Попробуйте ещё раз.")
        return
      }
      delay(pollIntervalMs)
      waited += pollIntervalMs
      val next = repository.generation(job.id)
      if (next.isFailure) {
        if (++failures >= 3) {
          fail(next.exceptionOrNull()?.message ?: "Нет связи с сервером")
          return
        }
        continue
      }
      failures = 0
      job = next.getOrThrow()
    }
    when (job.status) {
      JobStatus.READY ->
        _state.update {
          it.copy(stage = CreateStage.Preview(job), dropped = emptySet(), acceptedRemovals = emptySet())
        }
      JobStatus.FAILED -> fail(job.errorMessage ?: "Не удалось составить подборку")
      else -> fail("Генерация отменена")
    }
  }

  private fun fail(message: String) {
    jobId = null
    _state.update { it.copy(stage = CreateStage.Form, error = message) }
  }

  fun toggleDropped(key: String) =
    _state.update { it.copy(dropped = if (key in it.dropped) it.dropped - key else it.dropped + key) }

  fun toggleRemoval(itemId: String) =
    _state.update {
      it.copy(
        acceptedRemovals =
          if (itemId in it.acceptedRemovals) it.acceptedRemovals - itemId else it.acceptedRemovals + itemId
      )
    }

  fun accept() {
    val s = _state.value
    val stage = s.stage as? CreateStage.Preview ?: return
    _state.update { it.copy(stage = CreateStage.Applying, error = null) }
    viewModelScope.launch {
      repository
        .applyGeneration(stage.job.id, s.acceptedRemovals.toList(), s.dropped.toList())
        .onSuccess { id ->
          jobId = null
          _state.update { it.copy(finishedCollectionId = id) }
        }
        .onFailure { e ->
          _state.update { it.copy(stage = stage, error = e.message ?: "Не удалось сохранить") }
        }
    }
  }

  /** Отмена: останавливает опрос и сообщает серверу, что результат не нужен. */
  fun cancel() {
    pollJob?.cancel()
    val id = jobId
    jobId = null
    if (id != null) {
      // Запрос на отмену не должен прерываться вместе с ViewModel.
      detachedScope.launch { repository.cancelGeneration(id) }
    }
    _state.update { it.copy(stage = CreateStage.Form) }
  }

  override fun onCleared() {
    pollJob?.cancel()
    suggestJob?.cancel()
  }
}
