package app.shelf.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.shelf.tv.ui.create.SpeechToText

/** Управляемый из теста голосовой ввод: тест сам «произносит» текст через [emit]. */
class FakeSpeech(override val available: Boolean = true) : SpeechToText {
  override var listening by mutableStateOf(false)
  override var error: String? by mutableStateOf(null)
  var toggles = 0
  private var callback: ((String, Boolean) -> Unit)? = null

  override fun toggle(onText: (String, Boolean) -> Unit) {
    toggles++
    if (listening) {
      listening = false // пользователь закончил запись; итог придёт через emit
    } else {
      error = null
      callback = onText
      listening = true
    }
  }

  override fun cancel() {
    listening = false
  }

  fun emit(text: String, final: Boolean) {
    callback?.invoke(text, final)
    if (final) listening = false
  }

  fun fail(message: String) {
    listening = false
    error = message
  }
}
