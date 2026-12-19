package ds.meterscanner.db

import com.google.firebase.database.*
import ds.meterscanner.db.model.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

fun readings(uid: String) = FirebaseDatabase.getInstance().getReference("users").child(uid).child("snapshots")

fun snapshots(uid: String): Flow<List<Snapshot>> = callbackFlow {
    val ref = readings(uid)
    val query = ref.orderByChild("timestamp")
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) { trySend(snapshot) }
        override fun onCancelled(error: DatabaseError) { close(error.toException()) }
    }
    ref.keepSynced(true)
    query.addValueEventListener(listener)
    awaitClose {
        query.removeEventListener(listener)
        ref.keepSynced(false)
    }
}.map { data ->
    data.children.map { child ->
        require(child.hasChild("timestamp") && child.hasChild("value")) { "Incomplete record · ${child.key}" }
        checkNotNull(child.getValue(Snapshot::class.java)).apply {
            id = child.key
            require(value.isFinite() && timestamp >= 0)
        }
    }
}.flowOn(Dispatchers.Default)

class Conflict : Exception()

// The first transaction callback can see a cold (empty) cache. Return unchanged
// data for that attempt so the server gets a chance to provide the current row.
suspend fun DatabaseReference.change(before: Snapshot?, after: Snapshot?) = suspendCoroutine<Unit> { cont ->
    runTransaction(object : Transaction.Handler {
        override fun doTransaction(data: MutableData): Transaction.Result {
            val current = data.getValue(Snapshot::class.java)?.apply { id = key }
            if (current == after) return Transaction.success(data)
            if (current == null && before != null) return Transaction.success(data)
            if (current != before) return Transaction.abort()
            if (after == null) data.value = null else {
                data.child("id").value = key
                data.child("value").value = after.value
                data.child("timestamp").value = after.timestamp
                data.child("date").value = after.date
                data.child("boilerTemp").value = after.boilerTemp
                data.child("outsideTemp").value = after.outsideTemp
                data.child("image").value = after.image
            }
            return Transaction.success(data)
        }

        override fun onComplete(error: DatabaseError?, committed: Boolean, result: DataSnapshot?) {
            when {
                error != null -> cont.resumeWithException(error.toException())
                !committed || (after != null && result?.exists() != true) -> cont.resumeWithException(Conflict())
                else -> cont.resume(Unit)
            }
        }
    }, false)
}
