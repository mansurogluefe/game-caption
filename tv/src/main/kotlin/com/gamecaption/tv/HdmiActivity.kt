package com.gamecaption.tv

import android.content.Context
import android.content.Intent
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gamecaption.shared.TV_AUTO_REGION
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal class HdmiActivity : ComponentActivity() {
    private var mode by mutableStateOf(CaptureMode.OFF)
    private var notice by mutableStateOf<String?>(null)
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val intent = Intent(this, HdmiCaptureService::class.java).putExtra(HdmiCaptureService.CONSENT, data)
            HdmiCaptureService.failure.value = null
            ContextCompat.startForegroundService(this, intent)
            mode = CaptureMode.PROJECTION
        } else {
            Log.w(HDMI_LOG_TAG, "mode=MediaProjection consent canceled result=${result.resultCode}; no automatic PixelCopy fallback")
            notice = "Ekran paylaşımı onaylanmadı. PixelCopy’yi elle deneyebilirsiniz."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TvRegionState.load(this)
        if (HdmiCaptureService.active.value != null) mode = CaptureMode.PROJECTION
        ContextCompat.startForegroundService(this, Intent(this, ReceiverService::class.java))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8BF2AC))) {
                HdmiScreen(this, mode, notice, ::requestCapture, ::pixelMode, { stopCapture("user_stop") },
                    { reason -> mode = CaptureMode.OFF; notice = reason }, ::finish)
            }
        }
    }

    private fun requestCapture() {
        notice = null
        val manager = getSystemService(MediaProjectionManager::class.java)
        val launched = runCatching {
            consent.launch(if (Build.VERSION.SDK_INT >= 34)
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent())
        }.isSuccess
        if (!launched) {
            Log.w(HDMI_LOG_TAG, "mode=MediaProjection consent activity unavailable; no automatic PixelCopy fallback")
            notice = "TV ekran paylaşım ekranı yok. PixelCopy’yi elle deneyebilirsiniz."
        }
    }

    private fun pixelMode() {
        stopCapture("user_selected_PixelCopy")
        Log.i(HDMI_LOG_TAG, "mode=PixelCopy started by user")
        mode = CaptureMode.PIXEL
    }

    private fun stopCapture(reason: String) {
        if (mode == CaptureMode.PROJECTION) {
            Log.i(HDMI_LOG_TAG, "mode=MediaProjection app requested stop reason=$reason")
            HdmiCaptureService.active.value?.noteStop(reason)
            stopService(Intent(this, HdmiCaptureService::class.java))
        } else if (mode == CaptureMode.PIXEL) {
            Log.i(HDMI_LOG_TAG, "mode=PixelCopy stopped reason=$reason")
        }
        mode = CaptureMode.OFF
        notice = null
    }

    override fun onDestroy() {
        if (isFinishing) stopCapture("activity_finished")
        super.onDestroy()
    }
}

private enum class CaptureMode { OFF, PROJECTION, PIXEL }

private data class HdmiInput(val id: String, val name: String, val state: Int) {
    val connected get() = state == TvInputManager.INPUT_STATE_CONNECTED
    val status get() = when (state) {
        TvInputManager.INPUT_STATE_CONNECTED -> "Bağlı"
        TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "Beklemede"
        else -> "Bağlı değil"
    }
}

@Composable
private fun HdmiScreen(activity: HdmiActivity, mode: CaptureMode, notice: String?, start: () -> Unit,
    pixelMode: () -> Unit, stop: () -> Unit, projectionStopped: (String) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(TvInputManager::class.java) }
    val prefs = remember { context.getSharedPreferences("receiver", Context.MODE_PRIVATE) }
    var inputs by remember { mutableStateOf<List<HdmiInput>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var listOpen by remember { mutableStateOf(false) }
    var tuning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tv by remember { mutableStateOf<TvView?>(null) }
    val caption by ReceiverState.caption.collectAsStateWithLifecycle()
    val style by ReceiverState.style.collectAsStateWithLifecycle()
    val regions by ReceiverState.regions.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    var fallback by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var menuVisible by remember { mutableStateOf(true) }
    var suppressLayer by remember { mutableStateOf(false) }
    var videoAvailable by remember { mutableStateOf(false) }
    val config by TvRegionState.config.collectAsStateWithLifecycle()
    val projection by HdmiCaptureService.active.collectAsStateWithLifecycle()
    val projectionFailure by HdmiCaptureService.failure.collectAsStateWithLifecycle()
    val translator = remember(mode != CaptureMode.OFF) {
        if (mode != CaptureMode.OFF) HdmiTranslator(context.applicationContext) else null
    }
    DisposableEffect(translator) { onDispose { translator?.close() } }
    val localCaption = translator?.subtitle?.collectAsStateWithLifecycle()?.value
    val localBoxes = translator?.regions?.collectAsStateWithLifecycle()?.value
    val localStatus = translator?.status?.collectAsStateWithLifecycle()?.value
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var captureStatus by remember { mutableStateOf<String?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    var diagnosticStatus by remember { mutableStateOf<String?>(null) }
    var savingDiagnostics by remember { mutableStateOf(false) }
    val diagnostics = remember { HdmiDiagnostics() }
    val scope = rememberCoroutineScope()
    DisposableEffect(diagnostics) { onDispose { diagnostics.close() } }

    fun refresh() {
        inputs = runCatching {
            manager?.tvInputList.orEmpty().filter { it.isPassthroughInput && it.type == TvInputInfo.TYPE_HDMI }.map {
                HdmiInput(it.id, it.loadLabel(context).toString(),
                    manager?.getInputState(it.id) ?: TvInputManager.INPUT_STATE_DISCONNECTED)
            }
        }.getOrDefault(emptyList())
        val current = selected
        if (current != null && inputs.none { it.id == current }) {
            selected = null
            listOpen = true
        }
        if (selected == null && !listOpen) {
            val last = prefs.getString("hdmi", null)
            selected = inputs.firstOrNull { it.id == last && it.connected }?.id
                ?: inputs.firstOrNull { it.connected }?.id
                ?: inputs.firstOrNull { it.id == last && it.state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY }?.id
                ?: inputs.firstOrNull { it.state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY }?.id
                ?: inputs.firstOrNull { it.id == last }?.id
        }
    }

    DisposableEffect(manager) {
        val callbacks = object : TvInputManager.TvInputCallback() {
            override fun onInputAdded(inputId: String) = refresh()
            override fun onInputRemoved(inputId: String) = refresh()
            override fun onInputUpdated(inputId: String) = refresh()
            override fun onInputStateChanged(inputId: String, state: Int) = refresh()
        }
        val registered = manager != null && runCatching {
            manager.registerCallback(callbacks, Handler(Looper.getMainLooper()))
        }.isSuccess
        refresh()
        onDispose { if (registered) runCatching { manager?.unregisterCallback(callbacks) } }
    }

    val current = selected
    val view = tv
    LaunchedEffect(view, current) {
        if (view == null || current == null) return@LaunchedEffect
        error = null
        tuning = true
        videoAvailable = false
        val tune = runCatching { view.tune(current, TvContract.buildChannelUriForPassthroughInput(current)) }
        if (tune.isSuccess) {
            delay(6000)
            if (tuning) error = "HDMI görüntüsü alınamadı. Sinyali ve TV desteğini kontrol edin."
        } else error = "Bu TV HDMI görüntüsünü bu uygulamaya açmadı."
        if (error != null) tuning = false
    }
    LaunchedEffect(mode, translator, view, projection, projectionFailure, videoAvailable, listOpen, settings, fallback, menuVisible, fullScreen) {
        if (mode == CaptureMode.PROJECTION && projectionFailure != null) {
            captureStatus = null
            menuVisible = true
            projectionStopped(checkNotNull(projectionFailure))
            return@LaunchedEffect
        }
        val worker = translator ?: return@LaunchedEffect
        val video = view ?: return@LaunchedEffect
        if (!videoAvailable || listOpen || settings || fallback || menuVisible ||
            (mode == CaptureMode.PROJECTION && projection == null)) return@LaunchedEffect
        worker.reset()
        var unavailable = 0
        val source = if (mode == CaptureMode.PROJECTION) "MediaProjection" else "PixelCopy"
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Log.i(HDMI_LOG_TAG, "mode=$source frame sampling resumed fullScreen=$fullScreen")
            try {
                while (true) {
                    val surface = video.videoSurface()
                    val bitmap = try {
                        if (mode == CaptureMode.PROJECTION &&
                            (worker.subtitle.value != null || worker.regions.value != null)) {
                            projection?.drain()
                            suppressLayer = true
                            delay(130)
                        }
                        when (mode) {
                            CaptureMode.PROJECTION -> projection?.frame()
                            CaptureMode.PIXEL -> copyVideo(activity.window, video, surface) {
                                if (worker.subtitle.value != null || worker.regions.value != null) {
                                    suppressLayer = true
                                    delay(130)
                                }
                            }
                            CaptureMode.OFF -> null
                        }
                    } finally {
                        suppressLayer = false
                    }
                    if (bitmap == null || !bitmap.hasVideo()) {
                        if (++unavailable == 3) {
                            worker.reset()
                            Log.w(HDMI_LOG_TAG, "mode=$source three samples missing or dark; capture continues; no automatic fallback")
                            captureStatus = "$source: kare alınamadı veya görüntü karanlık. Yakalama sürüyor."
                        }
                    } else {
                        unavailable = 0
                        captureStatus = "Kaynak: $source"
                    }
                    if (bitmap != null) worker.offer(bitmap, diagnostics.record(source, bitmap), fullScreen, diagnostics)
                    delay(500)
                }
            } finally {
                Log.i(HDMI_LOG_TAG, "mode=$source frame sampling paused (menu, lifecycle, or capture state changed)")
            }
        }
    }
    BackHandler(fallback || listOpen || settings || (!menuVisible && current != null)) {
        when {
            fallback -> fallback = false
            settings -> settings = false
            current != null -> listOpen = false
            else -> back()
        }
        if (!fallback && !listOpen) menuVisible = true
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF101817))) {
        if (!fallback && current != null && !listOpen) {
            AndroidView(
                factory = {
                    TvView(it).apply {
                        setCallback(object : TvView.TvInputCallback() {
                            override fun onVideoAvailable(inputId: String) {
                                if (inputId != selected) return
                                error = null
                                tuning = false
                                videoAvailable = true
                            }
                            override fun onVideoUnavailable(inputId: String, reason: Int) {
                                if (inputId != selected || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) return
                                error = "HDMI görüntüsü kullanılamıyor. Giriş sinyalini veya TV desteğini kontrol edin."
                                tuning = false
                                videoAvailable = false
                                menuVisible = true
                            }
                            override fun onConnectionFailed(inputId: String) = failed(inputId)
                            override fun onDisconnected(inputId: String) = failed(inputId)
                            override fun onContentBlocked(inputId: String, rating: android.media.tv.TvContentRating) {
                                if (inputId != selected) return
                                error = "Bu HDMI içeriği TV tarafından kısıtlandı."
                                tuning = false
                                videoAvailable = false
                                menuVisible = true
                            }
                            private fun failed(inputId: String) {
                                if (inputId != selected) return
                                error = "Bu TV HDMI girişini Game Caption’a açmadı."
                                tuning = false
                                videoAvailable = false
                                menuVisible = true
                            }
                        })
                        tv = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.setCallback(null); it.reset(); if (tv === it) tv = null },
            )
        }
        if (!suppressLayer && (fallback || (current != null && !listOpen))) {
            val chosenCaption = if (mode == CaptureMode.OFF || fallback) caption?.translated else localCaption
            val chosenBoxes = if (mode == CaptureMode.OFF || fallback) regions else localBoxes
            CaptionLayer(chosenCaption ?: if (fallback && chosenBoxes?.boxes.isNullOrEmpty()) "Altyazı bekleniyor" else null,
                style, chosenBoxes, Modifier.fillMaxSize())
        }
        if (settings && !fallback && !listOpen) {
            config.current?.area?.let { area ->
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Box(Modifier.offset(maxWidth * area.left, maxHeight * area.top)
                        .size(maxWidth * (area.right - area.left), maxHeight * (area.bottom - area.top))
                        .border(3.dp, Color(0xFF84F4A8)))
                }
            }
        }
        if (fallback) {
            Text("Geri: HDMI seçenekleri", Modifier.padding(32.dp), color = Color.White)
        } else if (menuVisible || listOpen || current == null) {
            LaunchedEffect(current, listOpen, error, menuVisible) { focus.requestFocus() }
            Column(Modifier.safeDrawingPadding().padding(30.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (listOpen || current == null) {
                    Text("HDMI girişleri", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    if (inputs.isEmpty()) Text("Bu cihazda uygulamaya açık HDMI girişi bulunamadı.", color = Color.White)
                    inputs.forEachIndexed { index, input ->
                        TvButton("${input.name} · ${input.status}", {
                            prefs.edit().putString("hdmi", input.id).apply()
                            selected = input.id
                            listOpen = false
                        }, if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    }
                    TvButton("Tam ekran altyazıya geç", { fallback = true },
                        if (inputs.isEmpty()) Modifier.focusRequester(focus) else Modifier)
                    TvButton("Geri dön", back)
                } else {
                    TvButton("HDMI girişi seç", { listOpen = true }, Modifier.focusRequester(focus))
                    if (videoAvailable) {
                        if (mode == CaptureMode.OFF) {
                            TvButton("TV’de çevir: ekran paylaşımı", start)
                            TvButton("TV’de çevir: PixelCopy", { pixelMode(); menuVisible = false })
                        } else {
                            TvButton("Oyuna dön", { settings = false; menuVisible = false })
                            TvButton("TV çevirisini durdur", stop)
                            if (mode == CaptureMode.PROJECTION) {
                                TvButton("PixelCopy’ye elle geç", { pixelMode(); settings = false; menuVisible = false })
                            }
                        }
                        TvButton(if (fullScreen) "Tüm ekranı tara: açık" else "Tüm ekranı tara", { fullScreen = !fullScreen })
                        TvButton(if (settings) "Bölge ayarlarını kapat" else "TV bölge ve altyazı ayarları",
                            { settings = !settings })
                        if (settings) {
                            HdmiRegionControls(config, { TvRegionState.set(context, it) }) {
                                TvRegionState.reference.value = it
                                settings = false
                                if (mode == CaptureMode.OFF) diagnosticStatus = "Referans için önce TV çevirisini başlatın."
                                else menuVisible = false
                            }
                            TvStyleControls(style) { ReceiverState.changeStyle(context, it) }
                        }
                    }
                    TvButton("Teşhis: kareyi kaydet", {
                        if (!savingDiagnostics) {
                            savingDiagnostics = true
                            scope.launch {
                                diagnosticStatus = diagnostics.save(context)
                                savingDiagnostics = false
                            }
                        }
                    })
                    listOfNotNull(notice, localStatus, captureStatus, diagnosticStatus).forEach { Text(it, color = Color.White) }
                    if (tuning) Text("HDMI görüntüsü bekleniyor…", color = Color.White)
                    error?.let {
                        Text(it, color = Color.White)
                        TvButton("Tam ekran altyazıya geç", { fallback = true })
                        TvButton("Üst katman için TV ana ekranı", back)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HdmiRegionControls(config: com.gamecaption.shared.TvRegions,
    change: (com.gamecaption.shared.TvRegions) -> Unit, reference: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TvButton("Otomatik", { change(config.copy(selected = TV_AUTO_REGION)) })
        config.regions.forEach { region -> TvButton(region.name, { change(config.copy(selected = region.id)) }) }
        if (config.regions.size < 6) TvButton("Bölge ekle", {
            change(config.add(if (config.regions.size == 1) "Oyun telefonu" else "Bölge ${config.regions.size + 1}"))
        })
    }
    config.current?.let { region ->
        Text("${region.name} · ${if (region.inPlace) "Yerinde" else "Altyazı"} · Eşik %${(region.threshold * 100).toInt()}",
            color = Color.White)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton("Sol", { change(config.edit(region.adjust(dx = -.03f))) })
            TvButton("Sağ", { change(config.edit(region.adjust(dx = .03f))) })
            TvButton("Yukarı", { change(config.edit(region.adjust(dy = -.03f))) })
            TvButton("Aşağı", { change(config.edit(region.adjust(dy = .03f))) })
            TvButton("Genişlik −", { change(config.edit(region.adjust(dw = -.03f))) })
            TvButton("Genişlik +", { change(config.edit(region.adjust(dw = .03f))) })
            TvButton("Yükseklik −", { change(config.edit(region.adjust(dh = -.03f))) })
            TvButton("Yükseklik +", { change(config.edit(region.adjust(dh = .03f))) })
            TvButton("Türü değiştir", { change(config.edit(region.copy(inPlace = !region.inPlace))) })
            TvButton("Eşik −", { change(config.edit(region.copy(threshold = (region.threshold - .03f).coerceAtLeast(.5f)))) })
            TvButton("Eşik +", { change(config.edit(region.copy(threshold = (region.threshold + .03f).coerceAtMost(1f)))) })
            TvButton("Referans al", { reference(region.id) })
        }
    }
}

private fun View.videoSurface(): SurfaceView? {
    if (this is SurfaceView && holder.surface.isValid) return this
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).videoSurface()?.let { return it }
    return null
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun copyVideo(window: android.view.Window, view: View, surface: SurfaceView?,
    hide: suspend () -> Unit): Bitmap? {
    val width = minOf(view.width, 960)
    if (width < 2 || view.height < 2) return null
    val height = (width.toLong() * view.height / view.width).toInt().coerceAtLeast(2)
    suspend fun copy(request: (Bitmap, PixelCopy.OnPixelCopyFinishedListener, Handler) -> Unit): Bitmap? =
        suspendCancellableCoroutine { continuation ->
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                request(bitmap, PixelCopy.OnPixelCopyFinishedListener { result ->
                    if (result == PixelCopy.SUCCESS && continuation.isActive) {
                        continuation.resume(bitmap) { bitmap.recycle() }
                    } else {
                        bitmap.recycle()
                        if (continuation.isActive) continuation.resume(null)
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (_: RuntimeException) {
                bitmap.recycle()
                continuation.resume(null)
            }
        }
    val surfaceFrame = surface?.let { copy { image, callback, handler -> PixelCopy.request(it, image, callback, handler) } }
    if (surfaceFrame?.hasVideo() == true || Build.VERSION.SDK_INT < 26) return surfaceFrame
    var keepSurface = false
    try {
        hide()
        val pos = IntArray(2)
        view.getLocationInWindow(pos)
        val crop = Rect(pos[0], pos[1], pos[0] + view.width, pos[1] + view.height)
        val windowFrame = copy { image, callback, handler -> PixelCopy.request(window, crop, image, callback, handler) }
        if (windowFrame != null) return windowFrame
        keepSurface = true
        return surfaceFrame
    } finally {
        if (!keepSurface) surfaceFrame?.recycle()
    }
}
