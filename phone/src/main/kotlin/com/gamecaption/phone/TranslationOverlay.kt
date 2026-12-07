package com.gamecaption.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.gamecaption.shared.TranslatedRegions
import com.gamecaption.shared.fitFontSize

internal class TranslationOverlay(context: Context) : View(context) {
    private data class Item(val rect: Rect, val color: Int, val layout: StaticLayout)
    private val paint = Paint()
    private var items = emptyList<Item>()
    var regions: TranslatedRegions? = null
        set(value) {
            field = value
            rebuild()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = rebuild()

    private fun rebuild() {
        items = regions?.boxes.orEmpty().mapNotNull { box ->
            val rect = box.area.pixels(width, height)
            val textWidth = rect.width() - 4
            val textHeight = rect.height() - 4
            if (textWidth <= 0 || textHeight <= 0) return@mapNotNull null
            fun layout(size: Int, ellipsize: Boolean = false): StaticLayout {
                val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = box.foreground; textSize = size.toFloat() }
                return StaticLayout.Builder.obtain(box.text, 0, box.text.length, textPaint, textWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).apply {
                        if (ellipsize) setMaxLines((textHeight / size).coerceAtLeast(1)).setEllipsize(TextUtils.TruncateAt.END)
                    }.build()
            }
            val size = fitFontSize(8, textHeight.coerceIn(8, 160)) { layout(it).height <= textHeight }
            Item(rect, box.background, layout(size, ellipsize = layout(size).height > textHeight))
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        items.forEach { item ->
            paint.color = item.color
            canvas.drawRect(item.rect, paint)
            canvas.save()
            canvas.clipRect(item.rect)
            canvas.translate(item.rect.left + 2f, item.rect.top + (item.rect.height() - item.layout.height) / 2f)
            item.layout.draw(canvas)
            canvas.restore()
        }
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
    fun lum(color: Int) = (Color.red(color) * 54 + Color.green(color) * 183 + Color.blue(color) * 19) / 256
    val background = samples.sortedBy(::lum)[samples.size / 2] or Color.BLACK
    val middle = (1..7).flatMap { i ->
        (1..7).map { j -> bitmap.getPixel(rect.left + i * (rect.width() - 1) / 8, rect.top + j * (rect.height() - 1) / 8) }
    }.sortedBy { kotlin.math.abs(lum(it) - lum(background)) }
    val sample = middle[middle.size * 9 / 10]
    val foreground = if (kotlin.math.abs(lum(sample) - lum(background)) >= 100) sample or Color.BLACK
    else if (lum(background) < 140) Color.WHITE else Color.BLACK
    return foreground to background
}
