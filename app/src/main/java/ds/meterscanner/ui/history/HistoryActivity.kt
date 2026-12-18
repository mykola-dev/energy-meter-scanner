package ds.meterscanner.ui.history

import android.view.Menu
import android.view.MenuItem
import androidx.appcompat.view.ActionMode
import androidx.recyclerview.widget.DividerItemDecoration
import ds.meterscanner.R
import ds.meterscanner.databinding.ActivityHistoryBinding
import ds.meterscanner.ui.base.BaseActivity
import ds.meterscanner.ui.details.DetailsActivity
import org.koin.androidx.viewmodel.ext.android.viewModel

class HistoryActivity : BaseActivity<ActivityHistoryBinding>(ActivityHistoryBinding::inflate), ActionMode.Callback {

    override val viewModel: HistoryViewModel by viewModel()

    private var actionMode: ActionMode? = null

    override fun bindView() = with(binding) {
        title = getString(R.string.history)

        val adapter = HistoryAdapter(
            onClick = { s ->
                if (viewModel.selected.value.isEmpty()) startActivity(DetailsActivity.intent(this@HistoryActivity, s.id))
                else viewModel.toggleSelection(s)
            },
            onLongClick = viewModel::toggleSelection,
        )
        recyclerView.adapter = adapter
        recyclerView.addItemDecoration(DividerItemDecoration(this@HistoryActivity, DividerItemDecoration.VERTICAL))
        fab.setOnClickListener { startActivity(DetailsActivity.intent(this@HistoryActivity, null)) }

        collect(viewModel.items) { adapter.submitList(it) }
        collect(viewModel.subtitle) { supportActionBar?.subtitle = it }
        collect(viewModel.selected) { sel ->
            when {
                sel.isEmpty() -> actionMode?.finish()
                actionMode == null -> actionMode = startSupportActionMode(this@HistoryActivity)
                else -> actionMode?.invalidate()
            }
        }
    }

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        mode.menuInflater.inflate(R.menu.history_actions, menu)
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        mode.title = getString(R.string._items_selected, viewModel.selected.value.size.toString())
        return true
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId == R.id.item_delete) {
            val count = viewModel.deleteSelected()
            showSnackbar(getString(R.string.removed_x_items, count.toString()))
        }
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        actionMode = null
        viewModel.clearSelection()
    }
}
