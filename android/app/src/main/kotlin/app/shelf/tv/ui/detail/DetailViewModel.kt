package app.shelf.tv.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.LibraryMatcher
import app.shelf.tv.ui.player.Playback
import app.shelf.tv.ui.player.PlaybackController
import app.shelf.tv.domain.WatchStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailUiState(
  val item: CollectionItem? = null,
  val collectionTitle: String = "",
  val loaded: Boolean = false,
  val error: String? = null,
  /** Идёт проверка потока и запуск плеера. */
  val opening: Boolean = false,
  /** Короткое сообщение о просмотре («нет в библиотеке», «нет плеера» и т.п.). */
  val message: String? = null,
)

class DetailViewModel(
  private val repository: ShelfRepository,
  private val collectionId: String,
  private val itemId: String,
  private val homeServer: HomeServerRepository,
  playback: Playback,
) : ViewModel() {
  private val error = MutableStateFlow<String?>(null)
  private val controller = PlaybackController(viewModelScope, homeServer, playback)

  val uiState: StateFlow<DetailUiState> =
    combine(repository.collection(collectionId), error) { detail, err ->
        DetailUiState(
          item = detail?.items?.firstOrNull { it.id == itemId },
          collectionTitle = detail?.summary?.title.orEmpty(),
          loaded = detail != null,
          error = err,
        )
      }
      .combine(combine(controller.opening, controller.message) { o, m -> o to m }) { state, (opening, message) ->
        state.copy(opening = opening, message = message)
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

  /** Запускает этот фильм из библиотеки домашнего сервера (сопоставление по названию и году). */
  fun watch() {
    val media = uiState.value.item?.media ?: return
    controller.playFirst("«${media.title}» пока нет в вашей библиотеке") { library ->
      LibraryMatcher.find(library, listOfNotNull(media.title, media.originalTitle), media.year)
    }
  }

  fun setStatus(status: WatchStatus) = mutate {
    repository.setWatchStatus(collectionId, itemId, status)
  }

  fun togglePinned(item: CollectionItem) = mutate {
    repository.setItemPinned(collectionId, itemId, !item.isPinned)
  }

  /** После исключения элемент исчезает из потока, экран закрывается по `item == null`. */
  fun exclude() = mutate { repository.excludeItem(collectionId, itemId) }

  private fun mutate(block: suspend () -> Result<Unit>) {
    viewModelScope.launch { block().onFailure { error.value = it.message } }
  }
}
