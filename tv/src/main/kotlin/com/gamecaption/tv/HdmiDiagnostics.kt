package com.gamecaption.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.gamecaption.update.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal const val HDMI_LOG_TAG = "GameCaption"

internal class HdmiDiagnostics {
    private var last: Bitmap? = null
    private var crop: Rect? = null
    private var count = 0L

    fun record(mode: String, frame: Bitmap): Long {
        val pixels = IntArray(frame.width)
        var total = 0L
        for (y in 0 until frame.height) {
            frame.getPixels(pixels, 0, frame.width, 0, y, frame.width, 1)
            for (pixel in pixels) total += luminance(pixel)
        }
        last?.recycle()
        last = frame.copy(Bitmap.Config.ARGB_8888, false)
        crop = null
        val mean = total.toDouble() / (frame.width.toLong() * frame.height)
        Log.i(HDMI_LOG_TAG, "mode=$mode frame=${++count} size=${frame.width}x${frame.height} meanLuminance=$mean")
        return count
    }

    fun setCrop(bounds: Rect) {
        crop = Rect(bounds)
    }

    suspend fun save(context: Context): String {
        val frame = last?.copy(Bitmap.Config.ARGB_8888, false) ?: return "Henüz kaydedilecek kare yok. Oyuna dönüp tekrar deneyin."
        val bounds = crop
        return try {
            withContext(Dispatchers.IO) {
                val dir = context.getExternalFilesDir(null) ?: throw IOException("External files directory unavailable")
                frame.writePng(File(dir, "hdmi-frame.png"))
                val cropped = File(dir, "hdmi-crop.png")
                if (bounds == null) {
                    if (cropped.exists() && !cropped.delete()) throw IOException("Could not remove stale crop")
                    "Kare kaydedildi; etkin OCR bölgesi yok."
                } else {
                    val bitmap = Bitmap.createBitmap(frame, bounds.left, bounds.top, bounds.width(), bounds.height())
                    try {
                        bitmap.writePng(cropped)
                    } finally {
                        if (bitmap !== frame) bitmap.recycle()
                    }
                    "Teşhis karesi ve OCR bölgesi kaydedildi."
                }.also { Log.i(HDMI_LOG_TAG, "diagnostic PNG directory=${dir.absolutePath} crop=$bounds") }
            }
        } catch (error: IOException) {
            Log.w(HDMI_LOG_TAG, "Could not save diagnostic PNGs", error)
            "Teşhis PNG dosyaları kaydedilemedi."
        } finally {
            frame.recycle()
        }
    }

    fun close() {
        last?.recycle()
        last = null
        crop = null
    }

    private fun Bitmap.writePng(file: File) {
        file.outputStream().use {
            if (!compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG encoding failed")
        }
    }
}
