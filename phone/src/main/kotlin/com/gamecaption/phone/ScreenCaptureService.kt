package com.gamecaption.phone

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

internal class ScreenCaptureService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val engine by lazy { CaptionEngine.get(this) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var region: View? = null
    private var position: WindowManager.LayoutParams? = null
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { stopSelf() }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (display != null && width > 0 && height > 0) resizeCapture(width, height)
        }
    }

    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY
        val consent = intent?.getParcelableExtra<Intent>(CONSENT)
        if (consent == null || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1, notification())
        val size = displayBounds()
        try {
            projection = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK, consent)
            projection?.registerCallback(projectionCallback, main)
            addRegion(size.width(), size.height())
            resizeCapture(size.width(), size.height())
            if (display == null) stopSelf() else engine.switchTo(Source.SCREEN)
        } catch (_: RuntimeException) {
            engine.error.value = "Ekran yakalama başlatılamadı. İzinleri kontrol edin."
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun displayBounds(): Rect =
        if (Build.VERSION.SDK_INT >= 30) windows.maximumWindowMetrics.bounds
        else android.util.DisplayMetrics().let {
            windows.defaultDisplay.getRealMetrics(it)
            Rect(0, 0, it.widthPixels, it.heightPixels)
        }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (display == null) return
        val size = displayBounds()
        position?.let {
            resetRegion(it, size.width(), size.height())
            region?.let { view -> windows.updateViewLayout(view, it) }
        }
        if (Build.VERSION.SDK_INT < 34) resizeCapture(size.width(), size.height())
    }

    private fun resizeCapture(width: Int, height: Int) {
        val oldReader = reader
        if (oldReader?.width == width && oldReader.height == height) return
        val next = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = next
        val dpi = resources.displayMetrics.densityDpi
        val current = display
        if (current == null) {
            display = projection?.createVirtualDisplay(
                "Game Caption", width, height, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                next.surface, null, main,
            )
        } else {
            current.resize(width, height, dpi)
            current.surface = next.surface
        }
        oldReader?.close()
        next.setOnImageAvailableListener({ input ->
            if (reader !== input) return@setOnImageAvailableListener
            input.acquireLatestImage()?.use { image ->
                engine.offer(Source.SCREEN) {
                    val box = region ?: return@offer null
                    val location = IntArray(2)
                    box.getLocationOnScreen(location)
                    val margin = dp(4)
                    val left = (location[0] + margin).coerceIn(0, image.width - 1)
                    val top = (location[1] + margin).coerceIn(0, image.height - 1)
                    val right = (location[0] + box.width - margin).coerceIn(left, image.width)
                    val bottom = (location[1] + box.height - margin).coerceIn(top, image.height)
                    if (right - left < 2 || bottom - top < 2) return@offer null
                    val plane = image.planes[0]
                    val frame = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
                    frame.copyPixelsFromBuffer(plane.buffer)
                    Bitmap.createBitmap(frame, left, top, right - left, bottom - top)
                        .also { if (it !== frame) frame.recycle() }
                }
            }
        }, main)
    }

    @Suppress("DEPRECATION")
    private fun addRegion(width: Int, height: Int) {
        val layout = WindowManager.LayoutParams(
            1, 1,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            alpha = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch
            } else 0.8f
            resetRegion(this, width, height)
        }
        val box = RegionBox(this) { dx, dy, resize ->
            val bounds = displayBounds()
            if (resize) {
                layout.width = (layout.width + dx).coerceIn(dp(70), (bounds.width() - layout.x).coerceAtLeast(dp(70)))
                layout.height = (layout.height + dy).coerceIn(dp(42), (bounds.height() - layout.y).coerceAtLeast(dp(42)))
            } else {
                layout.x = (layout.x + dx).coerceIn(0, (bounds.width() - layout.width).coerceAtLeast(0))
                layout.y = (layout.y + dy).coerceIn(0, (bounds.height() - layout.height).coerceAtLeast(0))
            }
            region?.let { windows.updateViewLayout(it, layout) }
        }
        windows.addView(box, layout)
        position = layout
        region = box
    }

    private fun resetRegion(layout: WindowManager.LayoutParams, width: Int, height: Int) {
        layout.width = (width * .84f).roundToInt()
        layout.height = (height * .19f).roundToInt()
        layout.x = (width - layout.width) / 2
        layout.y = (height * .68f).roundToInt()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Ekran yakalama", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ScreenCaptureService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Game Caption ekranı okuyor")
            .setContentText("Yeşil kutuyu altyazı alanına taşıyın.")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build())
            .build()
    }

    override fun onDestroy() {
        region?.let { windows.removeView(it) }
        region = null
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        if (engine.source.value == Source.SCREEN) engine.switchTo(Source.NONE)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private inner class RegionBox(
        context: android.content.Context,
        private val move: (Int, Int, Boolean) -> Unit,
    ) : View(context) {
        private var x = 0f
        private var y = 0f
        private var resizing = false
        private val paint = android.graphics.Paint().apply { color = Color.GREEN }

        init {
            contentDescription = "Altyazı alanı. Taşıyın veya sağ alt köşeden boyutlandırın."
            background = GradientDrawable().apply { setStroke(dp(2), Color.GREEN) }
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            canvas.drawRect(width - dp(16).toFloat(), height - dp(16).toFloat(), width.toFloat(), height.toFloat(), paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (event.x > dp(24) && event.x < width - dp(24) &&
                        event.y > dp(24) && event.y < height - dp(24)
                    ) return false
                    x = event.rawX
                    y = event.rawY
                    resizing = event.x >= width - dp(28) && event.y >= height - dp(28)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - x).roundToInt()
                    val dy = (event.rawY - y).roundToInt()
                    move(dx, dy, resizing)
                    x += dx
                    y += dy
                }
                MotionEvent.ACTION_UP -> performClick()
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    companion object {
        const val CONSENT = "projection_consent"
        private const val STOP = "stop_projection"
        private const val CHANNEL = "screen_capture"
    }
}
