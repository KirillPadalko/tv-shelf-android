package app.shelf.tv.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Кэш коллекций. Источник истины — сервер; кэш нужен для мгновенного показа и работы без связи. */
@Entity(tableName = "collections")
data class CollectionEntity(
  @PrimaryKey val id: String,
  val position: Int,
  val title: String,
  val description: String,
  val isPinned: Boolean,
  val sortOrder: Int,
  val isDemo: Boolean,
  val itemCount: Int,
  val watchedCount: Int,
  val coverPosters: String, // URL через '\n'
  val version: Int,
  val originalPrompt: String = "",
  val currentPrompt: String = "",
  val detailLoaded: Boolean = false,
)

@Entity(
  tableName = "items",
  foreignKeys =
    [
      ForeignKey(
        entity = CollectionEntity::class,
        parentColumns = ["id"],
        childColumns = ["collectionId"],
        onDelete = ForeignKey.CASCADE,
      )
    ],
  indices = [Index("collectionId")],
)
data class ItemEntity(
  @PrimaryKey val id: String,
  val collectionId: String,
  val sortOrder: Int,
  val watchStatus: String,
  val isPinned: Boolean,
  val relevanceReason: String?,
  val mediaId: String,
  val title: String,
  val originalTitle: String?,
  val year: Int?,
  val mediaType: String,
  val overview: String?,
  val posterUrl: String?,
  val backdropUrl: String?,
  val genres: String, // через '|'
  val runtime: Int?,
  val countries: String, // через '|'
  val verified: Boolean,
  val isDemo: Boolean,
  val ratingsJson: String,
)

@Dao
abstract class ShelfDao {
  @Query("SELECT * FROM collections ORDER BY position") abstract fun observeCollections(): Flow<List<CollectionEntity>>

  @Query("SELECT * FROM collections WHERE id = :id") abstract fun observeCollection(id: String): Flow<CollectionEntity?>

  @Query("SELECT * FROM items WHERE collectionId = :id ORDER BY sortOrder")
  abstract fun observeItems(id: String): Flow<List<ItemEntity>>

  @Query("SELECT id FROM collections") abstract suspend fun collectionIds(): List<String>

  @Query("SELECT position FROM collections WHERE id = :id") abstract suspend fun position(id: String): Int?

  @Query("DELETE FROM collections WHERE id IN (:ids)") abstract suspend fun deleteCollections(ids: List<String>)

  @Query("DELETE FROM collections WHERE id = :id") abstract suspend fun deleteCollection(id: String)

  @Query("DELETE FROM items WHERE collectionId = :collectionId") abstract suspend fun clearItems(collectionId: String)

  @Upsert abstract suspend fun upsertCollection(entity: CollectionEntity)

  @Upsert abstract suspend fun upsertItems(items: List<ItemEntity>)

  @Query(
    """UPDATE collections SET position = :position, title = :title, description = :description,
       isPinned = :isPinned, sortOrder = :sortOrder, isDemo = :isDemo, itemCount = :itemCount,
       watchedCount = :watchedCount, coverPosters = :coverPosters, version = :version WHERE id = :id"""
  )
  abstract suspend fun updateSummary(
    id: String,
    position: Int,
    title: String,
    description: String,
    isPinned: Boolean,
    sortOrder: Int,
    isDemo: Boolean,
    itemCount: Int,
    watchedCount: Int,
    coverPosters: String,
    version: Int,
  )

  @Query("UPDATE items SET watchStatus = :status WHERE id = :itemId")
  abstract suspend fun setWatchStatus(itemId: String, status: String)

  @Query("UPDATE items SET isPinned = :pinned WHERE id = :itemId")
  abstract suspend fun setItemPinned(itemId: String, pinned: Boolean)

  @Query("SELECT * FROM items WHERE id = :itemId") abstract suspend fun item(itemId: String): ItemEntity?

  @Query("DELETE FROM items WHERE id = :itemId") abstract suspend fun deleteItem(itemId: String)

  @Query("UPDATE collections SET title = :title WHERE id = :id")
  abstract suspend fun setTitle(id: String, title: String)

  /** Подменяет список коллекций серверным, сохраняя загруженные детали (промпты, элементы). */
  @Transaction
  open suspend fun replaceCollections(remote: List<CollectionEntity>) {
    val remoteIds = remote.map { it.id }.toSet()
    val stale = collectionIds().filterNot { it in remoteIds }
    if (stale.isNotEmpty()) deleteCollections(stale)
    val known = collectionIds().toSet()
    remote.forEach { c ->
      if (c.id in known) {
        updateSummary(
          c.id, c.position, c.title, c.description, c.isPinned, c.sortOrder, c.isDemo,
          c.itemCount, c.watchedCount, c.coverPosters, c.version,
        )
      } else {
        upsertCollection(c)
      }
    }
  }

  @Transaction
  open suspend fun replaceDetail(collection: CollectionEntity, items: List<ItemEntity>) {
    // Позицию в списке задаёт только список коллекций; детали её не меняют.
    val position = position(collection.id) ?: (Int.MAX_VALUE / 2)
    upsertCollection(collection.copy(position = position))
    clearItems(collection.id)
    upsertItems(items)
  }
}

@Database(entities = [CollectionEntity::class, ItemEntity::class], version = 1, exportSchema = true)
abstract class ShelfDatabase : RoomDatabase() {
  abstract fun dao(): ShelfDao
}
