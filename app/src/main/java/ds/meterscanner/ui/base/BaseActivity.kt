package ds.meterscanner.ui.base

import android.os.Bundle
import android.view.LayoutInflater
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.*
import androidx.viewbinding.ViewBinding
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

abstract class BaseActivity<VB: ViewBinding>(private val inflate:(LayoutInflater)->VB): AppCompatActivity() {
    protected lateinit var binding: VB
    abstract val viewModel: BaseViewModel
    abstract fun bindView()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding=inflate(layoutInflater)
        setContentView(binding.root)
        bindView()
        collect(viewModel.events) { if(it is UiEvent.Snackbar) showSnackbar(it.text) }
    }
    protected fun showSnackbar(text:String) { Snackbar.make(binding.root,text,Snackbar.LENGTH_LONG).show() }
    protected fun <T> collect(flow: Flow<T>, block:suspend (T)->Unit) {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect(block) } }
    }
}
