package com.naanstop.kriyanta.integrations

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Invoice
import com.naanstop.kriyanta.core.PlatformEffects
import com.naanstop.kriyanta.data.FileWorld
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * What only the phone can do: real PDF invoices, on-device OCR, and handing an approved message to WhatsApp / email.
 * Construct once in KriyantaApp.onCreate: `AppGraph.effects = AndroidEffects(this)`. It also attaches RunNotifier.
 */
class AndroidEffects(context: Context) : PlatformEffects {
    private val app: Context = context.applicationContext
    @Volatile private var resumed: WeakReference<Activity>? = null

    init {
        RunNotifier.attach(app)
        // Starting WhatsApp from the visible activity is always allowed; from the app context only with NEW_TASK
        // and only while Kriyanta is in front (e.g. right after the Approve trampoline).
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { resumed = WeakReference(activity) }
            override fun onActivityPaused(activity: Activity) { if (resumed?.get() === activity) resumed = null }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    // ───────────── PDF ─────────────

    override suspend fun renderInvoicePdf(invoice: Invoice): String = withContext(Dispatchers.IO) {
        val name = invoice.invoiceNo.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifEmpty { "invoice-${invoice.createdAt}" }
        val file = File(File(app.filesDir, "invoices"), "$name.pdf")
        // Exact saved number only (no first-name guess): a wrong number on a customer's invoice is worse than none.
        val phone = (AppGraph.world as? FileWorld)?.state?.value?.phones?.get(invoice.customer.trim().lowercase())
        InvoicePdf.render(app, invoice, file, phone)
        file.absolutePath
    }

    // ───────────── OCR ─────────────

    override suspend fun ocr(imageRef: String): String = withContext(Dispatchers.IO) {
        val uri = if (Regex("^(content|file|android\\.resource):").containsMatchIn(imageRef)) Uri.parse(imageRef) else Uri.fromFile(File(imageRef))
        val image = InputImage.fromFilePath(app, uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            recognizer.process(image).await().text
        } finally {
            recognizer.close()
        }
    }

    // ───────────── Delivery ─────────────

    override suspend fun deliver(draft: Draft): Boolean = withContext(Dispatchers.Main) {
        val attachment = draft.attachmentPath?.let { WhatsAppShare.shareableUri(app, it) }
        // Approved right after a process restart (e.g. from the notification while Kriyanta was closed): give Android a
        // moment to re-bind the watcher, so the Reply action can be captured again from WhatsApp's notification.
        if (draft.channel != "email" && draft.runId != null && !WhatsAppListenerService.connected && WhatsAppListenerService.isEnabled(app)) {
            WhatsAppListenerService.rebind(app)
            withTimeoutOrNull(3_000) { while (!WhatsAppListenerService.connected) delay(100) }
        }
        if (draft.channel == "email") deliverEmail(draft, attachment) else deliverWhatsApp(draft, attachment)
    }

    /**
     * 1. The order's WhatsApp notification left a Reply action → send the confirmation as a WhatsApp reply (no app
     *    opens). The PDF is offered as "Share PDF" on the Sent notification.
     * 2. Otherwise open WhatsApp in the customer's chat with text + PDF (the shopkeeper presses send), or, when
     *    Kriyanta is in the background (Android blocks opening apps from there), put that on a notification tap.
     */
    private fun deliverWhatsApp(draft: Draft, attachment: Uri?): Boolean {
        val runId = draft.runId
        val s = runId?.let { summaryOf(it) }
        val text = s?.let { ConfirmationText.build(draft.text, it, shopName()) } ?: ConfirmationText.tidy(draft.text)
        val target = WhatsAppShare.targetJid(draft.to, runId, s?.customer)
        val replyJid = ReplyRoutes.conversationJid(runId) ?: Phones.jid(ReplyRoutes.senderPhone(runId))
        val plan = Delivery.plan(ReplyRoutes.has(runId), replyJid, draft.to, target)
        Log.i(TAG, "Deliver ${runId ?: draft.id}: ${plan.via}${if (target == null) " (no chat id known)" else ""}")

        if (plan.via == Delivery.Via.WHATSAPP_REPLY && runId != null && ReplyRoutes.send(app, runId, text)) {
            Deliveries.record(runId, Deliveries.Entry(Deliveries.Kind.REPLY, plan.jid ?: target, draft.attachmentPath, text))
            return true
        }
        val open = WhatsAppShare.intent(app, target, text, attachment, "Send to ${s?.customer ?: draft.to.ifBlank { "customer" }} with…")
        val kind = if (target != null) Deliveries.Kind.CHAT else Deliveries.Kind.PICKER
        if (resumed?.get()?.takeUnless { it.isFinishing } != null) {
            if (!start(open)) return false
            runId?.let { Deliveries.record(it, Deliveries.Entry(kind, target, draft.attachmentPath, text)) }
            return true
        }
        // Approved from a notification and no reply was possible: one tap on the Sent notification opens the chat.
        runId ?: return start(open)
        Deliveries.record(runId, Deliveries.Entry(kind, target, draft.attachmentPath, text, tapToOpen = open))
        return true
    }

    private fun summaryOf(runId: String): RunSummary? = runCatching {
        val run = AppGraph.runs.load(runId) ?: return null
        val wf = AppGraph.workflows.versions(run.workflowId).firstOrNull { it.version == run.workflowVersion } ?: AppGraph.workflows.get(run.workflowId)
        RunSummary.of(run, wf, AppGraph.world.drafts())
    }.getOrNull()

    private fun shopName(): String? = runCatching { AppGraph.world.shopName }.getOrNull()

    private fun deliverEmail(draft: Draft, attachment: Uri?): Boolean {
        val shop = runCatching { AppGraph.world.shopName }.getOrDefault("Kriyanta")
        val subject = if (attachment != null) "Your invoice from $shop" else "Update from $shop"
        val send = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(draft.to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, draft.text)
            if (attachment != null) {
                putExtra(Intent.EXTRA_STREAM, attachment)
                clipData = ClipData.newRawUri("invoice", attachment)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Only email apps (mailto:) are offered, but ACTION_SEND keeps the attachment.
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }
        if (start(send)) return true
        val mailto = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(draft.to)}?subject=${Uri.encode(subject)}&body=${Uri.encode(draft.text)}"))
        return start(mailto)
    }

    private fun start(intent: Intent): Boolean {
        val activity = resumed?.get()?.takeUnless { it.isFinishing }
        return try {
            if (activity != null) activity.startActivity(intent) else app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to open ${intent.`package` ?: intent.action}", e)
            false
        }
    }

    private companion object { const val TAG = "KriyantaEffects" }
}

/** Play-services Task → coroutine, without the kotlinx-coroutines-play-services dependency. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
