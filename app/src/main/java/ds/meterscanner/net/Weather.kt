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

class WeatherRepository(private val api: WeatherApi) {
    suspend fun temperature(city: String): Int? = withTimeoutOrNull(5000) {
        try { api.getWeather(city).main.temp.roundToInt() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }
}
