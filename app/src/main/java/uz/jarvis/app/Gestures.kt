package uz.jarvis.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.view.PreviewView
import kotlin.math.hypot
import androidx.camera.lifecycle.ProcessCameraProvider
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.util.concurrent.Executors

class Gestures(private val host: ComponentActivity, private val onGesture: (String) -> Unit, private val onFail: (String) -> Unit,
               private val onHand: (Float, Float, Boolean, Int, Int) -> Unit) {
    @Volatile var view: PreviewView? = null
    private var provider: ProcessCameraProvider? = null
    private var recognizer: GestureRecognizer? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var last = ""
    private var count = 0
    private var quietUntil = 0L
    private var nextAt = 0L
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        val future = ProcessCameraProvider.getInstance(host)
        future.addListener({
            if (running) try {
                if (recognizer == null) recognizer = GestureRecognizer.createFromOptions(host,
                    GestureRecognizer.GestureRecognizerOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
                        .setRunningMode(RunningMode.IMAGE).build())
                val analysis = ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(worker) { frame -> analyze(frame) }
                val p = future.get()
                p.unbindAll()
                val uses = mutableListOf<UseCase>(analysis)
                view?.let { v -> uses.add(Preview.Builder().build().also { it.setSurfaceProvider(v.surfaceProvider) }) }
                p.bindToLifecycle(host, CameraSelector.DEFAULT_FRONT_CAMERA, *uses.toTypedArray())
                provider = p
            } catch (e: Exception) { running = false; onFail("Kamera ishlamadi: ${e.message}") }
        }, host.mainExecutor)
    }

    fun stop() { running = false; provider?.unbindAll() }

    private fun analyze(frame: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (!running || now < nextAt) return
            val ar = view != null
            nextAt = now + if (ar) 70 else 200
            val src = frame.toBitmap()
            val turn = Matrix().apply { postRotate(frame.imageInfo.rotationDegrees.toFloat()) }
            val image = Bitmap.createBitmap(src, 0, 0, src.width, src.height, turn, true)
            val result = recognizer?.recognize(BitmapImageBuilder(image).build()) ?: return
            if (ar) {
                val p = result.landmarks().firstOrNull()
                val w = image.width; val h = image.height
                var x = -1f; var y = -1f; var pinch = false
                if (p != null) {
                    fun d(a: Int, b: Int) = hypot((p[a].x() - p[b].x()) * w, (p[a].y() - p[b].y()) * h)
                    x = (p[4].x() + p[8].x()) / 2; y = (p[4].y() + p[8].y()) / 2
                    pinch = d(4, 8) < 0.35f * d(0, 9)
                }
                host.runOnUiThread { if (running) onHand(x, y, pinch, w, h) }
            }
            val top = result.gestures().firstOrNull()?.firstOrNull()
            val name = if (top != null && top.score() > 0.6f) top.categoryName() else "None"
            count = if (name == last) count + 1 else 1
            last = name
            if (name != "None" && count == (if (ar) 8 else 3) && now > quietUntil) {
                quietUntil = now + 2000
                host.runOnUiThread { if (running) onGesture(name) }
            }
        } catch (e: Exception) {
        } finally { frame.close() }
    }
}
