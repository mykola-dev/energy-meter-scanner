package ds.meterscanner.ui.main

import android.app.Application
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.google.firebase.auth.FirebaseAuth
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.db.model.Snapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MeterPhotoTest {
    @Test fun demoRetainsFrameUntilLogout() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val prefs = Prefs(app)
        prefs.select("photo-test",true)
        prefs.saveImages = true
        val vm = MainViewModel(app, Authenticator(FirebaseAuth.getInstance()),prefs)
        val session = Session("demo","Demo",true)
        val crop = File.createTempFile("testcrop",".jpg",app.cacheDir)
        val frame = Bitmap.createBitmap(360,100,Bitmap.Config.ARGB_8888)
        crop.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG,90,it) }
        frame.recycle()
        vm.openDemo()
        try {
            val stamp=System.currentTimeMillis()
            vm.change(session,null,Snapshot(12345.0,timestamp=stamp),crop.path)
            crop.delete()
            val log=vm.log(session).first()
            val row=log.entries.single { it.timestamp==stamp }
            val copy=vm.photo(session,log,row) as File
            assertTrue(copy.isFile)
            val result=app.imageLoader.execute(ImageRequest.Builder(app).data(copy).build())
            assertTrue(result is SuccessResult)
            vm.change(session,row,row.copy(value=12346.0))
            assertEquals(copy,vm.photo(session,log,row))
            vm.logout(session)
            assertFalse(copy.exists())
        } finally {
            crop.delete()
            vm.logout(session)
        }
    }
}
