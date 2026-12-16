package com.naanstop.kriyanta.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.core.Clarification
import com.naanstop.kriyanta.core.VariableKind
import com.naanstop.kriyanta.core.VariableSpec
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.ui.KIND
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.TeachStatus
import com.naanstop.kriyanta.ui.components.BoardHeader
import com.naanstop.kriyanta.ui.components.ConfidenceBar
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.SourceBadge
import com.naanstop.kriyanta.ui.components.YellowButton
import com.naanstop.kriyanta.ui.components.stationOrder
import com.naanstop.kriyanta.ui.linkClause
import com.naanstop.kriyanta.ui.splitSentence
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoBody
import com.naanstop.kriyanta.ui.theme.MonoSmall
import kotlinx.coroutines.delay

@Composable
fun UnderstandScreen(vm: KriyantaViewModel, padding: PaddingValues, onSaved: (String) -> Unit, onRetry: () -> Unit) {
    val t by vm.teach.collectAsStateWithLifecycle()
    val r = t.result
    var shown by remember(r?.workflow?.id, t.status) { mutableIntStateOf(0) }
    val total = r?.reasoning?.size ?: 0
    LaunchedEffect(t.status, total) {
        if (t.status != TeachStatus.Done) return@LaunchedEffect
        while (shown < total) { delay(if (shown == 0) 250 else 330); shown++ }
    }
    val reasoningDone = t.status == TeachStatus.Done && shown >= total
    val open = r?.clarifications?.filter { it.answer == null }.orEmpty()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                BoardHeader(
                    "समझ", "What Kriyanta understood",
                    sub = when (t.status) {
                        TeachStatus.Compiling -> if (t.taughtBy == "voice") "Listening back to what you said…" else "Reading the demonstration…"
                        TeachStatus.Done -> "${r?.workflow?.name} · ${r?.workflow?.variables?.size ?: 0} values · ${r?.workflow?.steps?.size ?: 0} steps"
                        TeachStatus.Error -> "Kriyanta could not learn this one"
                        TeachStatus.Idle -> "Teach a task first"
                    },
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (r != null) SourceBadge(r.source, r.model)
                    TaughtBy(t.taughtBy)
                }
            }

            when (t.status) {
                TeachStatus.Compiling -> item { Compiling(t.taughtBy, t.narration) }
                TeachStatus.Error -> item {
                    Panel {
                        Text(t.error ?: "Something went wrong", style = MaterialTheme.typography.bodyLarge, color = K.OnNavy)
                        Spacer(Modifier.height(12.dp))
                        LineButton("Try again", onRetry, icon = Icons.Outlined.Refresh)
                    }
                }
                TeachStatus.Idle -> item { LineButton("Go to Teach", onRetry) }
                TeachStatus.Done -> if (r != null) {
                    if (t.taughtBy == "voice" && t.narration.isNotBlank()) item { VoiceHeard(t.narration, r.workflow) }
                    item { SectionLabel("Reasoning") }
                    itemsIndexed(r.reasoning, key = { i, _ -> "r$i" }) { i, line ->
                        AnimatedVisibility(i < shown, enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 4 }) { ReasonLine(i + 1, line) }
                    }
                    if (reasoningDone) {
                        item { SectionLabel("Values it will fill in next time") }
                        itemsIndexed(r.workflow.variables, key = { _, v -> "v" + v.name }) { i, v -> VariableRow(v, i) }
                        if (r.clarifications.isNotEmpty()) {
                            item { SectionLabel(if (open.isEmpty()) "Your answers" else "Kriyanta has ${open.size} question${if (open.size > 1) "s" else ""}") }
                            itemsIndexed(r.clarifications, key = { _, c -> "c" + c.id }) { _, c ->
                                ClarificationCard(c, r.workflow.version) { a -> vm.answerCompile(c, a) }
                            }
                        }
                    }
                }
            }
        }

        if (t.status == TeachStatus.Done && r != null) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, K.Navy950))))
                Column(Modifier.fillMaxWidth().background(K.Navy950).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)) {
                    YellowButton(
                        when {
                            !reasoningDone -> "Reading…"
                            open.isNotEmpty() -> "Answer ${open.size} question${if (open.size > 1) "s" else ""} first"
                            else -> "Save and see the workflow"
                        },
                        onClick = { vm.saveLearned()?.let { onSaved(it.id) } },
                        modifier = Modifier.fillMaxWidth(), enabled = reasoningDone && open.isEmpty(),
                        icon = Icons.AutoMirrored.Rounded.ArrowForward, big = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun TaughtBy(by: String) {
    val (icon, label) = when (by) {
        "voice" -> Icons.Outlined.Mic to "Taught by voice"
        "screen" -> Icons.Outlined.ScreenshotMonitor to "Taught on screen"
        else -> return
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(K.Yellow).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.Ink, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = K.Ink)
    }
}

@Composable
private fun Compiling(by: String, narration: String) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = K.Yellow, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text("Matching every value to where it came from", style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
        }
        if (narration.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text("“$narration”", style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
        }
        Spacer(Modifier.height(14.dp))
        listOf(0.88f, 0.74f, 0.62f, 0.8f).forEach {
            Box(Modifier.padding(vertical = 5.dp).fillMaxWidth(it).height(12.dp).clip(RoundedCornerShape(6.dp)).background(K.Navy750))
        }
        Spacer(Modifier.height(8.dp))
        Text("Gemini proposes a workflow, the on-phone compiler checks it. If the network is slow, the on-device compiler takes over.",
            style = MaterialTheme.typography.bodySmall, color = K.Navy400)
    }
}

@Composable
private fun ReasonLine(n: Int, line: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(K.Navy800), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelMedium, color = K.Navy200)
        }
        Spacer(Modifier.width(12.dp))
        Text(line, style = MaterialTheme.typography.bodyLarge, color = K.OnNavy, modifier = Modifier.padding(top = 1.dp))
    }
}

private fun kindColor(k: VariableKind) = when (k) {
    VariableKind.INPUT -> K.Yellow
    VariableKind.LOOKUP -> Color(0xFF7FB2FF)
    VariableKind.DERIVED -> K.GoHi
    VariableKind.CONSTANT -> K.Navy300
    VariableKind.GENERATED -> Color(0xFFFF9E6B)
    VariableKind.TEMPLATE -> Color(0xFFC9A7FF)
}

@Composable
private fun VariableRow(v: VariableSpec, i: Int) {
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(i * 70L); seen = true }
    val conf by animateFloatAsState(if (seen) v.confidence.toFloat() else 0f, tween(500), label = "conf")
    val meta = KIND[v.kind]
    var expanded by remember { mutableStateOf(false) }
    AnimatedVisibility(seen, enter = fadeIn(tween(250)) + slideInHorizontally(tween(350)) { it / 6 }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.Navy850).border(1.dp, K.Navy750, RoundedCornerShape(14.dp))
                .clickable { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    v.demonstratedValue.ifBlank { "not shown" }, style = MaterialTheme.typography.titleMedium,
                    color = if (v.demonstratedValue.isBlank()) K.Navy400 else K.OnNavy, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text("→", style = MaterialTheme.typography.titleMedium, color = K.Navy400)
                Spacer(Modifier.width(8.dp))
                Text("{{${v.name}}}", style = MonoBody, color = K.Yellow, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (meta != null) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(kindColor(v.kind).copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(meta.icon, null, tint = kindColor(v.kind), modifier = Modifier.size(13.dp)); Spacer(Modifier.width(4.dp))
                        Text(meta.label, style = MaterialTheme.typography.labelSmall, color = kindColor(v.kind))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(v.type, style = MonoSmall, color = K.Navy400)
                Spacer(Modifier.weight(1f))
                ConfidenceBar(conf)
                Spacer(Modifier.width(8.dp))
                Text("${(v.confidence * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = K.Navy200)
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(v.rationale, style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
                Text("Source: ${v.source}", style = MaterialTheme.typography.bodySmall, color = K.Navy400)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClarificationCard(c: Clarification, version: Int, onAnswer: (String) -> Unit) {
    val answered = c.answer != null
    Panel(color = if (answered) Color(0xFF0F2E25) else Color(0xFF2B2610), border = if (answered) K.Go else K.YellowLo) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(if (answered) Icons.Outlined.CheckCircle else Icons.Outlined.HelpOutline, null, tint = if (answered) K.GoHi else K.Yellow)
            Spacer(Modifier.width(10.dp))
            Text(c.question, style = MaterialTheme.typography.titleMedium, color = K.OnNavy)
        }
        Spacer(Modifier.height(12.dp))
        if (answered) {
            Text("Answered: ${c.answer} · workflow updated to v$version", style = MaterialTheme.typography.bodyMedium, color = K.GoHi)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                c.options.ifEmpty { listOf("Yes", "No") }.forEach { o ->
                    Surface(
                        onClick = { onAnswer(o) }, shape = RoundedCornerShape(12.dp), color = K.Navy800,
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, K.Yellow), modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text(o, style = MaterialTheme.typography.labelLarge, color = K.Yellow)
                        }
                    }
                }
            }
        }
    }
}

/** The spoken sentence, clause by clause, each linked to the stations it built. The route assembles as it is read back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceHeard(narration: String, wf: Workflow) {
    val pieces = remember(narration) { splitSentence(narration) }
    val links = remember(pieces, wf) { pieces.map { p -> if (p.clause) linkClause(p.text, wf) else null } }
    val order = remember(wf) { stationOrder(wf) }
    val n = wf.steps.size
    var reveal by remember(narration) { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(narration) { while (reveal < n) { delay(if (reveal == 0) 350 else 450); reveal++ } }

    Panel(color = K.Navy900, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Mic, null, tint = K.Yellow, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
            Text("You said", style = MaterialTheme.typography.titleSmall, color = K.Navy100)
            Spacer(Modifier.width(6.dp))
            Text("· tap a phrase to see what it built", style = MaterialTheme.typography.bodySmall, color = K.Navy400)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pieces.forEachIndexed { i, p ->
                if (!p.clause) return@forEachIndexed
                val l = links[i]
                val lit = l != null && l.steps.any { (order[it] ?: 99) <= reveal }
                val on = focus == i
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(when { on -> K.Yellow; lit -> K.Navy700; else -> K.Navy850 })
                        .border(1.dp, if (lit || on) K.Yellow.copy(alpha = 0.7f) else K.Navy750, RoundedCornerShape(10.dp))
                        .clickable { focus = if (focus == i) null else i }
                        .heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 8.dp)
                        .alpha(if (l != null && l.steps.isEmpty()) 0.6f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.text.trim(), style = MaterialTheme.typography.bodyMedium, color = if (on) K.Ink else K.OnNavy)
                    if (l != null && l.steps.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${l.steps.size}", style = MaterialTheme.typography.labelSmall, color = if (on) K.Yellow else K.Ink,
                            modifier = Modifier.clip(CircleShape).background(if (on) K.Ink else K.Yellow).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        RouteGraph(wf, reveal = reveal, focus = focus?.let { links[it]?.steps?.toSet() })
        Spacer(Modifier.height(6.dp))
        Text("${minOf(reveal, n)} / $n stations", style = DevKicker.copy(color = K.Navy300), modifier = Modifier.align(Alignment.End))
    }
}
