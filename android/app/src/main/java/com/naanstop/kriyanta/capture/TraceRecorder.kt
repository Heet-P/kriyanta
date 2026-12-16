package com.naanstop.kriyanta.capture

import com.naanstop.kriyanta.core.DemoEvent
import com.naanstop.kriyanta.core.DemoEventType
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.ScenarioId

/** One kept frame: what was on screen, and what was new compared with the frame kept before it. */
data class ScreenFrame(val at: Long, val app: String, val lines: List<String>, val newLines: List<String>)

/**
 * Collects OCR'd frames of one recording session and turns them into a DemoTrace of SCREEN_TEXT events.
 * Pure Kotlin (thread-safe), so the frame logic is unit-tested without a device.
 */
class TraceRecorder(
    val scenario: ScenarioId,
    val startedAt: Long,
    private val maxFrames: Int = MAX_FRAMES,
    private val maxChars: Int = MAX_CHARS,
) {
    private val frames = mutableListOf<ScreenFrame>()
    private val narration = StringBuilder()

    val frameCount: Int @Synchronized get() = frames.size
    val lastApp: String? @Synchronized get() = frames.lastOrNull()?.app

    /**
     * Adds one OCR'd frame. Returns the kept frame, or null when it brought nothing new.
     * Frames that only continue typing on the previous screen replace it (so "Rahul M" → "Rahul Mehta" is one frame).
     */
    @Synchronized
    fun add(at: Long, rawLines: List<String>, packageHint: String? = null): ScreenFrame? {
        val visible = rawLines.filterNot { FrameText.isOwnRecordingUi(it) }
        val lines = FrameText.clean(visible)
        if (lines.isEmpty()) return null
        val app = AppGuess.guess(visible, packageHint)
        val last = frames.lastOrNull()
        if (last != null && last.app == app && FrameText.isTypingGrowth(last.lines, lines)) {
            val before = frames.getOrNull(frames.size - 2)?.lines.orEmpty()
            val merged = ScreenFrame(at, app, lines, FrameText.newLines(before, lines))
            frames[frames.size - 1] = merged
            return merged
        }
        val fresh = FrameText.newLines(last?.lines.orEmpty(), lines)
        if (last != null && fresh.isEmpty()) return null // same screen (or a subset of it)
        return ScreenFrame(at, app, lines, fresh).also { frames += it }
    }

    @Synchronized
    fun addNarration(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (narration.isNotEmpty()) narration.append(' ')
        narration.append(t)
    }

    @Synchronized
    fun frames(): List<ScreenFrame> = frames.toList()

    /** The trace: at most [maxFrames] frames (the first one plus those with the most new text, in time order). */
    @Synchronized
    fun toTrace(id: String = "trace-screen-${scenario.name.lowercase()}-${startedAt.toString(36)}"): DemoTrace {
        val kept = if (frames.size <= maxFrames) frames.toList() else {
            val chosen = (listOf(0) + frames.indices.drop(1)
                .sortedByDescending { i -> frames[i].newLines.sumOf { it.length } }
                .take(maxFrames - 1)).sorted()
            chosen.map { frames[it] }
        }
        val events = kept.mapIndexed { i, f ->
            DemoEvent(
                seq = i + 1,
                at = f.at,
                app = f.app,
                type = DemoEventType.SCREEN_TEXT,
                target = "screen",
                value = f.newLines.joinToString("\n").take(maxChars),
                context = f.lines.joinToString("\n").take(maxChars),
            )
        }
        return DemoTrace(id = id, scenario = scenario, startedAt = startedAt, events = events, narration = narration.toString())
    }

    companion object {
        const val MAX_FRAMES = 40
        const val MAX_CHARS = 1500
    }
}
