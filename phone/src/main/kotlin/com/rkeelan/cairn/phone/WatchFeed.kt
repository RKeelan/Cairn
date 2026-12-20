package com.rkeelan.cairn.phone

import com.rkeelan.cairn.core.CachedLists
import com.rkeelan.cairn.core.Settings
import com.rkeelan.cairn.core.ShoppingList
import com.rkeelan.cairn.core.Status
import com.rkeelan.cairn.link.Tick
import com.rkeelan.cairn.link.WatchItem
import com.rkeelan.cairn.link.WatchList

/**
 * [list] as the watch shows it: every needed and bought item that [settings] show, as when they show only one store's, ranked in the order they give
 * the needed ones. A bought item is ranked as if it were needed, so that unticking it on the watch puts it back where it was.
 */
fun watchList(list: ShoppingList, settings: Settings, id: String? = null, name: String? = null): WatchList {
    val items = list.items.filter { it.status != Status.REMOVED && settings.shown.shows(it) }.sortedWith(settings.comparator)
    return WatchList(
        items.mapIndexed { rank, item ->
            WatchItem(
                key = if (id == null) item.key else " $id/${item.key}",
                name = item.name,
                amount = item.amount.toString(),
                bought = item.status == Status.BOUGHT,
                rank = rank,
                changedAt = item.changedAt,
            )
        },
        id = id,
        name = name,
    )
}

/** [list] with [tick] from the watch taken. */
fun ShoppingList.with(tick: Tick): ShoppingList = ticked(tick.key, tick.bought, tick.at)

/** The active list in the original wire format, with the other copies available to a watch that can switch between them. */
fun watchLists(cache: CachedLists, settings: Settings): WatchList? {
    val id = cache.activeId ?: return null
    val active = watchList(cache.active, settings, id, cache.lists.firstOrNull { it.id == id }?.name)
    return active.copy(
        otherLists = cache.lists.filterNot { it.id == id }.map { watchList(cache.copyOf(it.id), settings, it.id, it.name) },
    )
}

/**
 * Item keys on the wire include the list ID. An older watch echoes the same key back unchanged. A leading space distinguishes
 * these keys from the normalised keys in ticks queued before multiple lists were available.
 */
fun Tick.target(legacyId: String?): Pair<String, Tick>? {
    if (!key.startsWith(' ')) return legacyId?.let { it to this }
    val slash = key.indexOf('/')
    if (slash <= 1) return null
    return key.substring(1, slash) to copy(key = key.substring(slash + 1))
}
