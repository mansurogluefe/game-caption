package com.gamecaption.phone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.MAX_FONT_SIZE
import com.gamecaption.shared.MIN_FONT_SIZE
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val engine by lazy { CaptionEngine.get(this) }
    private val captureConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            if (engine.source.value == Source.CAMERA) engine.switchTo(Source.NONE)
            ContextCompat.startForegroundService(
                this, Intent(this, ScreenCaptureService::class.java).putExtra(ScreenCaptureService.CONSENT, result.data),
            )
        } else {
            engine.error.value = "Ekran paylaşımı izni verilmedi."
        }
    }
    private val overlayConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) requestScreenCapture()
        else engine.error.value = "Yeşil kutu için diğer uygulamaların üzerinde gösterme izni gerekiyor."
    }
    private val cameraConsent = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) startCamera() else engine.error.value = "Kamera izni verilmedi."
    }
    private val notificationsConsent = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        ensureOverlayPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF8BF2AC), background = Color(0xFF101817), surface = Color(0xFF101817),
            )) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    GameCaptionHome(engine, ::startScreen, ::requestCamera, ::stopCapture)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        engine.tv.discover()
    }

    override fun onStop() {
        engine.tv.stopDiscovery()
        if (isFinishing && engine.source.value == Source.CAMERA) engine.switchTo(Source.NONE)
        super.onStop()
    }

    private fun startScreen() {
        val preferences = getPreferences(MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !preferences.getBoolean("notifications_requested", false) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            preferences.edit().putBoolean("notifications_requested", true).apply()
            notificationsConsent.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else ensureOverlayPermission()
    }

    private fun ensureOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            overlayConsent.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
        captureConsent.launch(intent)
    }

    private fun requestCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else cameraConsent.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        stopService(Intent(this, ScreenCaptureService::class.java))
        engine.switchTo(Source.CAMERA)
    }

    private fun stopCapture() {
        stopService(Intent(this, ScreenCaptureService::class.java))
        engine.switchTo(Source.NONE)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameCaptionHome(engine: CaptionEngine, screen: () -> Unit, camera: () -> Unit, stop: () -> Unit) {
    val source by engine.source.collectAsStateWithLifecycle()
    val model by engine.model.collectAsStateWithLifecycle()
    val caption by engine.caption.collectAsStateWithLifecycle()
    val error by engine.error.collectAsStateWithLifecycle()
    val speech by engine.speech.collectAsStateWithLifecycle()
    val speechRate by engine.speechRate.collectAsStateWithLifecycle()
    val receivers by engine.tv.receivers.collectAsStateWithLifecycle()
    val paired by engine.tv.paired.collectAsStateWithLifecycle()
    val status by engine.tv.status.collectAsStateWithLifecycle()
    val font by engine.tv.fontSize.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableIntStateOf(DEFAULT_PORT) }
    var settingsOpen by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("OYUN ALTYAZI ÇEVİRMENİ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text("Game Caption", style = MaterialTheme.typography.headlineLarge)
        Text("İngilizce → Türkçe  •  Cihazda çeviri")
        Text("Oyunda İngilizce altyazıları açın. Ekran yakalamayı başlatın veya kamerayı altyazıya doğrultun.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = screen, enabled = source != Source.SCREEN) { Text("Ekranı oku") }
            OutlinedButton(onClick = camera, enabled = source != Source.CAMERA) { Text("Kamerayı kullan") }
            if (source != Source.NONE) OutlinedButton(onClick = stop) { Text("Durdur") }
        }
        when (source) {
            Source.SCREEN -> Text("Yeşil kutunun kenarından taşıyın, sağ alt köşeden boyutlandırın. Oyuna geçebilirsiniz.")
            Source.CAMERA -> CameraCapture(engine)
            Source.NONE -> Unit
        }
        when (model) {
            ModelState.WAITING -> Text("İlk kullanımda çeviri modeli indirilir.")
            ModelState.DOWNLOADING -> Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("İngilizce–Türkçe modeli indiriliyor…")
            }
            ModelState.READY -> Text("Çeviri modeli hazır", color = MaterialTheme.colorScheme.primary)
            ModelState.ERROR -> OutlinedButton(onClick = engine::prepareModel) { Text("Model indirilemedi • Yeniden dene") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CANLI ÇEVİRİ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(caption?.translated ?: "Altyazı bekleniyor", style = MaterialTheme.typography.titleLarge)
                caption?.let { Text(it.original, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Text("TV bağlantısı", style = MaterialTheme.typography.titleLarge)
        Text(status)
        if (!paired) {
            Text("TV uygulamasını açın. Telefon ve TV aynı yerel ağda olmalı.")
            receivers.forEach { receiver ->
                OutlinedButton(onClick = { address = receiver.host; port = receiver.port }) { Text(receiver.name) }
            }
            OutlinedTextField(
                address, { address = it; port = DEFAULT_PORT }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("TV IP adresi") },
            )
            OutlinedTextField(
                code, { code = it.filter { ch -> ch in '0'..'9' }.take(4) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("4 haneli TV kodu") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (paired) {
                OutlinedButton(onClick = engine.tv::disconnect) { Text("Bağlantıyı kes") }
                OutlinedButton(onClick = { engine.publish("The game is ready.", "Oyun hazır.") }) { Text("Test altyazısı gönder") }
            } else Button(onClick = { engine.tv.connect(address, port, code) }) { Text("TV’ye bağlan") }
        }
        OutlinedButton(onClick = { settingsOpen = !settingsOpen }) { Text(if (settingsOpen) "Ayarları kapat" else "Ayarlar") }
        if (settingsOpen) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = speech, onCheckedChange = engine::toggleSpeech)
                Text("Türkçe sesli okuma")
            }
            Text("Okuma hızı: ${(speechRate * 100).roundToInt()}%")
            Slider(speechRate, { engine.speechRate.value = it }, valueRange = 0.5f..1.5f, steps = 9)
            Text("TV yazı boyutu: $font sp")
            Slider(font.toFloat(), { engine.tv.setFontSize(it.roundToInt()) }, valueRange = MIN_FONT_SIZE.toFloat()..MAX_FONT_SIZE.toFloat())
        }
    }
}
