package com.naanstop.kriyanta.integrations

import android.app.Notification
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** Pulls the fields WhatsAppParser needs out of a posted notification. All decisions are made in the parser. */
object NotificationReader {

    fun read(sbn: StatusBarNotification, asPackage: String = sbn.packageName): RawNotification {
        val n = sbn.notification
        val extras = n.extras
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val messages = style?.messages?.map { m ->
            val person = m.person
            RawMessage(
                text = m.text?.toString(),
                time = m.timestamp,
                sender = person?.name?.toString(),
                senderUri = person?.uri,
                senderKey = person?.key,
            )
        }.orEmpty()
        return RawNotification(
            packageName = asPackage,
            postTime = sbn.postTime,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            conversationTitle = style?.conversationTitle?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            isGroupConversation = style?.isGroupConversation
                ?: extras.getBoolean(NotificationCompat.EXTRA_IS_GROUP_CONVERSATION, false),
            selfName = style?.user?.name?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString(),
            messages = messages,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            category = n.category,
            shortcutId = if (Build.VERSION.SDK_INT >= 26) n.shortcutId else null,
        )
    }
}
