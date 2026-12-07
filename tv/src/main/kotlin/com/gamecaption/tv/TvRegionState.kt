package com.gamecaption.tv

import android.content.Context
import com.gamecaption.shared.Protocol
import com.gamecaption.shared.TvRegions
import kotlinx.coroutines.flow.MutableStateFlow

internal object TvRegionState {
    val config = MutableStateFlow(TvRegions.initial)
    val reference = MutableStateFlow<String?>(null)
    var changed: ((TvRegions) -> Unit)? = null
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val json = context.getSharedPreferences("tv_regions", Context.MODE_PRIVATE).getString("config", null)
        val saved = json?.let { runCatching { Protocol.decode(it) }.getOrNull() as? TvRegions }
        if (saved != null && saved.valid()) config.value = saved
    }

    fun set(context: Context, next: TvRegions, notify: Boolean = true) {
        load(context)
        if (!next.valid() || config.value == next) return
        val prefs = context.getSharedPreferences("tv_regions", Context.MODE_PRIVATE).edit()
        for (previous in config.value.regions) {
            if (next.regions.firstOrNull { it.id == previous.id }?.area != previous.area) prefs.remove(previous.id)
        }
        config.value = next
        prefs.putString("config", Protocol.encode(next)).apply()
        if (notify) changed?.invoke(next)
    }

    fun saveReference(context: Context, id: String, points: List<Int>) {
        context.getSharedPreferences("tv_regions", Context.MODE_PRIVATE).edit().putString(id, points.joinToString(",")).apply()
    }

    fun readReference(context: Context, id: String): List<Int> =
        context.getSharedPreferences("tv_regions", Context.MODE_PRIVATE).getString(id, null)
            ?.split(',')?.mapNotNull(String::toIntOrNull).orEmpty()
}
