package ds.meterscanner.net

import ds.meterscanner.data.Prefs
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.http.GET
import retrofit2.http.Query
import timber.log.Timber
import kotlin.math.roundToInt

interface WeatherApi {
    @GET("weather?units=metric")
    suspend fun getWeather(@Query("q") city: String): CurrentWeather
}

data class CurrentWeather(val main: Main) {
    data class Main(val temp: Double)
}

class WeatherRepository(private val api: WeatherApi, private val prefs: Prefs) {

    /** fresh outside temperature, falls back to the last known one */
    suspend fun outsideTemperature(): Int {
        val fresh = withTimeoutOrNull(5_000) {
            try {
                api.getWeather(prefs.city).main.temp.toFloat()
            } catch (e: Exception) {
                Timber.w(e, "weather fetch failed")
                null
            }
        }
        if (fresh != null) prefs.currentTemperature = fresh
        return prefs.currentTemperature.roundToInt()
    }
}
