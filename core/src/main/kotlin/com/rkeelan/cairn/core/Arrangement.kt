package com.rkeelan.cairn.core

/** The order the needed items are shown in. */
enum class Order {
    OLDEST_FIRST,
    NEWEST_FIRST,
    ALPHABETICAL,

    /** Gathered by store, the stores in alphabetical order and the oldest item first at each. The items with no store come last. */
    BY_STORE,
    ;

    /** Puts items in this order. */
    val comparator: Comparator<Item> get() = when (this) {
        OLDEST_FIRST -> oldestFirst
        NEWEST_FIRST -> compareByDescending(Item::addedAt).thenBy(Item::key)
        ALPHABETICAL -> compareBy(Item::key)
        BY_STORE -> compareBy<Item, String?>(nullsLast()) { it.store?.let(::storeKey) }.then(oldestFirst)
    }

    private companion object {
        val oldestFirst: Comparator<Item> = compareBy(Item::addedAt).thenBy(Item::key)
    }
}

/** The stores the settings start with, which can be changed there. */
val DEFAULT_STORES = listOf(
    "Dollarama",
    "Costco",
    "Loblaws",
    "Walmart",
    "Dollar Tree",
    "Thrift",
    "Bath and Body Works",
    "Winners",
    "Homesense",
    "Marshall's",
    "Indigo",
    "Canada Strong",
    "Michael's",
)

/** What identifies a store: names that differ only in case or spacing are one store. */
fun storeKey(store: String): String = keyOf(store)

/** Which items the list shows, by where they are bought. */
sealed interface StoreFilter {
    /** Whether the list shows [item]. */
    fun shows(item: Item): Boolean

    /** Every item, whatever its store. */
    data object Every : StoreFilter {
        override fun shows(item: Item) = true
    }

    /** Only the items with no store. */
    data object Unassigned : StoreFilter {
        override fun shows(item: Item) = item.store == null
    }

    /** Only the items bought at [store]. */
    data class At(val store: String) : StoreFilter {
        override fun shows(item: Item) = item.store?.let(::storeKey) == storeKey(store)
    }
}

/**
 * How the list is shown. The phone keeps the settings, and the watch follows the phone's. [stores] are the stores an item can be bought at, in no
 * particular order: [storeChoices] and [storesToShow] put them in the order to show them in. [shown] says which items the list shows.
 */
data class Settings(val order: Order = Order.OLDEST_FIRST, val stores: List<String> = DEFAULT_STORES, val shown: StoreFilter = StoreFilter.Every) {
    /** Puts the needed items in the order these settings give. */
    val comparator: Comparator<Item> get() = order.comparator

    /** These settings with [store] among the stores. A blank name, or one already there, changes nothing. */
    fun withStore(store: String): Settings {
        val name = storeOf(store) ?: return this
        return if (stores.any { storeKey(it) == storeKey(name) }) this else copy(stores = stores + name)
    }

    /** These settings without [store]. A list showing only that store's items shows every item again. */
    fun withoutStore(store: String): Settings {
        val key = storeKey(store)
        val shownThere = (shown as? StoreFilter.At)?.let { storeKey(it.store) == key } ?: false
        return copy(stores = stores.filterNot { storeKey(it) == key }, shown = if (shownThere) StoreFilter.Every else shown)
    }

    /** The stores to offer for an item now at [current], in alphabetical order: those in the settings, and [current] if it is not among them. */
    fun storeChoices(current: String? = null): List<String> = alphabetical(stores + listOfNotNull(current))

    /**
     * The stores to offer for showing [list] by, in alphabetical order: those in the settings, and any other store an item on the list has, so that
     * an item at a store since taken out of the settings can still be found.
     */
    fun storesToShow(list: ShoppingList): List<String> = alphabetical(stores + (list.needed + list.bought).mapNotNull(Item::store))

    // Each store once, named as it first is in [stores].
    private fun alphabetical(stores: List<String>): List<String> = stores.distinctBy(::storeKey).sortedBy(::storeKey)
}

/** The needed items at one [store], or with no store if it is null, which a list arranged by store shows under a heading. */
data class StoreGroup(val store: String?, val items: List<Item>)

/**
 * The list as a screen shows it: the [needed] items, then the [bought] ones under their own heading, the most recently ticked first. [bought] holds
 * as many as were asked for, and [moreBought] says whether there are others, which the screen asks for as it is scrolled towards its end. With
 * [byStore], the needed items are in [Order.BY_STORE], and [groups] gathers them under their stores.
 */
data class Arrangement(val needed: List<Item>, val bought: List<Item>, val moreBought: Boolean, val byStore: Boolean = false) {
    val isEmpty: Boolean get() = needed.isEmpty() && bought.isEmpty()

    /** The needed items in runs that share a store, in their order. */
    val groups: List<StoreGroup> by lazy {
        val runs = mutableListOf<MutableList<Item>>()
        for (item in needed) {
            val run = runs.lastOrNull()
            if (run != null && run.first().store?.let(::storeKey) == item.store?.let(::storeKey)) run += item else runs += mutableListOf(item)
        }
        runs.map { StoreGroup(it.first().store, it) }
    }

    /**
     * The place of the needed item with this [key] among the rows a screen shows, the stores' headings counted when there are some, or -1 if no
     * needed item has it.
     */
    fun rowOf(key: String): Int {
        if (!byStore) return needed.indexOfFirst { it.key == key }
        var row = 0
        for (group in groups) {
            val index = group.items.indexOfFirst { it.key == key }
            if (index >= 0) return row + 1 + index
            row += 1 + group.items.size
        }
        return -1
    }

    companion object {
        /**
         * How many bought items a screen shows at first, and how many more it asks for each time. `WatchViewModel.BOUGHT_PAGE` in :wear, which
         * does not depend on :core, must match.
         */
        const val BOUGHT_PAGE = 20
    }
}

/** The list as [settings] lay it out, with up to [boughtShown] bought items. Only the items [Settings.shown] lets through are in it. */
fun ShoppingList.arranged(settings: Settings, boughtShown: Int = Arrangement.BOUGHT_PAGE): Arrangement {
    val boughtShowing = bought.filter(settings.shown::shows)
    return Arrangement(
        needed = needed.filter(settings.shown::shows).sortedWith(settings.comparator),
        bought = boughtShowing.take(boughtShown),
        moreBought = boughtShowing.size > boughtShown,
        byStore = settings.order == Order.BY_STORE,
    )
}
