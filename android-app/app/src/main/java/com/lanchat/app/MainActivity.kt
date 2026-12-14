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
import com.lanchat.app.databinding.ActivityMainBinding
import com.lanchat.app.ui.AppStrings
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var selectedAvatarUri: String = ""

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
        AppStrings.applySavedTheme(this)
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }

        if (!prefs.contains("device_id")) {
            prefs.edit().putString("device_id", deviceId).apply()
        }
        if (!prefs.contains("user_id")) {
            prefs.edit().putString("user_id", "and_${deviceId.take(10)}").apply()
        }

        // Jika sudah terdaftar, langsung masuk ke Beranda tanpa login ulang
        val isRegistered = prefs.getBoolean("account_registered", false)
        val savedFirst = prefs.getString("first_name", "") ?: ""
        if (isRegistered && savedFirst.isNotEmpty()) {
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.etFirstName.hint = AppStrings.tr(this, "first_name")
        binding.etLastName.hint = AppStrings.tr(this, "last_name")
        binding.btnContinue.text = AppStrings.tr(this, "continue_btn")

        selectedAvatarUri = prefs.getString("avatar_uri", "") ?: ""
        if (selectedAvatarUri.isNotBlank()) {
            runCatching {
                binding.ivProfilePreview.setImageURI(Uri.parse(selectedAvatarUri))
                binding.tvAvatarHint.visibility = View.GONE
            }
        }

        binding.avatarPickerContainer.setOnClickListener {
            pickAvatarLauncher.launch("image/*")
        }

        binding.btnContinue.setOnClickListener {
            val fn = binding.etFirstName.text.toString().trim()
            val ln = binding.etLastName.text.toString().trim()
            if (fn.isEmpty()) {
                Toast.makeText(this, "Masukkan Nama Depan terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit()
                .putString("first_name", fn)
                .putString("last_name", ln)
                .putBoolean("account_registered", true)
                .apply()

            startActivity(Intent(this, HomeActivity::class.java))
            finish()
        }
    }
}
