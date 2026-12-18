package ds.meterscanner

import android.app.Application
import com.google.firebase.database.FirebaseDatabase
import ds.meterscanner.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import timber.log.Timber

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())

        // must happen before any other database usage
        FirebaseDatabase.getInstance().setPersistenceEnabled(true)

        startKoin {
            androidContext(this@App)
            modules(appModule)
        }
    }
}
