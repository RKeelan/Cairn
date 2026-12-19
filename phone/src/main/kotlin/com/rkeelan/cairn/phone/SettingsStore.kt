package com.rkeelan.cairn.phone

import android.content.SharedPreferences
import androidx.core.content.edit
import com.rkeelan.cairn.core.Order
import com.rkeelan.cairn.core.Settings
import com.rkeelan.cairn.core.StoreFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the list is shown, kept in [preferences]. The watch follows these settings too. */
class SettingsStore(private val preferences: SharedPreferences) {
    private val current = MutableStateFlow(read())

    val settings: StateFlow<Settings> = current.asStateFlow()

    fun set(settings: Settings) {
        preferences.edit {
            putString(ORDER, settings.order.name)
            // A store's name is tidied, so it never holds a line break.
            putString(STORES, settings.stores.joinToString("\n"))
            when (val shown = settings.shown) {
                StoreFilter.Every -> putString(SHOWN, EVERY).remove(SHOWN_STORE)
                StoreFilter.Unassigned -> putString(SHOWN, UNASSIGNED).remove(SHOWN_STORE)
                is StoreFilter.At -> putString(SHOWN, AT).putString(SHOWN_STORE, shown.store)
            }
        }
        current.value = settings
    }

    private fun read(): Settings {
        val defaults = Settings()
        val order = Order.entries.firstOrNull { it.name == preferences.getString(ORDER, null) } ?: defaults.order
        // Stores never set are the default ones. Stores set and then all removed are none.
        val stores = preferences.getString(STORES, null)?.let { saved -> saved.split("\n").filter(String::isNotEmpty) } ?: defaults.stores
        val shown = when (preferences.getString(SHOWN, null)) {
            UNASSIGNED -> StoreFilter.Unassigned
            AT -> preferences.getString(SHOWN_STORE, null)?.let(StoreFilter::At) ?: defaults.shown
            else -> defaults.shown
        }
        return Settings(order, stores, shown)
    }

    private companion object {
        const val ORDER = "order"
        const val STORES = "stores"
        const val SHOWN = "shown"
        const val SHOWN_STORE = "shown_store"

        const val EVERY = "every"
        const val UNASSIGNED = "unassigned"
        const val AT = "at"
    }
}
