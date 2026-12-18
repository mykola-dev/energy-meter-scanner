package ds.meterscanner.data

import android.graphics.BitmapFactory
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.net.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/**
 * Saves scanned readings in the background (weather, image upload, db write).
 * App-scoped, so leaving the screen doesn't cancel a save in progress.
 */
class SnapshotSaver(
    private val db: FirebaseDb,
    private val prefs: Prefs,
    private val weather: WeatherRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** [timestamp] is the moment of the scan, the save itself may happen later */
    fun save(value: Int, imagePath: String?, timestamp: Long): Job = scope.launch {
        try {
            val s = Snapshot(value = value.toDouble(), boilerTemp = prefs.boilerTemp)
            s.timestamp = timestamp
            if (prefs.saveTemperature) s.outsideTemp = weather.outsideTemperature()
            if (prefs.saveImages && imagePath != null) {
                val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(imagePath) }
                if (bitmap != null) s.image = db.uploadImage(bitmap, s.timestamp.toString())
            }
            db.saveSnapshot(s)
        } catch (e: Exception) {
            Timber.e(e, "snapshot save failed")
        } finally {
            discard(imagePath)
        }
    }

    fun discard(imagePath: String?) {
        imagePath?.let { File(it).delete() }
    }
}
