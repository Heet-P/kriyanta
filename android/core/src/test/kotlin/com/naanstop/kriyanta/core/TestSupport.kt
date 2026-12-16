package com.naanstop.kriyanta.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** In-memory WorldPort seeded from SampleData (what the app's FileWorld does with JSON files). */
class MemoryWorld : WorldPort {
    override val shopName = SampleData.SHOP_NAME
    val sheets = LinkedHashMap(SampleData.SHEETS)
    val invoices = mutableListOf<Invoice>()
    val drafts = mutableListOf<Draft>()
    val calendar = mutableListOf<CalendarEvent>()

    val stock = SampleData.CATALOG.associate { it.sku to it.stock }.toMutableMap()
    override fun catalog() = SampleData.CATALOG.map { it.copy(stock = stock[it.sku]) }
    override fun adjustStock(sku: String, delta: Int): Int? {
        val now = stock[sku] ?: return null
        return maxOf(0, now + delta).also { stock[sku] = it }
    }
    override fun sheet(name: String) = sheets[name]
    override suspend fun appendRow(sheet: String, row: Map<String, JsonPrimitive>): Int {
        val s = sheets[sheet] ?: Sheet(sheet, row.keys.toList(), emptyList())
        val next = s.copy(columns = s.columns + row.keys.filter { it !in s.columns }, rows = s.rows + row)
        sheets[sheet] = next
        return next.rows.size
    }
    override fun saveInvoice(invoice: Invoice) { invoices.removeAll { it.invoiceNo == invoice.invoiceNo }; invoices.add(invoice) }
    override fun invoices() = invoices.toList()
    override fun saveDraft(draft: Draft) { drafts.removeAll { it.id == draft.id }; drafts.add(draft) }
    override fun drafts() = drafts.toList()
    override fun markDraftSent(id: String) { drafts.replaceAll { if (it.id == id) it.copy(sent = true) else it } }
    override fun addCalendarEvent(event: CalendarEvent) { calendar.removeAll { it.id == event.id }; calendar.add(event) }
    override fun phoneFor(sender: String) = SampleData.phoneFor(sender)

    fun rows(sheet: String) = sheets.getValue(sheet).rows
}

class FakeEffects : PlatformEffects {
    val pdfs = mutableListOf<String>()
    val ocrCalls = mutableListOf<String>()
    val delivered = mutableListOf<Draft>()
    var ocrText = SampleData.SAMPLE_RECEIPT_TEXT
    override suspend fun renderInvoicePdf(invoice: Invoice): String = "/files/invoices/${invoice.invoiceNo}.pdf".also { pdfs.add(it) }
    override suspend fun ocr(imageRef: String): String { ocrCalls.add(imageRef); return ocrText }
    override suspend fun deliver(draft: Draft): Boolean { delivered.add(draft); return true }
}

class MemoryStore : RunStore {
    val runs = LinkedHashMap<String, Run>()
    val ledger = LinkedHashMap<String, Map<String, JsonElement>>()
    override fun save(run: Run) { runs[run.id] = run }
    override fun load(id: String) = runs[id]
    override fun all() = runs.values.toList()
    override fun ledgerContains(key: String) = key in ledger
    override fun ledgerPut(key: String, output: Map<String, JsonElement>) { ledger[key] = output }
    override fun ledgerGet(key: String) = ledger[key]
}

class FakeAi(private val handler: suspend (task: String, input: JsonElement, timeoutMs: Long) -> AiResponse) : AiPort {
    val calls = mutableListOf<Pair<String, JsonElement>>()
    override suspend fun call(task: String, input: JsonElement, timeoutMs: Long): AiResponse {
        calls.add(task to input)
        return handler(task, input, timeoutMs)
    }
}

/** One engine over in-memory ports, on the test's virtual clock (no artificial step latency). */
internal class Harness(scope: TestScope, val ai: AiPort? = null, val world: MemoryWorld = MemoryWorld(), val store: MemoryStore = MemoryStore(), deviceAi: AiPort? = null) {
    val effects = FakeEffects()
    val engine = createEngine(world, effects, ai, store, scope.backgroundScope, clock = { scope.testScheduler.currentTime }, latencyMs = 0L..0L, deviceAi = deviceAi) as EngineImpl
}

suspend fun RunController.waitFor(vararg states: RunState): Run = run.first { it.state in states }

suspend fun RunController.approveAndFinish(stepId: String = "send_message"): Run {
    waitFor(RunState.WAITING_FOR_APPROVAL)
    approve(stepId)
    return await()
}

fun stepStates(run: Run): Map<String, StepState> = run.steps.mapValues { it.value.state }

fun prim(v: Any): JsonPrimitive = if (v is Number) numJson(v.toDouble()) else JsonPrimitive(v.toString())

fun row(vararg pairs: Pair<String, Any>): Map<String, JsonPrimitive> = pairs.associate { (k, v) -> k to prim(v) }

fun shared(id: String) = SampleData.formatSharedMessage(SampleData.chatById(id), SampleData.ZONE)

fun input(s: ScenarioId, i: Int) = SampleData.SAMPLE_INPUTS.getValue(s)[i].second

fun msg(payload: String) = RunTrigger(TriggerType.SHARED_MESSAGE, payload)
