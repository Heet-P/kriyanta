package com.naanstop.kriyanta.capture

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.naanstop.kriyanta.BuildConfig
import com.naanstop.kriyanta.ScreenTeach
import com.naanstop.kriyanta.ScreenTeachState
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.ScenarioId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one recording session of the process, shared by [AndroidScreenTeach] (the app's API) and
 * [ScreenCaptureService] (which owns the MediaProjection and feeds OCR'd frames in).
 */
internal object CaptureSession {
    val state = MutableStateFlow(ScreenTeachState())
    @Volatile var recorder: TraceRecorder? = null
    /** Completes when the service has released the projection and finished its last OCR. */
    @Volatile var finished: CompletableDeferred<Unit> = CompletableDeferred(Unit)
    /** Id of the current session, so a late callback of an older service instance can't end a newer session. */
    @Volatile var id: Int = 0
        private set

    @Synchronized
    fun begin(scenario: ScenarioId): Int {
        val now = System.currentTimeMillis()
        recorder = TraceRecorder(scenario, now)
        finished = CompletableDeferred()
        state.value = ScreenTeachState(recording = true, frames = 0, lastApp = null, startedAt = now)
        return ++id
    }

    fun onFrame() {
        val r = recorder ?: return
        state.value = state.value.copy(frames = r.frameCount, lastApp = r.lastApp)
    }

    /** Called by the service when capture ended (Stop tapped, the system revoked it, or stop()). Null = whatever is current. */
    @Synchronized
    fun ended(session: Int? = null) {
        if (session != null && session != id) return
        if (state.value.recording) state.value = state.value.copy(recording = false)
        finished.complete(Unit)
    }
}

/**
 * Teach by doing the task in real apps. Usage from Compose:
 * ```
 * val launcher = rememberLauncherForActivityResult(StartActivityForResult()) { r ->
 *     if (r.resultCode == RESULT_OK && r.data != null) screenTeach.start(r.resultCode, r.data!!, scenario)
 * }
 * launcher.launch(screenTeach.consentIntent())   // a fresh consent every session (Android 14+ rule)
 * ...
 * val trace = screenTeach.stop()                  // also call it when state.recording turns false by itself
 * ```
 * Frames never leave the phone and are never written to disk: only their OCR text goes into the trace.
 */
class AndroidScreenTeach(context: Context) : ScreenTeach {
    private val app = context.applicationContext

    init {
        if (BuildConfig.DEBUG && app is Application) CaptureDebug.install(app, this)
    }

    override val state: StateFlow<ScreenTeachState> = CaptureSession.state.asStateFlow()

    override fun consentIntent(): Intent {
        val mpm = app.getSystemService(MediaProjectionManager::class.java)
        // Android 14+: ask for the whole screen (teaching moves between apps, so "a single app" would miss steps).
        return if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else mpm.createScreenCaptureIntent()
    }

    override fun start(resultCode: Int, data: Intent, scenario: ScenarioId) {
        if (CaptureSession.state.value.recording) {
            Log.w(TAG, "start() ignored: a recording session is already running")
            return
        }
        val session = CaptureSession.begin(scenario)
        val intent = Intent(app, ScreenCaptureService::class.java)
            .setAction(ScreenCaptureService.ACTION_START)
            .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(ScreenCaptureService.EXTRA_DATA, data)
            .putExtra(ScreenCaptureService.EXTRA_SESSION, session)
        // The service calls startForeground(type = mediaProjection) before getMediaProjection (Android 14+ rule).
        ContextCompat.startForegroundService(app, intent)
    }

    override fun addNarration(text: String) {
        CaptureSession.recorder?.addNarration(text)
    }

    override suspend fun stop(): DemoTrace {
        val recorder = CaptureSession.recorder
        if (CaptureSession.state.value.recording) {
            try {
                app.startService(Intent(app, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
            } catch (e: IllegalStateException) {
                app.stopService(Intent(app, ScreenCaptureService::class.java)) // onDestroy releases the projection
            }
            withTimeoutOrNull(4_000) { CaptureSession.finished.await() } ?: run {
                Log.w(TAG, "capture service did not confirm the stop in time; using the frames so far")
                CaptureSession.ended()
            }
        }
        val trace = recorder?.toTrace()
            ?: DemoTrace("trace-screen-empty-${System.currentTimeMillis().toString(36)}", ScenarioId.ORDERS, System.currentTimeMillis(), emptyList())
        CaptureSession.recorder = null
        CaptureSession.state.value = ScreenTeachState()
        Log.i(TAG, "trace ${trace.id}: ${trace.events.size} frames, apps ${trace.events.map { it.app }.distinct()}")
        return trace
    }

    companion object {
        const val TAG = "KriyantaCapture"
    }
}
