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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.MAX_FONT_SIZE
import com.gamecaption.shared.MIN_FONT_SIZE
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
private fun ReceiverHome(toggleOverlay: () -> Unit, startReceiver: () -> Unit, stopReceiver: () -> Unit) {
    val caption by ReceiverState.caption.collectAsStateWithLifecycle()
    val code by ReceiverState.code.collectAsStateWithLifecycle()
    val ip by ReceiverState.address.collectAsStateWithLifecycle()
    val status by ReceiverState.status.collectAsStateWithLifecycle()
    val size by ReceiverState.fontSize.collectAsStateWithLifecycle()
    val opacity by ReceiverState.opacity.collectAsStateWithLifecycle()
    val position by ReceiverState.position.collectAsStateWithLifecycle()
    val overlay by ReceiverState.overlay.collectAsStateWithLifecycle()
    val error by ReceiverState.error.collectAsStateWithLifecycle()
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    BackHandler(fullscreen) { fullscreen = false }
    if (fullscreen) {
        Box(Modifier.fillMaxSize().padding(36.dp)) {
            Text("Geri: Eşleştirme ekranı", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
            Subtitle(
                caption?.translated ?: "Altyazı bekleniyor", size, opacity,
                Modifier.align(when (position) {
                    CaptionPosition.TOP -> Alignment.TopCenter
                    CaptionPosition.CENTER -> Alignment.Center
                    CaptionPosition.BOTTOM -> Alignment.BottomCenter
                }).padding(top = 36.dp),
            )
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
                if (code != "----") TvButton(if (overlay) "Üst katmanı kapat" else "Üst katmanı aç", toggleOverlay)
                TvButton(if (settings) "Ayarları kapat" else "Görünüm ayarları", { settings = !settings })
                if (code == "----") TvButton("Alıcıyı başlat", startReceiver)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (settings) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Konum: ${position.label}", { ReceiverState.position.value = position.next() })
                    TvButton("Yazıyı küçült · $size", { ReceiverState.fontSize.value = (size - 4).coerceAtLeast(MIN_FONT_SIZE) })
                    TvButton("Yazıyı büyüt", { ReceiverState.fontSize.value = (size + 4).coerceAtMost(MAX_FONT_SIZE) })
                    TvButton("Arka plan: %${(opacity * 100).roundToInt()}", {
                        ReceiverState.opacity.value = if (opacity >= 1f) .2f else (opacity + .2f).coerceAtMost(1f)
                    })
                    if (code != "----") TvButton("Alıcıyı durdur", stopReceiver)
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                Subtitle(caption?.translated ?: "Türkçe altyazı burada görünecek", size, opacity)
            }
        }
    }
}

@Composable
private fun TvButton(label: String, action: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = action, modifier = modifier.onFocusChanged { focused = it.isFocused },
        colors = if (focused) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Text(label) }
}

@Composable
private fun Subtitle(text: String, size: Int, opacity: Float, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color.Black.copy(alpha = opacity), shape = MaterialTheme.shapes.medium) {
        Text(
            text, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = Color.White,
            fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}
