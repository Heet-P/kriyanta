package com.naanstop.kriyanta.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.TriggerType
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.core.WorkflowTrigger
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.sheets.GoogleSheetCard
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.components.KMark
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.YellowButton
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import kotlinx.coroutines.launch

private data class Intro(val hi: String, val title: String, val body: String)

private val INTROS = listOf(
    Intro("एक बार सिखाओ", "Do it once.", "Handle one WhatsApp order while Kriyanta watches, or just say what you do. That is the whole setup."),
    Intro("समझ", "It learns what changes.", "Customer, item and quantity come from each new message. Prices come from your catalogue. Totals are calculated. Bills get the next number."),
    Intro("भरोसा", "It asks before anything leaves.", "Every new order becomes a sheet row and a PDF bill by itself. The WhatsApp reply waits for your one tap."),
)

private val demoRoute by lazy {
    fun s(id: String, a: String, t: String, d: List<String> = emptyList(), ap: Boolean = false) = Step(id, a, t, dependsOn = d, requiresApproval = ap)
    Workflow(
        "intro", "Process customer order", 1, ScenarioId.ORDERS, WorkflowTrigger(TriggerType.SHARED_MESSAGE, "WhatsApp order"),
        steps = listOf(
            s("extract", "ai.extract", "Read the order"),
            s("price", "catalog.lookup", "Look up the price", listOf("extract")),
            s("row", "sheet.append_row", "Add to Orders sheet", listOf("price")),
            s("bill", "invoice.generate", "Make the PDF bill", listOf("row")),
            s("send", "message.send", "Send confirmation", listOf("bill"), ap = true),
        ),
        createdAt = 0,
    )
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var stage by rememberSaveable { mutableStateOf(0) } // 0 = intro pager, 1 = permissions
    if (stage == 0) IntroPager { stage = 1 } else PermissionSteps(onDone)
}

@Composable
private fun IntroPager(onNext: () -> Unit) {
    val pager = rememberPagerState { INTROS.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KMark(34.dp)
            Spacer(Modifier.width(10.dp))
            Text("Kriyanta", style = MaterialTheme.typography.titleLarge, color = K.OnNavy)
            Spacer(Modifier.weight(1f))
            TextButton(onNext) { Text("Skip", color = K.Navy300) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
            val it = INTROS[i]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(K.Navy900).border(1.dp, K.Navy750, RoundedCornerShape(20.dp)).padding(14.dp)) {
                    RouteGraph(demoRoute, reveal = when (i) { 0 -> 2; 1 -> 3; else -> null }, focus = if (i == 2) setOf("send") else null)
                }
                Spacer(Modifier.height(28.dp))
                Text(it.hi, style = DevKicker.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize), color = K.Yellow)
                Spacer(Modifier.height(6.dp))
                Text(it.title, style = MaterialTheme.typography.displaySmall, color = K.OnNavy)
                Spacer(Modifier.height(12.dp))
                Text(it.body, style = MaterialTheme.typography.bodyLarge, color = K.Navy200)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(INTROS.size) { i ->
                val w by animateDpAsState(if (pager.currentPage == i) 28.dp else 8.dp, label = "dot")
                val c by animateColorAsState(if (pager.currentPage == i) K.Yellow else K.Navy600, label = "dotc")
                Box(Modifier.padding(end = 6.dp).size(w, 8.dp).clip(CircleShape).background(c))
            }
            Spacer(Modifier.weight(1f))
            YellowButton(
                if (pager.currentPage == INTROS.lastIndex) "Set up" else "Next",
                { if (pager.currentPage == INTROS.lastIndex) onNext() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
            )
        }
    }
}

@Composable
private fun PermissionSteps(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var notify by remember { mutableStateOf(Platform.notificationsGranted(ctx)) }
    var listen by remember { mutableStateOf(Platform.listenerGranted(ctx)) }
    var mic by remember { mutableStateOf(Platform.micGranted(ctx)) }
    LifecycleResumeEffect(Unit) {
        notify = Platform.notificationsGranted(ctx); listen = Platform.listenerGranted(ctx); mic = Platform.micGranted(ctx)
        onPauseOrDispose { }
    }
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it || Platform.notificationsGranted(ctx) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("अनुमति", style = DevKicker, color = K.Yellow)
        Text("Three switches, then you're ready", style = MaterialTheme.typography.headlineMedium, color = K.OnNavy)
        Text("Each one says why. You can change them later in Settings.", style = MaterialTheme.typography.bodyMedium, color = K.Navy300)
        Spacer(Modifier.height(4.dp))
        PermStep(1, Icons.Outlined.Notifications, "Notifications",
            "So “Ready: ₹1,497 · INV-0002” can pop up with Approve & send, even when Kriyanta is closed.",
            notify, "Allow") {
            if (Build.VERSION.SDK_INT >= 33) notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else Platform.openAppNotificationSettings(ctx)
        }
        PermStep(2, Icons.Outlined.Chat, "WhatsApp order watcher",
            "Android lists this as notification access. Kriyanta reads only WhatsApp notifications, only to spot orders, and keeps nothing else. Find “Kriyanta order watcher” and switch it on.",
            listen, "Open settings") { Platform.openListenerSettings(ctx) }
        PermStep(3, Icons.Outlined.Mic, "Microphone",
            "For “Bas bolo”: say the task instead of showing it. Used only while you teach.",
            mic, "Allow") { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Icon(Icons.Outlined.TableChart, null, tint = K.Navy300, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("Optional: copy every row to a Google Sheet", style = MaterialTheme.typography.titleSmall, color = K.Navy200)
        }
        GoogleSheetCard(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        YellowButton(if (notify && listen && mic) "Start using Kriyanta" else "Continue", onDone, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowForward, big = true)
    }
}

@Composable
private fun PermStep(n: Int, icon: ImageVector, title: String, why: String, done: Boolean, action: String, onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (done) K.Navy900 else K.Navy850)
            .border(1.dp, if (done) K.Go else K.Navy700, RoundedCornerShape(18.dp)).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(if (done) K.Go else K.Yellow), contentAlignment = Alignment.Center) {
                if (done) Icon(Icons.Rounded.Check, null, tint = K.OnNavy, modifier = Modifier.size(18.dp))
                else Text("$n", style = MaterialTheme.typography.labelLarge, color = K.Ink)
            }
            Spacer(Modifier.width(12.dp))
            Icon(icon, null, tint = K.Navy200, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = K.OnNavy, modifier = Modifier.weight(1f))
            if (done) Text("On", style = MaterialTheme.typography.labelLarge, color = K.GoHi)
        }
        Spacer(Modifier.height(8.dp))
        Text(why, style = MaterialTheme.typography.bodyMedium, color = K.Navy200)
        if (!done) {
            Spacer(Modifier.height(12.dp))
            LineButton(action, onAsk, Modifier.heightIn(min = 48.dp))
        }
    }
}
