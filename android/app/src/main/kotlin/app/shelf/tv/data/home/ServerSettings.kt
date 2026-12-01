package app.shelf.tv.data.home

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Настройки подключения к домашнему серверу. Адрес хранится на устройстве. */
interface ServerSettings {
  /** Нормализованный адрес (`http://192.168.1.50:8000`) или `null`, если не задан. */
  val serverUrl: StateFlow<String?>

  fun setServerUrl(url: String?)
}

class PrefsServerSettings(context: Context) : ServerSettings {
  private val prefs = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)
  private val state = MutableStateFlow(prefs.getString(KEY, null)?.takeIf { it.isNotBlank() })
  override val serverUrl: StateFlow<String?> = state.asStateFlow()

  override fun setServerUrl(url: String?) {
    prefs.edit().apply { if (url.isNullOrBlank()) remove(KEY) else putString(KEY, url) }.apply()
    state.value = url?.takeIf { it.isNotBlank() }
  }

  private companion object {
    const val KEY = "home_server_url"
  }
}
