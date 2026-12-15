package com.naanstop.kriyanta.sheets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.SheetMirror
import com.naanstop.kriyanta.core.SampleData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What the Google Sheet card shows. */
data class SheetUi(
    val sheetId: String? = null,
    val title: String? = null,
    val account: String? = null,
    val busy: String? = null,
    val error: String? = null,
    /** True when the error is "the OAuth client isn't set up yet" (see docs/GOOGLE_SHEETS_SETUP.md). */
    val notConfigured: Boolean = false,
) {
    val connected: Boolean get() = sheetId != null
}

class SheetsHttpException(val code: Int, body: String) : Exception(SheetsRequests.explain(code, body))

/** Thrown when Google needs the user (consent or account picker); the UI resolves [pendingIntent]. */
class NeedsUserConsent(val pendingIntent: PendingIntent) : Exception("Google needs your permission")

/**
 * Google Sheets connection: authorization (AuthorizationClient, scope spreadsheets), creating or linking the sheet,
 * and the [GoogleSheetsMirror] that AppGraph.sheetMirror points at while connected.
 * The sheet id and account live in AppGraph.settings; the title in a small local pref.
 */
object GoogleSheets {
    private const val TAG = "KriyantaSheets"
    const val TABS_TITLE_PREFIX = "Kriyanta – "
    private val _ui = MutableStateFlow(SheetUi())
    val ui: StateFlow<SheetUi> = _ui.asStateFlow()

    internal val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    internal val json = Json { ignoreUnknownKeys = true }

    /** Call once at app start, after AppGraph.settings is set: reconnects the mirror to the saved sheet. */
    fun restore(context: Context) {
        val app = context.applicationContext
        val s = AppGraph.settings.settings.value
        val id = s.googleSheetId
        if (id == null) {
            AppGraph.sheetMirror = null
            _ui.value = SheetUi()
            return
        }
        _ui.value = SheetUi(sheetId = id, title = prefs(app).getString("title_$id", null) ?: "Google Sheet", account = s.googleAccount)
        AppGraph.sheetMirror = GoogleSheetsMirror(app, id)
    }

    fun setBusy(message: String?) { _ui.value = _ui.value.copy(busy = message, error = if (message != null) null else _ui.value.error) }

    fun setError(message: String, notConfigured: Boolean = false) {
        _ui.value = _ui.value.copy(busy = null, error = message, notConfigured = notConfigured)
    }

    // ───────────── Authorization ─────────────

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SheetsRequests.SCOPE))).build()

    /** Access token, or [NeedsUserConsent] when Google must ask the user first. */
    suspend fun authorize(context: Context): Pair<String, String?> {
        val result = Identity.getAuthorizationClient(context).authorize(request()).await()
        return tokenOf(result)
    }

    /** After the consent screen returned to the app (ActivityResult data). */
    fun resultFromIntent(context: Context, data: Intent?): Pair<String, String?> =
        tokenOf(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))

    private fun tokenOf(result: AuthorizationResult): Pair<String, String?> {
        if (result.hasResolution()) throw NeedsUserConsent(result.pendingIntent!!)
        val token = result.accessToken ?: throw IllegalStateException("Google returned no access token")
        val email = runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()
        return token to email
    }

    /** Token without UI (for background appends). Null when the user has to act in the app. */
    suspend fun silentToken(context: Context): String? = try {
        authorize(context).first
    } catch (e: NeedsUserConsent) {
        null
    }

    fun clearToken(context: Context, token: String) {
        try { GoogleAuthUtil.clearToken(context, token) } catch (e: Exception) { Log.w(TAG, "clearToken failed", e) }
    }

    /** A message for an authorization failure, and whether it means "OAuth client not configured". */
    fun explainAuthError(e: Throwable): Pair<String, Boolean> {
        val code = (e as? ApiException)?.statusCode
        return when (code) {
            CommonStatusCodes.DEVELOPER_ERROR, 10 -> NOT_CONFIGURED to true
            CommonStatusCodes.CANCELED, 12501 -> "Google sign-in was cancelled." to false
            CommonStatusCodes.NETWORK_ERROR -> "No internet connection. Try again when you're online." to false
            CommonStatusCodes.SIGN_IN_REQUIRED -> "Add a Google account to this phone first (Settings → Passwords & accounts)." to false
            else -> {
                val msg = e.message.orEmpty()
                if (msg.contains("DEVELOPER_ERROR") || msg.contains("10:") || msg.contains("invalid_client", true) || msg.contains("unregistered", true)) NOT_CONFIGURED to true
                else "Couldn't connect to Google${if (msg.isNotBlank()) ": $msg" else "."}" to false
            }
        }
    }

    const val NOT_CONFIGURED =
        "Google Sheets isn't set up for this app yet. It needs an OAuth client for com.naanstop.kriyanta with this phone's signing key: follow docs/GOOGLE_SHEETS_SETUP.md (5 minutes), then try again. Orders are still saved in Kriyanta's own sheet."

    // ───────────── Create / link / disconnect ─────────────

    /** Creates "Kriyanta – <shop>" with tabs Orders / Expenses / Participants and their header rows. */
    suspend fun createSheet(context: Context, token: String, account: String?) {
        val title = "$TABS_TITLE_PREFIX${shopName()}"
        val body = SheetsRequests.createBody(title, tabs())
        val res = call(token, Request.Builder().url(SheetsRequests.BASE).post(body.toString().toRequestBody(JSON)))
        val id = res["spreadsheetId"]?.jsonPrimitive?.contentOrNull ?: error("Google did not return a sheet id")
        saveConnection(context, id, title, account)
    }

    /** Links a pasted sheet URL: checks access, then adds any missing tab and header row. */
    suspend fun linkSheet(context: Context, token: String, account: String?, urlOrId: String) {
        val id = SheetsRequests.parseSpreadsheetId(urlOrId)
            ?: throw IllegalArgumentException("That doesn't look like a Google Sheets link. Copy it from the browser's address bar (…/spreadsheets/d/…).")
        val meta = call(token, Request.Builder().url(SheetsRequests.metadataUrl(id)).get())
        val title = meta["properties"]?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull ?: "Google Sheet"
        val mirror = GoogleSheetsMirror(context.applicationContext, id)
        tabs().forEach { (tab, columns) -> mirror.ensureTab(token, tab, columns, SheetsRequests.tabTitles(meta)) }
        saveConnection(context, id, title, account)
    }

    fun disconnect(context: Context) {
        AppGraph.sheetMirror = null
        AppGraph.settings.update { it.copy(googleSheetId = null, googleAccount = null) }
        _ui.value = SheetUi()
        Log.i(TAG, "disconnected")
    }

    private fun saveConnection(context: Context, id: String, title: String, account: String?) {
        val app = context.applicationContext
        prefs(app).edit().putString("title_$id", title).apply()
        AppGraph.settings.update { it.copy(googleSheetId = id, googleAccount = account) }
        AppGraph.sheetMirror = GoogleSheetsMirror(app, id)
        _ui.value = SheetUi(sheetId = id, title = title, account = account)
        Log.i(TAG, "connected to '$title' ($id)")
    }

    // ───────────── helpers ─────────────

    private fun shopName(): String = runCatching { AppGraph.world.shopName }.getOrDefault(SampleData.SHOP_NAME)

    /** Tab → columns, from the app's own sheets (so the Google Sheet matches what the workflows write). */
    internal fun tabs(): Map<String, List<String>> = listOf("Orders", "Expenses", "Participants").associateWith { name ->
        runCatching { AppGraph.world.sheet(name)?.columns }.getOrNull() ?: SampleData.SHEETS[name]?.columns.orEmpty()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("kriyanta_sheets", Context.MODE_PRIVATE)

    internal val JSON = "application/json; charset=utf-8".toMediaType()

    /** Blocking HTTP on IO with the bearer token; throws [SheetsHttpException] on non-2xx. */
    internal suspend fun call(token: String, builder: Request.Builder): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(builder.header("Authorization", "Bearer $token").build()).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw SheetsHttpException(res.code, text)
            if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
        }
    }
}

/** Appends every locally written row to the connected Google Sheet (tab = local sheet name). */
class GoogleSheetsMirror(private val context: Context, val spreadsheetId: String) : SheetMirror {
    private val ready = HashMap<String, List<String>>() // tab → header in the Google Sheet
    private val lock = Mutex()

    override suspend fun append(sheet: String, columns: List<String>, row: Map<String, JsonPrimitive>) {
        val token = GoogleSheets.silentToken(context)
            ?: throw IllegalStateException("Google Sheets needs you to sign in again: open Kriyanta → Sheet → Connect")
        try {
            appendWith(token, sheet, columns, row)
        } catch (e: SheetsHttpException) {
            if (e.code != 401) throw e
            // Expired or revoked token: drop it, ask again (silently), retry once.
            GoogleSheets.clearToken(context, token)
            val fresh = GoogleSheets.silentToken(context) ?: throw IllegalStateException("Google Sheets needs you to sign in again")
            appendWith(fresh, sheet, columns, row)
        }
    }

    private suspend fun appendWith(token: String, sheet: String, columns: List<String>, row: Map<String, JsonPrimitive>) {
        val header = lock.withLock { ready[sheet] ?: ensureTab(token, sheet, columns, null) }
        // Use the Google Sheet's own column order when it already has every column; else ours.
        val order = if (header.isNotEmpty() && columns.all { c -> header.any { it.equals(c, true) } }) header else columns
        val body = SheetsRequests.appendBody(order, row)
        GoogleSheets.call(token, okhttp3.Request.Builder().url(SheetsRequests.appendUrl(spreadsheetId, sheet))
            .post(body.toString().toRequestBody(GoogleSheets.JSON)))
    }

    /** Makes sure [tab] exists and has a header row; returns the header. [knownTabs] skips one metadata call. */
    internal suspend fun ensureTab(token: String, tab: String, columns: List<String>, knownTabs: List<String>?): List<String> {
        val tabs = knownTabs ?: SheetsRequests.tabTitles(
            GoogleSheets.call(token, okhttp3.Request.Builder().url(SheetsRequests.metadataUrl(spreadsheetId)).get()),
        )
        if (tabs.none { it == tab }) {
            GoogleSheets.call(token, okhttp3.Request.Builder().url(SheetsRequests.batchUpdateUrl(spreadsheetId))
                .post(SheetsRequests.addSheetBody(tab).toString().toRequestBody(GoogleSheets.JSON)))
        }
        val existing = if (tabs.none { it == tab }) emptyList() else SheetsRequests.firstRow(
            GoogleSheets.call(token, okhttp3.Request.Builder().url(SheetsRequests.valuesUrl(spreadsheetId, SheetsRequests.range(tab, "1:1"))).get()),
        )
        val header = existing.ifEmpty {
            GoogleSheets.call(token, okhttp3.Request.Builder().url(SheetsRequests.headerWriteUrl(spreadsheetId, tab))
                .put(SheetsRequests.headerBody(columns).toString().toRequestBody(GoogleSheets.JSON)))
            columns
        }
        ready[tab] = header
        return header
    }
}

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
