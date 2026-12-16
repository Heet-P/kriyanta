package com.naanstop.kriyanta.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.DemoEvent
import com.naanstop.kriyanta.core.DemoEventType
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.data.Samples
import com.naanstop.kriyanta.integrations.VoiceInput
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.SAMPLE_SENTENCE
import com.naanstop.kriyanta.ui.SCENARIOS
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.PrimaryButton
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.theme.K
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun TeachScreen(
    vm: KriyantaViewModel,
    padding: PaddingValues,
    onVoice: () -> Unit,
    onSample: (ScenarioId) -> Unit,
    onLearning: () -> Unit,
) {
    val ctx = LocalContext.current
    val rec by AppGraph.screenTeach.state.collectAsStateWithLifecycle()
    var scenario by rememberSaveable { mutableStateOf(ScenarioId.ORDERS) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            runCatching { AppGraph.screenTeach.start(res.resultCode, data, scenario) }
                .onSuccess { if (scenario != ScenarioId.EXPENSES) Platform.openWhatsApp(ctx) }
                .onFailure { vm.say(it.message ?: "Could not start recording") }
        } else vm.say("Recording was not allowed. You can still teach by voice or with the sample.")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader(
            "Teach Kriyanta a new task.",
            Modifier.bleed(20.dp).cornerBlobs().padding(horizontal = 20.dp),
            sub = "Show it once, describe it, or use a sample. It will learn and repeat it.",
            pose = Pose.Teach,
        )

        if (rec.recording) {
            RecordingPanel(
                frames = rec.frames, app = rec.lastApp, startedAt = rec.startedAt ?: System.currentTimeMillis(),
                onOpenWhatsApp = { if (!Platform.openWhatsApp(ctx)) vm.say("WhatsApp is not installed on this phone") },
                onStop = { vm.finishRecording(onLearning) },
            )
            return@Column
        }

        Column {
            Text("Which task?", style = MaterialTheme.typography.titleSmall, color = K.Ink2)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScenarioId.entries.forEach { id ->
                    FilterChip(
                        selected = scenario == id, onClick = { scenario = id },
                        label = { Text(chipLabel(id), style = MaterialTheme.typography.labelLarge) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = K.CardWhite, labelColor = K.InkC,
                            selectedContainerColor = K.Royal, selectedLabelColor = Color.White,
                        ),
                        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = scenario == id, borderColor = K.Hairline, selectedBorderColor = K.Royal),
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
        }

        OptionCard(
            title = "Show it once", body = "Let Kriyanta watch you do the task.",
            icon = Icons.Outlined.ScreenshotMonitor, fill = K.Butter,
            onClick = { runCatching { consent.launch(AppGraph.screenTeach.consentIntent()) }.onFailure { vm.say("Screen recording is not available on this phone") } },
        )
        OptionCard(title = "Just tell me", body = "Describe the task in Hindi or English.", icon = Icons.Outlined.Mic, onClick = onVoice)
        OptionCard(title = "Use a sample", body = "Learn from a recorded demo.", icon = Icons.Outlined.PlayCircle, onClick = { onSample(scenario) })

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Outlined.Shield, null, tint = K.Ink2, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Screens stay on this phone. Nothing is sent without your OK.", style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
    }
}

private fun chipLabel(id: ScenarioId) = when (id) {
    ScenarioId.ORDERS -> "Orders"
    ScenarioId.EXPENSES -> "Expenses"
    ScenarioId.EVENTS -> "Sign-ups"
}

/** Widens a full-width child past its parent's side padding, so decoration can reach the screen edge. */
private fun Modifier.bleed(x: Dp) = layout { m, c ->
    val px = x.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + 2 * px, maxWidth = c.maxWidth + 2 * px))
    layout(c.maxWidth, p.height) { p.place(-px, 0) }
}

private val OptionShape = RoundedCornerShape(24.dp)

@Composable
private fun OptionCard(title: String, body: String, icon: ImageVector, fill: Color = K.CardWhite, onClick: () -> Unit) {
    val white = fill == K.CardWhite
    Row(
        Modifier.fillMaxWidth()
            .then(if (white) Modifier.shadow(10.dp, OptionShape, ambientColor = K.InkC.copy(alpha = 0.06f), spotColor = K.InkC.copy(alpha = 0.10f)) else Modifier)
            .clip(OptionShape).background(fill)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 96.dp).padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.InkC, modifier = Modifier.size(40.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = K.InkC)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (white) K.Navy800 else K.CardWhite), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = K.InkC, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun RecordingPanel(frames: Int, app: String?, startedAt: Long, onOpenWhatsApp: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val secs = ((now - startedAt) / 1000).coerceAtLeast(0)
    val pulse = rememberInfiniteTransition(label = "rec")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "recA")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FiberManualRecord, null, tint = K.StopText.copy(alpha = a), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Recording", style = MaterialTheme.typography.titleLarge, color = K.InkC, modifier = Modifier.weight(1f))
            Text("%02d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.titleLarge, color = K.StopText)
        }
        Spacer(Modifier.height(6.dp))
        Text("$frames screens read" + (app?.let { " · now in ${appLabel(it)}" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
        Spacer(Modifier.height(14.dp))
        listOf(
            "Open the customer's chat.",
            "Fill the sheet and make the bill as usual.",
            "Come back here and stop.",
        ).forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(K.Lilac), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = K.Royal)
                }
                Spacer(Modifier.width(10.dp))
                Text(s, style = MaterialTheme.typography.bodyMedium, color = K.InkC)
            }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Stop and learn", onStop, Modifier.fillMaxWidth(), icon = Icons.Rounded.Stop)
        Spacer(Modifier.height(10.dp))
        LineButton("Open WhatsApp", onOpenWhatsApp, Modifier.fillMaxWidth(), icon = Icons.Outlined.Chat)
    }
}

private fun appLabel(pkg: String) = when {
    pkg.contains("whatsapp") -> "WhatsApp"
    pkg.contains("sheets") -> "Google Sheets"
    pkg.contains("kriyanta") -> "Kriyanta"
    pkg == "chats" -> "Chats"; pkg == "catalog" -> "Catalogue"; pkg == "sheet" -> "Sheet"; pkg == "invoice" -> "Invoice"
    pkg == "camera" -> "Camera"; pkg == "calendar" -> "Calendar"
    else -> pkg.substringAfterLast('.')
}

// ───────────── Just tell me: voice teach ─────────────

@Composable
fun VoiceTeachScreen(vm: KriyantaViewModel, padding: PaddingValues, onLearning: () -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf("en-IN") }
    val voice = remember { VoiceInput(ctx) }
    DisposableEffect(Unit) { onDispose { voice.release() } }
    val vs by voice.state.collectAsStateWithLifecycle()
    var base by remember { mutableStateOf("") }
    LaunchedEffect(vs.live, vs.listening) {
        if (vs.listening || vs.transcript.isNotBlank()) text = listOf(base, vs.live).filter { it.isNotBlank() }.joinToString(", ")
    }
    LaunchedEffect(vs.error) { vs.error?.let { vm.say(it) } }
    fun startListening() { base = text; voice.clear(); voice.start(lang, continuous = true) }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startListening() else vm.say("Without the microphone you can still type the sentence")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("Say the task once.", sub = "Hindi, English or both.", pose = if (vs.listening) Pose.Thinking else Pose.Idea)
        Panel {
            Waveform(active = vs.listening, level = vs.level, modifier = Modifier.fillMaxWidth().height(56.dp))
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = {
                        when {
                            vs.listening -> voice.stop()
                            !voice.isAvailable -> vm.say("Speech input is not available on this phone. Type the sentence instead.")
                            Platform.micGranted(ctx) -> startListening()
                            else -> micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    shape = CircleShape, color = if (vs.listening) K.StopText else K.Royal, modifier = Modifier.size(84.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (vs.listening) Icons.Rounded.Stop else Icons.Outlined.Mic, if (vs.listening) "Stop listening" else "Speak", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when { vs.listening && vs.partial.isNotBlank() -> "Writing it down…"; vs.listening -> "Listening…"; else -> "Tap to speak" },
                style = MaterialTheme.typography.titleSmall, color = K.InkC, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf("en-IN" to "Hinglish", "hi-IN" to "Hindi").forEach { (code, label) ->
                    FilterChip(
                        selected = lang == code, onClick = { lang = code },
                        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(containerColor = K.Navy800, labelColor = K.InkC, selectedContainerColor = K.Royal, selectedLabelColor = Color.White),
                        border = null, modifier = Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp),
                    )
                }
            }
        }
        Text("What you said", style = MaterialTheme.typography.titleSmall, color = K.Ink2, modifier = Modifier.padding(top = 4.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it; base = it }, minLines = 3, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Jab bhi order aaye, price catalogue se lo, sheet mein daalo…", color = K.Ink2) },
            textStyle = MaterialTheme.typography.bodyLarge, shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = K.Royal, unfocusedBorderColor = K.Hairline, focusedContainerColor = K.CardWhite, unfocusedContainerColor = K.CardWhite,
                cursorColor = K.Royal, focusedTextColor = K.InkC, unfocusedTextColor = K.InkC,
            ),
        )
        TextButton(onClick = { text = SAMPLE_SENTENCE; base = text }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = K.Royal, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Use the sample sentence", color = K.Royal, style = MaterialTheme.typography.labelLarge)
        }
        PrimaryButton(
            "Teach Kriyanta", { voice.cancel(); vm.compileNarration(text.trim()); onLearning() },
            Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowForward, enabled = text.trim().length >= 8, big = true,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Shield, null, tint = K.Ink2, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Only the words are kept. Nothing is sent without your OK.", style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
    }
}

@Composable
private fun Waveform(active: Boolean, level: Float, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "wave")
    val p by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1400)), label = "p")
    Canvas(modifier) {
        val n = 34
        val gap = size.width / n
        val bw = gap * 0.55f
        for (i in 0 until n) {
            val base = 0.18f + 0.12f * abs(sin(i * 0.9f))
            val amp = if (active) (0.25f + (0.35f + 0.6f * level.coerceIn(0f, 1f)) * abs(sin(p + i * 0.45f)) * (1 - abs(i - n / 2f) / (n / 1.6f))).coerceIn(0.15f, 1f) else base
            val h = size.height * amp
            drawRoundRect(
                K.Royal.copy(alpha = if (active) 1f else 0.28f), Offset(i * gap + (gap - bw) / 2, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2),
            )
        }
    }
}

// ───────────── Watch a sample: animated replay ─────────────

private fun eventIcon(e: DemoEvent): ImageVector = when (e.type) {
    DemoEventType.READ_MESSAGE, DemoEventType.COMPOSE_MESSAGE -> Icons.Outlined.Chat
    DemoEventType.SELECT_TEXT -> Icons.Outlined.TouchApp
    DemoEventType.LOOKUP -> Icons.Outlined.Search
    DemoEventType.FILL_FIELD -> Icons.Outlined.Edit
    DemoEventType.COMPUTE -> Icons.Outlined.Calculate
    DemoEventType.CREATE_DOCUMENT -> Icons.Outlined.Description
    DemoEventType.CAPTURE_PHOTO -> Icons.Outlined.PhotoCamera
    DemoEventType.VOICE_NOTE -> Icons.Outlined.Mic
    DemoEventType.OPEN_APP -> if (e.app == "sheet") Icons.Outlined.TableChart else Icons.Outlined.Visibility
    else -> Icons.Outlined.Visibility
}

private fun eventLabel(e: DemoEvent): String = when (e.type) {
    DemoEventType.OPEN_APP -> "Opened ${appLabel(e.app)}"
    DemoEventType.READ_MESSAGE -> "Read the message"
    DemoEventType.SELECT_TEXT -> "Tapped"
    DemoEventType.LOOKUP -> "Looked up"
    DemoEventType.FILL_FIELD -> "Filled ${e.target?.substringAfterLast(':')?.substringAfterLast('.') ?: "a field"}"
    DemoEventType.COMPUTE -> "Calculated ${e.target?.substringAfterLast('.') ?: ""}".trim()
    DemoEventType.CREATE_DOCUMENT -> "Created"
    DemoEventType.COMPOSE_MESSAGE -> "Wrote the reply"
    DemoEventType.CAPTURE_PHOTO -> "Took a photo"
    DemoEventType.VOICE_NOTE -> "Said"
    DemoEventType.SCREEN_TEXT -> "Saw on screen"
}

private fun appTint(app: String): Pair<Color, Color> = when (app) {
    "chats", "sheet" -> K.Mint to K.GoText
    "catalog" -> K.Peach to K.StopText
    "invoice" -> K.Rose to K.StopText
    "calendar" -> K.Lilac to K.Royal
    else -> K.Navy800 to K.Ink2
}

@Composable
fun SampleReplayScreen(vm: KriyantaViewModel, scenario: ScenarioId, padding: PaddingValues, onLearning: () -> Unit) {
    val trace = remember(scenario) { Samples.traces[scenario] }
    if (trace == null) { Text("No sample for this task", color = K.InkC, modifier = Modifier.padding(padding).padding(20.dp)); return }
    var shown by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val total = trace.events.size
    LaunchedEffect(trace.id) {
        while (shown < total) { delay(if (shown == 0) 300 else 420); shown++ }
        delay(700)
        vm.compileTrace(trace)
        onLearning()
    }
    LaunchedEffect(shown) { if (shown > 3) list.animateScrollToItem(shown - 1) }

    // Header and progress stay pinned; only the event feed scrolls.
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding() + 8.dp)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            ScreenHeader(
                SCENARIOS[scenario]?.title?.replaceFirstChar { it.uppercase() } ?: "The sample",
                sub = "Recorded once by a shopkeeper. Kriyanta reads every step.", pose = Pose.Read, big = false,
            )
            Spacer(Modifier.height(14.dp))
            Panel(padding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Mic, null, tint = K.Royal, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("“${trace.narration}”", style = MaterialTheme.typography.bodyMedium, color = K.InkC)
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(K.Lilac)) {
                    Box(Modifier.fillMaxWidth(shown / total.toFloat()).height(6.dp).clip(RoundedCornerShape(3.dp)).background(K.Royal))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Step $shown of $total", style = MaterialTheme.typography.labelMedium, color = K.Ink2, modifier = Modifier.weight(1f))
                    TextButton(onClick = { shown = total }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Skip to learning", style = MaterialTheme.typography.labelLarge, color = K.Royal)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        LazyColumn(
            state = list, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(trace.events, key = { i, _ -> i }) { i, e ->
                AnimatedVisibility(i < shown, enter = fadeIn(tween(280)) + slideInVertically(tween(320)) { it / 3 }) {
                    val (tileBg, tileFg) = appTint(e.app)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (i == shown - 1) K.Lilac else K.CardWhite)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tileBg), contentAlignment = Alignment.Center) {
                            Icon(eventIcon(e), null, tint = tileFg, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(eventLabel(e), style = MaterialTheme.typography.labelMedium, color = K.Ink2)
                            val v = e.value
                            if (!v.isNullOrBlank()) Text(
                                v, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (e.type == DemoEventType.SELECT_TEXT) FontWeight.Bold else FontWeight.Normal),
                                color = if (e.type == DemoEventType.SELECT_TEXT) K.Royal else K.InkC, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(appLabel(e.app), style = MaterialTheme.typography.labelSmall, color = K.Ink2)
                    }
                }
            }
        }
    }
}
