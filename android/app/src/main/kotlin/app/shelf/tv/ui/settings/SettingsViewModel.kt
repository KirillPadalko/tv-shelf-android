package app.shelf.tv.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.domain.normalizeServerUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CheckStatus {
  data object Idle : CheckStatus

  data object Checking : CheckStatus

  data object Ok : CheckStatus

  data class Failed(val message: String) : CheckStatus
}

data class SettingsUiState(
  val input: String = "",
  val status: CheckStatus = CheckStatus.Idle,
  /** Адрес сохранён: экран закрывается. */
  val saved: Boolean = false,
)

const val BAD_URL_MESSAGE = "Введите адрес вида http://192.168.1.50:8000"

class SettingsViewModel(private val homeServer: HomeServerRepository) : ViewModel() {
  private val _state = MutableStateFlow(SettingsUiState(input = homeServer.serverUrl.value.orEmpty()))
  val state: StateFlow<SettingsUiState> = _state.asStateFlow()

  fun setInput(text: String) = _state.update { it.copy(input = text, status = CheckStatus.Idle) }

  /** Проверяет связь с сервером по введённому адресу, ничего не сохраняя. */
  fun check() {
    val url = normalizeServerUrl(_state.value.input)
    if (url == null) {
      _state.update { it.copy(status = CheckStatus.Failed(BAD_URL_MESSAGE)) }
      return
    }
    if (_state.value.status == CheckStatus.Checking) return
    _state.update { it.copy(status = CheckStatus.Checking) }
    viewModelScope.launch {
      val result = homeServer.checkServer(url)
      _state.update {
        it.copy(status = result.fold({ CheckStatus.Ok }, { e -> CheckStatus.Failed(e.message ?: "Сервер недоступен") }))
      }
    }
  }

  /** Сохраняет адрес (проверка не обязательна: сервер может быть выключен). Пустое поле отключает сервер. */
  fun save() {
    val input = _state.value.input
    if (input.isBlank()) {
      homeServer.saveServerUrl(null)
    } else {
      val url = normalizeServerUrl(input)
      if (url == null) {
        _state.update { it.copy(status = CheckStatus.Failed(BAD_URL_MESSAGE)) }
        return
      }
      homeServer.saveServerUrl(url)
    }
    _state.update { it.copy(saved = true) }
  }
}
