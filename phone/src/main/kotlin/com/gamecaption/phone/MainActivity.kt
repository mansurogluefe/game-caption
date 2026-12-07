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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.captionForegrounds
import com.gamecaption.shared.captionBackgrounds
import com.gamecaption.shared.MAX_FONT_SIZE
import com.gamecaption.shared.MIN_FONT_SIZE
import com.gamecaption.shared.TV_AUTO_REGION
import com.gamecaption.shared.TvRegionReference
import com.gamecaption.update.UpdatePrompt
import com.gamecaption.update.UpdateFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
                    UpdatePrompt(BuildConfig.UPDATE_MANIFEST_URL, tv = false)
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
    val style by engine.tv.style.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableIntStateOf(DEFAULT_PORT) }
    var settingsOpen by remember { mutableStateOf(false) }
    var regionsOpen by rememberSaveable { mutableStateOf(false) }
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
        OutlinedButton(onClick = { regionsOpen = !regionsOpen }) { Text(if (regionsOpen) "Bölgeleri kapat" else "Akıllı bölgeler") }
        if (regionsOpen) SmartRegionControls(engine.regionStore)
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
                OutlinedButton(onClick = engine::sendRegionSample) { Text("Test kutularını gönder") }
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
            PhoneStyleControls(style, engine.tv::setStyle)
            RemoteTvRegions(engine.tv)
            TvUpdateButton(engine.tv)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteTvRegions(link: TvLink) {
    val received by link.tvRegions.collectAsStateWithLifecycle()
    val config = received ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "TV bölgelerini kapat" else "TV HDMI bölgeleri")
    }
    if (!expanded) return
    var name by rememberSaveable { mutableStateOf("") }
    Text("Bu ayarlar telefondaki yakalama alanını değil, TV’de çalışan HDMI çevirisini değiştirir.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(config.selected == TV_AUTO_REGION, { link.setTvRegions(config.copy(selected = TV_AUTO_REGION)) }, { Text("Otomatik") })
        config.regions.forEach { region ->
            FilterChip(config.selected == region.id, { link.setTvRegions(config.copy(selected = region.id)) }, { Text(region.name) })
        }
    }
    if (config.regions.size < 6) {
        OutlinedTextField(name, { name = it.take(24) }, singleLine = true, label = { Text("TV bölgesinin adı") })
        OutlinedButton(enabled = name.isNotBlank(), onClick = {
            link.setTvRegions(config.add(name))
            name = ""
        }) { Text("TV bölgesi ekle") }
    }
    config.current?.let { region ->
        val area = region.area
        fun value(value: Float) = (value * 100).roundToInt()
        StyleSlider("TV yatay konum (%)", value(area.left), 0..(100 - value(area.right - area.left)).coerceAtLeast(1)) {
            link.setTvRegions(config.edit(region.adjust(dx = it / 100f - area.left)))
        }
        StyleSlider("TV dikey konum (%)", value(area.top), 0..(100 - value(area.bottom - area.top)).coerceAtLeast(1)) {
            link.setTvRegions(config.edit(region.adjust(dy = it / 100f - area.top)))
        }
        StyleSlider("TV genişlik (%)", value(area.right - area.left), 6..100) {
            link.setTvRegions(config.edit(region.adjust(dw = it / 100f - (area.right - area.left))))
        }
        StyleSlider("TV yükseklik (%)", value(area.bottom - area.top), 6..100) {
            link.setTvRegions(config.edit(region.adjust(dh = it / 100f - (area.bottom - area.top))))
        }
        StyleSlider("TV eşleşme eşiği (%)", value(region.threshold), 50..100) {
            link.setTvRegions(config.edit(region.copy(threshold = it / 100f)))
        }
        OutlinedButton(onClick = { link.setTvRegions(config.edit(region.copy(inPlace = !region.inPlace))) }) {
            Text(if (region.inPlace) "Yerinde çeviri · Türü değiştir" else "Altyazı · Türü değiştir")
        }
        OutlinedButton(onClick = { link.send(TvRegionReference(region.id)) }) { Text("TV’den referans al") }
    }
}

@Composable
private fun TvUpdateButton(link: TvLink) {
    val available by link.supportsTvUpdate.collectAsStateWithLifecycle()
    val url = BuildConfig.UPDATE_MANIFEST_URL
    if (!available || url.contains("/OWNER/REPOSITORY/")) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    OutlinedButton(enabled = !sending, onClick = {
        sending = true
        status = "TV güncellemesi hazırlanıyor…"
        scope.launch {
            try {
                val target = link.tvUpdateTarget
                val update = withContext(Dispatchers.IO) {
                    UpdateFiles.manifest(url).select(tv = true, target?.supportedAbis.orEmpty())
                }
                if (update == null) {
                    status = "TV için uyumlu APK bulunamadı. Eski sürüm kullanıyorsanız ilk güncellemeyi elle kurun."
                    return@launch
                }
                if (target != null && update.versionCode <= target.versionCode) {
                    status = "TV güncel."
                    return@launch
                }
                val file = withContext(Dispatchers.IO) { UpdateFiles.download(context, update) }
                try {
                    link.pushUpdate(update, file)
                    status = "APK TV’ye gönderildi. Kurulumu TV’den onaylayın."
                } finally {
                    file.delete()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                status = "TV güncellemesi gönderilemedi. TV güncel olabilir veya bağlantı kesilmiş olabilir."
            } finally {
                sending = false
            }
        }
    }) { Text("TV güncellemesini gönder") }
    status?.let { Text(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartRegionControls(store: RegionStore) {
    val regions by store.regions.collectAsStateWithLifecycle()
    val selected by store.selection.collectAsStateWithLifecycle()
    val active by store.activeName.collectAsStateWithLifecycle()
    val feedback by store.feedback.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    Text("Ekran yakalamada bir bölge seçin. Oyuna geçip yeşil kutuyu yerleştirin. Otomatik tanıma için oyun ekranı açıkken “Referans al”a dokunun.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected == RegionStore.AUTO, { store.select(RegionStore.AUTO) }, { Text("Otomatik") })
        for (item in regions) {
            FilterChip(selected == item.id, { store.select(item.id) }, { Text(item.name) })
        }
    }
    active?.let { Text("Etkin bölge: $it") }
    feedback?.let { Text(it) }
    regions.firstOrNull { it.id == selected }?.let { item ->
        Text("Çeviri türü: ${item.mode.label}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                store.edit(item.id) { it.copy(mode = if (it.mode == RegionMode.SUBTITLE) RegionMode.IN_PLACE else RegionMode.SUBTITLE) }
            }) { Text("Türü değiştir") }
            if (item.reference.isNotEmpty()) OutlinedButton(onClick = {
                store.edit(item.id) { it.copy(reference = emptyList()) }
            }) { Text("Referansı sil") }
            if (regions.size > 1) OutlinedButton(onClick = { store.delete(item.id) }) { Text("Bölgeyi sil") }
        }
        Text(if (item.reference.isEmpty()) "Referans yok" else "Referans hazır")
        StyleSlider("Eşleşme eşiği (%)", (item.threshold * 100).roundToInt(), 70..99) { threshold ->
            store.edit(item.id) { it.copy(threshold = threshold / 100f) }
        }
    }
    if (store.canAdd) {
        OutlinedTextField(name, { name = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Yeni bölgenin adı") }, placeholder = { Text("Örn. Oyun telefonu") })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = name.isNotBlank(), onClick = { store.add(name, RegionMode.SUBTITLE); name = "" }) {
                Text("Altyazı bölgesi ekle")
            }
            OutlinedButton(enabled = name.isNotBlank(), onClick = { store.add(name, RegionMode.IN_PLACE); name = "" }) {
                Text("Yerinde çeviri bölgesi ekle")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneStyleControls(style: CaptionStyle, change: (CaptionStyle) -> Unit) {
    Text("TV altyazı görünümü", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { change(CaptionStyle.classic) }) { Text("Klasik") }
        OutlinedButton(onClick = { change(CaptionStyle.contrast) }) { Text("Yüksek kontrast") }
        OutlinedButton(onClick = { change(CaptionStyle.compact) }) { Text("Kompakt") }
        OutlinedButton(onClick = { change(style.copy(y = 5)) }) { Text("Üst") }
        OutlinedButton(onClick = { change(style.copy(y = 95)) }) { Text("Alt") }
    }
    StyleSlider("Yazı boyutu", style.size, MIN_FONT_SIZE..MAX_FONT_SIZE) { change(style.copy(size = it)) }
    StyleSlider("Yatay konum (X)", style.x, 0..100) { change(style.copy(x = it)) }
    StyleSlider("Dikey konum (Y)", style.y, 0..100) { change(style.copy(y = it)) }
    StyleSlider("Arka plan opaklığı (%)", style.opacity, 0..100) { change(style.copy(opacity = it)) }
    StyleSlider("En fazla genişlik (%)", style.width, 25..100) { change(style.copy(width = it)) }
    StyleSlider("Köşe yuvarlaklığı", style.radius, 0..32) { change(style.copy(radius = it)) }
    ColorChoices("Yazı rengi", captionForegrounds, style.foreground) { change(style.copy(foreground = it)) }
    ColorChoices("Arka plan rengi", captionBackgrounds, style.background) { change(style.copy(background = it)) }
}

@Composable
private fun StyleSlider(label: String, value: Int, range: IntRange, change: (Int) -> Unit) {
    Text("$label: $value")
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = range.first.toFloat()..range.last.toFloat())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoices(label: String, choices: List<Pair<String, Int>>, current: Int, change: (Int) -> Unit) {
    Text(label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (name, color) ->
            FilterChip(selected = current == color, onClick = { change(color) }, label = { Text(name) })
        }
    }
}
