package com.naanstop.kriyanta.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.ui.ACTION_HI
import com.naanstop.kriyanta.ui.ACTION_ICON
import com.naanstop.kriyanta.ui.isSideEffect
import com.naanstop.kriyanta.ui.STEP_LABEL
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.stepTone
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.Mono
import com.naanstop.kriyanta.ui.theme.Mukta
import kotlin.math.abs
import kotlin.math.min

enum class GraphMode { Route, Run }

private val H = 104.dp
private val GX = 22.dp
private val ROW_GAP = 40.dp

data class StationPos(val x: Float, val y: Float, val row: Int, val col: Int)

/**
 * Level rows: each topological level is one row of the line, parallel steps side by side, a lone step centred,
 * so the track always runs downwards and every branch and junction is visible at a glance.
 */
class RouteLayout(val pos: Map<String, StationPos>, val order: Map<String, Int>, val deps: Map<String, Set<String>>, val height: Float)

/** Two columns when any level runs steps in parallel, otherwise one full-width column. */
fun routeColumns(wf: Workflow): Int = if (safeLevels(wf).any { it.size > 1 }) 2 else 1

fun safeLevels(wf: Workflow): List<List<String>> =
    runCatching { AppGraph.engine.topoLevels(wf) }.getOrNull()?.takeIf { l -> l.sumOf { it.size } == wf.steps.size }
        ?: wf.steps.map { listOf(it.id) }

fun safeDeps(wf: Workflow): Map<String, Set<String>> =
    runCatching { AppGraph.engine.dependencies(wf) }.getOrNull() ?: wf.steps.associate { it.id to it.dependsOn.toSet() }

/** Transitive reduction: drop a→c when c already reaches a through another dependency. Keeps the line readable. */
private fun reduce(deps: Map<String, Set<String>>): Map<String, Set<String>> {
    val memo = HashMap<String, Set<String>>()
    fun anc(id: String): Set<String> {
        memo[id]?.let { return it }
        memo[id] = emptySet()
        val out = HashSet<String>()
        for (d in deps[id].orEmpty()) { out += d; out += anc(d) }
        memo[id] = out
        return out
    }
    return deps.mapValues { (_, ds) -> ds.filter { d -> ds.none { o -> o != d && d in anc(o) } }.toSet() }
}

/** Station numbers (1-based) in the order a rider meets them: level by level, left to right. */
fun stationOrder(wf: Workflow): Map<String, Int> =
    safeLevels(wf).flatten().mapIndexed { i, id -> id to i + 1 }.toMap()

fun layoutRoute(wf: Workflow, fullW: Float, w: Float, h: Float, gx: Float, rowGap: Float, cols: Int): RouteLayout {
    val pos = LinkedHashMap<String, StationPos>()
    var row = 0
    for (lvl in safeLevels(wf)) {
        for (chunk in lvl.chunked(cols)) {
            val total = chunk.size * w + (chunk.size - 1) * gx
            val startX = (fullW - total) / 2
            chunk.forEachIndexed { k, id -> pos[id] = StationPos(startX + k * (w + gx), row * (h + rowGap), row, k) }
            row++
        }
    }
    return RouteLayout(pos, stationOrder(wf), reduce(safeDeps(wf)), (row * h + (row - 1).coerceAtLeast(0) * rowGap).coerceAtLeast(h))
}

/** Orthogonal polyline with rounded elbows. */
private fun roundedPath(points: List<Offset>, radius: Float): Path {
    val p = Path()
    if (points.isEmpty()) return p
    p.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size - 1) {
        val a = points[i - 1]; val b = points[i]; val c = points[i + 1]
        val r = min(radius, min((abs(b.x - a.x) + abs(b.y - a.y)) / 2, (abs(c.x - b.x) + abs(c.y - b.y)) / 2))
        val inDir = Offset(sign(b.x - a.x), sign(b.y - a.y))
        val outDir = Offset(sign(c.x - b.x), sign(c.y - b.y))
        p.lineTo(b.x - inDir.x * r, b.y - inDir.y * r)
        p.quadraticBezierTo(b.x, b.y, b.x + outDir.x * r, b.y + outDir.y * r)
    }
    val last = points.last()
    p.lineTo(last.x, last.y)
    return p
}

private fun sign(v: Float) = if (v > 0.5f) 1f else if (v < -0.5f) -1f else 0f

private val LIVE = setOf(StepState.RUNNING, StepState.WAITING_APPROVAL, StepState.WAITING_INPUT, StepState.RETRYING)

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
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val cols = remember(wf) { routeColumns(wf) }
        val wDp: Dp = (maxWidth - GX * (cols - 1)) / cols
        val (fullW, w, h, gx, rg) = with(density) { listOf(maxWidth.toPx(), wDp.toPx(), H.toPx(), GX.toPx(), ROW_GAP.toPx()) }
        val layout = remember(wf, w) { layoutRoute(wf, fullW, w, h, gx, rg, cols) }
        val heightDp = with(density) { layout.height.toDp() }

        val dash = rememberInfiniteTransition(label = "track")
        val phase by dash.animateFloat(0f, 40f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")

        Box(Modifier.fillMaxWidth().height(heightDp)) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 3.dp.toPx()
                val radius = 14.dp.toPx()
                for (s in wf.steps) {
                    for (d in layout.deps[s.id].orEmpty()) {
                        val a = layout.pos[d] ?: continue
                        val b = layout.pos[s.id] ?: continue
                        // Always downwards: leave the bottom of the parent, meet at a junction just above the child.
                        val sx = a.x + w / 2; val ex = b.x + w / 2
                        val sy = a.y + h; val ey = b.y
                        val pts = if (abs(sx - ex) < 1f) listOf(Offset(sx, sy), Offset(ex, ey))
                        else { val midY = b.y - rg / 2; listOf(Offset(sx, sy), Offset(sx, midY), Offset(ex, midY), Offset(ex, ey)) }
                        val src = run?.steps?.get(d)?.state
                        val dst = run?.steps?.get(s.id)?.state
                        val passed = mode == GraphMode.Run && (src == StepState.SUCCEEDED || src == StepState.DEDUPLICATED)
                        val live = passed && dst in LIVE
                        val hidden = reveal != null && maxOf(layout.order[d] ?: 0, layout.order[s.id] ?: 0) > reveal
                        val dim = focus != null && focus.isNotEmpty() && !(d in focus && s.id in focus)
                        val color = when {
                            live -> K.Yellow
                            passed -> K.GoHi
                            mode == GraphMode.Run -> K.Navy600
                            else -> K.Navy400
                        }
                        val alpha = when { hidden -> 0.08f; dim -> 0.18f; else -> 1f }
                        val path = roundedPath(pts, radius)
                        drawPath(
                            path, color.copy(alpha = alpha),
                            style = Stroke(
                                width = stroke, cap = StrokeCap.Round,
                                pathEffect = if (live) PathEffect.dashPathEffect(floatArrayOf(14f, 10f), -phase) else null,
                            ),
                        )
                    }
                }
            }
            for (step in wf.steps) {
                val p = layout.pos[step.id] ?: continue
                val idx = layout.order[step.id] ?: 0
                val look = when {
                    reveal != null && idx > reveal -> Look.Pending
                    focus != null && focus.isNotEmpty() -> if (step.id in focus) Look.Focus else Look.Dim
                    else -> Look.Normal
                }
                Station(
                    step = step, index = idx, state = run?.steps?.get(step.id)?.state, mode = mode, look = look,
                    modifier = Modifier
                        .offset(with(density) { p.x.toDp() }, with(density) { p.y.toDp() })
                        .size(wDp, H),
                    onClick = onStep?.let { f -> { f(step) } },
                )
            }
        }
    }
}


enum class Look { Normal, Pending, Focus, Dim }

@Composable
private fun Station(step: Step, index: Int, state: StepState?, mode: GraphMode, look: Look, modifier: Modifier, onClick: (() -> Unit)?) {
    val tone = if (mode == GraphMode.Route) null else stepTone(state ?: StepState.PENDING)
    val plate = when (tone) {
        null, Tone.Run, Tone.Wait -> K.Yellow
        Tone.Go -> K.Card
        Tone.Stop -> K.Card
        Tone.Dedup -> K.Navy200
        Tone.Idle -> K.Navy800
        Tone.Off, Tone.Slate -> K.Navy850
    }
    val ink = when (tone) {
        Tone.Idle -> K.Navy200
        Tone.Off, Tone.Slate -> K.Navy400
        else -> K.Ink
    }
    // Not yet reached / out of focus: an unlit board (navy plate, slate lettering), never a faded yellow.
    val unlit = look == Look.Pending || look == Look.Dim
    val bg by animateColorAsState(if (unlit) K.Navy850 else plate, tween(380), label = "plate")
    val fg by animateColorAsState(if (unlit) K.Navy400 else ink, tween(380), label = "ink")
    val alpha by animateFloatAsState(
        when (look) { Look.Pending -> 0.55f; Look.Dim -> 0.8f; else -> 1f }, tween(420), label = "alpha",
    )
    val pulse = rememberInfiniteTransition(label = "lamp")
    val lamp by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "lampA")
    val border = when {
        tone == Tone.Stop -> K.StopHi
        tone == Tone.Wait -> K.Ink
        look == Look.Focus -> K.OnNavy
        unlit -> K.Navy700
        tone == Tone.Idle -> K.Navy700
        else -> Color.Transparent
    }
    val side = isSideEffect(step.action)
    val stateLabel = state?.let { STEP_LABEL[it] } ?: ""

    Box(
        modifier
            .alpha(alpha)
            .semantics { contentDescription = "Step $index, ${step.title}, ${step.action}${if (step.requiresApproval) ", needs your approval" else ""}${if (stateLabel.isNotEmpty()) ", $stateLabel" else ""}" }
    ) {
        Box(
            Modifier
                .padding(top = 6.dp, end = 6.dp)
                .fillMaxSize()
                .shadow(if (unlit || tone == Tone.Idle || tone == Tone.Off) 0.dp else 6.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .border(if (border == Color.Transparent) 0.dp else 2.dp, border, RoundedCornerShape(10.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(start = 12.dp, end = 10.dp, top = 9.dp, bottom = 8.dp),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(
                        ACTION_HI[step.action] ?: step.action, color = fg.copy(alpha = 0.78f),
                        fontFamily = Mukta, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1,
                    )
                    Text(
                        step.title, color = fg, fontFamily = Mukta, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, lineHeight = 16.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 14.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(ACTION_ICON[step.action] ?: Icons.Outlined.Bolt, null, tint = fg.copy(alpha = 0.7f), modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        step.action, color = fg.copy(alpha = 0.72f), fontFamily = Mono, fontSize = 9.5.sp, lineHeight = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (side) {
                        Text(
                            "writes", color = fg, fontFamily = Mukta, fontWeight = FontWeight.Bold, fontSize = 9.sp, lineHeight = 11.sp,
                            modifier = Modifier.border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            // signal lamp on the left edge
            Box(
                Modifier.align(Alignment.CenterStart).offset(x = (-8).dp).size(7.dp).clip(CircleShape)
                    .background(
                        when (tone) {
                            Tone.Run, Tone.Wait -> K.Ink.copy(alpha = lamp)
                            Tone.Go -> K.Go
                            Tone.Stop -> K.Stop
                            Tone.Idle, Tone.Off, Tone.Slate -> K.Navy600
                            Tone.Dedup -> K.Slate
                            null -> K.Ink
                        }
                    )
            )
        }
        // station number, top-right, like a platform number plate
        Box(
            Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(K.Ink)
                .border(2.dp, if (tone == Tone.Idle) K.Navy700 else bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("$index", color = K.Yellow, fontFamily = Mukta, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, lineHeight = 12.sp)
        }
        if (step.requiresApproval) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = (-24).dp).size(22.dp).clip(CircleShape).background(K.Stop),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Lock, "Needs your approval", tint = Color.White, modifier = Modifier.size(12.dp)) }
        }
        val badge: Pair<androidx.compose.ui.graphics.vector.ImageVector, Color>? = when (state) {
            StepState.SUCCEEDED -> Icons.Rounded.Check to K.Go
            StepState.FAILED -> Icons.Rounded.Close to K.Stop
            StepState.WAITING_INPUT -> Icons.Rounded.QuestionMark to K.Ink
            StepState.DEDUPLICATED -> Icons.Rounded.Repeat to K.Slate
            else -> null
        }
        if (mode == GraphMode.Run && badge != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 0.dp, y = 4.dp).size(22.dp).clip(CircleShape).background(badge.second)
                    .border(2.dp, K.Navy850, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(badge.first, null, tint = if (badge.second == K.Ink) K.Yellow else Color.White, modifier = Modifier.size(13.dp)) }
        }
        if (mode == GraphMode.Run && state == StepState.DEDUPLICATED) {
            Text(
                "ALREADY DONE", color = K.Navy950, fontFamily = Mukta, fontWeight = FontWeight.ExtraBold, fontSize = 9.sp, letterSpacing = 0.8.sp,
                modifier = Modifier.align(Alignment.BottomStart).offset(x = 8.dp, y = 2.dp)
                    .border(1.5.dp, K.Navy950, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp),
            )
        }
    }
}
