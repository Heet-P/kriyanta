package com.naanstop.kriyanta.data

import android.content.Context
import android.util.Log
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.CalendarEvent
import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Invoice
import com.naanstop.kriyanta.core.Sheet
import com.naanstop.kriyanta.core.WorldPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/** Everything the connectors read and write, as one serialisable snapshot. */
@Serializable
data class WorldState(
    val catalog: List<CatalogItem> = emptyList(),
    val sheets: Map<String, Sheet> = emptyMap(),
    val invoices: List<Invoice> = emptyList(),
    val drafts: List<Draft> = emptyList(),
    val calendar: List<CalendarEvent> = emptyList(),
    /** Sender name (lowercase) → phone, learned from chats and WhatsApp notifications. */
    val phones: Map<String, String> = emptyMap(),
    /** Last time a row was mirrored to Google Sheets, or the last mirror error (shown on the Sheet screen). */
    val mirrorNote: String? = null,
)

/**
 * WorldPort over a JSON file in filesDir, seeded with the demo shop. Every write updates [state] so Compose
 * screens refresh live. Appended rows are mirrored to Google Sheets when connected; mirror failures are
 * logged and shown, never fatal.
 */
class FileWorld(context: Context, private val scope: CoroutineScope) : WorldPort {
    private val file = JsonFile(File(context.filesDir, "world.json"), WorldState.serializer())
    private val _state = MutableStateFlow(file.read()?.let(::withSampleStock) ?: seed())
    val state: StateFlow<WorldState> = _state.asStateFlow()

    override val shopName: String get() = Samples.SHOP

    private fun seed() = WorldState(
        catalog = Samples.catalog,
        sheets = Samples.sheets(),
        phones = Samples.chats.mapNotNull { c -> c.phone?.let { c.from.lowercase() to it } }.toMap(),
    )

    /** Shops saved before stock existed get the demo counts once; a count the owner set is never replaced. */
    private fun withSampleStock(w: WorldState): WorldState {
        val sample = Samples.catalog.associate { it.sku to it.stock }
        if (w.catalog.any { it.stock != null }) return w
        return w.copy(catalog = w.catalog.map { it.copy(stock = sample[it.sku]) })
    }

    private inline fun mutate(f: (WorldState) -> WorldState) {
        _state.update(f)
        file.write(_state.value)
    }

    override fun catalog(): List<CatalogItem> = _state.value.catalog
    override fun sheet(name: String): Sheet? = _state.value.sheets[name]
        ?: _state.value.sheets.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    override suspend fun appendRow(sheet: String, row: Map<String, JsonPrimitive>): Int {
        var rowNo = 0
        var columns: List<String> = emptyList()
        var tab = sheet
        mutate { w ->
            val key = w.sheets.keys.firstOrNull { it.equals(sheet, ignoreCase = true) } ?: sheet
            tab = key
            val cur = w.sheets[key] ?: Sheet(key, row.keys.toList(), emptyList())
            val cols = cur.columns + row.keys.filter { it !in cur.columns }
            val next = cur.copy(columns = cols, rows = cur.rows + row)
            rowNo = next.rows.size
            columns = cols
            w.copy(sheets = w.sheets + (key to next))
        }
        AppGraph.sheetMirror?.let { mirror ->
            scope.launch {
                runCatching { mirror.append(tab, columns, row) }
                    .onSuccess { mutate { it.copy(mirrorNote = "Row $rowNo copied to Google Sheets") } }
                    .onFailure { e ->
                        Log.w("Kriyanta", "Google Sheets mirror failed", e)
                        mutate { it.copy(mirrorNote = "Google Sheets did not take row $rowNo: ${e.message ?: e.javaClass.simpleName}") }
                    }
            }
        }
        return rowNo
    }

    override fun saveInvoice(invoice: Invoice) = mutate { w ->
        w.copy(invoices = w.invoices.filterNot { it.invoiceNo == invoice.invoiceNo } + invoice)
    }

    override fun invoices(): List<Invoice> = _state.value.invoices

    override fun saveDraft(draft: Draft) = mutate { w -> w.copy(drafts = w.drafts.filterNot { it.id == draft.id } + draft) }
    override fun drafts(): List<Draft> = _state.value.drafts
    override fun markDraftSent(id: String) = mutate { w -> w.copy(drafts = w.drafts.map { if (it.id == id) it.copy(sent = true) else it }) }

    override fun addCalendarEvent(event: CalendarEvent) = mutate { w -> w.copy(calendar = w.calendar.filterNot { it.id == event.id } + event) }

    override fun phoneFor(sender: String): String? {
        val key = sender.trim().lowercase()
        if (key.isEmpty()) return null
        val phones = _state.value.phones
        return phones[key] ?: phones.entries.firstOrNull { (k, _) -> k.split(' ').first() == key.split(' ').first() }?.value
    }

    override fun adjustStock(sku: String, delta: Int): Int? {
        var left: Int? = null
        mutate { w ->
            w.copy(catalog = w.catalog.map { item ->
                val now = item.stock
                if (item.sku != sku || now == null) item
                else item.copy(stock = maxOf(0, now + delta)).also { left = it.stock }
            })
        }
        return left
    }

    /** The owner set the count on the Sheet screen (restocked, or counted the shelf). */
    fun setStock(sku: String, count: Int) = mutate { w ->
        w.copy(catalog = w.catalog.map { if (it.sku == sku) it.copy(stock = maxOf(0, count)) else it })
    }

    /** Remember a sender's number (from a WhatsApp notification's Person URI, or a typed message). */
    fun rememberPhone(sender: String, phone: String) = mutate { w -> w.copy(phones = w.phones + (sender.trim().lowercase() to phone)) }

    /** Back to the seeded demo shop: empty Orders, no invoices or drafts. */
    fun reset() {
        _state.value = seed()
        file.write(_state.value)
    }
}
