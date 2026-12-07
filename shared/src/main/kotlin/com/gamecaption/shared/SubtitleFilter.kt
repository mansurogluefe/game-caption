package com.gamecaption.shared

import java.util.Locale

class SubtitleFilter {
    private val spaces = Regex("\\s+")
    private val punctuation = Regex("[^\\p{L}\\p{N} ]")
    private var candidate: String? = null
    private var repetitions = 0
    private var published: String? = null

    sealed interface Event {
        data class Text(val value: String) : Event
        data object Empty : Event
    }

    fun accept(raw: String): Event? {
        val text = raw.trim().replace(spaces, " ")
        val normalized = text.lowercase(Locale.ROOT).replace(punctuation, "").trim()
        if (candidate?.let { similar(it, normalized) } == true) {
            repetitions++
        } else {
            candidate = normalized
            repetitions = 1
        }
        if (repetitions < (if (normalized.isEmpty()) 3 else 2)) return null
        if (published?.let { similar(it, normalized) } == true) return null
        if (published == null && normalized.isEmpty()) return null
        published = normalized
        return if (normalized.isEmpty()) Event.Empty else Event.Text(text)
    }

    private fun similar(first: String, second: String): Boolean {
        if (first == second) return true
        if (minOf(first.length, second.length) < 20 || kotlin.math.abs(first.length - second.length) > 1) {
            return false
        }
        val shorter = if (first.length <= second.length) first else second
        val longer = if (first.length <= second.length) second else first
        val mismatch = shorter.indices.firstOrNull { shorter[it] != longer[it] } ?: return true
        return shorter.regionMatches(
            mismatch + if (shorter.length == longer.length) 1 else 0,
            longer,
            mismatch + 1,
            longer.length - mismatch - 1,
        )
    }
}
