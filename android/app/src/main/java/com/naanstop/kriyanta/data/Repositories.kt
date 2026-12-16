package com.naanstop.kriyanta.data

import android.content.Context
import com.naanstop.kriyanta.Settings
import com.naanstop.kriyanta.SettingsRepository
import com.naanstop.kriyanta.WorkflowRepository
import com.naanstop.kriyanta.core.Workflow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Every saved version of every workflow in one file. [all] = latest version per id, newest first. */
class FileWorkflowRepository(context: Context) : WorkflowRepository {
    private val file = JsonFile(File(context.filesDir, "workflows.json"), ListSerializer(Workflow.serializer()))
    private val history = MutableStateFlow(file.read().orEmpty())
    private val _all = MutableStateFlow(latest(history.value))
    override val all: StateFlow<List<Workflow>> = _all.asStateFlow()

    private fun latest(list: List<Workflow>) =
        list.groupBy { it.id }.values.map { v -> v.maxBy { it.version } }.sortedByDescending { it.createdAt }

    override fun save(workflow: Workflow) {
        history.update { list -> list.filterNot { it.id == workflow.id && it.version == workflow.version } + workflow }
        file.write(history.value)
        _all.value = latest(history.value)
    }

    override fun get(id: String): Workflow? = _all.value.firstOrNull { it.id == id }
    override fun versions(id: String): List<Workflow> = history.value.filter { it.id == id }.sortedByDescending { it.version }
    fun version(id: String, version: Int): Workflow? = history.value.firstOrNull { it.id == id && it.version == version }

    override fun delete(id: String) {
        history.update { list -> list.filterNot { it.id == id } }
        file.write(history.value)
        _all.value = latest(history.value)
    }

    /** Rollback never rewrites history: the old version is saved again as the newest one. */
    fun rollback(id: String, toVersion: Int): Workflow? {
        val old = version(id, toVersion) ?: return null
        val next = (versions(id).maxOfOrNull { it.version } ?: 0) + 1
        val copy = old.copy(version = next, createdAt = System.currentTimeMillis())
        save(copy)
        return copy
    }

    fun reset() {
        history.value = emptyList()
        file.delete()
        _all.value = emptyList()
    }
}

@Serializable
private data class StoredSettings(
    val offline: Boolean = false,
    val autoTrigger: Boolean = false,
    val autoWorkflowId: String? = null,
    val googleSheetId: String? = null,
    val googleAccount: String? = null,
)

/** Settings as a small JSON file, exposed as a StateFlow. */
class FileSettingsRepository(context: Context) : SettingsRepository {
    private val file = JsonFile(File(context.filesDir, "settings.json"), StoredSettings.serializer())
    private val _settings = MutableStateFlow(file.read()?.toSettings() ?: Settings())
    override val settings: StateFlow<Settings> = _settings.asStateFlow()

    override fun update(transform: (Settings) -> Settings) {
        _settings.update(transform)
        val s = _settings.value
        file.write(StoredSettings(s.offline, s.autoTrigger, s.autoWorkflowId, s.googleSheetId, s.googleAccount))
    }

    private fun StoredSettings.toSettings() = Settings(offline, autoTrigger, autoWorkflowId, googleSheetId, googleAccount)
}

/** UI-only flags that are not part of the shared Settings contract (onboarding seen, etc.). */
class UiPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("kriyanta_ui", Context.MODE_PRIVATE)
    private val _onboarded = MutableStateFlow(prefs.getBoolean("onboarded", false))
    val onboarded: StateFlow<Boolean> = _onboarded.asStateFlow()
    fun setOnboarded(v: Boolean) {
        prefs.edit().putBoolean("onboarded", v).apply()
        _onboarded.value = v
    }
}
