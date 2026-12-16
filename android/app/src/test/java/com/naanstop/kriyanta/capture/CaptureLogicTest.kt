package com.naanstop.kriyanta.capture

import com.naanstop.kriyanta.core.DemoEventType
import com.naanstop.kriyanta.core.Registry
import com.naanstop.kriyanta.core.SampleData
import com.naanstop.kriyanta.core.ScenarioId
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureLogicTest {
    private val chatList = listOf("WhatsApp", "Chats", "Rahul Mehta", "10:02 am", "Hi bhaiya, mujhe 2 blue T-shirts c...", "Mummy", "Khana kha liya?")
    private val chat = listOf("Rahul Mehta", "online", "Today", "Hi bhaiya, mujhe 2 blue T-shirts", "chahiye. Name: Rahul Mehta, +91", "98200 11122", "10:02 am", "Type a message")
    private val sheetEmpty = listOf("Kriyanta - Sharma Fashion House", "Orders", "A", "B", "C", "D", "E", "1", "Customer", "Product", "Qty", "Unit price", "Total", "2", "3")

    @Test fun `clean drops empty lines and lone letters but keeps digits`() {
        assertEquals(listOf("Rahul Mehta", "2", "Qty"), FrameText.clean(listOf("  Rahul   Mehta ", "", "A", "2", "Qty", " ")))
    }

    @Test fun `newLines finds only what appeared, tolerating OCR jitter`() {
        val prev = listOf("Hi bhaiya, mujhe 2 blue T-shirts", "Type a message")
        val cur = listOf("Hi bhaiya, mujhe 2 bIue T-shirts", "Thank you Rahul!", "Type a message") // l → I jitter
        assertEquals(listOf("Thank you Rahul!"), FrameText.newLines(prev, cur))
        assertEquals(cur, FrameText.newLines(emptyList(), cur))
    }

    @Test fun `short lines are not fuzzy-matched (a 2 is not a 3)`() {
        assertFalse(FrameText.sameLine("2", "3"))
        assertEquals(listOf("998"), FrameText.newLines(listOf("Total", "499"), listOf("Total", "499", "998")))
    }

    @Test fun `typing growth is detected`() {
        val a = sheetEmpty + "Rahul M"
        val b = sheetEmpty + "Rahul Mehta"
        assertTrue(FrameText.isTypingGrowth(a, b))
        assertFalse(FrameText.isTypingGrowth(chatList, chat))
    }

    @Test fun `frame hash ignores tiny changes`() {
        val a = IntArray(48 * 96) { 200 }
        val cursor = a.copyOf().also { it[10] = 20 }
        val typed = a.copyOf().also { it[500] = 40; it[501] = 60 } // a couple of new characters
        val scrolled = IntArray(48 * 96) { if (it % 5 == 0) 30 else 200 }
        assertTrue(FrameHash.changed(null, a))
        assertFalse(FrameHash.changed(a, cursor))
        assertTrue(FrameHash.changed(a, typed))
        assertTrue(FrameHash.changed(a, scrolled))
        assertEquals(255, FrameHash.luma(0xFFFFFFFF.toInt()))
        assertEquals(0, FrameHash.luma(0xFF000000.toInt()))
    }

    @Test fun `app is guessed from the screen text`() {
        assertEquals(AppGuess.WHATSAPP, AppGuess.guess(chat))
        assertEquals(AppGuess.WHATSAPP, AppGuess.guess(chatList))
        assertEquals(AppGuess.SHEETS, AppGuess.guess(sheetEmpty))
        assertEquals(AppGuess.SHEETS, AppGuess.guess(listOf("Untitled spreadsheet", "fx", "Sheet1")))
        assertEquals(AppGuess.KRIYANTA, AppGuess.guess(listOf("Kriyanta", "Teach a new task", "Learned workflows")))
        assertEquals(AppGuess.UNKNOWN, AppGuess.guess(listOf("Settings", "Battery", "Display")))
        // Real OCR from the emulator session (Google Messages list, Contacts editor).
        assertEquals(AppGuess.SMS, AppGuess.guess(listOf("Google Messages", "(982) 001-1122", "Hi bhaiya, mujhe 2 blue T-shirts chahiye.", "Name: Rahul Mehta")))
        assertEquals(AppGuess.CONTACTS, AppGuess.guess(listOf("X Create contact", "Save", "First name", "Last name", "Notes")))
        assertEquals("com.android.chrome", AppGuess.guess(chat, "com.android.chrome"))
    }

    @Test fun `recorder keeps new screens, skips repeats, merges typing, builds SCREEN_TEXT events`() {
        val r = TraceRecorder(ScenarioId.ORDERS, startedAt = 1_000)
        assertNotNull(r.add(1_700, chatList))
        assertNotNull(r.add(2_400, chat))
        assertNull(r.add(3_100, chat))                                  // same screen
        assertNull(r.add(3_800, chat.take(5)))                          // subset (keyboard covered the bottom)
        assertNotNull(r.add(5_000, sheetEmpty))
        assertNotNull(r.add(5_700, sheetEmpty + "Rahul M"))
        val merged = r.add(6_400, sheetEmpty + "Rahul Mehta")             // still typing → replaces the last frame
        assertEquals(listOf("Rahul Mehta"), merged!!.newLines)
        assertEquals(4, r.frameCount)
        r.addNarration("order aaya, sheet mein daala")
        r.addNarration("  ")

        val trace = r.toTrace()
        assertEquals(ScenarioId.ORDERS, trace.scenario)
        assertEquals(1_000, trace.startedAt)
        assertEquals("order aaya, sheet mein daala", trace.narration)
        assertEquals(4, trace.events.size)
        assertTrue(trace.events.all { it.type == DemoEventType.SCREEN_TEXT && it.target == "screen" })
        assertEquals(listOf(AppGuess.WHATSAPP, AppGuess.WHATSAPP, AppGuess.SHEETS, AppGuess.SHEETS), trace.events.map { it.app })
        assertEquals(listOf(1, 2, 3, 4), trace.events.map { it.seq })
        assertEquals("Rahul Mehta", trace.events.last().value)
        assertTrue(trace.events[1].context!!.contains("98200 11122"))
    }

    @Test fun `Kriyanta's own recording notification never enters the trace`() {
        // Real OCR of the pulled-down shade during a session (emulator).
        val shade = listOf("Wi-Fi", "Bluetooth", "Quick Share", "Kriyanta 00:10", "• Kriyanta is watching this session",
            "Do the task once in WhatsApp, Sheets... Screens", "are read on this phone only.", "Stop")
        val r = TraceRecorder(ScenarioId.ORDERS, startedAt = 0)
        val f = r.add(1, shade)!!
        assertEquals(AppGuess.UNKNOWN, f.app)
        assertFalse(f.lines.any { it.contains("watching") || it.contains("WhatsApp") })
    }

    @Test fun `trace is capped to the frames with the most new text, in time order, first frame kept`() {
        val r = TraceRecorder(ScenarioId.ORDERS, startedAt = 0, maxFrames = 3, maxChars = 20)
        r.add(1, listOf("first screen"))
        r.add(2, listOf("x1"))
        r.add(3, listOf("a much longer new line here"))
        r.add(4, listOf("y2"))
        r.add(5, listOf("another fairly long line"))
        val t = r.toTrace()
        assertEquals(listOf(1L, 3L, 5L), t.events.map { it.at })
        assertTrue(t.events.all { (it.context?.length ?: 0) <= 20 })
    }

    @Test fun `compile_screen input has the agreed shape`() {
        val r = TraceRecorder(ScenarioId.ORDERS, startedAt = 10_000)
        r.add(10_700, chat)
        r.add(14_000, sheetEmpty)
        val input = ScreenCompileInput.build(
            r.toTrace(), Registry.ACTIONS.values, SampleData.SHOP_NAME, SampleData.CATALOG,
            SampleData.SHEETS.mapValues { it.value.columns }, SampleData.ACCOUNTS_EMAIL,
        )
        val frames = input["frames"]!!.jsonArray
        assertEquals(2, frames.size)
        val f0 = frames[0].jsonObject
        assertEquals(700, f0["t"]!!.jsonPrimitive.int)
        assertEquals(AppGuess.WHATSAPP, f0["app"]!!.jsonPrimitive.content)
        assertTrue(f0["text"]!!.jsonPrimitive.content.contains("Type a message"))
        assertEquals(f0["text"]!!.jsonPrimitive.content, f0["newText"]!!.jsonPrimitive.content)
        assertEquals("orders", input["scenario"]!!.jsonPrimitive.content)
        assertEquals(Registry.ACTIONS.size, input["actions"]!!.jsonArray.size)
        val ctx = input["context"]!!.jsonObject
        assertTrue(ctx["catalog"]!!.jsonArray.any { it.jsonPrimitive.content == "Blue T-shirt (₹499)" })
        assertEquals("Customer", ctx["sheets"]!!.jsonObject["Orders"]!!.jsonArray[0].jsonPrimitive.content)
    }
}
