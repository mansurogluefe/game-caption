package com.gamecaption.shared

fun fitFontSize(minimum: Int, maximum: Int, fits: (Int) -> Boolean): Int {
    var low = minimum
    var high = maximum
    var result = minimum
    while (low <= high) {
        val size = low + (high - low) / 2
        if (fits(size)) {
            result = size
            low = size + 1
        } else high = size - 1
    }
    return result
}
