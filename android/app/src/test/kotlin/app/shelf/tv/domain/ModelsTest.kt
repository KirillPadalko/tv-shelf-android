package app.shelf.tv.domain

import app.shelf.tv.detail
import app.shelf.tv.item
import app.shelf.tv.summary
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelsTest {
  private val items =
    listOf(
      item("A", WatchStatus.WATCHED),
      item("B", WatchStatus.UNWATCHED),
      item("C", WatchStatus.WATCHLIST),
      item("D", WatchStatus.WATCHED),
    )

  @Test
  fun filters_select_by_status() {
    assertEquals(listOf("A", "B", "C", "D"), items.filtered(ItemFilter.ALL).map { it.media.title })
    assertEquals(listOf("A", "D"), items.filtered(ItemFilter.WATCHED).map { it.media.title })
    assertEquals(listOf("B"), items.filtered(ItemFilter.UNWATCHED).map { it.media.title })
    assertEquals(listOf("C"), items.filtered(ItemFilter.WATCHLIST).map { it.media.title })
  }

  @Test
  fun progress_is_watched_over_active_items() {
    val d = detail("c", items)
    assertEquals(2, d.watchedCount)
    assertEquals(4, d.totalCount)
    assertEquals(0.5f, d.progress, 0.0001f)
  }

  @Test
  fun progress_of_empty_collection_is_zero_not_nan() {
    assertEquals(0f, detail("c", emptyList()).progress, 0f)
    assertEquals(0f, summary("c", count = 0).progress, 0f)
  }

  @Test
  fun summary_progress_uses_server_counts() {
    assertEquals(0.25f, summary("c", count = 8, watched = 2).progress, 0.0001f)
  }

  @Test
  fun media_type_falls_back_to_movie_for_unknown_values() {
    assertEquals(MediaType.ANIMATION, MediaType.fromApi("animation"))
    assertEquals(MediaType.MOVIE, MediaType.fromApi("documentary"))
  }
}
