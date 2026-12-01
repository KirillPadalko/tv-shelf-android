package app.shelf.tv.domain

import app.shelf.tv.libItem
import app.shelf.tv.ui.formatDuration
import app.shelf.tv.ui.formatSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryTest {
  // ------------------------------------------------------------------ разбор заголовка
  @Test
  fun title_with_year_in_parens_and_release_tags() {
    assertEquals(ParsedTitle("Интерстеллар", 2014), parseLibraryTitle("Интерстеллар (2014) [1080p] BDRip 1080p"))
    assertEquals(ParsedTitle("Начало", 2010), parseLibraryTitle("Начало (2010)"))
  }

  @Test
  fun title_without_year_cuts_at_bracket() {
    assertEquals(ParsedTitle("Брат", null), parseLibraryTitle("Брат [DVDRip]"))
    assertEquals(ParsedTitle("Брат", null), parseLibraryTitle("Брат"))
  }

  @Test
  fun file_name_style_title_with_dots() {
    assertEquals(ParsedTitle("Interstellar", 2014), parseLibraryTitle("Interstellar.2014.1080p.mkv"))
    // Год в начале названия не отрезает всё название.
    assertEquals(ParsedTitle("2001 A Space Odyssey", 1968), parseLibraryTitle("2001 A Space Odyssey (1968)"))
  }

  @Test
  fun library_item_exposes_clean_title_year_and_height() {
    val item = libItem(1, "Интерстеллар (2014) [1080p] BDRip 1080p", resolution = "1920x1080")
    assertEquals("Интерстеллар", item.displayTitle)
    assertEquals(2014, item.year)
    assertEquals(1080, item.height)
    assertNull(libItem(2, "X", resolution = null).height)
  }

  // ----------------------------------------------------------------------- сопоставление
  private val library =
    listOf(
      libItem(1, "Интерстеллар (2014) [4K] BDRip 2160p HDR", resolution = "3840x2160", size = 44_000_000_000),
      libItem(2, "Интерстеллар (2014) [1080p] BDRip 1080p", resolution = "1920x1080", size = 2_800_000_000),
      libItem(3, "Интерстеллар (2014) [720p]", resolution = "1280x720", size = 1_500_000_000),
      libItem(4, "Ёжик в тумане (1975)", resolution = "720x576"),
      libItem(5, "Brother (1997)"),
    )

  @Test
  fun matches_by_title_and_prefers_1080p_over_4k_and_720p() {
    val found = LibraryMatcher.find(library, listOf("Интерстеллар"), 2014)
    assertEquals(2, found?.id)
  }

  @Test
  fun same_resolution_prefers_the_smaller_file() {
    val twins = listOf(libItem(10, "Фильм (2000)", size = 5_000_000_000), libItem(11, "Фильм (2000)", size = 3_000_000_000))
    assertEquals(11, LibraryMatcher.find(twins, listOf("Фильм"), 2000)?.id)
  }

  @Test
  fun match_ignores_case_yo_and_punctuation() {
    assertEquals(4, LibraryMatcher.find(library, listOf("ЕЖИК В ТУМАНЕ!"), 1975)?.id)
  }

  @Test
  fun original_title_also_matches() {
    assertEquals(5, LibraryMatcher.find(library, listOf("Брат (рус.)", "Brother"), 1997)?.id)
  }

  @Test
  fun year_may_differ_by_one_but_not_more() {
    assertEquals(2, LibraryMatcher.find(library, listOf("Интерстеллар"), 2015)?.id)
    assertNull(LibraryMatcher.find(library, listOf("Интерстеллар"), 2017))
  }

  @Test
  fun unknown_year_on_either_side_still_matches() {
    assertEquals(2, LibraryMatcher.find(library, listOf("Интерстеллар"), null)?.id)
    assertEquals(9, LibraryMatcher.find(listOf(libItem(9, "Брат")), listOf("Брат"), 1997)?.id)
  }

  @Test
  fun no_match_for_other_or_blank_titles() {
    assertNull(LibraryMatcher.find(library, listOf("Начало"), 2010))
    assertNull(LibraryMatcher.find(library, listOf("", "  "), 2014))
    assertNull(LibraryMatcher.find(emptyList(), listOf("Интерстеллар"), 2014))
  }

  @Test
  fun a_partial_title_does_not_match() {
    // «Брат» не должен находить «Брат 2» и наоборот: сравнение полное, а не по подстроке.
    val lib = listOf(libItem(1, "Брат 2 (2000)"))
    assertNull(LibraryMatcher.find(lib, listOf("Брат"), 2000))
  }

  // ------------------------------------------------------------------------ адрес сервера
  @Test
  fun server_url_is_normalized() {
    assertEquals("http://192.168.1.50:8000", normalizeServerUrl("192.168.1.50:8000"))
    assertEquals("http://192.168.1.50:8000", normalizeServerUrl("  http://192.168.1.50:8000/  "))
    assertEquals("http://nas.local", normalizeServerUrl("nas.local"))
    assertEquals("https://home.example.org", normalizeServerUrl("https://home.example.org:443"))
    assertEquals("http://192.168.1.50:8000/api", normalizeServerUrl("http://192.168.1.50:8000/api/"))
  }

  @Test
  fun invalid_server_urls_are_rejected() {
    assertNull(normalizeServerUrl(""))
    assertNull(normalizeServerUrl("   "))
    assertNull(normalizeServerUrl("ftp://192.168.1.50"))
    assertNull(normalizeServerUrl("http://"))
    assertNull(normalizeServerUrl("не адрес"))
  }

  // -------------------------------------------------------------------------- форматы
  @Test
  fun size_and_duration_are_human_readable() {
    assertEquals("2,7 ГБ", formatSize(2_870_563_545))
    assertEquals("850 МБ", formatSize(891_289_600))
    assertEquals("2 ч 49 мин", formatDuration(10_140.5))
    assertEquals("45 мин", formatDuration(2_700.0))
  }
}
