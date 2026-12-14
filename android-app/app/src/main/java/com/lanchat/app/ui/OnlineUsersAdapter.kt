package com.lanchat.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.lanchat.app.R
import com.lanchat.app.model.ChatUser
import com.lanchat.app.network.ImageUploader
import kotlinx.coroutines.CoroutineScope

class OnlineUsersAdapter(
    private val users: List<ChatUser>,
    private val serverBaseUrl: String,
    private val scope: CoroutineScope,
    private val onUserClick: (ChatUser) -> Unit = {}
) : RecyclerView.Adapter<OnlineUsersAdapter.UserVH>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UserVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_online_user, parent, false)
        return UserVH(v)
    }

    override fun getItemCount(): Int = users.size

    override fun onBindViewHolder(holder: UserVH, position: Int) {
        val u = users[position]
        holder.tvName.text = u.name
        holder.tvPlatform.text = if (u.platform == "android") "📱 Android • Ketuk untuk DM" else "🌐 Web • Ketuk untuk DM"
        ImageUploader.loadInto(scope, serverBaseUrl, u.avatarUrl, holder.ivAvatar)
        holder.itemView.setOnClickListener { onUserClick(u) }
    }

    class UserVH(v: View) : RecyclerView.ViewHolder(v) {
        val ivAvatar: ImageView = v.findViewById(R.id.ivUserAvatar)
        val tvName: TextView = v.findViewById(R.id.tvUserName)
        val tvPlatform: TextView = v.findViewById(R.id.tvUserPlatform)
    }
}
