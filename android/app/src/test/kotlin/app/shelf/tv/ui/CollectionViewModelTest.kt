package app.shelf.tv.ui

import app.shelf.tv.FakeHomeServer
import app.shelf.tv.FakePlayer
import app.shelf.tv.FakeRepository
import app.shelf.tv.libItem
import app.shelf.tv.ui.player.HOME_SERVER_NOT_SET
import app.shelf.tv.ui.player.Playback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import app.shelf.tv.MainDispatcherRule
import app.shelf.tv.detail
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.item
import app.shelf.tv.ui.collection.CollectionViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CollectionViewModelTest {
  @get:Rule val main = MainDispatcherRule()
  private val repo = FakeRepository()
  private val home = FakeHomeServer()
  private val player = FakePlayer()

  private val items =
    listOf(item("A", WatchStatus.WATCHED), item("B"), item("C", WatchStatus.WATCHLIST), item("D"))

  private fun vm(): CollectionViewModel {
    repo.details.value = mapOf("c1" to detail("c1", items))
    return CollectionViewModel(repo, "c1", home, Playback(home, player)).also {
      it.uiState.onEach {}.launchIn(kotlinx.coroutines.CoroutineScope(main.dispatcher))
    }
  }

  @Test
  fun marking_watched_updates_progress_and_visible_lists() = runTest {
    val vm = vm()
    vm.setWatchStatus(items[1], WatchStatus.WATCHED)
    assertEquals(2, vm.uiState.value.detail!!.watchedCount)
    assertEquals(4, vm.uiState.value.visibleItems.size) // ничего не скрывается, фильтров нет
  }

  @Test
  fun excluded_item_disappears_and_does_not_count_in_denominator() = runTest {
    val vm = vm()
    vm.exclude(items[0]) // просмотренный
    val d = vm.uiState.value.detail!!
    assertEquals(3, d.totalCount)
    assertEquals(0, d.watchedCount)
  }

  @Test
  fun move_reorders_in_the_full_list() = runTest {
    val vm = vm()
    vm.move(items[1], +1) // B вправо: A, C, B, D
    assertEquals("reorderItems:i-A,i-C,i-B,i-D", repo.calls.last())
  }

  @Test
  fun rename_ignores_blank_titles_and_trims() = runTest {
    val vm = vm()
    vm.rename("   ")
    assertTrue(repo.calls.none { it.startsWith("rename") })
    vm.rename("  Новое  ")
    assertEquals("rename:Новое", repo.calls.last())
  }

  @Test
  fun delete_flags_screen_for_closing_only_on_success() = runTest {
    val vm = vm()
    repo.mutationResult = Result.failure(ShelfError.Network())
    vm.deleteCollection()
    assertEquals(false, vm.uiState.value.deleted)
    assertNotNull(vm.uiState.value.error)
    repo.mutationResult = Result.success(Unit)
    vm.deleteCollection()
    assertEquals(true, vm.uiState.value.deleted)
  }

  @Test
  fun refresh_failure_keeps_cached_collection_visible() = runTest {
    val vm = vm()
    repo.refreshResult = Result.failure(ShelfError.Network())
    vm.refresh()
    assertEquals(4, vm.uiState.value.visibleItems.size)
    assertEquals("Нет связи с сервером", vm.uiState.value.error)
  }

  // ------------------------------------------------------------ «Смотреть» на витрине коллекции
  @Test
  fun watch_plays_the_first_unwatched_film_that_is_in_the_library() = runTest {
    // A просмотрен, B нет в библиотеке, C (в планах) и D есть.
    home.libraryResult = Result.success(listOf(libItem(1, "A (2000)"), libItem(3, "C (2000)"), libItem(4, "D (2000)")))
    val vm = vm()
    vm.watch()
    advanceUntilIdle()
    assertEquals(listOf("http://192.168.1.50:8000/api/library/3/stream" to "C"), player.played)
    assertEquals(null, vm.uiState.value.message)
  }

  @Test
  fun watch_falls_back_to_a_watched_film_when_nothing_else_is_available() = runTest {
    home.libraryResult = Result.success(listOf(libItem(1, "A (2000)")))
    val vm = vm()
    vm.watch()
    advanceUntilIdle()
    assertEquals("http://192.168.1.50:8000/api/library/1/stream", player.played.single().first)
  }

  @Test
  fun watch_reports_when_no_film_of_the_collection_is_in_the_library() = runTest {
    home.libraryResult = Result.success(listOf(libItem(9, "Чужой фильм (1999)")))
    val vm = vm()
    vm.watch()
    runCurrent()
    assertTrue(player.played.isEmpty())
    assertEquals("В вашей библиотеке пока нет фильмов из этой подборки", vm.uiState.value.message)
  }

  @Test
  fun watch_without_a_server_address_points_to_settings() = runTest {
    val noServer = FakeHomeServer(configured = false)
    repo.details.value = mapOf("c1" to detail("c1", items))
    val vm = CollectionViewModel(repo, "c1", noServer, Playback(noServer, player))
    vm.uiState.onEach {}.launchIn(kotlinx.coroutines.CoroutineScope(main.dispatcher))
    vm.watch()
    runCurrent()
    assertEquals(HOME_SERVER_NOT_SET, vm.uiState.value.message)
    assertTrue(noServer.calls.none { it.startsWith("stream") })
  }

  @Test
  fun watch_reports_library_loading_failure_and_stream_failure() = runTest {
    home.libraryResult = Result.failure(ShelfError.Network("Не удалось связаться с домашним сервером."))
    val vm = vm()
    vm.watch()
    runCurrent()
    assertEquals("Не удалось связаться с домашним сервером.", vm.uiState.value.message)

    home.libraryResult = Result.success(listOf(libItem(3, "C (2000)")))
    home.streamError = ShelfError.Unexpected("Файл не найден на сервере.")
    vm.watch()
    runCurrent()
    assertEquals("Файл не найден на сервере.", vm.uiState.value.message)
    assertTrue(player.played.isEmpty())
  }

  @Test
  fun watch_tells_to_install_a_player_when_none_is_available() = runTest {
    home.libraryResult = Result.success(listOf(libItem(3, "C (2000)")))
    player.available = false
    val vm = vm()
    vm.watch()
    runCurrent()
    assertTrue(vm.uiState.value.message!!.contains("VLC"))
  }

  @Test
  fun repeated_watch_presses_while_opening_start_only_one_playback() = runTest {
    home.libraryResult = Result.success(listOf(libItem(3, "C (2000)")))
    home.streamGate = CompletableDeferred()
    val vm = vm()
    vm.watch()
    runCurrent()
    assertTrue(vm.uiState.value.opening)
    vm.watch()
    vm.watch()
    home.streamGate!!.complete(Unit)
    advanceUntilIdle()
    assertEquals(1, player.played.size)
    assertEquals(1, home.calls.count { it.startsWith("stream") })
    assertTrue(!vm.uiState.value.opening)
  }
}
