package ds.meterscanner.ui.main

import android.app.Application
import android.text.format.DateUtils
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.data.SnapshotSaver
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.ui.base.BaseViewModel
import ds.meterscanner.ui.base.UiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(
    context: Application,
    authenticator: Authenticator,
    private val db: FirebaseDb,
    private val prefs: Prefs,
    private val saver: SnapshotSaver,
) : BaseViewModel(context, authenticator) {

    private val _loggedIn = MutableStateFlow(false)
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    private val _lastUpdated = MutableStateFlow("")
    val lastUpdated: StateFlow<String> = _lastUpdated.asStateFlow()

    private val _subtitle = MutableStateFlow("")
    val subtitle: StateFlow<String> = _subtitle.asStateFlow()

    init {
        observeAuth()
    }

    override fun onLoggedIn(user: FirebaseUser) {
        _loggedIn.value = true
        _subtitle.value = user.email.orEmpty()
        db.keepSynced(true)
        updateLastSnapshot()
    }

    private fun updateLastSnapshot() = launchSafe(withProgress = false) {
        val snapshot = db.getLatestSnapshot() ?: return@launchSafe
        _lastUpdated.value = getString(R.string.latest_shot) + " " + DateUtils.getRelativeTimeSpanString(snapshot.timestamp)
    }

    fun logout() {
        _loggedIn.value = false
        _lastUpdated.value = ""
        _subtitle.value = ""
        prefs.clearAll()
        authenticator.signOut()
    }

    /**
     * A reading from the scanner; [imagePath] is the crop in the cache dir.
     * Shown right away; nothing is stored until the snackbar goes away without "Discard".
     */
    fun onScanned(value: Int, imagePath: String?) {
        val scannedAt = System.currentTimeMillis()
        send(
            UiEvent.Snackbar(
                text = value.toString(),
                actionText = R.string.discard,
                action = { saver.discard(imagePath) },
                onDismiss = {
                    val job = saver.save(value, imagePath, scannedAt)
                    viewModelScope.launch {
                        job.join()
                        updateLastSnapshot()
                    }
                },
            )
        )
    }
}
