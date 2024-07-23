package com.aistra.hail.ui.common

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aistra.hail.databinding.ItemTabsBinding

class TabsAdapter : ListAdapter<Pair<String, Int>, TabsAdapter.ViewHolder>(TabsDiff),
    TabsItemTouchHelperCallback.OnItemMoveListener {
    private val helper = ItemTouchHelper(TabsItemTouchHelperCallback(this))
    private var onItemMoveListener: TabsItemTouchHelperCallback.OnItemMoveListener? = null

    inner class ViewHolder(binding: ItemTabsBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.dragHandle.apply {
                setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        helper.startDrag(this@ViewHolder)
                    }
                    v.performClick()
                }
            }
        }

        private val tabTitle = binding.tabTitle

        fun bind(item: Pair<String, Int>) {
            tabTitle.text = item.first
        }
    }

    object TabsDiff : DiffUtil.ItemCallback<Pair<String, Int>>() {
        override fun areItemsTheSame(
            oldItem: Pair<String, Int>,
            newItem: Pair<String, Int>
        ): Boolean {
            return oldItem.second == newItem.second
        }

        override fun areContentsTheSame(
            oldItem: Pair<String, Int>,
            newItem: Pair<String, Int>
        ): Boolean {
            return oldItem.first == newItem.first
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemTabsBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        helper.attachToRecyclerView(recyclerView)
    }

    override fun onItemMove(fromPosition: Int, toPosition: Int) {
        onItemMoveListener?.onItemMove(fromPosition, toPosition)
    }

    fun setOnItemMoveListener(listener: TabsItemTouchHelperCallback.OnItemMoveListener) {
        onItemMoveListener = listener
    }
}