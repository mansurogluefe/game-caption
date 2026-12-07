package com.gamecaption.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.SERVICE_TYPE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.security.SecureRandom
import kotlin.math.roundToInt

internal class ReceiverService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val nsd by lazy { getSystemService(NsdManager::class.java) }
    private val network by lazy { getSystemService(ConnectivityManager::class.java) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var server: CaptionServer? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var overlayView: TextView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            main.post { updateAddress() }
        }

        override fun onLost(network: Network) {
            main.post { updateAddress() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(1, notification())
        ReceiverState.error.value = null
        ReceiverState.status.value = "Alıcı başlatılıyor…"
        val code = SecureRandom().nextInt(10_000).toString().padStart(4, '0')
        ReceiverState.code.value = code
        ReceiverState.loadStyle(this)
        TvRegionState.load(this)
        server = CaptionServer(main, code, {
            ReceiverState.status.value = "Telefon bekleniyor"
            advertise()
        }, {
            ReceiverState.error.value = "TV alıcısı başlatılamadı. 8756 numaralı bağlantı noktasını kontrol edin."
            stopSelf()
        }, { ReceiverState.changeStyle(this, it, notifyPhone = false) }, LanUpdate(this), {
            TvRegionState.set(this, it, notify = false)
        }).also { it.start() }
        ReceiverState.styleChanged = { server?.publishStyle(it) }
        TvRegionState.changed = { server?.publishRegions(it) }
        network.registerDefaultNetworkCallback(networkCallback)
        updateAddress()
        scope.launch {
            combine(ReceiverState.overlay, ReceiverState.caption, ReceiverState.style) { shown, caption, style ->
                Overlay(shown, caption?.translated, style)
            }.collect(::drawOverlay)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) stopSelf()
        return START_NOT_STICKY
    }

    private fun updateAddress() {
        val addresses = network.activeNetwork?.let { network.getLinkProperties(it) }
            ?.linkAddresses?.map { it.address }.orEmpty().filterNot { it.isLoopbackAddress || it.isLinkLocalAddress }
        ReceiverState.address.value = (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress
    }

    private fun advertise() {
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                main.post { ReceiverState.error.value = "Otomatik keşif kullanılamıyor. IP adresiyle bağlanabilirsiniz." }
            }
        }
        registration = listener
        val service = NsdServiceInfo().apply {
            serviceName = "Game Caption TV"
            serviceType = SERVICE_TYPE
            port = DEFAULT_PORT
        }
        nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private data class Overlay(
        val shown: Boolean, val text: String?, val style: CaptionStyle,
    )

    @Suppress("DEPRECATION")
    private fun drawOverlay(state: Overlay) {
        if (!state.shown || !Settings.canDrawOverlays(this)) {
            removeOverlay()
            if (state.shown) ReceiverState.overlay.value = false
            return
        }
        if (state.text.isNullOrBlank()) {
            overlayView?.visibility = View.GONE
            return
        }
        val params = overlayParams ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { overlayParams = this }
        params.gravity = Gravity.TOP or Gravity.LEFT
        @Suppress("DEPRECATION")
        val bounds = if (Build.VERSION.SDK_INT >= 30) windows.currentWindowMetrics.bounds else
            android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val bar = overlayView ?: TextView(this).apply {
            setPadding(dp(24), dp(12), dp(24), dp(12))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        bar.text = state.text
        bar.maxWidth = bounds.width() * state.style.width / 100
        bar.textSize = state.style.size.toFloat()
        bar.setTextColor(state.style.foreground)
        bar.background = GradientDrawable().apply {
            cornerRadius = dp(state.style.radius).toFloat()
            setColor((state.style.background and 0x00FFFFFF) or ((state.style.opacity * 255 / 100) shl 24))
        }
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(bar.maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(bounds.height(), View.MeasureSpec.AT_MOST),
        )
        params.x = (bounds.width() - bar.measuredWidth) * state.style.x / 100
        params.y = (bounds.height() - bar.measuredHeight) * state.style.y / 100
        bar.visibility = View.VISIBLE
        try {
            if (overlayView == null) {
                windows.addView(bar, params)
                overlayView = bar
            } else windows.updateViewLayout(bar, params)
        } catch (_: RuntimeException) {
            ReceiverState.overlay.value = false
            ReceiverState.error.value = "Bu TV üst katman penceresini açamadı."
        }
    }

    private fun removeOverlay() {
        overlayView?.let { windows.removeView(it) }
        overlayView = null
        overlayParams = null
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "TV alıcısı", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ReceiverService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Game Caption TV")
            .setContentText("Yerel ağ altyazı alıcısı çalışıyor.").setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Alıcıyı kapat", stop).build()).build()
    }

    override fun onDestroy() {
        scope.cancel()
        removeOverlay()
        network.unregisterNetworkCallback(networkCallback)
        registration?.let { runCatching { nsd.unregisterService(it) } }
        ReceiverState.styleChanged = null
        TvRegionState.changed = null
        server?.shutDown()
        server = null
        ReceiverState.clear()
        ReceiverState.overlay.value = false
        ReceiverState.code.value = "----"
        ReceiverState.status.value = "Alıcı kapalı"
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val CHANNEL = "caption_receiver"
        const val STOP = "stop_receiver"
    }
}
