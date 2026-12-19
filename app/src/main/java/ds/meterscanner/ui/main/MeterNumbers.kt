package ds.meterscanner.ui.main

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.round

private val numbers = ThreadLocal.withInitial { mutableMapOf<Locale, NumberFormat>() }

// Round only the final display value, never the readings or interval allocations.
private fun Double.displayValue(unit: String): Double =
    if ((unit == "м³" || unit == "m³") && isFinite())
        toBigDecimal().setScale(0, RoundingMode.HALF_UP).toDouble()
    else this

fun Double.fmt(unit: String = ""): String {
    val locale = Locale.getDefault()
    return numbers.get()!!.getOrPut(locale) {
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }
    }.format(displayValue(unit))
}

fun Double.signed(unit: String): String {
    val n = displayValue(unit)
    return (if (n > 0) "+" else "") + n.fmt()
}

internal fun Double.dailyText(unit: String): String =
    if (unit == "м³" || unit == "m³") fmt(unit) else (round(this * 100) / 100).fmt()

internal fun Double.registerText(unit: String): String {
    val n = displayValue(unit)
    return if (n % 1 == 0.0) n.toLong().toString().padStart(5, '0') else n.fmt()
}
