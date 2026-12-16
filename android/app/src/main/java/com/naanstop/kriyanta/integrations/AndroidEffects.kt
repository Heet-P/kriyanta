package com.naanstop.kriyanta.integrations

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Invoice
import com.naanstop.kriyanta.core.PlatformEffects
import kotlinx.coroutines.Dispatchers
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
        InvoicePdf.render(app, invoice, file)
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
        val attachment = draft.attachmentPath?.let { shareableUri(it) }
        if (draft.channel == "email") deliverEmail(draft, attachment) else deliverWhatsApp(draft, attachment)
    }

    private fun deliverWhatsApp(draft: Draft, attachment: Uri?): Boolean {
        val phone = Phones.normalize(draft.to)
            ?: draft.to.takeIf { it.isNotBlank() }?.let { name -> runCatching { Phones.normalize(AppGraph.world.phoneFor(name)) }.getOrNull() }
        fun send(withJid: Boolean) = Intent(Intent.ACTION_SEND).apply {
            if (attachment != null) {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, attachment)
                clipData = ClipData.newRawUri("invoice", attachment)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
            }
            putExtra(Intent.EXTRA_TEXT, draft.text)
            // WhatsApp's own extra: open this contact's chat instead of the contact picker.
            if (withJid && phone != null) putExtra("jid", "$phone@s.whatsapp.net")
        }
        for (pkg in listOf(WHATSAPP, WHATSAPP_BUSINESS)) {
            if (!installed(pkg)) continue
            if (start(send(withJid = true).setPackage(pkg))) return true
        }
        Log.i(TAG, "WhatsApp not installed; using the share sheet")
        return start(chooser(send(withJid = false), "Send to ${draft.to.ifBlank { "customer" }} with…", attachment))
    }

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

    private fun chooser(target: Intent, title: String, attachment: Uri?): Intent =
        Intent.createChooser(target, title).apply {
            if (attachment != null) {
                clipData = ClipData.newRawUri("invoice", attachment)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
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

    private fun installed(pkg: String): Boolean = try {
        app.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** content:// for a file. Files outside the FileProvider folders are copied into cache/shared first. */
    private fun shareableUri(path: String): Uri? {
        if (path.startsWith("content://")) return Uri.parse(path)
        val file = File(path.removePrefix("file://"))
        if (!file.isFile) { Log.w(TAG, "Attachment missing: $path"); return null }
        val canonical = file.canonicalPath
        val allowed = listOf(File(app.filesDir, "invoices"), File(app.filesDir, "exports"), File(app.cacheDir, "shared"))
            .any { canonical.startsWith(it.canonicalPath + File.separator) }
        val shared = if (allowed) file else File(File(app.cacheDir, "shared").apply { mkdirs() }, file.name).also { file.copyTo(it, overwrite = true) }
        return FileProvider.getUriForFile(app, "${app.packageName}.files", shared)
    }

    private companion object { const val TAG = "KriyantaEffects" }
}

/** Play-services Task → coroutine, without the kotlinx-coroutines-play-services dependency. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
