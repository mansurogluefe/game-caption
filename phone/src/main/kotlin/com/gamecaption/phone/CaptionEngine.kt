package com.gamecaption.phone

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.Clear
import com.gamecaption.shared.SubtitleFilter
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
    val source = MutableStateFlow(Source.NONE)
    val model = MutableStateFlow(ModelState.WAITING)
    val caption = MutableStateFlow<CaptionMessage?>(null)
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

    fun prepareModel() {
        if (model.value == ModelState.DOWNLOADING || model.value == ModelState.READY) return
        model.value = ModelState.DOWNLOADING
        translator.downloadModelIfNeeded()
            .addOnSuccessListener(main) { model.value = ModelState.READY }
            .addOnFailureListener(main) { model.value = ModelState.ERROR }
    }

    fun switchTo(next: Source) {
        if (source.value == next) return
        generation++
        filter = SubtitleFilter()
        source.value = next
        error.value = null
        handler.removeCallbacks(expire)
        clearCaption()
        if (next != Source.NONE) prepareModel()
    }

    fun offer(from: Source, frame: () -> Bitmap?) {
        val now = SystemClock.elapsedRealtime()
        if (source.value != from || model.value != ModelState.READY || busy || now - lastFrame < 300) return
        lastFrame = now
        val bitmap = frame() ?: return
        busy = true
        val token = generation
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener(main) { task ->
            bitmap.recycle()
            if (token != generation || !task.isSuccessful) {
                if (token == generation && !task.isSuccessful) error.value = "Ekrandaki metin okunamadı."
                busy = false
                return@addOnCompleteListener
            }
            error.value = null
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
        tv.send(Clear)
    }

    companion object {
        private var instance: CaptionEngine? = null

        fun get(context: Context): CaptionEngine = instance ?: CaptionEngine(context).also { instance = it }
    }
}
