package com.naanstop.kriyanta.integrations

import com.naanstop.kriyanta.core.SampleData
import java.security.MessageDigest
import java.time.ZoneId

/*
 * Pure Kotlin (no Android imports) so it runs as a JVM unit test. NotificationReader turns a
 * StatusBarNotification into a RawNotification; everything after that is decided here.
 */

const val WHATSAPP = "com.whatsapp"
const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
val WHATSAPP_PACKAGES = setOf(WHATSAPP, WHATSAPP_BUSINESS)

/** One MessagingStyle message as the notification carries it. sender == null means "me" (own outgoing). */
data class RawMessage(
    val text: String?,
    val time: Long,
    val sender: String?,
    val senderUri: String? = null,
    val senderKey: String? = null,
)

/** The fields of a WhatsApp notification that matter, already pulled out of the Bundle. */
data class RawNotification(
    val packageName: String,
    val postTime: Long,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val conversationTitle: String? = null,
    val isGroupConversation: Boolean = false,
    val selfName: String? = null,
    val messages: List<RawMessage> = emptyList(),
    val isGroupSummary: Boolean = false,
    val isOngoing: Boolean = false,
    val category: String? = null,
    val shortcutId: String? = null,
)

/** A real incoming chat message. exactTime = the time came from the message itself, not the post time. */
data class IncomingMessage(
    val sender: String,
    val text: String,
    val at: Long,
    val phone: String? = null,
    val group: String? = null,
    val exactTime: Boolean = true,
)

object WhatsAppParser {

    /** Messages older than this (relative to the post) are history WhatsApp keeps re-showing, not new ones. */
    const val STALE_MS = 30 * 60_000L

    private val BIDI = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val COUNT_SUFFIX = Regex("\\s*\\(\\d+\\s+(new\\s+)?messages?\\)\\s*$", RegexOption.IGNORE_CASE)
    private val SYSTEM_TEXT = listOf(
        Regex("^\\d+\\s+(new\\s+)?messages?(\\s+from\\s+\\d+\\s+chats?)?$", RegexOption.IGNORE_CASE),
        Regex("^checking for new messages", RegexOption.IGNORE_CASE),
        Regex("^(you may have )?new messages$", RegexOption.IGNORE_CASE),
        Regex("^backing up", RegexOption.IGNORE_CASE),
        Regex("^whatsapp web is (currently )?active", RegexOption.IGNORE_CASE),
        Regex("^(missed|incoming|ongoing) (group )?(voice|video) call", RegexOption.IGNORE_CASE),
        Regex("^(calling|ringing|connecting)…?\\.*$", RegexOption.IGNORE_CASE),
        Regex("^(this message was deleted|you deleted this message|message deleted|waiting for this message)", RegexOption.IGNORE_CASE),
        Regex("^reacted .+ to[: ]", RegexOption.IGNORE_CASE),
    )
    private val SYSTEM_TITLES = setOf("whatsapp", "whatsapp business")
    private val MEDIA_EMOJI = Regex("^[\\x{1F4F7}\\x{1F3A5}\\x{1F3A4}\\x{1F3B5}\\x{1F4C4}\\x{1F4CD}\\x{1F464}\\x{1F5BC}\\x{1F39E}\\x{1F4CA}\\x{1F4F9}\\x{1F3AC}\\x{1F4CE}\\x{1F3B6}\\x{1F4DE}]\\x{FE0F}?\\s*")
    private val MEDIA_PLACEHOLDER = Regex(
        "^(photo|image|video|gif|sticker|audio|voice message|document|location|live location|contact|poll|view once (photo|video|message)|video note)(\\s*\\(\\d+:\\d+\\))?$",
        RegexOption.IGNORE_CASE,
    )
    private val PHONE_LIKE = Regex("^\\+?[\\d\\s()-]{8,20}$")

    /** Every new chat message in this notification (usually one). Empty for anything that is not a chat message. */
    fun parse(n: RawNotification): List<IncomingMessage> {
        if (n.packageName !in WHATSAPP_PACKAGES) return emptyList()
        if (n.isGroupSummary || n.isOngoing) return emptyList()
        if (n.category == "call" || n.category == "progress" || n.category == "service") return emptyList()

        val title = cleanName(n.title)
        val conversation = cleanName(n.conversationTitle)
        val self = clean(n.selfName)
        val chatPhone = phoneFromJid(n.shortcutId)

        if (n.messages.isNotEmpty()) {
            val anySender = n.messages.any { !clean(it.sender).isNullOrEmpty() }
            val isGroup = n.isGroupConversation || (conversation != null && conversation != title && anySender)
            val group = if (isGroup) conversation ?: title else null
            return n.messages.mapNotNull { m ->
                val text = cleanText(m.text) ?: return@mapNotNull null
                var sender = clean(m.sender)
                if (sender.isNullOrEmpty()) {
                    // No sender = my own message, unless WhatsApp left every sender out of a 1:1 chat.
                    if (anySender || isGroup) return@mapNotNull null
                    sender = conversation ?: title ?: return@mapNotNull null
                }
                if (sender.equals("you", ignoreCase = true) || (self != null && sender.equals(self, ignoreCase = true))) return@mapNotNull null
                val (groupFromTitle, senderName) = splitGroupSender(sender)
                if (senderName.lowercase() in SYSTEM_TITLES) return@mapNotNull null
                if (m.time > 0 && n.postTime - m.time > STALE_MS) return@mapNotNull null
                val phone = phoneFromUri(m.senderUri) ?: phoneFromJid(m.senderKey)
                    ?: (if (group == null) chatPhone else null) ?: phoneFromName(senderName)
                IncomingMessage(
                    sender = senderName,
                    text = text,
                    at = if (m.time > 0) m.time else n.postTime,
                    phone = phone,
                    group = group ?: groupFromTitle,
                    exactTime = m.time > 0,
                )
            }
        }

        // Older / non-MessagingStyle notifications: title = sender (maybe "Group: Sender"), text = message.
        val rawTitle = title ?: return emptyList()
        if (rawTitle.lowercase() in SYSTEM_TITLES) return emptyList()
        var text = cleanText(n.bigText ?: n.text) ?: return emptyList()
        var (group, sender) = splitGroupSender(rawTitle)
        if (group == null && n.isGroupConversation) {
            // Group notification whose text is "Sender: message".
            val colon = text.indexOf(": ")
            if (colon in 1..60) {
                group = sender
                sender = text.substring(0, colon).trim()
                text = cleanText(text.substring(colon + 2)) ?: return emptyList()
            }
        }
        return listOf(
            IncomingMessage(
                sender = sender,
                text = text,
                at = n.postTime,
                phone = (if (group == null) chatPhone else null) ?: phoneFromName(sender),
                group = group,
                exactTime = false,
            ),
        )
    }

    /** "[15/12/26, 10:41 am] Priya Nair: text": WhatsApp's own copy format (core's formatter, which its parser reads back). */
    fun formatPayload(sender: String, text: String, at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        // A colon in the name would end the sender early when the payload is parsed back.
        SampleData.formatSharedMessage(sender.replace(':', ' ').trim(), text, at, zone)

    /** Inverse of formatPayload (core's parseSharedMessage). sender is null for a bare message. */
    fun parsePayload(payload: String): Pair<String?, String> =
        com.naanstop.kriyanta.core.parseSharedMessage(payload).let { it.sender to it.text }

    // ───────────── cleaning ─────────────

    private fun clean(s: CharSequence?): String? =
        s?.toString()?.replace(BIDI, "")?.replace(' ', ' ')?.trim()?.takeIf { it.isNotEmpty() }

    /** Chat / sender title without " (2 messages)". */
    fun cleanName(s: CharSequence?): String? = clean(s)?.replace(COUNT_SUFFIX, "")?.trim()?.takeIf { it.isNotEmpty() }

    /** The message text, or null for summaries, system lines and media placeholders. A photo caption is kept. */
    fun cleanText(s: CharSequence?): String? {
        val t = clean(s) ?: return null
        if (SYSTEM_TEXT.any { it.containsMatchIn(t) }) return null
        val noEmoji = t.replace(MEDIA_EMOJI, "").trim()
        if (noEmoji.isEmpty() || MEDIA_PLACEHOLDER.matches(noEmoji)) return null
        return noEmoji
    }

    /** "Shop Orders: Priya Nair" or "Priya Nair @ Shop Orders" → (group, sender). Otherwise (null, name). */
    fun splitGroupSender(title: String): Pair<String?, String> {
        val at = title.indexOf(" @ ")
        if (at > 0) return title.substring(at + 3).trim() to title.substring(0, at).trim()
        val colon = title.indexOf(": ")
        if (colon > 0 && colon < title.length - 2) return title.substring(0, colon).trim() to title.substring(colon + 2).trim()
        return null to title
    }

    private fun phoneFromUri(uri: String?): String? =
        uri?.takeIf { it.startsWith("tel:", ignoreCase = true) }?.substring(4)?.let { Phones.normalize(it) }

    /** "919876543210@s.whatsapp.net" → "919876543210". Group ids (@g.us) are not phones. */
    fun phoneFromJid(jid: String?): String? {
        val j = jid?.trim() ?: return null
        val m = Regex("^\\+?(\\d{8,15})@s\\.whatsapp\\.net$").find(j) ?: return null
        return Phones.normalize(m.groupValues[1])
    }

    /** Unknown contacts show up as their number ("+91 70000 13579"). */
    private fun phoneFromName(name: String): String? = if (PHONE_LIKE.matches(name)) Phones.normalize(name) else null
}

object Phones {
    /**
     * Digits WhatsApp wants (country code, no +): "+91 98765 43210", "098765 43210" and "9876543210" all become
     * "919876543210". Returns null if it is not a plausible phone number.
     */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        var d = trimmed.filter { it.isDigit() }
        if (trimmed.startsWith("00")) d = d.removePrefix("00")
        return when {
            d.length == 10 && d[0] in '6'..'9' -> "91$d"
            d.length == 11 && d[0] == '0' && d[1] in '6'..'9' -> "91${d.substring(1)}"
            d.length == 12 && d.startsWith("91") -> d
            trimmed.startsWith("+") && d.length in 8..15 -> d
            d.length in 11..15 -> d
            else -> null
        }
    }

    fun jid(raw: String?): String? = normalize(raw)?.let { "$it@s.whatsapp.net" }
}

/**
 * WhatsApp re-posts a chat's notification on every update with the whole recent history, so the same message
 * arrives many times. Remembers what was seen (hash of sender + text + time; the time is bucketed when the
 * notification gave no exact message time). Thread-safe, bounded.
 */
class RepostFilter(private val capacity: Int = 500, private val bucketMs: Long = 120_000L) {
    private val seen = object : LinkedHashMap<String, Unit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > capacity
    }

    fun key(m: IncomingMessage): String {
        val time = if (m.exactTime) m.at.toString() else "~${m.at / bucketMs}"
        return sha256("${norm(m.sender)}\u0000${norm(m.text)}\u0000$time")
    }

    /** True the first time a message is seen; false for every re-post. */
    @Synchronized fun firstTime(m: IncomingMessage): Boolean = seen.put(key(m), Unit) == null

    /** Marks without reporting (used on listener connect, for notifications that were already there). */
    @Synchronized fun markSeen(m: IncomingMessage) { seen[key(m)] = Unit }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
}
