package ds.meterscanner.ui.history

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.db.FirebaseDb
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.ui.base.BaseViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryItem(val snapshot: Snapshot, val selected: Boolean, val selectionMode: Boolean)

class HistoryViewModel(
    context: Application,
    authenticator: Authenticator,
    private val db: FirebaseDb,
) : BaseViewModel(context, authenticator) {

    private val snapshots = MutableStateFlow<List<Snapshot>>(emptyList())
    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    val items: StateFlow<List<HistoryItem>> = combine(snapshots, _selected) { list, sel ->
        list.map { HistoryItem(it, it.id in sel, sel.isNotEmpty()) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val subtitle: StateFlow<String> = MutableStateFlow("").also { flow ->
        viewModelScope.launch { snapshots.collect { flow.value = getString(R.string.items, it.size) } }
    }

    private var listenJob: Job? = null

    init {
        observeAuth()
    }

    override fun onLoggedIn(user: FirebaseUser) {
        listenJob?.cancel()
        setProgress(true)
        listenJob = viewModelScope.launch {
            db.snapshots()
                .catch { snackbar(it.message ?: getString(R.string.error_unknown)) }
                .collect {
                    setProgress(false)
                    snapshots.value = it.asReversed()
                }
        }
    }

    fun toggleSelection(snapshot: Snapshot) {
        val id = snapshot.id ?: return
        _selected.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        _selected.value = emptySet()
    }

    /** returns how many items were removed */
    fun deleteSelected(): Int {
        val sel = _selected.value
        val toDelete = snapshots.value.filter { it.id in sel }
        db.deleteSnapshots(toDelete)
        clearSelection()
        return toDelete.size
    }
}
