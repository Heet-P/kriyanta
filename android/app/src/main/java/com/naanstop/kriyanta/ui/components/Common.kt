package com.naanstop.kriyanta.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.ui.RUN_LABEL
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.finished
import com.naanstop.kriyanta.ui.runTone
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall

/** Devanagari line, then the English title, then a quiet subline: the station-board header used on every screen. */
@Composable
fun BoardHeader(hi: String, title: String, modifier: Modifier = Modifier, sub: String? = null, big: Boolean = true) {
    Column(modifier) {
        Text(hi, style = DevKicker, color = K.Yellow)
        Spacer(Modifier.size(4.dp))
        Text(
            title,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (sub != null) {
            Spacer(Modifier.size(6.dp))
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = K.Navy300, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, style = MaterialTheme.typography.titleSmall, color = K.Navy200,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing()
    }
}

/** A raised panel on the navy stage. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = K.Navy850,
    border: Color = K.Navy750,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = color, border = androidx.compose.foundation.BorderStroke(1.dp, border)) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** Signal chip: a lamp and a label, coloured by aspect. */
@Composable
fun SignalChip(label: String, tone: Tone, modifier: Modifier = Modifier, live: Boolean = false) {
    val color = when (tone) {
        Tone.Go -> K.GoHi; Tone.Stop -> K.StopHi; Tone.Wait -> K.Yellow; Tone.Run -> K.Navy100
        else -> K.Navy300
    }
    val bg = when (tone) {
        Tone.Go -> Color(0xFF0F3B2C); Tone.Stop -> Color(0xFF4A1512); Tone.Wait -> Color(0xFF3A3110); Tone.Run -> K.Navy700
        else -> K.Navy800
    }
    val pulse = rememberInfiniteTransition(label = "chip")
    val a by pulse.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color.copy(alpha = if (live) a else 1f)))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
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
        modifier.clip(RoundedCornerShape(50)).background(if (gemini) K.Navy700 else K.Navy800)
            .border(1.dp, if (gemini) K.Navy600 else K.Navy700, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (gemini) Icons.Outlined.AutoAwesome else Icons.Outlined.Memory, null, tint = K.Yellow, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            if (gemini) "Gemini proposed · compiler verified" else "Offline compiler · on this phone",
            style = MaterialTheme.typography.labelMedium, color = K.Navy100,
        )
    }
}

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
        onClick, modifier.heightIn(min = if (big) 56.dp else 48.dp), enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = K.Yellow, contentColor = K.Ink, disabledContainerColor = K.Navy750, disabledContentColor = K.Navy400),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = if (big) MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun LineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = K.Navy100) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, if (enabled) K.Navy600 else K.Navy750),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Small mono tag for ids and versions. */
@Composable
fun MonoTag(text: String, modifier: Modifier = Modifier, bg: Color = K.Ink, fg: Color = K.Yellow) {
    Text(
        text, style = MonoSmall, color = fg,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** The Kriyanta mark: a yellow board with the K route (three stations on one line). */
@Composable
fun KMark(size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 64f
        drawRoundRect(K.Yellow, size = Size(64 * s, 64 * s), cornerRadius = CornerRadius(14 * s))
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 6.5f * s, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(21 * s, 13 * s); lineTo(21 * s, 51 * s)
            moveTo(21 * s, 33 * s); lineTo(41 * s, 15 * s)
            moveTo(21 * s, 33 * s); lineTo(41 * s, 51 * s)
        }
        drawPath(p, K.Ink, style = stroke)
        drawCircle(K.Yellow, 5.5f * s, Offset(41 * s, 15 * s)); drawCircle(K.Ink, 5.5f * s, Offset(41 * s, 15 * s), style = androidx.compose.ui.graphics.drawscope.Stroke(4 * s))
        drawCircle(K.Yellow, 5.5f * s, Offset(41 * s, 51 * s)); drawCircle(K.Ink, 5.5f * s, Offset(41 * s, 51 * s), style = androidx.compose.ui.graphics.drawscope.Stroke(4 * s))
        drawCircle(K.Ink, 5.5f * s, Offset(21 * s, 33 * s))
    }
}

/** Confidence as a thin signal bar. */
@Composable
fun ConfidenceBar(value: Float, modifier: Modifier = Modifier) {
    val color = when { value >= 0.85f -> K.GoHi; value >= 0.6f -> K.Yellow; else -> K.StopHi }
    Box(modifier.size(width = 56.dp, height = 6.dp).clip(RoundedCornerShape(3.dp)).background(K.Navy700)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = K.Navy300,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, K.Navy750, RoundedCornerShape(14.dp)).padding(16.dp),
    )
}

val ScreenPadding = PaddingValues(horizontal = 20.dp)
val Gap = Arrangement.spacedBy(12.dp)
