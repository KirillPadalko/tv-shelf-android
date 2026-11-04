package app.shelf.tv.ui

import app.shelf.tv.FakeRepository
import app.shelf.tv.MainDispatcherRule
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.summary
import app.shelf.tv.ui.home.HomeViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
  @get:Rule val main = MainDispatcherRule()
  private val repo = FakeRepository()

  private fun vm() = HomeViewModel(repo).also { it.uiState.onEach {}.launchIn(kotlinx.coroutines.CoroutineScope(main.dispatcher)) }

  @Test
  fun first_launch_without_collections_is_empty_not_loading_after_refresh() = runTest {
    val vm = vm()
    vm.refresh()
    val s = vm.uiState.value
    assertTrue(s.collections.isEmpty())
    assertFalse(s.isInitialLoading)
    assertNull(s.error)
  }

  @Test
  fun offline_refresh_keeps_cached_collections_and_reports_error() = runTest {
    repo.collectionsFlow.value = listOf(summary("a"))
    repo.refreshResult = Result.failure(ShelfError.Network())
    val vm = vm()
    vm.refresh()
    assertEquals(listOf("a"), vm.uiState.value.collections.map { it.id })
    assertEquals("Нет связи с сервером", vm.uiState.value.error)
  }

  @Test
  fun successful_refresh_clears_previous_error() = runTest {
    repo.refreshResult = Result.failure(ShelfError.Network())
    val vm = vm()
    vm.refresh()
    repo.refreshResult = Result.success(Unit)
    vm.refresh()
    assertNull(vm.uiState.value.error)
  }

  @Test
  fun pinned_collections_are_split_into_their_own_row() = runTest {
    repo.collectionsFlow.value = listOf(summary("a", pinned = true), summary("b"), summary("c"))
    val vm = vm()
    assertEquals(listOf("a"), vm.uiState.value.pinned.map { it.id })
    assertEquals(listOf("b", "c"), vm.uiState.value.others.map { it.id })
  }

  @Test
  fun move_right_reorders_within_the_row_and_keeps_pinned_first() = runTest {
    repo.collectionsFlow.value = listOf(summary("p", pinned = true), summary("a"), summary("b"), summary("c"))
    val vm = vm()
    vm.move(summary("a"), +1)
    assertEquals("reorderCollections:p,b,a,c", repo.calls.last())
  }

  @Test
  fun move_is_clamped_at_row_edges_and_does_nothing_when_already_there() = runTest {
    repo.collectionsFlow.value = listOf(summary("a"), summary("b"))
    val vm = vm()
    vm.move(summary("a"), -1)
    assertTrue(repo.calls.none { it.startsWith("reorderCollections") })
    vm.move(summary("b"), +5)
    assertTrue(repo.calls.none { it.startsWith("reorderCollections") })
  }

  @Test
  fun failed_mutation_is_surfaced_instead_of_swallowed() = runTest {
    repo.collectionsFlow.value = listOf(summary("a"))
    repo.mutationResult = Result.failure(ShelfError.Server("X", "Нельзя", 409))
    val vm = vm()
    vm.togglePin(summary("a"))
    assertEquals("Нельзя", vm.uiState.value.error)
  }

  @Test
  fun focus_memory_survives_for_restoration() = runTest {
    val vm = vm()
    vm.onFocused("b")
    assertEquals("b", vm.uiState.value.lastFocusedId)
  }
}
