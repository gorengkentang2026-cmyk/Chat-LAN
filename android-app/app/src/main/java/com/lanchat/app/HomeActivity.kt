package com.lanchat.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.lanchat.app.databinding.ActivityHomeBinding
import com.lanchat.app.model.ChatMessage
import com.lanchat.app.network.ChatClientManager
import com.lanchat.app.network.ImageUploader
import com.lanchat.app.network.ServerHolder
import com.lanchat.app.network.UdpDiscovery
import com.lanchat.app.ui.ConversationAdapter
import com.lanchat.app.ui.ConversationItem
import kotlinx.coroutines.launch
import org.json.JSONObject

class HomeActivity : AppCompatActivity(), ChatClientManager.Listener {

    private lateinit var binding: ActivityHomeBinding
    private lateinit var adapter: ConversationAdapter
    private var isForeground = true
    private var searchQuery = ""

    private val prefs by lazy { getSharedPreferences("chatlan_prefs", MODE_PRIVATE) }

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            ChatClientManager.avatarUriString = uri.toString()
            prefs.edit().putString("avatar_uri", uri.toString()).apply()
            binding.ivMyAvatar.setImageURI(uri)
            lifecycleScope.launch {
                val url = ImageUploader.uploadImageUri(this@HomeActivity, ChatClientManager.serverBaseUrl, uri, 400)
                if (url != null) {
                    ChatClientManager.uploadedAvatarUrl = url
                    val payload = JSONObject().apply {
                        put("type", "update_profile")
                        put("userId", ChatClientManager.userId)
                        put("name", ChatClientManager.displayName)
                        put("avatarUrl", url)
                    }.toString()
                    ChatClientManager.sendRawJson(payload)
                    Toast.makeText(this@HomeActivity, "Foto profil diperbarui", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        createNotificationChannel()

        val uid = prefs.getString("user_id", "") ?: ""
        val devId = prefs.getString("device_id", uid) ?: uid
        val fn = prefs.getString("first_name", "") ?: ""
        val ln = prefs.getString("last_name", "") ?: ""
        val fullName = "$fn $ln".trim().ifEmpty { "User" }
        val avatarUri = prefs.getString("avatar_uri", "") ?: ""

        ChatClientManager.initFromStorage(this, uid, devId, fullName, avatarUri)
        ChatClientManager.addListener(this)

        if (avatarUri.isNotBlank()) {
            runCatching { binding.ivMyAvatar.setImageURI(Uri.parse(avatarUri)) }
        }
        binding.ivMyAvatar.setOnClickListener { pickAvatarLauncher.launch("image/*") }

        adapter = ConversationAdapter(
            serverBaseUrlProvider = { ChatClientManager.serverBaseUrl },
            scope = lifecycleScope
        ) { item ->
            val intent = Intent(this, ChatActivity::class.java).apply {
                putExtra("room_id", item.roomId)
                putExtra("room_title", item.title)
                putExtra("target_user_id", item.targetUserId)
            }
            startActivity(intent)
        }
        binding.rvConversations.layoutManager = LinearLayoutManager(this)
        binding.rvConversations.adapter = adapter

        binding.etSearchChat.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                rebuildConversations()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.fabNewGroup.setOnClickListener { showCreateGroupDialog() }
        binding.btnWifiSettings.setOnClickListener { showWifiSettingsDialog() }

        rebuildConversations()

        val isIpLocked = prefs.getBoolean("is_ip_locked", false)
        val lockedIp = if (isIpLocked) prefs.getString("locked_ip", null) else null
        ChatClientManager.autoConnectOrHost(this, lockedIp)
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
        ChatClientManager.activeChatRoomId = null
        rebuildConversations()
    }

    override fun onPause() {
        super.onPause()
        isForeground = false
    }

    override fun onDestroy() {
        super.onDestroy()
        ChatClientManager.removeListener(this)
        if (isFinishing && ChatClientManager.isHost) {
            ServerHolder.stopServer()
        }
    }

    override fun onStateUpdated() {
        runOnUiThread { rebuildConversations() }
    }

    override fun onStatusChanged(statusText: String) {
        runOnUiThread { binding.tvWifiStatus.text = statusText }
    }

    override fun onError(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }

    override fun onNewMessage(msg: ChatMessage) {
        if (!isForeground && msg.userId != ChatClientManager.userId && msg.type == "chat") {
            showWindowNotification(msg)
        }
    }

    private fun rebuildConversations() {
        val list = mutableListOf<ConversationItem>()

        // 1. Groups (ALL USER ROOM + Custom Groups)
        ChatClientManager.groupsList.forEach { g ->
            val msgs = ChatClientManager.messagesByRoom[g.id].orEmpty()
            val last = msgs.lastOrNull()
            val subtitle = formatLastMessage(last, if (g.id == "general") "Grup utama semua pengguna WiFi" else "Grup Chat")
            list.add(
                ConversationItem(
                    roomId = g.id,
                    title = g.name,
                    subtitle = subtitle,
                    avatarUrl = "",
                    isGroup = true,
                    isOnline = true,
                    targetUserId = "",
                    unreadCount = ChatClientManager.unreadByRoom[g.id] ?: 0,
                    lastTimestamp = last?.timestamp ?: 0L
                )
            )
        }

        // 2. Private Chats (Online users + Known contacts)
        val onlineIds = ChatClientManager.onlineUsers.map { it.userId }.toSet()
        val combinedUsers = (ChatClientManager.onlineUsers + ChatClientManager.knownUsers)
            .distinctBy { it.userId }
            .filter { it.userId != ChatClientManager.userId && it.userId.isNotBlank() }

        combinedUsers.forEach { u ->
            val dmId = ChatClientManager.getDmRoomId(ChatClientManager.userId, u.userId)
            val msgs = ChatClientManager.messagesByRoom[dmId].orEmpty()
            val last = msgs.lastOrNull()
            val isOnline = onlineIds.contains(u.userId)
            val defaultSub = if (isOnline) "● Online (${u.platform})" else "Ketuk untuk chat privat"
            list.add(
                ConversationItem(
                    roomId = dmId,
                    title = u.name,
                    subtitle = formatLastMessage(last, defaultSub),
                    avatarUrl = u.avatarUrl,
                    isGroup = false,
                    isOnline = isOnline,
                    targetUserId = u.userId,
                    unreadCount = ChatClientManager.unreadByRoom[dmId] ?: 0,
                    lastTimestamp = last?.timestamp ?: 0L
                )
            )
        }

        // Sort: ALL USER ROOM first, then by recent message timestamp or online status
        val sorted = list.sortedWith(
            compareByDescending<ConversationItem> { it.roomId == "general" }
                .thenByDescending { it.lastTimestamp }
                .thenByDescending { it.isOnline }
        ).filter {
            searchQuery.isEmpty() ||
                it.title.lowercase().contains(searchQuery) ||
                it.subtitle.lowercase().contains(searchQuery)
        }

        adapter.submitList(sorted)
    }

    private fun formatLastMessage(msg: ChatMessage?, fallback: String): String {
        if (msg == null) return fallback
        val prefix = if (msg.userId == ChatClientManager.userId) "Anda: " else if (msg.name.isNotBlank()) "${msg.name}: " else ""
        return when {
            msg.type == "system" -> msg.text
            msg.sticker.isNotBlank() -> "${prefix}Stiker ${msg.sticker}"
            msg.videoUrl.isNotBlank() -> "${prefix}🎥 Video"
            msg.imageUrl.isNotBlank() -> "${prefix}📷 Foto"
            else -> "$prefix${msg.text}"
        }
    }

    private fun showCreateGroupDialog() {
        val input = EditText(this).apply { hint = "Nama grup baru (misal: Tim Proyek)" }
        AlertDialog.Builder(this)
            .setTitle("Buat Grup Baru")
            .setView(input)
            .setPositiveButton("Buat") { _, _ ->
                val gName = input.text.toString().trim()
                if (gName.isNotEmpty()) {
                    val payload = JSONObject().apply {
                        put("type", "create_group")
                        put("name", gName)
                    }.toString()
                    ChatClientManager.sendRawJson(payload)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showWifiSettingsDialog() {
        val localIp = UdpDiscovery.getLocalWifiIpAddress()
        val isLocked = prefs.getBoolean("is_ip_locked", false)
        val lockedIp = prefs.getString("locked_ip", localIp) ?: localIp

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val tvInfo = TextView(this).apply {
            text = "IP WiFi Anda: $localIp\nBrowser URL: ${ChatClientManager.shareWebUrl}\nStatus: ${if (ChatClientManager.isHost) "Host WiFi" else "Client"}"
            textSize = 13f
        }
        val etIp = EditText(this).apply {
            setText(if (isLocked) lockedIp else localIp)
            hint = "IP WiFi / Host tujuan"
        }
        container.addView(tvInfo)
        container.addView(etIp)

        val options = arrayOf(
            "📋 Salin URL Web Browser",
            "🔄 Refresh IP & Pindai Ulang WiFi",
            if (isLocked) "🔓 Unlock IP (Otomatis)" else "🔒 Lock IP ke Alamat di Atas",
            "📡 Jadikan HP Ini sebagai Host WiFi",
            "🔗 Gabung Manual ke IP di Atas"
        )

        AlertDialog.Builder(this)
            .setTitle("Pengaturan WiFi & IP LAN")
            .setView(container)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Chat LAN URL", ChatClientManager.shareWebUrl))
                        Toast.makeText(this, "URL disalin!", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        ChatClientManager.isConnected = false
                        ChatClientManager.autoConnectOrHost(this, null)
                    }
                    2 -> {
                        val newLock = !isLocked
                        val ipVal = etIp.text.toString().trim().ifEmpty { localIp }
                        prefs.edit()
                            .putBoolean("is_ip_locked", newLock)
                            .putString("locked_ip", ipVal)
                            .apply()
                        Toast.makeText(
                            this,
                            if (newLock) "IP dikunci ke $ipVal" else "IP dibuka (Auto)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    3 -> {
                        val ipVal = etIp.text.toString().trim().ifEmpty { localIp }
                        ChatClientManager.startAsHost(this, ipVal)
                    }
                    4 -> {
                        val ipVal = etIp.text.toString().trim()
                        if (ipVal.isNotEmpty()) {
                            ChatClientManager.connectToHost(this, ipVal, isHostMode = false, shareAddress = ipVal)
                        }
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("chatlan_messages", "Pesan Chat LAN", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun showWindowNotification(msg: ChatMessage) {
        val body = when {
            msg.sticker.isNotBlank() -> "Mengirim stiker ${msg.sticker}"
            msg.videoUrl.isNotBlank() -> "Mengirim video"
            msg.imageUrl.isNotBlank() -> "Mengirim foto"
            else -> msg.text
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, HomeActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, "chatlan_messages")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Chat LAN • ${msg.name}")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify((System.currentTimeMillis() % 10000).toInt(), notif)
    }
}
