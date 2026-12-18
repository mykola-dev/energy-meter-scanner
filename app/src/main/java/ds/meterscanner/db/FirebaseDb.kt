package ds.meterscanner.db

import android.graphics.Bitmap
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageReference
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.db.model.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class FirebaseDb(
    private val auth: Authenticator,
    private val database: FirebaseDatabase,
    private val storage: FirebaseStorage,
    private val prefs: Prefs,
) {

    private val uid: String get() = checkNotNull(auth.currentUser) { "not logged in" }.uid

    private val storageRef: StorageReference get() = storage.getReference(IMAGES).child(uid)
    private val snapshotsRef: DatabaseReference get() = database.getReference(USERS).child(uid).child(SNAPSHOTS)

    /** live list of all snapshots ordered by time */
    fun snapshots(): Flow<List<Snapshot>> =
        snapshotsRef.orderByChild(TIMESTAMP).valueFlow()
            .map { data -> data.children.mapNotNull { it.getValue(Snapshot::class.java) } }
            .flowOn(Dispatchers.Default)

    suspend fun getAllSnapshots(startDate: Long): List<Snapshot> =
        snapshotsRef.orderByChild(TIMESTAMP).startAt(startDate.toDouble()).single()
            .children.mapNotNull { it.getValue(Snapshot::class.java) }

    suspend fun getSnapshotById(id: String): Snapshot =
        checkNotNull(snapshotsRef.child(id).single().getValue(Snapshot::class.java)) { "snapshot $id not found" }

    suspend fun getLatestSnapshot(): Snapshot? =
        snapshotsRef.orderByChild(TIMESTAMP).limitToLast(1).single()
            .children.firstNotNullOfOrNull { it.getValue(Snapshot::class.java) }

    fun saveSnapshot(s: Snapshot) {
        val id = s.id ?: checkNotNull(snapshotsRef.push().key).also { s.id = it }
        snapshotsRef.child(id).setValue(s)
    }

    fun deleteSnapshots(data: List<Snapshot>) {
        val children = data.mapNotNull { it.id }.associateWith { null }
        data.forEach { storageRef.child(it.timestamp.toString()).delete() }
        snapshotsRef.updateChildren(children)
    }

    fun keepSynced(keep: Boolean) = snapshotsRef.keepSynced(keep)

    /** uploads a JPEG, returns the download url or null on failure */
    suspend fun uploadImage(bitmap: Bitmap, name: String): String? = try {
        val bytes = withContext(Dispatchers.Default) {
            ByteArrayOutputStream().use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, prefs.jpegQuality, it)
                it.toByteArray()
            }
        }
        val ref = storageRef.child(name)
        ref.putBytes(bytes).await()
        ref.downloadUrl.await().toString()
    } catch (e: Exception) {
        timber.log.Timber.w(e, "image upload failed")
        null
    }

    companion object {
        const val USERS = "users"
        const val SNAPSHOTS = "snapshots"
        const val IMAGES = "images"
        const val TIMESTAMP = "timestamp"
    }
}

private fun Query.valueFlow(): Flow<DataSnapshot> = callbackFlow {
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            trySend(snapshot)
        }

        override fun onCancelled(error: DatabaseError) {
            close(error.toException())
        }
    }
    addValueEventListener(listener)
    awaitClose { removeEventListener(listener) }
}

private suspend fun Query.single(): DataSnapshot = suspendCancellableCoroutine { cont ->
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) = cont.resume(snapshot)
        override fun onCancelled(error: DatabaseError) = cont.resumeWithException(error.toException())
    }
    addListenerForSingleValueEvent(listener)
    cont.invokeOnCancellation { removeEventListener(listener) }
}
