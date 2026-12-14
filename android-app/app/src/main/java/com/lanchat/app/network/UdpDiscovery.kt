package com.lanchat.app.network

import com.lanchat.app.model.DiscoveredRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

object UdpDiscovery {
    const val DISCOVERY_PORT = 8888
    private const val MAGIC_PREFIX = "LANCHAT_HOST|"
    private const val QUERY_MSG = "LANCHAT_DISCOVER"

    fun getLocalWifiIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("127.")) return ip
                    }
                }
            }
        } catch (_: Exception) {
        }
        return "127.0.0.1"
    }

    fun startHostResponder(
        scope: CoroutineScope,
        hostNameProvider: () -> String,
        port: Int,
        onlineCountProvider: () -> Int
    ): Job {
        return scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(DISCOVERY_PORT)
                socket.broadcast = true
                val buf = ByteArray(1024)
                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    if (msg == QUERY_MSG) {
                        val reply = "$MAGIC_PREFIX${hostNameProvider()}|$port|${onlineCountProvider()}"
                        val replyBytes = reply.toByteArray(Charsets.UTF_8)
                        val replyPacket = DatagramPacket(
                            replyBytes,
                            replyBytes.size,
                            packet.address,
                            packet.port
                        )
                        socket.send(replyPacket)
                    }
                }
            } catch (_: Exception) {
            } finally {
                socket?.close()
            }
        }
    }

    fun scanRooms(
        scope: CoroutineScope,
        onRoomFound: (DiscoveredRoom) -> Unit
    ): Job {
        return scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                socket.broadcast = true
                socket.soTimeout = 1500

                val queryBytes = QUERY_MSG.toByteArray(Charsets.UTF_8)
                val broadcastAddr = InetAddress.getByName("255.255.255.255")

                repeat(3) {
                    if (!isActive) return@launch
                    try {
                        val sendPacket = DatagramPacket(queryBytes, queryBytes.size, broadcastAddr, DISCOVERY_PORT)
                        socket.send(sendPacket)
                    } catch (_: Exception) {
                    }

                    val start = System.currentTimeMillis()
                    while (System.currentTimeMillis() - start < 1400 && isActive) {
                        try {
                            val buf = ByteArray(1024)
                            val recvPacket = DatagramPacket(buf, buf.size)
                            socket.receive(recvPacket)
                            val text = String(recvPacket.data, 0, recvPacket.length, Charsets.UTF_8).trim()
                            if (text.startsWith(MAGIC_PREFIX)) {
                                val parts = text.removePrefix(MAGIC_PREFIX).split("|")
                                if (parts.size >= 3) {
                                    val room = DiscoveredRoom(
                                        hostName = parts[0],
                                        ipAddress = recvPacket.address.hostAddress ?: continue,
                                        port = parts[1].toIntOrNull() ?: 8080,
                                        onlineCount = parts[2].toIntOrNull() ?: 0
                                    )
                                    onRoomFound(room)
                                }
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                    delay(400)
                }
            } catch (_: Exception) {
            } finally {
                socket?.close()
            }
        }
    }
}
