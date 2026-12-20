package com.rkeelan.cairn.phone

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rkeelan.cairn.core.CachedLists
import com.rkeelan.cairn.core.Item
import com.rkeelan.cairn.core.ListStore
import com.rkeelan.cairn.core.ShoppingList
import com.rkeelan.cairn.core.Status
import kotlinx.serialization.json.Json

/** An item in a local copy. [unsent] marks one changed here that the server has not yet taken. */
@Entity(tableName = "items", primaryKeys = ["listId", "key"])
data class ItemRow(
    val listId: String,
    val key: String,
    val name: String,
    val quantity: Double?,
    val unit: String?,
    val status: Status,
    val addedAt: Long,
    val changedAt: Long,
    val store: String?,
    val unsent: Boolean,
) {
    constructor(listId: String, item: Item, unsent: Boolean) :
        this(listId, item.key, item.name, item.quantity, item.unit, item.status, item.addedAt, item.changedAt, item.store, unsent)

    fun item(): Item = Item(key, name, quantity, unit, status, addedAt, changedAt, store)
}

/** The last synced revision of one local copy. The empty string identifies the draft before the first sync. */
@Entity(tableName = "copy")
data class CopyRow(@PrimaryKey val listId: String, val revision: Long)

/** The catalogue and selected list of the account whose copies are on this device. */
@Entity(tableName = "catalogue")
data class CatalogueRow(val email: String?, val activeId: String?, val lists: String, val legacyId: String?, @PrimaryKey val id: Int = 0)

@Dao
abstract class ListDao {
    @Query("SELECT * FROM items")
    abstract suspend fun items(): List<ItemRow>

    @Query("SELECT * FROM copy")
    abstract suspend fun copies(): List<CopyRow>

    @Query("SELECT * FROM catalogue")
    abstract suspend fun catalogue(): CatalogueRow?

    @Upsert
    abstract suspend fun put(items: List<ItemRow>)

    @Upsert
    abstract suspend fun putCopies(copies: List<CopyRow>)

    @Upsert
    abstract suspend fun put(catalogue: CatalogueRow)

    @Query("DELETE FROM items WHERE listId = :id")
    abstract suspend fun deleteItems(id: String)

    @Query("DELETE FROM copy WHERE listId = :id")
    abstract suspend fun deleteCopy(id: String)

    @Transaction
    open suspend fun load(): CachedLists {
        val catalogue = catalogue() ?: return CachedLists()
        val items = items().groupBy(ItemRow::listId)
        val copies = copies().associate { row ->
            val rows = items[row.listId].orEmpty()
            val unsent = rows.filter(ItemRow::unsent).map(ItemRow::key).toSet()
            row.listId.ifEmpty { null } to ShoppingList.of(rows.map(ItemRow::item), unsent, row.revision)
        }
        return CachedLists(catalogue.email, catalogue.activeId, Json.decodeFromString(catalogue.lists), copies, catalogue.legacyId)
    }

    @Transaction
    open suspend fun save(cache: CachedLists, changed: Map<String?, Collection<Item>>) {
        val revisions = cache.copies.map { (id, list) -> CopyRow(id.orEmpty(), list.revision) }
        val retained = revisions.map(CopyRow::listId).toSet()
        for (copy in copies()) {
            if (copy.listId !in retained) {
                deleteItems(copy.listId)
                deleteCopy(copy.listId)
            }
        }
        put(CatalogueRow(cache.email, cache.activeId, Json.encodeToString(cache.lists), cache.legacyId))
        putCopies(revisions)
        put(changed.flatMap { (id, items) -> items.map { ItemRow(id.orEmpty(), it, it.key in cache.copyOf(id).unsent) } })
    }
}

@Database(entities = [ItemRow::class, CopyRow::class, CatalogueRow::class], version = 3)
abstract class ListDatabase : RoomDatabase() {
    abstract fun lists(): ListDao

    companion object {
        fun build(builder: RoomDatabase.Builder<ListDatabase>): ListDatabase = builder.addMigrations(ADD_STORES, ADD_LISTS).build()

        val ADD_STORES = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE items ADD COLUMN store TEXT")
        }

        val ADD_LISTS = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE items RENAME TO old_items")
                db.execSQL("ALTER TABLE copy RENAME TO old_copy")
                db.execSQL(
                    "CREATE TABLE items (listId TEXT NOT NULL, `key` TEXT NOT NULL, name TEXT NOT NULL, quantity REAL, unit TEXT, " +
                        "status TEXT NOT NULL, addedAt INTEGER NOT NULL, changedAt INTEGER NOT NULL, store TEXT, unsent INTEGER NOT NULL, " +
                        "PRIMARY KEY(listId, `key`))",
                )
                db.execSQL("CREATE TABLE copy (listId TEXT NOT NULL PRIMARY KEY, revision INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE catalogue (email TEXT, activeId TEXT, lists TEXT NOT NULL, legacyId TEXT, id INTEGER NOT NULL PRIMARY KEY)")
                db.execSQL("INSERT INTO catalogue SELECT NULL, listId, '[]', listId, 0 FROM old_copy")
                db.execSQL("INSERT INTO copy SELECT coalesce(listId, ''), revision FROM old_copy")
                db.execSQL(
                    "INSERT INTO items SELECT coalesce((SELECT listId FROM old_copy), ''), " +
                        "`key`, name, quantity, unit, status, addedAt, changedAt, store, unsent FROM old_items",
                )
                db.execSQL("DROP TABLE old_items")
                db.execSQL("DROP TABLE old_copy")
            }
        }
    }
}

class RoomListStore(private val dao: ListDao) : ListStore {
    override suspend fun load(): CachedLists = dao.load()

    override suspend fun save(cache: CachedLists, changed: Map<String?, Collection<Item>>) = dao.save(cache, changed)
}
