package com.lanchat.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.lanchat.app.R
import com.lanchat.app.network.ImageUploader
import kotlinx.coroutines.CoroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ConversationItem(
    val roomId: String,
    val title: String,
    val subtitle: String,
    val avatarUrl: String,
    val isGroup: Boolean,
    val isOnline: Boolean,
    val targetUserId: String,
    val unreadCount: Int,
    val lastTimestamp: Long
)

class ConversationAdapter(
    private val serverBaseUrlProvider: () -> String,
    private val scope: CoroutineScope,
    private val onClick: (ConversationItem) -> Unit,
    private val onLongClick: (ConversationItem) -> Unit = {}
) : RecyclerView.Adapter<ConversationAdapter.ConvVH>() {

    private val items = mutableListOf<ConversationItem>()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    fun submitList(newList: List<ConversationItem>) {
        items.clear()
        items.addAll(newList)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ConvVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false)
        return ConvVH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ConvVH, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.title
        holder.tvSubtitle.text = item.subtitle
        holder.tvTime.text = if (item.lastTimestamp > 0) timeFormat.format(Date(item.lastTimestamp)) else ""

        if (item.unreadCount > 0) {
            holder.tvUnread.visibility = View.VISIBLE
            holder.tvUnread.text = item.unreadCount.toString()
        } else {
            holder.tvUnread.visibility = View.GONE
        }

        holder.onlineDot.visibility = if (!item.isGroup && item.isOnline) View.VISIBLE else View.GONE

        if (item.avatarUrl.isNotBlank()) {
            holder.tvIcon.visibility = View.GONE
            holder.ivAvatar.visibility = View.VISIBLE
            ImageUploader.loadInto(scope, serverBaseUrlProvider(), item.avatarUrl, holder.ivAvatar)
        } else if (item.isGroup) {
            holder.ivAvatar.visibility = View.GONE
            holder.tvIcon.visibility = View.VISIBLE
            holder.tvIcon.text = if (item.roomId == "general") "🌐" else "#"
        } else {
            holder.ivAvatar.visibility = View.GONE
            holder.tvIcon.visibility = View.VISIBLE
            holder.tvIcon.text = item.title.firstOrNull()?.uppercase() ?: "?"
        }

        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener {
            onLongClick(item)
            true
        }
    }

    class ConvVH(v: View) : RecyclerView.ViewHolder(v) {
        val ivAvatar: ImageView = v.findViewById(R.id.ivConvAvatar)
        val tvIcon: TextView = v.findViewById(R.id.tvConvIcon)
        val onlineDot: View = v.findViewById(R.id.onlineDot)
        val tvTitle: TextView = v.findViewById(R.id.tvConvTitle)
        val tvTime: TextView = v.findViewById(R.id.tvConvTime)
        val tvSubtitle: TextView = v.findViewById(R.id.tvConvSubtitle)
        val tvUnread: TextView = v.findViewById(R.id.tvUnreadBadge)
    }
}
