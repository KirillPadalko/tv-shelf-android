package app.shelf.tv.ui

import app.shelf.tv.FakeRepository
import app.shelf.tv.MainDispatcherRule
import app.shelf.tv.detail
import app.shelf.tv.domain.ItemFilter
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

  private val items =
    listOf(item("A", WatchStatus.WATCHED), item("B"), item("C", WatchStatus.WATCHLIST), item("D"))

  private fun vm(): CollectionViewModel {
    repo.details.value = mapOf("c1" to detail("c1", items))
    return CollectionViewModel(repo, "c1").also {
      it.uiState.onEach {}.launchIn(kotlinx.coroutines.CoroutineScope(main.dispatcher))
    }
  }

  @Test
  fun filter_switches_visible_items() = runTest {
    val vm = vm()
    assertEquals(4, vm.uiState.value.visibleItems.size)
    vm.setFilter(ItemFilter.UNWATCHED)
    assertEquals(listOf("B", "D"), vm.uiState.value.visibleItems.map { it.media.title })
    vm.setFilter(ItemFilter.WATCHLIST)
    assertEquals(listOf("C"), vm.uiState.value.visibleItems.map { it.media.title })
  }

  @Test
  fun marking_watched_updates_progress_and_visible_lists() = runTest {
    val vm = vm()
    vm.setWatchStatus(items[1], WatchStatus.WATCHED)
    assertEquals(2, vm.uiState.value.detail!!.watchedCount)
    vm.setFilter(ItemFilter.WATCHED)
    assertEquals(listOf("A", "B"), vm.uiState.value.visibleItems.map { it.media.title })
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
  fun move_uses_the_full_list_even_when_a_filter_is_active() = runTest {
    val vm = vm()
    vm.setFilter(ItemFilter.UNWATCHED)
    vm.move(items[1], +1) // B вправо в полном списке: A, C, B, D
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
}
