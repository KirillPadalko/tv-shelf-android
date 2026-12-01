package app.shelf.tv.ui.player

import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.domain.LibraryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

const val HOME_SERVER_NOT_SET =
  "Укажите адрес домашнего сервера: на главном экране «⋮» → «Настройки сервера»"

/**
 * Запуск просмотра для экранов: следит за состоянием «открываем…» и коротким сообщением об
 * ошибке. Один запуск за раз; повторные нажатия, пока идёт проверка потока, игнорируются.
 */
class PlaybackController(
  private val scope: CoroutineScope,
  private val homeServer: HomeServerRepository,
  private val playback: Playback,
  private val messageMillis: Long = 6_000,
) {
  private val _opening = MutableStateFlow(false)
  val opening: StateFlow<Boolean> = _opening.asStateFlow()

  private val _message = MutableStateFlow<String?>(null)
  val message: StateFlow<String?> = _message.asStateFlow()

  private var clearJob: Job? = null

  fun post(text: String) {
    _message.value = text
    clearJob?.cancel()
    clearJob =
      scope.launch {
        delay(messageMillis)
        if (_message.value == text) _message.value = null
      }
  }

  /** Запускает конкретный фильм библиотеки. */
  fun play(item: LibraryItem) = launchPlayback(notFound = "") { item }

  /**
   * Выбирает фильм из актуальной библиотеки (при необходимости загружает её) и запускает его.
   * [notFound] — текст, если подходящего фильма нет.
   */
  fun playFirst(notFound: String, pick: (List<LibraryItem>) -> LibraryItem?) = launchPlayback(notFound, pick)

  private fun launchPlayback(notFound: String, pick: (List<LibraryItem>) -> LibraryItem?) {
    if (_opening.value) return
    _opening.value = true
    _message.value = null
    scope.launch {
      try {
        if (homeServer.serverUrl.value == null) return@launch post(HOME_SERVER_NOT_SET)
        if (homeServer.library.value.isEmpty()) {
          homeServer.refreshLibrary().onFailure { return@launch post(it.message ?: "Не удалось загрузить библиотеку") }
        }
        val item = pick(homeServer.library.value) ?: return@launch post(notFound)
        val result = playback.play(item)
        if (result is PlaybackResult.Failed) post(result.message)
      } finally {
        _opening.value = false
      }
    }
  }
}
