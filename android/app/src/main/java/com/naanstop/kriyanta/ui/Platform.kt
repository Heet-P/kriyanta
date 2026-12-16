package com.naanstop.kriyanta.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/** Small Android helpers the screens share. */
object Platform {
    fun listenerGranted(ctx: Context): Boolean = com.naanstop.kriyanta.integrations.WhatsAppListenerService.isEnabled(ctx)

    fun notificationsGranted(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun micGranted(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun openListenerSettings(ctx: Context) {
        val i = com.naanstop.kriyanta.integrations.WhatsAppListenerService.settingsIntent(ctx)
        try { ctx.startActivity(i) } catch (_: ActivityNotFoundException) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
    }

    fun openAppNotificationSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
    }

    fun fileUri(ctx: Context, path: String): Uri? = runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(path))
    }.getOrNull()

    fun openPdf(ctx: Context, path: String): Boolean {
        val uri = fileUri(ctx, path) ?: return false
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try { ctx.startActivity(Intent.createChooser(i, "Open invoice").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true } catch (_: ActivityNotFoundException) { false }
    }

    fun sharePdf(ctx: Context, path: String, text: String? = null) {
        val uri = fileUri(ctx, path) ?: return
        val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .apply { if (text != null) putExtra(Intent.EXTRA_TEXT, text); clipData = ClipData.newRawUri("", uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { ctx.startActivity(Intent.createChooser(i, "Share invoice").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    }

    fun whatsAppPackage(ctx: Context): String? = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull {
        runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess
    }

    fun openWhatsApp(ctx: Context): Boolean {
        val pkg = whatsAppPackage(ctx) ?: return false
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
    }
}
