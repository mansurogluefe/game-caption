package com.gamecaption.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import androidx.core.content.ContextCompat
import com.gamecaption.shared.RegionBounds
import com.gamecaption.shared.RegionMatcher
import com.gamecaption.shared.RegionScore
import com.gamecaption.shared.SubtitleFilter
import com.gamecaption.shared.TV_AUTO_REGION
import com.gamecaption.shared.TranslatedBox
import com.gamecaption.shared.TranslatedRegions
import com.gamecaption.shared.TvRegion
import com.gamecaption.shared.TvRegions
import com.gamecaption.shared.capturePixels
import com.gamecaption.shared.regionSimilarity
import com.gamecaption.update.OnDeviceText
import com.gamecaption.update.luminance
import com.gamecaption.update.sampleRegionSignature
import com.gamecaption.update.sampledColors
import kotlinx.coroutines.flow.MutableStateFlow

private val fullScreenRegion = TvRegion("full", "Tüm ekranı tara", RegionBounds(0f, 0f, 1f, 1f))

internal fun diagnosticRegion(fullScreen: Boolean, selected: () -> TvRegion?): TvRegion? =
    if (fullScreen) fullScreenRegion else selected()

internal class HdmiTranslator(private val context: Context) {
    private val engine = OnDeviceText()
    private val main = ContextCompat.getMainExecutor(context)
    private var matcher = RegionMatcher()
    private var filter = SubtitleFilter()
    private var config: TvRegions? = null
    private var references = emptyMap<String, List<Int>>()
    private var lastRegion: TvRegion? = null
    private var blocks = emptyList<Pair<RegionBounds, String>>()
    private var emptyFrames = 0
    private var generation = 0
    private var closed = false
    private var busy = false
    private var ready = false
    val subtitle = MutableStateFlow<String?>(null)
    val regions = MutableStateFlow<TranslatedRegions?>(null)
    val status = MutableStateFlow("İngilizce–Türkçe modeli hazırlanıyor…")

    init {
        engine.prepare().addOnCompleteListener(main) {
            if (!closed) {
                ready = it.isSuccessful
                status.value = if (ready) "Çeviri modeli hazır" else "Model indirilemedi. İnterneti kontrol edip yeniden başlatın."
            }
        }
    }

    fun offer(frame: Bitmap, frameNumber: Long, fullScreen: Boolean, diagnostics: HdmiDiagnostics) {
        try {
            if (closed) return
            val next = TvRegionState.config.value
            if (config != next) {
                config = next
                matcher = RegionMatcher()
                references = next.regions.associate { it.id to TvRegionState.readReference(context, it.id) }
            }
            fun area(region: TvRegion): Rect = region.area.capturePixels(frame.width, frame.height).let {
                Rect(it.left, it.top, it.right, it.bottom)
            }
            TvRegionState.reference.value?.let { id ->
                TvRegionState.reference.value = null
                next.regions.firstOrNull { it.id == id }?.let {
                    val points = sampleRegionSignature(frame, area(it))
                    TvRegionState.saveReference(context, id, points)
                    references = references + (id to points)
                    status.value = "Referans kaydedildi: ${it.name}"
                }
            }
            val region = diagnosticRegion(fullScreen) {
                if (next.selected == TV_AUTO_REGION) {
                    val id = matcher.update(next.regions.mapNotNull {
                        val points = references[it.id]?.takeIf { points -> points.isNotEmpty() } ?: return@mapNotNull null
                        RegionScore(it.id, regionSimilarity(points, sampleRegionSignature(frame, area(it))), it.threshold)
                    })
                    next.regions.firstOrNull { it.id == id } ?: next.regions.firstOrNull { !it.inPlace && references[it.id].isNullOrEmpty() }
                } else next.current
            }
            if (region != lastRegion) {
                reset()
                lastRegion = region
            }
            if (region == null) return
            val rect = area(region)
            if (rect.width() < 4 || rect.height() < 4) return
            diagnostics.setCrop(rect)
            if (!ready || busy) return
            val crop = Bitmap.createBitmap(frame, rect.left, rect.top, rect.width(), rect.height())
                .let { if (it === frame) frame.copy(Bitmap.Config.ARGB_8888, false) else it }
            process(crop, region, frame.width.toFloat() / frame.height, frameNumber)
        } finally {
            frame.recycle()
        }
    }

    private fun process(crop: Bitmap, region: TvRegion, ratio: Float, frameNumber: Long) {
        val token = generation
        busy = true
        engine.recognize(crop).addOnCompleteListener(main) { task ->
            try {
                if (task.isSuccessful) {
                    Log.i(HDMI_LOG_TAG, "frame=$frameNumber region=${region.id} crop=${crop.width}x${crop.height} ocrTextLength=${task.result.text.length}")
                } else {
                    Log.w(HDMI_LOG_TAG, "frame=$frameNumber region=${region.id} OCR failed", task.exception)
                }
                if (closed || token != generation || !task.isSuccessful) {
                    busy = false
                    return@addOnCompleteListener
                }
                if (!region.inPlace) {
                    when (val event = filter.accept(task.result.text)) {
                        is SubtitleFilter.Event.Text -> engine.translate(event.value.take(400), main).addOnCompleteListener(main) {
                            busy = false
                            if (!closed && token == generation && it.isSuccessful) subtitle.value = it.result
                            else filter = SubtitleFilter()
                        }
                        SubtitleFilter.Event.Empty -> { subtitle.value = null; busy = false }
                        null -> busy = false
                    }
                    return@addOnCompleteListener
                }
                val candidates = task.result.textBlocks.asSequence().mapNotNull {
                    val box = it.boundingBox ?: return@mapNotNull null
                    val text = it.text.trim().take(240)
                    if (text.isBlank() || !box.intersect(0, 0, crop.width, crop.height)) return@mapNotNull null
                    val a = region.area
                    val width = a.right - a.left
                    val height = a.bottom - a.top
                    val bounds = RegionBounds(a.left + width * box.left / crop.width, a.top + height * box.top / crop.height,
                        a.left + width * box.right / crop.width, a.top + height * box.bottom / crop.height)
                    val (foreground, background) = sampledColors(crop, box)
                    TranslatedBox(bounds, text, foreground, background)
                }.take(6).toList()
                if (candidates.isEmpty()) {
                    if (++emptyFrames >= 2) { blocks = emptyList(); regions.value = null }
                    busy = false
                    return@addOnCompleteListener
                }
                emptyFrames = 0
                val current = candidates.map { it.area to it.text }
                if (current == blocks) { busy = false; return@addOnCompleteListener }
                val output = mutableListOf<TranslatedBox>()
                fun translate(index: Int) {
                    if (closed || token != generation || index == candidates.size) {
                        busy = false
                        if (!closed && token == generation && output.isNotEmpty()) {
                            if (output.size == candidates.size) blocks = current
                            regions.value = TranslatedRegions(ratio, output.toList()).safe()
                        }
                        return
                    }
                    val box = candidates[index]
                    engine.translate(box.text, main).addOnCompleteListener(main) {
                        if (it.isSuccessful) output += box.copy(text = it.result)
                        translate(index + 1)
                    }
                }
                translate(0)
            } finally {
                crop.recycle()
            }
        }
    }

    fun reset() {
        generation++
        filter = SubtitleFilter()
        blocks = emptyList()
        emptyFrames = 0
        subtitle.value = null
        regions.value = null
    }

    fun close() {
        closed = true
        reset()
        engine.close()
    }
}

internal fun Bitmap.hasVideo(): Boolean {
    for (y in 1..8) for (x in 1..12) {
        if (luminance(getPixel(x * width / 13, y * height / 9)) > 18) return true
    }
    return false
}
