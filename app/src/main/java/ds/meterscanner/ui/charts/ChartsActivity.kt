package ds.meterscanner.ui.charts

import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import ds.meterscanner.R
import ds.meterscanner.databinding.ActivityChartsBinding
import ds.meterscanner.ui.base.BaseActivity
import lecho.lib.hellocharts.gesture.ZoomType
import lecho.lib.hellocharts.listener.ViewportChangeListener
import lecho.lib.hellocharts.model.ColumnChartData
import lecho.lib.hellocharts.model.Viewport
import lecho.lib.hellocharts.util.ChartUtils
import org.koin.androidx.viewmodel.ext.android.viewModel

// TODO separate task: move this screen to Compose and drop hellocharts (+ Jetifier)
class ChartsActivity : BaseActivity<ActivityChartsBinding>(ActivityChartsBinding::inflate) {

    override val viewModel: ChartsViewModel by viewModel()

    private val exportCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.exportCsv(uri)
    }

    override fun bindView() = with(binding) {
        title = getString(R.string.charts)
        columnsChart.isScrollEnabled = false
        columnsChart.isZoomEnabled = false
        linesChart.isScrollEnabled = false
        linesChart.isZoomEnabled = false
        previewChart.setViewportChangeListener(ViewportChangeListener { v ->
            for (chart in listOf(columnsChart, linesChart))
                chart.currentViewport = Viewport(v.left, chart.maximumViewport.top, v.right, chart.maximumViewport.bottom)
        })

        radioGroup.check(
            when (viewModel.mode) {
                StackMode.AS_IS -> R.id.all_button
                StackMode.DAY -> R.id.days_button
                StackMode.WEEK -> R.id.weeks_button
                StackMode.MONTH -> R.id.months_button
                StackMode.YEAR -> R.id.years_button
            }
        )
        radioGroup.setOnCheckedChangeListener { _, id ->
            viewModel.setMode(
                when (id) {
                    R.id.days_button -> StackMode.DAY
                    R.id.weeks_button -> StackMode.WEEK
                    R.id.months_button -> StackMode.MONTH
                    R.id.years_button -> StackMode.YEAR
                    else -> StackMode.AS_IS
                }
            )
        }

        collect(viewModel.progress) { radioGroup.isEnabled = !it }
        collect(viewModel.charts) { charts ->
            val (columns, lines) = charts ?: return@collect
            linesChart.lineChartData = lines
            linesChart.maximumViewport = Viewport(linesChart.maximumViewport.left, 30f, linesChart.maximumViewport.right, -30f)
            columnsChart.columnChartData = columns

            val preview = ColumnChartData(columns)
            preview.columns.flatMap { it.values }.forEach { it.color = ChartUtils.DEFAULT_DARKEN_COLOR }
            preview.axisYLeft = null
            preview.axisXBottom = null
            previewChart.columnChartData = preview
            previewChart.currentViewport = Viewport(columnsChart.maximumViewport).apply { left = right - 20 }
            previewChart.zoomType = ZoomType.HORIZONTAL
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.charts, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(
            when (viewModel.period) {
                Period.ALL -> R.id.action_period_all
                Period.YEAR -> R.id.action_period_year
                Period.LAST_SEASON -> R.id.action_period_season
            }
        ).isChecked = true
        menu.findItem(R.id.action_correction).isChecked = viewModel.positiveCorrection
        menu.findItem(R.id.action_show_temp).isChecked = viewModel.tempVisible
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.isCheckable) item.isChecked = !item.isChecked
        when (item.itemId) {
            R.id.action_correction -> viewModel.toggleCorrection(item.isChecked)
            R.id.action_show_temp -> viewModel.toggleTemperature(item.isChecked)
            R.id.action_period_all -> viewModel.setPeriod(Period.ALL)
            R.id.action_period_year -> viewModel.setPeriod(Period.YEAR)
            R.id.action_period_season -> viewModel.setPeriod(Period.LAST_SEASON)
            R.id.action_export_csv -> exportCsv.launch("meter_data.csv")
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }
}
