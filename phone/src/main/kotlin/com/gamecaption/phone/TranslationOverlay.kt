package com.gamecaption.phone

import android.content.Context
import android.graphics.Canvas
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
    private val origin = IntArray(2)
    private var originX = 0
    private var originY = 0
    private var captureWidth = 0
    private var captureHeight = 0
    private var items = emptyList<Item>()
    var regions: TranslatedRegions? = null
        set(value) {
            field = value
            rebuild()
        }

    fun setCaptureSize(width: Int, height: Int) {
        captureWidth = width
        captureHeight = height
        rebuild()
    }

    private fun rebuild() {
        items = regions?.boxes.orEmpty().mapNotNull { box ->
            val rect = box.area.pixels(captureWidth, captureHeight, originX, originY)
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
        getLocationOnScreen(origin)
        if (origin[0] != originX || origin[1] != originY) {
            originX = origin[0]
            originY = origin[1]
            rebuild()
        }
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
