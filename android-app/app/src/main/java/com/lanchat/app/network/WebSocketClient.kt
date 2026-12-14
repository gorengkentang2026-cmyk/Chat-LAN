package com.lanchat.app.network

import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

class WebSocketClient(
    private val host: String,
    private val port: Int,
    private val onConnected: () -> Unit,
    private val onMessage: (String) -> Unit,
    private val onDisconnected: () -> Unit
) {
    private var socket: Socket? = null
    private var output: OutputStream? = null
    private var job: Job? = null
    private val random = SecureRandom()

    fun connect(scope: CoroutineScope) {
        disconnect()
        job = scope.launch(Dispatchers.IO) {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(host, port), 5000)
                socket = sock
                val input = BufferedInputStream(sock.getInputStream())
                val out = sock.getOutputStream()
                output = out

                val keyBytes = ByteArray(16).also { random.nextBytes(it) }
                val wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP)

                val handshake = buildString {
                    append("GET /ws HTTP/1.1\r\n")
                    append("Host: $host:$port\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: $wsKey\r\n")
                    append("Sec-WebSocket-Version: 13\r\n\r\n")
                }
                out.write(handshake.toByteArray(Charsets.UTF_8))
                out.flush()

                val responseHeaders = readHeaders(input) ?: throw IllegalStateException("Handshake failed")
                if (!responseHeaders.contains("101")) {
                    throw IllegalStateException("Invalid WebSocket upgrade: $responseHeaders")
                }

                onConnected()

                while (isActive) {
                    val frame = readFrame(input) ?: break
                    when (frame.opcode) {
                        0x8 -> break
                        0x9 -> sendFrame(0xA, frame.payload)
                        0x1 -> onMessage(String(frame.payload, Charsets.UTF_8))
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { socket?.close() }
                socket = null
                output = null
                onDisconnected()
            }
        }
    }

    fun send(scope: CoroutineScope, text: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
            }
        }
    }

    fun disconnect() {
        job?.cancel()
        runCatching { socket?.close() }
        socket = null
        output = null
    }

    @Synchronized
    private fun sendFrame(opcode: Int, payload: ByteArray) {
        val out = output ?: return
        val header = ByteArrayOutputStream()
        header.write(0x80 or (opcode and 0x0F))

        val len = payload.size
        when {
            len <= 125 -> header.write(0x80 or len)
            len <= 65535 -> {
                header.write(0x80 or 126)
                header.write((len shr 8) and 0xFF)
                header.write(len and 0xFF)
            }
            else -> {
                header.write(0x80 or 127)
                for (i in 7 downTo 0) {
                    header.write(((len.toLong() shr (i * 8)) and 0xFF).toInt())
                }
            }
        }

        val mask = ByteArray(4).also { random.nextBytes(it) }
        header.write(mask)

        val maskedPayload = ByteArray(len)
        for (i in 0 until len) {
            maskedPayload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        }

        out.write(header.toByteArray())
        out.write(maskedPayload)
        out.flush()
    }

    private fun readHeaders(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var p3 = 0
        var p2 = 0
        var p1 = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) {
                return String(baos.toByteArray(), Charsets.UTF_8)
            }
            p3 = p2
            p2 = p1
            p1 = b
            if (baos.size() > 8192) return null
        }
    }

    private data class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun readFrame(input: InputStream): WsFrame? {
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
            ByteArray(4).also { m ->
                for (i in 0..3) {
                    val b = input.read()
                    if (b == -1) return null
                    m[i] = b.toByte()
                }
            }
        } else null

        val payload = ByteArray(length.toInt())
        var read = 0
        while (read < payload.size) {
            val n = input.read(payload, read, payload.size - read)
            if (n == -1) break
            read += n
        }

        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, payload)
    }
}
