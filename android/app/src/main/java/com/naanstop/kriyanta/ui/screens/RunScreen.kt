package com.naanstop.kriyanta.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Textsms
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Invoice
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.integrations.RunSummary
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.clockTime
import com.naanstop.kriyanta.ui.components.BoardHeader
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.RunChip
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.YellowButton
import com.naanstop.kriyanta.ui.finished
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.parseShared
import com.naanstop.kriyanta.ui.rupee
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import com.naanstop.kriyanta.ui.valueLabel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val WaGreen = Color(0xFF12945A)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunScreen(vm: KriyantaViewModel, runId: String, padding: PaddingValues, onRun: (String) -> Unit) {
    val flow = remember(runId) { vm.runFlow(runId) }
    val run by flow.collectAsState(initial = AppData.runs.load(runId))
    val world by AppData.world.state.collectAsStateWithLifecycle()
    val r = run
    if (r == null) { EmptyNote("This run is not on this phone any more.", Modifier.padding(padding).padding(20.dp)); return }
    val wf = remember(r.workflowId, r.workflowVersion) { vm.workflowFor(r) }
    val ctx = LocalContext.current

    val approvalStep = r.steps.values.firstOrNull { it.state == StepState.WAITING_APPROVAL }?.stepId
    val asking = r.state == RunState.WAITING_FOR_INPUT && r.clarification != null
    var sheetDismissed by rememberSaveable(runId, r.state, approvalStep) { mutableStateOf(false) }

    val drafts = world.drafts.filter { it.runId == r.id }
    val summary = remember(r, wf, drafts) { runCatching { RunSummary.of(r, wf, drafts) }.getOrNull() }
    val invoice = invoiceOf(r, wf, world.invoices)
    val draft = drafts.lastOrNull()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoardHeader(
            "चलाएँ", runTitle(r),
            Modifier.padding(horizontal = 4.dp),
            sub = listOfNotNull(wf?.name, wf?.let { "v${it.version}" }, if (r.trigger.source == "whatsapp_notification") "from WhatsApp" else null).joinToString(" · "),
        )
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RunChip(r.state)
            Spacer(Modifier.weight(1f))
            if (r.state.finished && wf != null) {
                LineButton("Run again", { vm.startRun(wf, r.trigger.payload)?.let(onRun) }, icon = Icons.Outlined.Repeat)
            }
        }

        MessageBubble(r.trigger.payload, r.startedAt)

        if (approvalStep != null && sheetDismissed) {
            ActionBanner(Icons.Outlined.Lock, "Waiting for your approval", summary?.headline() ?: "Review before it leaves the phone", "Review") { sheetDismissed = false }
        }
        if (asking && sheetDismissed) {
            ActionBanner(Icons.Outlined.HelpOutline, "Kriyanta needs one answer", r.clarification?.question ?: "", "Answer") { sheetDismissed = false }
        }
        if (r.state == RunState.COMPLETED && r.steps.values.any { it.state == StepState.DEDUPLICATED } && r.steps.values.none { it.state == StepState.SUCCEEDED && wf?.steps?.firstOrNull { s -> s.id == it.stepId }?.action?.let { a -> isSideEffect(a) } == true }) {
            ActionBanner(Icons.Outlined.Repeat, "Already done, nothing written twice", "This order was handled before. No new row, bill or message.", null) {}
        }

        if (wf != null) {
            Surface(shape = RoundedCornerShape(18.dp), color = K.Navy900, border = androidx.compose.foundation.BorderStroke(1.dp, K.Navy750)) {
                Box(Modifier.padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 14.dp)) { RouteGraph(wf, run = r) }
            }
        }

        val values = valuesFound(r, wf)
        if (values.first.isNotEmpty()) {
            SectionLabel("Values found in this message")
            ValuesGrid(values.first, values.second)
        }

        if (invoice != null || draft != null) SectionLabel("What it made")
        if (invoice != null) InvoiceCard(invoice, onOpen = {
            val p = invoice.pdfPath
            if (p.isNullOrBlank() || !Platform.openPdf(ctx, p)) vm.say("No PDF viewer found. Use Share instead.")
        }, onShare = { invoice.pdfPath?.let { Platform.sharePdf(ctx, it) } })
        if (draft != null) DraftCard(draft)

        SectionLabel("Log", trailing = { Text(r.id, style = MonoSmall, color = K.Navy400) })
        RunLog(r)
    }

    if (approvalStep != null && !sheetDismissed) {
        ModalBottomSheet(
            onDismissRequest = { sheetDismissed = true }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = K.Paper, dragHandle = { Box(Modifier.padding(top = 10.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(K.Text2.copy(alpha = 0.4f))) },
        ) {
            ApprovalSheet(summary, draft, invoice,
                onApprove = { vm.approve(r.id, approvalStep) },
                onReject = { vm.reject(r.id, approvalStep) })
        }
    }
    if (asking && !sheetDismissed) {
        ModalBottomSheet(
            onDismissRequest = { sheetDismissed = true }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = K.Navy850,
        ) {
            QuestionSheet(r) { vm.answer(r.id, it) }
        }
    }
}

private fun runTitle(r: Run) = when (r.state) {
    RunState.WAITING_FOR_APPROVAL -> "Ready. Waiting for your tap."
    RunState.WAITING_FOR_INPUT -> "One question before it goes on"
    RunState.COMPLETED -> if (r.steps.values.any { it.state == StepState.DEDUPLICATED }) "Already handled. Nothing done twice." else "Done. Nothing typed by hand."
    RunState.FAILED -> "Stopped before writing anything wrong"
    RunState.CANCELLED -> "Cancelled"
    RunState.PARTIALLY_COMPLETED -> "Partly done"
    else -> "Running on a new message"
}

@Composable
private fun MessageBubble(payload: String, at: Long) {
    val (sender, text) = parseShared(payload)
    val image = Samples.isImagePayload(text)
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(WaGreen), contentAlignment = Alignment.Center) {
            Text(initials(sender ?: "?"), style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp))
                .background(K.Navy800).padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(sender ?: if (image) "Shared photo" else "Shared message", style = MaterialTheme.typography.labelLarge, color = K.GoHi)
            Spacer(Modifier.height(2.dp))
            Text(if (image) "Receipt photo · read on this phone with ML Kit" else text, style = MaterialTheme.typography.bodyLarge, color = K.OnNavy)
            Text(clockTime(at).take(5), style = MaterialTheme.typography.bodySmall, color = K.Navy400, modifier = Modifier.align(Alignment.End))
        }
    }
}

private fun initials(name: String) = name.split(' ').filter { it.firstOrNull()?.isLetter() == true }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "#" }

@Composable
private fun ActionBanner(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, action: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2B2610)).border(1.dp, K.YellowLo, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.Yellow)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Navy200, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) YellowButton(action, onClick)
    }
}

/** (fields from the extractor, missing names). */
private fun valuesFound(r: Run, wf: Workflow?): Pair<List<Pair<String, String?>>, List<String>> {
    wf ?: return emptyList<Pair<String, String?>>() to emptyList()
    val ex = wf.steps.firstOrNull { it.action == "ai.extract" } ?: return emptyList<Pair<String, String?>>() to emptyList()
    val out = r.steps[ex.id]?.output ?: return emptyList<Pair<String, String?>>() to emptyList()
    val missing = (out["missing"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val fields = out.filterKeys { it != "missing" }.map { (k, v) -> k.replace('_', ' ') to text(v) }
    val extra = mutableListOf<Pair<String, String?>>()
    for (s in wf.steps.filter { it.action in setOf("catalog.lookup", "math.multiply", "math.add", "id.generate", "text.classify") }) {
        val o = r.steps[s.id]?.output ?: continue
        for ((k, v) in o) if (k in setOf("unit_price", "matched_name", "result", "id", "label")) extra += valueLabel("${s.id}.$k") to text(v)
    }
    return (fields + extra) to missing
}

private fun text(v: JsonElement?): String? = when (v) {
    null, JsonNull -> null
    is JsonPrimitive -> v.contentOrNull?.takeIf { it.isNotBlank() }
    is JsonArray -> v.joinToString(", ") { text(it) ?: "" }
    is JsonObject -> v.toString()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValuesGrid(values: List<Pair<String, String?>>, missing: List<String>) {
    Panel(padding = PaddingValues(14.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.animateContentSize()) {
            values.forEach { (k, v) ->
                AnimatedVisibility(true, enter = fadeIn()) {
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (v == null) Color(0xFF3A1714) else K.Navy800).padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(k, style = MaterialTheme.typography.labelSmall, color = K.Navy300)
                        Text(
                            v?.let { if (k.contains("price") || k == "total") rupee(it) else it } ?: "missing",
                            style = MaterialTheme.typography.titleMedium, color = if (v == null) K.StopHi else K.OnNavy,
                        )
                    }
                }
            }
        }
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, null, tint = K.Yellow, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text("Not in the message: ${missing.joinToString(", ")}. Kriyanta asks instead of guessing.", style = MaterialTheme.typography.bodySmall, color = K.Navy200)
            }
        }
    }
}

private fun invoiceOf(r: Run, wf: Workflow?, all: List<Invoice>): Invoice? {
    val step = wf?.steps?.firstOrNull { it.action == "invoice.generate" } ?: return null
    val out = r.steps[step.id]?.output ?: return null
    val no = (out["invoice_no"] as? JsonPrimitive)?.contentOrNull ?: return null
    val path = (out["pdf_path"] as? JsonPrimitive)?.contentOrNull
    return all.lastOrNull { it.invoiceNo == no }?.let { if (it.pdfPath.isNullOrBlank() && path != null) it.copy(pdfPath = path) else it }
}

@Composable
private fun InvoiceCard(inv: Invoice, onOpen: () -> Unit, onShare: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF9E2A45)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Description, null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(inv.invoiceNo, style = MaterialTheme.typography.titleMedium, color = K.OnNavy)
                Text("${inv.customer} · ${inv.items.joinToString { "${inv.qtyText(it.qty)} × ${it.name}" }}", style = MaterialTheme.typography.bodySmall, color = K.Navy300, maxLines = 2)
            }
            Text(rupee(inv.total), style = MaterialTheme.typography.titleLarge, color = K.Yellow)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LineButton("Open PDF", onOpen, Modifier.weight(1f), icon = Icons.Outlined.OpenInNew, enabled = !inv.pdfPath.isNullOrBlank())
            LineButton("Share", onShare, Modifier.weight(1f), icon = Icons.Outlined.Share, enabled = !inv.pdfPath.isNullOrBlank())
        }
    }
}

private fun Invoice.qtyText(q: Double) = if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()

@Composable
private fun DraftCard(d: Draft) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Textsms, null, tint = K.GoHi)
            Spacer(Modifier.width(8.dp))
            Text(
                "${if (d.channel == "email") "Email" else "WhatsApp"} to ${d.to}", style = MaterialTheme.typography.titleSmall, color = K.OnNavy,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(if (d.sent) "Handed to WhatsApp" else "Draft", style = MaterialTheme.typography.labelMedium, color = if (d.sent) K.GoHi else K.Yellow)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            d.text, style = MaterialTheme.typography.bodyMedium, color = K.Ink,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFDCF8C6)).padding(12.dp),
        )
        if (d.attachmentPath != null) {
            Spacer(Modifier.height(6.dp))
            Text("Invoice PDF attached", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
    }
}

@Composable
private fun RunLog(r: Run) {
    Panel(color = Color(0xFF081226), padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        if (r.log.isEmpty()) Text("Starting…", style = MaterialTheme.typography.bodySmall, color = K.Navy400)
        r.log.forEach { l ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                Text(clockTime(l.at), style = MonoSmall, color = K.Navy400, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Icon(
                    when (l.level) { "error" -> Icons.Outlined.ErrorOutline; "warn" -> Icons.Outlined.WarningAmber; else -> Icons.Outlined.Info }, null,
                    tint = when (l.level) { "error" -> K.StopHi; "warn" -> K.Yellow; else -> K.Navy400 }, modifier = Modifier.size(14.dp).padding(top = 2.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    (l.stepId?.let { "$it · " } ?: "") + l.message, style = MaterialTheme.typography.bodySmall,
                    color = if (l.level == "error") K.StopHi else K.Navy100,
                )
            }
        }
    }
}

@Composable
private fun ApprovalSheet(s: RunSummary?, draft: Draft?, invoice: Invoice?, onApprove: () -> Unit, onReject: () -> Unit) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 20.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(K.Yellow).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Lock, null, tint = K.Ink, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
            Text("Approval needed before this leaves the phone", style = MaterialTheme.typography.labelLarge, color = K.Ink)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Send confirmation to ${s?.customer ?: draft?.to ?: "the customer"}?",
            style = MaterialTheme.typography.headlineSmall, color = K.Text,
        )
        if (s != null) {
            Spacer(Modifier.height(4.dp))
            Text(s.longHeadline(), style = MaterialTheme.typography.bodyMedium, color = K.Text2)
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFE2F5EA)).padding(14.dp)) {
            Text(
                "${if ((draft?.channel ?: s?.channel) == "email") "Email" else "WhatsApp"} · ${draft?.to ?: s?.draftTo ?: ""}",
                style = MaterialTheme.typography.labelLarge, color = K.Go,
            )
            Spacer(Modifier.height(6.dp))
            Text(draft?.text ?: s?.draftText ?: "", style = MaterialTheme.typography.bodyLarge, color = K.Text)
            if (invoice != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Description, null, tint = Color(0xFF9E2A45), modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("${invoice.invoiceNo}.pdf · ${rupee(invoice.total)}", style = MaterialTheme.typography.labelLarge, color = K.Text)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onReject, Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFC4CCD8)),
            ) { Text("Reject", style = MaterialTheme.typography.titleMedium, color = K.Text) }
            Button(
                onApprove, Modifier.weight(1.6f).heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreen, contentColor = Color.White),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text("Approve & send", style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Android opens WhatsApp with the message and the PDF filled in. You press send there.",
            style = MaterialTheme.typography.bodySmall, color = K.Text2,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionSheet(r: Run, onAnswer: (String) -> Unit) {
    val c = r.clarification ?: return
    var typed by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.HelpOutline, null, tint = K.Yellow); Spacer(Modifier.width(8.dp))
            Text("प्रश्न · Kriyanta asks instead of guessing", style = MaterialTheme.typography.labelLarge, color = K.Yellow)
        }
        Spacer(Modifier.height(10.dp))
        Text(c.question, style = MaterialTheme.typography.headlineSmall, color = K.OnNavy)
        Spacer(Modifier.height(16.dp))
        if (c.options.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                c.options.forEach { o ->
                    Surface(onClick = { onAnswer(o) }, shape = RoundedCornerShape(12.dp), color = K.Navy800, border = androidx.compose.foundation.BorderStroke(1.5.dp, K.Yellow),
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Box(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) { Text(o, style = MaterialTheme.typography.titleMedium, color = K.Yellow) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        OutlinedTextField(
            typed, { typed = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(if (c.field?.contains("qty") == true || c.question.contains("how many", true)) "e.g. 2" else "Your answer", color = K.Navy400) },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (c.field?.contains("qty") == true || c.question.contains("how many", true)) KeyboardType.Number else KeyboardType.Text,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) onAnswer(typed.trim()) }),
            shape = RoundedCornerShape(14.dp), textStyle = MaterialTheme.typography.titleLarge,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = K.Yellow, unfocusedBorderColor = K.Navy600, cursorColor = K.Yellow, focusedTextColor = K.OnNavy, unfocusedTextColor = K.OnNavy),
        )
        Spacer(Modifier.height(14.dp))
        YellowButton("Answer and continue", { onAnswer(typed.trim()) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check, enabled = typed.isNotBlank(), big = true)
    }
}

