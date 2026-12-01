package app.shelf.tv.data

import app.shelf.tv.FakeServerSettings
import app.shelf.tv.data.home.DefaultHomeServerRepository
import app.shelf.tv.data.home.HomeServerApiFactory
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.libItem
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Репозиторий домашнего сервера на настоящем HTTP (MockWebServer), без Android. */
class DefaultHomeServerRepositoryTest {
  private lateinit var server: MockWebServer
  private lateinit var base: String

  @Before
  fun setUp() {
    server = MockWebServer().apply { start() }
    base = server.url("/").toString().trimEnd('/')
  }

  @After fun tearDown() = server.shutdown()

  private fun repo(url: String? = base) = DefaultHomeServerRepository(FakeServerSettings(url), { HomeServerApiFactory.create(it) })

  private fun json(body: String, code: Int = 200) =
    MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

  private val libraryJson =
    """[{"id":1,"title":"Интерстеллар (2014) [1080p] BDRip 1080p","file_path":"D:\\Movies\\a.mkv",
        "file_name":"a.mkv","size":2870563545,"quality":"1080P","resolution":"1920x1080",
        "video_codec":"h264","audio_codec":"aac","duration":10140.5,"source_url":"","downloaded_at":"2026-11-29T13:40:00"},
       {"id":2,"title":"Брат","file_name":"b.mkv","size":1,"quality":null,"resolution":"","duration":0}]"""

  @Test
  fun library_is_loaded_mapped_and_cached() = runTest {
    server.enqueue(json(libraryJson))
    val repo = repo()
    val items = repo.refreshLibrary().getOrThrow()

    assertEquals(2, items.size)
    assertEquals("Интерстеллар", items[0].displayTitle)
    assertEquals(2014, items[0].year)
    assertEquals(2_870_563_545, items[0].sizeBytes)
    assertEquals(10_140.5, items[0].durationSeconds!!, 0.01)
    assertNull("пустые поля превращаются в null", items[1].resolution)
    assertNull(items[1].durationSeconds)
    assertEquals(items, repo.library.value)
    assertEquals("/api/library", server.takeRequest().path)
  }

  @Test
  fun library_requires_a_configured_server() = runTest {
    val result = repo(url = null).refreshLibrary()
    assertTrue(result.exceptionOrNull() is ShelfError.HomeServerNotConfigured)
    assertEquals(0, server.requestCount)
  }

  @Test
  fun unreachable_server_gives_a_friendly_error_and_keeps_the_old_list() = runTest {
    server.enqueue(json(libraryJson))
    val repo = repo()
    repo.refreshLibrary()
    server.shutdown() // сеть пропала
    val failure = repo.refreshLibrary().exceptionOrNull()
    assertTrue("было: $failure", failure is ShelfError.Network)
    assertTrue(failure!!.message!!.contains("домашним сервером"))
    assertEquals("список не пропадает из-за сбоя сети", 2, repo.library.value.size)
  }

  @Test
  fun a_page_that_is_not_the_home_server_is_reported() = runTest {
    server.enqueue(json("<html>hello</html>"))
    val failure = repo().refreshLibrary().exceptionOrNull()
    assertTrue(failure!!.message!!.contains("непонятен"))
  }

  @Test
  fun server_error_code_is_reported() = runTest {
    server.enqueue(MockResponse().setResponseCode(500))
    assertTrue(repo().refreshLibrary().exceptionOrNull()!!.message!!.contains("500"))
  }

  @Test
  fun check_server_succeeds_even_if_qbittorrent_is_down() = runTest {
    server.enqueue(json("""{"ok": false, "qbittorrent": {"connected": false}}"""))
    assertTrue(repo().checkServer(base).isSuccess) // библиотека работает и без торрент-клиента
    assertEquals("/healthz", server.takeRequest().path)
  }

  @Test
  fun check_server_fails_when_nothing_answers() = runTest {
    val dead = repo()
    server.shutdown()
    assertTrue(dead.checkServer(base).exceptionOrNull() is ShelfError.Network)
  }

  // --------------------------------------------------------------------------- стриминг
  @Test
  fun prepare_stream_probes_with_a_range_and_returns_the_player_url() = runTest {
    server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-0/100").setBody("x"))
    val url = repo().prepareStream(libItem(7, "Фильм (2000)")).getOrThrow()

    assertEquals("$base/api/library/7/stream", url)
    val request = server.takeRequest()
    assertEquals("/api/library/7/stream", request.path)
    assertEquals("bytes=0-0", request.getHeader("Range"))
  }

  @Test
  fun stream_probe_accepts_200_for_servers_without_range_support() = runTest {
    server.enqueue(MockResponse().setResponseCode(200).setBody("x"))
    assertTrue(repo().prepareStream(libItem(7, "Ф")).isSuccess)
  }

  @Test
  fun missing_file_and_unimplemented_streaming_have_different_messages() = runTest {
    server.enqueue(MockResponse().setResponseCode(404))
    server.enqueue(MockResponse().setResponseCode(405))
    server.enqueue(MockResponse().setResponseCode(502))
    val repo = repo()
    val item = libItem(7, "Ф")
    assertTrue(repo.prepareStream(item).exceptionOrNull()!!.message!!.contains("не найден"))
    assertTrue(repo.prepareStream(item).exceptionOrNull()!!.message!!.contains("home-server-streaming.md"))
    assertTrue(repo.prepareStream(item).exceptionOrNull()!!.message!!.contains("502"))
  }

  @Test
  fun stream_needs_a_configured_server_and_survives_network_loss() = runTest {
    assertTrue(repo(null).prepareStream(libItem(1, "Ф")).exceptionOrNull() is ShelfError.HomeServerNotConfigured)
    val repo = repo()
    server.shutdown()
    assertTrue(repo.prepareStream(libItem(1, "Ф")).exceptionOrNull() is ShelfError.Network)
  }

  // ------------------------------------------------------------------------- настройки
  @Test
  fun changing_the_server_drops_the_old_library() = runTest {
    server.enqueue(json(libraryJson))
    val repo = repo()
    repo.refreshLibrary()
    assertEquals(2, repo.library.value.size)

    repo.saveServerUrl("http://192.168.1.99:8000")
    assertTrue(repo.library.value.isEmpty())
    assertEquals("http://192.168.1.99:8000", repo.serverUrl.value)

    repo.saveServerUrl(null)
    assertNull(repo.serverUrl.value)
  }

  @Test
  fun saving_the_same_url_keeps_the_library() = runTest {
    server.enqueue(json(libraryJson))
    val repo = repo()
    repo.refreshLibrary()
    repo.saveServerUrl(base)
    assertEquals(2, repo.library.value.size)
  }
}
