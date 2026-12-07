package com.gamecaption.update

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.LruCache
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executor

internal class OnDeviceText {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.TURKISH).build(),
    )
    private val translations = LruCache<String, String>(128)

    fun prepare() = translator.downloadModelIfNeeded()
    fun recognize(bitmap: Bitmap) = recognizer.process(InputImage.fromBitmap(bitmap, 0))

    fun translate(text: String, executor: Executor): Task<String> =
        translations[text]?.let { Tasks.forResult(it) } ?: translator.translate(text).also {
            it.addOnSuccessListener(executor) { result -> translations.put(text, result) }
        }

    fun close() {
        recognizer.close()
        translator.close()
    }
}

internal fun sampleRegionSignature(bitmap: Bitmap, area: Rect): List<Int> {
    if (area.width() < 2 || area.height() < 2) return emptyList()
    val columns = com.gamecaption.shared.SIGNATURE_COLUMNS
    val rows = com.gamecaption.shared.SIGNATURE_ROWS
    return List(columns * rows) { index ->
        val column = index % columns
        val row = index / columns
        var total = 0
        for (dy in 0..2) for (dx in 0..2) {
            val x = area.left + ((column * 3 + dx + .5f) * area.width() / (columns * 3)).toInt()
            val y = area.top + ((row * 3 + dy + .5f) * area.height() / (rows * 3)).toInt()
            total += luminance(bitmap.getPixel(x, y))
        }
        total / 9
    }
}

internal fun sampledColors(bitmap: Bitmap, rect: Rect): Pair<Int, Int> {
    val samples = (0..5).flatMap { i ->
        val x = rect.left + i * (rect.width() - 1) / 5
        listOf(bitmap.getPixel(x, rect.top), bitmap.getPixel(x, rect.bottom - 1))
    } + (1..4).flatMap { i ->
        val y = rect.top + i * (rect.height() - 1) / 5
        listOf(bitmap.getPixel(rect.left, y), bitmap.getPixel(rect.right - 1, y))
    }
    val background = samples.sortedBy(::luminance)[samples.size / 2] or android.graphics.Color.BLACK
    val middle = (1..7).flatMap { i ->
        (1..7).map { j -> bitmap.getPixel(rect.left + i * (rect.width() - 1) / 8, rect.top + j * (rect.height() - 1) / 8) }
    }.sortedBy { kotlin.math.abs(luminance(it) - luminance(background)) }
    val sample = middle[middle.size * 9 / 10]
    val foreground = if (kotlin.math.abs(luminance(sample) - luminance(background)) >= 100) sample or android.graphics.Color.BLACK
    else if (luminance(background) < 140) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    return foreground to background
}

internal fun luminance(color: Int) =
    (android.graphics.Color.red(color) * 54 + android.graphics.Color.green(color) * 183 +
        android.graphics.Color.blue(color) * 19) / 256
