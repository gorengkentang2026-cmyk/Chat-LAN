package com.lanchat.app.storage

import android.content.Context
import com.lanchat.app.model.ChatGroup
import com.lanchat.app.model.ChatMessage
import com.lanchat.app.model.ChatUser
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ChatStorage {
    private const val MSG_FILE = "chatlan_messages.json"
    private const val GRP_FILE = "chatlan_groups.json"
    private const val USR_FILE = "chatlan_users.json"

    @Synchronized
    fun saveMessages(context: Context, messagesByRoom: Map<String, List<ChatMessage>>) {
        runCatching {
            val root = JSONObject()
            messagesByRoom.forEach { (roomId, list) ->
                val arr = JSONArray()
                list.takeLast(300).forEach { m ->
                    arr.put(messageToJson(m))
                }
                root.put(roomId, arr)
            }
            File(context.filesDir, MSG_FILE).writeText(root.toString())
        }
    }

    @Synchronized
    fun loadMessages(context: Context): MutableMap<String, MutableList<ChatMessage>> {
        val result = mutableMapOf<String, MutableList<ChatMessage>>()
        runCatching {
            val file = File(context.filesDir, MSG_FILE)
            if (!file.exists()) return result
            val root = JSONObject(file.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val roomId = keys.next()
                val arr = root.optJSONArray(roomId) ?: continue
                val list = mutableListOf<ChatMessage>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(jsonToMessage(o))
                }
                result[roomId] = list
            }
        }
        return result
    }

    @Synchronized
    fun saveGroups(context: Context, groups: List<ChatGroup>) {
        runCatching {
            val arr = JSONArray()
            groups.forEach { g ->
                arr.put(
                    JSONObject()
                        .put("id", g.id)
                        .put("name", g.name)
                        .put("avatarUrl", g.avatarUrl)
                )
            }
            File(context.filesDir, GRP_FILE).writeText(arr.toString())
        }
    }

    @Synchronized
    fun loadGroups(context: Context): MutableList<ChatGroup> {
        val list = mutableListOf<ChatGroup>()
        runCatching {
            val file = File(context.filesDir, GRP_FILE)
            if (file.exists()) {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        ChatGroup(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            avatarUrl = o.optString("avatarUrl", "")
                        )
                    )
                }
            }
        }
        if (list.none { it.id == "general" }) {
            list.add(0, ChatGroup("general", "ALL USER ROOM"))
        }
        return list
    }

    @Synchronized
    fun saveKnownUsers(context: Context, users: List<ChatUser>) {
        runCatching {
            val existing = loadKnownUsers(context).associateBy { it.userId }.toMutableMap()
            users.forEach { existing[it.userId] = it }
            val arr = JSONArray()
            existing.values.forEach { u ->
                arr.put(JSONObject().apply {
                    put("userId", u.userId)
                    put("name", u.name)
                    put("avatarUrl", u.avatarUrl)
                    put("platform", u.platform)
                })
            }
            File(context.filesDir, USR_FILE).writeText(arr.toString())
        }
    }

    @Synchronized
    fun loadKnownUsers(context: Context): MutableList<ChatUser> {
        val list = mutableListOf<ChatUser>()
        runCatching {
            val file = File(context.filesDir, USR_FILE)
            if (file.exists()) {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        ChatUser(
                            userId = o.optString("userId"),
                            name = o.optString("name"),
                            avatarUrl = o.optString("avatarUrl"),
                            platform = o.optString("platform", "android")
                        )
                    )
                }
            }
        }
        return list
    }

    fun messageToJson(m: ChatMessage): JSONObject {
        val reactObj = JSONObject()
        m.reactions.forEach { (emoji, uids) ->
            reactObj.put(emoji, JSONArray(uids))
        }
        return JSONObject().apply {
            put("id", m.id)
            put("roomId", m.roomId)
            put("type", m.type)
            put("userId", m.userId)
            put("name", m.name)
            put("avatarUrl", m.avatarUrl)
            put("text", m.text)
            put("imageUrl", m.imageUrl)
            put("videoUrl", m.videoUrl)
            put("sticker", m.sticker)
            put("replyToId", m.replyToId)
            put("replyToName", m.replyToName)
            put("replyToText", m.replyToText)
            put("reactions", reactObj)
            put("timestamp", m.timestamp)
        }
    }

    fun jsonToMessage(o: JSONObject): ChatMessage {
        val reactMap = mutableMapOf<String, List<String>>()
        val rObj = o.optJSONObject("reactions")
        if (rObj != null) {
            val keys = rObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = rObj.optJSONArray(k) ?: continue
                val uids = mutableListOf<String>()
                for (i in 0 until arr.length()) uids.add(arr.optString(i))
                if (uids.isNotEmpty()) reactMap[k] = uids
            }
        }
        return ChatMessage(
            id = o.optString("id"),
            roomId = o.optString("roomId", "general").ifBlank { "general" },
            type = o.optString("type", "chat").ifBlank { "chat" },
            userId = o.optString("userId"),
            name = o.optString("name"),
            avatarUrl = o.optString("avatarUrl"),
            text = o.optString("text"),
            imageUrl = o.optString("imageUrl"),
            videoUrl = o.optString("videoUrl"),
            sticker = o.optString("sticker"),
            replyToId = o.optString("replyToId"),
            replyToName = o.optString("replyToName"),
            replyToText = o.optString("replyToText"),
            reactions = reactMap,
            timestamp = o.optLong("timestamp", System.currentTimeMillis())
        )
    }
}
