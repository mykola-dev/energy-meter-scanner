package ds.meterscanner.util

import android.text.format.DateFormat
import androidx.annotation.ColorRes
import ds.meterscanner.R

private const val TIME_DATE_FORMAT = "HH:mm dd.MM.yyyy"

fun formatTimeDate(millis: Long): String = DateFormat.format(TIME_DATE_FORMAT, millis).toString()

object MathTools {
    /** y at [x] on the line through (x1, y1) and (x2, y2) */
    fun findY(x1: Double, y1: Double, x2: Double, y2: Double, x: Double): Double {
        val k = (y2 - y1) / (x2 - x1)
        val b = y1 - x1 * k
        return x * k + b
    }
}

@ColorRes
fun getColorTemp(temp: Int): Int = when {
    temp > 10 -> R.color.temperature_warm
    temp > 0 -> R.color.temperature_norm
    temp > -10 -> R.color.temperature_cold
    temp > -20 -> R.color.temperature_frost
    else -> R.color.temperature_extreme
}
