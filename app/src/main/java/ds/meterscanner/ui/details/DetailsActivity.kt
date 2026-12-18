package ds.meterscanner.ui.details

import android.content.Context
import android.content.Intent
import coil3.load
import ds.meterscanner.databinding.ActivityDetailsBinding
import ds.meterscanner.ui.base.BaseActivity
import ds.meterscanner.ui.common.pickDateTime
import ds.meterscanner.util.formatTimeDate
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf

class DetailsActivity : BaseActivity<ActivityDetailsBinding>(ActivityDetailsBinding::inflate) {

    override val viewModel: DetailsViewModel by viewModel { parametersOf(intent.getStringExtra(EXTRA_ID)) }

    override fun bindView() = with(binding) {
        title = viewModel.title
        dateField.keyListener = null
        dateField.setOnClickListener { pickDate() }
        datePickButton.setOnClickListener { pickDate() }
        saveButton.setOnClickListener {
            viewModel.onSave(
                valueField.text.toString(),
                outsideTempField.text.toString(),
                boilerTempField.text.toString(),
            )
        }

        var filled = false
        collect(viewModel.state) { s ->
            // fill editable fields once, after that the views own the text
            if (s.loaded && !filled) {
                filled = true
                valueField.setText(s.value)
                outsideTempField.setText(s.outsideTemp)
                boilerTempField.setText(s.boilerTemp)
                if (!s.imageUrl.isNullOrEmpty()) imageView.load(s.imageUrl)
            }
            dateField.setText(formatTimeDate(s.timestamp))
            valueLayout.error = s.valueError
            saveButton.isEnabled = s.loaded
        }
    }

    private fun pickDate() = pickDateTime(viewModel.state.value.timestamp, viewModel::onDatePicked)

    companion object {
        private const val EXTRA_ID = "snapshotId"

        fun intent(context: Context, snapshotId: String?) =
            Intent(context, DetailsActivity::class.java).putExtra(EXTRA_ID, snapshotId)
    }
}
