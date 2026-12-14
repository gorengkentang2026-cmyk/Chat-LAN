package com.lanchat.app.network

object ServerHolder {
    var localServer: LocalChatServer? = null

    fun stopServer() {
        localServer?.stop()
        localServer = null
    }
}
