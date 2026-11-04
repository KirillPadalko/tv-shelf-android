package app.shelf.tv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shelf.tv.data.db.CollectionEntity
import app.shelf.tv.data.db.ItemEntity
import app.shelf.tv.data.db.ShelfDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** «Перезапуск приложения»: база закрывается и открывается заново из того же файла. */
class PersistenceTest {
  private val context: Context = ApplicationProvider.getApplicationContext()
  private val dbName = "persistence-test.db"

  @Before fun clean() { context.deleteDatabase(dbName) }

  @After fun cleanup() { context.deleteDatabase(dbName) }

  private fun open() = Room.databaseBuilder(context, ShelfDatabase::class.java, dbName).build()

  private fun collection(id: String, position: Int = 0, title: String = id) =
    CollectionEntity(id, position, title, "d", false, 0, true, 2, 1, "", 1, "запрос", "запрос", true)

  private fun item(id: String, cid: String, status: String = "UNWATCHED", order: Int = 0) =
    ItemEntity(id, cid, order, status, false, "r", "m$id", "Фильм $id", null, 1990, "movie", null, null, null, "A|B", 100, "US", false, true, "[]")

  @Test
  fun collections_items_and_watch_status_survive_restart() = runBlocking {
    val first = open()
    first.dao().replaceDetail(collection("c1"), listOf(item("i1", "c1"), item("i2", "c1", order = 1)))
    first.dao().setWatchStatus("i1", "WATCHED")
    first.close()

    val second = open()
    val items = second.dao().observeItems("c1").first()
    assertEquals(listOf("i1", "i2"), items.map { it.id })
    assertEquals("WATCHED", items.first().watchStatus)
    assertEquals("запрос", second.dao().observeCollection("c1").first()!!.originalPrompt)
    second.close()
  }

  @Test
  fun replacing_the_list_keeps_details_of_known_collections_and_drops_stale_ones() = runBlocking {
    val db = open()
    db.dao().replaceDetail(collection("keep"), listOf(item("i1", "keep")))
    db.dao().replaceDetail(collection("gone"), listOf(item("i2", "gone")))

    db.dao().replaceCollections(listOf(collection("keep", position = 0, title = "Новое имя").copy(originalPrompt = "")))

    assertEquals(listOf("keep"), db.dao().observeCollections().first().map { it.id })
    val kept = db.dao().observeCollection("keep").first()!!
    assertEquals("Новое имя", kept.title)
    assertEquals("запрос", kept.originalPrompt) // подробности не затёрты
    assertEquals(1, db.dao().observeItems("keep").first().size)
    assertEquals(0, db.dao().observeItems("gone").first().size) // каскад
    db.close()
  }

  @Test
  fun list_order_follows_server_positions() = runBlocking {
    val db = open()
    db.dao().replaceCollections(listOf(collection("b", 1), collection("a", 0), collection("c", 2)))
    assertEquals(listOf("a", "b", "c"), db.dao().observeCollections().first().map { it.id })
    db.close()
  }
}
