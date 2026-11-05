package app.shelf.tv.data

import app.shelf.tv.data.api.ApiFactory
import app.shelf.tv.data.db.CollectionEntity
import app.shelf.tv.data.db.ItemEntity
import app.shelf.tv.data.db.ShelfDao
import app.shelf.tv.data.repo.DefaultShelfRepository
import app.shelf.tv.domain.GenerationRequest
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.domain.WatchStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.SocketTimeoutException
import okhttp3.mockwebserver.SocketPolicy

/** DAO в памяти: проверяем логику репозитория без Android и Room. */
class FakeDao : ShelfDao() {
  val collections = MutableStateFlow<Map<String, CollectionEntity>>(emptyMap())
  val items = MutableStateFlow<Map<String, ItemEntity>>(emptyMap())

  override fun observeCollections(): Flow<List<CollectionEntity>> =
    collections.map { it.values.sortedBy { c -> c.position } }

  override fun observeCollection(id: String): Flow<CollectionEntity?> = collections.map { it[id] }

  override fun observeItems(id: String): Flow<List<ItemEntity>> =
    items.map { it.values.filter { i -> i.collectionId == id }.sortedBy { i -> i.sortOrder } }

  override suspend fun collectionIds(): List<String> = collections.value.keys.toList()

  override suspend fun position(id: String): Int? = collections.value[id]?.position

  override suspend fun deleteCollections(ids: List<String>) = ids.forEach { deleteCollection(it) }

  override suspend fun deleteCollection(id: String) {
    collections.value -= id
    items.value = items.value.filterValues { it.collectionId != id } // каскад как в Room
  }

  override suspend fun clearItems(collectionId: String) {
    items.value = items.value.filterValues { it.collectionId != collectionId }
  }

  override suspend fun upsertCollection(entity: CollectionEntity) {
    collections.value += entity.id to entity
  }

  override suspend fun upsertItems(items: List<ItemEntity>) {
    this.items.value += items.associateBy { it.id }
  }

  override suspend fun updateSummary(
    id: String, position: Int, title: String, description: String, isPinned: Boolean,
    sortOrder: Int, isDemo: Boolean, itemCount: Int, watchedCount: Int, coverPosters: String, version: Int,
  ) {
    val old = collections.value.getValue(id)
    collections.value += id to old.copy(
      position = position, title = title, description = description, isPinned = isPinned,
      sortOrder = sortOrder, isDemo = isDemo, itemCount = itemCount, watchedCount = watchedCount,
      coverPosters = coverPosters, version = version,
    )
  }

  override suspend fun setWatchStatus(itemId: String, status: String) {
    items.value += itemId to items.value.getValue(itemId).copy(watchStatus = status)
  }

  override suspend fun setItemPinned(itemId: String, pinned: Boolean) {
    items.value += itemId to items.value.getValue(itemId).copy(isPinned = pinned)
  }

  override suspend fun item(itemId: String): ItemEntity? = items.value[itemId]

  override suspend fun deleteItem(itemId: String) {
    items.value -= itemId
  }

  override suspend fun setTitle(id: String, title: String) {
    collections.value += id to collections.value.getValue(id).copy(title = title)
  }
}

class DefaultShelfRepositoryTest {
  private lateinit var server: MockWebServer
  private lateinit var dao: FakeDao
  private lateinit var repo: DefaultShelfRepository

  @Before
  fun setUp() {
    server = MockWebServer().also { it.start() }
    dao = FakeDao()
    repo = DefaultShelfRepository(ApiFactory.create(server.url("/").toString(), "install-test-0001"), dao)
  }

  @After
  fun tearDown() = server.shutdown()

  private fun json(body: String, code: Int = 200) =
    MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

  private fun summaryJson(id: String, title: String = id, count: Int = 2, watched: Int = 0) =
    """{"id":"$id","title":"$title","description":"d","is_pinned":false,"sort_order":0,"is_demo":true,
       "item_count":$count,"watched_count":$watched,"cover_posters":["https://img/a.jpg"],"version":3}"""

  private fun itemJson(id: String, title: String, status: String = "UNWATCHED", order: Int = 0) =
    """{"id":"$id","media":{"id":"m-$id","title":"$title","release_year":1990,"media_type":"movie",
        "poster_url":null,"genres":["Comedy"],"verified":false,"is_demo":true,"ratings":
        [{"source":"tmdb","value":7.5,"scale_max":10.0,"votes":120}]},
        "sort_order":$order,"watch_status":"$status","is_pinned":false,"is_excluded":false,
        "relevance_reason":"почему"}"""

  private fun detailJson(id: String, vararg items: String, count: Int = items.size) =
    """{"id":"$id","title":"Подборка","description":"d","is_pinned":false,"sort_order":0,"is_demo":true,
       "item_count":$count,"watched_count":0,"cover_posters":[],"version":3,
       "original_prompt":"запрос","current_prompt":"запрос","items":[${items.joinToString(",")}]}"""

  private suspend fun loadDetail() {
    server.enqueue(json(detailJson("c1", itemJson("i1", "Alpha"), itemJson("i2", "Beta", order = 1))))
    assertTrue(repo.refreshCollection("c1").isSuccess)
    server.takeRequest()
  }

  @Test
  fun refresh_follows_pagination_and_keeps_server_order() = runTest {
    server.enqueue(json("""{"items":[${summaryJson("a")},${summaryJson("b")}],"next_cursor":"CUR"}"""))
    server.enqueue(json("""{"items":[${summaryJson("c")}],"next_cursor":null}"""))
    assertTrue(repo.refreshCollections().isSuccess)

    assertEquals(listOf("a", "b", "c"), repo.collections.first().map { it.id })
    val first = server.takeRequest()
    assertEquals("install-test-0001", first.getHeader("X-Install-Id"))
    assertTrue(server.takeRequest().path!!.contains("cursor=CUR"))
  }

  @Test
  fun refresh_stores_poster_urls_and_counts_from_server() = runTest {
    server.enqueue(json("""{"items":[${summaryJson("a", count = 5, watched = 2)}]}"""))
    repo.refreshCollections()
    val c = repo.collections.first().single()
    assertEquals(5, c.itemCount)
    assertEquals(2, c.watchedCount)
    assertEquals(listOf("https://img/a.jpg"), c.coverPosters)
  }

  @Test
  fun refresh_removes_collections_deleted_elsewhere() = runTest {
    server.enqueue(json("""{"items":[${summaryJson("a")},${summaryJson("b")}]}"""))
    repo.refreshCollections()
    server.enqueue(json("""{"items":[${summaryJson("a")}]}"""))
    repo.refreshCollections()
    assertEquals(listOf("a"), repo.collections.first().map { it.id })
  }

  @Test
  fun refreshing_the_list_does_not_wipe_loaded_details() = runTest {
    loadDetail()
    server.enqueue(json("""{"items":[${summaryJson("c1", title = "Новое имя")}]}"""))
    repo.refreshCollections()
    val d = repo.collection("c1").first()!!
    assertEquals("Новое имя", d.summary.title)
    assertEquals(2, d.items.size)
    assertEquals("запрос", d.originalPrompt)
  }

  @Test
  fun offline_refresh_fails_with_network_error_and_cache_survives() = runTest {
    server.enqueue(json("""{"items":[${summaryJson("a")}]}"""))
    repo.refreshCollections()
    server.shutdown() // сервер недоступен: соединение отклоняется
    val result = repo.refreshCollections()
    assertTrue("got ${result.exceptionOrNull()}", result.exceptionOrNull() is ShelfError.Network)
    assertEquals(listOf("a"), repo.collections.first().map { it.id })
  }

  @Test
  fun server_error_body_becomes_readable_message() = runTest {
    server.enqueue(json("""{"error":{"code":"VERSION_CONFLICT","message":"Коллекция изменилась"}}""", 409))
    val e = repo.refreshCollections().exceptionOrNull() as ShelfError.Server
    assertEquals("VERSION_CONFLICT", e.code)
    assertEquals("Коллекция изменилась", e.message)
    assertEquals(409, e.status)
  }

  @Test
  fun non_json_error_page_does_not_crash() = runTest {
    server.enqueue(MockResponse().setResponseCode(502).setBody("<html>Bad gateway</html>"))
    val e = repo.refreshCollections().exceptionOrNull() as ShelfError.Server
    assertEquals("HTTP_502", e.code)
  }

  @Test
  fun watch_status_is_applied_immediately_and_sent_to_server() = runTest {
    loadDetail()
    server.enqueue(json(itemJson("i1", "Alpha", "WATCHED")))
    val result = repo.setWatchStatus("c1", "i1", WatchStatus.WATCHED)
    assertTrue(result.isSuccess)
    assertEquals(WatchStatus.WATCHED, repo.collection("c1").first()!!.items.first { it.id == "i1" }.watchStatus)
    val req = server.takeRequest()
    assertEquals("PATCH", req.method)
    assertEquals("/api/v1/collections/c1/items/i1", req.path)
    assertTrue(req.body.readUtf8().contains("\"watch_status\":\"WATCHED\""))
  }

  @Test
  fun watch_status_is_rolled_back_when_the_server_rejects_it() = runTest {
    loadDetail()
    server.enqueue(MockResponse().setResponseCode(500))
    val result = repo.setWatchStatus("c1", "i1", WatchStatus.WATCHED)
    assertTrue(result.isFailure)
    assertEquals(
      "локальное состояние не должно расходиться с сервером",
      WatchStatus.UNWATCHED,
      repo.collection("c1").first()!!.items.first { it.id == "i1" }.watchStatus,
    )
  }

  @Test
  fun watch_status_is_rolled_back_on_network_failure() = runTest {
    loadDetail()
    server.shutdown()
    val result = repo.setWatchStatus("c1", "i1", WatchStatus.WATCHLIST)
    assertTrue(result.exceptionOrNull() is ShelfError.Network)
    assertEquals(WatchStatus.UNWATCHED, repo.collection("c1").first()!!.items.first { it.id == "i1" }.watchStatus)
  }

  @Test
  fun excluded_item_is_removed_locally_after_server_confirms() = runTest {
    loadDetail()
    server.enqueue(MockResponse().setResponseCode(204))
    server.enqueue(json(detailJson("c1", itemJson("i2", "Beta", order = 1))))
    assertTrue(repo.excludeItem("c1", "i1").isSuccess)
    assertEquals(listOf("i2"), repo.collection("c1").first()!!.items.map { it.id })
    assertEquals("DELETE", server.takeRequest().method)
  }

  @Test
  fun excluded_item_stays_when_server_refuses() = runTest {
    loadDetail()
    server.enqueue(MockResponse().setResponseCode(500))
    assertTrue(repo.excludeItem("c1", "i1").isFailure)
    assertEquals(2, repo.collection("c1").first()!!.items.size)
  }

  @Test
  fun collection_deleted_on_server_is_dropped_from_cache_on_404() = runTest {
    loadDetail()
    server.enqueue(json("""{"error":{"code":"NOT_FOUND","message":"нет"}}""", 404))
    assertTrue(repo.refreshCollection("c1").isFailure)
    assertNull(repo.collection("c1").first())
  }

  @Test
  fun ratings_survive_the_cache_round_trip_with_their_source() = runTest {
    loadDetail()
    val rating = repo.collection("c1").first()!!.items.first().media.ratings.single()
    assertEquals("tmdb", rating.source)
    assertEquals(7.5, rating.value, 0.0)
    assertEquals(10.0, rating.scaleMax, 0.0)
  }

  @Test
  fun item_without_poster_has_null_url_not_an_empty_string() = runTest {
    loadDetail()
    assertNull(repo.collection("c1").first()!!.items.first().media.posterUrl)
  }

  @Test
  fun summary_only_collection_is_not_exposed_as_detail() = runTest {
    server.enqueue(json("""{"items":[${summaryJson("a")}]}"""))
    repo.refreshCollections()
    assertNull("детали ещё не загружены — UI должен показать загрузку", repo.collection("a").first())
  }

  @Test
  fun start_generation_sends_idempotency_key_and_request() = runTest {
    server.enqueue(json("""{"id":"j1","status":"RUNNING","operation":"create"}""", 202))
    val job = repo.startGeneration(
      GenerationRequest(Operation.CREATE, "доброе", count = 6), "key-123"
    ).getOrThrow()
    assertEquals("j1", job.id)
    val req = server.takeRequest()
    assertEquals("key-123", req.getHeader("Idempotency-Key"))
    val body = req.body.readUtf8()
    assertTrue(body.contains("\"operation\":\"create\"") && body.contains("\"count\":6"))
  }

  @Test
  fun apply_stores_the_new_collection_and_returns_its_id() = runTest {
    server.enqueue(json(detailJson("new1", itemJson("i1", "Alpha"))))
    server.enqueue(json("""{"items":[${summaryJson("new1")}]}"""))
    val id = repo.applyGeneration("j1", acceptedRemovals = emptyList(), excludeAdded = listOf("demo:x")).getOrThrow()
    assertEquals("new1", id)
    assertNotNull(repo.collection("new1").first())
    assertTrue(server.takeRequest().body.readUtf8().contains("demo:x"))
  }

  @Test
  fun preview_is_parsed_with_additions_removals_and_demo_flag() = runTest {
    server.enqueue(
      json(
        """{"id":"j1","status":"READY","operation":"rebuild","preview":{"collection_title":"T",
        "description":"D","is_demo":true,"kept_count":4,"warnings":["мало"],
        "added":[{"key":"demo:a","relevance_reason":"r","entry":{"title":"A","release_year":1999,"poster_url":null,"verified":false}}],
        "removed":[{"item_id":"i9","title":"Old","year":1980,"reason":"устарело","watched":true}]}}"""
      )
    )
    val p = repo.generation("j1").getOrThrow().preview!!
    assertTrue(p.isDemo)
    assertEquals("demo:a", p.added.single().key)
    assertEquals(true, p.removed.single().watched)
    assertEquals(4, p.keptCount)
    assertEquals(listOf("мало"), p.warnings)
  }

  @Test
  fun access_token_header_is_sent_only_when_configured() = runTest {
    server.enqueue(json("""{"items":[]}"""))
    server.enqueue(json("""{"items":[]}"""))
    val open = DefaultShelfRepository(ApiFactory.create(server.url("/").toString(), "install-test-0001"), dao)
    val protected = DefaultShelfRepository(
      ApiFactory.create(server.url("/").toString(), "install-test-0001", accessToken = "tok-123"), dao
    )
    open.refreshCollections()
    protected.refreshCollections()
    assertNull(server.takeRequest().getHeader("X-Access-Token"))
    assertEquals("tok-123", server.takeRequest().getHeader("X-Access-Token"))
  }

  @Test
  fun rejected_access_token_becomes_a_readable_server_error() = runTest {
    server.enqueue(json("""{"error":{"code":"ACCESS_TOKEN_REQUIRED","message":"Нужен корректный X-Access-Token"}}""", 401))
    val e = repo.refreshCollections().exceptionOrNull() as ShelfError.Server
    assertEquals("ACCESS_TOKEN_REQUIRED", e.code)
  }

  @Test
  fun garbage_body_is_reported_clearly_instead_of_crashing() = runTest {
    server.enqueue(MockResponse().setResponseCode(200).setBody("<html>proxy login</html>"))
    val e = repo.refreshCollections().exceptionOrNull() as ShelfError.Unexpected
    assertEquals("Сервер вернул непонятный ответ", e.message)
  }

  @Test
  fun unknown_fields_from_a_newer_server_are_ignored() = runTest {
    server.enqueue(json("""{"items":[{"id":"a","title":"A","brand_new_field":{"x":1}}]}"""))
    assertTrue(repo.refreshCollections().isSuccess)
  }

  @Test
  fun timeouts_map_to_network_errors() = runTest {
    server.enqueue(json("{}").setSocketPolicy(SocketPolicy.NO_RESPONSE))
    val slow = DefaultShelfRepository(
      ApiFactory.create(
        server.url("/").toString(), "install-test-0001",
        okhttp3.OkHttpClient.Builder().readTimeout(200, java.util.concurrent.TimeUnit.MILLISECONDS).build(),
      ),
      dao,
    )
    assertTrue(slow.refreshCollections().exceptionOrNull() is ShelfError.Network)
    assertTrue(SocketTimeoutException::class.java.simpleName.isNotEmpty())
  }
}
