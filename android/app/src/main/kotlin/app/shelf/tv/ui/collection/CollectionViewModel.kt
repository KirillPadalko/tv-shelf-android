package app.shelf.tv.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionDetail
import app.shelf.tv.domain.CollectionItem
import app.shelf.tv.domain.ItemFilter
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.domain.filtered
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CollectionUiState(
  val detail: CollectionDetail? = null,
  val filter: ItemFilter = ItemFilter.ALL,
  val loading: Boolean = true,
  val error: String? = null,
  val lastFocusedItemId: String? = null,
  val deleted: Boolean = false,
) {
  val visibleItems: List<CollectionItem> get() = detail?.items?.filtered(filter).orEmpty()
}

class CollectionViewModel(
  private val repository: ShelfRepository,
  private val collectionId: String,
) : ViewModel() {
  private val filter = MutableStateFlow(ItemFilter.ALL)
  private val loading = MutableStateFlow(true)
  private val error = MutableStateFlow<String?>(null)
  private val lastFocused = MutableStateFlow<String?>(null)
  private val deleted = MutableStateFlow(false)

  val uiState: StateFlow<CollectionUiState> =
    combine(repository.collection(collectionId), filter, loading, error, lastFocused) {
        detail, f, busy, err, focus ->
        CollectionUiState(detail, f, busy, err, focus, deleted.value)
      }
      .combine(deleted) { state, gone -> state.copy(deleted = gone) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CollectionUiState())

  fun refresh() {
    viewModelScope.launch {
      loading.value = true
      repository
        .refreshCollection(collectionId)
        .onSuccess { error.value = null }
        .onFailure { error.value = it.message }
      loading.value = false
    }
  }

  fun setFilter(value: ItemFilter) {
    filter.value = value
  }

  fun onFocused(itemId: String) {
    lastFocused.update { itemId }
  }

  fun setWatchStatus(item: CollectionItem, status: WatchStatus) = mutate {
    repository.setWatchStatus(collectionId, item.id, status)
  }

  fun togglePinned(item: CollectionItem) = mutate {
    repository.setItemPinned(collectionId, item.id, !item.isPinned)
  }

  fun exclude(item: CollectionItem) = mutate { repository.excludeItem(collectionId, item.id) }

  /** Сдвигает элемент в полном списке коллекции (а не только в отфильтрованном виде). */
  fun move(item: CollectionItem, delta: Int) = mutate {
    val ids = uiState.value.detail?.items?.map { it.id }?.toMutableList() ?: return@mutate Result.success(Unit)
    val from = ids.indexOf(item.id)
    val to = (from + delta).coerceIn(0, ids.lastIndex)
    if (from == -1 || from == to) return@mutate Result.success(Unit)
    ids.add(to, ids.removeAt(from))
    repository.reorderItems(collectionId, ids)
  }

  fun rename(title: String) = mutate {
    if (title.isBlank()) Result.success(Unit) else repository.renameCollection(collectionId, title.trim())
  }

  fun deleteCollection() = mutate {
    repository.deleteCollection(collectionId).onSuccess { deleted.value = true }
  }

  fun dismissError() {
    error.value = null
  }

  private fun mutate(block: suspend () -> Result<Unit>) {
    viewModelScope.launch {
      block().onFailure { error.value = it.message }
    }
  }
}
