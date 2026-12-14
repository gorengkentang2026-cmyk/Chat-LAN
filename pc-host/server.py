#!/usr/bin/env python3
"""
Chat LAN - Optional Zero-Dependency PC Host Server
Menjalankan HTTP + WebSocket (RFC 6455) + UDP Discovery di jaringan WiFi lokal tanpa internet.
"""
import base64
import hashlib
import json
import os
import re
import socket
import struct
import threading
import time
import uuid

HOST = "0.0.0.0"
PORT = 8080
UDP_PORT = 8888

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB_DIR = os.path.join(BASE_DIR, "web-client")
UPLOAD_DIR = os.path.join(BASE_DIR, "pc-host", "uploads")
os.makedirs(UPLOAD_DIR, exist_ok=True)

clients_lock = threading.Lock()
clients = []  # list of dicts: {conn, userId, deviceId, name, avatarUrl, platform}
history = []
device_accounts = {}  # deviceId -> userId
groups = [{"id": "general", "name": "ALL USER ROOM"}]


def get_local_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        ip = s.getsockname()[0]
    except Exception:
        ip = "127.0.0.1"
    finally:
        s.close()
    return ip


def is_dm_participant(room_id, user_id):
    if not room_id.startswith("dm_") or not user_id:
        return False
    return user_id in room_id[3:].split("__")


def ws_send_frame(conn, opcode, payload_bytes):
    header = bytearray()
    header.append(0x80 | (opcode & 0x0F))
    length = len(payload_bytes)
    if length <= 125:
        header.append(length)
    elif length <= 65535:
        header.append(126)
        header.extend(struct.pack("!H", length))
    else:
        header.append(127)
        header.extend(struct.pack("!Q", length))
    conn.sendall(bytes(header) + payload_bytes)


def broadcast_json(obj):
    data = json.dumps(obj).encode("utf-8")
    with clients_lock:
        for c in list(clients):
            try:
                ws_send_frame(c["conn"], 0x1, data)
            except Exception:
                pass


def send_to_dm(room_id, obj):
    data = json.dumps(obj).encode("utf-8")
    with clients_lock:
        for c in list(clients):
            if is_dm_participant(room_id, c["userId"]):
                try:
                    ws_send_frame(c["conn"], 0x1, data)
                except Exception:
                    pass


def build_users_list():
    with clients_lock:
        return [
            {
                "userId": c["userId"],
                "name": c["name"],
                "avatarUrl": c["avatarUrl"],
                "platform": c["platform"],
            }
            for c in clients
            if c["userId"]
        ]


def read_exact(conn, n):
    buf = bytearray()
    while len(buf) < n:
        chunk = conn.recv(n - len(buf))
        if not chunk:
            return None
        buf.extend(chunk)
    return bytes(buf)


def ws_read_frame(conn):
    hdr = read_exact(conn, 2)
    if not hdr:
        return None, None
    b1, b2 = hdr[0], hdr[1]
    opcode = b1 & 0x0F
    masked = (b2 & 0x80) != 0
    length = b2 & 0x7F
    if length == 126:
        ext = read_exact(conn, 2)
        if not ext:
            return None, None
        length = struct.unpack("!H", ext)[0]
    elif length == 127:
        ext = read_exact(conn, 8)
        if not ext:
            return None, None
        length = struct.unpack("!Q", ext)[0]
    mask = read_exact(conn, 4) if masked else None
    payload = bytearray(read_exact(conn, length) or b"")
    if mask:
        for i in range(len(payload)):
            payload[i] ^= mask[i % 4]
    return opcode, bytes(payload)


def send_http(conn, status, ctype, body_bytes):
    status_text = "OK" if status == 200 else "Not Found"
    hdr = (
        f"HTTP/1.1 {status} {status_text}\r\n"
        f"Content-Type: {ctype}\r\n"
        f"Content-Length: {len(body_bytes)}\r\n"
        f"Access-Control-Allow-Origin: *\r\n"
        f"Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
        f"Access-Control-Allow-Headers: Content-Type\r\n"
        f"Connection: close\r\n\r\n"
    ).encode("utf-8")
    conn.sendall(hdr + body_bytes)


def handle_client(conn):
    session = None
    try:
        raw = b""
        while b"\r\n\r\n" not in raw:
            chunk = conn.recv(4096)
            if not chunk:
                conn.close()
                return
            raw += chunk
            if len(raw) > 32768:
                conn.close()
                return

        head, rest = raw.split(b"\r\n\r\n", 1)
        lines = head.decode("utf-8", errors="ignore").split("\r\n")
        parts = lines[0].split(" ")
        if len(parts) < 2:
            conn.close()
            return
        method, full_target = parts[0].upper(), parts[1]
        path = full_target.split("?")[0]
        query = full_target.split("?", 1)[1] if "?" in full_target else ""
        headers = {}
        for line in lines[1:]:
            if ":" in line:
                k, v = line.split(":", 1)
                headers[k.strip().lower()] = v.strip()

        if path == "/ws" and headers.get("upgrade", "").lower() == "websocket":
            key = headers.get("sec-websocket-key", "")
            accept = base64.b64encode(
                hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()
            ).decode()
            resp = (
                "HTTP/1.1 101 Switching Protocols\r\n"
                "Upgrade: websocket\r\n"
                "Connection: Upgrade\r\n"
                f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
            ).encode("utf-8")
            conn.sendall(resp)
            session = {"conn": conn, "userId": "", "deviceId": "", "name": "", "avatarUrl": "", "platform": "web"}
            with clients_lock:
                clients.append(session)

            while True:
                opcode, payload = ws_read_frame(conn)
                if opcode is None or opcode == 0x8:
                    break
                if opcode == 0x9:
                    ws_send_frame(conn, 0xA, payload)
                elif opcode == 0x1:
                    data = json.loads(payload.decode("utf-8"))
                    mtype = data.get("type")
                    if mtype == "join":
                        uid = data.get("userId", str(uuid.uuid4())[:8])
                        dev_id = data.get("deviceId", uid)
                        existing = device_accounts.get(dev_id)
                        if existing and existing != uid:
                            ws_send_frame(
                                conn,
                                0x1,
                                json.dumps({"type": "error", "message": "1 perangkat hanya diizinkan membuat 1 akun."}).encode("utf-8"),
                            )
                            continue
                        device_accounts[dev_id] = uid
                        session["userId"] = uid
                        session["deviceId"] = dev_id
                        session["name"] = data.get("name", "User")
                        session["avatarUrl"] = data.get("avatarUrl", "")
                        session["platform"] = data.get("platform", "web")
                        visible_hist = [
                            m for m in history
                            if not m.get("roomId", "general").startswith("dm_")
                            or is_dm_participant(m.get("roomId", ""), session["userId"])
                        ]
                        ws_send_frame(
                            conn,
                            0x1,
                            json.dumps({
                                "type": "history",
                                "messages": visible_hist,
                                "groups": groups,
                                "users": build_users_list(),
                            }).encode("utf-8"),
                        )
                        broadcast_json({"type": "system", "text": f"{session['name']} bergabung ke ALL USER ROOM"})
                        broadcast_json({"type": "users", "users": build_users_list()})
                    elif mtype == "create_group":
                        gname = data.get("name", "").strip()
                        if gname:
                            groups.append({
                                "id": f"grp_{uuid.uuid4().hex[:8]}",
                                "name": gname,
                                "createdBy": session["userId"],
                            })
                            broadcast_json({"type": "groups", "groups": groups})
                            broadcast_json({"type": "system", "text": f'{session["name"]} membuat grup "{gname}"'})
                    elif mtype == "update_profile":
                        session["name"] = data.get("name", session["name"])
                        session["avatarUrl"] = data.get("avatarUrl", session["avatarUrl"])
                        broadcast_json({"type": "users", "users": build_users_list()})
                    elif mtype == "chat":
                        room_id = data.get("roomId") or "general"
                        msg = {
                            "type": "chat",
                            "id": str(uuid.uuid4())[:8],
                            "roomId": room_id,
                            "targetUserId": data.get("targetUserId", ""),
                            "userId": data.get("userId", session["userId"]),
                            "name": data.get("name", session["name"]),
                            "avatarUrl": data.get("avatarUrl", session["avatarUrl"]),
                            "text": data.get("text", ""),
                            "imageUrl": data.get("imageUrl", ""),
                            "videoUrl": data.get("videoUrl", ""),
                            "sticker": data.get("sticker", ""),
                            "replyToId": data.get("replyToId", ""),
                            "replyToName": data.get("replyToName", ""),
                            "replyToText": data.get("replyToText", ""),
                            "reactions": {},
                            "timestamp": data.get("timestamp", int(time.time() * 1000)),
                        }
                        history.append(msg)
                        if len(history) > 300:
                            history.pop(0)
                        if room_id.startswith("dm_"):
                            send_to_dm(room_id, msg)
                        else:
                            broadcast_json(msg)
                    elif mtype == "delete_message":
                        msg_id = data.get("messageId", "")
                        room_id = data.get("roomId", "general")
                        target = next((m for m in history if m.get("id") == msg_id), None)
                        if target and target.get("userId") == session["userId"]:
                            history.remove(target)
                            resp_obj = {"type": "delete_message", "messageId": msg_id, "roomId": room_id}
                            if room_id.startswith("dm_"):
                                send_to_dm(room_id, resp_obj)
                            else:
                                broadcast_json(resp_obj)
                    elif mtype == "react_message":
                        msg_id = data.get("messageId", "")
                        room_id = data.get("roomId", "general")
                        emoji = data.get("emoji", "")
                        uid = session["userId"]
                        target = next((m for m in history if m.get("id") == msg_id), None)
                        if target and emoji and uid:
                            reactions = target.setdefault("reactions", {})
                            arr = reactions.setdefault(emoji, [])
                            if uid in arr:
                                arr.remove(uid)
                                if not arr:
                                    del reactions[emoji]
                            else:
                                arr.append(uid)
                            resp_obj = {
                                "type": "react_message",
                                "messageId": msg_id,
                                "roomId": room_id,
                                "reactions": reactions,
                            }
                            if room_id.startswith("dm_"):
                                send_to_dm(room_id, resp_obj)
                            else:
                                broadcast_json(resp_obj)
                    elif mtype == "typing":
                        room_id = data.get("roomId", "general")
                        if room_id.startswith("dm_"):
                            send_to_dm(room_id, data)
                        else:
                            broadcast_json(data)
            return

        if method == "OPTIONS":
            send_http(conn, 200, "text/plain", b"")
        elif method == "GET" and path in ("/", "/index.html"):
            with open(os.path.join(WEB_DIR, "index.html"), "rb") as f:
                send_http(conn, 200, "text/html; charset=utf-8", f.read())
        elif method == "GET" and path == "/styles.css":
            with open(os.path.join(WEB_DIR, "styles.css"), "rb") as f:
                send_http(conn, 200, "text/css; charset=utf-8", f.read())
        elif method == "GET" and path == "/app.js":
            with open(os.path.join(WEB_DIR, "app.js"), "rb") as f:
                send_http(conn, 200, "application/javascript; charset=utf-8", f.read())
        elif method == "GET" and path == "/favicon.png":
            with open(os.path.join(WEB_DIR, "favicon.png"), "rb") as f:
                send_http(conn, 200, "image/png", f.read())
        elif method == "GET" and path == "/api/ping":
            ping_obj = {
                "app": "ChatLAN",
                "hostName": "Chat LAN PC",
                "online": len(build_users_list()),
            }
            send_http(conn, 200, "application/json", json.dumps(ping_obj).encode("utf-8"))
        elif method == "GET" and path.startswith("/uploads/"):
            fname = os.path.basename(path)
            fpath = os.path.join(UPLOAD_DIR, fname)
            if os.path.isfile(fpath):
                ctype = "video/mp4" if fname.lower().endswith(".mp4") else ("video/webm" if fname.lower().endswith(".webm") else "image/jpeg")
                with open(fpath, "rb") as f:
                    send_http(conn, 200, ctype, f.read())
            else:
                send_http(conn, 404, "text/plain", b"Not Found")
        elif method == "POST" and path == "/api/upload":
            clen = int(headers.get("content-length", "0"))
            body = bytearray(rest)
            while len(body) < clen:
                chunk = conn.recv(min(65536, clen - len(body)))
                if not chunk:
                    break
                body.extend(chunk)
            payload = json.loads(bytes(body[:clen]).decode("utf-8"))
            img_bytes = base64.b64decode(payload.get("data", ""))
            ext = re.sub(r"[^a-zA-Z0-9]", "", payload.get("ext", "jpg")) or "jpg"
            fname = f"{uuid.uuid4().hex[:12]}.{ext}"
            with open(os.path.join(UPLOAD_DIR, fname), "wb") as f:
                f.write(img_bytes)
            send_http(conn, 200, "application/json", json.dumps({"url": f"/uploads/{fname}"}).encode())
        elif method == "POST" and path == "/api/upload-raw":
            clen = int(headers.get("content-length", "0"))
            ext = "mp4"
            if "ext=" in query:
                ext = re.sub(r"[^a-zA-Z0-9]", "", query.split("ext=", 1)[1].split("&")[0]) or "mp4"
            fname = f"{uuid.uuid4().hex[:12]}.{ext}"
            fpath = os.path.join(UPLOAD_DIR, fname)
            written = 0
            with open(fpath, "wb") as f:
                if rest:
                    chunk = rest[:clen]
                    f.write(chunk)
                    written += len(chunk)
                while written < clen:
                    chunk = conn.recv(min(65536, clen - written))
                    if not chunk:
                        break
                    f.write(chunk)
                    written += len(chunk)
            send_http(conn, 200, "application/json", json.dumps({"url": f"/uploads/{fname}"}).encode())
        else:
            send_http(conn, 404, "text/plain", b"Not Found")
    except Exception:
        pass
    finally:
        if session:
            left_name = session["name"]
            with clients_lock:
                if session in clients:
                    clients.remove(session)
            if left_name:
                broadcast_json({"type": "system", "text": f"{left_name} keluar dari room"})
                broadcast_json({"type": "users", "users": build_users_list()})
        try:
            conn.close()
        except Exception:
            pass


def udp_discovery_loop():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("", UDP_PORT))
    while True:
        try:
            data, addr = sock.recvfrom(1024)
            if data.decode("utf-8", errors="ignore").strip() == "LANCHAT_DISCOVER":
                count = len(build_users_list())
                reply = f"LANCHAT_HOST|Chat LAN PC|{PORT}|{count}".encode("utf-8")
                sock.sendto(reply, addr)
        except Exception:
            pass


if __name__ == "__main__":
    ip = get_local_ip()
    print("==========================================")
    print("  Chat LAN Server (Offline WiFi)")
    print(f"  Buka di Browser : http://{ip}:{PORT}")
    print(f"  IP untuk Android: {ip}")
    print("==========================================")

    threading.Thread(target=udp_discovery_loop, daemon=True).start()

    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((HOST, PORT))
    srv.listen(64)
    while True:
        c, _ = srv.accept()
        threading.Thread(target=handle_client, args=(c,), daemon=True).start()
