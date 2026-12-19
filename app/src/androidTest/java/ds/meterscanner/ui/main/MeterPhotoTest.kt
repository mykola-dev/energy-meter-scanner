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
import ds.meterscanner.ui.scanner.ScanResult
import ds.meterscanner.ui.main.MainViewModel.Outcome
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
            val scan=ScanResult("02345",crop.path,stamp)
            val before=vm.log(session).first()
            vm.submitScan(session,scan,before)
            vm.submitScan(session,scan,before)
            val result=kotlinx.coroutines.withTimeout(5000) {
                vm.scanState.first { it != null && it.outcome != Outcome.SAVING }!!
            }
            assertEquals(Outcome.SAVED,result.outcome)
            vm.acknowledge(result)
            assertFalse(crop.exists())
            val log=vm.log(session).first()
            val row=log.entries.single { it.timestamp==stamp }
            assertEquals(2345.0,row.value,0.0)
            assertEquals(Outcome.DUPLICATE,vm.saveScan(session,scan,log))
            assertEquals(Outcome.FAILED,vm.saveScan(session,ScanResult("01234",null,stamp-1),log))
            assertEquals(log.entries,vm.log(session).first().entries)
            val copy=vm.photo(session,log,row) as File
            assertTrue(copy.isFile)
            val decoded=app.imageLoader.execute(ImageRequest.Builder(app).data(copy).build())
            assertTrue(decoded is SuccessResult)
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
