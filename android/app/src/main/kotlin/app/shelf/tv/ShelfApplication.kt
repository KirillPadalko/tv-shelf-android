package app.shelf.tv

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.shelf.tv.data.api.ApiFactory
import app.shelf.tv.data.db.ShelfDatabase
import app.shelf.tv.data.home.DefaultHomeServerRepository
import app.shelf.tv.data.home.HomeServerRepository
import app.shelf.tv.data.home.PrefsServerSettings
import app.shelf.tv.ui.player.AndroidPlayerLauncher
import app.shelf.tv.ui.player.Playback
import app.shelf.tv.ui.player.PlayerLauncher
import app.shelf.tv.data.repo.DefaultShelfRepository
import app.shelf.tv.data.repo.ShelfRepository
import java.util.UUID

/** Зависимости приложения. Интерфейс позволяет подменить репозиторий в тестах. */
interface AppContainer {
  val repository: ShelfRepository

  /** Библиотека домашнего сервера (адрес задаётся в настройках приложения). */
  val homeServer: HomeServerRepository

  /** Запуск просмотра во внешнем плеере. */
  val playback: Playback
}

class DefaultAppContainer(context: Context, baseUrl: String = BuildConfig.API_BASE_URL) : AppContainer {
  private val database =
    Room.databaseBuilder(context, ShelfDatabase::class.java, "shelf.db").build()

  override val repository: ShelfRepository =
    DefaultShelfRepository(
      api = ApiFactory.create(baseUrl, installId(context), accessToken = BuildConfig.ACCESS_TOKEN),
      dao = database.dao(),
    )

  override val homeServer: HomeServerRepository = DefaultHomeServerRepository(PrefsServerSettings(context))

  private val player: PlayerLauncher = AndroidPlayerLauncher(context.applicationContext)
  override val playback: Playback = Playback(homeServer, player)

  private fun installId(context: Context): String {
    val prefs = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)
    return prefs.getString(KEY_INSTALL_ID, null)
      ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_INSTALL_ID, it).apply() }
  }

  private companion object {
    const val KEY_INSTALL_ID = "install_id"
  }
}

class ShelfApplication : Application() {
  lateinit var container: AppContainer

  override fun onCreate() {
    super.onCreate()
    container = DefaultAppContainer(this)
  }
}
