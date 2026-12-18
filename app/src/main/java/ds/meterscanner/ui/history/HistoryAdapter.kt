package ds.meterscanner.ui.history

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import ds.meterscanner.databinding.ItemHistoryBinding
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.util.formatTimeDate
import ds.meterscanner.util.getColorTemp

class HistoryAdapter(
    private val onClick: (Snapshot) -> Unit,
    private val onLongClick: (Snapshot) -> Unit,
) : ListAdapter<HistoryItem, HistoryAdapter.Holder>(Diff) {

    class Holder(val binding: ItemHistoryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val item = getItem(position)
        val s = item.snapshot
        titleLabel.text = s.value.toString()
        dateLabel.text = formatTimeDate(s.timestamp)
        temperatureLabel.text = s.outsideTemp?.toString().orEmpty()
        temperatureLabel.setTextColor(ContextCompat.getColor(root.context, getColorTemp(s.outsideTemp ?: 0)))
        selectedCheck.isVisible = item.selectionMode
        selectedCheck.isChecked = item.selected
        imageView.isVisible = !item.selectionMode
        if (!item.selectionMode) imageView.load(s.image)

        root.setOnClickListener { onClick(s) }
        root.setOnLongClickListener {
            onLongClick(s)
            true
        }
    }

    private object Diff : DiffUtil.ItemCallback<HistoryItem>() {
        override fun areItemsTheSame(old: HistoryItem, new: HistoryItem) = old.snapshot.id == new.snapshot.id
        override fun areContentsTheSame(old: HistoryItem, new: HistoryItem) =
            old == new && old.snapshot.timestamp == new.snapshot.timestamp
    }
}
