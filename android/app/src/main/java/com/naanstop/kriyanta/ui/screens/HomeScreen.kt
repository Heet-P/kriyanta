package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.components.SignalChip
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.SCENARIOS
import com.naanstop.kriyanta.ui.approvals
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.KMark
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.MonoTag
import com.naanstop.kriyanta.ui.components.RunChip
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.YellowButton
import com.naanstop.kriyanta.ui.parseShared
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.timeAgo

@Composable
fun HomeScreen(
    vm: KriyantaViewModel,
    padding: PaddingValues,
    onTeach: () -> Unit,
    onWorkflow: (String) -> Unit,
    onRun: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val workflows by AppData.workflows.all.collectAsStateWithLifecycle()
    val runs by AppData.runs.runs.collectAsStateWithLifecycle()
    val settings by AppData.settings.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var listening by remember { mutableStateOf(Platform.listenerGranted(ctx)) }
    LifecycleResumeEffect(Unit) { listening = Platform.listenerGranted(ctx); onPauseOrDispose { } }

    val byId = workflows.associateBy { it.id }
    // A repeat that was fully deduplicated did no work, so it saves no time.
    val done = runs.filter { (it.state == RunState.COMPLETED || it.state == RunState.PARTIALLY_COMPLETED) && !it.allRepeat() }
    val minutes = done.sumOf { SCENARIOS[byId[it.workflowId]?.scenario]?.minutes ?: 3 }

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                KMark(36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Kriyanta", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = K.OnNavy)
                        Spacer(Modifier.width(8.dp))
                        Text("क्रियान्त", style = DevKicker, color = K.Yellow, modifier = Modifier.padding(bottom = 2.dp))
                    }
                    Text(Samples.SHOP, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
                }
                IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings and privacy", tint = K.Navy200) }
            }
        }
        item { SavedBoard(minutes, done.size, workflows.size) }
        item {
            WatcherStrip(
                listening = listening, auto = settings.autoTrigger,
                wfName = settings.autoWorkflowId?.let { byId[it]?.name },
                onFix = { if (!listening) Platform.openListenerSettings(ctx) else settings.autoWorkflowId?.let(onWorkflow) },
            )
        }
        item { TeachCta(onTeach) }

        item { SectionLabel("Learned workflows") }
        if (workflows.isEmpty()) {
            item { EmptyNote("Nothing learned yet. Teach a task once, or watch the sample, and it appears here ready to run.") }
        } else {
            items(workflows, key = { it.id }) { wf ->
                WorkflowCard(
                    wf = wf,
                    // Same count as the savings board: jobs actually done (repeats did no work).
                    runs = done.count { it.workflowId == wf.id },
                    minutes = done.count { it.workflowId == wf.id } * (SCENARIOS[wf.scenario]?.minutes ?: 3),
                    auto = settings.autoTrigger && settings.autoWorkflowId == wf.id,
                    onAuto = { on ->
                        AppData.settings.update { s -> if (on) s.copy(autoTrigger = true, autoWorkflowId = wf.id) else s.copy(autoTrigger = false) }
                        if (on && !listening) vm.say("Turn on the order watcher so Kriyanta can see WhatsApp orders")
                    },
                    onOpen = { onWorkflow(wf.id) },
                    onTest = {
                        Samples.inputs[wf.scenario]?.firstOrNull()?.let { inp -> vm.startRun(wf, inp.payload)?.let(onRun) }
                    },
                )
            }
        }

        item { SectionLabel("Recent runs") }
        if (runs.isEmpty()) {
            item { EmptyNote("Runs show up here with their status, the moment an order comes in.") }
        } else {
            items(runs.take(5), key = { it.id }) { r -> RunRow(r, byId[r.workflowId]?.name) { onRun(r.id) } }
        }
    }
}

@Composable
private fun SavedBoard(minutes: Int, runs: Int, learned: Int) {
    Surface(shape = RoundedCornerShape(18.dp), color = K.Yellow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("समय बचा", style = DevKicker, color = K.Ink.copy(alpha = 0.7f))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$minutes", style = MaterialTheme.typography.displayMedium, color = K.Ink)
                    Spacer(Modifier.width(6.dp))
                    Text("min", style = MaterialTheme.typography.titleLarge, color = K.Ink, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text("saved so far · about 4 min per order", style = MaterialTheme.typography.bodySmall, color = K.Ink.copy(alpha = 0.75f))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$runs done", style = MaterialTheme.typography.titleMedium, color = K.Ink)
                Text("$learned learned", style = MaterialTheme.typography.titleMedium, color = K.Ink)
            }
        }
    }
}

@Composable
private fun WatcherStrip(listening: Boolean, auto: Boolean, wfName: String?, onFix: () -> Unit) {
    val on = listening && auto && wfName != null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) androidx.compose.ui.graphics.Color(0xFF0F3B2C) else K.Navy850)
            .border(1.dp, if (on) K.Go else K.Navy750, RoundedCornerShape(14.dp))
            .clickable(onClick = onFix).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (on) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null, tint = if (on) K.GoHi else K.Navy300)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    on -> "Watching WhatsApp for orders"
                    !listening -> "Order watcher is off"
                    else -> "Auto-run is off"
                },
                style = MaterialTheme.typography.titleSmall, color = if (on) K.GoHi else K.OnNavy,
            )
            Text(
                when {
                    on -> "New orders run “$wfName” and wait for your approval"
                    !listening -> "Tap to allow Kriyanta to read WhatsApp notifications"
                    else -> "Switch on “Auto on WhatsApp” for a workflow below"
                },
                style = MaterialTheme.typography.bodySmall, color = K.Navy300,
            )
        }
    }
}

@Composable
private fun TeachCta(onTeach: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(K.Navy800).border(1.dp, K.Navy700, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onTeach).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(K.Yellow), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PanTool, null, tint = K.Ink, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Teach a new task", style = MaterialTheme.typography.titleLarge, color = K.OnNavy)
            Text("Do it once, or just say it. Kriyanta learns the steps.", style = MaterialTheme.typography.bodyMedium, color = K.Navy300)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = K.Yellow)
    }
}

@Composable
private fun WorkflowCard(wf: Workflow, runs: Int, minutes: Int, auto: Boolean, onAuto: (Boolean) -> Unit, onOpen: () -> Unit, onTest: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp), color = K.Navy850, border = androidx.compose.foundation.BorderStroke(1.dp, if (auto) K.Yellow.copy(alpha = 0.6f) else K.Navy750),
        modifier = Modifier.fillMaxWidth(), onClick = onOpen,
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(SCENARIOS[wf.scenario]?.hi ?: "", style = DevKicker, color = K.Yellow, modifier = Modifier.weight(1f))
                MonoTag("v${wf.version}")
            }
            Spacer(Modifier.height(4.dp))
            Text(wf.name, style = MaterialTheme.typography.titleLarge, color = K.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Meta("${wf.steps.size} steps")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, null, tint = K.Navy300, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(3.dp))
                    Meta("${wf.approvals()} approval${if (wf.approvals() == 1) "" else "s"}")
                }
                Meta("$runs done")
                if (minutes > 0) Meta("$minutes min saved")
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(K.Navy900)
                    .clickable(role = Role.Switch) { onAuto(!auto) }.heightIn(min = 52.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto on WhatsApp", style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
                    Text(if (auto) "Runs on every new order message" else "Runs only when you start it", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
                }
                Switch(
                    checked = auto, onCheckedChange = onAuto,
                    colors = SwitchDefaults.colors(checkedThumbColor = K.Ink, checkedTrackColor = K.Yellow, uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Navy300),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LineButton("Route", onOpen, Modifier.weight(1f), icon = Icons.Outlined.Route)
                YellowButton("Test run", onTest, Modifier.weight(1f), icon = Icons.Rounded.PlayArrow, enabled = Samples.inputs[wf.scenario]?.isNotEmpty() == true)
            }
        }
    }
}

@Composable
private fun Meta(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, color = K.Navy300)

@Composable
fun RunRow(r: Run, wfName: String?, onClick: () -> Unit) {
    val (sender, text) = parseShared(r.trigger.payload)
    Surface(shape = RoundedCornerShape(14.dp), color = K.Navy850, border = androidx.compose.foundation.BorderStroke(1.dp, K.Navy750), onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                buildString { if (sender != null) append("$sender: "); append(if (Samples.isImagePayload(text)) "Receipt photo" else text) },
                style = MaterialTheme.typography.bodyLarge, color = K.OnNavy, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.state == RunState.COMPLETED && r.allRepeat()) SignalChip("Repeat · nothing twice", Tone.Dedup) else RunChip(r.state)
                Spacer(Modifier.width(10.dp))
                Text(
                    listOfNotNull(wfName, timeAgo(r.startedAt), if (r.trigger.source == "whatsapp_notification") "from WhatsApp" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = K.Navy300, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Every side effect of this run was already done by an earlier run (the ledger deduplicated them). */
private fun Run.allRepeat(): Boolean {
    val dedup = steps.values.count { it.state == StepState.DEDUPLICATED }
    return dedup > 0 && steps.values.none { it.state == StepState.SUCCEEDED && it.stepId in sideEffectIds(this) }
}

private fun sideEffectIds(r: Run): Set<String> =
    AppData.workflows.all.value.firstOrNull { it.id == r.workflowId }?.steps?.filter { isSideEffect(it.action) }?.map { it.id }?.toSet().orEmpty()
