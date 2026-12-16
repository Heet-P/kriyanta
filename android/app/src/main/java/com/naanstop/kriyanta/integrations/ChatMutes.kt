package com.naanstop.kriyanta.integrations

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Chats the shopkeeper told Kriyanta to ignore ("Ignore chat" on a notification). Keyed by WhatsApp chat id when the
 * notification had one, else by the sender's name. Saved in this app's private preferences.
 */
object ChatMutes {
    data class Muted(val key: String, val label: String)

    private const val PREFS = "kriyanta_chat_mutes"
    @Volatile private var app: Context? = null
    private val _muted = MutableStateFlow<List<Muted>>(emptyList())
    val muted: StateFlow<List<Muted>> = _muted.asStateFlow()

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        _muted.value = load()
    }

    /** The keys a message from [sender] in chat [conversationJid] is muted under. */
    fun keysFor(sender: String?, conversationJid: String?): List<String> =
        listOfNotNull(conversationJid?.takeIf { Delivery.isChatJid(it) }, sender?.let { nameKey(it) })

    fun isMuted(sender: String?, conversationJid: String?): Boolean {
        val keys = keysFor(sender, conversationJid).toSet()
        return _muted.value.any { it.key in keys }
    }

    fun mute(sender: String, conversationJid: String?) {
        val key = conversationJid?.takeIf { Delivery.isChatJid(it) } ?: nameKey(sender)
        if (_muted.value.any { it.key == key }) return
        save(_muted.value + Muted(key, sender.trim()))
    }

    fun unmute(key: String) = save(_muted.value.filterNot { it.key == key })

    private fun nameKey(sender: String) = "name:" + sender.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun save(list: List<Muted>) {
        _muted.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("key", it.key).put("label", it.label)) }
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString("muted", arr.toString())?.apply()
    }

    private fun load(): List<Muted> = runCatching {
        val s = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString("muted", null) ?: return emptyList()
        val arr = JSONArray(s)
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Muted(o.getString("key"), o.getString("label")) } }
    }.getOrDefault(emptyList())
}
