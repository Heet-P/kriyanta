package com.naanstop.kriyanta.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naanstop.kriyanta.R
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.ui.RUN_LABEL
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.finished
import com.naanstop.kriyanta.ui.runTone
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import com.naanstop.kriyanta.ui.theme.Mukta

// ---------------------------------------------------------------------------------------------
// Mascot
// ---------------------------------------------------------------------------------------------

/** The robot's poses, cut from the team's mascot boards (res/drawable-nodpi/mascot_*.webp). */
enum class Pose(@DrawableRes val res: Int) {
    Wave(R.drawable.mascot_wave), Teach(R.drawable.mascot_teach), Read(R.drawable.mascot_read),
    Clipboard(R.drawable.mascot_clipboard), History(R.drawable.mascot_history), Working(R.drawable.mascot_working),
    Success(R.drawable.mascot_success), Waiting(R.drawable.mascot_waiting), Error(R.drawable.mascot_error),
    Approval(R.drawable.mascot_approval), Thinking(R.drawable.mascot_thinking), Happy(R.drawable.mascot_happy),
    Surprised(R.drawable.mascot_surprised), Reading(R.drawable.mascot_reading), Idea(R.drawable.mascot_idea),
    Idle(R.drawable.mascot_idle), Decision(R.drawable.mascot_decision), Celebrate(R.drawable.mascot_celebrate),
    Hero(R.drawable.mascot_hero), Empty(R.drawable.mascot_empty), Help(R.drawable.mascot_help),
}

/** The engine's state, worn by the robot. This is the app's signature: the mascot is a status display. */
fun poseFor(state: RunState): Pose = when (state) {
    RunState.CREATED, RunState.VALIDATED, RunState.RUNNING -> Pose.Working
    RunState.RETRYING -> Pose.Waiting
    RunState.WAITING_FOR_APPROVAL -> Pose.Approval
    RunState.WAITING_FOR_INPUT -> Pose.Thinking
    RunState.COMPLETED -> Pose.Success
    RunState.FAILED -> Pose.Error
    RunState.CANCELLED, RunState.PARTIALLY_COMPLETED -> Pose.Idle
}

/** The robot, decorative by default. A pose change pops the new pose in. */
@Composable
fun Mascot(pose: Pose, size: Dp, modifier: Modifier = Modifier, description: String? = null) {
    AnimatedContent(
        pose, modifier,
        transitionSpec = {
            (fadeIn(tween(180)) + scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), initialScale = 0.82f))
                .togetherWith(fadeOut(tween(120)))
        },
        label = "pose",
    ) { p ->
        Image(painterResource(p.res), description, Modifier.size(size), contentScale = ContentScale.Fit)
    }
}

// ---------------------------------------------------------------------------------------------
// Page decoration
// ---------------------------------------------------------------------------------------------

/** Organic orange and yellow shapes leaking in from the top-right corner, as in the reference. */
fun Modifier.cornerBlobs(tall: Boolean = false): Modifier = drawBehind {
    val w = size.width
    val u = 1.dp.toPx()
    val top = if (tall) 0f else -40 * u
    drawPath(blob(Offset(w - 30 * u, top + 60 * u), 120 * u, 0.0f), K.Orange.copy(alpha = 0.92f))
    drawPath(blob(Offset(w - 150 * u, top + 10 * u), 70 * u, 1.3f), K.Sun.copy(alpha = 0.85f))
}

/** Blue and yellow shapes for the bottom of a long screen. */
fun Modifier.footBlobs(): Modifier = drawBehind {
    val u = 1.dp.toPx()
    drawPath(blob(Offset(-20 * u, size.height - 10 * u), 90 * u, 2.1f), K.Royal.copy(alpha = 0.9f))
    drawPath(blob(Offset(size.width + 10 * u, size.height + 10 * u), 80 * u, 0.7f), K.Sun.copy(alpha = 0.9f))
}

private fun blob(c: Offset, r: Float, seed: Float): Path {
    // Six lobes with uneven radii: soft, hand-cut, never a circle.
    val n = 6
    val radii = FloatArray(n) { i -> r * (0.82f + 0.22f * kotlin.math.sin(seed * 3.1f + i * 1.7f)) }
    val pts = Array(n) { i ->
        val a = (i / n.toFloat()) * 2f * Math.PI.toFloat() + seed
        Offset(c.x + radii[i] * kotlin.math.cos(a), c.y + radii[i] * kotlin.math.sin(a))
    }
    return Path().apply {
        val mid = { a: Offset, b: Offset -> Offset((a.x + b.x) / 2, (a.y + b.y) / 2) }
        val start = mid(pts[n - 1], pts[0])
        moveTo(start.x, start.y)
        for (i in 0 until n) {
            val p = pts[i]; val m = mid(p, pts[(i + 1) % n])
            quadraticTo(p.x, p.y, m.x, m.y)
        }
        close()
    }
}

/** The hand-drawn orange swoosh, drawn in once when it first appears. */
private fun DrawScope.swoosh(left: Float, right: Float, y: Float, progress: Float) {
    val u = 1.dp.toPx()
    val w = right - left
    val main = Path().apply {
        moveTo(left - 2 * u, y + 3 * u)
        cubicTo(left + w * 0.30f, y - 3 * u, left + w * 0.70f, y - 2 * u, right + 6 * u, y + 1 * u)
    }
    val second = Path().apply {
        moveTo(left + w * 0.18f, y + 8 * u)
        cubicTo(left + w * 0.45f, y + 4.5f * u, left + w * 0.75f, y + 5 * u, right - w * 0.06f, y + 7 * u)
    }
    listOf(main to 4.2f, second to 3.0f).forEachIndexed { i, (p, width) ->
        val pm = PathMeasure().apply { setPath(p, false) }
        val local = ((progress - i * 0.35f) / 0.65f).coerceIn(0f, 1f)
        if (local <= 0f) return@forEachIndexed
        val seg = Path()
        pm.getSegment(0f, pm.length * local, seg, true)
        drawPath(seg, K.Orange, style = Stroke(width * u, cap = StrokeCap.Round))
    }
}

/**
 * A display title whose last word gets the orange swoosh (or a sun-yellow marker band when
 * [marker] is true), measured from the real text layout.
 */
@Composable
fun MarkedTitle(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.headlineLarge, marker: Boolean = false) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val progress = remember(text) { Animatable(0f) }
    LaunchedEffect(text) { progress.animateTo(1f, tween(650, delayMillis = 180, easing = FastOutSlowInEasing)) }
    Text(
        text, style = style, color = K.InkC,
        onTextLayout = { layout = it },
        modifier = modifier
            .semantics { heading() }
            .drawBehind {
                val l = layout ?: return@drawBehind
                val line = l.lineCount - 1
                val lineStart = l.getLineStart(line)
                val lineEnd = l.getLineEnd(line, visibleEnd = true)
                val lastSpace = text.substring(lineStart, lineEnd).trimEnd().lastIndexOf(' ')
                val wordStart = if (lastSpace >= 0) lineStart + lastSpace + 1 else lineStart
                val left = l.getHorizontalPosition(wordStart, true)
                val right = l.getLineRight(line)
                if (marker) {
                    val top = l.getLineTop(line) + (l.getLineBottom(line) - l.getLineTop(line)) * 0.42f
                    val bottom = l.getLineBottom(line) + 2.dp.toPx()
                    drawRoundRect(K.Sun, Offset(left - 6.dp.toPx(), top), androidx.compose.ui.geometry.Size(right - left + 12.dp.toPx(), bottom - top), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                } else {
                    swoosh(left, right, l.getLineBaseline(line) + 9.dp.toPx(), progress.value)
                }
            },
    )
}

// ---------------------------------------------------------------------------------------------
// Headers
// ---------------------------------------------------------------------------------------------

/** Screen header: a display title with the swoosh, a short line under it, and the robot on the right. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    pose: Pose? = null,
    big: Boolean = true,
    marker: Boolean = false,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            MarkedTitle(
                title,
                style = if (big) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                marker = marker,
            )
            if (sub != null) {
                Spacer(Modifier.size(if (big) 16.dp else 12.dp))
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
            }
        }
        if (pose != null) {
            Spacer(Modifier.width(8.dp))
            Mascot(pose, if (big) 112.dp else 84.dp)
        }
    }
}

/** Former station-board header. The Devanagari kicker [hi] is no longer shown. */
@Composable
fun BoardHeader(hi: String, title: String, modifier: Modifier = Modifier, sub: String? = null, big: Boolean = true, pose: Pose? = null) =
    ScreenHeader(title, modifier, sub = sub, pose = pose, big = big)

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = K.Ink2, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, style = MaterialTheme.typography.titleLarge, color = K.InkC,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing()
    }
}

// ---------------------------------------------------------------------------------------------
// Surfaces
// ---------------------------------------------------------------------------------------------

private val CardShape = RoundedCornerShape(24.dp)

/** A soft white card on the cream ground. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = K.CardWhite,
    border: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val lifted = color == K.CardWhite || color == Color.White
    Surface(
        modifier.then(if (lifted) Modifier.shadow(10.dp, CardShape, ambientColor = K.InkC.copy(alpha = 0.06f), spotColor = K.InkC.copy(alpha = 0.10f)) else Modifier),
        shape = CardShape, color = color,
        border = if (border == Color.Transparent) null else BorderStroke(1.dp, border),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** Status pill: a dot and a label on the matching pastel. */
@Composable
fun SignalChip(label: String, tone: Tone, modifier: Modifier = Modifier, live: Boolean = false) {
    val (fg, bg) = when (tone) {
        Tone.Go -> K.GoText to K.Mint
        Tone.Stop -> K.StopText to K.Rose
        Tone.Wait -> K.WaitText to K.Butter
        Tone.Run -> K.Royal to K.Lilac
        else -> K.Ink2 to K.Navy800
    }
    val pulse = rememberInfiniteTransition(label = "chip")
    val a by pulse.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(fg.copy(alpha = if (live) a else 1f)))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}

@Composable
fun RunChip(state: RunState, modifier: Modifier = Modifier) =
    SignalChip(RUN_LABEL[state] ?: state.name, runTone(state), modifier, live = !state.finished)

/** Where the workflow came from: Gemini (verified by the compiler) or the on-device compiler. */
@Composable
fun SourceBadge(source: String, model: String? = null, modifier: Modifier = Modifier) {
    val gemini = source == "gemini"
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (gemini) K.Lilac else K.Navy800)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (gemini) Icons.Outlined.AutoAwesome else Icons.Outlined.Memory, null, tint = K.Royal, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            if (gemini) "Gemini proposed · compiler verified" else "Built on this phone · no network",
            style = MaterialTheme.typography.labelMedium, color = K.Midnight,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------

/** The primary action: a royal-blue pill. (Name kept from the old yellow design.) */
@Composable
fun YellowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    big: Boolean = false,
) {
    Button(
        onClick, modifier.heightIn(min = if (big) 58.dp else 50.dp), enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = K.Royal, contentColor = Color.White, disabledContainerColor = K.Navy800, disabledContentColor = K.Ink3),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge)
    }
}

/** Same as [YellowButton]; the name new code should use. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, big: Boolean = false) =
    YellowButton(text, onClick, modifier, icon, enabled, big)

@Composable
fun LineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = K.InkC) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(50),
        border = BorderStroke(1.5.dp, if (enabled) K.Navy600 else K.Hairline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color, containerColor = K.CardWhite),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

// ---------------------------------------------------------------------------------------------
// Small parts
// ---------------------------------------------------------------------------------------------

/** Small tag for ids and versions. */
@Composable
fun MonoTag(text: String, modifier: Modifier = Modifier, bg: Color = K.Lilac, fg: Color = K.Midnight) {
    Text(
        text, style = MonoSmall, color = fg,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** The Kriyanta mark: a midnight tile with a sun-yellow K, as on the mascot boards. */
@Composable
fun KMark(size: Dp = 32.dp, modifier: Modifier = Modifier) {
    val fs = with(LocalDensity.current) { (size * 0.66f).toSp() }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(K.Midnight), contentAlignment = Alignment.Center) {
        Text("K", color = K.Sun, fontFamily = Mukta, fontWeight = FontWeight.ExtraBold, fontSize = fs)
    }
}

/** Confidence as a short bar. Always shown next to a value, never alone. */
@Composable
fun ConfidenceBar(value: Float, modifier: Modifier = Modifier) {
    val color = when { value >= 0.85f -> K.GoText; value >= 0.6f -> K.WaitText; else -> K.StopText }
    Box(modifier.size(width = 56.dp, height = 6.dp).clip(RoundedCornerShape(3.dp)).background(K.Navy800)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier, pose: Pose = Pose.Empty) {
    Row(
        modifier.fillMaxWidth().clip(CardShape).background(K.CardWhite).border(1.dp, K.Hairline, CardShape).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Mascot(pose, 64.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = K.Ink2, modifier = Modifier.weight(1f))
    }
}

val ScreenPadding = PaddingValues(horizontal = 20.dp)
val Gap = Arrangement.spacedBy(14.dp)
