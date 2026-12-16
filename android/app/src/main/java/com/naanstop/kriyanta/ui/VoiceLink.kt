package com.naanstop.kriyanta.ui

import com.naanstop.kriyanta.core.Workflow

/*
 * Teach by voice: split the spoken sentence into clauses and link each clause to the steps and values it built,
 * so Understand can show "price catalogue se lo" → catalog.lookup. Port of app/src/ui/lib/voice.ts.
 */

const val SAMPLE_SENTENCE =
    "Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo, bhejne se pehle mujhse poochna"

private class Intent(val re: Regex, val actions: List<String>, val kinds: List<String> = emptyList(), val approval: Boolean = false)

private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

private val INTENTS = listOf(
    Intent(r("order|aaye|aaya|message|msg|registration|register|jab bhi|whenever|every time|ऑर्डर|जब भी"), listOf("ai.extract", "validate.required"), listOf("input")),
    Intent(r("photo|receipt|scan|camera|\\bpic|फ़ोटो|रसीद"), listOf("ocr.read", "ai.extract"), listOf("input")),
    Intent(r("catalog|catalogue|price|daam|\\bdam\\b|rate|keemat|kimat|कैटलॉग|दाम|कीमत"), listOf("catalog.lookup", "math.multiply"), listOf("lookup", "derived")),
    Intent(r("sheet|excel|daalo|dalo|daal do|likho|likh do|\\brecord|entry|note karo|save|शीट|डालो"), listOf("sheet.append_row")),
    Intent(r("\\bbill\\b|invoice|challan|बिल"), listOf("id.generate", "invoice.generate"), listOf("generated")),
    Intent(r("confirm|whatsapp|reply|\\bmsg\\b|bhejo|bhej do|\\bsend|batao|inform|e-?mail|\\bmail|व्हाट्सएप|कन्फर्म"), listOf("message.prepare", "message.send"), listOf("template")),
    Intent(r("pooch|puch|ask me|check with me|approv|permission|mujhse|before sending|पूछ|मुझसे"), emptyList(), approval = true),
    Intent(r("categor|\\btype\\b|classify"), listOf("text.classify")),
    Intent(r("duplicate|already|pehle se|dobara|twice"), listOf("sheet.find_duplicate")),
    Intent(r("\\bid\\b|unique"), listOf("id.generate")),
    Intent(r("calendar|invite|reminder"), listOf("calendar.create_event")),
)

data class Piece(val text: String, val clause: Boolean)

private val SEP = Regex("""[,.;!?\n।]+\s*|\s(?:aur|and|then|phir|fir|uske baad|after that|और)\s""", RegexOption.IGNORE_CASE)

fun splitSentence(text: String): List<Piece> {
    val out = mutableListOf<Piece>()
    var last = 0
    for (m in SEP.findAll(text)) {
        if (m.range.first > last) out += Piece(text.substring(last, m.range.first), true)
        out += Piece(m.value, false)
        last = m.range.last + 1
    }
    if (last < text.length) out += Piece(text.substring(last), true)
    return out.map { if (it.clause && it.text.isBlank()) it.copy(clause = false) else it }
}

data class ClauseLink(val steps: List<String>, val vars: List<String>)

fun linkClause(clause: String, wf: Workflow): ClauseLink {
    val steps = linkedSetOf<String>()
    val kinds = mutableSetOf<String>()
    for (it in INTENTS) {
        if (!it.re.containsMatchIn(clause)) continue
        for (s in wf.steps) if (s.action in it.actions || (it.approval && s.requiresApproval)) steps += s.id
        kinds += it.kinds
    }
    val q = "\"${clause.trim()}\"".lowercase()
    val vars = wf.variables.filter { v ->
        v.rationale.lowercase().contains(q) || (steps.isNotEmpty() && v.kind.name.lowercase() in kinds)
    }.map { it.name }
    return ClauseLink(steps.toList(), vars)
}
