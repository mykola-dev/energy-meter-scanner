package ds.meterscanner.domain.analytics

import com.google.gson.JsonParser
import java.io.File
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class HistoryTest {
    @Test fun localHistory() {
        val file=File("../ml/data/snapshots.json")
        assumeTrue(file.isFile)
        val rows=file.reader().use { reader ->
            JsonParser.parseReader(reader).asJsonObject.entrySet().mapIndexed { i,entry ->
                val row=entry.value.asJsonObject
                Reading(i.toString(),row["timestamp"].asLong,row["value"].asDouble)
            }
        }
        val zone=ZoneId.of("Europe/Kyiv")
        val points=prepare(rows,true,Long.MAX_VALUE)
        assertEquals(rows.size,points.size)
        val sum=points.sumOf { it.delta ?: 0.0 }
        for(step in Step.entries) {
            val data=buckets(points,step,zone)
            assertEquals(sum,data.sumOf { it.amount ?: 0.0 },1e-7)
            assertTrue(data.all { (it.amount ?: 0.0)>=-1e-9 })
            println("$step · ${data.size} buckets")
        }
    }
}
