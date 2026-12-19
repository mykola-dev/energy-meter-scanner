package ds.meterscanner.db

import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.database.FirebaseDatabase
import ds.meterscanner.db.model.Snapshot
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID
import ds.meterscanner.data.Outbox
import ds.meterscanner.data.Pending

class TransactionTest {
    @Test fun pendingSurvivesReopen() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val uid=UUID.randomUUID().toString()
        val row=Snapshot(0.0,-2,0,null,1234,"test")
        val op=Pending(null,row,"Kyiv")
        val box=Outbox(app,uid)
        try {
            box.write(op)
            assertEquals(op,Outbox(app,uid).list().single())
            assertTrue(Outbox(app,uid+"-other").list().isEmpty())
            box.write(op.copy(committed=true))
            assertTrue(Outbox(app,uid).load("test").committed)
        } finally {
            box.remove("test")
        }
    }

    @Test fun localEmulator() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("localDb")=="true")
        val db=FirebaseDatabase.getInstance("https://demo-meter-local.firebaseio.com")
        db.useEmulator("127.0.0.1",19091)
        val id=UUID.randomUUID().toString()
        val ref=db.getReference("test").child(id)
        runBlocking {
            withTimeout(15000) {
                val a=Snapshot(12.5,0,50,null,1000000,id)
                ref.change(null,a)
                ref.change(null,a)
                assertEquals(a,ref.get().await().getValue(Snapshot::class.java))
                ref.child("unknownField").setValue(7).await()
                val b=a.copy(timestamp=2000000)
                ref.change(a,b)
                assertEquals(7L,ref.child("unknownField").get().await().value)
                assertTrue(runCatching { ref.change(a,null) }.exceptionOrNull() is Conflict)
                assertEquals(b,ref.get().await().getValue(Snapshot::class.java))
                ref.change(b,null)
                ref.change(b,null)
                assertFalse(ref.get().await().exists())
            }
        }
    }
}
