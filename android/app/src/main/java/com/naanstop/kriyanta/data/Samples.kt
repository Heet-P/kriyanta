package com.naanstop.kriyanta.data

import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.ChatMessage
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.SampleData
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.Sheet

/** The demo shop's seed data and sample demonstrations, as the UI sees them (backed by core's SampleData). */
data class SampleInput(val label: String, val payload: String)

object Samples {
    const val SHOP = SampleData.SHOP_NAME
    const val ACCOUNTS_EMAIL = SampleData.ACCOUNTS_EMAIL

    val catalog: List<CatalogItem> get() = SampleData.CATALOG
    val chats: List<ChatMessage> get() = SampleData.CHATS
    fun sheets(): Map<String, Sheet> = LinkedHashMap(SampleData.SHEETS)

    fun formatShared(from: String, text: String, at: Long): String = SampleData.formatSharedMessage(from, text, at)

    val inputs: Map<ScenarioId, List<SampleInput>> by lazy {
        SampleData.SAMPLE_INPUTS.mapValues { (_, l) -> l.map { SampleInput(it.first, it.second) } }
    }

    val traces: Map<ScenarioId, DemoTrace> get() = SampleData.SAMPLE_TRACES

    fun isImagePayload(p: String) = p.startsWith(SampleData.SAMPLE_RECEIPT_REF) || p.startsWith("content://") ||
        p.startsWith("file://") || Regex("""\.(png|jpe?g|webp)$""", RegexOption.IGNORE_CASE).containsMatchIn(p)
}
