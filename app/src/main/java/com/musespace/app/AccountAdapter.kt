package com.musespace.app

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AccountAdapter(
    private var items: List<AccountSlot>,
    private val onOpen: (AccountSlot) -> Unit,
    private val onEdit: (AccountSlot) -> Unit
) : RecyclerView.Adapter<AccountAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val badge: TextView = view.findViewById(R.id.itemSlotBadge)
        val name: TextView = view.findViewById(R.id.itemAccountName)
        val meta: TextView = view.findViewById(R.id.itemAccountMeta)
        val statusPill: TextView = view.findViewById(R.id.itemStatusPill)
        val editBtn: ImageButton = view.findViewById(R.id.itemEditBtn)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_account_slot, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.badge.text = "%02d".format(item.slot)
        try {
            holder.badge.background.mutate()
            (holder.badge.background as? android.graphics.drawable.LayerDrawable)
                ?.getDrawable(1)?.setTint(Color.parseColor(item.colorHex))
                ?: holder.badge.background.setTint(Color.parseColor(item.colorHex))
        } catch (_: Exception) {
            holder.badge.background.setTint(Color.parseColor("#6366F1"))
        }

        holder.name.text = item.name
        holder.meta.text = if (item.note.isNotBlank()) item.note else item.timezoneShort()

        holder.statusPill.text = item.statusLabel()
        val (bgHex, fgHex) = when (item.status) {
            AccountSlot.STATUS_BUSY -> "#2AF59E0B" to "#FCD34D"
            AccountSlot.STATUS_LIMIT -> "#2AEF4444" to "#FCA5A5"
            else -> "#2A10B981" to "#6EE7B7"
        }
        holder.statusPill.background.mutate().setTint(Color.parseColor(bgHex))
        holder.statusPill.setTextColor(Color.parseColor(fgHex))

        holder.itemView.setOnClickListener { onOpen(item) }
        holder.editBtn.setOnClickListener { onEdit(item) }
    }

    override fun getItemCount(): Int = items.size

    fun update(newItems: List<AccountSlot>) {
        items = newItems
        notifyDataSetChanged()
    }
}
