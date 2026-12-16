package com.naanstop.kriyanta.integrations

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * What keeps orders flowing while Kriyanta is closed: the notification listener stays bound (Android restarts the
 * process for it), as long as the battery saver and the phone maker's "autostart" manager leave the app alone.
 */
object BackgroundReliability {
    private const val TAG = "KriyantaBackground"

    /** "Battery: unrestricted" for Kriyanta. */
    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** The system list of battery-optimised apps (the user picks Kriyanta → Don't optimise / Unrestricted). */
    fun openBatterySettings(context: Context) {
        if (!start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) openAppDetails(context)
    }

    /** iQOO / Vivo / Xiaomi autostart managers, where they resolve; otherwise this app's details page. */
    fun openAutostartSettings(context: Context) {
        val candidates = listOf(
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        for (cn in candidates) {
            val i = Intent().setComponent(cn)
            if (context.packageManager.resolveActivity(i, 0) != null && start(context, i)) return
        }
        openAppDetails(context)
    }

    fun openAppDetails(context: Context) {
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }

    /** Notification access granted and the listener bound right now. */
    fun watcherRunning(context: Context): Boolean = WhatsAppListenerService.isEnabled(context) && WhatsAppListenerService.connected

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) { // ActivityNotFound, or an OEM activity that is not exported
        Log.w(TAG, "Could not open ${intent.component ?: intent.action}", e); false
    }
}
