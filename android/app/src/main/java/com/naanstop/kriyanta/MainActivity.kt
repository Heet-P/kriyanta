package com.naanstop.kriyanta

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.naanstop.kriyanta.capture.ScreenCaptureService
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.integrations.NotificationTrampoline
import com.naanstop.kriyanta.integrations.RunNotifier
import com.naanstop.kriyanta.ui.Incoming
import com.naanstop.kriyanta.ui.KriyantaRoot
import com.naanstop.kriyanta.ui.KriyantaViewModel
import com.naanstop.kriyanta.ui.theme.KriyantaTheme

/**
 * The one activity. Handles: launcher; ACTION_SEND text (pick a workflow, then run) and image (expenses workflow);
 * run notifications (Approve & send trampoline, Review, `kriyanta://run/<runId>`); the recording notification (Teach).
 */
class MainActivity : ComponentActivity() {
    private val vm: KriyantaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handle(intent)
        setContent { KriyantaTheme { KriyantaRoot(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        // Notification actions (Approve & send runs here so WhatsApp may open from an Activity).
        NotificationTrampoline.handle(this, intent)?.let { vm.openRun.value = it; return }

        when (intent.action) {
            ScreenCaptureService.ACTION_OPEN_TEACH -> { vm.openTeach.value = true; return }
            Intent.ACTION_SEND -> { handleShare(intent); return }
        }
        val runId = intent.data?.takeIf { it.scheme == "kriyanta" && it.host == "run" }?.pathSegments?.firstOrNull()
            ?: intent.getStringExtra(RunNotifier.EXTRA_RUN_ID)
        if (runId != null) vm.openRun.value = runId
    }

    private fun handleShare(intent: Intent) {
        val type = intent.type.orEmpty()
        if (type.startsWith("image/")) {
            @Suppress("DEPRECATION")
            val uri: Uri = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_STREAM)) ?: return
            vm.runImage(uri.toString()) { vm.openRun.value = it }
            return
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (text.isEmpty()) return
        if (!AppData.prefs.onboarded.value) AppData.prefs.setOnboarded(true)
        val wfs = AppData.workflows.all.value
        if (wfs.size == 1) {
            vm.startRun(wfs.first(), text, "share")?.let { vm.openRun.value = it }
        } else {
            vm.incoming.value = Incoming(text, image = false)
        }
    }
}
