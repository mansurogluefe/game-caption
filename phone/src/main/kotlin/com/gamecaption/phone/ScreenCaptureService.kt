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
import android.media.Image
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import com.gamecaption.shared.RegionBounds
import com.gamecaption.shared.RegionMatcher
import com.gamecaption.shared.RegionScore
import com.gamecaption.shared.regionSimilarity
import com.gamecaption.update.sampleRegionSignature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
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
    private val store get() = engine.regionStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var translationView: TranslationOverlay? = null
    private var controls: LinearLayout? = null
    private var selector: Button? = null
    private var pendingReference: String? = null
    private var active: SmartRegion? = null
    private var matcher = RegionMatcher()
    private var nextFrame = 0L
    private var hiddenAt = 0L
    private var dragging = false
    private var page: Bitmap? = null
    private val restoreOverlay = Runnable {
        hiddenAt = 0L
        translationView?.visibility = View.VISIBLE
    }
    private val requestCleanFrame = Runnable { controls?.invalidate() }
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { stopSelf() }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (display != null && width > 0 && height > 0) {
                val bounds = displayBounds()
                if (bounds.width() == width && bounds.height() == height) resizeCapture(width, height)
                else engine.error.value = "Lütfen tek uygulama yerine ekranın tamamını paylaşın."
            }
        }
    }

    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == NEXT && projection != null) {
            store.cycle()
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
            addControls()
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
        updateBox(size.width(), size.height())
        engine.resetRegion()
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
        translationView?.setCaptureSize(width, height)
        page?.recycle()
        page = null
        next.setOnImageAvailableListener({ input ->
            if (reader !== input) return@setOnImageAvailableListener
            input.acquireLatestImage()?.use(::sample)
        }, main)
    }

    private fun sample(image: Image) {
        val now = SystemClock.elapsedRealtime()
        if (dragging || now < nextFrame) return
        val automatic = store.selection.value == RegionStore.AUTO
        if (pendingReference == null && !automatic && !engine.canRead(Source.SCREEN)) return
        if (engine.inPlace.value != null && hiddenAt == 0L) {
            translationView?.visibility = View.INVISIBLE
            hiddenAt = now
            main.postDelayed(requestCleanFrame, 85)
            main.postDelayed(restoreOverlay, 250)
            return
        }
        if (hiddenAt != 0L && now - hiddenAt < 75) return
        main.removeCallbacks(restoreOverlay)
        main.removeCallbacks(requestCleanFrame)
        restoreOverlay.run()
        nextFrame = now + if (engine.inPlace.value == null) 330 else 1050
        val frame = readPage(image) ?: return
        val list = store.regions.value
        pendingReference?.let { id ->
            pendingReference = null
            list.firstOrNull { it.id == id }?.let { selected ->
                val rect = cropBounds(selected, image.width, image.height) ?: return@let
                val points = sampleRegionSignature(frame, rect)
                if (points.isNotEmpty()) {
                    store.edit(id) { it.copy(reference = points) }
                    store.feedback.value = "Referans kaydedildi: ${selected.name}"
                    Toast.makeText(this, "Referans kaydedildi", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (automatic) {
            val scores = list.filter { it.reference.isNotEmpty() }.mapNotNull { item ->
                val rect = cropBounds(item, image.width, image.height) ?: return@mapNotNull null
                RegionScore(item.id, regionSimilarity(item.reference, sampleRegionSignature(frame, rect)), item.threshold)
            }
            val id = matcher.update(scores)
            setActive(list.firstOrNull { it.id == id } ?: baseline(list))
        }
        val current = active ?: return
        val crop = cropBounds(current, image.width, image.height) ?: return
        val mapped = if (current.mode == RegionMode.IN_PLACE) CaptionEngine.ScreenCrop(crop, image.width, image.height) else null
        engine.offer(Source.SCREEN, mapped) {
            Bitmap.createBitmap(frame, crop.left, crop.top, crop.width(), crop.height())
                .let { if (it === frame) frame.copy(Bitmap.Config.ARGB_8888, false) else it }
        }
    }

    private fun readPage(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val stride = plane.rowStride / plane.pixelStride
        if (stride < image.width || plane.pixelStride != 4) return null
        val bitmap = page ?: Bitmap.createBitmap(stride, image.height, Bitmap.Config.ARGB_8888).also { page = it }
        val buffer = plane.buffer
        val required = bitmap.rowBytes * bitmap.height
        if (buffer.remaining() >= required) bitmap.copyPixelsFromBuffer(buffer)
        else {
            val padded = ByteBuffer.allocate(required)
            padded.put(buffer)
            padded.rewind()
            bitmap.copyPixelsFromBuffer(padded)
        }
        return bitmap
    }

    private fun cropBounds(value: SmartRegion, width: Int, height: Int): Rect? {
        val rect = value.area.pixels(width, height)
        if (rect.width() < 4 || rect.height() < 4) return null
        val margin = dp(4).coerceAtMost(minOf(rect.width(), rect.height()) / 5)
        rect.inset(margin, margin)
        return rect.takeIf { it.intersect(0, 0, width, height) }
    }

    private fun baseline(list: List<SmartRegion>) =
        list.firstOrNull { it.mode == RegionMode.SUBTITLE && it.reference.isEmpty() }

    private fun setActive(next: SmartRegion?) {
        selector?.text = if (store.selection.value == RegionStore.AUTO) "Oto · ${next?.name ?: "Bekleniyor"}"
        else next?.name ?: "Bölge"
        if (next == active) return
        val previous = active
        active = next
        store.activeName.value = next?.name
        if (previous?.let { Triple(it.id, it.area, it.mode) } != next?.let { Triple(it.id, it.area, it.mode) }) {
            engine.resetRegion()
            val bounds = displayBounds()
            updateBox(bounds.width(), bounds.height())
        }
    }

    private fun updateBox(width: Int, height: Int) {
        val box = region ?: return
        val layout = position ?: return
        val rect = active?.area?.pixels(width, height)
        box.visibility = if (rect == null || store.selection.value == RegionStore.AUTO) View.GONE else View.VISIBLE
        if (rect != null) {
            layout.x = rect.left
            layout.y = rect.top
            layout.width = rect.width().coerceAtLeast(1)
            layout.height = rect.height().coerceAtLeast(1)
            windows.updateViewLayout(box, layout)
        }
    }

    @Suppress("DEPRECATION")
    private fun addControls() {
        val layer = TranslationOverlay(this)
        val params = overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply { alpha = .70f }
        windows.addView(layer, params)
        translationView = layer

        val row = LinearLayout(this)
        val choose = Button(this).apply {
            isAllCaps = false
            text = "Bölge"
            setOnClickListener { store.cycle() }
        }
        row.addView(choose)
        row.addView(Button(this).apply {
            isAllCaps = false
            text = "Referans al"
            setOnClickListener {
                val id = store.selection.value
                if (id == RegionStore.AUTO) Toast.makeText(this@ScreenCaptureService, "Önce kaydedilecek bölgeyi seçin.", Toast.LENGTH_SHORT).show()
                else {
                    pendingReference = id
                    nextFrame = 0L
                }
            }
        })
        windows.addView(row, overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            .apply { gravity = Gravity.TOP or Gravity.RIGHT; y = dp(28) })
        controls = row
        selector = choose

        scope.launch {
            combine(store.regions, store.selection) { list, id -> list to id }.collect { (list, id) ->
                matcher = RegionMatcher()
                setActive(if (id == RegionStore.AUTO) baseline(list) else list.firstOrNull { it.id == id } ?: list.firstOrNull())
                val bounds = displayBounds()
                updateBox(bounds.width(), bounds.height())
            }
        }
        scope.launch { engine.inPlace.collect { layer.regions = it } }
    }

    @Suppress("DEPRECATION")
    private fun overlayParams(width: Int, height: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
        width, height,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or extraFlags, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    @Suppress("DEPRECATION")
    private fun addRegion(width: Int, height: Int) {
        val layout = overlayParams((width * .84f).roundToInt(), (height * .19f).roundToInt())
        val box = RegionBox(this) { dx, dy, resize ->
            val bounds = displayBounds()
            if (resize) {
                val availableWidth = (bounds.width() - layout.x).coerceAtLeast(1)
                val availableHeight = (bounds.height() - layout.y).coerceAtLeast(1)
                layout.width = (layout.width + dx).coerceIn(dp(70).coerceAtMost(availableWidth), availableWidth)
                layout.height = (layout.height + dy).coerceIn(dp(42).coerceAtMost(availableHeight), availableHeight)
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

    private fun saveBox() {
        val layout = position ?: return
        val value = active ?: return
        val bounds = displayBounds()
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val area = RegionBounds(layout.x / w, layout.y / h, (layout.x + layout.width) / w, (layout.y + layout.height) / h)
        if (area.valid() && area != value.area) store.edit(value.id) { it.copy(area = area, reference = emptyList()) }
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
        val cycle = PendingIntent.getService(
            this, 2, Intent(this, ScreenCaptureService::class.java).setAction(NEXT), PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Game Caption ekranı okuyor")
            .setContentText("Yeşil kutuyu altyazı alanına taşıyın.")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build())
            .addAction(Notification.Action.Builder(null, "Bölge değiştir", cycle).build())
            .build()
    }

    override fun onDestroy() {
        main.removeCallbacks(restoreOverlay)
        main.removeCallbacks(requestCleanFrame)
        scope.cancel()
        controls?.let { windows.removeView(it) }
        translationView?.let { windows.removeView(it) }
        region?.let { windows.removeView(it) }
        region = null
        display?.release()
        display = null
        reader?.close()
        reader = null
        page?.recycle()
        page = null
        store.activeName.value = null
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
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(2), Color.GREEN) }
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            canvas.drawRect(width - dp(4).toFloat(), height - dp(4).toFloat(), width.toFloat(), height.toFloat(), paint)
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
                    dragging = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - x).roundToInt()
                    val dy = (event.rawY - y).roundToInt()
                    move(dx, dy, resizing)
                    x += dx
                    y += dy
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    saveBox()
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    companion object {
        const val CONSENT = "projection_consent"
        private const val STOP = "stop_projection"
        private const val NEXT = "next_region"
        private const val CHANNEL = "screen_capture"
    }
}
