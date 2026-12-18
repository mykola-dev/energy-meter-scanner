package ds.meterscanner.ui.settings

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.util.AttributeSet
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceFragmentCompat
import ds.meterscanner.R
import ds.meterscanner.auth.Authenticator
import ds.meterscanner.data.Prefs
import ds.meterscanner.databinding.ActivitySettingsBinding
import ds.meterscanner.ui.base.BaseActivity
import ds.meterscanner.ui.base.BaseViewModel
import org.koin.android.ext.android.get

class SettingsActivity : BaseActivity<ActivitySettingsBinding>(ActivitySettingsBinding::inflate) {

    /** settings need no state of their own, only the shared progress/events plumbing */
    override val viewModel: BaseViewModel by lazy { SettingsViewModel(application, get()) }

    override fun bindView() {
        title = getString(R.string.settings)
        if (supportFragmentManager.findFragmentById(R.id.content) == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.content, SettingsFragment())
                .commitNow()
        }
    }

    private class SettingsViewModel(context: Application, authenticator: Authenticator) : BaseViewModel(context, authenticator)

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            preferenceManager.sharedPreferencesName = Prefs.NAME
            setPreferencesFromResource(R.xml.prefs, rootKey)
        }
    }
}

/** EditTextPreference stored as Int (keeps the old storage format) */
class IntEditTextPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : EditTextPreference(context, attrs) {

    init {
        // androidx EditTextPreference ignores android:inputType, apply it ourselves
        val inputType = attrs?.getAttributeIntValue(ANDROID_NS, "inputType", InputType.TYPE_CLASS_NUMBER)
            ?: InputType.TYPE_CLASS_NUMBER
        setOnBindEditTextListener {
            it.inputType = inputType
            it.setSelection(it.text.length)
        }
    }

    override fun getPersistedString(defaultReturnValue: String?): String =
        getPersistedInt(defaultReturnValue?.toIntOrNull() ?: 0).toString()

    override fun persistString(value: String?): Boolean = persistInt(value?.toIntOrNull() ?: 0)

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
