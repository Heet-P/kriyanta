package com.naanstop.kriyanta.integrations

/**
 * How an approved WhatsApp confirmation leaves the phone. Pure (JVM-testable); AndroidEffects carries the plan out.
 *
 *  1. WHATSAPP_REPLY: the order's own WhatsApp notification had a Reply action (RemoteInput). Kriyanta fills it in and
 *     sends it: the text goes out in that chat without opening WhatsApp. The PDF follows with one tap ("Share PDF").
 *  2. CHAT: no reply action (process restarted, notification gone), but we know the chat. WhatsApp opens in that chat
 *     with the text and PDF filled in; the shopkeeper presses send.
 *  3. PICKER: we know neither. WhatsApp's contact picker, with text and PDF.
 */
object Delivery {
    enum class Via { WHATSAPP_REPLY, CHAT, PICKER }

    data class Plan(val via: Via, val jid: String?)

    private val CHAT_JID = Regex("^\\d{5,20}@(s\\.whatsapp\\.net|lid)$")

    /** A 1:1 chat id WhatsApp accepts as `jid` / shortcut id: "<digits>@s.whatsapp.net" or "<id>@lid". Groups are not. */
    fun isChatJid(jid: String?): Boolean = jid != null && CHAT_JID.matches(jid)

    /**
     * The chat to open. A phone from the order (the draft's "to") wins, then the number the WhatsApp notification
     * carried, then the notification's conversation id (WhatsApp now often uses "@lid" ids with no number in them),
     * then a number saved for this customer earlier.
     */
    fun targetJid(draftTo: String?, senderPhone: String?, conversationJid: String?, savedPhone: String?): String? =
        Phones.jid(draftTo) ?: Phones.jid(senderPhone) ?: conversationJid?.takeIf { isChatJid(it) } ?: Phones.jid(savedPhone)

    /**
     * [replyAvailable]: a captured Reply action for this run. [replyJid]: the chat that reply goes to, if known.
     * A reply is used unless the order names a different number than the chat it came from (then that number's chat
     * is opened instead, so the confirmation reaches the person the order is for).
     */
    fun plan(replyAvailable: Boolean, replyJid: String?, draftTo: String?, targetJid: String?): Plan {
        val orderJid = Phones.jid(draftTo)
        val replyGoesElsewhere = orderJid != null && replyJid != null && replyJid.endsWith("@s.whatsapp.net") && replyJid != orderJid
        return when {
            replyAvailable && !replyGoesElsewhere -> Plan(Via.WHATSAPP_REPLY, replyJid ?: targetJid)
            targetJid != null -> Plan(Via.CHAT, targetJid)
            else -> Plan(Via.PICKER, null)
        }
    }

    /** The digits of a phone jid ("919876543210"), for wa.me links. Null for "@lid" ids, which carry no number. */
    fun phoneDigits(jid: String?): String? = jid?.takeIf { it.endsWith("@s.whatsapp.net") }?.substringBefore('@')
}

/**
 * The confirmation the customer receives. It has to stand on its own (the PDF comes separately, maybe later):
 * "Thank you Priya! Your order of 3 × Black T-shirt is confirmed. Total ₹1,497. Invoice INV-0002. Sharma Fashion House"
 */
object ConfirmationText {
    private val RUPEES = Regex("₹\\s?(\\d+(?:\\.\\d+)?)")
    private val TIMES = Regex("(\\d)\\s+x\\s+(?=\\p{L})")

    /**
     * The approved draft, tidied (₹1798 → ₹1,798, "2 x Hoodie" → "2 × Hoodie"), with the invoice number and total
     * added if the draft left them out. Without a draft, the sentence is built from the run.
     */
    fun build(draftText: String?, s: RunSummary, shop: String?): String {
        val draft = draftText?.trim().orEmpty()
        if (draft.isEmpty()) return compose(s, shop)
        var text = tidy(draft)
        val extras = buildList {
            if (s.total != null && !RUPEES.containsMatchIn(text)) add("Total ${Inr.format(s.total)}.")
            if (s.invoiceNo != null && !text.contains(s.invoiceNo, ignoreCase = true)) add("Invoice ${s.invoiceNo}.")
        }
        if (extras.isNotEmpty()) {
            if (!text.endsWith('.') && !text.endsWith('!') && !text.endsWith('?')) text += "."
            text += " " + extras.joinToString(" ")
        }
        return text
    }

    fun compose(s: RunSummary, shop: String?): String = buildList {
        add(s.firstName?.let { "Thank you $it!" } ?: "Thank you!")
        add(if (s.items != null) "Your order of ${s.items} is confirmed." else "Your order is confirmed.")
        s.total?.let { add("Total ${Inr.format(it)}.") }
        s.invoiceNo?.let { add("Invoice $it.") }
        shop?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
    }.joinToString(" ")

    fun tidy(text: String): String = text
        .replace(RUPEES) { m -> m.groupValues[1].toDoubleOrNull()?.let { Inr.format(it) } ?: m.value }
        .replace(TIMES, "$1 × ")
}

/**
 * After a process restart the captured Reply action is gone from memory. This finds WhatsApp's notification for the
 * order's chat among those still on screen, so its Reply action can be captured again. Pure (JVM-testable).
 */
object ReplyMatch {
    /** Where an order came from: sender as shown, their number if known, the chat id if the notification had one. */
    data class Origin(val sender: String, val phone: String?, val conversationJid: String?)

    fun matches(o: Origin, raw: RawNotification): Boolean {
        if (raw.packageName !in WHATSAPP_PACKAGES) return false
        if (raw.isGroupSummary || raw.isGroupConversation || raw.shortcutId?.endsWith("@g.us") == true) return false
        val chat = raw.shortcutId?.takeIf { Delivery.isChatJid(it) }
        // The chat id is exact: when both sides have one, nothing else decides.
        if (o.conversationJid != null && chat != null) return chat == o.conversationJid
        val phone = Phones.normalize(o.phone)
        if (phone != null) {
            val theirs = listOfNotNull(WhatsAppParser.phoneFromJid(chat)) + raw.messages.mapNotNull { phoneOf(it) }
            if (phone in theirs) return true
            if (theirs.isNotEmpty()) return false
        }
        val name = norm(o.sender) ?: return false
        return (listOfNotNull(raw.conversationTitle, raw.title) + raw.messages.mapNotNull { it.sender }).any { norm(it) == name }
    }

    /** Index of the best match (the newest one), or null. */
    fun best(o: Origin, candidates: List<RawNotification>): Int? =
        candidates.indices.filter { matches(o, candidates[it]) }.maxByOrNull { candidates[it].postTime }

    private fun phoneOf(m: RawMessage): String? =
        m.senderUri?.takeIf { it.startsWith("tel:", ignoreCase = true) }?.substring(4)?.let { Phones.normalize(it) }
            ?: WhatsAppParser.phoneFromJid(m.senderKey)

    private fun norm(s: String?): String? = WhatsAppParser.cleanName(s)?.lowercase()?.replace(Regex("\\s+"), " ")
}
