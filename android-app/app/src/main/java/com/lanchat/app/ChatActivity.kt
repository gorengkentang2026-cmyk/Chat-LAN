package com.lanchat.app

import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.lanchat.app.databinding.ActivityChatBinding
import com.lanchat.app.model.ChatGroup
import com.lanchat.app.model.ChatMessage
import com.lanchat.app.model.ChatUser
import com.lanchat.app.network.ImageUploader
import com.lanchat.app.network.LocalChatServer
import com.lanchat.app.network.ServerHolder
import com.lanchat.app.network.UdpDiscovery
import com.lanchat.app.network.WebSocketClient
import com.lanchat.app.ui.ChatAdapter
import com.lanchat.app.ui.OnlineUsersAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var chatAdapter: ChatAdapter
    private var wsClient: WebSocketClient? = null

    private var userId: String = ""
    private var deviceId: String = ""
    private var displayName: String = ""
    private var avatarUriString: String = ""
    private var uploadedAvatarUrl: String = ""
    private var pendingPhotoUrl: String = ""
    private var pendingVideoUrl: String = ""
    private var replyToMessage: ChatMessage? = null

    private var hostIp: String = "127.0.0.1"
    private var port: Int = 8080
    private var isHost: Boolean = false
    private var serverBaseUrl: String = ""
    private var isForeground: Boolean = true
    private var autoScanJob: Job? = null
    private var isConnected: Boolean = false

    private val onlineUsers = mutableListOf<ChatUser>()
    private val groupsList = mutableListOf(ChatGroup("general", "ALL USER ROOM"))
    private val messagesByRoom = mutableMapOf<String, MutableList<ChatMessage>>()
    private val unreadByRoom = mutableMapOf<String, Int>()
    private var activeRoomId: String = "general"
    private var activeTargetUserId: String = ""

    private val stickers = arrayOf("😎", "🥳", "🔥", "🚀", "❤️", "😂", "😭", "🤯", "👍", "👏", "🙌", "💯", "🤩", "😴", "🤖", "🎉")
    private val reactionsList = arrayOf("👍", "❤️", "😂", "😮", "😢", "🔥")

    private val pickChatPhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            pendingVideoUrl = ""
            binding.pendingPhotoBar.visibility = View.VISIBLE
            binding.ivPendingPhoto.setImageURI(uri)
            binding.tvPendingMediaLabel.text = "Mengunggah foto..."
            lifecycleScope.launch {
                val url = ImageUploader.uploadImageUri(this@ChatActivity, serverBaseUrl, uri, 1080)
                if (url != null) {
                    pendingPhotoUrl = url
                    binding.tvPendingMediaLabel.text = "Foto siap dikirim"
                } else {
                    Toast.makeText(this@ChatActivity, "Gagal upload foto", Toast.LENGTH_SHORT).show()
                    binding.pendingPhotoBar.visibility = View.GONE
                }
            }
        }
    }

    private val pickChatVideoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            pendingPhotoUrl = ""
            binding.pendingPhotoBar.visibility = View.VISIBLE
            binding.ivPendingPhoto.setImageResource(android.R.drawable.ic_media_play)
            binding.tvPendingMediaLabel.text = "Mengunggah video..."
            lifecycleScope.launch {
                val url = ImageUploader.uploadVideoUri(this@ChatActivity, serverBaseUrl, uri)
                if (url != null) {
                    pendingVideoUrl = url
                    binding.tvPendingMediaLabel.text = "Video siap dikirim"
                } else {
                    Toast.makeText(this@ChatActivity, "Gagal upload video", Toast.LENGTH_SHORT).show()
                    binding.pendingPhotoBar.visibility = View.GONE
                }
            }
        }
    }

    private val pickNewAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            avatarUriString = uri.toString()
            getSharedPreferences("chatlan_prefs", MODE_PRIVATE).edit()
                .putString("avatar_uri", avatarUriString).apply()
            lifecycleScope.launch {
                val url = ImageUploader.uploadImageUri(this@ChatActivity, serverBaseUrl, uri, 400)
                if (url != null) {
                    uploadedAvatarUrl = url
                    sendProfileUpdate()
                    Toast.makeText(this@ChatActivity, "Foto profil diperbarui", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        createNotificationChannel()

        userId = intent.getStringExtra("user_id") ?: "android_user"
        deviceId = intent.getStringExtra("device_id") ?: userId
        displayName = intent.getStringExtra("display_name") ?: "User"
        avatarUriString = intent.getStringExtra("avatar_uri") ?: ""
        hostIp = intent.getStringExtra("host_ip") ?: "127.0.0.1"
        port = intent.getIntExtra("port", 8080)
        isHost = intent.getBooleanExtra("is_host", false)
        val shareIp = intent.getStringExtra("share_ip") ?: hostIp

        if (isHost && ServerHolder.localServer == null) {
            val server = LocalChatServer(applicationContext, port)
            server.start(lifecycleScope, "ALL USER ROOM ($displayName)")
            ServerHolder.localServer = server
        }

        serverBaseUrl = "http://$hostIp:$port"
        val shareUrl = "http://$shareIp:$port"

        binding.tvRoomTitle.text = "ALL USER ROOM"
        binding.tvWebUrl.text = "Browser: $shareUrl"

        binding.btnCopyWebUrl.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Chat LAN URL", shareUrl))
            Toast.makeText(this, "Alamat disalin!", Toast.LENGTH_SHORT).show()
        }

        chatAdapter = ChatAdapter(
            myUserId = userId,
            serverBaseUrl = serverBaseUrl,
            scope = lifecycleScope,
            onPhotoClick = { imageUrl -> showFullscreenPhoto(imageUrl) },
            onVideoClick = { videoUrl -> showFullscreenVideo(videoUrl) },
            onMessageLongClick = { msg -> showMessageActionsDialog(msg) }
        )
        binding.rvMessages.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        binding.rvMessages.adapter = chatAdapter

        binding.btnBack.setOnClickListener {
            val lobby = Intent(this, MainActivity::class.java).apply {
                putExtra("force_lobby", true)
            }
            startActivity(lobby)
            finish()
        }
        binding.btnAttachPhoto.setOnClickListener { showMediaPickerChoice() }
        binding.btnSticker.setOnClickListener { showStickerPickerDialog() }
        binding.btnRemovePhoto.setOnClickListener {
            pendingPhotoUrl = ""
            pendingVideoUrl = ""
            binding.pendingPhotoBar.visibility = View.GONE
        }
        binding.btnCancelReply.setOnClickListener {
            replyToMessage = null
            binding.replyBar.visibility = View.GONE
        }
        binding.btnSend.setOnClickListener { sendMessage() }
        binding.btnGroupsDm.setOnClickListener { showGroupsAndDmDialog() }
        binding.btnOnlineUsers.setOnClickListener { showOnlineUsersDialog() }
        binding.btnEditProfile.setOnClickListener { pickNewAvatarLauncher.launch("image/*") }

        connectWebSocket()
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        super.onPause()
        isForeground = false
    }

    private fun showMediaPickerChoice() {
        val opts = arrayOf("📷 Kirim Foto", "🎥 Kirim Video")
        AlertDialog.Builder(this)
            .setTitle("Pilih Media")
            .setItems(opts) { _, which ->
                if (which == 0) pickChatPhotoLauncher.launch("image/*")
                else pickChatVideoLauncher.launch("video/*")
            }
            .show()
    }

    private fun showStickerPickerDialog() {
        AlertDialog.Builder(this)
            .setTitle("Pilih Stiker")
            .setItems(stickers) { _, which ->
                sendMessage(sticker = stickers[which])
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showMessageActionsDialog(msg: ChatMessage) {
        val options = mutableListOf("↩ Balas Pesan", "😊 Kasih Reaksi")
        if (msg.userId == userId) {
            options.add("🗑 Hapus Pesan")
        }
        AlertDialog.Builder(this)
            .setTitle("Aksi Pesan")
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> {
                        replyToMessage = msg
                        binding.replyBar.visibility = View.VISIBLE
                        binding.tvReplyTargetName.text = "Membalas ${msg.name.ifBlank { "User" }}"
                        binding.tvReplyTargetText.text = when {
                            msg.sticker.isNotBlank() -> "Stiker ${msg.sticker}"
                            msg.videoUrl.isNotBlank() -> "🎥 Video"
                            msg.imageUrl.isNotBlank() -> "📷 Foto"
                            else -> msg.text
                        }
                    }
                    1 -> showReactionPicker(msg)
                    2 -> {
                        val payload = JSONObject().apply {
                            put("type", "delete_message")
                            put("messageId", msg.id)
                            put("roomId", msg.roomId)
                        }.toString()
                        wsClient?.send(lifecycleScope, payload)
                    }
                }
            }
            .show()
    }

    private fun showReactionPicker(msg: ChatMessage) {
        AlertDialog.Builder(this)
            .setTitle("Pilih Reaksi")
            .setItems(reactionsList) { _, which ->
                val payload = JSONObject().apply {
                    put("type", "react_message")
                    put("messageId", msg.id)
                    put("roomId", msg.roomId)
                    put("emoji", reactionsList[which])
                }.toString()
                wsClient?.send(lifecycleScope, payload)
            }
            .show()
    }

    private fun connectWebSocket() {
        wsClient?.disconnect()
        wsClient = WebSocketClient(
            host = hostIp,
            port = port,
            onConnected = {
                isConnected = true
                autoScanJob?.cancel()
                runOnUiThread {
                    binding.tvSubtitleInfo.text = "● Terhubung WiFi LAN"
                }
                lifecycleScope.launch {
                    if (avatarUriString.isNotBlank() && uploadedAvatarUrl.isBlank()) {
                        val uploaded = ImageUploader.uploadImageUri(
                            this@ChatActivity,
                            serverBaseUrl,
                            Uri.parse(avatarUriString),
                            400
                        )
                        if (uploaded != null) uploadedAvatarUrl = uploaded
                    }
                    val joinJson = JSONObject().apply {
                        put("type", "join")
                        put("userId", userId)
                        put("deviceId", deviceId)
                        put("name", displayName)
                        put("avatarUrl", uploadedAvatarUrl)
                        put("platform", "android")
                    }.toString()
                    wsClient?.send(lifecycleScope, joinJson)
                }
            },
            onMessage = { raw ->
                runOnUiThread { handleServerMessage(raw) }
            },
            onDisconnected = {
                isConnected = false
                runOnUiThread {
                    binding.tvSubtitleInfo.text = if (isHost) "Server terhenti" else "Mencari Host di WiFi..."
                }
                if (!isHost && !isFinishing && !isDestroyed) {
                    autoDiscoverAndReconnect()
                }
            }
        )
        wsClient?.connect(lifecycleScope)
    }

    private fun autoDiscoverAndReconnect() {
        if (autoScanJob?.isActive == true) return
        autoScanJob = UdpDiscovery.scanRooms(this, lifecycleScope, port) { room ->
            if (!isConnected) {
                hostIp = room.ipAddress
                serverBaseUrl = "http://$hostIp:$port"
                getSharedPreferences("chatlan_prefs", MODE_PRIVATE).edit()
                    .putString("last_host_ip", hostIp)
                    .apply()
                runOnUiThread {
                    binding.tvWebUrl.text = "Browser: http://$hostIp:$port"
                    connectWebSocket()
                }
            }
        }
    }

    private fun handleServerMessage(raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (json.optString("type")) {
            "error" -> {
                Toast.makeText(this, json.optString("message"), Toast.LENGTH_LONG).show()
            }
            "history" -> {
                messagesByRoom.clear()
                parseMessages(json.optJSONArray("messages")).forEach { m ->
                    messagesByRoom.getOrPut(m.roomId) { mutableListOf() }.add(m)
                }
                parseGroups(json.optJSONArray("groups"))
                updateUsersList(json.optJSONArray("users"))
                switchRoom(activeRoomId, binding.tvRoomTitle.text.toString(), activeTargetUserId)
            }
            "groups" -> {
                parseGroups(json.optJSONArray("groups"))
            }
            "users" -> {
                updateUsersList(json.optJSONArray("users"))
            }
            "chat" -> {
                val msg = parseSingleMessage(json)
                messagesByRoom.getOrPut(msg.roomId) { mutableListOf() }.add(msg)
                if (msg.roomId == activeRoomId) {
                    chatAdapter.addMessage(msg)
                    binding.rvMessages.scrollToPosition(chatAdapter.itemCount - 1)
                } else {
                    unreadByRoom[msg.roomId] = (unreadByRoom[msg.roomId] ?: 0) + 1
                    updateUnreadBadge()
                }
                if (msg.userId != userId && (!isForeground || msg.roomId != activeRoomId)) {
                    showWindowNotification(msg)
                }
            }
            "delete_message" -> {
                val rId = json.optString("roomId", "general")
                val msgId = json.optString("messageId", "")
                messagesByRoom[rId]?.removeAll { it.id == msgId }
                if (rId == activeRoomId) {
                    chatAdapter.setMessages(messagesByRoom[rId] ?: emptyList())
                }
            }
            "react_message" -> {
                val rId = json.optString("roomId", "general")
                val msgId = json.optString("messageId", "")
                val reactMap = parseReactions(json.optJSONObject("reactions"))
                val list = messagesByRoom[rId]
                val idx = list?.indexOfFirst { it.id == msgId } ?: -1
                if (list != null && idx >= 0) {
                    list[idx] = list[idx].copy(reactions = reactMap)
                    if (rId == activeRoomId) {
                        chatAdapter.setMessages(list)
                    }
                }
            }
            "system" -> {
                val msg = ChatMessage(
                    roomId = "general",
                    type = "system",
                    text = json.optString("text"),
                    timestamp = json.optLong("timestamp", System.currentTimeMillis())
                )
                messagesByRoom.getOrPut("general") { mutableListOf() }.add(msg)
                if (activeRoomId == "general") {
                    chatAdapter.addMessage(msg)
                    binding.rvMessages.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }
    }

    private fun parseReactions(obj: JSONObject?): Map<String, List<String>> {
        if (obj == null) return emptyMap()
        val map = mutableMapOf<String, List<String>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.optJSONArray(k) ?: continue
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                list.add(arr.optString(i))
            }
            if (list.isNotEmpty()) map[k] = list
        }
        return map
    }

    private fun parseSingleMessage(o: JSONObject): ChatMessage {
        return ChatMessage(
            id = o.optString("id"),
            roomId = o.optString("roomId", "general").ifBlank { "general" },
            type = "chat",
            userId = o.optString("userId"),
            name = o.optString("name"),
            avatarUrl = o.optString("avatarUrl"),
            text = o.optString("text"),
            imageUrl = o.optString("imageUrl"),
            videoUrl = o.optString("videoUrl"),
            sticker = o.optString("sticker"),
            replyToId = o.optString("replyToId"),
            replyToName = o.optString("replyToName"),
            replyToText = o.optString("replyToText"),
            reactions = parseReactions(o.optJSONObject("reactions")),
            timestamp = o.optLong("timestamp", System.currentTimeMillis())
        )
    }

    private fun parseGroups(arr: JSONArray?) {
        if (arr == null || arr.length() == 0) return
        groupsList.clear()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            groupsList.add(ChatGroup(o.optString("id"), o.optString("name")))
        }
    }

    private fun parseMessages(arr: JSONArray?): List<ChatMessage> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ChatMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(parseSingleMessage(o))
        }
        return list
    }

    private fun updateUsersList(arr: JSONArray?) {
        onlineUsers.clear()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                onlineUsers.add(
                    ChatUser(
                        userId = o.optString("userId"),
                        name = o.optString("name"),
                        avatarUrl = o.optString("avatarUrl"),
                        platform = o.optString("platform", "web")
                    )
                )
            }
        }
        binding.btnOnlineUsers.text = "👥 ${onlineUsers.size}"
    }

    private fun sendMessage(sticker: String = "") {
        val text = if (sticker.isEmpty()) binding.etMessage.text.toString().trim() else ""
        if (text.isEmpty() && pendingPhotoUrl.isEmpty() && pendingVideoUrl.isEmpty() && sticker.isEmpty()) return

        val rep = replyToMessage
        val repSnippet = when {
            rep == null -> ""
            rep.sticker.isNotBlank() -> "Stiker ${rep.sticker}"
            rep.videoUrl.isNotBlank() -> "🎥 Video"
            rep.imageUrl.isNotBlank() -> "📷 Foto"
            else -> rep.text
        }

        val payload = JSONObject().apply {
            put("type", "chat")
            put("roomId", activeRoomId)
            put("targetUserId", activeTargetUserId)
            put("userId", userId)
            put("name", displayName)
            put("avatarUrl", uploadedAvatarUrl)
            put("text", text)
            put("imageUrl", pendingPhotoUrl)
            put("videoUrl", pendingVideoUrl)
            put("sticker", sticker)
            put("replyToId", rep?.id ?: "")
            put("replyToName", rep?.name ?: "")
            put("replyToText", repSnippet)
            put("timestamp", System.currentTimeMillis())
        }.toString()

        wsClient?.send(lifecycleScope, payload)
        if (sticker.isEmpty()) {
            binding.etMessage.setText("")
            pendingPhotoUrl = ""
            pendingVideoUrl = ""
            binding.pendingPhotoBar.visibility = View.GONE
        }
        replyToMessage = null
        binding.replyBar.visibility = View.GONE
    }

    private fun sendProfileUpdate() {
        val payload = JSONObject().apply {
            put("type", "update_profile")
            put("userId", userId)
            put("name", displayName)
            put("avatarUrl", uploadedAvatarUrl)
        }.toString()
        wsClient?.send(lifecycleScope, payload)
    }

    private fun getDmRoomId(u1: String, u2: String): String {
        val sorted = listOf(u1, u2).sorted()
        return "dm_${sorted[0]}__${sorted[1]}"
    }

    private fun switchRoom(roomId: String, title: String, targetUserId: String) {
        activeRoomId = roomId
        activeTargetUserId = targetUserId
        unreadByRoom[roomId] = 0
        binding.tvRoomTitle.text = title
        val list = messagesByRoom[roomId] ?: emptyList()
        chatAdapter.setMessages(list)
        if (list.isNotEmpty()) {
            binding.rvMessages.scrollToPosition(list.size - 1)
        }
        updateUnreadBadge()
    }

    private fun updateUnreadBadge() {
        val totalUnread = unreadByRoom.entries.filter { it.key != activeRoomId }.sumOf { it.value }
        binding.btnGroupsDm.text = if (totalUnread > 0) "💬 Grup/DM ($totalUnread)" else "💬 Grup/DM"
    }

    private fun showGroupsAndDmDialog() {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        groupsList.forEach { g ->
            val unread = unreadByRoom[g.id] ?: 0
            val badge = if (unread > 0 && g.id != activeRoomId) " [$unread baru]" else ""
            val activeMark = if (g.id == activeRoomId) " ✓" else ""
            labels.add("📢 Grup: ${g.name}$badge$activeMark")
            actions.add { switchRoom(g.id, g.name, "") }
        }

        onlineUsers.filter { it.userId != userId }.forEach { u ->
            val dmId = getDmRoomId(userId, u.userId)
            val unread = unreadByRoom[dmId] ?: 0
            val badge = if (unread > 0 && dmId != activeRoomId) " [$unread baru]" else ""
            val activeMark = if (dmId == activeRoomId) " ✓" else ""
            labels.add("🔒 Privat: ${u.name}$badge$activeMark")
            actions.add { switchRoom(dmId, "🔒 ${u.name}", u.userId) }
        }

        AlertDialog.Builder(this)
            .setTitle("Pilih Grup atau Chat Privat")
            .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
            .setNeutralButton("+ Buat Grup Baru") { _, _ -> showCreateGroupDialog() }
            .setNegativeButton("Tutup", null)
            .show()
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
                    wsClient?.send(lifecycleScope, payload)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showOnlineUsersDialog() {
        var dialog: AlertDialog? = null
        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ChatActivity)
            adapter = OnlineUsersAdapter(onlineUsers.toList(), serverBaseUrl, lifecycleScope) { user ->
                if (user.userId != userId) {
                    val dmId = getDmRoomId(userId, user.userId)
                    switchRoom(dmId, "🔒 ${user.name}", user.userId)
                    dialog?.dismiss()
                }
            }
            setPadding(0, 16, 0, 16)
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Pengguna Online (${onlineUsers.size})")
            .setView(rv)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun showFullscreenPhoto(imageUrl: String) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val iv = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { dialog.dismiss() }
        }
        ImageUploader.loadInto(lifecycleScope, serverBaseUrl, imageUrl, iv)
        dialog.setContentView(iv)
        dialog.show()
    }

    private fun showFullscreenVideo(videoUrl: String) {
        val fullUrl = if (videoUrl.startsWith("http")) videoUrl else "$serverBaseUrl$videoUrl"
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val vv = VideoView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setVideoURI(Uri.parse(fullUrl))
            val mc = MediaController(this@ChatActivity)
            mc.setAnchorView(this)
            setMediaController(mc)
            setOnPreparedListener { start() }
        }
        dialog.setContentView(vv)
        dialog.show()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                "chatlan_messages",
                "Pesan Chat LAN",
                NotificationManager.IMPORTANCE_HIGH
            )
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
            Intent(this, ChatActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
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

    override fun onDestroy() {
        super.onDestroy()
        autoScanJob?.cancel()
        wsClient?.disconnect()
        if (isHost) {
            ServerHolder.stopServer()
        }
    }
}
