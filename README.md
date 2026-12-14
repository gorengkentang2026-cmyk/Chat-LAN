# VeloChat LAN — Aplikasi Chatting Android (Kotlin Murni) & Web Browser Tanpa Internet

Aplikasi chatting multi-user lintas platform (**Android Kotlin Murni** & **Web Browser**) yang berjalan 100% di jaringan **WiFi yang sama tanpa koneksi internet**.

## Fitur Utama
- **Android Kotlin Murni**: Dibangun menggunakan Kotlin + Android SDK + Coroutines (`ServerSocket`, `Socket` RFC 6455 WebSocket, `DatagramSocket` UDP Discovery, `Bitmap` compressor) tanpa ketergantungan framework hybrid atau library pihak ketiga yang berat.
- **Web Browser Client Modern**: Tampilan *dark glassmorphism* elegan & responsif (desktop dan HP) yang disajikan langsung oleh aplikasi Android Host atau PC Host — tanpa CDN eksternal sehingga tetap berjalan 100% offline.
- **Multi-User Real-Time**: Banyak perangkat Android dan Web Browser bisa bergabung ke room yang sama secara bersamaan.
- **Upload Foto di Chat**: Kirim foto dari galeri Android, pilih file di browser, atau *paste* gambar (`Ctrl+V`) dengan kompresi otomatis agar ringan di WiFi lokal, lengkap dengan preview layar penuh (*lightbox*).
- **Upload Foto Profil (Avatar)**: Setiap pengguna bisa mengunggah/mengganti foto profil dan nama tampilan secara real-time.
- **Auto-Discovery WiFi (UDP)**: Perangkat Android otomatis mendeteksi room yang aktif di WiFi yang sama tanpa perlu mengetik IP secara manual.

---

## Struktur Proyek
- `android-app/` — Proyek Android Studio (Kotlin murni, Material 3, ViewBinding, Embedded HTTP + WebSocket Server).
- `web-client/` — Antarmuka Web Browser (`index.html`, `styles.css`, `app.js`).
- `pc-host/server.py` — Server opsional berbasis Python 3 (tanpa `pip install`) jika ingin menjadikan PC/Laptop sebagai Host WiFi.

---

## Cara Menjalankan

### Opsi 1: Android sebagai Host & Client (Tanpa PC)
1. Buka folder `android-app/` di **Android Studio**, tunggu Gradle sync selesai, lalu **Run** ke HP Android Anda (atau *Build APK*).
2. Pastikan semua perangkat (HP Android lain, Laptop, iPhone) terhubung ke **WiFi atau Hotspot yang sama** (tidak perlu ada kuota internet).
3. Di HP pertama:
   - Ketuk lingkaran avatar untuk **upload foto profil** dan isi **Nama Tampilan**.
   - Ketuk **Buat Room & Aktifkan Web Server**.
   - Aplikasi akan menampilkan alamat seperti `http://192.168.x.x:8080`.
4. Di HP Android lain:
   - Buka aplikasi **VeloChat LAN**, isi nama & foto profil, lalu ketuk room yang terdeteksi otomatis (atau ketuk **Pindai WiFi** / masukkan IP Host).
5. Di **Web Browser** (Laptop / HP lain):
   - Buka Chrome/Safari/Edge lalu ketik alamat `http://192.168.x.x:8080` yang muncul di HP Host.

### Opsi 2: PC/Laptop sebagai Host (Opsional)
1. Pastikan Python 3 terpasang di PC/Laptop.
2. Jalankan `pc-host/start-pc-host.bat` (klik dua kali di Windows) atau jalankan:
   ```bash
   python pc-host/server.py
   ```
3. Buka alamat `http://<IP-PC>:8080` di browser mana saja, atau gabung dari aplikasi Android VeloChat LAN.

---

## Build APK Android Otomatis via GitHub (Tanpa Android Studio)
Proyek ini sudah dilengkapi workflow GitHub Actions di `.github/workflows/build-android.yml`.
1. Upload / `git push` seluruh folder proyek ini ke repository GitHub Anda (branch `main` atau `master`).
2. Buka tab **Actions** di repository GitHub Anda, lalu pilih workflow **Build Android APK** (bisa juga dijalankan manual lewat tombol **Run workflow**).
3. Setelah selesai (centang hijau), unduh file **VeloChatLAN-debug-apk** di bagian **Artifacts** untuk mendapatkan file `app-debug.apk` siap install di HP Android!
