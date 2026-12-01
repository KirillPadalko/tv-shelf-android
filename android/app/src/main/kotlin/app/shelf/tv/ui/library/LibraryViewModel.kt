package app.shelf.tv.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.domain.LibraryItem
import app.shelf.tv.ui.player.Playback
import app.shelf.tv.ui.player.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
  val items: List<LibraryItem> = emptyList(),
  val configured: Boolean = false,
  val loading: Boolean = false,
  val error: String? = null,
  val opening: Boolean = false,
  val message: String? = null,
) {
  /** Первая загрузка: показываем индикатор вместо пустой полки. */
  val isInitialLoading: Boolean get() = configured && loading && items.isEmpty() && error == null
}

class LibraryViewModel(
  private val homeServer: HomeServerRepository,
  playback: Playback,
) : ViewModel() {
  private val controller = PlaybackController(viewModelScope, homeServer, playback)
  private val loading = MutableStateFlow(false)
  private val error = MutableStateFlow<String?>(null)

  val uiState: StateFlow<LibraryUiState> =
    combine(homeServer.serverUrl, homeServer.library, loading, error) { url, items, busy, err ->
        LibraryUiState(items = items, configured = url != null, loading = busy, error = err)
      }
      .combine(combine(controller.opening, controller.message) { o, m -> o to m }) { state, (opening, message) ->
        state.copy(opening = opening, message = message)
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

  fun refresh() {
    if (homeServer.serverUrl.value == null) {
      error.value = null
      return
    }
    viewModelScope.launch {
      loading.value = true
      homeServer.refreshLibrary().onSuccess { error.value = null }.onFailure { error.value = it.message }
      loading.value = false
    }
  }

  fun play(item: LibraryItem) = controller.play(item)
}
