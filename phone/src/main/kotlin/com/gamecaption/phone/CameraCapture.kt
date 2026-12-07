package com.gamecaption.phone

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

private const val WIDTH = .86f
private const val HEIGHT = .25f
private const val LEFT = (1 - WIDTH) / 2

@Composable
internal fun CameraCapture(engine: CaptionEngine) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val view = remember {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    var top by remember { mutableFloatStateOf(.60f) }
    DisposableEffect(view, lifecycle) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val main = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            view.doOnLayout {
                if (disposed) return@doOnLayout
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val viewport = checkNotNull(view.viewPort)
                    preview.setSurfaceProvider(view.surfaceProvider)
                    analysis.targetRotation = view.display.rotation
                    analysis.setAnalyzer(main) { image ->
                        image.use { engine.offer(Source.CAMERA) { cropCamera(image, top) } }
                    }
                    cameraProvider.bindToLifecycle(
                        lifecycle, CameraSelector.DEFAULT_BACK_CAMERA,
                        UseCaseGroup.Builder().setViewPort(viewport).addUseCase(preview).addUseCase(analysis).build(),
                    )
                } catch (_: Exception) {
                    engine.error.value = "Arka kamera başlatılamadı."
                }
            }
        }, main)
        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(220.dp)) {
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
        AndroidView(factory = { view }, modifier = Modifier.matchParentSize())
        Box(
            Modifier.offset(x = maxWidth * LEFT, y = maxHeight * top)
                .size(maxWidth * WIDTH, maxHeight * HEIGHT)
                .border(2.dp, Color(0xFF64FA87))
                .pointerInput(heightPx) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        top = (top + drag.y / heightPx).coerceIn(0f, 1 - HEIGHT)
                    }
                },
        )
    }
}

private fun cropCamera(image: ImageProxy, top: Float): Bitmap {
    val raw = image.toBitmap()
    val rotation = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
    val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, rotation, false)
    val bounds = RectF(0f, 0f, raw.width.toFloat(), raw.height.toFloat()).also { rotation.mapRect(it) }
    val viewport = RectF(image.cropRect).apply {
        rotation.mapRect(this)
        offset(-bounds.left, -bounds.top)
    }
    val left = (viewport.left + viewport.width() * LEFT).roundToInt().coerceIn(0, upright.width - 1)
    val y = (viewport.top + viewport.height() * top).roundToInt().coerceIn(0, upright.height - 1)
    val width = (viewport.width() * WIDTH).roundToInt().coerceIn(1, upright.width - left)
    val height = (viewport.height() * HEIGHT).roundToInt().coerceIn(1, upright.height - y)
    val result = Bitmap.createBitmap(upright, left, y, width, height)
    if (upright !== result && upright !== raw) upright.recycle()
    if (raw !== result) raw.recycle()
    return result
}
