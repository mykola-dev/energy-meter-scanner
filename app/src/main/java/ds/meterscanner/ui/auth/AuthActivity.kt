package ds.meterscanner.ui.auth

import androidx.activity.OnBackPressedCallback
import ds.meterscanner.R
import ds.meterscanner.databinding.ActivityAuthBinding
import ds.meterscanner.ui.base.BaseActivity
import org.koin.androidx.viewmodel.ext.android.viewModel

class AuthActivity : BaseActivity<ActivityAuthBinding>(ActivityAuthBinding::inflate) {

    override val viewModel: AuthViewModel by viewModel()
    override val isDisplayUpButton = false

    override fun bindView() = with(binding) {
        title = getString(R.string.log_in)

        signinButton.setOnClickListener { viewModel.onSignIn(login(), password()) }
        signupButton.setOnClickListener { viewModel.onSignUp(login(), password()) }

        collect(viewModel.loginError) { loginLayout.error = it }
        collect(viewModel.passwordError) { passwordLayout.error = it }
        collect(viewModel.progress) {
            signinButton.isEnabled = !it
            signupButton.isEnabled = !it
        }

        // nothing to go back to without a user: leave the app
        onBackPressedDispatcher.addCallback(this@AuthActivity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishAffinity()
        })
    }

    private fun login() = binding.loginField.text?.toString().orEmpty().trim()
    private fun password() = binding.passwordField.text?.toString().orEmpty()
}
