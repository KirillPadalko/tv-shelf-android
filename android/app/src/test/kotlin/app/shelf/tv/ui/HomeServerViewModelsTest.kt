package app.shelf.tv.ui

import app.shelf.tv.FakeHomeServer
import app.shelf.tv.FakePlayer
import app.shelf.tv.FakeRepository
import app.shelf.tv.MainDispatcherRule
import app.shelf.tv.detail
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.item
import app.shelf.tv.libItem
import app.shelf.tv.ui.detail.DetailViewModel
import app.shelf.tv.ui.library.LibraryViewModel
import app.shelf.tv.ui.player.HOME_SERVER_NOT_SET
import app.shelf.tv.ui.player.Playback
import app.shelf.tv.ui.player.PlaybackController
import app.shelf.tv.ui.settings.BAD_URL_MESSAGE
import app.shelf.tv.ui.settings.CheckStatus
import app.shelf.tv.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeServerViewModelsTest {
  @get:Rule val main = MainDispatcherRule()
  private val home = FakeHomeServer()
  private val player = FakePlayer()
  private val playback = Playback(home, player)

  private fun <T> kotlinx.coroutines.flow.StateFlow<T>.keepHot() = also { onEach {}.launchIn(CoroutineScope(main.dispatcher)) }

  // ------------------------------------------------------------------------------ библиотека
  @Test
  fun library_loads_and_exposes_items() = runTest {
    home.libraryResult = Result.success(listOf(libItem(1, "Интерстеллар (2014)"), libItem(2, "Брат (1997)")))
    val vm = LibraryViewModel(home, playback)
    vm.uiState.keepHot()
    vm.refresh()
    advanceUntilIdle()
    val s = vm.uiState.value
    assertTrue(s.configured)
    assertEquals(listOf("Интерстеллар", "Брат"), s.items.map { it.displayTitle })
    assertFalse(s.loading)
    assertNull(s.error)
  }

  @Test
  fun library_without_server_is_unconfigured_and_makes_no_requests() = runTest {
    val noServer = FakeHomeServer(configured = false)
    val vm = LibraryViewModel(noServer, Playback(noServer, player))
    vm.uiState.keepHot()
    vm.refresh()
    advanceUntilIdle()
    assertFalse(vm.uiState.value.configured)
    assertTrue(noServer.calls.isEmpty())
  }

  @Test
  fun library_failure_keeps_the_previous_list_and_shows_the_error() = runTest {
    home.libraryResult = Result.success(listOf(libItem(1, "Брат (1997)")))
    val vm = LibraryViewModel(home, playback)
    vm.uiState.keepHot()
    vm.refresh()
    advanceUntilIdle()
    home.libraryResult = Result.failure(ShelfError.Network("Нет связи с домашним сервером"))
    vm.refresh()
    advanceUntilIdle()
    assertEquals(1, vm.uiState.value.items.size)
    assertEquals("Нет связи с домашним сервером", vm.uiState.value.error)
  }

  @Test
  fun library_play_launches_the_player_with_a_clean_title() = runTest {
    val vm = LibraryViewModel(home, playback)
    vm.uiState.keepHot()
    vm.play(libItem(5, "Интерстеллар (2014) [1080p] BDRip 1080p"))
    advanceUntilIdle()
    assertEquals(listOf("http://192.168.1.50:8000/api/library/5/stream" to "Интерстеллар"), player.played)
  }

  @Test
  fun library_play_failure_is_shown_as_a_message() = runTest {
    home.streamError = ShelfError.Unexpected("Файл не найден на сервере.")
    val vm = LibraryViewModel(home, playback)
    vm.uiState.keepHot()
    vm.play(libItem(5, "Брат (1997)"))
    runCurrent()
    assertEquals("Файл не найден на сервере.", vm.uiState.value.message)
    assertTrue(player.played.isEmpty())
  }

  // ----------------------------------------------------------------------------- экран фильма
  private fun detailVm(server: FakeHomeServer = home): DetailViewModel {
    val repo = FakeRepository()
    repo.details.value = mapOf("c1" to detail("c1", listOf(item("Интерстеллар"), item("Брат"))))
    return DetailViewModel(repo, "c1", "i-Интерстеллар", server, Playback(server, player)).also { it.uiState.keepHot() }
  }

  @Test
  fun detail_watch_plays_the_matching_library_film() = runTest {
    // У фильма в коллекции год 2000 (из фейка), в библиотеке 2001: допуск ±1 год.
    home.libraryResult = Result.success(listOf(libItem(8, "Интерстеллар (2001) [720p]", resolution = "1280x720"), libItem(9, "Брат (2000)")))
    val vm = detailVm()
    vm.watch()
    advanceUntilIdle()
    assertEquals("http://192.168.1.50:8000/api/library/8/stream", player.played.single().first)
  }

  @Test
  fun detail_watch_says_when_the_film_is_not_in_the_library() = runTest {
    home.libraryResult = Result.success(listOf(libItem(9, "Брат (2000)")))
    val vm = detailVm()
    vm.watch()
    runCurrent()
    assertEquals("«Интерстеллар» пока нет в вашей библиотеке", vm.uiState.value.message)
    assertTrue(player.played.isEmpty())
  }

  @Test
  fun detail_watch_without_server_points_to_settings() = runTest {
    val vm = detailVm(FakeHomeServer(configured = false))
    vm.watch()
    runCurrent()
    assertEquals(HOME_SERVER_NOT_SET, vm.uiState.value.message)
  }

  @Test
  fun message_disappears_after_a_few_seconds() = runTest {
    val controller = PlaybackController(CoroutineScope(main.dispatcher), home, playback, messageMillis = 1_000)
    controller.post("что-то пошло не так")
    assertEquals("что-то пошло не так", controller.message.value)
    advanceTimeBy(1_100)
    assertNull(controller.message.value)
  }

  // ------------------------------------------------------------------------------ настройки
  @Test
  fun settings_start_with_the_saved_address() = runTest {
    assertEquals("http://192.168.1.50:8000", SettingsViewModel(home).state.value.input)
    assertEquals("", SettingsViewModel(FakeHomeServer(configured = false)).state.value.input)
  }

  @Test
  fun check_normalizes_the_address_and_reports_the_result() = runTest {
    val vm = SettingsViewModel(FakeHomeServer(configured = false).also { it.checkResult = Result.success(Unit) })
    vm.setInput("192.168.1.77:8000/")
    vm.check()
    advanceUntilIdle()
    assertEquals(CheckStatus.Ok, vm.state.value.status)

    val failing = FakeHomeServer().apply { checkResult = Result.failure(ShelfError.Network("Не удалось связаться с домашним сервером.")) }
    val vm2 = SettingsViewModel(failing)
    vm2.check()
    advanceUntilIdle()
    assertEquals(CheckStatus.Failed("Не удалось связаться с домашним сервером."), vm2.state.value.status)
    assertEquals(listOf("check:http://192.168.1.50:8000"), failing.calls)
  }

  @Test
  fun check_rejects_an_invalid_address_without_a_request() = runTest {
    val vm = SettingsViewModel(home)
    vm.setInput("не адрес")
    vm.check()
    assertEquals(CheckStatus.Failed(BAD_URL_MESSAGE), vm.state.value.status)
    assertTrue(home.calls.isEmpty())
  }

  @Test
  fun editing_the_address_clears_the_previous_check_result() = runTest {
    val vm = SettingsViewModel(home)
    vm.check()
    advanceUntilIdle()
    assertEquals(CheckStatus.Ok, vm.state.value.status)
    vm.setInput("192.168.1.9:8000")
    assertEquals(CheckStatus.Idle, vm.state.value.status)
  }

  @Test
  fun save_stores_the_normalized_address_and_closes_the_screen() = runTest {
    val server = FakeHomeServer(configured = false)
    val vm = SettingsViewModel(server)
    vm.setInput("  192.168.1.77:8000/  ")
    vm.save()
    assertEquals("http://192.168.1.77:8000", server.serverUrl.value)
    assertTrue(vm.state.value.saved)
  }

  @Test
  fun save_with_an_invalid_address_keeps_the_screen_open() = runTest {
    val vm = SettingsViewModel(home)
    vm.setInput("ftp://x")
    vm.save()
    assertFalse(vm.state.value.saved)
    assertEquals("http://192.168.1.50:8000", home.serverUrl.value)
    assertEquals(CheckStatus.Failed(BAD_URL_MESSAGE), vm.state.value.status)
  }

  @Test
  fun saving_an_empty_field_disconnects_the_server() = runTest {
    val vm = SettingsViewModel(home)
    vm.setInput("  ")
    vm.save()
    assertNull(home.serverUrl.value)
    assertTrue(vm.state.value.saved)
  }
}
