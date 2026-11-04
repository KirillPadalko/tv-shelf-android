package app.shelf.tv.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.repo.ShelfRepository
import app.shelf.tv.domain.CollectionSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
  val collections: List<CollectionSummary> = emptyList(),
  val refreshing: Boolean = true,
  val error: String? = null,
  val lastFocusedId: String? = null,
) {
  val pinned: List<CollectionSummary> get() = collections.filter { it.isPinned }
  val others: List<CollectionSummary> get() = collections.filterNot { it.isPinned }

  /** Первичная загрузка без кэша: показываем индикатор вместо «пустой» витрины. */
  val isInitialLoading: Boolean get() = refreshing && collections.isEmpty() && error == null
}

class HomeViewModel(private val repository: ShelfRepository) : ViewModel() {
  private val refreshing = MutableStateFlow(true)
  private val error = MutableStateFlow<String?>(null)
  private val lastFocused = MutableStateFlow<String?>(null)

  val uiState: StateFlow<HomeUiState> =
    combine(repository.collections, refreshing, error, lastFocused) { list, busy, err, focus ->
        HomeUiState(list, busy, err, focus)
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

  fun refresh() {
    viewModelScope.launch {
      refreshing.value = true
      repository
        .refreshCollections()
        .onSuccess { error.value = null }
        .onFailure { error.value = it.message }
      refreshing.value = false
    }
  }

  fun onFocused(collectionId: String) {
    lastFocused.update { collectionId }
  }

  fun togglePin(collection: CollectionSummary) = mutate {
    repository.setCollectionPinned(collection.id, !collection.isPinned)
  }

  /** Сдвигает коллекцию в пределах её ряда (закреплённые / остальные) на [delta] позиций. */
  fun move(collection: CollectionSummary, delta: Int) = mutate {
    val state = uiState.value
    val group = if (collection.isPinned) state.pinned else state.others
    val ids = group.map { it.id }.toMutableList()
    val from = ids.indexOf(collection.id)
    val to = (from + delta).coerceIn(0, ids.lastIndex)
    if (from == -1 || from == to) return@mutate Result.success(Unit)
    ids.add(to, ids.removeAt(from))
    val full = if (collection.isPinned) ids + state.others.map { it.id } else state.pinned.map { it.id } + ids
    repository.reorderCollections(full)
  }

  fun delete(collection: CollectionSummary) = mutate { repository.deleteCollection(collection.id) }

  private fun mutate(block: suspend () -> Result<Unit>) {
    viewModelScope.launch { block().onFailure { error.value = it.message } }
  }
}
