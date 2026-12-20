package com.rkeelan.cairn.wear

import android.content.Context
import androidx.core.content.edit
import androidx.wear.tiles.TileService as Tiles

/** The watch's own selection, also used by its tile. */
class WatchSelection(private val context: Context) {
    private val preferences = context.getSharedPreferences("lists", Context.MODE_PRIVATE)

    val id: String? get() = preferences.getString("selected", null)

    fun set(id: String) {
        preferences.edit { putString("selected", id) }
        Tiles.getUpdater(context).requestUpdate(TileService::class.java)
    }
}
