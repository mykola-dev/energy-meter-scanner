package ds.meterscanner.ui.base

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewbinding.ViewBinding
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.snackbar.Snackbar
import ds.meterscanner.R
import ds.meterscanner.ui.auth.AuthActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

abstract class BaseActivity<VB : ViewBinding>(
    private val inflate: (LayoutInflater) -> VB,
) : AppCompatActivity() {

    protected lateinit var binding: VB
        private set

    abstract val viewModel: BaseViewModel

    protected open val isDisplayUpButton = true

    /** false for full-bleed screens that place insets themselves */
    protected open val applySystemInsets = true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        binding = inflate(layoutInflater)
        setContentView(binding.root)
        if (applySystemInsets) applyInsets()
        setupToolbar()
        bindView()
        collectBaseState()
    }

    /** wire views to the view model; called once from onCreate */
    protected abstract fun bindView()

    /** status bar goes into the app bar, navigation bar / keyboard pad the content */
    private fun applyInsets() {
        // <include android:id="@+id/toolbarLayout" layout="@layout/toolbar"/> - the include id replaces the root id
        val appBar: AppBarLayout? = findViewById(R.id.toolbarLayout)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            appBar?.updatePadding(top = bars.top)
            root.updatePadding(left = bars.left, right = bars.right, bottom = maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun setupToolbar() {
        val toolbar: Toolbar = findViewById(R.id.toolbar) ?: return
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(isDisplayUpButton)
    }

    private fun collectBaseState() {
        val refresh: SwipeRefreshLayout? = findViewById(R.id.progressView)
        refresh?.apply {
            isEnabled = false
            setColorSchemeResources(R.color.colorAccent)
        }
        collect(viewModel.progress) { refresh?.isRefreshing = it }
        collect(viewModel.events, ::onEvent)
    }

    protected open fun onEvent(event: UiEvent) {
        when (event) {
            is UiEvent.Snackbar -> showSnackbar(event.text, event.actionText, event.action, event.onDismiss)
            UiEvent.Finish -> finish()
            UiEvent.OpenAuth -> startActivity(Intent(this, AuthActivity::class.java))
        }
    }

    protected fun showSnackbar(
        text: String,
        actionText: Int = 0,
        action: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
    ) {
        val anchor: View = findViewById(R.id.coordinator) ?: binding.root
        Snackbar.make(anchor, text, Snackbar.LENGTH_LONG).apply {
            if (action != null && actionText != 0) setAction(actionText) { action() }
            if (onDismiss != null) addCallback(object : Snackbar.Callback() {
                override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                    // timeout, swipe, replaced by another snackbar, screen gone - all mean "keep it"
                    if (event != DISMISS_EVENT_ACTION) onDismiss()
                }
            })
        }.show()
    }

    /** collects [flow] while the activity is at least STARTED */
    protected fun <T> collect(flow: Flow<T>, block: suspend (T) -> Unit) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                flow.collect { block(it) }
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
