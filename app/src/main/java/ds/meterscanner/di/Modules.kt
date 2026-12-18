package ds.meterscanner.di

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.storage.FirebaseStorage
import ds.meterscanner.BuildConfig
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.data.SnapshotSaver
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.net.WeatherApi
import ds.meterscanner.net.WeatherRepository
import ds.meterscanner.ui.auth.AuthViewModel
import ds.meterscanner.ui.charts.ChartsViewModel
import ds.meterscanner.ui.details.DetailsViewModel
import ds.meterscanner.ui.history.HistoryViewModel
import ds.meterscanner.ui.main.MainViewModel
import ds.meterscanner.ui.scanner.ScannerViewModel
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory


val appModule = module {
    // firebase
    single { FirebaseAuth.getInstance() }
    single { FirebaseDatabase.getInstance() }
    single { FirebaseStorage.getInstance() }
    single { Authenticator(get()) }
    single { FirebaseDb(get(), get(), get(), get()) }

    single { Prefs(androidContext()) }
    single { SnapshotSaver(get(), get(), get()) }

    // network
    single {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.newBuilder().addQueryParameter("APPID", BuildConfig.WEATHER_APPID).build()
                chain.proceed(chain.request().newBuilder().url(url).build())
            }
            .apply {
                if (BuildConfig.DEBUG)
                    addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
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
    single { WeatherRepository(get(), get()) }

    // screens
    viewModelOf(::MainViewModel)
    viewModelOf(::AuthViewModel)
    viewModelOf(::HistoryViewModel)
    viewModelOf(::ChartsViewModel)
    viewModelOf(::ScannerViewModel)
    viewModel { params -> DetailsViewModel(params.getOrNull(), get(), get(), get(), get()) }
}
