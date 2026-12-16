package com.naanstop.kriyanta.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import com.naanstop.kriyanta.ui.Tone
import com.naanstop.kriyanta.ui.components.KMark
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.MarkedTitle
import com.naanstop.kriyanta.ui.components.Mascot
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.PrimaryButton
import com.naanstop.kriyanta.ui.components.RouteGraph
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.SignalChip
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.theme.K
import kotlinx.coroutines.launch

private data class Intro(val pose: Pose, val title: String, val body: String)

private val INTROS = listOf(
    Intro(Pose.Hero, "Do the task once.", "Handle one order while Kriyanta watches, or just say it."),
    Intro(Pose.Thinking, "It learns what changes.", "Names, items and prices come from each new message."),
    Intro(Pose.Approval, "It asks before it sends.", "The sheet and bill happen on their own. The reply waits for your tap."),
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
    Column(Modifier.fillMaxSize().cornerBlobs(tall = true).safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KMark(36.dp)
            Spacer(Modifier.width(10.dp))
            Text("Kriyanta", style = MaterialTheme.typography.titleLarge, color = K.InkC)
            Spacer(Modifier.weight(1f))
            TextButton(onNext, modifier = Modifier.heightIn(min = 48.dp)) { Text("Skip", style = MaterialTheme.typography.labelLarge, color = K.InkC) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
            val it = INTROS[i]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                Mascot(it.pose, 160.dp, Modifier.align(Alignment.End))
                Spacer(Modifier.height(12.dp))
                MarkedTitle(it.title, style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(16.dp))
                Text(it.body, style = MaterialTheme.typography.bodyLarge, color = K.Ink2)
                Spacer(Modifier.height(24.dp))
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    RouteGraph(demoRoute, reveal = when (i) { 0 -> 2; 1 -> 3; else -> null }, focus = if (i == 2) setOf("send") else null)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(INTROS.size) { i ->
                val w by animateDpAsState(if (pager.currentPage == i) 28.dp else 8.dp, label = "dot")
                val c by animateColorAsState(if (pager.currentPage == i) K.Royal else K.Navy600, label = "dotc")
                Box(Modifier.padding(end = 6.dp).size(w, 8.dp).clip(CircleShape).background(c))
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton(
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).cornerBlobs().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Three switches and you're set.", sub = "Each one says why. Change them any time in Settings.", pose = Pose.Clipboard)
        Spacer(Modifier.height(4.dp))
        PermStep(1, Icons.Outlined.Notifications, "Notifications",
            "Approve bills right from the notification, even when the app is closed.",
            notify, "Allow") {
            if (Build.VERSION.SDK_INT >= 33) notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else Platform.openAppNotificationSettings(ctx)
        }
        PermStep(2, Icons.Outlined.Chat, "WhatsApp order watcher",
            "Reads only WhatsApp notifications, only to spot orders. Switch on “Kriyanta order watcher”.",
            listen, "Open settings") { Platform.openListenerSettings(ctx) }
        PermStep(3, Icons.Outlined.Mic, "Microphone",
            "To teach by voice. Used only while you teach.",
            mic, "Allow") { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Icon(Icons.Outlined.TableChart, null, tint = K.Ink2, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("Optional: copy rows to a Google Sheet", style = MaterialTheme.typography.titleSmall, color = K.Ink2)
        }
        GoogleSheetCard(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        PrimaryButton(if (notify && listen && mic) "Start using Kriyanta" else "Continue", onDone, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowForward, big = true)
    }
}

@Composable
private fun PermStep(n: Int, icon: ImageVector, title: String, why: String, done: Boolean, action: String, onAsk: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (done) K.Mint else K.Lilac), contentAlignment = Alignment.Center) {
                if (done) Icon(Icons.Rounded.Check, null, tint = K.GoText, modifier = Modifier.size(20.dp))
                else Text("$n", style = MaterialTheme.typography.labelLarge, color = K.Royal)
            }
            Spacer(Modifier.width(12.dp))
            Icon(icon, null, tint = K.InkC, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = K.InkC, modifier = Modifier.weight(1f))
            if (done) SignalChip("On", Tone.Go)
        }
        Spacer(Modifier.height(8.dp))
        Text(why, style = MaterialTheme.typography.bodyMedium, color = K.Ink2)
        if (!done) {
            Spacer(Modifier.height(12.dp))
            LineButton(action, onAsk, Modifier.heightIn(min = 48.dp))
        }
    }
}
