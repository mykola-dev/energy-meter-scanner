package ds.meterscanner.scanner

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Executors

/**
 * Checks that on-device preprocessing matches the PIL pipeline used in training.
 *
 * The dataset is private and not in the repo. Push the test split first:
 *   adb push testset /data/local/tmp/ && adb shell run-as ds.meterscanner.ml cp -r /data/local/tmp/testset files/
 * where testset/ holds the jpgs and labels.csv (file,label) - see ml/ for how it is made.
 * Skipped when the folder is missing.
 */
@RunWith(AndroidJUnit4::class)
class MeterRecognizerTest {

    @Test
    fun readsTestSplit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "testset")
        val labels = File(dir, "labels.csv")
        assumeTrue("no test set at $dir", labels.exists())

        val samples = labels.readLines().drop(1).filter { it.isNotBlank() }.map { it.split(',').let { p -> p[0] to p[1] } }
        val executor = Executors.newSingleThreadExecutor()
        val (correct, millis) = runBlocking(executor.asCoroutineDispatcher()) {
            val env = PlayServicesEnvironment.get(context)
            withContext(executor.asCoroutineDispatcher()) {
                MeterRecognizer(context, env).use { recognizer ->
                    var ok = 0
                    val start = System.nanoTime()
                    for ((file, label) in samples) {
                        val bitmap = checkNotNull(BitmapFactory.decodeFile(File(dir, file).path)) { file }
                        val r = recognizer.recognize(bitmap)
                        if (r.text == label) ok++
                        else Log.w(TAG, "MISS $file label=$label read=${r.text} conf=${"%.2f".format(r.confidence)}")
                    }
                    ok to (System.nanoTime() - start) / 1_000_000 / samples.size
                }
            }
        }
        executor.shutdown()

        val accuracy = correct.toFloat() / samples.size
        Log.i(TAG, "accuracy $correct/${samples.size} = $accuracy, $millis ms per image")
        // python on the same split: 80/80
        assertTrue("accuracy $accuracy", accuracy >= 0.95f)
    }

    private companion object {
        const val TAG = "MeterRecognizerTest"
    }
}
