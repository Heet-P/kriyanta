package com.naanstop.kriyanta.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.ui.STEP_LABEL
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.plainTitle
import com.naanstop.kriyanta.ui.stepTone
import com.naanstop.kriyanta.ui.theme.K

enum class GraphMode { Route, Run }

/** Two columns when any level runs steps in parallel, otherwise one full-width column. */
fun routeColumns(wf: Workflow): Int = if (safeLevels(wf).any { it.size > 1 }) 2 else 1

fun safeLevels(wf: Workflow): List<List<String>> =
    runCatching { AppGraph.engine.topoLevels(wf) }.getOrNull()?.takeIf { l -> l.sumOf { it.size } == wf.steps.size }
        ?: wf.steps.map { listOf(it.id) }

/** Step numbers (1-based) in the order they run: level by level, left to right. */
fun stationOrder(wf: Workflow): Map<String, Int> =
    safeLevels(wf).flatten().mapIndexed { i, id -> id to i + 1 }.toMap()

/** One visual row of the route: a lone step, or up to two steps of the same level side by side. */
private data class RouteRow(val level: Int, val ids: List<String>)

private val GAP = 12.dp
private val CardShape = RoundedCornerShape(18.dp)
private val LIVE = setOf(StepState.RUNNING, StepState.WAITING_APPROVAL, StepState.WAITING_INPUT, StepState.RETRYING)
private val PASSED = setOf(StepState.SUCCEEDED, StepState.DEDUPLICATED)

private enum class Look { Normal, Pending, Focus, Dim }

/**
 * The workflow as a numbered list read top to bottom. Steps that run at the same time sit side by side,
 * with a fork above and a merge below, so the order is clear without reading any ids.
 */
@Composable
fun RouteGraph(
    wf: Workflow,
    modifier: Modifier = Modifier,
    run: Run? = null,
    mode: GraphMode = if (run != null) GraphMode.Run else GraphMode.Route,
    reveal: Int? = null,
    focus: Set<String>? = null,
    onStep: ((Step) -> Unit)? = null,
) {
    val rows = remember(wf) { safeLevels(wf).flatMapIndexed { li, lvl -> lvl.chunked(2).map { RouteRow(li, it) } } }
    val order = remember(wf) { stationOrder(wf) }
    val byId = remember(wf) { wf.steps.associateBy { it.id } }
    val dash = rememberInfiniteTransition(label = "track")
    val phase by dash.animateFloat(0f, 36f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "phase")
    val focusing = !focus.isNullOrEmpty()

    fun stateOf(id: String) = run?.steps?.get(id)?.state
    fun lookOf(id: String) = when {
        reveal != null && (order[id] ?: 0) > reveal -> Look.Pending
        focusing -> if (id in focus!!) Look.Focus else Look.Dim
        else -> Look.Normal
    }

    Column(modifier.fillMaxWidth()) {
        rows.forEachIndexed { i, row ->
            if (i > 0) {
                val prev = rows[i - 1]
                if (prev.level == row.level) {
                    Spacer(Modifier.height(GAP))
                } else {
                    val passed = mode == GraphMode.Run && prev.ids.all { stateOf(it) in PASSED }
                    val live = passed && row.ids.any { stateOf(it) in LIVE }
                    val hidden = reveal != null && row.ids.all { (order[it] ?: 0) > reveal }
                    val dim = focusing && !(prev.ids.any { it in focus!! } && row.ids.any { it in focus!! })
                    val color = when {
                        live -> K.Royal
                        passed -> K.GoText
                        else -> K.Navy600
                    }
                    Connector(
                        prev.ids.size, row.ids.size, color,
                        alpha = when { hidden -> 0.2f; dim -> 0.3f; else -> 1f },
                        phase = if (live) phase else null,
                    )
                }
            }
            if (row.ids.size == 1) {
                val id = row.ids.first()
                val step = byId[id] ?: return@forEachIndexed
                StepCard(step, order[id] ?: 0, stateOf(id), mode, lookOf(id), compact = false, wf, Modifier.fillMaxWidth(), onStep?.let { f -> { f(step) } })
            } else {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    row.ids.forEach { id ->
                        val step = byId[id] ?: return@forEach
                        StepCard(step, order[id] ?: 0, stateOf(id), mode, lookOf(id), compact = true, wf, Modifier.weight(1f).fillMaxHeight(), onStep?.let { f -> { f(step) } })
                    }
                }
            }
        }
    }
}

/** Thin line with an arrowhead between rows; forks from one step to two, merges from two to one. */
@Composable
private fun Connector(from: Int, to: Int, color: Color, alpha: Float, phase: Float?) {
    Canvas(Modifier.fillMaxWidth().height(26.dp).alpha(alpha)) {
        val gap = GAP.toPx()
        val w = size.width
        val h = size.height
        val colW = (w - gap) / 2
        fun xs(n: Int) = if (n == 1) listOf(w / 2) else listOf(colW / 2, colW + gap + colW / 2)
        val top = xs(from)
        val bottom = xs(to)
        val mid = h * 0.42f
        val tip = h - 2.dp.toPx()
        val p = Path()
        if (top.size == bottom.size) {
            top.forEach { x -> p.moveTo(x, 0f); p.lineTo(x, tip) }
        } else {
            top.forEach { x -> p.moveTo(x, 0f); p.lineTo(x, mid) }
            val all = top + bottom
            p.moveTo(all.min(), mid); p.lineTo(all.max(), mid)
            bottom.forEach { x -> p.moveTo(x, mid); p.lineTo(x, tip) }
        }
        val width = 2.dp.toPx()
        drawPath(
            p, color,
            style = Stroke(width, cap = StrokeCap.Round, pathEffect = phase?.let { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), -it) }),
        )
        val a = 4.5.dp.toPx()
        bottom.forEach { x ->
            val head = Path().apply { moveTo(x - a, tip - a); lineTo(x, tip); lineTo(x + a, tip - a) }
            drawPath(head, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun StepCard(
    step: Step,
    index: Int,
    state: StepState?,
    mode: GraphMode,
    look: Look,
    compact: Boolean,
    wf: Workflow,
    modifier: Modifier,
    onClick: (() -> Unit)?,
) {
    val run = mode == GraphMode.Run
    val tone = if (run) stepTone(state ?: StepState.PENDING) else null
    val fillTarget = when {
        look == Look.Focus -> K.Lilac
        tone == Tone.Wait -> K.Butter
        tone == Tone.Stop -> K.Rose
        else -> K.CardWhite
    }
    val fill by animateColorAsState(fillTarget, tween(320), label = "fill")
    val borderColor = when {
        look == Look.Focus -> K.Royal
        run && state in setOf(StepState.RUNNING, StepState.RETRYING) -> K.Royal
        else -> Color.Transparent
    }
    val alpha by animateFloatAsState(
        when (look) { Look.Pending -> 0.38f; Look.Dim -> 0.45f; else -> 1f }, tween(380), label = "alpha",
    )
    val title = plainTitle(step, wf.scenario)
    val note = if (run) stateNote(state) else null
    val desc = buildString {
        append("Step $index, $title")
        if (step.requiresApproval) append(", needs your approval")
        state?.let { STEP_LABEL[it] }?.let { append(", $it") }
    }
    val unlit = look == Look.Pending

    Box(
        modifier
            .alpha(alpha)
            .shadow(if (fillTarget == K.CardWhite && !unlit) 6.dp else 0.dp, CardShape, ambientColor = K.InkC.copy(alpha = 0.05f), spotColor = K.InkC.copy(alpha = 0.10f))
            .clip(CardShape)
            .background(fill)
            .then(if (borderColor != Color.Transparent) Modifier.border(2.dp, borderColor, CardShape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = desc },
    ) {
        if (compact) {
            Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberDot(index, unlit, 26.dp)
                    Spacer(Modifier.weight(1f))
                    if (step.requiresApproval) { Icon(Icons.Rounded.Lock, null, tint = K.Ink2, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(6.dp)) }
                    StateMark(state, run, onClick != null, 22.dp)
                }
                Spacer(Modifier.height(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = K.InkC, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note.first, style = MaterialTheme.typography.labelSmall, color = note.second)
            }
        } else {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberDot(index, unlit, 30.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = K.InkC, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (note != null) Text(note.first, style = MaterialTheme.typography.labelSmall, color = note.second)
                }
                if (step.requiresApproval) { Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.Lock, null, tint = K.Ink2, modifier = Modifier.size(16.dp)) }
                Spacer(Modifier.width(10.dp))
                StateMark(state, run, onClick != null, 24.dp)
            }
        }
    }
}

/** A short line under the title, only for states worth reading. */
private fun stateNote(s: StepState?): Pair<String, Color>? = when (s) {
    StepState.RUNNING -> "Working…" to K.Royal
    StepState.RETRYING -> "Trying again…" to K.Royal
    StepState.WAITING_APPROVAL -> "Waiting for your tap" to K.WaitText
    StepState.WAITING_INPUT -> "Needs an answer" to K.WaitText
    StepState.FAILED -> "Failed" to K.StopText
    StepState.DEDUPLICATED -> "Already done before" to K.Ink2
    StepState.SKIPPED -> "Skipped" to K.Ink2
    else -> null
}

/**
 * Orange disc with the step number. The number is ink, not white: white on this orange is under 3:1.
 */
@Composable
private fun NumberDot(n: Int, unlit: Boolean, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (unlit) K.Navy800 else K.Orange),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", style = MaterialTheme.typography.labelLarge, color = if (unlit) K.Ink2 else K.InkC)
    }
}

/** Right-hand state mark: check, cross, spinner, or an empty circle for steps not reached yet. */
@Composable
private fun StateMark(state: StepState?, run: Boolean, clickable: Boolean, size: Dp) {
    if (!run) {
        if (clickable) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.Ink3, modifier = Modifier.size(size))
        return
    }
    when (state) {
        StepState.SUCCEEDED -> Disc(K.GoText, size) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(size * 0.62f)) }
        StepState.FAILED -> Disc(K.StopText, size) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(size * 0.62f)) }
        StepState.DEDUPLICATED -> Disc(K.Navy800, size) { Icon(Icons.Rounded.Repeat, null, tint = K.Ink2, modifier = Modifier.size(size * 0.62f)) }
        StepState.WAITING_INPUT -> Disc(K.CardWhite, size, K.WaitText) { Icon(Icons.Rounded.QuestionMark, null, tint = K.WaitText, modifier = Modifier.size(size * 0.6f)) }
        StepState.RUNNING, StepState.RETRYING -> CircularProgressIndicator(color = K.Royal, strokeWidth = 2.5.dp, modifier = Modifier.size(size * 0.85f))
        StepState.WAITING_APPROVAL -> Disc(K.CardWhite, size, K.WaitText) { Box(Modifier.size(size * 0.3f).clip(CircleShape).background(K.WaitText)) }
        else -> Box(Modifier.size(size).border(2.dp, K.Navy600, CircleShape))
    }
}

@Composable
private fun Disc(color: Color, size: Dp, ring: Color? = null, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color).then(if (ring != null) Modifier.border(2.dp, ring, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}
