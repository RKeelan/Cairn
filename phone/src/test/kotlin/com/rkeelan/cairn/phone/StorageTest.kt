package com.rkeelan.cairn.phone

import android.content.Context
import androidx.room.Room
import com.rkeelan.cairn.core.Amount
import com.rkeelan.cairn.core.CachedLists
import com.rkeelan.cairn.core.Item
import com.rkeelan.cairn.core.Order
import com.rkeelan.cairn.core.Settings
import com.rkeelan.cairn.core.ShoppingList
import com.rkeelan.cairn.core.Status
import com.rkeelan.cairn.core.StoreFilter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class StorageTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val database = Room.inMemoryDatabaseBuilder(context, ListDatabase::class.java).allowMainThreadQueries().build()
    private val store = RoomListStore(database.lists())

    @After
    fun close() = database.close()

    @Test
    fun nothingSavedLoadsAsAnEmptyCopyOfNoList() = runTest {
        assertEquals(CachedLists(), store.load())
    }

    @Test
    fun aSavedCopyLoadsAsItWas() = runTest {
        val unsynced = ShoppingList().add("Milk", now = 100, amount = Amount(2.0, "L")).add("Eggs", now = 101).tick("eggs", now = 102)
        store.save(CachedLists(copies = mapOf(null to unsynced)), mapOf(null to unsynced.items))
        assertEquals(CachedLists(copies = mapOf(null to unsynced)), store.load())

        // Adopting a draft moves its rows and keeps the unsent edits.
        val synced = unsynced.synced(sent = listOf(unsynced["eggs"]!!), received = emptyList(), revision = 7).remove("milk", now = 200)
        store.save(CachedLists(activeId = "list-1", copies = mapOf("list-1" to synced)), mapOf("list-1" to synced.items))

        assertEquals(CachedLists(activeId = "list-1", copies = mapOf("list-1" to synced)), store.load())
        assertEquals(setOf("milk"), store.load().active.unsent)
    }

    @Test
    fun anItemsStoreIsKept() = runTest {
        val list = ShoppingList().add("Milk", now = 100, store = "Costco").add("Eggs", now = 101)
        store.save(CachedLists(activeId = "list-1", copies = mapOf("list-1" to list)), mapOf("list-1" to list.items))

        assertEquals("Costco", store.load().active["milk"]?.store)
        assertNull(store.load().active["eggs"]?.store)
    }

    @Test
    fun itemsKeptBeforeStoresComeThroughTheMigrationWithNone() = runTest {
        val name = "migrated.db"
        context.deleteDatabase(name)
        // A database as version 1 of the app left it, with Room's record of the schema it was made with.
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL(
                "CREATE TABLE items (`key` TEXT NOT NULL, `name` TEXT NOT NULL, `quantity` REAL, `unit` TEXT, `status` TEXT NOT NULL, " +
                    "`addedAt` INTEGER NOT NULL, `changedAt` INTEGER NOT NULL, `unsent` INTEGER NOT NULL, PRIMARY KEY(`key`))",
            )
            old.execSQL("CREATE TABLE copy (`listId` TEXT, `revision` INTEGER NOT NULL, `id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            old.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, 'd87523f9f82d3f81a49a8e4ab1849ed6')")
            old.execSQL("INSERT INTO items VALUES ('milk', 'Milk', 2.0, 'L', 'NEEDED', 100, 100, 1)")
            old.execSQL("INSERT INTO copy VALUES ('list-1', 7, 0)")
            old.version = 1
        }

        val migrated = ListDatabase.build(Room.databaseBuilder(context, ListDatabase::class.java, name).allowMainThreadQueries())
        try {
            val saved = RoomListStore(migrated.lists()).load()
            assertEquals("list-1", saved.activeId)
            assertEquals(Item("milk", "Milk", 2.0, "L", Status.NEEDED, addedAt = 100, changedAt = 100), saved.active["milk"])
            assertEquals(setOf("milk"), saved.active.unsent)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun onlyTheRowsGivenAreWritten() = runTest {
        val list = ShoppingList().add("Milk", now = 100).add("Eggs", now = 101)
        store.save(CachedLists(activeId = "list-1", copies = mapOf("list-1" to list)), mapOf("list-1" to list.items))

        // Storage is told nothing changed, so it keeps the rows it has.
        store.save(CachedLists(activeId = "list-1", copies = mapOf("list-1" to list.tick("milk", now = 200))), emptyMap())

        assertEquals(list.items.toSet(), store.load().active.items.toSet())
    }

    @Test
    fun aClearedStoreLoadsAsEmpty() = runTest {
        val list = ShoppingList().add("Milk", now = 100)
        store.save(CachedLists(activeId = "list-1", copies = mapOf("list-1" to list)), mapOf("list-1" to list.items))

        store.save(CachedLists(), emptyMap())

        assertEquals(CachedLists(), store.load())
    }

    @Test
    fun switchingKeepsCopiesWithTheSameItemKeySeparate() = runTest {
        val first = ShoppingList().add("Milk", now = 100)
        val second = ShoppingList().add("Milk", now = 200).tick("milk", now = 300)
        val copies = mapOf<String?, ShoppingList>("list-1" to first, "list-2" to second)
        val cache = CachedLists(activeId = "list-1", copies = copies)
        store.save(cache, copies.mapValues { it.value.items })
        store.save(cache.copy(activeId = "list-2"), emptyMap())

        assertEquals(cache.copy(activeId = "list-2"), RoomListStore(database.lists()).load())
    }

    @Test
    fun settingsAreKeptBetweenRuns() {
        val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val settings = SettingsStore(preferences)
        assertEquals(Settings(), settings.settings.value)

        settings.set(Settings(order = Order.ALPHABETICAL))

        assertEquals(Settings(Order.ALPHABETICAL), settings.settings.value)
        assertEquals(Settings(Order.ALPHABETICAL), SettingsStore(preferences).settings.value)
    }

    @Test
    fun theStoresAndWhichTheListShowsAreKeptBetweenRuns() {
        val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val settings = SettingsStore(preferences)

        val atCostco = Settings(order = Order.BY_STORE, stores = listOf("Costco", "Dollar Tree"), shown = StoreFilter.At("Costco"))
        settings.set(atCostco)
        assertEquals(atCostco, SettingsStore(preferences).settings.value)

        settings.set(atCostco.copy(stores = emptyList(), shown = StoreFilter.Unassigned))
        assertEquals(atCostco.copy(stores = emptyList(), shown = StoreFilter.Unassigned), SettingsStore(preferences).settings.value)

        settings.set(atCostco.copy(shown = StoreFilter.Every))
        assertEquals(atCostco.copy(shown = StoreFilter.Every), SettingsStore(preferences).settings.value)
    }

    @Test
    fun aSettingThisVersionLacksReadsAsTheDefault() {
        val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        preferences.edit().putString("order", "BY_AISLE").commit()

        assertEquals(Settings(Order.OLDEST_FIRST), SettingsStore(preferences).settings.value)
    }
}
