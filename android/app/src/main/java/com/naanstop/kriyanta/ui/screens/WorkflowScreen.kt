package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.TriggerType
import com.naanstop.kriyanta.core.ValidationIssue
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.AppJson
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.approvals
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.MonoTag
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.parseShared
import com.naanstop.kriyanta.ui.plainTitle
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
        Modifier.fillMaxSize().cornerBlobs().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(wf.name, pose = Pose.Clipboard)
        MetaRow(wf)
        TriggerPill(wf, auto)

        Spacer(Modifier.height(2.dp))
        RouteGraph(wf, onStep = { picked = it })
        Spacer(Modifier.height(4.dp))

        AutoCard(auto) { toggleAuto(wf, it) }

        SectionLabel("Test run", icon = Icons.Rounded.PlayArrow)
        val inputs = Samples.inputs[wf.scenario].orEmpty()
        inputs.forEach { inp ->
            val (sender, text) = parseShared(inp.payload)
            Surface(
                onClick = { vm.startRun(wf, inp.payload)?.let(onRun) }, shape = RoundedCornerShape(18.dp), color = K.CardWhite,
                border = androidx.compose.foundation.BorderStroke(1.dp, K.Hairline), modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(inp.label, style = MaterialTheme.typography.titleSmall, color = K.InkC)
                        Text(
                            if (Samples.isImagePayload(text)) "Photo of a cab receipt" else listOfNotNull(sender, text).joinToString(": "),
                            style = MaterialTheme.typography.bodyMedium, color = K.Ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(36.dp).clip(CircleShape).background(K.Lilac), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, "Run", tint = K.Royal, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        OutlinedTextField(
            own, { own = it }, modifier = Modifier.fillMaxWidth(), minLines = 2,
            placeholder = { Text(if (wf.scenario.name == "ORDERS") "Or type an order, e.g. “Ravi Kumar, 4 white tee, 98111 00000”" else "Or type your own message", color = K.Ink2) },
            shape = RoundedCornerShape(18.dp), textStyle = MaterialTheme.typography.bodyLarge,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = K.Royal, unfocusedBorderColor = K.Navy600, cursorColor = K.Royal,
                focusedTextColor = K.InkC, unfocusedTextColor = K.InkC, focusedContainerColor = K.CardWhite, unfocusedContainerColor = K.CardWhite,
            ),
            trailingIcon = {
                TextButton({ val p = own.trim(); if (p.isNotEmpty()) { vm.startRun(wf, p)?.let(onRun); own = "" } }, enabled = own.isNotBlank()) {
                    Text("Run", style = MaterialTheme.typography.labelLarge, color = if (own.isNotBlank()) K.Royal else K.Ink3)
                }
            },
        )

        SectionLabel("Safety checks", icon = Icons.Outlined.CheckCircle)
        Checklist(issues)

        SectionLabel("Versions", icon = Icons.Outlined.History)
        Versions(wf, onRollback = { v ->
            AppData.workflows.rollback(wf.id, v)?.let { vm.say("Rolled back: v$v is live again as v${it.version}") }
        })

        LineButton(if (showJson) "Hide workflow JSON" else "Show workflow JSON", { showJson = !showJson }, icon = Icons.Outlined.Code)
        if (showJson) {
            Surface(shape = RoundedCornerShape(18.dp), color = K.CardWhite, border = androidx.compose.foundation.BorderStroke(1.dp, K.Hairline)) {
                Text(
                    remember(wf) { Pretty.encodeToString(Workflow.serializer(), wf) }, style = MonoBody, color = K.InkC,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(14.dp),
                )
            }
        }
    }

    picked?.let { step ->
        ModalBottomSheet(onDismissRequest = { picked = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = K.CardWhite) {
            StepDetail(step, wf)
        }
    }
}

private fun toggleAuto(wf: Workflow, on: Boolean) =
    AppData.settings.update { s -> if (on) s.copy(autoTrigger = true, autoWorkflowId = wf.id) else s.copy(autoTrigger = false) }

private fun channelOf(wf: Workflow): Pair<ImageVector, String> = when {
    wf.trigger.description.contains("whatsapp", true) -> Icons.AutoMirrored.Outlined.Chat to "WhatsApp"
    wf.trigger.type == TriggerType.PHOTO -> Icons.Outlined.CameraAlt to "Photo"
    wf.trigger.type == TriggerType.MANUAL -> Icons.Outlined.TouchApp to "By hand"
    else -> Icons.AutoMirrored.Outlined.Chat to "Message"
}

/** "9 steps | 1 approval | WhatsApp" with small icons and thin dividers. */
@Composable
private fun MetaRow(wf: Workflow) {
    val n = wf.approvals()
    val (chIcon, chLabel) = channelOf(wf)
    val items = listOf(
        Icons.Outlined.ViewAgenda to "${wf.steps.size} steps",
        Icons.Outlined.Lock to "$n approval${if (n == 1) "" else "s"}",
        chIcon to chLabel,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        items.forEachIndexed { i, (icon, label) ->
            if (i > 0) Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(16.dp).background(K.Navy600))
            Icon(icon, null, tint = K.Ink2, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = K.Ink2)
        }
    }
}

/** What starts the workflow, on a midnight pill. */
@Composable
private fun TriggerPill(wf: Workflow, auto: Boolean) {
    val (icon, _) = channelOf(wf)
    val text = if (auto && wf.scenario.name == "ORDERS") "When a new WhatsApp order arrives"
    else "Starts with " + wf.trigger.description.replaceFirstChar { it.lowercase() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(K.Midnight).heightIn(min = 52.dp).padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF25D366)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = K.Midnight, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AutoCard(auto: Boolean, onChange: (Boolean) -> Unit) {
    Panel(padding = PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!auto) }.heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (auto) K.Mint else K.Lilac), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.NotificationsActive, null, tint = if (auto) K.GoText else K.Royal, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Auto on WhatsApp", style = MaterialTheme.typography.titleSmall, color = K.InkC)
                Text(
                    if (auto) "Runs on every new order, then waits for your tap" else "Run it by itself on new orders",
                    style = MaterialTheme.typography.bodySmall, color = K.Ink2,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                auto, onChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White, checkedTrackColor = K.Royal,
                    uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Ink3,
                ),
            )
        }
    }
}

private val CHECKS = listOf(
    setOf("UNKNOWN_ACTION") to "Uses only allowed actions",
    setOf("MISSING_INPUT", "TYPE_MISMATCH") to "Every step has what it needs",
    setOf("BAD_REFERENCE") to "Every value comes from an earlier step",
    setOf("CYCLE") to "No loops: it always finishes",
    setOf("DUPLICATE_STEP_ID") to "Each step has its own name",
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
                    tint = when { bad -> K.StopText; warn -> K.WaitText; else -> K.GoText }, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(label, style = MaterialTheme.typography.bodyLarge, color = K.InkC)
                    hit.forEach { Text(it.message, style = MaterialTheme.typography.bodySmall, color = K.Ink2) }
                }
            }
        }
        issues.filter { i -> CHECKS.none { i.code in it.first } }.forEach {
            Row(Modifier.padding(vertical = 6.dp)) {
                Icon(Icons.Outlined.WarningAmber, null, tint = K.WaitText, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Text(it.message, style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
            }
        }
    }
}

@Composable
private fun Versions(wf: Workflow, onRollback: (Int) -> Unit) {
    val all by AppData.workflows.all.collectAsStateWithLifecycle()
    val versions = remember(all) { AppData.workflows.versions(wf.id) }
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        versions.forEachIndexed { i, v ->
            if (i > 0) HorizontalDivider(color = K.Hairline)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag("v${v.version}", bg = if (v.version == wf.version) K.Lilac else K.Navy800, fg = if (v.version == wf.version) K.Midnight else K.Ink2)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("${v.steps.size} steps · ${v.variables.size} values", style = MaterialTheme.typography.bodyMedium, color = K.InkC)
                    Text(timeAgo(v.createdAt), style = MaterialTheme.typography.bodySmall, color = K.Ink2)
                }
                if (v.version == wf.version) Text("Live", style = MaterialTheme.typography.labelLarge, color = K.GoText)
                else TextButton({ onRollback(v.version) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Restore, null, tint = K.Royal, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text("Roll back", color = K.Royal)
                }
            }
        }
    }
}

@Composable
private fun StepDetail(step: Step, wf: Workflow) {
    val plain = plainTitle(step, wf.scenario)
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text(plain, style = MaterialTheme.typography.headlineSmall, color = K.InkC)
        if (!step.title.equals(plain, ignoreCase = true)) {
            Spacer(Modifier.height(4.dp))
            Text(step.title, style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoTag(step.action, bg = K.Navy800, fg = K.Ink2)
            if (step.requiresApproval) MonoTag("needs approval", bg = K.Butter, fg = K.WaitText)
            if (isSideEffect(step.action)) MonoTag("writes once", bg = K.Lilac, fg = K.Midnight)
        }
        val spec = runCatching { AppGraph.engine.actions[step.action] }.getOrNull()
        if (spec != null) {
            Spacer(Modifier.height(12.dp))
            Text(spec.description, style = MaterialTheme.typography.bodyMedium, color = K.InkC)
        }
        Spacer(Modifier.height(16.dp))
        Text("Uses", style = MaterialTheme.typography.titleSmall, color = K.InkC)
        Spacer(Modifier.height(6.dp))
        step.inputs.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(k, style = MonoSmall, color = K.Ink2, modifier = Modifier.width(110.dp))
                Text(if (v is JsonPrimitive && v.isString) v.content else v.toString(), style = MonoBody, color = K.Midnight)
            }
        }
        if (step.dependsOn.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "After: " + step.dependsOn.joinToString { d -> wf.steps.firstOrNull { it.id == d }?.let { plainTitle(it, wf.scenario) } ?: d },
                style = MaterialTheme.typography.bodySmall, color = K.Ink2,
            )
        }
    }
}
