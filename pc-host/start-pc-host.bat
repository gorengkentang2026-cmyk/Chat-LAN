@echo off
title Chat LAN - Web & Android WiFi Server
echo Memulai server Chat LAN di WiFi lokal...
python "%~dp0server.py"
if errorlevel 1 (
    echo.
    echo [!] Python 3 tidak ditemukan. Pastikan Python 3 terpasang atau gunakan HP Android sebagai Host.
    pause
)
