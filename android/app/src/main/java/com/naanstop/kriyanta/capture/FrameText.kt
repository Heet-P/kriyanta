package com.naanstop.kriyanta.capture

/*
 * Pure text logic of the screen-recording teach (no Android imports, unit-tested on the JVM):
 * cleaning OCR lines, telling which lines are new since the previous frame, and spotting frames
 * that are only "the same screen with a bit more typed".
 */
object FrameText {

    /** Trim, collapse whitespace, drop empty lines and lone non-digit characters (OCR crumbs, grid column letters stay out). */
    fun clean(raw: List<String>): List<String> =
        raw.asSequence()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() && (it.length > 1 || it[0].isDigit()) }
            .toList()

    /** Kriyanta's own recording notifications (seen when the shade is pulled down): never part of the lesson. */
    private val ownUi = listOf(
        "kriyanta is watching", "screens are read on this phone", "do the task once in",
        "recording stopped", "tap to let kriyanta", "screens read",
    )

    private val ownHeader = Regex("""^kriyanta\W*\d{1,2}:\d{2}$""") // the notification header "Kriyanta • 00:14"

    fun isOwnRecordingUi(line: String): Boolean =
        line.lowercase().trim().let { l -> ownUi.any { l.contains(it) } || ownHeader.matches(l) }

    /** Comparison key: lowercase, OCR look-alikes folded (0/o, 1/l/i, 5/s), punctuation and spaces dropped. */
    fun key(line: String): String =
        line.lowercase()
            .map { c ->
                when (c) {
                    '0' -> 'o'; '1', 'l', '|', '!' -> 'i'; '5' -> 's'
                    else -> c
                }
            }
            .filter { it.isLetterOrDigit() }
            .joinToString("")

    /** Same line, allowing small OCR jitter on longer lines (≤ 10 % edits). */
    fun sameLine(a: String, b: String): Boolean {
        val ka = key(a)
        val kb = key(b)
        if (ka == kb) return true
        val longest = maxOf(ka.length, kb.length)
        if (longest < 8 || kotlin.math.abs(ka.length - kb.length) > longest / 10) return false
        return editDistance(ka, kb) <= longest / 10
    }

    /** Lines of [current] that were not on [previous] (in screen order, original spelling). */
    fun newLines(previous: List<String>, current: List<String>): List<String> {
        if (previous.isEmpty()) return current
        val prevKeys = previous.mapTo(HashSet()) { key(it) }
        return current.filter { line -> key(line) !in prevKeys && previous.none { sameLine(it, line) } }
    }

    /** Share of lines the two frames have in common (0..1). */
    fun similarity(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        val common = b.count { line -> a.any { sameLine(it, line) } }
        return common.toDouble() / maxOf(a.size, b.size)
    }

    /**
     * True when [current] is [previous] with text still being typed: almost the same screen, and every line that
     * disappeared is the beginning of a line that appeared ("Rahul M" → "Rahul Mehta").
     * Such frames are merged so the trace keeps only the finished value.
     */
    fun isTypingGrowth(previous: List<String>, current: List<String>): Boolean {
        val removed = newLines(current, previous)
        val added = newLines(previous, current)
        // A line must have grown: a line that only appeared (a new bubble, a new cell) is a step of its own.
        if (added.isEmpty() || removed.isEmpty() || added.size > 2 || removed.size > 2) return false
        if (similarity(previous, current) < 0.75) return false
        return removed.all { gone -> added.any { key(it).startsWith(key(gone)) && key(gone).isNotEmpty() } }
    }

    fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}

/**
 * Cheap "did the screen change?" check on a small luminance grid (e.g. 24 × 48 samples of the frame).
 * Frames whose grid barely differs (a blinking cursor, a ticking clock) are not OCR'd again.
 */
object FrameHash {
    fun changed(previous: IntArray?, current: IntArray, cellDelta: Int = 18, minCells: Int = 2): Boolean {
        if (previous == null || previous.size != current.size) return true
        var cells = 0
        for (i in current.indices) {
            if (kotlin.math.abs(current[i] - previous[i]) > cellDelta && ++cells >= minCells) return true
        }
        return false
    }

    /** Luminance 0..255 of an ARGB pixel. */
    fun luma(argb: Int): Int = ((argb shr 16 and 0xFF) * 299 + (argb shr 8 and 0xFF) * 587 + (argb and 0xFF) * 114) / 1000
}

/** Best guess of the app on screen from its OCR text, when the package is not known (no usage access). */
object AppGuess {
    const val WHATSAPP = "com.whatsapp"
    const val SHEETS = "com.google.android.apps.docs.editors.sheets"
    const val KRIYANTA = "com.naanstop.kriyanta"
    const val SMS = "com.google.android.apps.messaging"
    const val CONTACTS = "com.google.android.contacts"
    const val UNKNOWN = "unknown"

    private val whatsapp = listOf(
        "type a message", "whatsapp", "last seen", "tap here for contact info", "end-to-end encrypted",
        "communities", "updates", "chats", "calls", "online", "typing...", "business account", "message",
    )
    private val whatsappStrong = setOf("type a message", "whatsapp", "end-to-end encrypted", "tap here for contact info", "last seen")
    private val sheets = listOf("google sheets", "untitled spreadsheet", "sheet1", "add sheet", "fx", "spreadsheet")
    private val kriyanta = listOf(
        "kriyanta", "teach a new task", "recording your task", "kriyanta watches", "learned workflows",
        "run log", "auto on whatsapp", "station board", "approve & send",
    )

    /** Other apps an order often passes through; a single unmistakable header is enough. */
    private val headers = listOf(
        "google messages" to SMS, "text message" to SMS, "rcs message" to SMS,
        "create contact" to CONTACTS, "edit contact" to CONTACTS,
    )

    fun guess(lines: List<String>, packageHint: String? = null): String {
        if (!packageHint.isNullOrBlank()) return packageHint
        val lower = lines.map { it.lowercase().trim() }
        val text = lower.joinToString("\n")
        var wa = whatsapp.map { w -> if (lower.any { it == w || (w.length > 6 && it.contains(w)) }) (if (w in whatsappStrong) 3 else 1) else 0 }.sum()
        // A chat screen: times like "10:02 am" next to bubbles.
        if (Regex("\\b\\d{1,2}:\\d{2}\\s?(am|pm)\\b").containsMatchIn(text)) wa += 1
        var sh = sheets.map { w -> if (lower.any { it == w || (w.length > 4 && it.contains(w)) }) 3 else 0 }.sum()
        // A spreadsheet grid: column letters A, B, C, D in a row of their own lines.
        val letters = lower.count { it.length == 1 && it[0] in 'a'..'h' }
        if (letters >= 3) sh += 3
        if (lower.count { it.matches(Regex("\\d{1,3}")) } >= 3) sh += 1
        val kr = kriyanta.map { w -> if (text.contains(w)) 3 else 0 }.sum()
        val best = maxOf(wa, sh, kr)
        return when {
            best < 3 -> headers.firstOrNull { (h, _) -> lower.any { it.contains(h) } }?.second ?: UNKNOWN
            kr == best -> KRIYANTA
            wa == best -> WHATSAPP
            else -> SHEETS
        }
    }
}
