package com.lanchat.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.lanchat.app.databinding.ActivityMainBinding
import com.lanchat.app.network.LocalChatServer
import com.lanchat.app.network.ServerHolder
import com.lanchat.app.network.UdpDiscovery
import com.lanchat.app.ui.RoomAdapter
import kotlinx.coroutines.Job
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var roomAdapter: RoomAdapter
    private var scanJob: Job? = null
    private var selectedAvatarUri: String = ""
    private var isIpLocked: Boolean = false
    private lateinit var deviceId: String

    private val prefs by lazy { getSharedPreferences("chatlan_prefs", MODE_PRIVATE) }

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            selectedAvatarUri = uri.toString()
            prefs.edit().putString("avatar_uri", selectedAvatarUri).apply()
            binding.ivProfilePreview.setImageURI(uri)
            binding.tvAvatarHint.visibility = View.GONE
        }
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    @SuppressLint("HardwareIds")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }

        val userId = prefs.getString("user_id", null) ?: "and_${deviceId.take(10)}".also {
            prefs.edit().putString("user_id", it).apply()
        }

        // 1 HP = 1 Akun
        val isRegistered = prefs.getBoolean("account_registered", false)
        val savedFirst = prefs.getString("first_name", "") ?: ""
        val savedLast = prefs.getString("last_name", "") ?: ""
        val forceLobby = intent.getBooleanExtra("force_lobby", false)

        if (isRegistered && savedFirst.isNotEmpty() && !forceLobby) {
            val fullName = "$savedFirst $savedLast".trim()
            val lastMode = prefs.getString("last_mode", "client") ?: "client"
            val isHost = lastMode == "host"
            val currentIp = if (prefs.getBoolean("is_ip_locked", false)) {
                prefs.getString("locked_ip", UdpDiscovery.getLocalWifiIpAddress()) ?: "127.0.0.1"
            } else {
                UdpDiscovery.getLocalWifiIpAddress()
            }
            val hostIp = if (isHost) "127.0.0.1" else (prefs.getString("last_host_ip", currentIp) ?: currentIp)
            val shareIp = if (isHost) currentIp else hostIp
            val savedAvatar = prefs.getString("avatar_uri", "") ?: ""

            val chatIntent = Intent(this, ChatActivity::class.java).apply {
                putExtra("user_id", userId)
                putExtra("device_id", deviceId)
                putExtra("display_name", fullName)
                putExtra("avatar_uri", savedAvatar)
                putExtra("host_ip", hostIp)
                putExtra("port", 8080)
                putExtra("is_host", isHost)
                putExtra("share_ip", shareIp)
            }
            startActivity(chatIntent)
            finish()
            return
        }

        binding.etFirstName.setText(savedFirst)
        binding.etLastName.setText(savedLast)
        if (isRegistered && savedFirst.isNotEmpty()) {
            binding.etFirstName.isEnabled = false
            binding.etLastName.isEnabled = false
            binding.tvAccountLocked.visibility = View.VISIBLE
        }

        selectedAvatarUri = prefs.getString("avatar_uri", "") ?: ""
        if (selectedAvatarUri.isNotBlank()) {
            runCatching {
                binding.ivProfilePreview.setImageURI(Uri.parse(selectedAvatarUri))
                binding.tvAvatarHint.visibility = View.GONE
            }
        }

        // IP Lock / Auto state
        isIpLocked = prefs.getBoolean("is_ip_locked", false)
        updateIpUi()

        binding.btnRefreshIp.setOnClickListener {
            if (isIpLocked) {
                Toast.makeText(this, "IP sedang dikunci. Unlock dulu untuk deteksi otomatis.", Toast.LENGTH_SHORT).show()
            } else {
                refreshLocalIp()
                Toast.makeText(this, "Alamat IP WiFi diperbarui", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnLockIp.setOnClickListener {
            isIpLocked = !isIpLocked
            if (isIpLocked) {
                val customIp = binding.etHostIpConfig.text.toString().trim().ifEmpty {
                    UdpDiscovery.getLocalWifiIpAddress()
                }
                prefs.edit()
                    .putBoolean("is_ip_locked", true)
                    .putString("locked_ip", customIp)
                    .apply()
            } else {
                prefs.edit().putBoolean("is_ip_locked", false).apply()
            }
            updateIpUi()
        }

        roomAdapter = RoomAdapter { room ->
            joinRoom(userId, room.ipAddress, room.port, isHost = false, shareIp = room.ipAddress)
        }
        binding.rvDiscoveredRooms.layoutManager = LinearLayoutManager(this)
        binding.rvDiscoveredRooms.adapter = roomAdapter

        binding.avatarPickerContainer.setOnClickListener {
            pickAvatarLauncher.launch("image/*")
        }

        binding.btnCreateHost.setOnClickListener {
            val fullName = saveAndValidateAccount() ?: return@setOnClickListener
            val shareIp = if (isIpLocked) {
                binding.etHostIpConfig.text.toString().trim().ifEmpty { UdpDiscovery.getLocalWifiIpAddress() }
            } else {
                // Otomatis bikin/ambil alamat IP WiFi terbaru saat login
                UdpDiscovery.getLocalWifiIpAddress().also {
                    binding.etHostIpConfig.setText(it)
                    binding.tvLocalIpInfo.text = "Web Browser: http://$it:8080"
                }
            }

            ServerHolder.stopServer()
            val server = LocalChatServer(applicationContext, 8080)
            server.start(lifecycleScope, "ALL USER ROOM ($fullName)")
            ServerHolder.localServer = server

            joinRoom(userId, "127.0.0.1", 8080, isHost = true, shareIp = shareIp)
        }

        binding.btnScanRooms.setOnClickListener { startRoomScan() }

        binding.btnJoinManual.setOnClickListener {
            val ip = binding.etManualIp.text.toString().trim()
            if (ip.isEmpty()) {
                Toast.makeText(this, "Masukkan IP Host", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            joinRoom(userId, ip, 8080, isHost = false, shareIp = ip)
        }

        startRoomScan()
    }

    override fun onResume() {
        super.onResume()
        if (!isIpLocked) {
            refreshLocalIp()
        }
    }

    private fun updateIpUi() {
        if (isIpLocked) {
            val locked = prefs.getString("locked_ip", UdpDiscovery.getLocalWifiIpAddress()) ?: "127.0.0.1"
            binding.etHostIpConfig.setText(locked)
            binding.etHostIpConfig.isEnabled = true
            binding.btnLockIp.text = "🔒 Locked"
            binding.tvLocalIpInfo.text = "Web Browser (Terkunci): http://$locked:8080"
        } else {
            binding.etHostIpConfig.isEnabled = false
            binding.btnLockIp.text = "🔓 Auto"
            refreshLocalIp()
        }
    }

    private fun refreshLocalIp() {
        val localIp = UdpDiscovery.getLocalWifiIpAddress()
        binding.etHostIpConfig.setText(localIp)
        binding.tvLocalIpInfo.text = "Web Browser: http://$localIp:8080"
    }

    private fun saveAndValidateAccount(): String? {
        val fn = binding.etFirstName.text.toString().trim()
        val ln = binding.etLastName.text.toString().trim()
        if (fn.isEmpty()) {
            Toast.makeText(this, "Masukkan Nama Depan terlebih dahulu", Toast.LENGTH_SHORT).show()
            return null
        }
        val fullName = "$fn $ln".trim()
        prefs.edit()
            .putString("first_name", fn)
            .putString("last_name", ln)
            .putBoolean("account_registered", true)
            .apply()
        binding.etFirstName.isEnabled = false
        binding.etLastName.isEnabled = false
        binding.tvAccountLocked.visibility = View.VISIBLE
        return fullName
    }

    private fun startRoomScan() {
        scanJob?.cancel()
        roomAdapter.clear()
        binding.tvNoRooms.visibility = View.VISIBLE
        binding.tvNoRooms.text = "Memindai room di jaringan WiFi..."

        scanJob = UdpDiscovery.scanRooms(this, lifecycleScope) { room ->
            runOnUiThread {
                binding.tvNoRooms.visibility = View.GONE
                roomAdapter.addOrUpdateRoom(room)
            }
        }
    }

    private fun joinRoom(userId: String, hostIp: String, port: Int, isHost: Boolean, shareIp: String) {
        val fullName = saveAndValidateAccount() ?: return
        prefs.edit()
            .putString("last_mode", if (isHost) "host" else "client")
            .putString("last_host_ip", hostIp)
            .apply()

        val intent = Intent(this, ChatActivity::class.java).apply {
            putExtra("user_id", userId)
            putExtra("device_id", deviceId)
            putExtra("display_name", fullName)
            putExtra("avatar_uri", selectedAvatarUri)
            putExtra("host_ip", hostIp)
            putExtra("port", port)
            putExtra("is_host", isHost)
            putExtra("share_ip", shareIp)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        scanJob?.cancel()
    }
}
