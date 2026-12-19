package ds.meterscanner.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import ds.meterscanner.BuildConfig
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.*
import ds.meterscanner.db.*
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.domain.analytics.millis
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*
import java.util.UUID
import java.io.File

data class Session(val uid: String, val email: String, val demo: Boolean = false)
data class Log(val entries: List<Snapshot>, val pending: List<Pending> = emptyList(),
               val loading: Boolean = false, val error: Boolean = false)

class MainViewModel(app: Application, val auth: Authenticator, val prefs: Prefs) : AndroidViewModel(app) {
    private val demo = MutableStateFlow(false)
    val session = combine(auth.user,demo) { user, test ->
        if (test) Session("demo","Demo",true)
        else user?.let { Session(it.uid,it.email.orEmpty()) }
    }.onEach { if (it!=null) prefs.select(it.uid,it.demo) }
    private val samples = MutableStateFlow<List<Snapshot>>(emptyList())
    private val demoFrames = mutableMapOf<String, File>()

    private fun clearDemo() {
        demoFrames.values.forEach { it.delete() }
        demoFrames.clear()
        samples.value = emptyList()
    }

    override fun onCleared() { clearDemo() }

    suspend fun openDemo() {
        clearDemo()
        samples.value = withContext(Dispatchers.Default) {
        var value = 3500.0
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        (4000 downTo 0).filter { it < 17 || it%9 == 0 }.map { n ->
            val date = today.minusDays(n.toLong())
            val temp = (7-14*kotlin.math.cos(date.dayOfYear/58.0)).toInt()
            value += if (n == 5) -200.0 else (if (n < 17) 1.0 else 9.0)*(2+(21-temp)/4+n%3)
            Snapshot(value,temp,50,null,date.millis(zone),"demo$n")
        }.filterNot { it.id in setOf("demo10","demo11") }
        }
        demo.value = true
    }

    fun logout(s: Session) {
        if (s.demo) {
            demo.value = false
            clearDemo()
        } else auth.signOut()
    }

    fun photo(s: Session, log: Log, row: Snapshot): Any? {
        val id = row.id ?: return null
        if (s.demo) return demoFrames[id]
        if (log.pending.any { it.key == id && it.photo }) return queue(s).photo(id)
        return row.image?.trim()?.takeIf { it.startsWith("https://") }
    }

    fun queue(s: Session) = Outbox(getApplication(),s.uid)
    fun log(s: Session): Flow<Log> {
        if (s.demo) return samples.map { rows -> Log(rows.sortedBy { it.timestamp }) }.flowOn(Dispatchers.Default)
        val box = queue(s)
        val pending = Outbox.revisions.map { box.list() }.onStart {
            box.list().filter { it.error == null }.forEach { box.schedule(it.key) }
        }
        val remote = snapshots(s.uid).map { Log(it) }.catch { emit(Log(emptyList(),error=true)) }
        return combine(remote,pending) { data,ops ->
            val merged = data.entries.associateBy { it.id }.toMutableMap()
            for (op in ops) {
                if (op.after == null) merged.remove(op.key)
                else if (!op.committed || op.key !in merged) merged[op.key] = op.after
            }
            data.copy(entries = merged.values.sortedBy { it.timestamp },pending = ops)
        }.flowOn(Dispatchers.IO)
    }

    suspend fun change(s: Session, old: Snapshot?, next: Snapshot?, image: String? = null, weather: Boolean = false) {
        val id = old?.id ?: if (s.demo) UUID.randomUUID().toString() else readings(s.uid).push().key!!
        val saved = next?.copy(id = id)
        if (s.demo) {
            // The editor releases its crop when it closes. Keep a session-owned copy.
            if (saved != null && image != null && prefs.saveImages) {
                val copy = File.createTempFile("demo_", ".jpg", getApplication<Application>().cacheDir)
                withContext(Dispatchers.IO) { File(image).copyTo(copy, overwrite = true) }
                if (demo.value) demoFrames[id] = copy else copy.delete()
            }
            if (saved == null) demoFrames.remove(id)?.delete()
            samples.update { list -> (list.filterNot { it.id == id } + listOfNotNull(saved)) }
            return
        }
        check(auth.currentUser?.uid == s.uid)
        val city = prefs.city.takeIf { weather && prefs.saveTemperature && saved?.outsideTemp == null && BuildConfig.WEATHER_APPID.isNotBlank() }
        withContext(Dispatchers.IO) {
            queue(s).enqueue(Pending(old,saved,city,image != null && prefs.saveImages),image,prefs.jpegQuality)
        }
    }
}
