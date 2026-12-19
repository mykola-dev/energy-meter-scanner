package ds.meterscanner.domain.analytics

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import kotlin.random.Random

class SeriesTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private val day = 86400000L
    private val base = LocalDate.of(2025,4,1).millis(zone)
    private fun series(vararg values: Int, days: List<Int> = values.indices.toList(), start: Long = base) =
        prepare(values.mapIndexed { i,v -> Reading("$i",start+days[i]*day,v.toDouble()) },true,Long.MAX_VALUE)

    @Test fun correction() {
        assertEquals(listOf(1000.0,1010.0,1022.0,1036.0),series(1000,1010,910,924).map { it.adjusted })
        assertEquals(6.0,series(1000,1010,910,924,days=listOf(0,2,3,5))[2].delta!!,1e-8)
        assertEquals(1048.0,series(1000,1010,810,610,624).last().adjusted,1e-8)
        val tail = series(1000,1010,810).last()
        assertTrue(tail.provisional)
        assertEquals(10.0,tail.delta!!,1e-8)
        assertNull(series(100,99).last().delta)
        assertNull(series(100,105,104,108,days=listOf(0,1,33,34))[2].delta)
    }

    @Test fun onlyPeriodsWithoutReadingsAreHatched() {
        val start=LocalDate.of(2026,1,15).millis(zone)
        val p=series(100,115,132,145,155,170,days=listOf(0,14,32,44,110,125),start=start)
        val months=buckets(p,Step.MONTH,zone)
        assertTrue(months.all { it.split })
        assertEquals(listOf(2,2,0,0,2),months.map { it.sampleCount })
        assertEquals(listOf(false,false,true,true,false),months.map { it.interpolatedOnly })
        months.forEach { assertEquals(it.amount!!,it.parts.sumOf { part -> part.amount },1e-8) }
        val corrected=buckets(series(100,110,10,20),Step.MONTH,zone).single()
        assertTrue(corrected.corrected)
        assertFalse(corrected.interpolatedOnly)
        val days=buckets(series(10,20,days=listOf(0,2),start=base+day/2),Step.DAY,zone)
        assertEquals(listOf(false,true,false),days.map { it.interpolatedOnly })
    }

    @Test fun missingDays() {
        val points = series(1000,1030,days=listOf(0,3),start=base+day/2)
        assertEquals(listOf(5.0,10.0,10.0,5.0),buckets(points,Step.DAY,zone).map { it.amount })
        assertEquals(listOf(10.0,10.0),buckets(points,Step.DAY,zone,base+day,base+3*day).map { it.amount })
        assertTrue(buckets(points,Step.DAY,zone,base+4*day).isEmpty())
        assertEquals(30.0,buckets(points,Step.MONTH,zone).single().amount!!,1e-8)
        assertTrue(buckets(points.take(1),Step.YEAR,zone).isEmpty())
    }

    @Test fun weekAcrossNewYear() {
        val p = series(0,70,days=listOf(0,7),start=LocalDate.of(2024,12,30).millis(zone))
        assertEquals(70.0,buckets(p,Step.WEEK,zone).single().amount!!,1e-8)
        assertEquals(listOf(20.0,50.0),buckets(p,Step.YEAR,zone).map { it.amount })
        assertEquals(listOf(20.0,50.0),buckets(p,Step.MONTH,zone).map { it.amount })
    }

    @Test fun daylightSaving() {
        val start = LocalDate.of(2024,3,31).millis(zone)
        val p = prepare(listOf(Reading("a",start,0.0,0),Reading("b",start+47*3600000,47.0)),true,Long.MAX_VALUE)
        val b = buckets(p,Step.DAY,zone)
        assertEquals(listOf(23.0,24.0),b.map { it.amount })
        assertEquals(0.0,b.first().temperature!!,1e-8)
        assertNull(b.last().temperature)
    }

    @Test fun smooth() {
        val p = series(0,0,90,180,days=listOf(0,10,20,30))
        assertEquals(33.75,Curve(p,2).at(base+15*day),1e-8)
        val days = buckets(p,Step.DAY,zone)
        assertEquals(90.0,days.slice(10..19).sumOf { it.amount!! },1e-8)
    }

    @Test fun unknownVolumeIsNotZero() {
        val p = series(100,110,20,24,days=listOf(0,1,40,41))
        val annual = buckets(p,Step.YEAR,zone).single()
        assertTrue(annual.gap)
        assertEquals(14.0,annual.amount!!,1e-8)
        assertNull(buckets(p,Step.DAY,zone)[10].amount)
        val clipped = buckets(p,Step.DAY,zone,base+day/2,base+day).single()
        assertTrue(clipped.cutStart)
        assertFalse(clipped.cutEnd)
        assertFalse(clipped.gap)
    }

    @Test fun invariants() {
        val random = Random(15)
        repeat(50) {
            var t = base
            val p = prepare(List(50) { i ->
                t += random.nextLong(1000,40*day)
                Reading("$i",t,random.nextDouble(1.0,500.0))
            },true,Long.MAX_VALUE)
            val total = p.sumOf { it.delta ?: 0.0 }
            for (step in Step.entries) {
                val data = buckets(p,step,zone)
                assertTrue(data.all { (it.amount ?: 0.0) >= -1e-9 })
                assertEquals(total,data.sumOf { it.amount ?: 0.0 },1e-8)
            }
        }
    }

    @Test fun conflictsAndRaw() {
        val p = series(100,90,80,70,60,days=listOf(0,1,1,2,3))
        assertTrue(p[1].conflict && p[2].conflict)
        assertNull(p[3].delta)
        val raw = prepare(p.map { it.reading },false,base + 3*day)
        assertEquals(-10.0,raw.last().delta!!,1e-8)
    }

    @Test fun retiredRateShowsTotalsAndMeterShowsActualDigits() {
        val p = series(1000,1010,910,924)
        val row = buckets(p,Step.READING,zone)[2]
        assertEquals(ChartMetric.CONSUMPTION,ChartMetric.restored(1))
        assertEquals(12.0,ChartMetric.restored(1).value(row)!!,1e-8)
        assertEquals(910.0,ChartMetric.restored(2).value(row)!!,1e-8)
        assertEquals(1022.0,row.closing!!,1e-8)
    }

    @Test fun mayDisplaysVolumeAndKeepsRateSeparate() {
        val may = LocalDate.of(2026,5,1).millis(zone)
        val p = series(1000,1063,1198,1279,days=listOf(0,7,22,31),start=may)
        val month = buckets(p,Step.MONTH,zone).single()
        assertFalse(month.incomplete)
        assertEquals(279.0,ChartMetric.restored(1).value(month)!!,1e-8)
        assertEquals(9.0,month.daily!!,1e-8)
        val weeks = buckets(p,Step.WEEK,zone)
        assertEquals(63.0,weeks[1].amount!!,1e-8)
        assertEquals(month.amount!!,weeks.sumOf { it.amount!! },1e-8)
        assertEquals(month.amount!!,buckets(p,Step.DAY,zone).sumOf { it.amount!! },1e-8)
        val cut = buckets(p,Step.MONTH,zone,may,may+10*day).single()
        assertTrue(cut.incomplete)
        assertEquals(90.0,cut.amount!!,1e-8)
    }

    @Test fun longGapIsMarkedWithoutProjectingBeyondTheLastReading() {
        val may = LocalDate.of(2026,5,1).millis(zone)
        val points = series(500,530,750,days=listOf(0,9,229),start=may)
        val months = buckets(points,Step.MONTH,zone)
        assertEquals(220*day,months.first().longestSplitMs)
        assertTrue(months.first().split)
        assertEquals(52.0,months.first().amount!!,1e-8)
        assertEquals(250.0,months.sumOf { it.amount!! },1e-8)
        assertTrue(months.last().incomplete)
        assertTrue(months.last().start < points.last().reading.time)
    }

    @Test fun seasonsSplitAtLocalSeptemberBoundary() {
        val september = LocalDate.of(2025,9,1).millis(zone)
        val p = series(100,120,150,days=listOf(0,2,5),start=september-day)
        val seasons = buckets(p,Step.SEASON,zone)
        assertEquals(2,seasons.size)
        assertEquals(10.0,seasons.first().amount!!,1e-8)
        assertEquals(40.0,seasons.last().amount!!,1e-8)
        assertEquals(september,seasons.first().end)
        assertEquals(september,seasons.last().start)
        assertEquals(september,Range.SEASON.start(september+day,zone))
        assertEquals(seasons.first().start,Range.SEASON.start(september-1,zone))
    }
}
