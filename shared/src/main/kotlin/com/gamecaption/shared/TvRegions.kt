package com.gamecaption.shared

import kotlinx.serialization.Serializable
import kotlin.math.max

const val TV_AUTO_REGION = "auto"

@Serializable
data class TvRegion(val id: String, val name: String, val area: RegionBounds, val inPlace: Boolean = false,
    val threshold: Float = .87f) {
    fun adjust(dx: Float = 0f, dy: Float = 0f, dw: Float = 0f, dh: Float = 0f): TvRegion {
        val width = (area.right - area.left + dw).coerceIn(.06f, 1f)
        val height = (area.bottom - area.top + dh).coerceIn(.06f, 1f)
        val left = (area.left + dx).coerceIn(0f, max(0f, 1f - width))
        val top = (area.top + dy).coerceIn(0f, max(0f, 1f - height))
        return copy(area = RegionBounds(left, top, (left + width).coerceAtMost(1f), (top + height).coerceAtMost(1f)))
    }
}

@Serializable
@kotlinx.serialization.SerialName("tv_regions")
data class TvRegions(val selected: String, val regions: List<TvRegion>) : Message {
    val current get() = regions.firstOrNull { it.id == selected }
    fun edit(region: TvRegion) = copy(regions = regions.map { if (it.id == region.id) region else it })
    fun add(name: String): TvRegions {
        if (regions.size >= 6 || name.isBlank()) return this
        val id = (1..6).map(Int::toString).first { candidate -> regions.none { it.id == candidate } }
        return copy(selected = id, regions = regions + TvRegion(id, name.trim().take(24), RegionBounds(.55f,.25f,.95f,.8f), true))
    }

    fun valid(): Boolean = regions.size in 1..6 && regions.map { it.id }.distinct().size == regions.size &&
        (selected == TV_AUTO_REGION || current != null) && regions.all {
            it.id.matches(Regex("[1-6]")) && it.name.isNotBlank() && it.name.length <= 24 &&
                it.area.valid() && it.area.right - it.area.left >= .059f && it.area.bottom - it.area.top >= .059f &&
                it.threshold in .5f..1f
        }

    companion object {
        val initial = TvRegions("1", listOf(TvRegion("1", "Altyazı", RegionBounds(.08f, .71f, .92f, .94f))))
    }
}

@Serializable
@kotlinx.serialization.SerialName("tv_region_reference")
data class TvRegionReference(val id: String) : Message
