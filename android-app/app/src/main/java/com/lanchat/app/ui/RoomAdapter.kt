package com.lanchat.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.lanchat.app.R
import com.lanchat.app.model.DiscoveredRoom

class RoomAdapter(
    private val onRoomClick: (DiscoveredRoom) -> Unit
) : RecyclerView.Adapter<RoomAdapter.RoomVH>() {

    private val rooms = mutableListOf<DiscoveredRoom>()

    fun addOrUpdateRoom(room: DiscoveredRoom) {
        val idx = rooms.indexOfFirst { it.ipAddress == room.ipAddress && it.port == room.port }
        if (idx >= 0) {
            rooms[idx] = room
            notifyItemChanged(idx)
        } else {
            rooms.add(room)
            notifyItemInserted(rooms.size - 1)
        }
    }

    fun clear() {
        rooms.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RoomVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_room, parent, false)
        return RoomVH(v)
    }

    override fun getItemCount(): Int = rooms.size

    override fun onBindViewHolder(holder: RoomVH, position: Int) {
        val r = rooms[position]
        holder.tvRoomName.text = r.hostName
        holder.tvRoomIp.text = "${r.ipAddress}:${r.port} • ${r.onlineCount} online"
        holder.itemView.setOnClickListener { onRoomClick(r) }
    }

    class RoomVH(v: View) : RecyclerView.ViewHolder(v) {
        val tvRoomName: TextView = v.findViewById(R.id.tvRoomName)
        val tvRoomIp: TextView = v.findViewById(R.id.tvRoomIp)
    }
}
