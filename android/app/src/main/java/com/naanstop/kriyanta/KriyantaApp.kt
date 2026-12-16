package com.naanstop.kriyanta

import android.app.Application
import com.naanstop.kriyanta.capture.AndroidScreenTeach
import com.naanstop.kriyanta.core.createEngine
import com.naanstop.kriyanta.core.hasErrors
import com.naanstop.kriyanta.core.validateWorkflow
import com.naanstop.kriyanta.core.withStockGuards
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.FileRunStore
import com.naanstop.kriyanta.data.FileSettingsRepository
import com.naanstop.kriyanta.data.FileWorkflowRepository
import com.naanstop.kriyanta.data.FileWorld
import com.naanstop.kriyanta.data.HttpAiPort
import com.naanstop.kriyanta.data.UiPrefs
import com.naanstop.kriyanta.integrations.AndroidEffects
import com.naanstop.kriyanta.sheets.GoogleSheets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Wires AppGraph once per process. The engine runs in an app-level scope so runs outlive any screen. */
class KriyantaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        AppData.scope = scope
        AppData.world = FileWorld(this, scope)
        AppData.runs = FileRunStore(this)
        AppData.workflows = FileWorkflowRepository(this)
        AppData.settings = FileSettingsRepository(this)
        AppData.prefs = UiPrefs(this)
        addStockGuardsToSavedWorkflows()

        AppGraph.world = AppData.world
        AppGraph.runs = AppData.runs
        AppGraph.workflows = AppData.workflows
        AppGraph.settings = AppData.settings
        AppGraph.ai = HttpAiPort(BuildConfig.AI_ENDPOINT)
        AppGraph.effects = AndroidEffects(this)
        AppGraph.screenTeach = AndroidScreenTeach(this)
        AppGraph.engine = createEngine(
            world = AppGraph.world,
            effects = AppGraph.effects,
            ai = AppGraph.ai,
            store = AppGraph.runs,
            scope = scope,
            latestVersion = { id -> AppData.workflows.versions(id).maxOfOrNull { it.version } ?: 0 },
        )
        GoogleSheets.restore(this)
        runCatching { com.naanstop.kriyanta.integrations.WhatsAppListenerService.rebind(this) }
    }

    /** Workflows taught before stock checks existed get them as a new version; the old version stays in history. */
    private fun addStockGuardsToSavedWorkflows() {
        for (wf in AppData.workflows.all.value) {
            val guarded = withStockGuards(wf)
            if (guarded == wf || hasErrors(validateWorkflow(guarded))) continue
            AppData.workflows.save(guarded.copy(version = wf.version + 1, createdAt = System.currentTimeMillis()))
        }
    }
}
