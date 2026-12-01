package app.shelf.tv.ui.create

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Голосовой ввод. Экраны зависят только от этого интерфейса: реализация на системном
 * `SpeechRecognizer` ниже, в тестах подставляется фейк.
 *
 * Свойства читаются из Compose, поэтому реализации хранят их в `mutableStateOf`.
 */
interface SpeechToText {
  /** На устройстве есть служба распознавания. Если нет, кнопку микрофона не показываем. */
  val available: Boolean
  val listening: Boolean

  /** Понятное пользователю сообщение о последней ошибке (или null). */
  val error: String?

  /**
   * Начинает слушать или, если уже слушает, заканчивает запись. [onText] получает текст по мере
   * распознавания (`final = false`) и итоговый (`final = true`).
   */
  fun toggle(onText: (text: String, final: Boolean) -> Unit)

  /** Прервать запись без результата (например, по Back). */
  fun cancel()
}

/** Сообщение по коду ошибки `SpeechRecognizer.ERROR_*`; `null` — показывать нечего. */
fun speechErrorMessage(code: Int): String? =
  when (code) {
    SpeechRecognizer.ERROR_NO_MATCH,
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не расслышали. Нажмите на микрофон и повторите."
    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    SpeechRecognizer.ERROR_SERVER -> "Для распознавания речи нужен интернет."
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет доступа к микрофону. Разрешите его в настройках приложения."
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознавание занято. Попробуйте через секунду."
    SpeechRecognizer.ERROR_CLIENT -> null // мы сами остановили запись
    else -> "Голосовой ввод сейчас недоступен."
  }

/** Лучший вариант из ответа распознавателя. */
internal fun Bundle?.bestSpeechResult(): String? =
  this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

/** Реализация на системном распознавателе речи (язык ru-RU). Аудио уходит не на наш сервер. */
class AndroidSpeechToText(
  private val context: Context,
  private val askPermission: () -> Unit,
) : SpeechToText {
  override val available: Boolean = SpeechRecognizer.isRecognitionAvailable(context)

  override var listening by mutableStateOf(false)
    private set

  override var error: String? by mutableStateOf(null)
    private set

  private var recognizer: SpeechRecognizer? = null
  private var callback: ((String, Boolean) -> Unit)? = null

  override fun toggle(onText: (String, Boolean) -> Unit) {
    if (!available) return
    if (listening) {
      recognizer?.stopListening() // итог придёт в onResults
      return
    }
    error = null
    callback = onText
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
      start()
    } else {
      askPermission()
    }
  }

  /** Результат системного запроса разрешения. */
  fun onPermissionResult(granted: Boolean) {
    if (granted && callback != null) start()
    else if (!granted) error = speechErrorMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
  }

  private fun start() {
    release()
    val r = SpeechRecognizer.createSpeechRecognizer(context)
    recognizer = r
    r.setRecognitionListener(
      object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
          partialResults.bestSpeechResult()?.let { callback?.invoke(it, false) }
        }

        override fun onResults(results: Bundle?) {
          val text = results.bestSpeechResult()
          listening = false
          if (text != null) callback?.invoke(text, true) else error = speechErrorMessage(SpeechRecognizer.ERROR_NO_MATCH)
          release()
        }

        override fun onError(code: Int) {
          listening = false
          error = speechErrorMessage(code)
          release()
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
      }
    )
    val intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    listening = true
    r.startListening(intent)
  }

  override fun cancel() {
    listening = false
    release()
  }

  /** Освобождает распознаватель; безопасно вызывать повторно. */
  fun release() {
    recognizer?.let {
      runCatching { it.cancel() }
      runCatching { it.destroy() }
    }
    recognizer = null
  }
}

@Composable
fun rememberAndroidSpeechToText(): SpeechToText {
  val context = LocalContext.current
  val ref = remember { arrayOfNulls<AndroidSpeechToText>(1) }
  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      ref[0]?.onPermissionResult(granted)
    }
  val speech =
    remember(context) {
      AndroidSpeechToText(context) { launcher.launch(Manifest.permission.RECORD_AUDIO) }.also { ref[0] = it }
    }
  DisposableEffect(speech) { onDispose { speech.release() } }
  return speech
}

/** Источник голосового ввода для экранов; в тестах переопределяется. */
val LocalSpeechToText = compositionLocalOf<(@Composable () -> SpeechToText)?> { null }

@Composable
fun currentSpeechToText(): SpeechToText = LocalSpeechToText.current?.invoke() ?: rememberAndroidSpeechToText()
