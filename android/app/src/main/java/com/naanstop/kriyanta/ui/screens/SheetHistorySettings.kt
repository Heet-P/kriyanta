package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.BuildConfig
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.integrations.CsvExport
import com.naanstop.kriyanta.integrations.DebugTriggers
import com.naanstop.kriyanta.integrations.OrderInbox
import com.naanstop.kriyanta.sheets.GoogleSheetCard
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.SCENARIOS
import com.naanstop.kriyanta.ui.components.BoardHeader
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.rupee
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// ───────────── Sheet ─────────────

private val SHEET_HI = mapOf("Orders" to "ऑर्डर", "Expenses" to "ख़र्च", "Participants" to "प्रतिभागी")

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SheetScreen(vm: KriyantaViewModel, padding: PaddingValues) {
    val world by AppData.world.state.collectAsStateWithLifecycle()
    val names = world.sheets.keys.toList()
    var tab by rememberSaveable { mutableStateOf(0) }
    val sheet = names.getOrNull(tab)?.let { world.sheets[it] }
    val ctx = LocalContext.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoardHeader("शीट", "Your records", Modifier.padding(horizontal = 20.dp), sub = "Every row Kriyanta writes lands here first, then in your Google Sheet.")
        SecondaryScrollableTabRow(
            selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = K.OnNavy, edgePadding = 20.dp,
            indicator = { TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(tab), color = K.Yellow, height = 3.dp) },
            divider = {},
        ) {
            names.forEachIndexed { i, n ->
                Tab(selected = tab == i, onClick = { tab = i }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(SHEET_HI[n] ?: "", style = DevKicker.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize), color = if (tab == i) K.Yellow else K.Navy400)
                        Text("$n · ${world.sheets[n]?.rows?.size ?: 0}", style = MaterialTheme.typography.titleSmall, color = if (tab == i) K.OnNavy else K.Navy300)
                    }
                }
            }
        }
        if (sheet != null) {
            Box(Modifier.padding(horizontal = 16.dp)) { SheetTable(sheet) }
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LineButton("Export CSV", {
                    runCatching { CsvExport.export(ctx, sheet) }
                        .onSuccess { uri -> runCatching { ctx.startActivity(CsvExport.shareIntent(ctx, uri, "Share ${sheet.name}")) } }
                        .onFailure { vm.say("Could not export: ${it.message}") }
                }, Modifier.weight(1f), icon = Icons.Outlined.FileDownload)
            }
        }
        world.mirrorNote?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = K.Navy300, modifier = Modifier.padding(horizontal = 20.dp))
        }
        Box(Modifier.padding(horizontal = 16.dp)) { GoogleSheetCard(Modifier.fillMaxWidth()) }

        if (world.invoices.isNotEmpty()) {
            SectionLabel("Invoices", Modifier.padding(horizontal = 20.dp))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                world.invoices.sortedByDescending { it.createdAt }.forEach { inv ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.Navy850).border(1.dp, K.Navy750, RoundedCornerShape(14.dp))
                            .clickable(enabled = !inv.pdfPath.isNullOrBlank()) { inv.pdfPath?.let { if (!Platform.openPdf(ctx, it)) Platform.sharePdf(ctx, it) } }
                            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Description, null, tint = Color(0xFFE0798F))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(inv.invoiceNo, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
                            Text(inv.customer, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
                        }
                        Text(rupee(inv.total), style = MaterialTheme.typography.titleMedium, color = K.Yellow)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetTable(sheet: com.naanstop.kriyanta.core.Sheet) {
    val colW = sheet.columns.associateWith { c -> if (c in setOf("Qty", "ID")) 88.dp else if (c.contains("Email") || c == "Merchant" || c == "Customer") 168.dp else 120.dp }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.Card).horizontalScroll(rememberScrollState())) {
        Row(Modifier.background(Color(0xFF1F7A3F))) {
            Box(Modifier.width(40.dp).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Text("#", style = MonoSmall, color = Color.White) }
            sheet.columns.forEach { c ->
                Text(c, style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.width(colW.getValue(c)).padding(horizontal = 10.dp, vertical = 10.dp))
            }
        }
        if (sheet.rows.isEmpty()) {
            Text("No rows yet. The first order will appear here.", style = MaterialTheme.typography.bodyMedium, color = K.Text2, modifier = Modifier.padding(16.dp))
        }
        sheet.rows.forEachIndexed { i, row ->
            Row(Modifier.background(if (i % 2 == 0) K.Card else Color(0xFFF1F5F2))) {
                Box(Modifier.width(40.dp).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Text("${i + 1}", style = MonoSmall, color = K.Text2) }
                sheet.columns.forEach { c ->
                    val v = (row[c] as? JsonPrimitive)?.contentOrNull ?: ""
                    Text(
                        if ((c == "Total" || c == "Unit price" || c == "Amount") && v.toDoubleOrNull() != null) rupee(v.toDouble()) else v,
                        style = MaterialTheme.typography.bodyMedium, color = K.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(colW.getValue(c)).padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

// ───────────── History ─────────────

@Composable
fun HistoryScreen(padding: PaddingValues, onRun: (String) -> Unit) {
    val runs by AppData.runs.runs.collectAsStateWithLifecycle()
    val wfs by AppData.workflows.all.collectAsStateWithLifecycle()
    val names = wfs.associate { it.id to it.name }
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { BoardHeader("इतिहास", "History", sub = "Every run, with each step and its idempotency key. Nothing is ever written twice.") }
        item { Spacer(Modifier.height(4.dp)) }
        if (runs.isEmpty()) item { EmptyNote("No runs yet. Test a workflow, or send it an order on WhatsApp.") }
        items(runs, key = { it.id }) { r -> RunRow(r, names[r.workflowId]) { onRun(r.id) } }
    }
}

// ───────────── Settings & privacy ─────────────

@Composable
fun SettingsScreen(vm: KriyantaViewModel, padding: PaddingValues) {
    val s by AppData.settings.settings.collectAsStateWithLifecycle()
    val wfs by AppData.workflows.all.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var listening by remember { mutableStateOf(Platform.listenerGranted(ctx)) }
    var notify by remember { mutableStateOf(Platform.notificationsGranted(ctx)) }
    LifecycleResumeEffect(Unit) { listening = Platform.listenerGranted(ctx); notify = Platform.notificationsGranted(ctx); onPauseOrDispose { } }
    var confirm by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoardHeader("गोपनीयता", "Settings and privacy", sub = "Kriyanta works on this phone. Here is what it uses and keeps.")

        SectionLabel("How it runs")
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            ToggleRow(Icons.Outlined.Memory, "Offline compiler only", "Learn and run without the cloud model. The on-phone compiler does everything.", s.offline) { v ->
                AppData.settings.update { it.copy(offline = v) }
            }
            ToggleRow(Icons.Outlined.Notifications, "Auto on WhatsApp", "Run a workflow by itself when an order message arrives.", s.autoTrigger) { v ->
                AppData.settings.update { it.copy(autoTrigger = v, autoWorkflowId = it.autoWorkflowId ?: wfs.firstOrNull()?.id) }
            }
        }
        if (wfs.isNotEmpty()) {
            Text("Which workflow handles WhatsApp orders", style = MaterialTheme.typography.titleSmall, color = K.Navy200, modifier = Modifier.padding(top = 4.dp))
            Panel(padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                wfs.forEach { wf ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { AppData.settings.update { it.copy(autoWorkflowId = wf.id) } }
                            .heightIn(min = 52.dp).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(s.autoWorkflowId == wf.id, null, colors = RadioButtonDefaults.colors(selectedColor = K.Yellow, unselectedColor = K.Navy400))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(wf.name, style = MaterialTheme.typography.bodyLarge, color = K.OnNavy)
                            Text("${SCENARIOS[wf.scenario]?.title} · v${wf.version}", style = MaterialTheme.typography.bodySmall, color = K.Navy400)
                        }
                    }
                }
            }
        }

        SectionLabel("Permissions")
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            StatusRow(Icons.Outlined.Notifications, "WhatsApp order watcher", "Reads only WhatsApp notifications, only to spot orders.", listening) { Platform.openListenerSettings(ctx) }
            StatusRow(Icons.Outlined.Notifications, "Notifications", "“Ready to send” and questions appear on your lock screen.", notify) { Platform.openAppNotificationSettings(ctx) }
            StatusRow(Icons.Outlined.Mic, "Microphone", "Only while you teach by voice.", Platform.micGranted(ctx), null)
        }

        SectionLabel("Google Sheet")
        GoogleSheetCard(Modifier.fillMaxWidth())

        SectionLabel("Privacy")
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            InfoRow(Icons.Outlined.Folder, "What is stored", "Workflows, run history, sheet rows, invoices and drafts, in this app's private storage on the phone.")
            InfoRow(Icons.Outlined.Shield, "Screen recording", "Frames are read on the phone with ML Kit and never saved. Only the text reaches the compiler.")
            InfoRow(Icons.Outlined.Lock, "Approvals", "Anything that leaves the phone waits for your tap. WhatsApp opens with the message ready; you press send.")
            InfoRow(Icons.Outlined.CloudOff, "The cloud model", "Gemini sees the demonstration text and the shop's catalogue, never your contacts. Turn on offline mode to skip it.")
        }

        if (DebugTriggers.enabled) DebugPanel()

        LineButton("Reset demo shop", { confirm = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.RestartAlt, color = K.StopHi)
        Text("Kriyanta ${BuildConfig.VERSION_NAME} · AI ${BuildConfig.AI_ENDPOINT}", style = MonoSmall, color = K.Navy400)
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Reset the demo shop?") },
            text = { Text("This clears learned workflows, runs, invoices, drafts and sheet rows on this phone. Your Google Sheet is not touched.") },
            confirmButton = { TextButton({ vm.resetDemo(); confirm = false; vm.say("Demo shop reset") }) { Text("Reset", color = K.StopHi) } },
            dismissButton = { TextButton({ confirm = false }) { Text("Keep", color = K.Navy100) } },
            containerColor = K.Navy800, titleContentColor = K.OnNavy, textContentColor = K.Navy200,
        )
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.Yellow, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
        Spacer(Modifier.width(8.dp))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedThumbColor = K.Ink, checkedTrackColor = K.Yellow, uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Navy300))
    }
}

@Composable
private fun StatusRow(icon: ImageVector, title: String, body: String, ok: Boolean, onFix: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = K.Navy200, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
        if (ok) Text("On", style = MaterialTheme.typography.labelLarge, color = K.GoHi, modifier = Modifier.padding(horizontal = 12.dp))
        else if (onFix != null) TextButton(onFix) { Text("Turn on", color = K.Yellow) }
        else Text("Off", style = MaterialTheme.typography.labelLarge, color = K.Navy400, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = K.Navy200, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.OnNavy)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        }
    }
}

/** Debug builds only: post a fake WhatsApp order and watch what the order watcher decided. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DebugPanel() {
    val ctx = LocalContext.current
    val events by OrderInbox.events.collectAsStateWithLifecycle()
    SectionLabel("Demo tools (debug build)")
    Panel(padding = PaddingValues(14.dp)) {
        Text("Post a WhatsApp-style notification, exactly as a customer message would arrive.", style = MaterialTheme.typography.bodySmall, color = K.Navy300)
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DebugTriggers.samples.forEach { smp ->
                LineButton(smp.label, { DebugTriggers.simulate(ctx, smp) })
            }
        }
        if (events.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Watcher log", style = MaterialTheme.typography.titleSmall, color = K.Navy200)
            events.takeLast(8).reversed().forEach { e ->
                Text("${e.outcome} · ${e.sender}: ${e.text}", style = MonoSmall, color = K.Navy300, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

