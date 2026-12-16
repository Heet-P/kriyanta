package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.SCENARIOS
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.KMark
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.PrimaryButton
import com.naanstop.kriyanta.ui.components.RunChip
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.SignalChip
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.parseShared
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
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Brand row and title share one item so the corner blobs sit behind both, not over the brand row.
        item {
            Column(Modifier.bleed(20.dp).cornerBlobs(tall = true).padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    KMark(40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Kriyanta", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = K.InkC)
                        Text(Samples.SHOP, style = MaterialTheme.typography.bodySmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings and privacy", tint = K.InkC) }
                }
                Spacer(Modifier.height(24.dp))
                ScreenHeader("Work smarter with Kriyanta.", sub = "Teach once. Let it run for you.", pose = Pose.Wave, marker = true)
            }
        }
        item { SavedCard(minutes, done.size) }
        item {
            WatcherRow(
                listening = listening, auto = settings.autoTrigger && settings.autoWorkflowId?.let { byId[it] } != null,
                onFix = { if (!listening) Platform.openListenerSettings(ctx) else settings.autoWorkflowId?.let(onWorkflow) },
            )
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your workflows", style = MaterialTheme.typography.titleLarge, color = K.InkC, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.width(10.dp))
                if (workflows.isNotEmpty()) CountPill(workflows.size)
            }
        }
        if (workflows.isEmpty()) {
            item { EmptyNote("Nothing learned yet. Teach a task once and it shows up here.") }
        } else {
            items(workflows, key = { it.id }) { wf ->
                WorkflowRow(
                    wf = wf,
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
        item { PrimaryButton("Teach a new workflow", onTeach, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, big = true) }

        item {
            Text(
                "Recent runs", style = MaterialTheme.typography.titleMedium, color = K.Ink2,
                modifier = Modifier.padding(top = 12.dp).semantics { heading() },
            )
        }
        if (runs.isEmpty()) {
            item { EmptyNote("Runs show up here the moment an order comes in.") }
        } else {
            items(runs.take(5), key = { it.id }) { r -> RunRow(r, byId[r.workflowId]?.name) { onRun(r.id) } }
        }
    }
}

/** Widens a full-width item past the list's side padding, so decoration can reach the screen edge. */
private fun Modifier.bleed(x: Dp) = layout { m, c ->
    val px = x.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + 2 * px, maxWidth = c.maxWidth + 2 * px))
    layout(c.maxWidth, p.height) { p.place(-px, 0) }
}

private val CardShape = RoundedCornerShape(24.dp)

@Composable
private fun SavedCard(minutes: Int, runs: Int) {
    Row(
        Modifier.fillMaxWidth()
            .shadow(10.dp, CardShape, ambientColor = K.InkC.copy(alpha = 0.06f), spotColor = K.InkC.copy(alpha = 0.10f))
            .clip(CardShape).background(K.CardWhite).padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(K.Peach), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Bolt, null, tint = K.Orange, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$minutes", style = MaterialTheme.typography.displaySmall, color = K.InkC)
                Spacer(Modifier.width(6.dp))
                Text("min", style = MaterialTheme.typography.titleMedium, color = K.InkC, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "saved so far · $runs run${if (runs == 1) "" else "s"} done",
                style = MaterialTheme.typography.bodyMedium, color = K.Ink2,
            )
        }
    }
}

/** A slim line about the WhatsApp watcher. Tapping it fixes whatever is off. */
@Composable
private fun WatcherRow(listening: Boolean, auto: Boolean, onFix: () -> Unit) {
    val on = listening && auto
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (on) K.Mint else K.Navy800)
            .clickable(role = Role.Button, onClick = onFix).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (on) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null, tint = if (on) K.GoText else K.Ink2, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                on -> "Watching WhatsApp for new orders"
                !listening -> "Order watcher is off"
                else -> "Auto-run is off. Switch it on below."
            },
            style = MaterialTheme.typography.titleSmall, color = if (on) K.GoText else K.InkC,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (!listening) Text("Turn on", style = MaterialTheme.typography.labelLarge, color = K.Royal)
    }
}

@Composable
private fun CountPill(n: Int) = Text(
    "$n", style = MaterialTheme.typography.labelMedium, color = K.Midnight,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(K.Lilac).padding(horizontal = 10.dp, vertical = 3.dp),
)

private data class Tile(val icon: ImageVector, val bg: Color, val fg: Color)

private fun tileFor(s: ScenarioId?) = when (s) {
    ScenarioId.ORDERS -> Tile(Icons.Outlined.Chat, K.Mint, K.GoText)
    ScenarioId.EXPENSES -> Tile(Icons.Outlined.ReceiptLong, K.Butter, K.WaitText)
    ScenarioId.EVENTS -> Tile(Icons.Outlined.EventAvailable, K.Lilac, K.Royal)
    null -> Tile(Icons.Outlined.Chat, K.Lilac, K.Royal)
}

@Composable
private fun WorkflowRow(wf: Workflow, auto: Boolean, onAuto: (Boolean) -> Unit, onOpen: () -> Unit, onTest: () -> Unit) {
    val tile = tileFor(wf.scenario)
    val canTest = Samples.inputs[wf.scenario]?.isNotEmpty() == true
    Surface(
        shape = CardShape, color = K.CardWhite,
        modifier = Modifier.fillMaxWidth().shadow(10.dp, CardShape, ambientColor = K.InkC.copy(alpha = 0.06f), spotColor = K.InkC.copy(alpha = 0.10f)),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 16.dp, end = 10.dp, top = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(tile.bg), contentAlignment = Alignment.Center) {
                    Icon(tile.icon, null, tint = tile.fg, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(wf.name, style = MaterialTheme.typography.titleMedium, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        SCENARIOS[wf.scenario]?.blurb ?: "${wf.steps.size} steps",
                        style = MaterialTheme.typography.bodySmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (auto) SignalChip("Running", Tone.Go, live = true) else SignalChip("Ready", Tone.Off)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.Ink3)
            }
            HorizontalDivider(color = K.Hairline, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).toggleable(value = auto, role = Role.Switch, onValueChange = onAuto)
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Switch(
                        checked = auto, onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White, checkedTrackColor = K.Royal,
                            uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Ink2,
                        ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Auto on WhatsApp", style = MaterialTheme.typography.titleSmall, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onTest, enabled = canTest, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp), tint = if (canTest) K.Royal else K.Ink3)
                    Spacer(Modifier.width(4.dp))
                    Text("Test run", style = MaterialTheme.typography.labelLarge, color = if (canTest) K.Royal else K.Ink3)
                }
            }
        }
    }
}

@Composable
fun RunRow(r: Run, wfName: String?, onClick: () -> Unit) {
    val (sender, text) = parseShared(r.trigger.payload)
    Surface(shape = RoundedCornerShape(18.dp), color = K.CardWhite, border = BorderStroke(1.dp, K.Hairline), onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                buildString { if (sender != null) append("$sender: "); append(if (Samples.isImagePayload(text)) "Receipt photo" else text) },
                style = MaterialTheme.typography.bodyLarge, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.state == RunState.COMPLETED && r.allRepeat()) SignalChip("Repeat · nothing twice", Tone.Dedup) else RunChip(r.state)
                Spacer(Modifier.width(10.dp))
                Text(
                    listOfNotNull(wfName, timeAgo(r.startedAt), if (r.trigger.source == "whatsapp_notification") "from WhatsApp" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
