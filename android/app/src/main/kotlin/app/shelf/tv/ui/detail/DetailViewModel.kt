package app.shelf.tv.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionItem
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
)

class DetailViewModel(
  private val repository: ShelfRepository,
  private val collectionId: String,
  private val itemId: String,
) : ViewModel() {
  private val error = MutableStateFlow<String?>(null)

  val uiState: StateFlow<DetailUiState> =
    combine(repository.collection(collectionId), error) { detail, err ->
        DetailUiState(
          item = detail?.items?.firstOrNull { it.id == itemId },
          collectionTitle = detail?.summary?.title.orEmpty(),
          loaded = detail != null,
          error = err,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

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
