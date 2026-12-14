package com.lanchat.app.network

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class LocalChatServer(
    private val context: Context,
    private val port: Int = 8080
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var discoveryJob: Job? = null

    private val wsClients = CopyOnWriteArrayList<ClientSession>()
    private val messageHistory = CopyOnWriteArrayList<JSONObject>()
    private val deviceAccounts = ConcurrentHashMap<String, String>() // deviceId -> userId
    private val groups = CopyOnWriteArrayList<JSONObject>().apply {
        add(JSONObject().put("id", "general").put("name", "ALL USER ROOM"))
    }
    private val uploadsDir = File(context.cacheDir, "chatlan_uploads").apply { mkdirs() }
    private val serverHistoryFile = File(context.filesDir, "server_history.json")
    private val serverGroupsFile = File(context.filesDir, "server_groups.json")

    init {
        loadServerState()
    }

    private fun loadServerState() {
        runCatching {
            if (serverHistoryFile.exists()) {
                val arr = JSONArray(serverHistoryFile.readText())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { messageHistory.add(it) }
                }
            }
        }
        runCatching {
            if (serverGroupsFile.exists()) {
                val arr = JSONArray(serverGroupsFile.readText())
                if (arr.length() > 0) {
                    groups.clear()
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { groups.add(it) }
                    }
                }
            }
        }
    }

    private fun saveServerHistory() {
        runCatching {
            serverHistoryFile.writeText(JSONArray(messageHistory).toString())
        }
    }

    private fun saveServerGroups() {
        runCatching {
            serverGroupsFile.writeText(JSONArray(groups).toString())
        }
    }

    var hostName: String = "Chat LAN"
        private set

    data class ClientSession(
        val socket: Socket,
        val output: OutputStream,
        var userId: String = "",
        var deviceId: String = "",
        var name: String = "",
        var avatarUrl: String = "",
        var platform: String = "web"
    )

    fun start(scope: CoroutineScope, roomName: String) {
        if (serverSocket != null) return
        hostName = roomName

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                serverSocket = ServerSocket(port)
                while (isActive) {
                    val client = serverSocket?.accept() ?: break
                    launch(Dispatchers.IO) { handleConnection(client) }
                }
            } catch (_: Exception) {
            }
        }

        discoveryJob = UdpDiscovery.startHostResponder(
            context = context,
            scope = scope,
            hostNameProvider = { hostName },
            port = port,
            onlineCountProvider = { wsClients.count { it.userId.isNotEmpty() } }
        )
    }

    fun stop() {
        try {
            discoveryJob?.cancel()
            acceptJob?.cancel()
            wsClients.forEach { runCatching { it.socket.close() } }
            wsClients.clear()
            serverSocket?.close()
            serverSocket = null
        } catch (_: Exception) {
        }
    }

    private fun handleConnection(socket: Socket) {
        try {
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = readHttpHeaders(input) ?: run {
                socket.close()
                return
            }
            val headerText = String(headerBytes, Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) {
                socket.close()
                return
            }

            val requestLine = lines[0].split(" ")
            if (requestLine.size < 2) {
                socket.close()
                return
            }

            val method = requestLine[0].uppercase()
            val fullTarget = requestLine[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")
            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    val k = lines[i].substring(0, idx).trim().lowercase()
                    val v = lines[i].substring(idx + 1).trim()
                    headers[k] = v
                }
            }

            // WebSocket Upgrade
            if (path == "/ws" && headers["upgrade"]?.lowercase() == "websocket") {
                val wsKey = headers["sec-websocket-key"] ?: run {
                    socket.close()
                    return
                }
                val acceptKey = computeWebSocketAccept(wsKey)
                val handshake = buildString {
                    append("HTTP/1.1 101 Switching Protocols\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Accept: $acceptKey\r\n\r\n")
                }
                output.write(handshake.toByteArray(Charsets.UTF_8))
                output.flush()

                val session = ClientSession(socket, output)
                wsClients.add(session)
                runWebSocketLoop(session, input)
                return
            }

            when {
                method == "OPTIONS" -> {
                    writeHttpResponse(output, 200, "text/plain", ByteArray(0))
                }
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    serveAsset(output, "web/index.html", "text/html; charset=utf-8")
                }
                method == "GET" && path == "/styles.css" -> {
                    serveAsset(output, "web/styles.css", "text/css; charset=utf-8")
                }
                method == "GET" && path == "/app.js" -> {
                    serveAsset(output, "web/app.js", "application/javascript; charset=utf-8")
                }
                method == "GET" && path == "/favicon.png" -> {
                    serveAsset(output, "web/favicon.png", "image/png")
                }
                method == "GET" && path == "/api/ping" -> {
                    val resp = JSONObject().apply {
                        put("app", "ChatLAN")
                        put("hostName", hostName)
                        put("online", wsClients.count { it.userId.isNotEmpty() })
                    }.toString()
                    writeHttpResponse(output, 200, "application/json", resp.toByteArray(Charsets.UTF_8))
                }
                method == "GET" && path.startsWith("/uploads/") -> {
                    val fileName = path.removePrefix("/uploads/").replace("..", "")
                    val file = File(uploadsDir, fileName)
                    if (file.exists() && file.isFile) {
                        val ctype = when {
                            fileName.endsWith(".mp4", true) -> "video/mp4"
                            fileName.endsWith(".webm", true) -> "video/webm"
                            fileName.endsWith(".png", true) -> "image/png"
                            else -> "image/jpeg"
                        }
                        val bytes = file.readBytes()
                        writeHttpResponse(output, 200, ctype, bytes)
                    } else {
                        writeHttpResponse(output, 404, "text/plain", "Not found".toByteArray())
                    }
                }
                method == "POST" && path == "/api/upload" -> {
                    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                    val bodyBytes = readExactBytes(input, contentLength)
                    val json = JSONObject(String(bodyBytes, Charsets.UTF_8))
                    val b64 = json.optString("data", "")
                    val ext = json.optString("ext", "jpg").replace(Regex("[^a-zA-Z0-9]"), "").ifBlank { "jpg" }
                    if (b64.isEmpty()) {
                        writeHttpResponse(output, 400, "application/json", """{"error":"empty"}""".toByteArray())
                    } else {
                        val fileBytes = Base64.decode(b64, Base64.DEFAULT)
                        val fileName = "${UUID.randomUUID().toString().take(12)}.$ext"
                        File(uploadsDir, fileName).writeBytes(fileBytes)
                        val resp = JSONObject().put("url", "/uploads/$fileName").toString()
                        writeHttpResponse(output, 200, "application/json", resp.toByteArray(Charsets.UTF_8))
                    }
                }
                method == "POST" && path == "/api/upload-raw" -> {
                    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                    val ext = query.substringAfter("ext=", "mp4")
                        .substringBefore("&")
                        .replace(Regex("[^a-zA-Z0-9]"), "")
                        .ifBlank { "mp4" }
                    val fileName = "${UUID.randomUUID().toString().take(12)}.$ext"
                    val outFile = File(uploadsDir, fileName)
                    outFile.outputStream().use { fos ->
                        val buf = ByteArray(16384)
                        var remaining = contentLength
                        while (remaining > 0) {
                            val n = input.read(buf, 0, minOf(buf.size, remaining))
                            if (n == -1) break
                            fos.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    val resp = JSONObject().put("url", "/uploads/$fileName").toString()
                    writeHttpResponse(output, 200, "application/json", resp.toByteArray(Charsets.UTF_8))
                }
                else -> {
                    writeHttpResponse(output, 404, "text/plain", "Not found".toByteArray())
                }
            }
            socket.close()
        } catch (_: Exception) {
            runCatching { socket.close() }
        }
    }

    private fun runWebSocketLoop(session: ClientSession, input: InputStream) {
        try {
            while (true) {
                val frame = readWebSocketFrame(input) ?: break
                when (frame.opcode) {
                    0x8 -> break
                    0x9 -> sendWebSocketFrame(session.output, 0xA, frame.payload)
                    0x1 -> {
                        val text = String(frame.payload, Charsets.UTF_8)
                        handleWsMessage(session, text)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            val hadUser = session.name.isNotEmpty()
            val leftName = session.name
            wsClients.remove(session)
            runCatching { session.socket.close() }
            if (hadUser) {
                broadcastSystem("$leftName keluar dari room")
                broadcastUsers()
            }
        }
    }

    private fun handleWsMessage(session: ClientSession, raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (json.optString("type")) {
            "join" -> {
                val uid = json.optString("userId", UUID.randomUUID().toString())
                val devId = json.optString("deviceId", uid)
                val existingUid = deviceAccounts[devId]
                if (existingUid != null && existingUid != uid) {
                    val err = JSONObject().apply {
                        put("type", "error")
                        put("message", "1 perangkat hanya diizinkan membuat 1 akun.")
                    }
                    sendText(session, err.toString())
                    return
                }
                deviceAccounts[devId] = uid

                session.userId = uid
                session.deviceId = devId
                session.name = json.optString("name", "User")
                session.avatarUrl = json.optString("avatarUrl", "")
                session.platform = json.optString("platform", "web")

                val visibleHistory = JSONArray()
                messageHistory.forEach { msg ->
                    val rId = msg.optString("roomId", "general")
                    if (!rId.startsWith("dm_") || isDmParticipant(rId, session.userId)) {
                        visibleHistory.put(msg)
                    }
                }

                val historyObj = JSONObject().apply {
                    put("type", "history")
                    put("messages", visibleHistory)
                    put("groups", JSONArray(groups))
                    put("users", buildUsersArray())
                }
                sendText(session, historyObj.toString())

                broadcastSystem("${session.name} bergabung ke ALL USER ROOM")
                broadcastUsers()
            }
            "create_group" -> {
                val gName = json.optString("name", "").trim()
                val gAvatar = json.optString("avatarUrl", "")
                if (gName.isNotEmpty()) {
                    val newGroup = JSONObject().apply {
                        put("id", "grp_${UUID.randomUUID().toString().take(8)}")
                        put("name", gName)
                        put("avatarUrl", gAvatar)
                        put("createdBy", session.userId)
                    }
                    groups.add(newGroup)
                    saveServerGroups()
                    broadcastGroups()
                    broadcastSystem("${session.name} membuat grup \"$gName\"")
                }
            }
            "update_group" -> {
                val gId = json.optString("groupId", "")
                val gAvatar = json.optString("avatarUrl", "")
                val target = groups.firstOrNull { it.optString("id") == gId }
                if (target != null && gAvatar.isNotEmpty()) {
                    target.put("avatarUrl", gAvatar)
                    saveServerGroups()
                    broadcastGroups()
                }
            }
            "delete_group" -> {
                val gId = json.optString("groupId", "")
                if (gId.isNotEmpty() && gId != "general") {
                    val remGroups = groups.filter { it.optString("id") == gId }
                    groups.removeAll(remGroups)
                    val remMsgs = messageHistory.filter { it.optString("roomId") == gId }
                    messageHistory.removeAll(remMsgs)
                    saveServerGroups()
                    saveServerHistory()
                    broadcastGroups()
                    val resp = JSONObject().apply {
                        put("type", "delete_group")
                        put("groupId", gId)
                    }.toString()
                    broadcastAll(resp)
                }
            }
            "update_profile" -> {
                session.name = json.optString("name", session.name)
                session.avatarUrl = json.optString("avatarUrl", session.avatarUrl)
                broadcastUsers()
            }
            "chat" -> {
                val roomId = json.optString("roomId", "general").ifBlank { "general" }
                val targetUserId = json.optString("targetUserId", "")
                val msg = JSONObject().apply {
                    put("type", "chat")
                    put("id", UUID.randomUUID().toString().take(8))
                    put("roomId", roomId)
                    put("targetUserId", targetUserId)
                    put("userId", json.optString("userId", session.userId))
                    put("name", json.optString("name", session.name))
                    put("avatarUrl", json.optString("avatarUrl", session.avatarUrl))
                    put("text", json.optString("text", ""))
                    put("imageUrl", json.optString("imageUrl", ""))
                    put("videoUrl", json.optString("videoUrl", ""))
                    put("sticker", json.optString("sticker", ""))
                    put("replyToId", json.optString("replyToId", ""))
                    put("replyToName", json.optString("replyToName", ""))
                    put("replyToText", json.optString("replyToText", ""))
                    put("reactions", JSONObject())
                    put("timestamp", json.optLong("timestamp", System.currentTimeMillis()))
                }
                messageHistory.add(msg)
                while (messageHistory.size > 500) {
                    messageHistory.removeAt(0)
                }
                saveServerHistory()
                if (roomId.startsWith("dm_")) {
                    sendToDmParticipants(roomId, msg.toString())
                } else {
                    broadcastAll(msg.toString())
                }
            }
            "delete_message" -> {
                val msgId = json.optString("messageId", "")
                val roomId = json.optString("roomId", "general")
                val target = messageHistory.firstOrNull { it.optString("id") == msgId }
                if (target != null && target.optString("userId") == session.userId) {
                    messageHistory.remove(target)
                    saveServerHistory()
                    val resp = JSONObject().apply {
                        put("type", "delete_message")
                        put("messageId", msgId)
                        put("roomId", roomId)
                    }.toString()
                    if (roomId.startsWith("dm_")) {
                        sendToDmParticipants(roomId, resp)
                    } else {
                        broadcastAll(resp)
                    }
                }
            }
            "react_message" -> {
                val msgId = json.optString("messageId", "")
                val roomId = json.optString("roomId", "general")
                val emoji = json.optString("emoji", "")
                val uid = session.userId
                val target = messageHistory.firstOrNull { it.optString("id") == msgId }
                if (target != null && emoji.isNotEmpty() && uid.isNotEmpty()) {
                    synchronized(target) {
                        val reactions = target.optJSONObject("reactions") ?: JSONObject().also {
                            target.put("reactions", it)
                        }
                        val arr = reactions.optJSONArray(emoji) ?: JSONArray().also {
                            reactions.put(emoji, it)
                        }
                        var foundIdx = -1
                        for (i in 0 until arr.length()) {
                            if (arr.optString(i) == uid) {
                                foundIdx = i
                                break
                            }
                        }
                        if (foundIdx >= 0) {
                            arr.remove(foundIdx)
                            if (arr.length() == 0) reactions.remove(emoji)
                        } else {
                            arr.put(uid)
                        }
                        saveServerHistory()
                        val resp = JSONObject().apply {
                            put("type", "react_message")
                            put("messageId", msgId)
                            put("roomId", roomId)
                            put("reactions", reactions)
                        }.toString()
                        if (roomId.startsWith("dm_")) {
                            sendToDmParticipants(roomId, resp)
                        } else {
                            broadcastAll(resp)
                        }
                    }
                }
            }
            "typing" -> {
                val roomId = json.optString("roomId", "general")
                if (roomId.startsWith("dm_")) {
                    sendToDmParticipants(roomId, json.toString())
                } else {
                    broadcastAll(json.toString())
                }
            }
        }
    }

    private fun isDmParticipant(dmRoomId: String, userId: String): Boolean {
        if (!dmRoomId.startsWith("dm_") || userId.isBlank()) return false
        val pair = dmRoomId.removePrefix("dm_").split("__")
        return pair.contains(userId)
    }

    private fun sendToDmParticipants(dmRoomId: String, payload: String) {
        wsClients.filter { isDmParticipant(dmRoomId, it.userId) }.forEach {
            sendText(it, payload)
        }
    }

    private fun broadcastGroups() {
        val obj = JSONObject().apply {
            put("type", "groups")
            put("groups", JSONArray(groups))
        }
        broadcastAll(obj.toString())
    }

    private fun buildUsersArray(): JSONArray {
        val arr = JSONArray()
        wsClients.filter { it.userId.isNotEmpty() }.forEach { c ->
            arr.put(JSONObject().apply {
                put("userId", c.userId)
                put("name", c.name)
                put("avatarUrl", c.avatarUrl)
                put("platform", c.platform)
            })
        }
        return arr
    }

    private fun broadcastUsers() {
        val obj = JSONObject().apply {
            put("type", "users")
            put("users", buildUsersArray())
        }
        broadcastAll(obj.toString())
    }

    private fun broadcastSystem(text: String) {
        val obj = JSONObject().apply {
            put("type", "system")
            put("text", text)
            put("timestamp", System.currentTimeMillis())
        }
        broadcastAll(obj.toString())
    }

    private fun broadcastAll(text: String) {
        wsClients.forEach { sendText(it, text) }
    }

    private fun sendText(session: ClientSession, text: String) {
        synchronized(session.output) {
            runCatching {
                sendWebSocketFrame(session.output, 0x1, text.toByteArray(Charsets.UTF_8))
            }
        }
    }

    private fun serveAsset(output: OutputStream, assetPath: String, contentType: String) {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        writeHttpResponse(output, 200, contentType, bytes)
    }

    private fun writeHttpResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            else -> "Not Found"
        }
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(body)
        output.flush()
    }

    private fun readHttpHeaders(input: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var prev3 = 0
        var prev2 = 0
        var prev1 = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                return baos.toByteArray()
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
            if (baos.size() > 16384) return null
        }
    }

    private fun readExactBytes(input: InputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n == -1) break
            read += n
        }
        return if (read == length) buf else buf.copyOf(read)
    }

    private fun computeWebSocketAccept(key: String): String {
        val magic = key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sha1, Base64.NO_WRAP)
    }

    private data class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun readWebSocketFrame(input: InputStream): WsFrame? {
        val b1 = input.read()
        if (b1 == -1) return null
        val b2 = input.read()
        if (b2 == -1) return null

        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()

        if (length == 126L) {
            val hi = input.read()
            val lo = input.read()
            if (hi == -1 || lo == -1) return null
            length = ((hi shl 8) or lo).toLong()
        } else if (length == 127L) {
            var l = 0L
            repeat(8) {
                val b = input.read()
                if (b == -1) return null
                l = (l shl 8) or b.toLong()
            }
            length = l
        }

        val maskKey = if (masked) {
            val m = ByteArray(4)
            for (i in 0..3) {
                val b = input.read()
                if (b == -1) return null
                m[i] = b.toByte()
            }
            m
        } else null

        val payload = readExactBytes(input, length.toInt())
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, payload)
    }

    private fun sendWebSocketFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        val header = ByteArrayOutputStream()
        header.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> header.write(len)
            len <= 65535 -> {
                header.write(126)
                header.write((len shr 8) and 0xFF)
                header.write(len and 0xFF)
            }
            else -> {
                header.write(127)
                for (i in 7 downTo 0) {
                    header.write(((len.toLong() shr (i * 8)) and 0xFF).toInt())
                }
            }
        }
        output.write(header.toByteArray())
        output.write(payload)
        output.flush()
    }
}
