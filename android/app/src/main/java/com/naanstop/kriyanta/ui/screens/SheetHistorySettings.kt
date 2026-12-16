package com.naanstop.kriyanta.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.naanstop.kriyanta.core.CatalogItem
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingBag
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.BuildConfig
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.integrations.BackgroundReliability
import com.naanstop.kriyanta.integrations.ChatMutes
import com.naanstop.kriyanta.integrations.CsvExport
import com.naanstop.kriyanta.integrations.DebugTriggers
import com.naanstop.kriyanta.integrations.OrderInbox
import com.naanstop.kriyanta.sheets.GoogleSheetCard
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.Platform
import com.naanstop.kriyanta.ui.SCENARIOS
import com.naanstop.kriyanta.ui.components.EmptyNote
import com.naanstop.kriyanta.ui.components.LineButton
import com.naanstop.kriyanta.ui.components.Panel
import com.naanstop.kriyanta.ui.components.Pose
import com.naanstop.kriyanta.ui.components.RunChip
import com.naanstop.kriyanta.ui.components.ScreenHeader
import com.naanstop.kriyanta.ui.components.SectionLabel
import com.naanstop.kriyanta.ui.components.cornerBlobs
import com.naanstop.kriyanta.ui.finished
import com.naanstop.kriyanta.ui.parseShared
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.data.Samples
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.naanstop.kriyanta.ui.rupee
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// ───────────── Sheet ─────────────

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SheetScreen(vm: KriyantaViewModel, padding: PaddingValues) {
    val world by AppData.world.state.collectAsStateWithLifecycle()
    val names = world.sheets.keys.toList()
    var tab by rememberSaveable { mutableStateOf(0) }
    val sheet = names.getOrNull(tab)?.let { world.sheets[it] }
    val ctx = LocalContext.current

    Column(
        Modifier.fillMaxSize().cornerBlobs().verticalScroll(rememberScrollState())
            .padding(top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Your records", Modifier.padding(horizontal = 20.dp), sub = "Every row lands here first, then in your Google Sheet.", pose = Pose.Clipboard)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            names.forEachIndexed { i, n -> FilterPill("$n · ${world.sheets[n]?.rows?.size ?: 0}", tab == i) { tab = i } }
        }
        if (sheet != null) {
            Box(Modifier.padding(horizontal = 20.dp)) { SheetTable(sheet) }
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LineButton("Export CSV", {
                    runCatching { CsvExport.export(ctx, sheet) }
                        .onSuccess { uri -> runCatching { ctx.startActivity(CsvExport.shareIntent(ctx, uri, "Share ${sheet.name}")) } }
                        .onFailure { vm.say("Could not export: ${it.message}") }
                }, Modifier.weight(1f), icon = Icons.Outlined.FileDownload)
            }
        }
        world.mirrorNote?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = K.Ink2, modifier = Modifier.padding(horizontal = 20.dp))
        }
        Box(Modifier.padding(horizontal = 20.dp)) { GoogleSheetCard(Modifier.fillMaxWidth()) }

        SectionLabel("Stock", Modifier.padding(horizontal = 20.dp), icon = Icons.Outlined.Inventory2)
        Text(
            "Orders are checked against these counts before anything is confirmed, and sold items come off once the confirmation goes out.",
            style = MaterialTheme.typography.bodySmall, color = K.Ink2, modifier = Modifier.padding(horizontal = 20.dp),
        )
        StockPanel(world.catalog, Modifier.padding(horizontal = 20.dp))

        if (world.invoices.isNotEmpty()) {
            SectionLabel("Invoices", Modifier.padding(horizontal = 20.dp))
            Panel(Modifier.padding(horizontal = 20.dp), padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                world.invoices.sortedByDescending { it.createdAt }.forEachIndexed { i, inv ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = K.Hairline)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !inv.pdfPath.isNullOrBlank()) { inv.pdfPath?.let { if (!Platform.openPdf(ctx, it)) Platform.sharePdf(ctx, it) } }
                            .heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconTile(Icons.Outlined.Description, K.Rose, K.StopText)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(inv.invoiceNo, style = MaterialTheme.typography.titleSmall, color = K.InkC)
                            Text(inv.customer, style = MaterialTheme.typography.bodySmall, color = K.Ink2)
                        }
                        Text(rupee(inv.total), style = MaterialTheme.typography.titleMedium, color = K.InkC)
                    }
                }
            }
        }
    }
}

/** One row per catalogue item: − / + for a sale or a return, tap the number to type a new count after restocking. */
@Composable
private fun StockPanel(items: List<CatalogItem>, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf<CatalogItem?>(null) }
    Panel(modifier, padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        items.forEachIndexed { i, item ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = K.Hairline)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = K.InkC)
                    Text(rupee(item.unitPrice), style = MaterialTheme.typography.bodySmall, color = K.Ink2)
                }
                val n = item.stock
                if (n == null) {
                    Text("Not counted", style = MaterialTheme.typography.bodySmall, color = K.Ink2, modifier = Modifier.padding(end = 8.dp))
                } else {
                    if (n <= 2) StockTag(if (n == 0) "Out" else "Low", if (n == 0) K.Rose else K.Butter, if (n == 0) K.StopText else K.WaitText)
                    IconButton({ AppData.world.setStock(item.sku, n - 1) }, enabled = n > 0) {
                        Icon(Icons.Outlined.Remove, "One fewer ${item.name}", tint = if (n > 0) K.InkC else K.Hairline)
                    }
                    Text(
                        "$n", style = MaterialTheme.typography.titleMedium, color = K.InkC, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClickLabel = "Type a new count") { editing = item }
                            .padding(vertical = 10.dp)
                            .semantics { contentDescription = "${item.name}: $n in stock" },
                    )
                    IconButton({ AppData.world.setStock(item.sku, n + 1) }) {
                        Icon(Icons.Outlined.Add, "One more ${item.name}", tint = K.InkC)
                    }
                }
            }
        }
    }
    editing?.let { item -> StockDialog(item, onDismiss = { editing = null }) { AppData.world.setStock(item.sku, it); editing = null } }
}

@Composable
private fun StockTag(text: String, bg: Color, fg: Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = fg,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun StockDialog(item: CatalogItem, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf(item.stock?.toString().orEmpty()) }
    val count = text.trim().toIntOrNull()?.takeIf { it >= 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${item.name} in stock") },
        text = {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(6) }, singleLine = true, label = { Text("Count") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton({ count?.let(onSave) }, enabled = count != null) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SheetTable(sheet: com.naanstop.kriyanta.core.Sheet) {
    val colW = sheet.columns.associateWith { c -> if (c in setOf("Qty", "ID")) 88.dp else if (c.contains("Email") || c == "Merchant" || c == "Customer") 168.dp else 120.dp }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(K.CardWhite).border(1.dp, K.Hairline, RoundedCornerShape(18.dp)).horizontalScroll(rememberScrollState())) {
        Row(Modifier.background(K.Midnight)) {
            Box(Modifier.width(40.dp).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Text("#", style = MonoSmall, color = Color.White) }
            sheet.columns.forEach { c ->
                Text(c, style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.width(colW.getValue(c)).padding(horizontal = 10.dp, vertical = 10.dp))
            }
        }
        if (sheet.rows.isEmpty()) {
            Text("No rows yet. The first order will appear here.", style = MaterialTheme.typography.bodyMedium, color = K.Ink2, modifier = Modifier.padding(16.dp))
        }
        sheet.rows.forEachIndexed { i, row ->
            Row(Modifier.background(if (i % 2 == 0) K.CardWhite else K.Cream)) {
                Box(Modifier.width(40.dp).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Text("${i + 1}", style = MonoSmall, color = K.Ink2) }
                sheet.columns.forEach { c ->
                    val v = (row[c] as? JsonPrimitive)?.contentOrNull ?: ""
                    Text(
                        if ((c == "Total" || c == "Unit price" || c == "Amount") && v.toDoubleOrNull() != null) rupee(v.toDouble()) else v,
                        style = MaterialTheme.typography.bodyMedium, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(colW.getValue(c)).padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

// ───────────── History ─────────────

private enum class RunFilter(val label: String, val test: (Run) -> Boolean) {
    All("All", { true }),
    Done("Successful", { it.state == RunState.COMPLETED }),
    Live("In progress", { !it.state.finished }),
    Failed("Failed", { it.state == RunState.FAILED }),
}

@Composable
fun HistoryScreen(padding: PaddingValues, onRun: (String) -> Unit) {
    val runs by AppData.runs.runs.collectAsStateWithLifecycle()
    val wfs by AppData.workflows.all.collectAsStateWithLifecycle()
    val byId = wfs.associateBy { it.id }
    var filter by rememberSaveable { mutableStateOf(RunFilter.All) }
    val shown = runs.filter(filter.test)
    LazyColumn(
        Modifier.fillMaxSize().cornerBlobs(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("History", sub = "All your runs and results in one place.", pose = Pose.History) }
        item {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Completed", runs.count { it.state == RunState.COMPLETED }, Icons.Outlined.CheckCircle, K.Mint, K.GoText, Modifier.weight(1f))
                StatTile("In progress", runs.count { !it.state.finished }, Icons.Outlined.HourglassTop, K.Butter, K.WaitText, Modifier.weight(1f))
                StatTile("Failed", runs.count { it.state == RunState.FAILED }, Icons.Outlined.ErrorOutline, K.Rose, K.StopText, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RunFilter.entries.forEach { f -> FilterPill(f.label, filter == f) { filter = f } }
            }
        }
        if (runs.isEmpty()) item { EmptyNote("No runs yet. Test a workflow, or send it an order on WhatsApp.") }
        else if (shown.isEmpty()) item { EmptyNote("Nothing here yet.", pose = Pose.Idle) }
        items(shown, key = { it.id }) { r ->
            val wf = byId[r.workflowId]
            HistoryRow(r, wf?.name, wf?.scenario) { onRun(r.id) }
        }
    }
}

@Composable
private fun StatTile(label: String, count: Int, icon: ImageVector, bg: Color, fg: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(bg).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label: $count" },
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Text("$count", style = MaterialTheme.typography.headlineMedium, color = K.InkC)
        Text(label, style = MaterialTheme.typography.labelMedium, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A filter or tab pill: the selected one is the royal pill. */
@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(50),
        color = if (selected) K.Royal else K.CardWhite,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, K.Hairline),
        modifier = Modifier.heightIn(min = 48.dp).semantics { this.selected = selected },
    ) {
        Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else K.InkC, modifier = Modifier.padding(vertical = 14.dp))
        }
    }
}

@Composable
private fun IconTile(icon: ImageVector, bg: Color, fg: Color) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
    }
}

private val WHEN = SimpleDateFormat("d MMM, h:mm a", Locale("en", "IN"))

@Composable
private fun HistoryRow(r: Run, wfName: String?, scenario: ScenarioId?, onClick: () -> Unit) {
    val (bg, fg) = when {
        r.state == RunState.COMPLETED -> K.Mint to K.GoText
        r.state == RunState.FAILED -> K.Rose to K.StopText
        !r.state.finished -> K.Butter to K.WaitText
        else -> K.Navy800 to K.Ink2
    }
    val icon = when (scenario) {
        ScenarioId.EXPENSES -> Icons.Outlined.ReceiptLong
        ScenarioId.EVENTS -> Icons.Outlined.Event
        else -> Icons.Outlined.ShoppingBag
    }
    val (sender, text) = parseShared(r.trigger.payload)
    val who = sender ?: if (Samples.isImagePayload(text)) "Receipt photo" else null
    Surface(
        onClick = onClick, shape = RoundedCornerShape(20.dp), color = K.CardWhite,
        border = androidx.compose.foundation.BorderStroke(1.dp, K.Hairline), modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 72.dp).padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, bg, fg)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(wfName ?: "Removed workflow", style = MaterialTheme.typography.titleSmall, color = K.InkC, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = K.Ink2, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        listOfNotNull(WHEN.format(Date(r.startedAt)), who).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                RunChip(r.state)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.Ink2)
        }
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
        Modifier.fillMaxSize().cornerBlobs().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader("Settings", sub = "Everything runs on this phone. Here is what it uses and keeps.", pose = Pose.Help)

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
            Text("Which workflow handles WhatsApp orders", style = MaterialTheme.typography.titleSmall, color = K.InkC, modifier = Modifier.padding(top = 4.dp))
            Panel(padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                wfs.forEach { wf ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { AppData.settings.update { it.copy(autoWorkflowId = wf.id) } }
                            .heightIn(min = 52.dp).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(s.autoWorkflowId == wf.id, null, colors = RadioButtonDefaults.colors(selectedColor = K.Royal, unselectedColor = K.Ink3))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(wf.name, style = MaterialTheme.typography.bodyLarge, color = K.InkC)
                            Text("${SCENARIOS[wf.scenario]?.title} · v${wf.version}", style = MaterialTheme.typography.bodySmall, color = K.Ink2)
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

        SectionLabel("When the app is closed")
        BackgroundCard()

        SectionLabel("Google Sheet")
        GoogleSheetCard(Modifier.fillMaxWidth())

        SectionLabel("Privacy")
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            InfoRow(Icons.Outlined.Folder, "What is stored", "Workflows, run history, sheet rows, invoices and drafts, in this app's private storage on the phone.")
            InfoRow(Icons.Outlined.Shield, "Screen recording", "Frames are read on the phone with ML Kit and never saved. Only the text reaches the compiler.")
            InfoRow(Icons.Outlined.Lock, "Approvals", "Anything that leaves the phone waits for your tap. Approve and the confirmation goes out as a WhatsApp reply. The PDF is one tap after.")
            InfoRow(Icons.Outlined.CloudOff, "The cloud model", "Gemini sees the demonstration text and the shop's catalogue, never your contacts. Turn on offline mode to skip it.")
        }

        if (DebugTriggers.enabled) DebugPanel()

        LineButton("Reset demo shop", { confirm = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.RestartAlt, color = K.StopText)
        Text("Kriyanta ${BuildConfig.VERSION_NAME} · AI ${BuildConfig.AI_ENDPOINT}", style = MonoSmall, color = K.Ink2)
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Reset the demo shop?") },
            text = { Text("This clears learned workflows, runs, invoices, drafts and sheet rows on this phone. Your Google Sheet is not touched.") },
            confirmButton = { TextButton({ vm.resetDemo(); confirm = false; vm.say("Demo shop reset") }) { Text("Reset", color = K.StopText) } },
            dismissButton = { TextButton({ confirm = false }) { Text("Keep", color = K.Royal) } },
            containerColor = K.CardWhite, titleContentColor = K.InkC, textContentColor = K.Ink2,
        )
    }
}

/** Integrations agent: what keeps the WhatsApp watcher alive while Kriyanta is closed. */
@Composable
private fun BackgroundCard() {
    val ctx = LocalContext.current
    var watcher by remember { mutableStateOf(BackgroundReliability.watcherRunning(ctx)) }
    var battery by remember { mutableStateOf(BackgroundReliability.batteryUnrestricted(ctx)) }
    LifecycleResumeEffect(Unit) { watcher = BackgroundReliability.watcherRunning(ctx); battery = BackgroundReliability.batteryUnrestricted(ctx); onPauseOrDispose { } }
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        StatusRow(Icons.Outlined.Notifications, "Order watcher running", "Android keeps it on even when Kriyanta is closed.", watcher) { Platform.openListenerSettings(ctx) }
        StatusRow(Icons.Outlined.Shield, "Battery: unrestricted", "So the phone does not stop the watcher to save power.", battery) { BackgroundReliability.openBatterySettings(ctx) }
        Text("On iQOO, Vivo or Xiaomi phones, also allow Autostart and background activity for Kriyanta.",
            style = MaterialTheme.typography.bodySmall, color = K.Ink2, modifier = Modifier.padding(top = 4.dp))
        TextButton({ BackgroundReliability.openAutostartSettings(ctx) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open Autostart settings", color = K.Royal) }
    }
    val muted by ChatMutes.muted.collectAsStateWithLifecycle()
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        InfoRow(Icons.Outlined.Notifications, "Muted chats", if (muted.isEmpty()) "None. Use “Ignore chat” on a notification to stop Kriyanta watching a chat." else "Kriyanta never starts a run for these chats.")
        muted.forEach { m ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.label, style = MaterialTheme.typography.bodyLarge, color = K.InkC, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton({ ChatMutes.unmute(m.key) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Unmute", color = K.Royal) }
            }
        }
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SmallTile(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.InkC)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
        Spacer(Modifier.width(8.dp))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = K.Royal, uncheckedTrackColor = K.Navy800, uncheckedBorderColor = K.Navy600, uncheckedThumbColor = K.Ink3))
    }
}

@Composable
private fun StatusRow(icon: ImageVector, title: String, body: String, ok: Boolean, onFix: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SmallTile(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.InkC)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
        if (ok) Text("On", style = MaterialTheme.typography.labelMedium, color = K.GoText,
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(K.Mint).padding(horizontal = 12.dp, vertical = 5.dp))
        else if (onFix != null) TextButton(onFix, modifier = Modifier.heightIn(min = 48.dp)) { Text("Turn on", color = K.Royal) }
        else Text("Off", style = MaterialTheme.typography.labelMedium, color = K.Ink2,
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(K.Navy800).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        SmallTile(icon)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = K.InkC)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        }
    }
}

@Composable
private fun SmallTile(icon: ImageVector) {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(K.Lilac), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = K.Royal, modifier = Modifier.size(20.dp))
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
        Text("Post a WhatsApp-style notification, exactly as a customer message would arrive.", style = MaterialTheme.typography.bodySmall, color = K.Ink2)
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DebugTriggers.samples.forEach { smp ->
                LineButton(smp.label, { DebugTriggers.simulate(ctx, smp) })
            }
        }
        if (events.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Watcher log", style = MaterialTheme.typography.titleSmall, color = K.InkC)
            events.takeLast(8).reversed().forEach { e ->
                Text("${e.outcome} · ${e.sender}: ${e.text}", style = MonoSmall, color = K.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

