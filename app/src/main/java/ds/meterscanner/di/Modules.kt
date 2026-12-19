package ds.meterscanner.di

import com.google.firebase.auth.FirebaseAuth
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.net.WeatherApi
import ds.meterscanner.net.WeatherRepository
import ds.meterscanner.ui.main.MainViewModel
import ds.meterscanner.ui.scanner.ScannerViewModel
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory


val appModule = module {
    // firebase
    single { FirebaseAuth.getInstance() }
    single { Authenticator(get()) }

    single { Prefs(androidContext()) }

    // network
    single {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.newBuilder().addQueryParameter("APPID", ds.meterscanner.BuildConfig.WEATHER_APPID).build()
                chain.proceed(chain.request().newBuilder().url(url).build())
            }
            .build()
    }
    single {
        Retrofit.Builder()
            .baseUrl("https://api.openweathermap.org/data/2.5/")
            .client(get())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(WeatherApi::class.java)
    }
    single { WeatherRepository(get()) }

    // screens
    viewModelOf(::MainViewModel)
    viewModelOf(::ScannerViewModel)
}
