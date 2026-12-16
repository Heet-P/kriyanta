package com.naanstop.kriyanta.integrations

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.naanstop.kriyanta.BuildConfig

/**
 * Reads WhatsApp / WhatsApp Business notifications (only after the user grants notification access) and hands
 * new messages to OrderInbox. Works the same for WhatsApp on a phone and WhatsApp linked as a companion device
 * (same package, no SIM needed). Every other app's notifications are ignored.
 */
class WhatsAppListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        connected = true
        instance = this
        Log.i(TAG, "Connected")
        // Android may have killed the process mid-run; the listener binding restarts it, so carry those runs on.
        runCatching { RunNotifier.resumeUnfinished() }.onFailure { Log.w(TAG, "Resume failed", it) }
        // What is already on screen is history: remember it so a re-post of it does not start a run.
        runCatching { activeNotifications }.getOrNull()?.forEach { sbn ->
            accepted(sbn)?.let { pkg -> runCatching { OrderInbox.markSeen(NotificationReader.read(sbn, pkg)) } }
        }
    }

    override fun onListenerDisconnected() {
        connected = false
        if (instance === this) instance = null
        Log.i(TAG, "Disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = accepted(sbn) ?: return
        try {
            val raw = NotificationReader.read(sbn, pkg)
            val reply = runCatching { ReplyRoutes.capture(sbn, raw) }.getOrNull()
            OrderInbox.onNotification(raw, reply)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read notification from ${sbn.packageName}", e)
        }
    }

    /** The package to treat the notification as, or null to ignore it. Debug builds also accept simulated ones. */
    private fun accepted(sbn: StatusBarNotification): String? = when {
        sbn.packageName in WHATSAPP_PACKAGES -> sbn.packageName
        BuildConfig.DEBUG && DebugTriggers.isSimulated(sbn, packageName) -> WHATSAPP
        else -> null
    }

    override fun onDestroy() {
        if (instance === this) { instance = null; connected = false }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "KriyantaListener"
        @Volatile private var instance: WhatsAppListenerService? = null

        /** WhatsApp notifications on screen now (with what the reader made of each). Empty when not bound. */
        fun activeWhatsApp(): List<Pair<StatusBarNotification, RawNotification>> {
            val service = instance ?: return emptyList()
            val active = runCatching { service.activeNotifications }.getOrNull() ?: return emptyList()
            return active.mapNotNull { sbn -> service.accepted(sbn)?.let { pkg -> runCatching { sbn to NotificationReader.read(sbn, pkg) }.getOrNull() } }
        }

        /** True while Android has the listener bound (access granted and the service running). */
        @Volatile var connected: Boolean = false
            private set

        /** Has the user granted notification access to Kriyanta? */
        fun isEnabled(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /** Opens the system screen where the user turns on "Kriyanta order watcher" (straight to the toggle on 11+). */
        fun settingsIntent(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            } else {
                Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
            }

        /** Asks Android to bind the listener again (e.g. after an app update left it unbound). Safe to call any time. */
        fun rebind(context: Context) {
            if (Build.VERSION.SDK_INT >= 24 && isEnabled(context)) runCatching { requestRebind(component(context)) }
        }

        fun component(context: Context) = ComponentName(context, WhatsAppListenerService::class.java)
    }
}
