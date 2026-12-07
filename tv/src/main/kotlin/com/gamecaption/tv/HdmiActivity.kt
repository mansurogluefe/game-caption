package com.gamecaption.tv

import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

internal class HdmiActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8BF2AC))) {
                HdmiScreen { finish() }
            }
        }
    }
}

private data class HdmiInput(val id: String, val name: String, val state: Int) {
    val connected get() = state == TvInputManager.INPUT_STATE_CONNECTED
    val status get() = when (state) {
        TvInputManager.INPUT_STATE_CONNECTED -> "Bağlı"
        TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "Beklemede"
        else -> "Bağlı değil"
    }
}

@Composable
private fun HdmiScreen(back: () -> Unit) {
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
        val tune = runCatching { view.tune(current, TvContract.buildChannelUriForPassthroughInput(current)) }
        if (tune.isSuccess) {
            delay(6000)
            if (tuning) error = "HDMI görüntüsü alınamadı. Sinyali ve TV desteğini kontrol edin."
        } else error = "Bu TV HDMI görüntüsünü bu uygulamaya açmadı."
        if (error != null) tuning = false
    }
    BackHandler(fallback || listOpen) {
        when {
            fallback -> fallback = false
            current != null -> listOpen = false
            else -> back()
        }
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
                            }
                            override fun onVideoUnavailable(inputId: String, reason: Int) {
                                if (inputId != selected || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) return
                                error = "HDMI görüntüsü kullanılamıyor. Giriş sinyalini veya TV desteğini kontrol edin."
                                tuning = false
                            }
                            override fun onConnectionFailed(inputId: String) = failed(inputId)
                            override fun onDisconnected(inputId: String) = failed(inputId)
                            override fun onContentBlocked(inputId: String, rating: android.media.tv.TvContentRating) {
                                if (inputId != selected) return
                                error = "Bu HDMI içeriği TV tarafından kısıtlandı."
                                tuning = false
                            }
                            private fun failed(inputId: String) {
                                if (inputId != selected) return
                                error = "Bu TV HDMI girişini Game Caption’a açmadı."
                                tuning = false
                            }
                        })
                        tv = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.setCallback(null); it.reset(); if (tv === it) tv = null },
            )
        }
        if (fallback || (current != null && !listOpen)) {
            CaptionLayer(caption?.translated ?: if (fallback && regions?.boxes.isNullOrEmpty()) "Altyazı bekleniyor" else null,
                style, regions, Modifier.fillMaxSize())
        }
        if (fallback) {
            Text("Geri: HDMI seçenekleri", Modifier.padding(32.dp), color = Color.White)
        } else {
            LaunchedEffect(current, listOpen, error) { focus.requestFocus() }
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
