package ds.meterscanner.ui.scanner

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContract
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import ds.meterscanner.R
import ds.meterscanner.databinding.ActivityScannerBinding
import ds.meterscanner.ui.base.BaseActivity
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber

class ScannerActivity : BaseActivity<ActivityScannerBinding>(ActivityScannerBinding::inflate) {

    override val viewModel: ScannerViewModel by viewModel()

    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null

    override fun onDestroy() {
        // CameraX 1.7 (camera2.pipe) keeps its last repeating request after unbind, and through it
        // Preview -> surfaceProvider -> PreviewView -> this activity. Cut the chain ourselves.
        preview?.surfaceProvider = null
        analysis?.clearAnalyzer()
        cameraProvider?.unbindAll()
        preview = null
        analysis = null
        camera = null
        cameraProvider = null
        super.onDestroy()
    }

    override fun bindView() = with(binding) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        androidx.core.view.WindowCompat.getInsetsController(window,root).isAppearanceLightStatusBars=false
        val bottomPadding=controls.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(controls) { v, insets ->
            v.updatePadding(bottom = bottomPadding + insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }

        cutoutView.onCutoutChanged = { r ->
            val w = previewView.width.toFloat()
            val h = previewView.height.toFloat()
            if (w > 0 && h > 0) viewModel.cutout = RectF(r.left / w, r.top / h, r.right / w, r.bottom / h)
        }

        // the view port is only known after layout
        previewView.doOnLayout { startCamera() }
        setupGestures()

        manualButton.setOnClickListener { setResult(Activity.RESULT_OK, Intent().putExtra("value", "")); finish() }
        torchButton.setOnClickListener {
            val cam = camera ?: return@setOnClickListener
            cam.cameraControl.enableTorch(cam.cameraInfo.torchState.value != TorchState.ON)
        }

        collect(viewModel.status) { s ->
            statusLabel.text = when {
                !s.ready -> getString(R.string.model_loading)
                s.votes == 0 -> getString(R.string.aim_at_digits)
                else -> "${s.text}   ·   ${s.votes}/${s.votesNeeded}"
            }
            cutoutView.highlight = s.votes > 0
        }
        collect(viewModel.result) { result ->
            setResult(Activity.RESULT_OK, ScanContract.toIntent(result))
            finish()
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                bindUseCases(future.get())
            } catch (e: Exception) {
                Timber.e(e, "camera bind failed")
                showSnackbar(e.message ?: getString(R.string.error_unknown))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases(provider: ProcessCameraProvider) = with(binding) {
        // screen is locked to portrait: use the display rotation, not the orientation sensor,
        // otherwise tilting the phone towards the meter flips the analysis frames
        val rotation = previewView.display.rotation
        val ratio43 = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)

        val preview = Preview.Builder()
            .setResolutionSelector(ratio43.build())
            .setTargetRotation(rotation)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(rotation)
            // 1280x960 is plenty: the window is ~85% of the width, the model looks at 128x32
            .setResolutionSelector(
                ratio43.setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
            )
            .build()
            .also { it.setAnalyzer(viewModel.executor, viewModel.analyzer) }

        // shared view port: analysis frames get cropRect == the visible part of the preview
        val group = UseCaseGroup.Builder()
            .setViewPort(checkNotNull(previewView.viewPort) { "no view port" })
            .addUseCase(preview)
            .addUseCase(analysis)
            .build()

        provider.unbindAll()
        val cam = provider.bindToLifecycle(this@ScannerActivity, CameraSelector.DEFAULT_BACK_CAMERA, group)
        torchButton.isEnabled = cam.cameraInfo.hasFlashUnit()
        camera = cam
        cameraProvider = provider
        this@ScannerActivity.preview = preview
        this@ScannerActivity.analysis = analysis
        cam.cameraInfo.torchState.observe(this@ScannerActivity) {
            torchButton.setImageResource(if (it == TorchState.ON) R.drawable.ic_flash_off else R.drawable.ic_flash_on)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() = with(binding) {
        val scale = ScaleGestureDetector(this@ScannerActivity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                val zoom = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                cam.cameraControl.setZoomRatio(zoom * detector.scaleFactor)
                return true
            }
        })
        // the overlay sits on top of the preview, so it receives the touches
        cutoutView.setOnTouchListener { _, event ->
            scale.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && !scale.isInProgress) {
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
            }
            true
        }
    }
}

class ScanContract : ActivityResultContract<Unit, ScanResult?>() {

    override fun createIntent(context: Context, input: Unit) = Intent(context, ScannerActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): ScanResult? {
        if (resultCode != Activity.RESULT_OK || intent == null || !intent.hasExtra(VALUE)) return null
        return ScanResult(intent.getStringExtra(VALUE) ?: return null, intent.getStringExtra(IMAGE), intent.getLongExtra("time", System.currentTimeMillis()))
    }

    companion object {
        private const val VALUE = "value"
        private const val IMAGE = "image"

        fun toIntent(result: ScanResult) = Intent().putExtra(VALUE, result.value).putExtra(IMAGE, result.imagePath).putExtra("time", result.time)
    }
}
