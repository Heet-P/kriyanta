package com.naanstop.kriyanta.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.core.Clarification
import com.naanstop.kriyanta.core.VariableSpec
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.ui.KIND
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.TeachStatus
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.SourceBadge
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.components.stationOrder
import com.naanstop.kriyanta.ui.linkClause
import com.naanstop.kriyanta.ui.rupee
import com.naanstop.kriyanta.ui.splitSentence
import com.naanstop.kriyanta.ui.theme.K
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
    var showReasoning by rememberSaveable { mutableStateOf(false) }
    val totalVar = r?.workflow?.variables?.let { totalOf(it) }
    val fields = r?.workflow?.variables.orEmpty().filter { it != totalVar }

    Box(Modifier.fillMaxSize().cornerBlobs()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                when (t.status) {
                    TeachStatus.Compiling -> ScreenHeader(
                        "Working it out.", pose = Pose.Thinking,
                        sub = if (t.taughtBy == "voice") "Listening back to what you said." else "Reading your demonstration.",
                    )
                    TeachStatus.Done -> ScreenHeader("Here is what I understood.", pose = Pose.Read, sub = "I pulled these details from your demonstration.")
                    TeachStatus.Error -> ScreenHeader("I could not learn this one.", pose = Pose.Error)
                    TeachStatus.Idle -> ScreenHeader("Nothing to read yet.", pose = Pose.Empty, sub = "Teach a task first.")
                }
                if (r != null || t.taughtBy == "voice" || t.taughtBy == "screen") {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (r != null) SourceBadge(r.source, r.model)
                        TaughtBy(t.taughtBy)
                    }
                }
            }

            when (t.status) {
                TeachStatus.Compiling -> item { Compiling(t.narration) }
                TeachStatus.Error -> item {
                    Panel {
                        Text(t.error ?: "Something went wrong", style = MaterialTheme.typography.bodyLarge, color = K.InkC)
                        Spacer(Modifier.height(12.dp))
                        LineButton("Try again", onRetry, icon = Icons.Outlined.Refresh)
                    }
                }
                TeachStatus.Idle -> item { LineButton("Go to Teach", onRetry) }
                TeachStatus.Done -> if (r != null) {
                    if (t.taughtBy == "voice" && t.narration.isNotBlank()) item { VoiceHeard(t.narration, r.workflow) }
                    if (fields.isNotEmpty()) item { FieldsCard(fields) }
                    if (totalVar != null) item { TotalBand(totalVar) }
                    itemsIndexed(r.clarifications, key = { _, c -> "c" + c.id }) { _, c ->
                        ClarificationCard(c, r.workflow.version) { a -> vm.answerCompile(c, a) }
                    }
                    if (r.reasoning.isNotEmpty()) item {
                        ReasoningCard(r.reasoning, shown, showReasoning) { showReasoning = !showReasoning }
                    }
                }
            }
        }

        if (t.status == TeachStatus.Done && r != null) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, K.Cream))))
                Column(Modifier.fillMaxWidth().background(K.Cream).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)) {
                    SaveButton(
                        when {
                            !reasoningDone -> "Reading…"
                            open.isNotEmpty() -> "Answer ${open.size} question${if (open.size > 1) "s" else ""} first"
                            else -> "Save and continue"
                        },
                        enabled = reasoningDone && open.isEmpty(),
                    ) { vm.saveLearned()?.let { onSaved(it.id) } }
                }
            }
        }
    }
}

/** Full-width royal pill with the arrow after the words, as in the reference. */
@Composable
private fun SaveButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick, Modifier.fillMaxWidth().heightIn(min = 58.dp), enabled = enabled, shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = K.Royal, contentColor = Color.White, disabledContainerColor = K.Navy800, disabledContentColor = K.Ink2),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (enabled) { Spacer(Modifier.width(10.dp)); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp)) }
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
        Modifier.clip(RoundedCornerShape(50)).background(K.Navy800).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.Ink2, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = K.Ink2)
    }
}

@Composable
private fun Compiling(narration: String) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = K.Royal, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text("Matching every value to where it came from", style = MaterialTheme.typography.titleSmall, color = K.InkC)
        }
        if (narration.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text("“$narration”", style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
        }
        Spacer(Modifier.height(14.dp))
        listOf(0.88f, 0.74f, 0.62f, 0.8f).forEach {
            Box(Modifier.padding(vertical = 5.dp).fillMaxWidth(it).height(12.dp).clip(RoundedCornerShape(6.dp)).background(K.Hairline))
        }
    }
}

// ---- Extracted fields ----

private fun isMoney(v: VariableSpec) = Regex("price|amount|total|cost|fare|rate", RegexOption.IGNORE_CASE).containsMatchIn(v.name)

/** The workflow's total, when the demonstration showed a numeric one. It gets its own band. */
private fun totalOf(vars: List<VariableSpec>): VariableSpec? =
    vars.lastOrNull { it.name.contains("total", true) && it.demonstratedValue.replace(",", "").trim().removePrefix("₹").toDoubleOrNull() != null }

private fun fieldIcon(v: VariableSpec): ImageVector {
    val n = v.name.lowercase()
    return when {
        v.type == "phone" || "phone" in n || "mobile" in n -> Icons.Outlined.Phone
        v.type == "email" || "email" in n -> Icons.Outlined.MailOutline
        v.type == "date" || "date" in n -> Icons.Outlined.CalendarMonth
        "qty" in n || "quantity" in n || "count" in n -> Icons.Outlined.Layers
        "product" in n || "item" in n || "sku" in n -> Icons.Outlined.Inventory2
        isMoney(v) -> Icons.Outlined.Sell
        "categor" in n || "type" in n -> Icons.Outlined.Category
        "name" in n || "customer" in n || "merchant" in n || "attendee" in n -> Icons.Outlined.PersonOutline
        "id" in n.split('_') || "invoice" in n || "number" in n -> Icons.Outlined.Tag
        else -> KIND[v.kind]?.icon ?: Icons.Outlined.Tag
    }
}

private fun fieldLabel(name: String) = name.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }

private fun fieldValue(v: VariableSpec): String =
    if (isMoney(v)) v.demonstratedValue.replace(",", "").removePrefix("₹").trim().toDoubleOrNull()?.let { rupee(it) } ?: v.demonstratedValue
    else v.demonstratedValue

@Composable
private fun FieldsCard(vars: List<VariableSpec>) {
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        vars.forEachIndexed { i, v ->
            if (i > 0) HorizontalDivider(color = K.Hairline)
            FieldRow(v, i)
        }
    }
}

@Composable
private fun FieldRow(v: VariableSpec, i: Int) {
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(i * 70L); seen = true }
    var expanded by remember { mutableStateOf(false) }
    val meta = KIND[v.kind]
    AnimatedVisibility(seen, enter = fadeIn(tween(250)) + slideInHorizontally(tween(350)) { it / 8 }) {
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 60.dp).padding(vertical = 10.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(K.Navy800), contentAlignment = Alignment.Center) {
                    Icon(fieldIcon(v), null, tint = K.Midnight, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(fieldLabel(v.name), style = MaterialTheme.typography.bodySmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        fieldValue(v).ifBlank { "Not shown" }, style = MaterialTheme.typography.titleMedium,
                        color = if (v.demonstratedValue.isBlank()) K.Ink2 else K.InkC, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                ConfidencePill(v.confidence)
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                if (meta != null) Text("${meta.label}: ${meta.hint}", style = MaterialTheme.typography.labelMedium, color = K.Midnight, modifier = Modifier.padding(start = 50.dp))
                Text(v.rationale, style = MaterialTheme.typography.bodyMedium, color = K.Ink2, modifier = Modifier.padding(start = 50.dp, top = 2.dp))
                Text("Source: ${v.source}", style = MaterialTheme.typography.bodySmall, color = K.Ink2, modifier = Modifier.padding(start = 50.dp, top = 2.dp))
            }
        }
    }
}

@Composable
private fun ConfidencePill(c: Double) {
    val (fg, bg) = when { c >= 0.85 -> K.GoText to K.Mint; c >= 0.6 -> K.WaitText to K.Butter; else -> K.StopText to K.Rose }
    Text(
        "${(c * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = fg,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun TotalBand(v: VariableSpec) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(K.Butter).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Total amount", style = MaterialTheme.typography.titleSmall, color = K.InkC, modifier = Modifier.weight(1f))
        Text(fieldValue(v), style = MaterialTheme.typography.headlineMedium, color = K.InkC)
    }
}

// ---- One decision ----

@Composable
private fun ClarificationCard(c: Clarification, version: Int, onAnswer: (String) -> Unit) {
    val answered = c.answer != null
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(if (answered) K.Mint else K.Peach),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (answered) Icons.Rounded.Check else Icons.Rounded.QuestionMark, null,
                    tint = if (answered) K.GoText else K.StopText, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (answered) "Decided" else "One decision needed", style = MaterialTheme.typography.titleMedium, color = K.InkC,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(c.question, style = MaterialTheme.typography.bodyLarge, color = K.InkC)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            c.options.ifEmpty { listOf("Yes", "No") }.forEach { o ->
                val selected = c.answer == o
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (selected) K.Butter else K.CardWhite)
                        .border(1.dp, if (selected) K.Butter else K.Hairline, RoundedCornerShape(14.dp))
                        .selectable(selected = selected, enabled = !answered, role = Role.RadioButton) { onAnswer(o) }
                        .heightIn(min = 52.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected, null, enabled = !answered || selected,
                        colors = RadioButtonDefaults.colors(selectedColor = K.Royal, unselectedColor = K.Ink3, disabledSelectedColor = K.Royal, disabledUnselectedColor = K.Navy600),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(o, style = MaterialTheme.typography.bodyLarge, color = if (answered && !selected) K.Ink2 else K.InkC)
                }
            }
        }
        if (answered) {
            Spacer(Modifier.height(10.dp))
            Text("Workflow updated to v$version", style = MaterialTheme.typography.bodySmall, color = K.GoText)
        }
    }
}

// ---- How it worked it out (collapsed by default) ----

@Composable
private fun ReasoningCard(lines: List<String>, shown: Int, open: Boolean, onToggle: () -> Unit) {
    Panel(padding = PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("How I worked it out", style = MaterialTheme.typography.titleSmall, color = K.InkC, modifier = Modifier.weight(1f))
            Text("${lines.size}", style = MaterialTheme.typography.labelMedium, color = K.Ink2)
            Spacer(Modifier.width(6.dp))
            Icon(
                if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                if (open) "Hide reasoning" else "Show reasoning", tint = K.Ink2,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEachIndexed { i, line ->
                    AnimatedVisibility(i < shown, enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 4 }) {
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(K.Navy800), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = K.Ink2)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(line, style = MaterialTheme.typography.bodyMedium, color = K.InkC, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

// ---- Voice: each phrase linked to the steps it built ----

/** The spoken sentence, clause by clause, each linked to the steps it built. The route assembles as it is read back. */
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

    Panel(padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Mic, null, tint = K.Royal, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("You said", style = MaterialTheme.typography.titleSmall, color = K.InkC, modifier = Modifier.weight(1f))
            Text("Tap a phrase", style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pieces.forEachIndexed { i, p ->
                if (!p.clause) return@forEachIndexed
                val l = links[i]
                val lit = l != null && l.steps.any { (order[it] ?: 99) <= reveal }
                val on = focus == i
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .background(when { on -> K.Royal; lit -> K.Lilac; else -> K.Navy800 })
                        .clickable { focus = if (focus == i) null else i }
                        .heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp)
                        .alpha(if (l != null && l.steps.isEmpty()) 0.6f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.text.trim(), style = MaterialTheme.typography.bodyMedium, color = if (on) Color.White else K.InkC)
                    if (l != null && l.steps.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${l.steps.size}", style = MaterialTheme.typography.labelSmall, color = if (on) K.Royal else Color.White,
                            modifier = Modifier.clip(CircleShape).background(if (on) Color.White else K.Royal).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        RouteGraph(wf, reveal = reveal, focus = focus?.let { links[it]?.steps?.toSet() })
        Spacer(Modifier.height(8.dp))
        Text("${minOf(reveal, n)} of $n steps", style = MaterialTheme.typography.labelSmall, color = K.Ink2, modifier = Modifier.align(Alignment.End))
    }
}
