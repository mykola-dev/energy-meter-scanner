package ds.meterscanner.ui.scanner

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.scanner.FrameVoter
import ds.meterscanner.scanner.MeterRecognizer
import ds.meterscanner.scanner.PlayServicesEnvironment
import ds.meterscanner.ui.base.BaseViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

data class ScanStatus(
    val ready: Boolean = false,
    val text: String = "",
    val confidence: Float = 0f,
    val votes: Int = 0,
    val votesNeeded: Int = 0,
    val millis: Long = 0,
)

data class ScanResult(val value: String, val imagePath: String?, val time: Long)

class ScannerViewModel(
    context: Application,
    authenticator: Authenticator,
    private val prefs: Prefs,
) : BaseViewModel(context, authenticator) {

    // one thread owns the model and runs the analyzer: LiteRT objects are thread confined
    private val executorService = Executors.newSingleThreadExecutor { Thread(it, "meter-recognizer") }
    val executor: Executor get() = executorService
    private val modelScope = CoroutineScope(SupervisorJob() + executorService.asCoroutineDispatcher())

    private var recognizer: MeterRecognizer? = null
    private val voter = FrameVoter(prefs.scanVotes.coerceAtLeast(1), prefs.minConfidence / 100f)
    @Volatile private var done = false

    /** meter window as fractions of the PreviewView, set by the activity after layout */
    @Volatile var cutout: RectF? = null

    private val _status = MutableStateFlow(ScanStatus(votesNeeded = prefs.scanVotes))
    val status: StateFlow<ScanStatus> = _status.asStateFlow()

    private val _result = Channel<ScanResult>(Channel.CONFLATED)
    val result: Flow<ScanResult> = _result.receiveAsFlow()

    init {
        modelScope.launch {
            try {
                recognizer = MeterRecognizer(context, PlayServicesEnvironment.get(context))
                _status.value = _status.value.copy(ready = true)
            } catch (e: Exception) {
                Timber.e(e, "model init failed")
                snackbar(getString(R.string.model_error, e.message.orEmpty()))
            }
        }
    }

    val analyzer = ImageAnalysis.Analyzer { image ->
        image.use {
            try {
                process(it, cutout ?: return@Analyzer)
            } catch (e: Exception) {
                Timber.w(e, "frame failed")
            }
        }
    }

    /**
     * [cutout] is in fractions (0..1) of the PreviewView. The camera is bound with the PreviewView's
     * ViewPort, so image.cropRect is exactly the visible part of the frame; the window maps proportionally.
     */
    private fun process(image: ImageProxy, cutout: RectF) {
        val recognizer = recognizer ?: return
        if (done) return
        val start = SystemClock.elapsedRealtime()

        // buffer -> upright (as displayed) coordinates
        val rotation = image.imageInfo.rotationDegrees.toFloat()
        val toUpright = Matrix().apply { postRotate(rotation) }
        val bounds = RectF(0f, 0f, image.width.toFloat(), image.height.toFloat()).also { toUpright.mapRect(it) }
        toUpright.postTranslate(-bounds.left, -bounds.top)

        val visible = RectF(image.cropRect).also { toUpright.mapRect(it) }
        val window = RectF(
            visible.left + cutout.left * visible.width(),
            visible.top + cutout.top * visible.height(),
            visible.left + cutout.right * visible.width(),
            visible.top + cutout.bottom * visible.height(),
        )
        Matrix().also { toUpright.invert(it) }.mapRect(window) // back to buffer coordinates

        val rect = Rect(window.left.toInt(), window.top.toInt(), window.right.toInt(), window.bottom.toInt())
        if (!rect.intersect(0, 0, image.width, image.height) || rect.width() < 16 || rect.height() < 4) return

        val frame = image.toBitmap()
        val crop = Bitmap.createBitmap(
            frame, rect.left, rect.top, rect.width(), rect.height(), Matrix().apply { postRotate(rotation) }, true
        )
        if (crop !== frame) frame.recycle()

        val reading = recognizer.recognize(crop)
        val accepted = voter.offer(reading, crop)
        _status.value = _status.value.copy(
            text = reading.text,
            confidence = reading.confidence,
            votes = voter.streak,
            millis = SystemClock.elapsedRealtime() - start,
        )

        if (accepted != null) {
            done = true
            val capturedAt = System.currentTimeMillis()
            val (text, bestCrop) = accepted
            val file = File(context.cacheDir, "scan_${System.currentTimeMillis()}.jpg")
            val path = try {
                file.outputStream().use { bestCrop.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                file.path
            } catch (e: Exception) {
                Timber.w(e, "crop save failed")
                null
            }
            _result.trySend(ScanResult(text, path, capturedAt))
        }
    }

    override fun onCleared() {
        modelScope.launch {
            // late frames still queued on the executor must not touch a closed model
            recognizer?.close()
            recognizer = null
        }.invokeOnCompletion {
            modelScope.cancel()
            executorService.shutdown()
        }
    }
}
