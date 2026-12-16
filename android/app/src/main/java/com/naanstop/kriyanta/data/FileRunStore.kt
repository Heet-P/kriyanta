package com.naanstop.kriyanta.data

import android.content.Context
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import java.io.File

/**
 * Runs and the idempotency ledger as JSON files. The engine checkpoints through [save]; [runs] is the live list
 * for History and Home (newest first).
 */
class FileRunStore(context: Context) : RunStore {
    private val runsFile = JsonFile(File(context.filesDir, "runs.json"), ListSerializer(Run.serializer()))
    private val ledgerFile = JsonFile(
        File(context.filesDir, "ledger.json"),
        MapSerializer(String.serializer(), MapSerializer(String.serializer(), JsonElement.serializer())),
    )

    private val _runs = MutableStateFlow(runsFile.read().orEmpty().sortedByDescending { it.startedAt })
    val runs: StateFlow<List<Run>> = _runs.asStateFlow()
    private val ledger = MutableStateFlow(ledgerFile.read().orEmpty())

    fun flowOf(id: String): Flow<Run?> = _runs.map { list -> list.firstOrNull { it.id == id } }.distinctUntilChanged()

    override fun save(run: Run) {
        _runs.update { list -> (list.filterNot { it.id == run.id } + run).sortedByDescending { it.startedAt } }
        runsFile.write(_runs.value)
    }

    override fun load(id: String): Run? = _runs.value.firstOrNull { it.id == id }
    override fun all(): List<Run> = _runs.value

    override fun ledgerContains(key: String): Boolean = ledger.value.containsKey(key)
    override fun ledgerPut(key: String, output: Map<String, JsonElement>) {
        ledger.update { it + (key to output) }
        ledgerFile.write(ledger.value)
    }
    override fun ledgerGet(key: String): Map<String, JsonElement>? = ledger.value[key]

    fun reset() {
        _runs.value = emptyList()
        ledger.value = emptyMap()
        runsFile.delete()
        ledgerFile.delete()
    }
}
