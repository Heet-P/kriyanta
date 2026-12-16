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
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenshotMonitor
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.naanstop.kriyanta.ui.components.BoardHeader
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.YellowButton
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    val scope = rememberCoroutineScope()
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
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoardHeader("सिखाएँ", "Teach it once", sub = "Show Kriyanta the task one time. It learns which values change and does the rest on every new order.")

        if (rec.recording) {
            RecordingPanel(
                frames = rec.frames, app = rec.lastApp, startedAt = rec.startedAt ?: System.currentTimeMillis(),
                onOpenWhatsApp = { if (!Platform.openWhatsApp(ctx)) vm.say("WhatsApp is not installed on this phone") },
                onStop = { vm.finishRecording(onLearning) },
            )
            return@Column
        }

        Text("What should it learn?", style = MaterialTheme.typography.titleSmall, color = K.Navy200)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScenarioId.entries.forEach { id ->
                val m = SCENARIOS.getValue(id)
                FilterChip(
                    selected = scenario == id, onClick = { scenario = id },
                    label = { Text(m.title.substringBefore(' ').replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge) },
                    leadingIcon = { Text(m.hi, style = DevKicker.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = K.Navy850, labelColor = K.Navy200, iconColor = K.Navy300,
                        selectedContainerColor = K.Yellow, selectedLabelColor = K.Ink, selectedLeadingIconColor = K.Ink,
                    ),
                    border = FilterChipDefaults.filterChipBorder(enabled = true, selected = scenario == id, borderColor = K.Navy700, selectedBorderColor = K.Yellow),
                    modifier = Modifier.heightIn(min = 44.dp),
                )
            }
        }
        Text(SCENARIOS.getValue(scenario).blurb, style = MaterialTheme.typography.bodyMedium, color = K.Navy300)

        MethodCard(
            hi = "कर के दिखाओ", title = "Do it in your apps",
            body = "Kriyanta watches your screen while you handle one order in WhatsApp and your sheet. Then you stop, and it shows what it learned.",
            icon = Icons.Rounded.ScreenshotMonitor, primary = true,
            onClick = { runCatching { consent.launch(AppGraph.screenTeach.consentIntent()) }.onFailure { vm.say("Screen recording is not available on this phone") } },
        )
        MethodCard(
            hi = "बस बोलो", title = "Just tell me",
            body = "Say the task in one sentence, Hindi or English. “Jab bhi order aaye, sheet mein daalo, bill banao…”",
            icon = Icons.Rounded.Mic, onClick = onVoice,
        )
        MethodCard(
            hi = "देखो", title = "Watch a sample",
            body = "Replay a recorded demonstration (${SCENARIOS.getValue(scenario).title}), then learn from it.",
            icon = Icons.Rounded.PlayArrow, onClick = { onSample(scenario) },
        )
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Shield, null, tint = K.Navy300, modifier = Modifier.size(16.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Screen frames stay on this phone and are read on-device. Only the text goes to the compiler. Nothing is sent to a customer until you approve it.",
                style = MaterialTheme.typography.bodySmall, color = K.Navy300,
            )
        }
    }
}

@Composable
private fun MethodCard(hi: String, title: String, body: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (primary) K.Yellow else K.Navy850)
            .border(1.dp, if (primary) K.Yellow else K.Navy750, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(if (primary) K.Ink else K.Navy700),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = K.Yellow, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(hi, style = DevKicker, color = if (primary) K.Ink.copy(alpha = 0.7f) else K.Yellow)
            Text(title, style = MaterialTheme.typography.titleLarge, color = if (primary) K.Ink else K.OnNavy)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = if (primary) K.Ink.copy(alpha = 0.78f) else K.Navy300)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = if (primary) K.Ink else K.Navy300)
    }
}

@Composable
private fun RecordingPanel(frames: Int, app: String?, startedAt: Long, onOpenWhatsApp: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val secs = ((now - startedAt) / 1000).coerceAtLeast(0)
    val pulse = rememberInfiniteTransition(label = "rec")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "recA")
    Panel(color = Color(0xFF2A0F12), border = K.Stop) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FiberManualRecord, null, tint = K.StopHi.copy(alpha = a), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Recording", style = MaterialTheme.typography.titleLarge, color = K.OnNavy, modifier = Modifier.weight(1f))
            Text("%02d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.titleLarge, color = K.StopHi)
        }
        Spacer(Modifier.height(10.dp))
        Text("$frames screens read" + (app?.let { " · now in ${appLabel(it)}" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
        Spacer(Modifier.height(14.dp))
        listOf(
            "Open the customer's chat and read the order.",
            "Fill the sheet and make the bill as you always do.",
            "Say what you are doing, if you like. Then come back and stop.",
        ).forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = K.Ink, textAlign = TextAlign.Center,
                    modifier = Modifier.size(24.dp).clip(CircleShape).background(K.Yellow).padding(top = 2.dp))
                Spacer(Modifier.width(10.dp))
                Text(s, style = MaterialTheme.typography.bodyMedium, color = K.OnNavy)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LineButton("Open WhatsApp", onOpenWhatsApp, Modifier.weight(1f), icon = Icons.Outlined.Chat)
            YellowButton("Stop and learn", onStop, Modifier.weight(1f), icon = Icons.Rounded.Stop)
        }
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

// ───────────── Bas bolo: voice teach ─────────────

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
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoardHeader("बस बोलो", "Say the task once.", sub = "No tapping through apps. Hindi, English or both.")
        Panel(color = K.Navy850) {
            Waveform(active = vs.listening, level = vs.level, modifier = Modifier.fillMaxWidth().height(56.dp))
            Spacer(Modifier.height(14.dp))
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
                    shape = CircleShape, color = if (vs.listening) K.StopHi else K.Yellow, modifier = Modifier.size(84.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (vs.listening) Icons.Rounded.Stop else Icons.Outlined.Mic, if (vs.listening) "Stop listening" else "Speak", tint = K.Ink, modifier = Modifier.size(36.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when { vs.listening && vs.partial.isNotBlank() -> "Writing it down…"; vs.listening -> "Listening…"; else -> "Tap to speak" },
                style = MaterialTheme.typography.titleSmall, color = K.OnNavy, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf("en-IN" to "Hinglish", "hi-IN" to "हिन्दी").forEach { (code, label) ->
                    FilterChip(
                        selected = lang == code, onClick = { lang = code },
                        label = { Text("$label  ", style = MaterialTheme.typography.labelLarge); Text(code, style = MonoSmall) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = K.Navy800, labelColor = K.Navy200, selectedContainerColor = K.Yellow, selectedLabelColor = K.Ink),
                        border = null, modifier = Modifier.padding(horizontal = 4.dp).heightIn(min = 44.dp),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Keyboard, null, tint = K.Navy300, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("What you said", style = MaterialTheme.typography.titleSmall, color = K.Navy200)
            Spacer(Modifier.width(6.dp))
            Text("(you can type or edit)", style = MaterialTheme.typography.bodySmall, color = K.Navy400)
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it; base = it }, minLines = 3, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Jab bhi order aaye, price catalogue se lo, sheet mein daalo…", color = K.Navy400) },
            textStyle = MaterialTheme.typography.bodyLarge, shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = K.Yellow, unfocusedBorderColor = K.Navy700, focusedContainerColor = K.Navy900, unfocusedContainerColor = K.Navy900,
                cursorColor = K.Yellow, focusedTextColor = K.OnNavy, unfocusedTextColor = K.OnNavy,
            ),
        )
        TextButton(onClick = { text = SAMPLE_SENTENCE; base = text }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = K.Yellow, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Use the sample sentence", color = K.Yellow, style = MaterialTheme.typography.labelLarge)
        }
        YellowButton(
            "Teach Kriyanta", { voice.cancel(); vm.compileNarration(text.trim()); onLearning() },
            Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowForward, enabled = text.trim().length >= 8, big = true,
        )
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Shield, null, tint = K.Navy300, modifier = Modifier.size(16.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text("Speech becomes text on your phone's speech service. Kriyanta keeps only the words, and asks before anything is sent.",
                style = MaterialTheme.typography.bodySmall, color = K.Navy300)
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
                K.Yellow.copy(alpha = if (active) 1f else 0.55f), Offset(i * gap + (gap - bw) / 2, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2),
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

private fun appTint(app: String) = when (app) {
    "chats" -> Color(0xFF0B7A5E); "catalog" -> Color(0xFFC8561B); "sheet" -> Color(0xFF1F7A3F)
    "invoice" -> Color(0xFF9E2A45); "camera" -> Color(0xFF2E3440); "calendar" -> Color(0xFF3653C4)
    else -> K.Navy600
}

@Composable
fun SampleReplayScreen(vm: KriyantaViewModel, scenario: ScenarioId, padding: PaddingValues, onLearning: () -> Unit) {
    val trace = remember(scenario) { Samples.traces[scenario] }
    if (trace == null) { Text("No sample for this task", color = K.OnNavy, modifier = Modifier.padding(padding).padding(20.dp)); return }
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
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding() + 12.dp)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            BoardHeader("देखो", "Watching: ${SCENARIOS[scenario]?.title}", sub = "A shopkeeper did this once. Kriyanta reads every tap.")
            Spacer(Modifier.height(12.dp))
            Panel(color = K.Navy800, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Mic, null, tint = K.Yellow, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("“${trace.narration}”", style = MaterialTheme.typography.bodyMedium, color = K.OnNavy)
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(K.Navy700)) {
                    Box(Modifier.fillMaxWidth(shown / total.toFloat()).height(6.dp).clip(RoundedCornerShape(3.dp)).background(K.Yellow))
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    Text("Step $shown of $total", style = MaterialTheme.typography.labelMedium, color = K.Navy300, modifier = Modifier.weight(1f))
                    Text(
                        "Skip to learning", style = MaterialTheme.typography.labelLarge, color = K.Yellow,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { shown = total }.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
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
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (i == shown - 1) K.Navy750 else K.Navy850)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(appTint(e.app)), contentAlignment = Alignment.Center) {
                        Icon(eventIcon(e), null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(eventLabel(e), style = MaterialTheme.typography.labelMedium, color = K.Navy300)
                        val v = e.value
                        if (!v.isNullOrBlank()) Text(
                            v, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (e.type == DemoEventType.SELECT_TEXT) FontWeight.Bold else FontWeight.Normal),
                            color = if (e.type == DemoEventType.SELECT_TEXT) K.Yellow else K.OnNavy, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(appLabel(e.app), style = MonoSmall, color = K.Navy400)
                }
            }
        }
    }
    }
}
