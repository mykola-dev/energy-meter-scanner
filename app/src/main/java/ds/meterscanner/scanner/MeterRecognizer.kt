package ds.meterscanner.scanner

import android.content.Context
import android.graphics.Bitmap
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.google.android.gms.litert.LiteRt
import com.google.android.gms.litert.client.LiteRtInitializationOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** what the model read on one frame */
data class Reading(val text: String, val confidence: Float)

/**
 * CRNN + CTC digit reader trained in ml/train.py.
 * Input: grayscale 1x32x128, 0..1, the crop stretched (no aspect keeping) exactly like PIL resize in training.
 * Output: softmax [1, 32, 11], class 0 = CTC blank, class k = digit k-1.
 *
 * Not thread safe: create, use and close on one thread.
 */
class MeterRecognizer(context: Context, environment: Environment) : AutoCloseable {

    // tiny model (~0.5M params, ~1 ms): CPU only, GPU would cost more in transfers than it saves
    private val model = CompiledModel.create(context.assets, MODEL, CompiledModel.Options(Accelerator.CPU), environment)
    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val input = FloatArray(W * H)

    init {
        try {
            inputs += model.createInputBuffers()
            outputs += model.createOutputBuffers()
            run(input) // warm-up
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /** [crop] is the upright meter window, any size and config except HARDWARE */
    fun recognize(crop: Bitmap): Reading {
        preprocess(crop)
        return decode(run(input))
    }

    private fun run(data: FloatArray): FloatArray {
        inputs[0].writeFloat(data)
        model.run(inputs, outputs)
        return outputs[0].readFloat()
    }

    /**
     * Exact port of training preprocessing: PIL `convert("L")` then `resize((128, 32), BILINEAR)`.
     * PIL's bilinear widens the triangle filter by the scale factor when downscaling (area-like),
     * and rounds to 8 bit after each pass; Android's bilinear does neither and costs ~1% accuracy.
     */
    private fun preprocess(crop: Bitmap) {
        val w = crop.width
        val h = crop.height
        val argb = IntArray(w * h).also { crop.getPixels(it, 0, w, 0, 0, w, h) }
        val gray = IntArray(w * h) { i ->
            val p = argb[i]
            ((p shr 16 and 0xFF) * 19595 + (p shr 8 and 0xFF) * 38470 + (p and 0xFF) * 7471 + 0x8000) shr 16
        }

        // horizontal pass: w x h -> W x h
        val horizontal = IntArray(W * h)
        val (xBounds, xWeights) = pilBilinearCoeffs(w, W)
        for (y in 0 until h) for (x in 0 until W) {
            var acc = 0.0
            val start = xBounds[x * 2]
            for (k in 0 until xBounds[x * 2 + 1]) acc += gray[y * w + start + k] * xWeights[x][k]
            horizontal[y * W + x] = clip8(acc)
        }

        // vertical pass: W x h -> W x H
        val (yBounds, yWeights) = pilBilinearCoeffs(h, H)
        for (y in 0 until H) for (x in 0 until W) {
            var acc = 0.0
            val start = yBounds[y * 2]
            for (k in 0 until yBounds[y * 2 + 1]) acc += horizontal[(start + k) * W + x] * yWeights[y][k]
            input[y * W + x] = clip8(acc) / 255f
        }
    }

    private fun clip8(v: Double): Int = (v + 0.5).toInt().coerceIn(0, 255)

    /** PIL ImagingResample precompute_coeffs for the bilinear (triangle) filter */
    private fun pilBilinearCoeffs(inSize: Int, outSize: Int): Pair<IntArray, Array<DoubleArray>> {
        val scale = inSize.toDouble() / outSize
        val filterScale = maxOf(scale, 1.0)
        val support = 1.0 * filterScale
        val bounds = IntArray(outSize * 2)
        val weights = Array(outSize) { x ->
            val center = (x + 0.5) * scale
            val xmin = maxOf((center - support + 0.5).toInt(), 0)
            val xmax = minOf((center + support + 0.5).toInt(), inSize) - xmin
            val ww = DoubleArray(xmax) { k ->
                val t = (k + xmin - center + 0.5) / filterScale
                if (t > -1.0 && t < 1.0) 1.0 - kotlin.math.abs(t) else 0.0
            }
            val total = ww.sum()
            if (total != 0.0) for (k in ww.indices) ww[k] /= total
            bounds[x * 2] = xmin
            bounds[x * 2 + 1] = xmax
            ww
        }
        return bounds to weights
    }

    /** greedy CTC: argmax per step, merge repeats, drop blanks; confidence = weakest digit */
    private fun decode(probs: FloatArray): Reading {
        val text = StringBuilder()
        var minConf = 1f
        var prev = BLANK
        var runMax = 0f
        for (t in 0 until STEPS) {
            var best = 0
            var bestP = probs[t * CLASSES]
            for (c in 1 until CLASSES) {
                val p = probs[t * CLASSES + c]
                if (p > bestP) {
                    best = c
                    bestP = p
                }
            }
            if (best != prev) {
                if (prev != BLANK) minConf = minOf(minConf, runMax)
                if (best != BLANK) text.append('0' + (best - 1))
                runMax = bestP
            } else {
                runMax = maxOf(runMax, bestP)
            }
            prev = best
        }
        if (prev != BLANK) minConf = minOf(minConf, runMax)
        return Reading(text.toString(), if (text.isEmpty()) 0f else minConf)
    }

    override fun close() {
        (inputs + outputs).forEach { it.close() }
        model.close()
    }

    companion object {
        const val MODEL = "meter_reader.tflite"
        const val W = 128
        const val H = 32
        const val STEPS = 32
        const val CLASSES = 11
        const val BLANK = 0
        /** aspect of the training crops (Anyline cutouts), used for the on-screen frame */
        const val CROP_ASPECT = 3.6f
    }
}

/** LiteRT runtime from Google Play services, one per process */
object PlayServicesEnvironment {
    private val mutex = Mutex()
    private var environment: Environment? = null

    suspend fun get(context: Context): Environment = mutex.withLock {
        environment ?: LiteRt.initialize(
            context.applicationContext,
            LiteRtInitializationOptions.builder().build(), // CPU only, no GPU module needed
        ).await().also { environment = it }
    }
}
