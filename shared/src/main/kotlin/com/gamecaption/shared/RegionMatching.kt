package com.gamecaption.shared

import kotlin.math.abs
import kotlin.math.roundToInt

const val SIGNATURE_COLUMNS = 12
const val SIGNATURE_ROWS = 8

data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

fun RegionBounds.capturePixels(width: Int, height: Int, originX: Int = 0, originY: Int = 0) = PixelBounds(
    (left * width).roundToInt() - originX, (top * height).roundToInt() - originY,
    (right * width).roundToInt() - originX, (bottom * height).roundToInt() - originY,
)

fun regionSimilarity(reference: List<Int>, frame: List<Int>): Float {
    val count = SIGNATURE_COLUMNS * SIGNATURE_ROWS
    if (reference.size != count || frame.size != count) return 0f
    var light = 0
    var edge = 0
    var edges = 0
    for (i in 0 until count) {
        light += abs(reference[i] - frame[i])
        fun compare(neighbor: Int) {
            edge += abs((reference[i] - reference[neighbor]) - (frame[i] - frame[neighbor]))
            edges++
        }
        if (i % SIGNATURE_COLUMNS > 0) compare(i - 1)
        if (i >= SIGNATURE_COLUMNS) compare(i - SIGNATURE_COLUMNS)
    }
    return (1f - .60f * light / (255 * count) - .40f * edge / (255 * edges)).coerceIn(0f, 1f)
}

data class RegionScore(val id: String, val score: Float, val threshold: Float)

class RegionMatcher {
    private var active: String? = null
    private var candidate: String? = null
    private var matches = 0
    private var misses = 0

    fun update(scores: List<RegionScore>): String? {
        if (active != null) {
            val current = scores.firstOrNull { it.id == active }
            if (current != null && current.score >= current.threshold - .06f) {
                misses = 0
                return active
            }
            if (++misses < 3) return active
            active = null
            misses = 0
        }
        val next = scores.filter { it.score >= it.threshold }.maxByOrNull { it.score }?.id
        if (next != candidate || next == null) {
            candidate = next
            matches = if (next == null) 0 else 1
        } else if (++matches >= 2) {
            active = next
            candidate = null
            matches = 0
        }
        return active
    }
}
