package ds.meterscanner.ui.base

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

sealed interface UiEvent {
    /** [onDismiss] runs when the snackbar goes away by any means except its action */
    data class Snackbar(
        val text: String,
        @StringRes val actionText: Int = 0,
        val action: (() -> Unit)? = null,
        val onDismiss: (() -> Unit)? = null,
    ) : UiEvent
    data object Finish : UiEvent
    data object OpenAuth : UiEvent
}

abstract class BaseViewModel(
    protected val context: Application,
    protected val authenticator: Authenticator,
) : ViewModel() {

    private val _progress = MutableStateFlow(false)
    val progress: StateFlow<Boolean> = _progress.asStateFlow()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    /** false for screens reachable without a user (the auth screen itself) */
    protected open val requiresAuth = true

    /** subclasses call this from init (after their own fields are set up) */
    protected fun observeAuth() {
        viewModelScope.launch {
            authenticator.user.collect { user ->
                if (user != null) onLoggedIn(user)
                else if (requiresAuth) send(UiEvent.OpenAuth)
            }
        }
    }

    protected open fun onLoggedIn(user: FirebaseUser) {}

    protected fun setProgress(enabled: Boolean) {
        _progress.value = enabled
    }

    protected fun send(event: UiEvent) {
        _events.trySend(event)
    }

    protected fun snackbar(text: String, @StringRes actionText: Int = 0, action: (() -> Unit)? = null) =
        send(UiEvent.Snackbar(text, actionText, action))

    protected fun getString(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    /** launches with progress indicator and error snackbar */
    protected fun launchSafe(withProgress: Boolean = true, block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch {
            if (withProgress) setProgress(true)
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e)
                snackbar(e.message ?: getString(R.string.error_unknown))
            } finally {
                if (withProgress) setProgress(false)
            }
        }
}
