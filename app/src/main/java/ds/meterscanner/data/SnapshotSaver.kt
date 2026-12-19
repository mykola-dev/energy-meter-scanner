package ds.meterscanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import androidx.work.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.gson.Gson
import ds.meterscanner.db.*
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.net.WeatherRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.tasks.await
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File

data class Pending(val before: Snapshot?, val after: Snapshot?, val city: String? = null,
                   val photo: Boolean = false, val error: String? = null, val committed: Boolean = false) {
    val key get() = requireNotNull((before ?: after)?.id)
}

class Outbox(context: Context, private val uid: String) {
    private val dir = File(context.noBackupFilesDir,"pending/$uid")
    private val manager = WorkManager.getInstance(context)
    private val gson = Gson()
    fun photo(id: String) = File(dir,"$id.jpg")
    private fun record(id: String) = AtomicFile(File(dir,"$id.json"))
    fun list() = dir.listFiles().orEmpty().filter { it.extension == "json" }.map { load(it.nameWithoutExtension) }
    fun load(id: String): Pending = gson.fromJson(String(record(id).readFully()),Pending::class.java)

    fun enqueue(item: Pending, path: String?, quality: Int) {
        dir.mkdirs()
        check(!record(item.key).baseFile.exists())
        if (item.photo) {
            val bitmap = requireNotNull(BitmapFactory.decodeFile(path))
            try {
                photo(item.key).outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG,quality.coerceIn(0,100),it))
                    it.fd.sync()
                }
            } finally { bitmap.recycle() }
        }
        write(item)
        schedule(item.key)
    }

    fun write(item: Pending) {
        val file = record(item.key)
        val stream = file.startWrite()
        try {
            stream.write(gson.toJson(item).toByteArray())
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        signal()
    }

    fun schedule(id: String, retry: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SendReading>()
            .setInputData(workDataOf("uid" to uid, "key" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniqueWork("reading/$uid/$id",if (retry) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    fun remove(id: String) {
        record(id).delete()
        photo(id).delete()
        signal()
    }
    companion object {
        val revisions = MutableStateFlow(0L)
        private fun signal() { revisions.value = System.nanoTime() }
    }
}

class SendReading(context: Context, args: WorkerParameters) : CoroutineWorker(context,args), KoinComponent {
    private val weather: WeatherRepository by inject()
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val uid = inputData.getString("uid")!!
        val key = inputData.getString("key")!!
        fun owner() = FirebaseAuth.getInstance().currentUser?.uid == uid
        if (!owner()) return@withContext Result.success()
        val queue = Outbox(applicationContext,uid)
        var op = try { queue.load(key) } catch (_: java.io.FileNotFoundException) { return@withContext Result.success() }
        val ref = readings(uid).child(key)
        try {
            if (!op.committed) {
                ref.change(op.before,op.after)
                op = op.copy(committed = true,error = null)
                queue.write(op)
            }
            if (!owner()) return@withContext Result.success()
            val saved = op.after
            val storage = FirebaseStorage.getInstance()
            if (saved == null) {
                op.before?.image?.takeIf { it.isNotBlank() }?.let { url ->
                    val target = runCatching { storage.getReferenceFromUrl(url) }.getOrNull()
                    if (target != null && target.parent == storage.reference.child("images/$uid") &&
                        readings(uid).get().await().children.none { it.child("image").value == url } && owner()) {
                        try { target.delete().await() }
                        catch (e: com.google.firebase.storage.StorageException) {
                            if (e.errorCode != com.google.firebase.storage.StorageException.ERROR_OBJECT_NOT_FOUND) throw e
                        }
                    }
                }
            } else if (op.photo || op.city != null) {
                val temperature = if (System.currentTimeMillis()-saved.timestamp in 0L..600000L)
                    op.city?.let { weather.temperature(it) } else null
                val image = if (op.photo && owner()) {
                    val file = storage.reference.child("images/$uid/$key")
                    file.putBytes(queue.photo(key).readBytes()).await()
                    file.downloadUrl.await().toString()
                } else null
                if (!owner()) return@withContext Result.success()
                val latest = ref.get().await().getValue(Snapshot::class.java) ?: throw Conflict()
                if (latest.timestamp != saved.timestamp || latest.value != saved.value) throw Conflict()
                ref.change(latest,latest.copy(image = latest.image ?: image,
                    outsideTemp = latest.outsideTemp ?: temperature))
            }
            queue.remove(key)
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val conflict = e is Conflict
            queue.write(op.copy(error = if (conflict) "conflict" else "sync"))
            if (conflict || runAttemptCount >= 3) Result.failure() else Result.retry()
        }
    }
}
