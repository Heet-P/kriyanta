package com.naanstop.kriyanta.data

import com.naanstop.kriyanta.core.AiPort
import com.naanstop.kriyanta.core.AiResponse
import com.naanstop.kriyanta.core.AiUnavailable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * POST {endpoint} with { task, input } → { ok, result, model } — the same protocol as the web /api/ai.
 * Every failure (timeout, no network, no key, ok:false) becomes [AiUnavailable] so the engine falls back on-device.
 */
class HttpAiPort(private val endpoint: String) : AiPort {
    private val base = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // No keep-alive pool: through `adb reverse` (and flaky mobile data) a reused socket is often already dead,
        // which surfaces as "unexpected end of stream". A fresh connection per call costs a few ms.
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .retryOnConnectionFailure(true)
        .build()

    @Volatile private var noKey = false

    override suspend fun call(task: String, input: JsonElement, timeoutMs: Long): AiResponse =
        try { request(task, input, timeoutMs) } catch (e: AiUnavailable) {
            Log.w("Kriyanta.AI", "$task failed: ${e.message}"); throw e
        }

    private suspend fun request(task: String, input: JsonElement, timeoutMs: Long): AiResponse {
        if (noKey) throw AiUnavailable("The AI server has no Gemini key")
        val body = buildJsonObject {
            put("task", task)
            put("input", input)
        }.toString().toRequestBody("application/json".toMediaType())
        val client = base.newBuilder().callTimeout(timeoutMs.coerceAtLeast(1000), TimeUnit.MILLISECONDS).build()
        val call = client.newCall(Request.Builder().url(endpoint).post(body).build())

        val text = try {
            call.await()
        } catch (e: IOException) {
            throw AiUnavailable(if (call.isCanceled() || e.message?.contains("timeout", true) == true) "AI timed out after ${timeoutMs / 1000}s" else "AI could not connect: ${e.message}")
        }
        val json = runCatching { AppJson.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw AiUnavailable("AI endpoint answered without JSON")
        if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
            if (json["code"]?.jsonPrimitive?.contentOrNull == "NO_KEY") noKey = true
            throw AiUnavailable(json["error"]?.jsonPrimitive?.contentOrNull ?: "AI refused the request")
        }
        val result = json["result"] ?: JsonObject(emptyMap())
        val model = json["model"]?.jsonPrimitive?.contentOrNull ?: "gemini"
        return AiResponse(result, model)
    }

    private suspend fun Call.await(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                response.use { r -> if (cont.isActive) cont.resume(r.body?.string().orEmpty()) }
            }
        })
    }
}
