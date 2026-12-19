package ds.meterscanner.ui.main

import org.junit.Assert.assertEquals
import org.junit.Test

class MeterNumbersTest {
    @Test fun cubicMetresRoundOnceForDisplay() {
        assertEquals("284", 284.234.fmt("м³"))
        assertEquals("9", 9.17.dailyText("м³"))
        assertEquals("3", 2.5.dailyText("m³"))
        assertEquals("-3", (-2.5).signed("м³"))
        assertEquals("0", (-0.3).signed("м³"))
        assertEquals("0", 0.3.signed("м³"))
        assertEquals("+1", 0.6.signed("м³"))
        assertEquals("00013", 12.5.registerText("м³"))
        assertEquals("1", listOf(0.4,0.4).sum().fmt("м³"))
    }

    @Test fun unrelatedUnitsKeepPrecision() {
        assertEquals(1.234.fmt(), 1.234.fmt("kWh"))
        assertEquals(1.23.fmt(), 1.234.dailyText("kWh"))
    }
}
