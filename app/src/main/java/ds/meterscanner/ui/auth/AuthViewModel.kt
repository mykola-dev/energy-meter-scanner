package ds.meterscanner.ui.auth

import android.app.Application
import android.util.Patterns
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.ui.base.BaseViewModel
import ds.meterscanner.ui.base.UiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AuthViewModel(context: Application, authenticator: Authenticator) : BaseViewModel(context, authenticator) {

    override val requiresAuth = false

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _passwordError = MutableStateFlow<String?>(null)
    val passwordError: StateFlow<String?> = _passwordError.asStateFlow()

    private fun validate(login: String, password: String): Boolean {
        _loginError.value = if (!Patterns.EMAIL_ADDRESS.matcher(login).matches()) getString(R.string.wrong_email) else null
        _passwordError.value = if (password.isEmpty()) getString(R.string.shouldnt_be_empty) else null
        return _loginError.value == null && _passwordError.value == null
    }

    fun onSignIn(login: String, password: String) {
        if (!validate(login, password)) return
        launchSafe {
            authenticator.signIn(login, password)
            send(UiEvent.Finish)
        }
    }

    fun onSignUp(login: String, password: String) {
        if (!validate(login, password)) return
        launchSafe {
            authenticator.signUp(login, password) // signs the new user in as well
            snackbar(getString(R.string.user_created))
            send(UiEvent.Finish)
        }
    }
}
