package com.naanstop.kriyanta.integrations

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.naanstop.kriyanta.BuildConfig
import com.naanstop.kriyanta.R
import com.naanstop.kriyanta.core.SampleData

/**
 * Debug-only: exercise the WhatsApp watcher without WhatsApp (emulator, no second phone).
 *
 * simulateWhatsApp posts a MessagingStyle notification that looks like WhatsApp's (sender Person with a tel: URI).
 * When the listener is bound, it receives that notification and takes exactly the real path:
 * NotificationReader → WhatsAppParser → re-post filter → order detection → startRun → RunNotifier.
 * Without notification access it feeds the same RawNotification to OrderInbox directly.
 *
 * From a PC (no app UI needed), the listener also accepts shell notifications tagged "wa…":
 *   adb shell cmd notification post -S messaging --conversation "Priya Nair" \
 *     --message "Priya Nair:3 black tshirt bhej dijiye" wa1 "3 black tshirt bhej dijiye"
 */
object DebugTriggers {
    val enabled: Boolean get() = BuildConfig.DEBUG

    private const val EXTRA_SIMULATED = "kriyanta.simulated_whatsapp"
    private const val SHELL = "com.android.shell"

    /** Ready-made messages for debug buttons (label, sender, text, phone). */
    data class Sample(val label: String, val sender: String, val text: String, val phone: String?)

    val samples: List<Sample> by lazy {
        fun chat(id: String, label: String) = SampleData.chatById(id).let { Sample(label, it.from, it.text, it.phone) }
        listOf(
            chat("m-priya", "Priya: 3 black tshirt"),
            chat("m-arjun", "Arjun: some hoodies (asks how many)"),
            chat("m-unknown", "Unknown number: prompt injection"),
            Sample("Chit-chat (ignored)", "Rahul Mehta", "Bhaiya kal shop khuli hai kya?", "+91 98200 11122"),
        )
    }

    /** True if the listener took the real notification path, false if it fed OrderInbox directly. */
    fun simulateWhatsApp(context: Context, sender: String, text: String, phone: String? = null): Boolean {
        check(enabled) { "Debug builds only" }
        val ctx = context.applicationContext
        if (WhatsAppListenerService.connected && postFake(ctx, sender, text, phone)) return true
        val now = System.currentTimeMillis()
        OrderInbox.onNotification(
            RawNotification(
                packageName = WHATSAPP,
                postTime = now,
                title = sender,
                text = text,
                messages = listOf(RawMessage(text, now, sender, senderUri = phone?.let { "tel:$it" })),
            ),
        )
        return false
    }

    fun simulate(context: Context, sample: Sample): Boolean = simulateWhatsApp(context, sample.sender, sample.text, sample.phone)

    internal fun isSimulated(sbn: StatusBarNotification, ownPackage: String): Boolean = when (sbn.packageName) {
        ownPackage -> sbn.notification.extras.getBoolean(EXTRA_SIMULATED, false)
        SHELL -> sbn.tag?.startsWith("wa") == true
        else -> false
    }

    private fun postFake(ctx: Context, sender: String, text: String, phone: String?): Boolean {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(RunNotifier.CHANNEL_DEBUG, "Simulated WhatsApp (debug)", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val person = Person.Builder().setName(sender).setKey(Phones.jid(phone) ?: sender)
            .apply { phone?.let { setUri("tel:$it") } }.build()
        val me = Person.Builder().setName("You").build()
        val now = System.currentTimeMillis()
        val n = NotificationCompat.Builder(ctx, RunNotifier.CHANNEL_DEBUG)
            .setSmallIcon(R.drawable.ic_stat_kriyanta)
            .setContentTitle(sender)
            .setContentText(text)
            .setSubText("Simulated WhatsApp")
            .setStyle(NotificationCompat.MessagingStyle(me).addMessage(text, now, person))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .addExtras(android.os.Bundle().apply { putBoolean(EXTRA_SIMULATED, true) })
            .build()
        return try {
            NotificationManagerCompat.from(ctx).notify("sim-wa", sender.hashCode(), n)
            true
        } catch (e: SecurityException) {
            false
        }
    }
}
