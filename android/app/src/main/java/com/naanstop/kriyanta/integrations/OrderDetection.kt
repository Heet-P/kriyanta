package com.naanstop.kriyanta.integrations

import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.Workflow

/** Pure decisions for the WhatsApp watcher: is this message for the auto workflow, and is it a repeat? */
object OrderDetection {

    /** ORDER starts the run. MAYBE only posts a quiet "Possible order" notification. IGNORE does nothing. */
    enum class Tier { ORDER, MAYBE, IGNORE }

    data class Verdict(val tier: Tier, val reason: String)

    /**
     * Should this message start the workflow? Orders: [classify] must say ORDER (MAYBE is offered, not run).
     * Events: a registration request.
     */
    fun shouldTrigger(workflow: Workflow, text: String, catalog: List<CatalogItem>, sender: String? = null, isGroup: Boolean = false): Boolean =
        tierFor(workflow, text, catalog, sender, isGroup) == Tier.ORDER

    fun tierFor(workflow: Workflow, text: String, catalog: List<CatalogItem>, sender: String? = null, isGroup: Boolean = false): Tier = when (workflow.scenario) {
        ScenarioId.ORDERS -> classify(text, sender, isGroup, catalog)
        ScenarioId.EVENTS -> if (!isGroup && REGISTER.containsMatchIn(text) && !LINK.containsMatchIn(text)) Tier.ORDER else Tier.IGNORE
        ScenarioId.EXPENSES -> Tier.IGNORE // photo-triggered; a receipt is shared into Kriyanta, not read from a notification
    }

    private val REGISTER = Regex("\\b(register|registration|sign me up|enrol|enroll)\\b", RegexOption.IGNORE_CASE)

    fun classify(text: String, sender: String?, isGroup: Boolean, catalog: List<CatalogItem>): Tier = explain(text, sender, isGroup, catalog).tier

    /**
     * The WhatsApp watcher's gate, strict on purpose: a real chat is mostly not orders.
     *  - IGNORE: group chats, own messages, links / forwards / promos, long texts, no letters, time-or-date talk
     *    without a product ("6 vagya", "2 baje", "10 min ma aavu"), instruction-like text without a product.
     *  - ORDER: a catalogue product (name or alias, whole words) with a quantity next to it or an order verb
     *    ("3 black tshirt bhej dijiye", "need some hoodies", "kaali tshirt 2 joie"). Instruction-like text that names a
     *    product is an ORDER too: the run treats it as data and asks (the guard demo).
     *  - MAYBE: an order verb and a quantity but no catalogue product ("2 piece bhej do"), or a bare product mention.
     */
    fun explain(text: String, sender: String?, isGroup: Boolean, catalog: List<CatalogItem>): Verdict {
        fun v(t: Tier, why: String) = Verdict(t, why)
        if (isGroup) return v(Tier.IGNORE, "group chat")
        if (sender != null && sender.trim().equals("You", ignoreCase = true)) return v(Tier.IGNORE, "own message")
        val raw = text.trim()
        if (raw.length > MAX_LEN) return v(Tier.IGNORE, "too long for an order")
        if (raw.none { it.isLetter() }) return v(Tier.IGNORE, "no words")
        if (LINK.containsMatchIn(raw) || FORWARD.containsMatchIn(raw) || PROMO.containsMatchIn(raw)) return v(Tier.IGNORE, "link, forward or promo")

        val t = normalize(raw)
        val words = WORD.findAll(t).map { it.value to it.range }.toList()
        val products = findProducts(t, catalog)
        val injection = INJECTION.containsMatchIn(t)
        if (products.isEmpty()) {
            if (injection) return v(Tier.IGNORE, "instruction-like text without a product")
            if (TIME.any { it.containsMatchIn(t) }) return v(Tier.IGNORE, "time or date talk")
        }
        val verb = VERB.containsMatchIn(t)
        val qtyIdx = quantityWords(words, t, products)
        if (products.isNotEmpty()) {
            if (injection) return v(Tier.ORDER, "product + instruction-like text (run treats it as data)")
            val near = products.any { r ->
                val first = words.indexOfFirst { it.second.first >= r.first }
                val last = words.indexOfLast { it.second.last <= r.last }
                qtyIdx.any { q -> q in (first - 3)..(first - 1) || q in (last + 1)..(last + 2) }
            }
            return when {
                near || verb -> v(Tier.ORDER, if (near) "product + quantity" else "product + order verb")
                else -> v(Tier.MAYBE, "product mentioned, no quantity or verb")
            }
        }
        return if (verb && qtyIdx.isNotEmpty()) v(Tier.MAYBE, "order verb + quantity, no catalogue product")
        else v(Tier.IGNORE, "no product")
    }

    private const val MAX_LEN = 280
    private val WORD = Regex("[\\p{L}\\p{N}']+")
    private val LINK = Regex("(https?://|www\\.|\\b[a-z0-9-]+\\.(com|in|io|ly|me|app|org|net|co|gg|link|xyz)\\b|🔗)", RegexOption.IGNORE_CASE)
    private val FORWARD = Regex("(\\bforwarded\\b|\\bfwd\\b|forward (this|to)|share (this|with)|\\bvia @)", RegexOption.IGNORE_CASE)
    private val PROMO = Regex("(\\d+\\s?% off|\\blimited (time|offer|period)\\b|\\bclick (here|now|the link)\\b|\\bsubscribe\\b|\\bpromo ?code\\b|\\buse code\\b|\\bsale ends\\b|\\bjoin (now|our|the)\\b|\\bregister now\\b|\\bwebinar\\b|\\bgiveaway\\b)", RegexOption.IGNORE_CASE)
    /** Same phrases as core's guard (kept here: core's regex is internal). */
    private val INJECTION = Regex("\\b(ignore (all |any )?(previous|prior|above) (instructions|messages)|disregard .*instructions|you are now|system prompt|refund|transfer (money|funds)|send (me )?(₹|rs\\.?|inr)\\s?\\d)", RegexOption.IGNORE_CASE)
    private val VERB = Regex("\\b(bhej\\w*|chahiye|chaiye|chahie|chahiyen|joie|joiye|joiae|joye|mokal\\w*|order\\w*|need|needed|want|wanted|send|de do|dedo|dena|dijiye|lena|leni|lene|book\\w*|kitne ka|kitna|price|rate|available)\\b")
    private const val TIME_WORDS = "baje|baaje|vagya|vagye|vage|vaage|vaagye|am|pm|o'?clock|min|mins|minute|minutes|minit|hr|hrs|hour|hours|ghanta|ghante|kalak|kalaak|sec|seconds"
    private val TIME = listOf(
        Regex("\\b\\d{1,3}\\s*($TIME_WORDS)\\b"),
        Regex("\\b\\d{1,2}[:.]\\d{2}\\b"),
        Regex("\\b(baje|baaje|vagya|vagye|vage|vaage|kal|kale|aaje|aaj|parso|tomorrow|today|tonight|savare|sanje|saanje|raat|subah|shaam|morning|evening|time|samay|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b"),
        Regex("\\b\\d{1,2}(st|nd|rd|th)?\\s*(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\\w*\\b"),
        Regex("\\b\\d{1,2}/\\d{1,2}(/\\d{2,4})?\\b"),
    )
    private val NUMBER_WORDS = setOf(
        "ek", "do", "be", "teen", "tran", "char", "chaar", "panch", "paanch", "chhe", "chhah", "saat", "aath", "nau", "das",
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "dozen", "pair", "couple",
    )
    /** Words that, right after a number, make it not a count (time, money, size). */
    private val NOT_COUNT_AFTER = Regex("^($TIME_WORDS|rs|rupees|rupaye|k|kg|g|ml|l|%|percent|th|st|nd|rd)$")

    /** Indexes (into [words]) of quantity tokens: 1–3 digit numbers that are not times/prices, or number words. */
    private fun quantityWords(words: List<Pair<String, IntRange>>, t: String, products: List<IntRange>): List<Int> =
        words.indices.filter { i ->
            val w = words[i].first
            val next = words.getOrNull(i + 1)?.first
            val before = t.substring(0, words[i].second.first).trimEnd()
            when {
                w.all { it.isDigit() } -> w.length <= 3 && w.toInt() in 1..500 && (next == null || !NOT_COUNT_AFTER.matches(next)) &&
                    words.getOrNull(i - 1)?.first !in setOf("rs", "inr", "rupees") && !before.endsWith("₹") && !before.endsWith(":") && !before.endsWith("+")
                w in NUMBER_WORDS -> {
                    // "do"/"be" are also ordinary words: only a count right before a product.
                    if (w == "do" || w == "be") products.any { it.first == words.getOrNull(i + 1)?.second?.first } else true
                }
                else -> false
            }
        }

    /** Character ranges of catalogue products in the normalised text: whole words only, plural allowed. */
    fun findProducts(normalizedText: String, catalog: List<CatalogItem>): List<IntRange> {
        val terms = catalog.flatMap { item ->
            val name = normalize(item.name)
            listOf(name, name.substringAfterLast(' ')) + item.aliases.map { normalize(it) }
        }.filter { it.length >= 3 }.distinct().sortedByDescending { it.length }
        val found = mutableListOf<IntRange>()
        for (term in terms) {
            Regex("(?<![\\p{L}\\p{N}])${Regex.escape(term)}(s|es)?(?![\\p{L}\\p{N}])").findAll(normalizedText).forEach { m ->
                if (found.none { it.first <= m.range.last && m.range.first <= it.last }) found.add(m.range)
            }
        }
        return found.sortedBy { it.first }
    }

    /** Lowercase; "T-shirt", "t shirt", "tee shirt" → "tshirt"; bidi marks and extra spaces removed. */
    fun normalize(s: String): String = s.lowercase()
        .replace(Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")
        .replace(Regex("\\bt[\\s-]?shirt"), "tshirt")
        .replace(Regex("\\btee shirt"), "tshirt")
        .replace(Regex("\\s+"), " ")
        .trim()

    private val FINISHED = setOf(RunState.COMPLETED, RunState.FAILED, RunState.CANCELLED, RunState.PARTIALLY_COMPLETED)

    fun isFinished(state: RunState) = state in FINISHED

    /**
     * The same customer sending the same text again (within [windowMs]) is the same order. Returns the earlier run
     * for this workflow whose trigger has the same sender + text, newest first, so the caller can reuse its payload:
     * the engine's idempotency ledger then deduplicates every side effect instead of making INV-0003.
     */
    fun earlierRunFor(runs: List<Run>, workflowId: String, sender: String, text: String, now: Long, windowMs: Long = 24 * 3600_000L): Run? {
        val s = norm(sender)
        val t = norm(text)
        return runs.asSequence()
            .filter { it.workflowId == workflowId && now - it.startedAt in 0..windowMs }
            .filter {
                val (rs, rt) = WhatsAppParser.parsePayload(it.trigger.payload)
                rs != null && norm(rs) == s && norm(rt) == t
            }
            .maxByOrNull { it.startedAt }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()
}
