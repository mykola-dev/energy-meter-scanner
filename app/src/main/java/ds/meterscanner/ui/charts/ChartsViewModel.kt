package ds.meterscanner.ui.charts

import android.app.Application
import android.net.Uri
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.ui.base.BaseViewModel
import ds.meterscanner.util.MathTools
import ds.meterscanner.util.getColorTemp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import lecho.lib.hellocharts.formatter.SimpleColumnChartValueFormatter
import lecho.lib.hellocharts.model.Axis
import lecho.lib.hellocharts.model.AxisValue
import lecho.lib.hellocharts.model.Column
import lecho.lib.hellocharts.model.ColumnChartData
import lecho.lib.hellocharts.model.Line
import lecho.lib.hellocharts.model.LineChartData
import lecho.lib.hellocharts.model.PointValue
import lecho.lib.hellocharts.model.SubcolumnValue
import lecho.lib.hellocharts.util.ChartUtils
import java.util.Calendar

enum class StackMode { AS_IS, DAY, WEEK, MONTH, YEAR }

enum class Period { ALL, YEAR, LAST_SEASON }

data class SnapshotData(
    var value: Double = 0.0,
    var delta: Double = 0.0,
    var offset: Double = 0.0,
    var timestamp: Long = 0,
    var temperature: Int? = null,
    var colorId: Int = 0,
) {
    fun valueWithOffset() = value + offset
}

class ChartsViewModel(
    context: Application,
    authenticator: Authenticator,
    private val db: FirebaseDb,
    private val prefs: Prefs,
) : BaseViewModel(context, authenticator) {

    private val _charts = MutableStateFlow<Pair<ColumnChartData, LineChartData>?>(null)
    val charts: StateFlow<Pair<ColumnChartData, LineChartData>?> = _charts.asStateFlow()

    var mode = StackMode.MONTH
        private set
    var period = Period.LAST_SEASON
        private set
    var tempVisible = true
        private set
    var positiveCorrection = true
        private set

    private var data: List<SnapshotData> = emptyList()
    private var updateJob: Job? = null

    // the chart math is single threaded, one calendar is enough
    private val calendar: Calendar = Calendar.getInstance().apply { firstDayOfWeek = Calendar.MONDAY }

    init {
        update()
    }

    fun setMode(newMode: StackMode) {
        if (newMode != mode) {
            mode = newMode
            update()
        }
    }

    fun setPeriod(newPeriod: Period) {
        period = newPeriod
        update()
    }

    fun toggleCorrection(enabled: Boolean) {
        positiveCorrection = enabled
        update()
    }

    fun toggleTemperature(enabled: Boolean) {
        tempVisible = enabled
        update()
    }

    fun exportCsv(uri: Uri) = launchSafe {
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { w ->
                data.forEach {
                    w.write(listOf(DateFormat.format("dd-MM-yyyy", it.timestamp), it.value, it.valueWithOffset(), it.delta, it.temperature, it.offset).joinToString(";"))
                    w.newLine()
                }
            }
        }
        snackbar(getString(R.string.file_saved))
    }

    private fun update() {
        updateJob?.cancel()
        updateJob = launchSafe {
            val snapshots = db.getAllSnapshots(periodStart(period))
            val result = withContext(Dispatchers.Default) {
                val prepared = prepareSnapshotData(snapshots)
                val stacked = if (mode == StackMode.AS_IS || prepared.isEmpty()) prepared else stackData(prepared)
                stacked to prepareChartData(stacked)
            }
            data = result.first
            if (result.first.isEmpty()) snackbar(getString(R.string.empty_data))
            else _charts.value = result.second
        }
    }

    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private fun prepareChartData(data: List<SnapshotData>): Pair<ColumnChartData, LineChartData> {
        val columns = mutableListOf<Column>()
        val lines = mutableListOf<Line>()
        val axisValues = mutableListOf<AxisValue>()
        val formatter = SimpleColumnChartValueFormatter(1)

        data.forEachIndexed { i, d ->
            val value = SubcolumnValue(d.delta.toFloat()).setColor(color(d.colorId))
            columns += Column(listOf(value)).setHasLabelsOnlyForSelected(true).setFormatter(formatter)
            axisValues += AxisValue(i.toFloat()).setLabel(formatDate(d.timestamp))

            if (tempVisible) {
                val temp = d.temperature ?: 0
                val line = Line(listOf(PointValue(i.toFloat(), temp.toFloat())))
                if (d.temperature == null) line.pointRadius = 0
                else {
                    line.pointColor = color(getColorTemp(temp))
                    line.setHasLabels(true)
                }
                lines += line
            }
        }

        val columnData = ColumnChartData(columns)
        columnData.axisXBottom = Axis()
            .setName(getString(R.string.date))
            .setValues(axisValues)
            .setMaxLabelChars(axisValues.firstOrNull()?.labelAsChars?.size?.minus(1) ?: 4)
            .setHasTiltedLabels(true)
        columnData.axisYLeft = Axis().setHasLines(true).setName(getString(R.string.consumption))

        val lineData = LineChartData(lines)
        lineData.axisYLeft = Axis.generateAxisFromRange(-50f, 50f, 5f).setHasLines(true).setName(getString(R.string.t_label))
        lineData.isValueLabelBackgroundEnabled = false
        lineData.setValueLabelsTextColor(ChartUtils.DEFAULT_DARKEN_COLOR)
        return columnData to lineData
    }

    private fun stackData(snapshotData: List<SnapshotData>): List<SnapshotData> {
        val firstStart = truncDate(snapshotData.first().timestamp, mode)
        val lastStart = truncDate(snapshotData.last().timestamp, mode)

        val periods = generateSequence(firstStart) { nextStackStart(it) }.takeWhile { it <= lastStart }.toList()
        val stacked = mutableListOf<SnapshotData>()

        var cursor = 0
        for ((i, time) in periods.withIndex()) {
            val item = SnapshotData(timestamp = time, colorId = R.color.colorAccent)
            val closingTime = nextStackStart(time)
            val temps = mutableListOf<Int>()
            while (cursor < snapshotData.size && snapshotData[cursor].timestamp < closingTime) {
                snapshotData[cursor].temperature?.let { temps += it }
                cursor++
            }

            val (d, next) = if (cursor < snapshotData.size) snapshotData[cursor - 1] to snapshotData[cursor]
            else stacked[i - 1] to snapshotData[cursor - 1]

            val closingValue = MathTools.findY(
                d.timestamp.toDouble(), d.valueWithOffset(),
                next.timestamp.toDouble(), next.valueWithOffset(),
                closingTime.toDouble(),
            )
            item.value = closingValue
            item.temperature = if (temps.isNotEmpty()) temps.average().toInt() else null
            item.delta = closingValue - if (i == 0) snapshotData[0].value else stacked[i - 1].value
            if (item.delta < 0) item.colorId = R.color.disabled
            stacked += item
        }
        return stacked
    }

    private fun prepareSnapshotData(snapshots: List<Snapshot>): List<SnapshotData> {
        val result = mutableListOf<SnapshotData>()
        for ((i, snapshot) in snapshots.withIndex()) {
            val d = SnapshotData(snapshot.value, 0.0, 0.0, snapshot.timestamp, snapshot.outsideTemp, R.color.colorAccent)
            if (i > 0) {
                val prev = result[i - 1]
                d.offset = prev.offset
                var delta = snapshot.value - prev.value
                if (delta + prefs.correctionThreshold < 0) {
                    d.colorId = R.color.disabled
                    if (i < snapshots.size - 1 && positiveCorrection) {
                        val next = snapshots[i + 1]
                        delta = MathTools.findY(
                            prev.timestamp.toDouble(), prev.delta,
                            next.timestamp.toDouble(), next.value - snapshot.value,
                            snapshot.timestamp.toDouble(),
                        )
                        d.offset += prev.value - snapshot.value + delta
                    }
                }
                d.delta = delta
            }
            result += d
        }
        return result
    }

    private fun periodStart(period: Period): Long {
        calendar.timeInMillis = System.currentTimeMillis()
        return when (period) {
            Period.YEAR -> {
                calendar.add(Calendar.YEAR, -1)
                calendar.timeInMillis
            }
            Period.LAST_SEASON -> {
                calendar.timeInMillis = truncDate(calendar.timeInMillis, StackMode.MONTH)
                calendar.set(Calendar.MONTH, Calendar.SEPTEMBER)
                if (calendar.timeInMillis > System.currentTimeMillis()) calendar.add(Calendar.YEAR, -1)
                calendar.timeInMillis
            }
            Period.ALL -> 0
        }
    }

    private fun truncDate(timestamp: Long, mode: StackMode): Long {
        calendar.timeInMillis = timestamp
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        when (mode) {
            StackMode.WEEK -> calendar.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            StackMode.MONTH -> calendar.set(Calendar.DAY_OF_MONTH, 1)
            StackMode.YEAR -> calendar.set(Calendar.DAY_OF_YEAR, 1)
            else -> Unit
        }
        return calendar.timeInMillis
    }

    private fun nextStackStart(timestamp: Long): Long {
        calendar.timeInMillis = timestamp
        calendar.add(
            when (mode) {
                StackMode.DAY -> Calendar.DAY_OF_YEAR
                StackMode.WEEK -> Calendar.WEEK_OF_YEAR
                StackMode.MONTH -> Calendar.MONTH
                StackMode.YEAR -> Calendar.YEAR
                StackMode.AS_IS -> error("wrong stack type")
            }, 1
        )
        return calendar.timeInMillis
    }

    private fun formatDate(timestamp: Long): String = DateFormat.format(
        when (mode) {
            StackMode.AS_IS, StackMode.DAY -> "dd-MM-yy"
            StackMode.WEEK, StackMode.MONTH -> "M/yy"
            StackMode.YEAR -> "yyyy"
        }, timestamp
    ).toString()
}
