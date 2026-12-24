package com.rkeelan.cairn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrangementTest {
    // Added in this order, then eggs and apples ticked, eggs first.
    private val list = listOf("Milk", "eggs", "Bread", "apples")
        .foldIndexed(ShoppingList()) { index, list, name -> list.add(name, now = 100L + index) }
        .tick("eggs", now = 200)
        .tick("apples", now = 201)

    private fun names(items: List<Item>) = items.map(Item::name)

    @Test
    fun byDefaultTheOldestIsFirstAndTheMostRecentlyBoughtFollow() {
        val arranged = list.arranged(Settings())

        assertEquals(listOf("Milk", "Bread"), names(arranged.needed))
        assertEquals(listOf("apples", "eggs"), names(arranged.bought))
        assertFalse(arranged.moreBought)
        assertFalse(arranged.isEmpty)
    }

    @Test
    fun theOrderAppliesToTheNeededItemsOnly() {
        val withCheese = list.add("Cheese", now = 300)
        val newest = withCheese.arranged(Settings(order = Order.NEWEST_FIRST))
        val alphabetical = withCheese.arranged(Settings(order = Order.ALPHABETICAL))

        assertEquals(listOf("Cheese", "Bread", "Milk"), names(newest.needed))
        assertEquals(listOf("Bread", "Cheese", "Milk"), names(alphabetical.needed))
        assertEquals(listOf("apples", "eggs"), names(newest.bought))
        assertEquals(listOf("apples", "eggs"), names(alphabetical.bought))
    }

    @Test
    fun boughtItemsComeAPageAtATime() {
        val many = (1..45).fold(ShoppingList()) { list, n -> list.add("Item $n", now = n.toLong()).tick("item $n", now = 100L + n) }

        val first = many.arranged(Settings())
        val all = many.arranged(Settings(), boughtShown = 3 * Arrangement.BOUGHT_PAGE)

        assertEquals(Arrangement.BOUGHT_PAGE, first.bought.size)
        assertEquals("Item 45", first.bought.first().name)
        assertTrue(first.moreBought)
        assertEquals(45, all.bought.size)
        assertFalse(all.moreBought)
    }

    @Test
    fun anArrangementWithNothingInItIsEmpty() {
        assertTrue(ShoppingList().arranged(Settings()).isEmpty)
        assertTrue(list.remove("eggs", now = 300).remove("apples", now = 301).remove("milk", now = 302).remove("bread", now = 303).arranged(Settings()).isEmpty)
    }

    // Bread at no store, the rest at stores, one of which the settings do not name.
    private val stocked = ShoppingList()
        .add("Milk", now = 100, store = "Costco")
        .add("Bread", now = 101)
        .add("Glue", now = 102, store = "Michael's")
        .add("Eggs", now = 103, store = "costco")
        .add("Yarn", now = 104, store = "Corner shop")
        .add("Soap", now = 105, store = "Walmart")
        .tick("soap", now = 200)

    private val stores = Settings(order = Order.BY_STORE, stores = listOf("Michael's", "Costco", "Walmart"))

    @Test
    fun byStoreTheStoresComeInTheSettingsOrderThenTheOthersThenNone() {
        val arranged = stocked.arranged(stores)

        assertEquals(listOf("Glue", "Milk", "Eggs", "Yarn", "Bread"), names(arranged.needed))
        assertEquals(listOf("Michael's", "Costco", "Corner shop", null), arranged.groups.map(StoreGroup::store))
        assertEquals(listOf("Milk", "Eggs"), names(arranged.groups[1].items))
        assertTrue(arranged.byStore)
        assertFalse(stocked.arranged(Settings()).byStore)
    }

    @Test
    fun anItemsRowCountsTheStoresHeadingsAboveIt() {
        val byStore = stocked.arranged(stores)
        val plain = stocked.arranged(Settings())

        // Michael's, Glue, Costco, Milk, Eggs, Corner shop, Yarn, no store, Bread.
        assertEquals(4, byStore.rowOf("eggs"))
        assertEquals(8, byStore.rowOf("bread"))
        assertEquals(-1, byStore.rowOf("soap"))
        assertEquals(1, plain.rowOf("bread"))
        assertEquals(-1, plain.rowOf("soap"))
    }

    @Test
    fun aListCanShowOneStoresItemsOrThoseAtNone() {
        val costco = stocked.arranged(Settings(shown = StoreFilter.At("COSTCO")))
        val walmart = stocked.arranged(Settings(shown = StoreFilter.At("Walmart")))
        val none = stocked.arranged(Settings(shown = StoreFilter.Unassigned))

        assertEquals(listOf("Milk", "Eggs"), names(costco.needed))
        assertEquals(emptyList<String>(), names(costco.bought))
        assertEquals(listOf("Soap"), names(walmart.bought))
        assertEquals(listOf("Bread"), names(none.needed))
        assertEquals(6, stocked.arranged(Settings(shown = StoreFilter.Every)).let { it.needed.size + it.bought.size })
    }

    @Test
    fun storesCanBeAddedRemovedAndMovedEarlier() {
        val settings = Settings(stores = listOf("Costco", "Walmart"))

        assertEquals(listOf("Costco", "Walmart", "Dollar Tree"), settings.withStore(" Dollar  Tree").stores)
        assertEquals(settings, settings.withStore("costco"))
        assertEquals(settings, settings.withStore(" "))
        assertEquals(listOf("Walmart"), settings.withoutStore("COSTCO").stores)
        assertEquals(listOf("Walmart", "Costco"), settings.withStoreEarlier("walmart").stores)
        assertEquals(settings, settings.withStoreEarlier("Costco"))
        assertEquals(settings, settings.withStoreEarlier("Indigo"))
    }

    @Test
    fun removingTheStoreTheListShowsShowsEveryItemAgain() {
        val settings = Settings(stores = listOf("Costco", "Walmart"))

        assertEquals(StoreFilter.Every, settings.copy(shown = StoreFilter.At("Costco")).withoutStore("Costco").shown)
        assertEquals(StoreFilter.At("Walmart"), settings.copy(shown = StoreFilter.At("Walmart")).withoutStore("Costco").shown)
        assertEquals(StoreFilter.Unassigned, settings.copy(shown = StoreFilter.Unassigned).withoutStore("Costco").shown)
    }

    @Test
    fun anItemsOwnStoreIsOfferedEvenIfTheSettingsNoLongerHaveIt() {
        val settings = Settings(stores = listOf("Costco", "Walmart"))

        assertEquals(listOf("Costco", "Walmart"), settings.storeChoices())
        assertEquals(listOf("Costco", "Walmart"), settings.storeChoices("costco"))
        assertEquals(listOf("Costco", "Walmart", "Corner shop"), settings.storeChoices("Corner shop"))
        assertEquals(listOf("Costco", "Walmart", "Corner shop", "Michael's"), settings.storesToShow(stocked))
    }

    @Test
    fun theSettingsStartWithTheDefaultStores() {
        assertEquals(DEFAULT_STORES, Settings().stores)
        assertEquals(DEFAULT_STORES.size, DEFAULT_STORES.map(::storeKey).toSet().size)
    }

    @Test
    fun theStoresToAddAtComeInOrderOfUseThenInTheSettingsOrder() {
        val settings = Settings(stores = listOf("Costco", "Walmart", "Loblaws", "Indigo"))
        val used = ShoppingList()
            .add("Milk", now = 100, store = "Loblaws")
            .add("Glue", now = 101, store = "walmart")
            .add("Eggs", now = 102, store = "Loblaws")
            .add("Book", now = 103, store = "Corner shop")

        assertEquals(listOf("Costco", "Walmart", "Loblaws", "Indigo"), settings.storesByUse(ShoppingList()))
        assertEquals(listOf("Loblaws", "Walmart", "Costco", "Indigo"), settings.storesByUse(used))
        // A store is used again when an item there is ticked off.
        assertEquals(listOf("Walmart", "Loblaws", "Costco", "Indigo"), settings.storesByUse(used.tick("glue", now = 200)))
        // A store the settings don't name is offered only while it is picked.
        assertEquals(listOf("Corner shop", "Loblaws", "Walmart", "Costco", "Indigo"), settings.storesByUse(used, current = "Corner shop"))
        assertEquals(listOf("Loblaws", "Walmart", "Costco", "Indigo", "Bakery"), settings.storesByUse(used, current = "Bakery"))
    }
}
