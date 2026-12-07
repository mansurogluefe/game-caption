package com.gamecaption.tv

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

internal class HdmiCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var stopReason = "service_destroyed"
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopReason = "MediaProjection.Callback.onStop (Android did not provide a reason)"
            Log.w(HDMI_LOG_TAG, "mode=MediaProjection stop=$stopReason; no automatic PixelCopy fallback")
            failure.value = "Android ekran paylaşımını durdurdu. Yeniden başlatabilir veya PixelCopy’yi elle seçebilirsiniz."
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        startForeground(2, notification())
        try {
            val data = requireNotNull(intent?.getParcelableExtra<Intent>(CONSENT))
            val metrics = resources.displayMetrics
            val width = minOf(960, metrics.widthPixels)
            val height = (width.toFloat() * metrics.heightPixels / metrics.widthPixels).roundToInt()
            val source = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK, data)
            projection = source
            source.registerCallback(callback, Handler(Looper.getMainLooper()))
            val input = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            reader = input
            display = requireNotNull(source.createVirtualDisplay("Game Caption HDMI", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input.surface, null, null))
            active.value = this
            Log.i(HDMI_LOG_TAG, "mode=MediaProjection started display=${width}x$height")
        } catch (error: RuntimeException) {
            stopReason = "startup_failed"
            Log.w(HDMI_LOG_TAG, "mode=MediaProjection start failed; no automatic PixelCopy fallback", error)
            failure.value = "TV ekran paylaşımı başlatılamadı."
            stopSelf()
        }
        return START_NOT_STICKY
    }

    fun noteStop(reason: String) {
        stopReason = reason
    }

    fun drain() {
        reader?.acquireLatestImage()?.close()
    }

    fun frame(): Bitmap? = reader?.acquireLatestImage()?.use { image ->
        val plane = image.planes.first()
        val width = plane.rowStride / 4
        val padded = Bitmap.createBitmap(width, image.height, Bitmap.Config.ARGB_8888)
        val buffer = plane.buffer
        if (buffer.remaining() >= padded.rowBytes * padded.height) padded.copyPixelsFromBuffer(buffer)
        else {
            val copy = java.nio.ByteBuffer.allocate(padded.rowBytes * padded.height)
            copy.put(buffer)
            copy.rewind()
            padded.copyPixelsFromBuffer(copy)
        }
        if (width == image.width) padded else Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also {
            padded.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun notification(): Notification {
        val channel = "hdmi_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "HDMI çevirisi", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("HDMI ekranı okunuyor")
            .setOngoing(true).build()
    }

    override fun onDestroy() {
        Log.i(HDMI_LOG_TAG, "mode=MediaProjection service cleanup reason=$stopReason")
        if (active.value === this) active.value = null
        display?.release()
        reader?.close()
        reader = null
        projection?.unregisterCallback(callback)
        projection?.stop()
        super.onDestroy()
    }

    companion object {
        const val CONSENT = "screen-consent"
        val active = MutableStateFlow<HdmiCaptureService?>(null)
        val failure = MutableStateFlow<String?>(null)
    }
}
