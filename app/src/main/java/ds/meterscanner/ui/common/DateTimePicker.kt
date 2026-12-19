package ds.meterscanner.ui.common

import androidx.fragment.app.FragmentActivity
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.util.Calendar
import java.util.TimeZone

/** material date picker followed by a time picker, result in local time millis */
fun FragmentActivity.pickDateTime(initial: Long, zone: java.time.ZoneId, onPicked: (Long) -> Unit) {
    val local = Calendar.getInstance(TimeZone.getTimeZone(zone)).apply { timeInMillis = initial }

    // MaterialDatePicker works with UTC midnight
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }

    val datePicker = MaterialDatePicker.Builder.datePicker()
        .setSelection(utc.timeInMillis)
        .build()

    datePicker.addOnPositiveButtonClickListener { selection ->
        val picked = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = selection }
        val timePicker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(local.get(Calendar.HOUR_OF_DAY))
            .setMinute(local.get(Calendar.MINUTE))
            .build()
        timePicker.addOnPositiveButtonClickListener {
            val result = Calendar.getInstance(TimeZone.getTimeZone(zone)).apply {
                clear()
                set(
                    picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH),
                    timePicker.hour, timePicker.minute,
                )
            }
            onPicked(result.timeInMillis)
        }
        timePicker.show(supportFragmentManager, "time")
    }
    datePicker.show(supportFragmentManager, "date")
}
