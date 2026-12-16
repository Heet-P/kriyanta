package com.naanstop.kriyanta.data

import kotlinx.coroutines.CoroutineScope

/**
 * Typed handles on the app's own data classes (AppGraph holds them as their port interfaces).
 * Filled in KriyantaApp.onCreate together with AppGraph.
 */
object AppData {
    lateinit var scope: CoroutineScope
    lateinit var world: FileWorld
    lateinit var runs: FileRunStore
    lateinit var workflows: FileWorkflowRepository
    lateinit var settings: FileSettingsRepository
    lateinit var prefs: UiPrefs
}
