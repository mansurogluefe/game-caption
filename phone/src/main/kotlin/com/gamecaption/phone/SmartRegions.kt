package com.gamecaption.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.gamecaption.shared.RegionBounds
import com.gamecaption.shared.SIGNATURE_COLUMNS
import com.gamecaption.shared.SIGNATURE_ROWS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.roundToInt

@Serializable
internal enum class RegionMode(val label: String) { SUBTITLE("Altyazı"), IN_PLACE("Yerinde çeviri") }

@Serializable
internal data class SmartRegion(
    val id: String,
    val name: String,
    val area: RegionBounds,
    val mode: RegionMode = RegionMode.SUBTITLE,
    val threshold: Float = .87f,
    val reference: List<Int> = emptyList(),
)

internal class RegionStore(context: Context) {
    private val prefs = context.getSharedPreferences("smart_regions", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(SmartRegion.serializer())
    val regions = MutableStateFlow(
        prefs.getString("regions", null)?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() } ?: listOf(SmartRegion("subtitle", "Altyazı", initialArea)),
    )
    val selection = MutableStateFlow(prefs.getString("selected", "subtitle") ?: "subtitle")
    val activeName = MutableStateFlow<String?>(null)
    val feedback = MutableStateFlow<String?>(null)
    val canAdd get() = regions.value.size < 8

    fun select(id: String) {
        selection.value = id
        prefs.edit().putString("selected", id).apply()
    }

    fun add(name: String, mode: RegionMode) {
        if (name.isBlank() || !canAdd) return
        val id = UUID.randomUUID().toString()
        save(regions.value + SmartRegion(id, name.trim().take(32),
            if (mode == RegionMode.SUBTITLE) initialArea else RegionBounds(.55f, .30f, .95f, .85f), mode))
        select(id)
    }

    fun edit(id: String, transform: (SmartRegion) -> SmartRegion) {
        val next = regions.value.map { if (it.id == id) transform(it) else it }
        if (next != regions.value) save(next)
    }

    fun delete(id: String) {
        if (regions.value.size <= 1) return
        val next = regions.value.filterNot { it.id == id }
        save(next)
        if (selection.value == id) select(next.first().id)
    }

    fun cycle() {
        val ids = regions.value.map { it.id } + AUTO
        select(ids[(ids.indexOf(selection.value) + 1) % ids.size])
    }

    private fun save(regions: List<SmartRegion>) {
        this.regions.value = regions
        prefs.edit().putString("regions", Json.encodeToString(serializer, regions)).apply()
    }

    companion object {
        const val AUTO = "auto"
        private val initialArea = RegionBounds(.08f, .68f, .92f, .87f)
    }
}

internal fun RegionBounds.pixels(width: Int, height: Int): Rect = Rect(
    (left * width).roundToInt(), (top * height).roundToInt(),
    (right * width).roundToInt(), (bottom * height).roundToInt(),
)

internal fun signature(bitmap: Bitmap, area: Rect): List<Int> {
    if (area.width() < 2 || area.height() < 2) return emptyList()
    return List(SIGNATURE_COLUMNS * SIGNATURE_ROWS) { index ->
        val column = index % SIGNATURE_COLUMNS
        val row = index / SIGNATURE_COLUMNS
        var total = 0
        for (dy in 0..2) for (dx in 0..2) {
            val x = area.left + ((column * 3 + dx + .5f) * area.width() / (SIGNATURE_COLUMNS * 3)).toInt()
            val y = area.top + ((row * 3 + dy + .5f) * area.height() / (SIGNATURE_ROWS * 3)).toInt()
            val color = bitmap.getPixel(x, y)
            total += (Color.red(color) * 54 + Color.green(color) * 183 + Color.blue(color) * 19) / 256
        }
        total / 9
    }
}
