package com.naanstop.kriyanta.capture

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.Registry
import com.naanstop.kriyanta.core.SampleData
import com.naanstop.kriyanta.core.ScenarioId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import android.content.Intent

/**
 * DEBUG builds only: drive a real recording session from adb, without any UI.
 *
 *   adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.debug.capture start
 *   (accept the consent dialog, use WhatsApp / Sheets …)
 *   adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.debug.capture stop
 *
 * "stop" logs the trace (tag KriyantaCapture) and then posts it to the AI endpoint as `compile_screen`
 * and logs the answer (needs `npm run dev` in app/ and `adb reverse tcp:5173 tcp:5173`).
 */
internal object CaptureDebug {
    const val EXTRA = "kriyanta.debug.capture"
    private const val TAG = AndroidScreenTeach.TAG
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { prettyPrint = false }
    @Volatile private var installed = false

    fun install(app: Application, teach: AndroidScreenTeach) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity !is ComponentActivity) return
                val launcher = activity.activityResultRegistry.register(
                    "kriyanta-debug-capture", ActivityResultContracts.StartActivityForResult(),
                ) { r ->
                    val data = r.data
                    if (r.resultCode == Activity.RESULT_OK && data != null) {
                        Log.i(TAG, "debug: consent granted, recording")
                        teach.start(r.resultCode, data, ScenarioId.ORDERS)
                    } else Log.i(TAG, "debug: consent refused")
                }
                fun handle(intent: Intent?) {
                    when (intent?.getStringExtra(EXTRA)) {
                        "start" -> launcher.launch(teach.consentIntent())
                        "stop" -> scope.launch { report(teach.stop()) }
                        else -> return
                    }
                    intent.removeExtra(EXTRA)
                }
                handle(activity.intent)
                activity.addOnNewIntentListener { handle(it) }
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private suspend fun report(trace: DemoTrace) {
        Log.i(TAG, "debug trace: ${trace.events.size} frames, narration='${trace.narration}'")
        trace.events.forEach { e ->
            Log.i(TAG, "  #${e.seq} +${e.at - trace.startedAt}ms app=${e.app} new=${e.value?.replace("\n", " ⏎ ")}")
        }
        val input = ScreenCompileInput.build(
            trace, Registry.ACTIONS.values, SampleData.SHOP_NAME, SampleData.CATALOG,
            SampleData.SHEETS.mapValues { it.value.columns }, SampleData.ACCOUNTS_EMAIL,
        )
        Log.i(TAG, "debug compile_screen input: ${json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), input).length} chars")
        try {
            val started = System.currentTimeMillis()
            val res = AppGraph.ai.call("compile_screen", input, 25_000)
            Log.i(TAG, "debug compile_screen ok in ${System.currentTimeMillis() - started} ms, model=${res.model}")
            res.result.toString().chunked(3000).forEach { Log.i(TAG, "  result: $it") }
        } catch (e: Exception) {
            Log.w(TAG, "debug compile_screen failed: ${e.message}")
        }
    }
}
