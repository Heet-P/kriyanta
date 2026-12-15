package com.naanstop.kriyanta.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.naanstop.kriyanta.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Records the screen while the owner teaches a task in real apps.
 *
 * MediaProjection → VirtualDisplay → ImageReader (~720p). Every [SAMPLE_MS] the latest frame is checked against a
 * small luminance grid; only a changed screen is cropped (status and navigation bars removed) and read with
 * ML Kit on a background thread. Frames live in memory only, and each bitmap is recycled right after OCR.
 *
 * Android 14+ order: startForeground(type = mediaProjection) → getMediaProjection → registerCallback → createVirtualDisplay.
 */
class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    // Touched only on the capture HandlerThread.
    private var latest: Image? = null
    private var lastGrid: IntArray? = null
    @Volatile private var ocrBusy = false
    @Volatile private var stopping = false
    private var cropTop = 0
    private var cropBottom = 0
    private var session = 0
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_STOP -> { stopCapture(fromNotification = false); return START_NOT_STICKY }
            ACTION_STOP_FROM_NOTIFICATION -> { stopCapture(fromNotification = true); return START_NOT_STICKY }
        }
        // Started with startForegroundService: startForeground must come first on every path (else the app is killed).
        // On a real start it is also the Android 14+ rule: foreground (type mediaProjection) before getMediaProjection.
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, recordingNotification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0,
        )
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        val requested = intent?.getIntExtra(EXTRA_SESSION, 0) ?: 0
        if (projection != null) {
            Log.w(TAG, "already recording session $session; ignoring a second start")
            return START_NOT_STICKY
        }
        if (resultCode != Activity.RESULT_OK || data == null || requested != CaptureSession.id) {
            Log.w(TAG, "no valid screen-capture consent for this session; not recording")
            CaptureSession.ended(requested)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        session = requested
        stopping = false
        lastGrid = null
        try {
            startCapture(resultCode, data)
        } catch (e: Exception) {
            Log.e(TAG, "could not start screen capture", e)
            stopCapture(fromNotification = false)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(resultCode, data) ?: error("getMediaProjection returned null")
        projection = mp
        val t = HandlerThread("kriyanta-capture", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        // 2. Callback before the virtual display (required on Android 14+).
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopCapture(fromNotification = false) }
        }, h)

        val (realW, realH, dpi) = screenSize()
        val scale = CAPTURE_SHORT_SIDE.toFloat() / minOf(realW, realH)
        val w = (realW * minOf(1f, scale)).roundToInt() and 1.inv()
        val hgt = (realH * minOf(1f, scale)).roundToInt() and 1.inv()
        val ratio = w.toFloat() / realW
        cropTop = (systemBarHeight("status_bar_height") * ratio).roundToInt()
        cropBottom = (systemBarHeight("navigation_bar_height") * ratio).roundToInt()

        val ir = ImageReader.newInstance(w, hgt, PixelFormat.RGBA_8888, 3)
        reader = ir
        ir.setOnImageAvailableListener({ r ->
            // Keep only the newest frame; the sampler picks it up on its next tick.
            val img = try { r.acquireLatestImage() } catch (e: IllegalStateException) { null } ?: return@setOnImageAvailableListener
            latest?.close()
            latest = img
        }, h)
        display = mp.createVirtualDisplay(
            "kriyanta-teach", w, hgt, max(1, (dpi * ratio).roundToInt()),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, h,
        )
        Log.i(TAG, "recording ${w}x$hgt (crop top $cropTop, bottom $cropBottom)")
        h.postDelayed(sampler, SAMPLE_MS)
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (stopping) return
            sample()
            handler?.postDelayed(this, SAMPLE_MS)
        }
    }

    /** On the capture thread: take the newest frame, skip it if the screen did not change, else OCR it. */
    private fun sample() {
        if (ocrBusy) return
        val img = latest ?: return
        latest = null
        val bitmap = try {
            val grid = lumaGrid(img)
            if (!FrameHash.changed(lastGrid, grid)) return
            lastGrid = grid
            toCroppedBitmap(img)
        } catch (e: Exception) {
            Log.w(TAG, "frame skipped", e)
            null
        } finally {
            img.close()
        } ?: return
        ocrBusy = true
        val at = System.currentTimeMillis()
        val hint = foregroundPackage(at)
        scope.launch {
            try {
                val lines = ocr(bitmap)
                val kept = CaptureSession.recorder?.add(at, lines, hint)
                if (kept != null) {
                    CaptureSession.onFrame()
                    Log.d(TAG, "frame ${kept.app}: +${kept.newLines.size} lines")
                }
            } catch (e: Exception) {
                Log.w(TAG, "OCR failed", e)
            } finally {
                bitmap.recycle() // never stored, never written to disk
                ocrBusy = false
                if (stopping) finishIfIdle()
            }
        }
    }

    /** 48 × 96 luminance samples straight from the RGBA buffer (below the status bar, above the nav bar).
     *  Dense enough (~15 px apart at 720p) that a few typed characters register; a 2 px caret rarely does. */
    private fun lumaGrid(img: Image): IntArray {
        val plane = img.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val px = plane.pixelStride
        val top = cropTop
        val usable = (img.height - cropTop - cropBottom).coerceAtLeast(1)
        val cols = GRID_COLS
        val rows = GRID_ROWS
        return IntArray(cols * rows) { i ->
            val x = (i % cols) * img.width / cols + img.width / (cols * 2)
            val y = top + (i / cols) * usable / rows + usable / (rows * 2)
            val o = y * rowStride + x * px
            val r = buf.get(o).toInt() and 0xFF
            val g = buf.get(o + 1).toInt() and 0xFF
            val b = buf.get(o + 2).toInt() and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
    }

    private fun toCroppedBitmap(img: Image): Bitmap {
        val plane = img.planes[0]
        val fullWidth = plane.rowStride / plane.pixelStride
        val raw = Bitmap.createBitmap(fullWidth, img.height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        raw.copyPixelsFromBuffer(plane.buffer)
        val h = (img.height - cropTop - cropBottom).coerceAtLeast(1)
        val out = Bitmap.createBitmap(raw, 0, cropTop, img.width, h)
        if (out !== raw) raw.recycle()
        return out
    }

    private suspend fun ocr(bitmap: Bitmap): List<String> = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { text ->
                // Reading order: top to bottom (rows of ~12 px), then left to right.
                val lines = text.textBlocks.flatMap { it.lines }
                    .sortedWith(compareBy({ (it.boundingBox?.top ?: 0) / 12 }, { it.boundingBox?.left ?: 0 }))
                    .map { it.text }
                cont.resume(lines)
            }
            .addOnFailureListener { e -> Log.w(TAG, "ML Kit failed", e); cont.resume(emptyList()) }
    }

    /** The foreground package when the user granted usage access (optional); otherwise null and the text decides. */
    private fun foregroundPackage(now: Long): String? = try {
        val ops = getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        if (mode != AppOpsManager.MODE_ALLOWED) null else {
            val usm = getSystemService(UsageStatsManager::class.java)
            val events = usm.queryEvents(now - 60_000, now)
            val e = UsageEvents.Event()
            var pkg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                @Suppress("DEPRECATION")
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) pkg = e.packageName
            }
            pkg
        }
    } catch (e: Exception) { null }

    private fun stopCapture(fromNotification: Boolean) {
        if (stopping) return
        stopping = true
        val h = handler
        val release = Runnable {
            try { display?.release() } catch (_: Exception) {}
            display = null
            latest?.close(); latest = null
            try { reader?.close() } catch (_: Exception) {}
            reader = null
            val mp = projection
            projection = null
            try { mp?.stop() } catch (_: Exception) {}
            if (fromNotification) postStoppedNotification()
            finishIfIdle()
        }
        if (h != null) h.post(release) else release.run()
    }

    private fun finishIfIdle() {
        if (ocrBusy) return // the running OCR calls this again when it ends
        CaptureSession.ended(session)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId) // a start that arrived meanwhile keeps the service alive
    }

    override fun onDestroy() {
        if (!stopping) stopCapture(fromNotification = false)
        CaptureSession.ended(session)
        scope.cancel()
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        try { recognizer.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    // ───────────── Notifications ─────────────

    private fun channel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Teaching (screen recording)", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Kriyanta watches you do a task once, so it can learn it."
                setShowBadge(false)
            })
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).setAction(ACTION_OPEN_TEACH).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun recordingNotification(): Notification {
        channel()
        val stop = PendingIntent.getService(
            this, 2, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP_FROM_NOTIFICATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("● Kriyanta is watching this session")
            .setContentText("Do the task once in WhatsApp, Sheets… Screens are read on this phone only.")
            .setColor(0xFFD93A2F.toInt())
            .setColorized(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setWhen(CaptureSession.state.value.startedAt ?: System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    /** After Stop from the notification: one tap takes the owner back to build the workflow. */
    private fun postStoppedNotification() {
        channel()
        val n = CaptureSession.recorder?.frameCount ?: 0
        val nm = getSystemService(NotificationManager::class.java)
        try {
            nm.notify(DONE_NOTIFICATION_ID, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Recording stopped · $n screens read")
                .setContentText("Tap to let Kriyanta build the workflow.")
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build())
        } catch (e: SecurityException) { /* notifications not allowed */ }
    }

    private fun screenSize(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    private fun systemBarHeight(name: String): Int {
        @Suppress("DiscouragedApi")
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    companion object {
        const val ACTION_START = "com.naanstop.kriyanta.capture.START"
        const val ACTION_STOP = "com.naanstop.kriyanta.capture.STOP"
        const val ACTION_STOP_FROM_NOTIFICATION = "com.naanstop.kriyanta.capture.STOP_FROM_NOTIFICATION"
        /** MainActivity is opened with this action from the recording notifications (go to the Teach screen). */
        const val ACTION_OPEN_TEACH = "com.naanstop.kriyanta.OPEN_TEACH"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val EXTRA_SESSION = "session"
        const val CHANNEL = "teach_recording"
        const val NOTIFICATION_ID = 4101
        const val DONE_NOTIFICATION_ID = 4102
        const val SAMPLE_MS = 700L
        const val CAPTURE_SHORT_SIDE = 720
        const val GRID_COLS = 48
        const val GRID_ROWS = 96
        private const val TAG = AndroidScreenTeach.TAG
    }
}
