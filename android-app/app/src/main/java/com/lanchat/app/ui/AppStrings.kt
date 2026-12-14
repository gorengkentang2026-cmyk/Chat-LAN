package com.lanchat.app.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

object AppStrings {
    fun applySavedTheme(context: Context) {
        val prefs = context.getSharedPreferences("chatlan_prefs", Context.MODE_PRIVATE)
        val isLight = prefs.getString("theme_mode", "dark") == "light"
        AppCompatDelegate.setDefaultNightMode(
            if (isLight) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        )
    }

    fun isEnglish(context: Context): Boolean {
        val prefs = context.getSharedPreferences("chatlan_prefs", Context.MODE_PRIVATE)
        return prefs.getString("app_lang", "id") == "en"
    }

    fun isLightMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences("chatlan_prefs", Context.MODE_PRIVATE)
        return prefs.getString("theme_mode", "dark") == "light"
    }

    fun tr(context: Context, key: String): String {
        val en = isEnglish(context)
        return when (key) {
            "search_hint" -> if (en) "🔍 Search chats, groups, or users..." else "🔍 Cari obrolan, grup, atau pengguna..."
            "new_group_btn" -> if (en) "+ New Group" else "+ Grup Baru"
            "settings_btn" -> if (en) "⚙ Settings" else "⚙ Pengaturan"
            "settings_title" -> if (en) "Settings & WiFi" else "Pengaturan & WiFi"
            "theme_dark" -> if (en) "🌙 Theme: Dark Mode (Tap for Light)" else "🌙 Tema: Dark Mode (Ketuk untuk Light)"
            "theme_light" -> if (en) "☀️ Theme: Light Mode (Tap for Dark)" else "☀️ Tema: Light Mode (Ketuk untuk Dark)"
            "lang_id" -> if (en) "🌐 Language: Indonesian (Tap for English)" else "🌐 Bahasa: Indonesia (Ketuk untuk English)"
            "lang_en" -> if (en) "🌐 Language: English (Tap for Indonesian)" else "🌐 Bahasa: English (Ketuk untuk Indonesia)"
            "wifi_settings" -> if (en) "📡 WiFi & LAN IP Settings" else "📡 Pengaturan WiFi & IP LAN"
            "create_group_title" -> if (en) "Create New Group" else "Buat Grup Baru"
            "create_group_hint" -> if (en) "Group name..." else "Nama grup baru..."
            "pick_group_photo" -> if (en) "📷 Choose Group Photo (Optional)" else "📷 Pilih Foto Profil Grup (Opsional)"
            "group_photo_ready" -> if (en) "✅ Group photo selected" else "✅ Foto grup dipilih"
            "create" -> if (en) "Create" else "Buat"
            "cancel" -> if (en) "Cancel" else "Batal"
            "close" -> if (en) "Close" else "Tutup"
            "delete_group_title" -> if (en) "Delete Group?" else "Hapus Grup?"
            "delete_group_msg" -> if (en) "Are you sure you want to delete this group and all its messages?" else "Yakin ingin menghapus grup ini beserta seluruh riwayat chatnya?"
            "delete_chat_title" -> if (en) "Clear Chat History?" else "Hapus Riwayat Chat?"
            "delete_chat_msg" -> if (en) "Are you sure you want to clear all messages in this chat?" else "Yakin ingin menghapus semua pesan di obrolan ini?"
            "delete_msg_title" -> if (en) "Delete Message?" else "Hapus Pesan?"
            "delete_msg_confirm" -> if (en) "Are you sure you want to delete this message?" else "Yakin ingin menghapus pesan ini?"
            "delete" -> if (en) "Delete" else "Hapus"
            "reply_action" -> if (en) "↩ Reply" else "↩ Balas Pesan"
            "react_action" -> if (en) "😊 Add Reaction" else "😊 Kasih Reaksi"
            "delete_action" -> if (en) "🗑 Delete Message" else "🗑 Hapus Pesan"
            "clear_chat_action" -> if (en) "🧹 Clear Chat History" else "🧹 Hapus Riwayat Chat"
            "change_group_photo" -> if (en) "📷 Change Group Photo" else "📷 Ganti Foto Profil Grup"
            "type_msg_hint" -> if (en) "Type a message..." else "Ketik pesan..."
            "login_subtitle" -> if (en) "Complete your profile to start chatting on the same WiFi" else "Lengkapi profil Anda untuk mulai\nmengobrol di WiFi yang sama"
            "add_avatar" -> if (en) "Add Profile Photo" else "Tambah Foto Profil"
            "first_name" -> if (en) "First Name" else "Nama Depan"
            "last_name" -> if (en) "Last Name (optional)" else "Nama Belakang (opsional)"
            "continue_btn" -> if (en) "Continue" else "Lanjutkan"
            else -> key
        }
    }
}
