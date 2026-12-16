package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.ValidationIssue
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.AppJson
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.ui.ACTION_HI
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.approvals
import com.naanstop.kriyanta.ui.components.BoardHeader
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.MonoTag
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.parseShared
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoBody
import com.naanstop.kriyanta.ui.theme.MonoSmall
import com.naanstop.kriyanta.ui.timeAgo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

private val Pretty = Json(AppJson) { prettyPrint = true; prettyPrintIndent = "  " }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowScreen(vm: KriyantaViewModel, id: String, padding: PaddingValues, onRun: (String) -> Unit) {
    val all by AppData.workflows.all.collectAsStateWithLifecycle()
    val settings by AppData.settings.settings.collectAsStateWithLifecycle()
    val wf = all.firstOrNull { it.id == id }
    if (wf == null) { EmptyNote("This workflow was removed.", Modifier.padding(padding).padding(20.dp)); return }
    val issues = remember(wf) { runCatching { AppGraph.engine.validate(wf) }.getOrDefault(emptyList()) }
    var picked by remember { mutableStateOf<Step?>(null) }
    var showJson by rememberSaveable { mutableStateOf(false) }
    var own by rememberSaveable { mutableStateOf("") }
    val auto = settings.autoTrigger && settings.autoWorkflowId == wf.id

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
            BoardHeader(
                "मार्ग", wf.name, Modifier.weight(1f),
                sub = "Starts when: ${wf.trigger.description} · ${wf.steps.size} steps · ${wf.approvals()} need${if (wf.approvals() == 1) "s" else ""} approval",
            )
            Spacer(Modifier.width(8.dp))
            MonoTag("v${wf.version}", Modifier.padding(top = 28.dp))
        }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (auto) K.Yellow else K.Navy850)
                .border(1.dp, if (auto) K.Yellow else K.Navy750, RoundedCornerShape(16.dp))
                .clickable(role = Role.Switch) { toggleAuto(wf, !auto) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.NotificationsActive, null, tint = if (auto) K.Ink else K.Yellow)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Auto on WhatsApp", style = MaterialTheme.typography.titleMedium, color = if (auto) K.Ink else K.OnNavy)
                Text(
                    if (auto) "Every new order message runs this, then waits for your approval" else "Turn on to run it on new WhatsApp orders",
                    style = MaterialTheme.typography.bodySmall, color = if (auto) K.Ink.copy(alpha = 0.75f) else K.Navy300,
                )
            }
            Switch(
                auto, { toggleAuto(wf, it) },
                colors = SwitchDefaults.colors(checkedThumbColor = K.Yellow, checkedTrackColor = K.Ink, uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Navy300),
            )
        }

        Surface(shape = RoundedCornerShape(18.dp), color = K.Navy900, border = androidx.compose.foundation.BorderStroke(1.dp, K.Navy750)) {
            Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 12.dp)) {
                RouteGraph(wf, onStep = { picked = it })
                Spacer(Modifier.height(14.dp))
                Legend()
            }
        }

        SectionLabel("Checked before it can run")
        Checklist(issues)

        SectionLabel("Try it on a message it has never seen", icon = Icons.AutoMirrored.Outlined.Send)
        val inputs = Samples.inputs[wf.scenario].orEmpty()
        inputs.forEach { inp ->
            val (sender, text) = parseShared(inp.payload)
            Surface(
                onClick = { vm.startRun(wf, inp.payload)?.let(onRun) }, shape = RoundedCornerShape(14.dp), color = K.Navy850,
                border = androidx.compose.foundation.BorderStroke(1.dp, K.Navy750), modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(inp.label, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
                        Text(
                            if (Samples.isImagePayload(text)) "Photo of a cab receipt" else listOfNotNull(sender, text).joinToString(": "),
                            style = MaterialTheme.typography.bodyMedium, color = K.Navy300, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Run", style = MaterialTheme.typography.labelLarge, color = K.Yellow)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Outlined.Send, null, tint = K.Yellow, modifier = Modifier.size(16.dp))
                }
            }
        }
        OutlinedTextField(
            own, { own = it }, modifier = Modifier.fillMaxWidth(), minLines = 2,
            placeholder = { Text(if (wf.scenario.name == "ORDERS") "Or type an order, e.g. “Ravi Kumar, 4 white tee, 98111 00000”" else "Or type your own message", color = K.Navy400) },
            shape = RoundedCornerShape(14.dp), textStyle = MaterialTheme.typography.bodyLarge,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = K.Yellow, unfocusedBorderColor = K.Navy700, cursorColor = K.Yellow, focusedTextColor = K.OnNavy, unfocusedTextColor = K.OnNavy),
            trailingIcon = {
                TextButton({ val p = own.trim(); if (p.isNotEmpty()) { vm.startRun(wf, p)?.let(onRun); own = "" } }, enabled = own.isNotBlank()) {
                    Text("Run", color = if (own.isNotBlank()) K.Yellow else K.Navy400)
                }
            },
        )

        SectionLabel("Versions", icon = Icons.Outlined.History)
        Versions(wf, onRollback = { v ->
            AppData.workflows.rollback(wf.id, v)?.let { vm.say("Rolled back: v$v is live again as v${it.version}") }
        })

        LineButton(if (showJson) "Hide workflow JSON" else "Show workflow JSON", { showJson = !showJson }, icon = Icons.Outlined.Code)
        if (showJson) {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF060E1E), border = androidx.compose.foundation.BorderStroke(1.dp, K.Navy750)) {
                Text(
                    remember(wf) { Pretty.encodeToString(Workflow.serializer(), wf) }, style = MonoBody, color = K.Navy100,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(14.dp),
                )
            }
        }
    }

    picked?.let { step ->
        ModalBottomSheet(onDismissRequest = { picked = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = K.Navy850) {
            StepDetail(step, wf)
        }
    }
}


private fun toggleAuto(wf: Workflow, on: Boolean) =
    AppData.settings.update { s -> if (on) s.copy(autoTrigger = true, autoWorkflowId = wf.id) else s.copy(autoTrigger = false) }

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 22.dp, height = 14.dp).clip(RoundedCornerShape(3.dp)).background(K.Yellow)); Spacer(Modifier.width(6.dp))
            Text("step", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, null, tint = K.StopHi, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
            Text("waits for you", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("writes", style = MaterialTheme.typography.labelSmall, color = K.Navy100,
                modifier = Modifier.border(1.dp, K.Navy300, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
            Spacer(Modifier.width(6.dp))
            Text("never twice", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
    }
}

private val CHECKS = listOf(
    setOf("UNKNOWN_ACTION") to "Uses only allowed actions",
    setOf("MISSING_INPUT", "TYPE_MISMATCH") to "Every step has what it needs",
    setOf("BAD_REFERENCE") to "Every value comes from an earlier step",
    setOf("CYCLE") to "No loops: the route always ends",
    setOf("DUPLICATE_STEP_ID") to "Each station has its own name",
    setOf("APPROVAL_REQUIRED") to "Anything leaving the phone waits for your tap",
)

@Composable
private fun Checklist(issues: List<ValidationIssue>) {
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        CHECKS.forEach { (codes, label) ->
            val hit = issues.filter { it.code in codes }
            val bad = hit.any { it.severity == "error" }
            val warn = !bad && hit.isNotEmpty()
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    when { bad -> Icons.Outlined.Error; warn -> Icons.Outlined.WarningAmber; else -> Icons.Outlined.CheckCircle }, null,
                    tint = when { bad -> K.StopHi; warn -> K.Yellow; else -> K.GoHi }, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(label, style = MaterialTheme.typography.bodyLarge, color = K.OnNavy)
                    hit.forEach { Text(it.message, style = MaterialTheme.typography.bodySmall, color = K.Navy300) }
                }
            }
        }
        issues.filter { i -> CHECKS.none { i.code in it.first } }.forEach {
            Row(Modifier.padding(vertical = 6.dp)) {
                Icon(Icons.Outlined.WarningAmber, null, tint = K.Yellow, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Text(it.message, style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
            }
        }
    }
}

@Composable
private fun Versions(wf: Workflow, onRollback: (Int) -> Unit) {
    val all by AppData.workflows.all.collectAsStateWithLifecycle()
    val versions = remember(all) { AppData.workflows.versions(wf.id) }
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        versions.forEach { v ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag("v${v.version}", bg = if (v.version == wf.version) K.Yellow else K.Navy750, fg = if (v.version == wf.version) K.Ink else K.Navy100)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("${v.steps.size} steps · ${v.variables.size} values", style = MaterialTheme.typography.bodyMedium, color = K.OnNavy)
                    Text(timeAgo(v.createdAt), style = MaterialTheme.typography.bodySmall, color = K.Navy400)
                }
                if (v.version == wf.version) Text("Live", style = MaterialTheme.typography.labelLarge, color = K.GoHi)
                else TextButton({ onRollback(v.version) }) {
                    Icon(Icons.Rounded.Restore, null, tint = K.Yellow, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text("Roll back", color = K.Yellow)
                }
            }
        }
    }
}

@Composable
private fun StepDetail(step: Step, wf: Workflow) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text(ACTION_HI[step.action] ?: "", style = DevKicker, color = K.Yellow)
        Text(step.title, style = MaterialTheme.typography.headlineSmall, color = K.OnNavy)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoTag(step.action, bg = K.Navy750, fg = K.Navy100)
            if (step.requiresApproval) MonoTag("needs approval", bg = K.Stop, fg = Color.White)
            if (isSideEffect(step.action)) MonoTag("writes once", bg = K.Navy750, fg = K.Yellow)
        }
        val spec = runCatching { AppGraph.engine.actions[step.action] }.getOrNull()
        if (spec != null) {
            Spacer(Modifier.height(10.dp))
            Text(spec.description, style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
        }
        Spacer(Modifier.height(14.dp))
        Text("Inputs", style = MaterialTheme.typography.titleSmall, color = K.Navy200)
        Spacer(Modifier.height(6.dp))
        step.inputs.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(k, style = MonoSmall, color = K.Navy300, modifier = Modifier.width(110.dp))
                Text(if (v is JsonPrimitive && v.isString) v.content else v.toString(), style = MonoBody, color = K.Yellow)
            }
        }
        if (step.dependsOn.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("After: " + step.dependsOn.joinToString { d -> wf.steps.firstOrNull { it.id == d }?.title ?: d }, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
    }
}
