package com.gamecaption.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.Clear
import com.gamecaption.shared.RegionBounds
import com.gamecaption.shared.SubtitleFilter
import com.gamecaption.shared.TranslatedBox
import com.gamecaption.shared.TranslatedRegions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale
import java.util.UUID

internal enum class Source { NONE, SCREEN, CAMERA }
internal enum class ModelState { WAITING, DOWNLOADING, READY, ERROR }

internal class CaptionEngine(context: Context) {
    private val app = context.applicationContext
    private val main = ContextCompat.getMainExecutor(app)
    private val handler = Handler(Looper.getMainLooper())
    val tv = TvLink(app)
    val regionStore = RegionStore(app)
    val source = MutableStateFlow(Source.NONE)
    val model = MutableStateFlow(ModelState.WAITING)
    val caption = MutableStateFlow<CaptionMessage?>(null)
    val inPlace = MutableStateFlow<TranslatedRegions?>(null)
    val error = MutableStateFlow<String?>(null)
    val speech = MutableStateFlow(false)
    val speechRate = MutableStateFlow(1f)
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.TURKISH).build(),
    )
    private var filter = SubtitleFilter()
    private var generation = 0L
    private var busy = false
    private var lastFrame = -300L
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val expire = Runnable { clearCaption() }
    private val translations = android.util.LruCache<String, String>(128)
    private var previousBlocks: List<Block> = emptyList()
    private var emptyFrames = 0

    data class ScreenCrop(val bounds: Rect, val frameWidth: Int, val frameHeight: Int)
    private data class Block(val area: RegionBounds, val text: String, val foreground: Int, val background: Int)

    fun prepareModel() {
        if (model.value == ModelState.DOWNLOADING || model.value == ModelState.READY) return
        model.value = ModelState.DOWNLOADING
        translator.downloadModelIfNeeded()
            .addOnSuccessListener(main) { model.value = ModelState.READY }
            .addOnFailureListener(main) { model.value = ModelState.ERROR }
    }

    fun switchTo(next: Source) {
        if (source.value == next) return
        source.value = next
        error.value = null
        resetRegion()
        if (next != Source.NONE) prepareModel()
    }

    fun resetRegion() {
        generation++
        filter = SubtitleFilter()
        previousBlocks = emptyList()
        emptyFrames = 0
        handler.removeCallbacks(expire)
        clearCaption()
    }

    fun canRead(from: Source) = source.value == from && model.value == ModelState.READY && !busy

    fun offer(from: Source, inPlaceCrop: ScreenCrop? = null, frame: () -> Bitmap?) {
        val now = SystemClock.elapsedRealtime()
        if (!canRead(from) || now - lastFrame < 300) return
        lastFrame = now
        val bitmap = frame() ?: return
        busy = true
        val token = generation
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener(main) { task ->
            if (token != generation || !task.isSuccessful) {
                bitmap.recycle()
                if (token == generation && !task.isSuccessful) error.value = "Ekrandaki metin okunamadı."
                busy = false
                return@addOnCompleteListener
            }
            error.value = null
            if (inPlaceCrop != null) {
                val blocks = task.result.textBlocks.asSequence().mapNotNull { block ->
                    val bounds = block.boundingBox ?: return@mapNotNull null
                    val text = block.text.trim().take(240)
                    if (text.isBlank()) return@mapNotNull null
                    val rect = Rect(bounds.left - 2, bounds.top - 2, bounds.right + 2, bounds.bottom + 2)
                    if (!rect.intersect(0, 0, bitmap.width, bitmap.height)) return@mapNotNull null
                    val crop = inPlaceCrop.bounds
                    val area = RegionBounds((crop.left + rect.left).toFloat() / inPlaceCrop.frameWidth,
                        (crop.top + rect.top).toFloat() / inPlaceCrop.frameHeight,
                        (crop.left + rect.right).toFloat() / inPlaceCrop.frameWidth,
                        (crop.top + rect.bottom).toFloat() / inPlaceCrop.frameHeight)
                    val (foreground, background) = sampledColors(bitmap, rect)
                    Block(area, text, foreground, background)
                }.take(8).toList()
                bitmap.recycle()
                if (blocks.isEmpty()) {
                    if (++emptyFrames == 2 && previousBlocks.isNotEmpty()) {
                        previousBlocks = emptyList()
                        clearCaption()
                    }
                    busy = false
                } else {
                    emptyFrames = 0
                    if (sameBlocks(blocks)) busy = false else translateBlocks(blocks, inPlaceCrop, token)
                }
                return@addOnCompleteListener
            }
            bitmap.recycle()
            when (val event = filter.accept(task.result.text)) {
                is SubtitleFilter.Event.Text -> translate(event.value, token)
                SubtitleFilter.Event.Empty -> {
                    busy = false
                    handler.removeCallbacks(expire)
                    clearCaption()
                }
                null -> busy = false
            }
        }
    }

    private fun sameBlocks(blocks: List<Block>): Boolean =
        blocks.size == previousBlocks.size && blocks.zip(previousBlocks).all { (next, last) ->
            next.text == last.text && kotlin.math.abs(next.area.left - last.area.left) < .008f &&
                kotlin.math.abs(next.area.top - last.area.top) < .008f &&
                kotlin.math.abs(next.area.right - last.area.right) < .008f &&
                kotlin.math.abs(next.area.bottom - last.area.bottom) < .008f
        }

    private fun translateBlocks(blocks: List<Block>, crop: ScreenCrop, token: Long) {
        val output = mutableListOf<TranslatedBox>()
        fun next(index: Int) {
            if (token != generation || index == blocks.size) {
                busy = false
                if (token == generation && output.isNotEmpty()) {
                    if (output.size == blocks.size) previousBlocks = blocks
                    val payload = TranslatedRegions(crop.frameWidth.toFloat() / crop.frameHeight, output.toList())
                    inPlace.value = payload
                    tv.send(payload)
                }
                return
            }
            val block = blocks[index]
            val cached = translations[block.text]
            fun append(translated: String) {
                output.add(TranslatedBox(block.area, translated.take(240), block.foreground, block.background))
            }
            if (cached != null) {
                append(cached)
                next(index + 1)
            } else {
                translator.translate(block.text).addOnCompleteListener(main) { task ->
                    if (token == generation && task.isSuccessful) {
                        translations.put(block.text, task.result)
                        append(task.result)
                    } else if (token == generation) error.value = "Bazı kutular çevrilemedi. Yeniden deneniyor."
                    next(index + 1)
                }
            }
        }
        next(0)
    }

    private fun translate(original: String, token: Long) {
        translator.translate(original).addOnCompleteListener(main) { task ->
            busy = false
            if (token != generation) return@addOnCompleteListener
            if (!task.isSuccessful) {
                filter = SubtitleFilter()
                error.value = "Çeviri yapılamadı. Yeniden deneniyor."
                return@addOnCompleteListener
            }
            publish(original, task.result)
        }
    }

    fun publish(original: String, translated: String) {
        val message = CaptionMessage(UUID.randomUUID().toString(), original, translated, System.currentTimeMillis())
        caption.value = message
        tv.send(message)
        handler.removeCallbacks(expire)
        if (source.value == Source.NONE) handler.postDelayed(expire, 15_000)
        if (speech.value && ttsReady) {
            tts?.setSpeechRate(speechRate.value)
            tts?.speak(translated, TextToSpeech.QUEUE_FLUSH, null, message.id)
        }
    }

    fun toggleSpeech(enabled: Boolean) {
        speech.value = enabled
        if (!enabled) {
            tts?.stop()
        } else if (tts == null) {
            tts = TextToSpeech(app) { status ->
                main.execute {
                    ttsReady = status == TextToSpeech.SUCCESS &&
                        (tts?.setLanguage(Locale.forLanguageTag("tr-TR")) ?: -1) >= 0
                    if (!ttsReady) {
                        speech.value = false
                        error.value = "Türkçe ses kullanılamıyor. Sistem ayarlarından Türkçe ses verisini yükleyin."
                        tts?.shutdown()
                        tts = null
                    }
                }
            }
        }
    }

    private fun clearCaption() {
        caption.value = null
        inPlace.value = null
        tv.send(Clear)
    }

    fun sendRegionSample() {
        tv.send(TranslatedRegions(16f / 9f, listOf(
            TranslatedBox(RegionBounds(.65f, .39f, .93f, .49f), "Görevler", -1, 0xFF153359.toInt()),
            TranslatedBox(RegionBounds(.65f, .51f, .93f, .61f), "Yeni mesaj", 0xFFFFEA88.toInt(), 0xFF202025.toInt()),
        )))
    }

    companion object {
        private var instance: CaptionEngine? = null

        fun get(context: Context): CaptionEngine = instance ?: CaptionEngine(context).also { instance = it }
    }
}
