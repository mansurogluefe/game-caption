package com.gamecaption.tv

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.captionForegrounds
import com.gamecaption.shared.captionBackgrounds
import com.gamecaption.shared.MAX_FONT_SIZE
import com.gamecaption.shared.MIN_FONT_SIZE
import com.gamecaption.update.UpdatePrompt
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ReceiverState.overlay.value = Settings.canDrawOverlays(this)
        ReceiverState.error.value = if (ReceiverState.overlay.value) null else "TV üst katman izni vermedi."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startReceiver()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF8BF2AC), background = Color(0xFF101817), surface = Color(0xFF101817),
            )) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ReceiverHome(::toggleOverlay, ::startReceiver, ::stopReceiver)
                    val update by ReceiverState.update.collectAsStateWithLifecycle()
                    UpdatePrompt(BuildConfig.UPDATE_MANIFEST_URL, BuildConfig.VERSION_CODE, tv = true, local = update) {
                        update?.file?.delete()
                        if (ReceiverState.update.value == update) ReceiverState.update.value = null
                    }
                }
            }
        }
    }

    private fun startReceiver() {
        ContextCompat.startForegroundService(this, Intent(this, ReceiverService::class.java))
    }

    private fun stopReceiver() {
        stopService(Intent(this, ReceiverService::class.java))
    }

    private fun toggleOverlay() {
        if (ReceiverState.overlay.value) {
            ReceiverState.overlay.value = false
            return
        }
        if (Settings.canDrawOverlays(this)) {
            ReceiverState.overlay.value = true
            ReceiverState.error.value = null
            return
        }
        try {
            permissions.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            ReceiverState.error.value = "Bu TV’de diğer uygulamaların üzerinde gösterme ayarı yok."
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReceiverHome(toggleOverlay: () -> Unit, startReceiver: () -> Unit, stopReceiver: () -> Unit) {
    val caption by ReceiverState.caption.collectAsStateWithLifecycle()
    val code by ReceiverState.code.collectAsStateWithLifecycle()
    val ip by ReceiverState.address.collectAsStateWithLifecycle()
    val status by ReceiverState.status.collectAsStateWithLifecycle()
    val style by ReceiverState.style.collectAsStateWithLifecycle()
    val regions by ReceiverState.regions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val overlay by ReceiverState.overlay.collectAsStateWithLifecycle()
    val error by ReceiverState.error.collectAsStateWithLifecycle()
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    BackHandler(fullscreen) { fullscreen = false }
    if (fullscreen) {
        Box(Modifier.fillMaxSize().padding(36.dp)) {
            Text("Geri: Eşleştirme ekranı", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
            CaptionLayer(caption?.translated ?: if (regions?.boxes.isNullOrEmpty()) "Altyazı bekleniyor" else null,
                style, regions, Modifier.fillMaxSize())
        }
    } else {
        LaunchedEffect(Unit) { first.requestFocus() }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 52.dp, vertical = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("OYUN ALTYAZI ALICISI", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Text("Game Caption TV", style = MaterialTheme.typography.headlineLarge)
            Text("Telefon ve TV’yi aynı yerel ağa bağlayın. Telefona aşağıdaki kodu girin.")
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Card {
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) {
                        Text("EŞLEŞTİRME KODU", style = MaterialTheme.typography.labelLarge)
                        Text(code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 6.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(status, style = MaterialTheme.typography.titleMedium)
                    Text(ip?.let { "IP adresi: $it   •   Bağlantı noktası: $DEFAULT_PORT" } ?: "Yerel ağ adresi bulunamadı")
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Tam ekran altyazı", { fullscreen = true }, Modifier.focusRequester(first))
                TvButton("HDMI modu", { context.startActivity(Intent(context, HdmiActivity::class.java)) })
                if (code != "----") TvButton(if (overlay) "Üst katmanı kapat" else "Üst katmanı aç", toggleOverlay)
                TvButton(if (settings) "Ayarları kapat" else "Görünüm ayarları", { settings = !settings })
                if (code == "----") TvButton("Alıcıyı başlat", startReceiver)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (settings) {
                CaptionLayer(caption?.translated ?: "Canlı görünüm önizlemesi",
                    style, null, Modifier.fillMaxWidth().height(120.dp))
                TvStyleControls(style) { ReceiverState.changeStyle(context, it) }
                if (code != "----") TvButton("Alıcıyı durdur", stopReceiver)
            }
            if (!settings) CaptionLayer(caption?.translated ?: "Türkçe altyazı burada görünecek",
                style, regions, Modifier.fillMaxWidth().height(96.dp))
        }
    }
}

@Composable
internal fun TvButton(label: String, action: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = action, modifier = modifier.onFocusChanged { focused = it.isFocused },
        colors = if (focused) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Text(label) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvStyleControls(style: CaptionStyle, change: (CaptionStyle) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TvButton("Klasik", { change(CaptionStyle.classic) })
        TvButton("Yüksek kontrast", { change(CaptionStyle.contrast) })
        TvButton("Kompakt", { change(CaptionStyle.compact) })
        TvButton("Üst", { change(style.copy(y = 5)) })
        TvButton("Alt", { change(style.copy(y = 95)) })
    }
    TvStep("Yazı boyutu", style.size, 4, MIN_FONT_SIZE..MAX_FONT_SIZE) { change(style.copy(size = it)) }
    TvStep("Yatay konum", style.x, 5, 0..100) { change(style.copy(x = it)) }
    TvStep("Dikey konum", style.y, 5, 0..100) { change(style.copy(y = it)) }
    TvStep("Arka plan opaklığı", style.opacity, 10, 0..100) { change(style.copy(opacity = it)) }
    TvStep("En fazla genişlik", style.width, 5, 25..100) { change(style.copy(width = it)) }
    TvStep("Köşe yuvarlaklığı", style.radius, 4, 0..32) { change(style.copy(radius = it)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TvButton("Yazı: ${colorName(captionForegrounds, style.foreground)}",
            { change(style.copy(foreground = nextColor(captionForegrounds, style.foreground))) })
        TvButton("Arka plan: ${colorName(captionBackgrounds, style.background)}",
            { change(style.copy(background = nextColor(captionBackgrounds, style.background))) })
    }
}

@Composable
private fun TvStep(label: String, value: Int, step: Int, range: IntRange, change: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label: $value", Modifier.width(170.dp))
        TvButton("− $label", { change((value - step).coerceIn(range)) })
        TvButton("+ $label", { change((value + step).coerceIn(range)) })
    }
}

private fun colorName(colors: List<Pair<String, Int>>, value: Int) = colors.firstOrNull { it.second == value }?.first ?: "Özel"
private fun nextColor(colors: List<Pair<String, Int>>, value: Int) = colors[(colors.indexOfFirst { it.second == value } + 1) % colors.size].second
