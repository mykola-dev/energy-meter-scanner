package ds.meterscanner.domain.analytics

import java.time.*
import java.time.temporal.TemporalAdjusters

enum class Step { READING, DAY, WEEK, MONTH, SEASON, YEAR }
enum class ChartMetric(val key: Int) {
    CONSUMPTION(0), METER(2);

    fun value(row: Bucket): Double? = when (this) {
        CONSUMPTION -> row.amount
        METER -> row.sources.last().reading.value
    }

    companion object {
        // Retire key 1 (daily rate) without reinterpreting existing meter charts.
        fun restored(key: Int) = if (key == METER.key) METER else CONSUMPTION
    }
}

enum class Range { SEASON, YEAR, ALL, CUSTOM }

data class Reading(val id: String, val time: Long, val value: Double, val temperature: Int? = null)
data class Point(
    val reading: Reading, val raw: Double?, val delta: Double?, val offset: Double,
    val provisional: Boolean = false, val conflict: Boolean = false
) {
    val adjusted get() = reading.value + offset
    val corrected get() = raw != null && raw != delta
}

data class Bucket(
    val start: Long, val end: Long, val amount: Double?, val covered: Long,
    val temperature: Double?, val sources: List<Point>, val split: Boolean,
    val corrected: Boolean, val provisional: Boolean, val closing: Double?,
    val incomplete: Boolean, val gap: Boolean = false,
    val cutStart: Boolean = false, val cutEnd: Boolean = false,
    val longestSplitMs: Long = 0,
    val sampleCount: Int = 1,
    val parts: List<Allocation> = emptyList()
) {
    val interpolatedOnly get() = sampleCount == 0 && split && amount != null
    val daily get() = amount?.takeIf { covered > 0 }?.times(86_400_000.0 / covered)
}

data class Allocation(val start:Long, val end:Long, val amount:Double, val estimated:Boolean)

fun Long.local(zone: ZoneId): LocalDateTime = Instant.ofEpochMilli(this).atZone(zone).toLocalDateTime()
fun LocalDate.millis(zone: ZoneId) = atStartOfDay(zone).toInstant().toEpochMilli()
private fun LocalDate.seasonStart() = LocalDate.of(if (monthValue < 9) year - 1 else year, 9, 1)

fun Range.start(now: Long, zone: ZoneId): Long {
    val date = Instant.ofEpochMilli(now).atZone(zone)
    return when (this) {
        Range.SEASON -> date.toLocalDate().seasonStart().millis(zone)
        Range.YEAR -> date.minusYears(1).toInstant().toEpochMilli()
        else -> Long.MIN_VALUE
    }
}

private const val WEEK = 7L * 86400000
private const val MAX_ESTIMATE = 30L * 86400000

/** Infer whole runs of reversals only from the two original bracketing rates. */
fun prepare(readings: List<Reading>, correction: Boolean, now: Long): List<Point> {
    val rows = readings.filter { it.time <= now }.sortedWith(compareBy(Reading::time, Reading::id))
    val conflicts = rows.groupingBy { it.time }.eachCount()
    val result = ArrayList<Point>(rows.size)
    var offset = 0.0
    var i = 0
    fun duration(k: Int) = rows[k].time - rows[k-1].time
    fun change(k: Int) = rows[k].value - rows[k-1].value
    fun valid(k: Int) = k in 1 until rows.size && conflicts[rows[k].time] == 1 && conflicts[rows[k-1].time] == 1
    while (i < rows.size) {
        val row = rows[i]
        if (!valid(i)) {
            offset = 0.0
            result += Point(row, null, null, offset, conflict = conflicts.getValue(row.time) > 1)
            i++
        } else if (!correction || change(i) >= 0) {
            result += Point(row, change(i), change(i), offset)
            i++
        } else {
            val from = i
            while (valid(i) && change(i) < 0) i++
            val edges = listOf(from-1, i).filter(::valid)
            val rate = if (edges.isEmpty() || rows[i-1].time - rows[from-1].time > MAX_ESTIMATE) null
                else edges.sumOf(::change) / edges.sumOf(::duration)
            for (k in from until i) {
                val estimate = rate?.times(duration(k))
                offset += (estimate ?: 0.0) - change(k)
                result += Point(rows[k], change(k), estimate, offset, rate != null && edges.size == 1)
            }
        }
    }
    return result
}

private fun slope(p: Double, q: Double, a: Double, b: Double): Double =
    if (p == 0.0 || q == 0.0) 0.0 else 3*(a+b) / ((2*b+a)/p + (b+2*a)/q)

/** Cumulative volume within a single interval, evaluated before calendar clipping. */
internal class Curve(points: List<Point>, i: Int) {
    private val start = points[i-1].reading.time
    private val end = points[i].reading.time
    private val h = (end - start).toDouble()
    private val volume = requireNotNull(points[i].delta)
    private var left = 0.0
    private var right = 0.0

    init {
        if (h > WEEK && i >= 2 && i < points.lastIndex && (i-1..i+1).all {
                !points[it].corrected && (points[it].raw ?: -1.0) >= 0
            }) {
            val prev = (start - points[i-2].reading.time).toDouble()
            val next = (points[i+1].reading.time - end).toDouble()
            left = h*slope(points[i-1].raw!!/prev, volume/h, prev, h) - volume
            right = h*slope(volume/h, points[i+1].raw!!/next, h, next) - volume
        }
    }

    fun at(time: Long): Double {
        if (time <= start) return 0.0
        if (time >= end) return volume
        val z = (time-start)/h
        val linear = volume*z
        val value = linear + z*(1-z)*((1-z)*left - z*right)
        return if (value.isFinite()) value else linear
    }
}

private fun LocalDate.floor(step: Step): LocalDate = when (step) {
    Step.WEEK -> with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    Step.MONTH -> withDayOfMonth(1)
    Step.SEASON -> seasonStart()
    Step.YEAR -> withDayOfYear(1)
    else -> this
}
private fun LocalDate.next(step: Step): LocalDate = when (step) {
    Step.WEEK -> plusWeeks(1)
    Step.MONTH -> plusMonths(1)
    Step.SEASON, Step.YEAR -> plusYears(1)
    else -> plusDays(1)
}

fun buckets(points: List<Point>, step: Step, zone: ZoneId, from: Long = Long.MIN_VALUE,
            until: Long = Long.MAX_VALUE): List<Bucket> {
    if (points.isEmpty() || until <= from) return emptyList()
    if (step == Step.READING) return points.mapIndexedNotNull { i, p ->
        val t = p.reading.time
        if (t !in from until until) return@mapIndexedNotNull null
        val prev = points.getOrNull(i-1)
        Bucket(t, t, p.delta, if (prev == null || p.delta == null) 0 else t-prev.reading.time,
            p.reading.temperature?.toDouble(), listOfNotNull(prev,p), false, p.corrected,
            p.provisional, p.adjusted, p.delta == null, prev != null && p.delta == null)
    }
    val low = maxOf(from, points.first().reading.time)
    val high = minOf(until, points.last().reading.time)
    if (low >= high) return emptyList()
    var date = low.local(zone).toLocalDate().floor(step)
    val out = mutableListOf<Bucket>()
    var i = 1
    var tempIndex = 0
    var curveIndex = -1
    var curve: Curve? = null
    while (date.millis(zone) < high) {
        val start = date.millis(zone)
        date = date.next(step)
        val end = date.millis(zone)
        val a = maxOf(start,low)
        val b = minOf(end,high)
        if (b <= a) continue
        var amount = 0.0
        var covered = 0L
        var longestSplitMs = 0L
        val parts = mutableListOf<Allocation>()
        var corrected = false
        var pending = false
        var closing: Double? = null
        while (i < points.size && points[i].reading.time <= a) i++
        val first = i-1
        var last = first
        while (i < points.size && points[i-1].reading.time < b) {
            val p = points[i]
            val prev = points[i-1]
            val l = maxOf(a,prev.reading.time)
            val r = minOf(b,p.reading.time)
            last = i
            if (r > l && p.corrected) corrected = true
            if (r > l && p.delta != null) {
                if (curveIndex != i) {
                    curve = Curve(points,i)
                    curveIndex = i
                }
                val v = curve!!.at(r)
                val part = v - curve.at(l)
                amount += part
                if (step != Step.DAY) parts += Allocation(l,r,part,p.corrected || l>prev.reading.time || r<p.reading.time)
                covered += r-l
                if (l > prev.reading.time || r < p.reading.time) {
                    longestSplitMs = maxOf(longestSplitMs, p.reading.time - prev.reading.time)
                }
                pending = pending || p.provisional
                if (r == b) closing = prev.adjusted + v
            }
            if (p.reading.time >= b) break
            i++
        }
        var sampleCount = 0
        var sum = 0.0
        var count = 0
        while (tempIndex < points.size && points[tempIndex].reading.time < minOf(end,until)) {
            val sample = points[tempIndex++].reading
            if (sample.time >= a) {
                sampleCount++
                sample.temperature?.let { sum += it; count++ }
            }
        }
        out += Bucket(start,end,amount.takeIf { covered > 0 },covered,
            if (count == 0) null else sum/count, points.subList(first,last+1),
            longestSplitMs>0,corrected,pending,closing,covered < end-start,covered < b-a,
            points[first].reading.time<a,points[last].reading.time>b,longestSplitMs,sampleCount,parts)
    }
    return out
}
