package com.naanstop.kriyanta.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.ui.screens.HistoryScreen
import com.naanstop.kriyanta.ui.screens.HomeScreen
import com.naanstop.kriyanta.ui.screens.OnboardingScreen
import com.naanstop.kriyanta.ui.screens.RunScreen
import com.naanstop.kriyanta.ui.screens.SampleReplayScreen
import com.naanstop.kriyanta.ui.screens.SettingsScreen
import com.naanstop.kriyanta.ui.screens.SheetScreen
import com.naanstop.kriyanta.ui.screens.TeachScreen
import com.naanstop.kriyanta.ui.screens.UnderstandScreen
import com.naanstop.kriyanta.ui.screens.VoiceTeachScreen
import com.naanstop.kriyanta.ui.screens.WorkflowScreen
import com.naanstop.kriyanta.ui.theme.K

private data class Tab(val route: String, val label: String, val hi: String, val icon: ImageVector, val on: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", "घर", Icons.Outlined.Home, Icons.Rounded.Home),
    Tab("teach", "Teach", "सिखाएँ", Icons.Outlined.PanTool, Icons.Rounded.PanTool),
    Tab("sheet", "Sheet", "शीट", Icons.Outlined.TableChart, Icons.Rounded.TableChart),
    Tab("history", "History", "इतिहास", Icons.Outlined.History, Icons.Rounded.History),
)

private val TITLES = mapOf(
    "settings" to "Settings", "teach/voice" to "Teach by voice", "teach/sample/{scenario}" to "Sample demonstration",
    "understand" to "Understand", "workflow/{id}" to "Workflow", "run/{runId}" to "Run",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KriyantaRoot(vm: KriyantaViewModel) {
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val onboarded by AppData.prefs.onboarded.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val topLevel = route in TABS.map { it.route }

    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    // A run to open from a notification / deep link.
    val openRun by vm.openRun.collectAsStateWithLifecycle()
    LaunchedEffect(openRun, onboarded) {
        val id = openRun ?: return@LaunchedEffect
        if (!onboarded) { AppData.prefs.setOnboarded(true); return@LaunchedEffect } // re-runs once the NavHost exists
        nav.navigate("run/$id") { launchSingleTop = true }
        vm.openRun.value = null
    }
    val openTeach by vm.openTeach.collectAsStateWithLifecycle()
    LaunchedEffect(openTeach, onboarded) {
        if (!openTeach || !onboarded) return@LaunchedEffect
        nav.navigate("teach") { launchSingleTop = true; popUpTo("home") }
        vm.openTeach.value = false
    }

    // Recording stopped from the notification: finish the session and show what was learned.
    val rec by AppGraph.screenTeach.state.collectAsStateWithLifecycle()
    val wasRecording = remember { booleanArrayOf(false) }
    LaunchedEffect(rec.recording) {
        if (wasRecording[0] && !rec.recording) vm.finishRecording { nav.navigate("understand") { launchSingleTop = true } }
        wasRecording[0] = rec.recording
    }

    Scaffold(
        containerColor = K.Navy950,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = {
            SnackbarHost(snack) { Snackbar(it, containerColor = K.Navy100, contentColor = K.Navy950, actionColor = K.Navy700, shape = RoundedCornerShape(12.dp)) }
        },
        topBar = {
            if (onboarded && !topLevel && route != null) {
                TopAppBar(
                    title = { Text(TITLES[route] ?: "", style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = K.Navy950, titleContentColor = K.Navy200, navigationIconContentColor = K.OnNavy),
                )
            }
        },
        bottomBar = {
            if (onboarded && topLevel) {
                PillBar(route) { t -> nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } }
            }
        },
    ) { inner ->
        if (!onboarded) {
            OnboardingScreen { AppData.prefs.setOnboarded(true) }
            return@Scaffold
        }
        val pad = PaddingValues(
            top = if (topLevel) inner.calculateTopPadding() + statusBarTop() else inner.calculateTopPadding(),
            bottom = if (topLevel) inner.calculateBottomPadding() else inner.calculateBottomPadding() + navBarBottom(),
        )
        NavHost(
            nav, startDestination = "home", modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 10 } },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(240)) { it / 10 } },
        ) {
            composable("home") {
                HomeScreen(vm, pad, onTeach = { nav.navigate("teach") { popUpTo("home"); launchSingleTop = true } },
                    onWorkflow = { nav.navigate("workflow/$it") }, onRun = { nav.navigate("run/$it") }, onSettings = { nav.navigate("settings") })
            }
            composable("teach") {
                TeachScreen(vm, pad, onVoice = { nav.navigate("teach/voice") }, onSample = { nav.navigate("teach/sample/${it.name}") },
                    onLearning = { nav.navigate("understand") })
            }
            composable("teach/voice") { VoiceTeachScreen(vm, pad) { nav.navigate("understand") { popUpTo("teach") } } }
            composable("teach/sample/{scenario}", listOf(navArgument("scenario") { type = NavType.StringType })) { e ->
                val sc = runCatching { ScenarioId.valueOf(e.arguments?.getString("scenario") ?: "") }.getOrDefault(ScenarioId.ORDERS)
                SampleReplayScreen(vm, sc, pad) { nav.navigate("understand") { popUpTo("teach") } }
            }
            composable("understand") {
                UnderstandScreen(vm, pad,
                    onSaved = { id -> nav.navigate("workflow/$id") { popUpTo("home") } },
                    onRetry = { nav.navigate("teach") { popUpTo("home") } })
            }
            composable("workflow/{id}", listOf(navArgument("id") { type = NavType.StringType })) { e ->
                WorkflowScreen(vm, e.arguments?.getString("id") ?: "", pad) { nav.navigate("run/$it") }
            }
            composable("run/{runId}", listOf(navArgument("runId") { type = NavType.StringType })) { e ->
                RunScreen(vm, e.arguments?.getString("runId") ?: "", pad) { nav.navigate("run/$it") { popUpTo("home") } }
            }
            composable("sheet") { SheetScreen(vm, pad) }
            composable("history") { HistoryScreen(pad) { nav.navigate("run/$it") } }
            composable("settings") { SettingsScreen(vm, pad) }
        }
    }

    // Shared text: pick the workflow that should handle it.
    val incoming by vm.incoming.collectAsStateWithLifecycle()
    incoming?.let { inc -> SharePicker(vm, inc, nav) }
}

/** Bottom tabs as in the style reference: the selected tab is a royal-blue pill holding its icon and label. */
@Composable
private fun PillBar(route: String?, onSelect: (Tab) -> Unit) {
    Surface(
        color = K.CardWhite,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), ambientColor = K.InkC.copy(alpha = 0.08f), spotColor = K.InkC.copy(alpha = 0.12f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 12.dp, vertical = 10.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEach { t ->
                val sel = route == t.route
                val bg by animateColorAsState(if (sel) K.Royal else Color.Transparent, tween(220), label = "tab")
                Column(
                    Modifier.weight(1f).padding(horizontal = 4.dp).clip(RoundedCornerShape(22.dp)).background(bg)
                        .selectable(selected = sel, role = Role.Tab, onClick = { if (!sel) onSelect(t) })
                        .heightIn(min = 60.dp).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (sel) t.on else t.icon, null, tint = if (sel) Color.White else K.Ink2, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else K.Ink2)
                }
            }
        }
    }
}

@Composable
private fun statusBarTop() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

@Composable
private fun navBarBottom() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
private fun SharePicker(vm: KriyantaViewModel, inc: Incoming, nav: NavHostController) {
    val wfs by AppData.workflows.all.collectAsStateWithLifecycle()
    val auto = AppData.settings.settings.value.autoWorkflowId
    val (sender, text) = parseShared(inc.payload)
    AlertDialog(
        onDismissRequest = { vm.incoming.value = null },
        containerColor = K.Navy800,
        title = {
            Column {
                Text("Run which workflow?", style = MaterialTheme.typography.titleLarge, color = K.OnNavy)
            }
        },
        text = {
            Column {
                Text(listOfNotNull(sender, text).joinToString(": "), style = MaterialTheme.typography.bodyMedium, color = K.Navy200, maxLines = 4)
                Spacer(Modifier.heightIn(min = 12.dp))
                if (wfs.isEmpty()) Text("Nothing learned yet. Teach a task first.", color = K.Navy300)
                wfs.sortedByDescending { it.id == auto }.forEach { wf ->
                    Surface(
                        onClick = {
                            vm.incoming.value = null
                            vm.startRun(wf, inc.payload, "share")?.let { nav.navigate("run/$it") }
                        },
                        shape = RoundedCornerShape(12.dp), color = K.Navy750, modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(wf.name, style = MaterialTheme.typography.titleSmall, color = K.OnNavy, modifier = Modifier.weight(1f))
                            if (wf.id == auto) Text("Auto", style = MaterialTheme.typography.labelSmall, color = K.GoHi)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (wfs.isEmpty()) TextButton({ vm.incoming.value = null; nav.navigate("teach") }) { Text("Teach", color = K.Yellow) }
            else TextButton({ vm.incoming.value = null }) { Text("Cancel", color = K.Navy200) }
        },
    )
}
