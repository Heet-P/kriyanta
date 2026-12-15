package com.naanstop.kriyanta.capture

import com.naanstop.kriyanta.core.ActionSpec
import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.DemoEventType
import com.naanstop.kriyanta.core.DemoTrace
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The `compile_screen` request input (see docs/ANDROID_CHANGES.md and app/src/ai/protocol.ts CompileScreenInput):
 * { frames: [{t, app, text, newText}], narration, scenario, actions, context }.
 * Pure, so CORE's shape and this one can be checked against each other in tests.
 */
object ScreenCompileInput {
    fun build(
        trace: DemoTrace,
        actions: Collection<ActionSpec>,
        shopName: String,
        catalog: List<CatalogItem>,
        sheets: Map<String, List<String>>,
        accountsEmail: String? = null,
    ): JsonObject = buildJsonObject {
        putJsonArray("frames") {
            trace.events.filter { it.type == DemoEventType.SCREEN_TEXT }.forEach { e ->
                addJsonObject {
                    put("t", (e.at - trace.startedAt).coerceAtLeast(0))
                    put("app", e.app)
                    put("text", e.context ?: "")
                    put("newText", e.value ?: "")
                }
            }
        }
        put("narration", trace.narration)
        put("scenario", trace.scenario.name.lowercase())
        putJsonArray("actions") {
            actions.forEach { a ->
                addJsonObject {
                    put("id", a.id)
                    put("description", a.description)
                    putJsonObject("inputs") {
                        a.inputs.forEach { (k, v) -> putJsonObject(k) { put("type", v.type); put("required", v.required) } }
                    }
                    putJsonObject("outputs") { a.outputs.forEach { (k, v) -> put(k, v) } }
                    put("sideEffect", a.sideEffect)
                    put("mustApprove", a.mustApprove)
                }
            }
        }
        putJsonObject("context") {
            put("shopName", shopName)
            putJsonArray("catalog") { catalog.forEach { add("${it.name} (₹${formatPrice(it.unitPrice)})") } }
            putJsonObject("sheets") { sheets.forEach { (name, cols) -> putJsonArray(name) { cols.forEach { add(it) } } } }
            if (accountsEmail != null) put("accountsEmail", accountsEmail)
            put("messageFormat", "[15/12/26, 10:41 am] Sender Name: message text (WhatsApp copy format; the sender header names the customer)")
        }
    }

    private fun formatPrice(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
}
