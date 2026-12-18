package ds.meterscanner.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import ds.meterscanner.BuildConfig
import ds.meterscanner.R
import ds.meterscanner.databinding.ActivityMainBinding
import ds.meterscanner.ui.base.BaseActivity
import ds.meterscanner.ui.charts.ChartsActivity
import ds.meterscanner.ui.history.HistoryActivity
import ds.meterscanner.ui.scanner.ScanContract
import ds.meterscanner.ui.settings.SettingsActivity
import kotlinx.coroutines.flow.combine
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : BaseActivity<ActivityMainBinding>(ActivityMainBinding::inflate) {

    override val viewModel: MainViewModel by viewModel()
    override val isDisplayUpButton = false

    private val scan = registerForActivityResult(ScanContract()) { result ->
        if (result != null) viewModel.onScanned(result.value, result.imagePath)
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scan.launch(Unit) else showSnackbar(getString(R.string.camera_permission_denied))
    }

    override fun bindView() = with(binding) {
        gridLayout.columnCount = resources.getInteger(R.integer.columns)

        cameraButton.setOnClickListener { startScanner() }
        chartsButton.setOnClickListener { startActivity(Intent(this@MainActivity, ChartsActivity::class.java)) }
        historyButton.setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
        settingsButton.setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }

        collect(viewModel.lastUpdated) { lastUpdatedLabel.text = it }
        collect(viewModel.subtitle) { supportActionBar?.subtitle = it }
        collect(combine(viewModel.loggedIn, viewModel.progress) { logged, busy -> logged && !busy }) { enabled ->
            listOf(cameraButton, chartsButton, historyButton, settingsButton).forEach { it.isEnabled = enabled }
        }
    }

    private fun startScanner() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            scan.launch(Unit)
        else
            cameraPermission.launch(Manifest.permission.CAMERA)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        menu.findItem(R.id.action_version).title = "v${BuildConfig.VERSION_NAME}"
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_logout -> {
            viewModel.logout()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }
}
