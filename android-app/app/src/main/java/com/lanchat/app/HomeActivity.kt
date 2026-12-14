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
import android.widget.Button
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
import com.lanchat.app.network.UdpDiscovery
import com.lanchat.app.ui.AppStrings
import com.lanchat.app.ui.ConversationAdapter
import com.lanchat.app.ui.ConversationItem
import kotlinx.coroutines.launch
import org.json.JSONObject

class HomeActivity : AppCompatActivity(), ChatClientManager.Listener {

    private lateinit var binding: ActivityHomeBinding
    private lateinit var adapter: ConversationAdapter
    private var isForeground = true
    private var searchQuery = ""

    private var pendingNewGroupAvatarUrl = ""
    private var pendingNewGroupPhotoLabel: TextView? = null
    private var pendingEditGroupId: String = ""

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

    private val pickGroupPhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            pendingNewGroupPhotoLabel?.text = "⏳ Uploading..."
            lifecycleScope.launch {
                val url = ImageUploader.uploadImageUri(this@HomeActivity, ChatClientManager.serverBaseUrl, uri, 400)
                if (url != null) {
                    pendingNewGroupAvatarUrl = url
                    pendingNewGroupPhotoLabel?.text = AppStrings.tr(this@HomeActivity, "group_photo_ready")
                } else {
                    pendingNewGroupPhotoLabel?.text = AppStrings.tr(this@HomeActivity, "pick_group_photo")
                }
            }
        }
    }

    private val pickEditGroupPhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && pendingEditGroupId.isNotEmpty()) {
            val gId = pendingEditGroupId
            lifecycleScope.launch {
                val url = ImageUploader.uploadImageUri(this@HomeActivity, ChatClientManager.serverBaseUrl, uri, 400)
                if (url != null) {
                    ChatClientManager.updateGroupAvatar(this@HomeActivity, gId, url)
                    Toast.makeText(this@HomeActivity, "Foto grup diperbarui", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppStrings.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        createNotificationChannel()

        binding.etSearchChat.hint = AppStrings.tr(this, "search_hint")
        binding.fabNewGroup.text = AppStrings.tr(this, "new_group_btn")
        binding.btnWifiSettings.text = AppStrings.tr(this, "settings_btn")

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
            scope = lifecycleScope,
            onClick = { item ->
                val intent = Intent(this, ChatActivity::class.java).apply {
                    putExtra("room_id", item.roomId)
                    putExtra("room_title", item.title)
                    putExtra("target_user_id", item.targetUserId)
                }
                startActivity(intent)
            },
            onLongClick = { item -> showConversationOptionsDialog(item) }
        )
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
        binding.btnWifiSettings.setOnClickListener { showMainSettingsDialog() }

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

        ChatClientManager.groupsList.forEach { g ->
            val msgs = ChatClientManager.messagesByRoom[g.id].orEmpty()
            val last = msgs.lastOrNull()
            val subtitle = formatLastMessage(last, if (g.id == "general") "Grup utama semua pengguna WiFi" else "Grup Chat")
            list.add(
                ConversationItem(
                    roomId = g.id,
                    title = g.name,
                    subtitle = subtitle,
                    avatarUrl = g.avatarUrl,
                    isGroup = true,
                    isOnline = true,
                    targetUserId = "",
                    unreadCount = ChatClientManager.unreadByRoom[g.id] ?: 0,
                    lastTimestamp = last?.timestamp ?: 0L
                )
            )
        }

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

    private fun showConversationOptionsDialog(item: ConversationItem) {
        val actions = mutableListOf<String>()
        val callbacks = mutableListOf<() -> Unit>()

        if (item.isGroup && item.roomId != "general") {
            actions.add(AppStrings.tr(this, "change_group_photo"))
            callbacks.add {
                pendingEditGroupId = item.roomId
                pickEditGroupPhotoLauncher.launch("image/*")
            }
        }

        actions.add(AppStrings.tr(this, "clear_chat_action"))
        callbacks.add {
            AlertDialog.Builder(this)
                .setTitle(AppStrings.tr(this, "delete_chat_title"))
                .setMessage(AppStrings.tr(this, "delete_chat_msg"))
                .setPositiveButton(AppStrings.tr(this, "delete")) { _, _ ->
                    ChatClientManager.clearRoomHistory(this, item.roomId)
                }
                .setNegativeButton(AppStrings.tr(this, "cancel"), null)
                .show()
        }

        if (item.isGroup && item.roomId != "general") {
            actions.add("🗑 " + AppStrings.tr(this, "delete_group_title").removeSuffix("?"))
            callbacks.add {
                AlertDialog.Builder(this)
                    .setTitle(AppStrings.tr(this, "delete_group_title"))
                    .setMessage(AppStrings.tr(this, "delete_group_msg"))
                    .setPositiveButton(AppStrings.tr(this, "delete")) { _, _ ->
                        ChatClientManager.deleteGroup(this, item.roomId)
                    }
                    .setNegativeButton(AppStrings.tr(this, "cancel"), null)
                    .show()
            }
        }

        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(actions.toTypedArray()) { _, which -> callbacks[which].invoke() }
            .show()
    }

    private fun showCreateGroupDialog() {
        pendingNewGroupAvatarUrl = ""
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val input = EditText(this).apply {
            hint = AppStrings.tr(this@HomeActivity, "create_group_hint")
        }
        val btnPickPhoto = Button(this).apply {
            text = AppStrings.tr(this@HomeActivity, "pick_group_photo")
            isAllCaps = false
            setOnClickListener { pickGroupPhotoLauncher.launch("image/*") }
        }
        pendingNewGroupPhotoLabel = btnPickPhoto
        container.addView(input)
        container.addView(btnPickPhoto)

        AlertDialog.Builder(this)
            .setTitle(AppStrings.tr(this, "create_group_title"))
            .setView(container)
            .setPositiveButton(AppStrings.tr(this, "create")) { _, _ ->
                val gName = input.text.toString().trim()
                if (gName.isNotEmpty()) {
                    ChatClientManager.createGroupManually(this, gName, pendingNewGroupAvatarUrl)
                }
            }
            .setNegativeButton(AppStrings.tr(this, "cancel"), null)
            .show()
    }

    private fun showMainSettingsDialog() {
        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0"

        val themeLabel = if (AppStrings.isLightMode(this)) {
            AppStrings.tr(this, "theme_light")
        } else {
            AppStrings.tr(this, "theme_dark")
        }
        val langLabel = if (AppStrings.isEnglish(this)) {
            AppStrings.tr(this, "lang_en")
        } else {
            AppStrings.tr(this, "lang_id")
        }

        val items = arrayOf(
            themeLabel,
            langLabel,
            AppStrings.tr(this, "wifi_settings"),
            "ℹ Chat LAN v$versionName"
        )

        AlertDialog.Builder(this)
            .setTitle(AppStrings.tr(this, "settings_title"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val nextTheme = if (AppStrings.isLightMode(this)) "dark" else "light"
                        prefs.edit().putString("theme_mode", nextTheme).apply()
                        AppStrings.applySavedTheme(this)
                        recreate()
                    }
                    1 -> {
                        val nextLang = if (AppStrings.isEnglish(this)) "id" else "en"
                        prefs.edit().putString("app_lang", nextLang).apply()
                        recreate()
                    }
                    2 -> showWifiSettingsDialog()
                }
            }
            .setNegativeButton(AppStrings.tr(this, "close"), null)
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
            text = "IP WiFi: $localIp\nBrowser URL: ${ChatClientManager.shareWebUrl}\nMode: ${if (ChatClientManager.isHost) "Host WiFi" else "Client"}"
            textSize = 13f
        }
        val etIp = EditText(this).apply {
            setText(if (isLocked) lockedIp else localIp)
            hint = "IP WiFi / Host"
        }
        container.addView(tvInfo)
        container.addView(etIp)

        val options = arrayOf(
            "📋 Salin URL Web Browser",
            "🔄 Refresh IP & Pindai Ulang WiFi",
            if (isLocked) "🔓 Unlock IP (Auto)" else "🔒 Lock IP",
            "📡 Jadikan HP Ini sebagai Host WiFi",
            "🔗 Gabung Manual ke IP di Atas"
        )

        AlertDialog.Builder(this)
            .setTitle("WiFi & LAN IP")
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
            .setNegativeButton(AppStrings.tr(this, "close"), null)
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
