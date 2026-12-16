package com.naanstop.kriyanta.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.RemoveShoppingCart
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Input
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.ShortText
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.Textsms
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.VariableKind
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.ui.theme.K
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Devanagari line for each action. No longer shown in the UI chrome; kept for reference. */
val ACTION_HI = mapOf(
    "ai.extract" to "जानकारी निकालें",
    "ocr.read" to "रसीद पढ़ें",
    "validate.required" to "जाँच",
    "catalog.lookup" to "दाम देखें",
    "math.multiply" to "गुणा",
    "math.add" to "जोड़",
    "text.classify" to "श्रेणी",
    "id.generate" to "नंबर बनाएँ",
    "sheet.find_duplicate" to "दोहराव जाँच",
    "sheet.append_row" to "शीट में जोड़ें",
    "invoice.generate" to "बिल बनाएँ",
    "message.prepare" to "संदेश तैयार",
    "message.send" to "भेजें",
    "calendar.create_event" to "कैलेंडर",
    "stock.check" to "स्टॉक जाँच",
    "stock.deduct" to "स्टॉक घटाएँ",
)

/** What each action does, in words a shopkeeper uses. The compiler's own step title stays in the step detail. */
val ACTION_PLAIN = mapOf(
    "ai.extract" to "Read the message",
    "ocr.read" to "Scan the receipt photo",
    "validate.required" to "Check nothing is missing",
    "catalog.lookup" to "Look up the price",
    "math.multiply" to "Work out the amount",
    "math.add" to "Add up the total",
    "text.classify" to "Pick a category",
    "id.generate" to "Give it a number",
    "sheet.find_duplicate" to "Check it is not a repeat",
    "sheet.append_row" to "Add to the sheet",
    "invoice.generate" to "Make the PDF bill",
    "message.prepare" to "Write the reply",
    "message.send" to "Send confirmation",
    "calendar.create_event" to "Add to calendar",
    "stock.check" to "Check it is in stock",
    "stock.deduct" to "Take it off the stock",
)

/** Plain step title for the main views: "Read the order", "Add to Orders sheet", "Make the PDF bill". */
fun plainTitle(step: Step, scenario: ScenarioId? = null): String {
    val sheet = (step.inputs["sheet"] as? kotlinx.serialization.json.JsonPrimitive)?.content
    return when (step.action) {
        "ai.extract" -> when (scenario) {
            ScenarioId.ORDERS -> "Read the order"
            ScenarioId.EXPENSES -> "Read the receipt"
            ScenarioId.EVENTS -> "Read the sign-up"
            null -> "Read the message"
        }
        "sheet.append_row" -> if (!sheet.isNullOrBlank()) "Add to $sheet sheet" else "Add to the sheet"
        "message.send" -> if (step.title.contains("email", true)) "Send the email" else "Send confirmation"
        "message.prepare" -> if (step.title.contains("email", true)) "Write the email" else "Write the reply"
        "id.generate" -> if (step.title.contains("invoice", true)) "Make the bill number" else "Give it a number"
        else -> ACTION_PLAIN[step.action] ?: step.title
    }
}

val ACTION_ICON: Map<String, ImageVector> = mapOf(
    "ai.extract" to Icons.Outlined.AutoAwesome,
    "ocr.read" to Icons.Outlined.DocumentScanner,
    "validate.required" to Icons.Outlined.Checklist,
    "catalog.lookup" to Icons.Outlined.Search,
    "math.multiply" to Icons.Outlined.Close,
    "math.add" to Icons.Outlined.Add,
    "text.classify" to Icons.Outlined.Sell,
    "id.generate" to Icons.Outlined.Tag,
    "sheet.find_duplicate" to Icons.Outlined.ContentCopy,
    "sheet.append_row" to Icons.Outlined.TableRows,
    "invoice.generate" to Icons.Outlined.Description,
    "message.prepare" to Icons.Outlined.Textsms,
    "message.send" to Icons.Outlined.Send,
    "calendar.create_event" to Icons.Outlined.EventAvailable,
    "stock.check" to Icons.Outlined.Inventory2,
    "stock.deduct" to Icons.Outlined.RemoveShoppingCart,
)

/** Actions that change records or leave the phone. Core's registry is the authority when it has the action. */
val SIDE_EFFECT_ACTIONS = setOf("sheet.append_row", "invoice.generate", "message.prepare", "message.send", "calendar.create_event", "stock.deduct")

data class KindMeta(val label: String, val hi: String, val icon: ImageVector, val hint: String)

val KIND: Map<VariableKind, KindMeta> = mapOf(
    VariableKind.INPUT to KindMeta("From the message", "इनपुट", Icons.Outlined.Input, "changes every time"),
    VariableKind.LOOKUP to KindMeta("Looked up", "खोज", Icons.Outlined.Search, "fetched each run"),
    VariableKind.DERIVED to KindMeta("Calculated", "गणना", Icons.Outlined.Calculate, "computed from others"),
    VariableKind.CONSTANT to KindMeta("Fixed", "स्थिर", Icons.Outlined.PushPin, "same every time"),
    VariableKind.GENERATED to KindMeta("New each time", "नया", Icons.Outlined.Tag, "next number"),
    VariableKind.TEMPLATE to KindMeta("Template", "साँचा", Icons.Outlined.ShortText, "built from the others"),
)

data class ScenarioMeta(val title: String, val hi: String, val blurb: String, val minutes: Int)

val SCENARIOS = mapOf(
    ScenarioId.ORDERS to ScenarioMeta("WhatsApp orders", "ऑर्डर", "Order message to sheet, bill and confirmation", 4),
    ScenarioId.EXPENSES to ScenarioMeta("Expense receipts", "ख़र्च", "Receipt photo to expense sheet and claim email", 3),
    ScenarioId.EVENTS to ScenarioMeta("Event sign-ups", "पंजीकरण", "Registration to participant list, ID and calendar", 2),
)

val RUN_LABEL = mapOf(
    RunState.CREATED to "Created", RunState.VALIDATED to "Validated", RunState.RUNNING to "Running",
    RunState.WAITING_FOR_APPROVAL to "Needs approval", RunState.WAITING_FOR_INPUT to "Needs an answer",
    RunState.COMPLETED to "Completed", RunState.FAILED to "Failed", RunState.RETRYING to "Retrying",
    RunState.CANCELLED to "Cancelled", RunState.PARTIALLY_COMPLETED to "Partly done",
)

val STEP_LABEL = mapOf(
    StepState.PENDING to "Pending", StepState.READY to "Ready", StepState.RUNNING to "Running",
    StepState.WAITING_APPROVAL to "Waiting for approval", StepState.WAITING_INPUT to "Waiting for answer",
    StepState.SUCCEEDED to "Done", StepState.FAILED to "Failed", StepState.SKIPPED to "Skipped",
    StepState.RETRYING to "Retrying", StepState.DEDUPLICATED to "Already done",
)

enum class Tone { Go, Stop, Wait, Run, Slate, Idle, Dedup, Off }

fun runTone(s: RunState) = when (s) {
    RunState.COMPLETED -> Tone.Go
    RunState.FAILED -> Tone.Stop
    RunState.CANCELLED, RunState.PARTIALLY_COMPLETED -> Tone.Slate
    RunState.WAITING_FOR_APPROVAL, RunState.WAITING_FOR_INPUT -> Tone.Wait
    else -> Tone.Run
}

fun stepTone(s: StepState) = when (s) {
    StepState.SUCCEEDED -> Tone.Go
    StepState.FAILED -> Tone.Stop
    StepState.DEDUPLICATED -> Tone.Dedup
    StepState.SKIPPED -> Tone.Off
    StepState.PENDING, StepState.READY -> Tone.Idle
    StepState.WAITING_APPROVAL, StepState.WAITING_INPUT -> Tone.Wait
    else -> Tone.Run
}

/** Text and icon colour for a tone on the light ground. Sun and Orange are decoration only, never text. */
fun toneColor(t: Tone): Color = when (t) {
    Tone.Go -> K.GoText
    Tone.Stop -> K.StopText
    Tone.Wait -> K.WaitText
    Tone.Run -> K.Royal
    Tone.Slate, Tone.Dedup -> K.Ink2
    Tone.Idle, Tone.Off -> K.Ink3
}

val RunState.finished get() = this in setOf(RunState.COMPLETED, RunState.FAILED, RunState.CANCELLED, RunState.PARTIALLY_COMPLETED)

private val inr: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 }
fun rupee(n: Double?): String = if (n == null) "" else "₹" + inr.format(n)
fun rupee(s: String): String = s.toDoubleOrNull()?.let { rupee(it) } ?: s

fun timeAgo(at: Long, now: Long = System.currentTimeMillis()): String {
    val s = ((now - at) / 1000).coerceAtLeast(0)
    if (s < 45) return "just now"
    val m = (s + 30) / 60
    if (m < 60) return "$m min ago"
    val h = (m + 30) / 60
    if (h < 24) return "$h h ago"
    return SimpleDateFormat("d MMM", Locale("en", "IN")).format(Date(at))
}

fun clockTime(at: Long): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(at))

private val HEADER = Regex("""^\s*\[[^\]]{4,40}\]\s*([^:\n]{1,60}):\s*([\s\S]*)$""")

/** "[15/12/26, 10:41 am] Priya Nair: text" → (sender, text). A bare message has no sender. */
fun parseShared(payload: String): Pair<String?, String> {
    val m = HEADER.find(payload) ?: return null to payload.trim()
    return m.groupValues[1].trim() to m.groupValues[2].trim()
}

/** "calc_total.result" → "total", "lookup_price.unit_price" → "unit price". */
fun valueLabel(k: String): String {
    val parts = k.split('.')
    if (parts.size < 2) return k.replace('_', ' ')
    val last = parts.last()
    return if (last in setOf("result", "id", "label", "text")) {
        parts.first().replace(Regex("^(calc|gen|make|classify|read|lookup)_"), "").replace('_', ' ')
    } else last.replace('_', ' ')
}

fun Workflow.approvals() = steps.count { it.requiresApproval }

fun isSideEffect(action: String): Boolean =
    runCatching { com.naanstop.kriyanta.AppGraph.engine.actions[action]?.sideEffect }.getOrNull() ?: (action in SIDE_EFFECT_ACTIONS)
