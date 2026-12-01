package app.shelf.tv.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.domain.LibraryItem

/** Запуск внешнего видеоплеера (VLC и др.) на устройстве. */
interface PlayerLauncher {
  fun play(url: String, title: String): Boolean
}

class AndroidPlayerLauncher(private val context: Context) : PlayerLauncher {
  /** `false` — на устройстве нет приложения, умеющего открыть видео по адресу. */
  override fun play(url: String, title: String): Boolean {
    val intent =
      Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(url), "video/*")
        .putExtra("title", title) // VLC и MX Player показывают это название
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
      context.startActivity(intent)
      true
    } catch (e: ActivityNotFoundException) {
      false
    }
  }
}

sealed interface PlaybackResult {
  data object Started : PlaybackResult

  data class Failed(val message: String) : PlaybackResult
}

/** Проверяет доступность потока на сервере и отдаёт его системному плееру. */
class Playback(private val homeServer: HomeServerRepository, private val player: PlayerLauncher) {
  suspend fun play(item: LibraryItem): PlaybackResult =
    homeServer
      .prepareStream(item)
      .fold(
        onSuccess = { url ->
          if (player.play(url, item.displayTitle)) PlaybackResult.Started
          else PlaybackResult.Failed("Не нашли видеоплеер. Установите VLC из магазина приложений.")
        },
        onFailure = { PlaybackResult.Failed(it.message ?: "Не удалось открыть фильм") },
      )
}
