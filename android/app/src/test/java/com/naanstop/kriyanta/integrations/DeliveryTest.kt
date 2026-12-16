package com.naanstop.kriyanta.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryTest {

    private val priya = RunSummary(
        customer = "Priya Nair", items = "3 × Black T-shirt", total = 1497.0, invoiceNo = "INV-0002",
        draftText = null, draftTo = "+91 98765 43210", channel = "whatsapp", workflowName = "Process customer order",
    )

    // ───────── phone normalisation ─────────

    @Test fun `phones normalise to E164 digits with 91 for Indian 10-digit numbers`() {
        assertEquals("919876543210", Phones.normalize("98765 43210"))
        assertEquals("919876543210", Phones.normalize("+91 98765 43210"))
        assertEquals("919876543210", Phones.normalize("+91-98765-43210"))
        assertEquals("919876543210", Phones.normalize("09876543210"))
        assertEquals("919876543210", Phones.normalize("0091 98765 43210"))
        assertEquals("919876543210", Phones.normalize("919876543210"))
        assertEquals("447700900123", Phones.normalize("+44 7700 900123"))
        assertNull(Phones.normalize("12345"))
        assertNull(Phones.normalize("Priya Nair"))
        assertNull(Phones.normalize(""))
        assertEquals("919876543210@s.whatsapp.net", Phones.jid("98765 43210"))
    }

    @Test fun `chat ids accept phone and lid chats but not groups`() {
        assertTrue(Delivery.isChatJid("919876543210@s.whatsapp.net"))
        assertTrue(Delivery.isChatJid("123456789012345@lid"))
        assertFalse(Delivery.isChatJid("120363023456789012@g.us"))
        assertFalse(Delivery.isChatJid("Priya Nair"))
        assertFalse(Delivery.isChatJid(null))
        assertEquals("919876543210", Delivery.phoneDigits("919876543210@s.whatsapp.net"))
        assertNull(Delivery.phoneDigits("123456789012345@lid"))
    }

    @Test fun `target chat prefers the order's number, then the sender's, then the notification chat, then a saved number`() {
        val lid = "123456789012345@lid"
        assertEquals("919876543210@s.whatsapp.net", Delivery.targetJid("+91 98765 43210", "919999999999", lid, "+91 90000 00000"))
        assertEquals("919999999999@s.whatsapp.net", Delivery.targetJid("", "919999999999", lid, "+91 90000 00000"))
        assertEquals(lid, Delivery.targetJid("Jigar", null, lid, "+91 90000 00000"))
        assertEquals("919000000000@s.whatsapp.net", Delivery.targetJid("", null, "1203630234@g.us", "+91 90000 00000"))
        assertNull(Delivery.targetJid("", null, null, null))
    }

    // ───────── reply action vs fallback ─────────

    @Test fun `a captured reply action is used when present`() {
        val p = Delivery.plan(replyAvailable = true, replyJid = "123456789012345@lid", draftTo = "", targetJid = "123456789012345@lid")
        assertEquals(Delivery.Via.WHATSAPP_REPLY, p.via)
        assertEquals("123456789012345@lid", p.jid)
        // Same person by number: still a reply.
        val same = Delivery.plan(true, "919876543210@s.whatsapp.net", "+91 98765 43210", "919876543210@s.whatsapp.net")
        assertEquals(Delivery.Via.WHATSAPP_REPLY, same.via)
    }

    @Test fun `without a reply action the chat is opened, or the picker when no chat is known`() {
        assertEquals(Delivery.Plan(Delivery.Via.CHAT, "919876543210@s.whatsapp.net"),
            Delivery.plan(false, null, "+91 98765 43210", "919876543210@s.whatsapp.net"))
        assertEquals(Delivery.Plan(Delivery.Via.PICKER, null), Delivery.plan(false, null, "", null))
    }

    @Test fun `an order for a different number than the chat it came from goes to that number`() {
        val p = Delivery.plan(true, "919999999999@s.whatsapp.net", "+91 98765 43210", "919876543210@s.whatsapp.net")
        assertEquals(Delivery.Plan(Delivery.Via.CHAT, "919876543210@s.whatsapp.net"), p)
        // A lid chat has no number to compare, so the reply is trusted.
        assertEquals(Delivery.Via.WHATSAPP_REPLY, Delivery.plan(true, "123456789012345@lid", "+91 98765 43210", "919876543210@s.whatsapp.net").via)
    }

    // ───────── confirmation text ─────────

    @Test fun `confirmation is composed from the run when there is no draft`() {
        assertEquals(
            "Thank you Priya! Your order of 3 × Black T-shirt is confirmed. Total ₹1,497. Invoice INV-0002. Sharma Fashion House",
            ConfirmationText.build(null, priya, "Sharma Fashion House"),
        )
        assertEquals("Thank you! Your order is confirmed.", ConfirmationText.compose(RunSummary(null, null, null, null, null, null, null, null), null))
    }

    @Test fun `the approved draft is kept, with amounts and quantities tidied`() {
        val draft = "Thank you Jigar CSE! Your order of 2 x Hoodie is confirmed. Total: ₹1798. Invoice INV-0002. - Sharma Fashion House"
        assertEquals(
            "Thank you Jigar CSE! Your order of 2 × Hoodie is confirmed. Total: ₹1,798. Invoice INV-0002. - Sharma Fashion House",
            ConfirmationText.build(draft, priya.copy(customer = "Jigar CSE", total = 1798.0), "Sharma Fashion House"),
        )
        assertEquals("₹1,49,700.50 for 1 × Saree", ConfirmationText.tidy("₹149700.50 for 1 x Saree"))
    }

    @Test fun `a draft missing the invoice or total gets them added so the message stands alone`() {
        assertEquals(
            "Thanks Priya, your order is confirmed. Total ₹1,497. Invoice INV-0002.",
            ConfirmationText.build("Thanks Priya, your order is confirmed", priya, "Sharma Fashion House"),
        )
        assertEquals(
            "Order confirmed! Total ₹1,497. Invoice INV-0002.",
            ConfirmationText.build("Order confirmed!", priya, null),
        )
        val complete = "Priya, ₹1,497 received for INV-0002."
        assertEquals(complete, ConfirmationText.build(complete, priya, null))
    }

    // ───────── recapturing the reply action after a restart ─────────

    private fun wa(title: String, shortcut: String?, at: Long = 1_000, sender: String? = title, uri: String? = null, key: String? = null,
                   pkg: String = WHATSAPP, group: Boolean = false, summary: Boolean = false) = RawNotification(
        packageName = pkg, postTime = at, title = title, text = "hi", conversationTitle = if (group) "Shop group" else null,
        isGroupConversation = group, isGroupSummary = summary, shortcutId = shortcut,
        messages = listOf(RawMessage("3 black tshirt", at, sender, uri, key)),
    )

    @Test fun `the chat id decides when both sides have one`() {
        val o = ReplyMatch.Origin("Jigar CSE", null, "123456789012345@lid")
        assertTrue(ReplyMatch.matches(o, wa("Jigar CSE", "123456789012345@lid")))
        assertTrue(ReplyMatch.matches(o, wa("Jigar (2 messages)", "123456789012345@lid")))
        // Same name, other chat: not ours.
        assertFalse(ReplyMatch.matches(o, wa("Jigar CSE", "999999999999999@lid")))
    }

    @Test fun `without a chat id the number decides, then the name`() {
        val byPhone = ReplyMatch.Origin("Priya Nair", "+91 98765 43210", null)
        assertTrue(ReplyMatch.matches(byPhone, wa("Priya", null, uri = "tel:+919876543210")))
        assertTrue(ReplyMatch.matches(byPhone, wa("Priya", "919876543210@s.whatsapp.net")))
        assertFalse(ReplyMatch.matches(byPhone, wa("Priya Nair", null, uri = "tel:+919000000000")))
        val byName = ReplyMatch.Origin("Priya  Nair", null, null)
        assertTrue(ReplyMatch.matches(byName, wa("\u202APriya Nair\u202C", null)))
        assertFalse(ReplyMatch.matches(byName, wa("Arjun Kapoor", null)))
    }

    @Test fun `groups, summaries and other apps never match`() {
        val o = ReplyMatch.Origin("Priya Nair", null, null)
        assertFalse(ReplyMatch.matches(o, wa("Priya Nair", null, group = true)))
        assertFalse(ReplyMatch.matches(o, wa("Priya Nair", null, summary = true)))
        assertFalse(ReplyMatch.matches(o, wa("Priya Nair", "120363023456789012@g.us")))
        assertFalse(ReplyMatch.matches(o, wa("Priya Nair", null, pkg = "org.telegram.messenger")))
        assertTrue(ReplyMatch.matches(o, wa("Priya Nair", null, pkg = WHATSAPP_BUSINESS)))
    }

    @Test fun `the newest matching notification is picked`() {
        val o = ReplyMatch.Origin("Priya Nair", null, null)
        val list = listOf(wa("Priya Nair", null, at = 1_000), wa("Arjun", null, at = 9_000), wa("Priya Nair", null, at = 5_000))
        assertEquals(2, ReplyMatch.best(o, list))
        assertNull(ReplyMatch.best(ReplyMatch.Origin("Meera", null, null), list))
    }
}
