package ds.meterscanner.ui.details

import android.app.Application
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.ui.base.BaseViewModel
import ds.meterscanner.ui.base.UiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DetailsState(
    val loaded: Boolean = false,
    val value: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val outsideTemp: String = "",
    val boilerTemp: String = "",
    val imageUrl: String? = null,
    val valueError: String? = null,
)

class DetailsViewModel(
    private val snapshotId: String?,
    context: Application,
    authenticator: Authenticator,
    private val db: FirebaseDb,
    private val prefs: Prefs,
) : BaseViewModel(context, authenticator) {

    val title: String = getString(if (snapshotId != null) R.string.edit_snapshot else R.string.new_snapshot)

    private val _state = MutableStateFlow(DetailsState())
    val state: StateFlow<DetailsState> = _state.asStateFlow()

    private var snapshot: Snapshot? = null

    init {
        load()
    }

    private fun load() = launchSafe {
        val s = if (snapshotId != null) db.getSnapshotById(snapshotId)
        else Snapshot(boilerTemp = prefs.boilerTemp, outsideTemp = prefs.currentTemperature.toInt())
        snapshot = s
        _state.value = DetailsState(
            loaded = true,
            value = if (s.value != 0.0) s.value.toString() else "",
            timestamp = s.timestamp,
            outsideTemp = s.outsideTemp?.toString().orEmpty(),
            boilerTemp = s.boilerTemp.toString(),
            imageUrl = s.image,
        )
    }

    fun onDatePicked(timestamp: Long) = _state.update { it.copy(timestamp = timestamp) }

    fun onSave(value: String, outsideTemp: String, boilerTemp: String) {
        val s = snapshot ?: return
        val parsed = value.replace(',', '.').toDoubleOrNull()
        if (parsed == null) {
            _state.update { it.copy(valueError = getString(R.string.invalid_data)) }
            return
        }
        s.value = parsed
        s.timestamp = _state.value.timestamp
        s.outsideTemp = outsideTemp.toIntOrNull()
        boilerTemp.toIntOrNull()?.let { s.boilerTemp = it }
        db.saveSnapshot(s)
        send(UiEvent.Finish)
    }
}
