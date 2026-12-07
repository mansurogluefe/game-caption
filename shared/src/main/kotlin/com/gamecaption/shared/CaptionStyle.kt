package com.gamecaption.shared

import kotlinx.serialization.Serializable

val captionForegrounds = listOf(
    "Beyaz" to -1, "Sarı" to 0xFFFFFF72.toInt(), "Yeşil" to 0xFF99FFB6.toInt(),
    "Camgöbeği" to 0xFF9FF7FF.toInt(), "Siyah" to 0xFF000000.toInt(),
)
val captionBackgrounds = listOf(
    "Siyah" to 0xFF000000.toInt(), "Lacivert" to 0xFF142C53.toInt(),
    "Bordo" to 0xFF642837.toInt(), "Beyaz" to -1,
)

@Serializable
data class CaptionStyle(
    val x: Int = 50,
    val y: Int = 95,
    val size: Int = DEFAULT_FONT_SIZE,
    val foreground: Int = -1,
    val background: Int = 0xFF000000.toInt(),
    val opacity: Int = 80,
    val width: Int = 88,
    val radius: Int = 12,
) {
    fun safe() = copy(
        x = x.coerceIn(0, 100), y = y.coerceIn(0, 100),
        size = size.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE),
        foreground = foreground or 0xFF000000.toInt(), background = background or 0xFF000000.toInt(),
        opacity = opacity.coerceIn(0, 100), width = width.coerceIn(25, 100), radius = radius.coerceIn(0, 32),
    )

    companion object {
        val classic = CaptionStyle()
        val contrast = CaptionStyle(size = 40, foreground = 0xFFFFFF72.toInt(), opacity = 100, radius = 0)
        val compact = CaptionStyle(y = 5, size = 24, opacity = 55, width = 60, radius = 24)
    }
}

@Serializable
data class RegionBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun valid() = left >= 0 && top >= 0 && right <= 1 && bottom <= 1 && right > left && bottom > top
}
