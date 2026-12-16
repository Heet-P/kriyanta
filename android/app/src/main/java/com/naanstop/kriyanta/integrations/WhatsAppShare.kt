package com.naanstop.kriyanta.integrations

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.naanstop.kriyanta.AppGraph
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Opening WhatsApp in one customer's chat, with text and/or the invoice PDF filled in.
 *
 * Order, most reliable first:
 *  - ACTION_SEND to com.whatsapp with `jid` and the shortcut id (Android's Direct Share extra, which WhatsApp's own
 *    share shortcuts use) set to the chat: opens that chat's send screen with the PDF attached and the text as caption.
 *    This is the only way to attach a file, and it works for both "<number>@s.whatsapp.net" and the newer "<id>@lid"
 *    chat ids WhatsApp puts on its notifications.
 *  - Text only and a phone number known: whatsapp://send?phone=… (WhatsApp's documented link; always opens the chat).
 *  - No chat known: ACTION_SEND without a chat → WhatsApp's contact picker (PDF still attached).
 *  - WhatsApp not installed: the system share sheet.
 */
object WhatsAppShare {
    private const val TAG = "KriyantaShare"
    private const val EXTRA_SHORTCUT_ID = "android.intent.extra.shortcut.ID" // Intent.EXTRA_SHORTCUT_ID (API 29)

    /** The chat for this draft: order's number → notification's number → notification's chat id → saved number. */
    fun targetJid(draftTo: String?, runId: String?, customer: String?): String? {
        val saved = customer?.let { c -> runCatching { AppGraph.world.phoneFor(c) }.getOrNull() }
            ?: draftTo?.takeIf { it.isNotBlank() && Phones.normalize(it) == null }?.let { n -> runCatching { AppGraph.world.phoneFor(n) }.getOrNull() }
        return Delivery.targetJid(draftTo, ReplyRoutes.senderPhone(runId), ReplyRoutes.conversationJid(runId), saved)
    }

    /** WhatsApp (or WhatsApp Business) if installed. */
    fun installedPackage(context: Context): String? = WHATSAPP_PACKAGES.firstOrNull { pkg ->
        try { context.packageManager.getPackageInfo(pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }
    }

    fun intent(context: Context, jid: String?, text: String?, attachment: Uri?, chooserTitle: String = "Send with…"): Intent {
        val pkg = installedPackage(context)
        if (pkg == null) {
            Log.i(TAG, "WhatsApp not installed; using the share sheet")
            return Intent.createChooser(send(null, text, attachment), chooserTitle).apply { grant(attachment) }
        }
        val digits = Delivery.phoneDigits(jid)
        if (attachment == null && digits != null && text != null) {
            return Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=$digits&text=${Uri.encode(text)}")).setPackage(pkg)
        }
        return send(jid, text, attachment).setPackage(pkg)
    }

    private fun send(jid: String?, text: String?, attachment: Uri?) = Intent(Intent.ACTION_SEND).apply {
        if (attachment != null) {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, attachment)
            grant(attachment)
        } else {
            type = "text/plain"
        }
        text?.let { putExtra(Intent.EXTRA_TEXT, it) }
        if (jid != null) {
            putExtra("jid", jid)                 // WhatsApp's own extra
            putExtra(EXTRA_SHORTCUT_ID, jid)     // Direct Share: WhatsApp's share shortcuts are keyed by the chat id
        }
    }

    private fun Intent.grant(attachment: Uri?) {
        if (attachment == null) return
        clipData = ClipData.newRawUri("invoice", attachment)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** content:// for a file. Files outside the FileProvider folders are copied into cache/shared first. */
    fun shareableUri(context: Context, path: String): Uri? {
        if (path.startsWith("content://")) return Uri.parse(path)
        val file = File(path.removePrefix("file://"))
        if (!file.isFile) { Log.w(TAG, "Attachment missing: $path"); return null }
        val canonical = file.canonicalPath
        val allowed = listOf(File(context.filesDir, "invoices"), File(context.filesDir, "exports"), File(context.cacheDir, "shared"))
            .any { canonical.startsWith(it.canonicalPath + File.separator) }
        val shared = if (allowed) file else File(File(context.cacheDir, "shared").apply { mkdirs() }, file.name).also { file.copyTo(it, overwrite = true) }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", shared)
    }
}

/** How each run's confirmation went out, for the Sent notification ("Share PDF") and the run log. In memory. */
object Deliveries {
    enum class Kind { REPLY, CHAT, PICKER }

    data class Entry(
        val kind: Kind,
        val jid: String?,
        val pdfPath: String?,
        val text: String,
        /** Set when WhatsApp could not be opened from the background: the Sent notification's tap opens it. */
        val tapToOpen: Intent? = null,
        val at: Long = System.currentTimeMillis(),
    )

    private val byRun = ConcurrentHashMap<String, Entry>()

    fun record(runId: String, entry: Entry) { byRun[runId] = entry }
    fun get(runId: String): Entry? = byRun[runId]

    /** One line for the run log. */
    fun describe(e: Entry): String = when (e.kind) {
        Kind.REPLY -> "Delivered as a WhatsApp reply (text). The PDF is shared from the Sent notification."
        Kind.CHAT -> if (e.tapToOpen != null) "Ready in the customer's WhatsApp chat; one tap on the notification opens it to send"
            else "Opened the customer's WhatsApp chat with the message and PDF; sent from WhatsApp"
        Kind.PICKER -> "Opened WhatsApp's contact picker with the message and PDF (no chat id was known)"
    }
}
