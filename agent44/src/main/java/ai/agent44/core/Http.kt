package ai.agent44.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A response read whole: status, headers (lowercase names) and body bytes. */
class HttpResult internal constructor(val status: Int, val headers: Map<String, String>, val body: ByteArray)

/**
 * The one place the SDK talks HTTP to `api.agent44.ai`, like agent44-flutter's `Agent44Http`:
 *
 * * `Authorization: Bearer <public key>` and the identity headers on every request.
 * * GETs remember each URL's `ETag` and send `If-None-Match`; a 304 returns the
 *   remembered body, so polling an unchanged conversation costs almost nothing.
 * * Errors become [Agent44Exception] with the server's `{"error"}` message. A response
 *   that isn't the JSON expected is `Agent44Exception("Unexpected response")` with its status.
 * * GETs retry network errors, 429 and 5xx with backoff (or `Retry-After`); writes never
 *   retry, so a message can't be sent twice.
 * * A 401 `identity_token_expired` for a request sent as the stored identity asks
 *   [onTokenExpired] for a fresh token and sends the request again, once, with the new
 *   identity headers (and the same body, so a message keeps its `client_id`).
 * * [timeout] bounds connecting and each read; a streamed body ([postNdjson]) fails when
 *   no bytes arrive for [streamIdleTimeoutMillis].
 */
class Agent44Http(
    baseUrl: String,
    val publicKey: String,
    private val identityHeaders: () -> Map<String, String>,
    client: OkHttpClient? = null,
    val maxRetries: Int = 2,
    timeoutMillis: Long = 30_000,
    val streamIdleTimeoutMillis: Long = 30_000,
    private val backoff: (Int) -> Long = { attempt -> 400L * (1L shl attempt) },
) {
    private val base = baseUrl.trimEnd('/')
    private val client: OkHttpClient = (client?.newBuilder() ?: OkHttpClient.Builder())
        .connectTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .build()
    private val streamClient: OkHttpClient = this.client.newBuilder()
        .readTimeout(streamIdleTimeoutMillis, TimeUnit.MILLISECONDS)
        .build()

    /**
     * Asked when agent44 answers 401 `identity_token_expired`: true once the identity holds a
     * fresh sign-in token, so the request can go again. The client shares one refresh between
     * requests refused at the same time.
     */
    @Volatile
    var onTokenExpired: (suspend () -> Boolean)? = null

    private val etags = object : LinkedHashMap<String, Pair<String, JsonObject>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, JsonObject>>?): Boolean = size > MAX_CACHED
    }

    fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val builder = "$base$path".toHttpUrl().newBuilder()
        for ((key, value) in query) if (!value.isNullOrEmpty()) builder.addQueryParameter(key, value)
        return builder.build()
    }

    /**
     * The headers for a request: [identity] replaces the current identity headers.
     *
     * Every request names the SDK, its version and the OS (`X-A44-SDK`, `X-A44-SDK-Version`,
     * `X-A44-Platform`, the same three in every agent44 SDK), which the server keeps for the
     * app's "SDK versions in use" and the contact's `sdk` attributes.
     */
    fun headers(json: Boolean = false, identity: Map<String, String>? = null): Map<String, String> = buildMap {
        put("Authorization", "Bearer $publicKey")
        put("Accept", "application/json")
        put("User-Agent", "agent44-android/$SDK_VERSION")
        put("X-A44-SDK", "android")
        put("X-A44-SDK-Version", SDK_VERSION)
        put("X-A44-Platform", "android")
        if (json) put("Content-Type", "application/json")
        putAll(identity ?: identityHeaders())
    }

    private fun request(url: HttpUrl, headers: Map<String, String>): Request.Builder =
        Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }

    /** GET a JSON object. With [cache], a 304 returns the last body for this URL. */
    suspend fun getJson(path: String, query: Map<String, String?> = emptyMap(), cache: Boolean = true): JsonObject =
        getJsonWithHeaders(path, query, cache).first

    /** [getJson], with the response's headers (lowercase names). */
    suspend fun getJsonWithHeaders(
        path: String,
        query: Map<String, String?> = emptyMap(),
        cache: Boolean = true,
    ): Pair<JsonObject, Map<String, String>> {
        val url = url(path, query)
        val key = url.toString()
        val remembered = if (cache) synchronized(etags) { etags[key] } else null
        val response = refreshingToken {
            withRetries {
                val h = headers().toMutableMap()
                if (remembered != null) h["If-None-Match"] = remembered.first
                request(url, h).get().build()
            }
        }
        if (response.status == 304 && remembered != null) return remembered.second to response.headers
        val body = decode(response)
        val etag = response.headers["etag"]
        if (cache && etag != null) synchronized(etags) { etags[key] = etag to body }
        return body to response.headers
    }

    /**
     * POST JSON. Returns the decoded body, or null for 204. [identity] replaces the
     * identity headers for this request (a sign-in that isn't kept yet). Never retried.
     *
     * Throws [IllegalArgumentException] when [body] can't be encoded as JSON, and sends nothing.
     */
    suspend fun postJson(
        path: String,
        body: Any? = null,
        query: Map<String, String?> = emptyMap(),
        identity: Map<String, String>? = null,
    ): JsonObject? {
        val encoded = body?.let { toJsonElement(it).toString() }
        val url = url(path, query)
        // A sign-in not kept yet carries its own token: nothing stored to refresh.
        val response = refreshingToken(refresh = identity == null) {
            send(
                request(url, headers(json = true, identity = identity))
                    .post((encoded ?: "").toRequestBody(JSON))
                    .build(),
            )
        }
        if (response.status == 204 || response.body.isEmpty()) {
            check(response)
            return null
        }
        return decode(response)
    }

    /** DELETE, with [body] as JSON when given (a push token goes in the body, not the path). Never retried. */
    suspend fun delete(path: String, body: Any? = null) {
        val encoded = body?.let { toJsonElement(it).toString() }
        val response = refreshingToken {
            send(
                request(url(path), headers(json = encoded != null))
                    .delete(encoded?.toRequestBody(JSON))
                    .build(),
            )
        }
        check(response)
    }

    /** multipart/form-data upload with one file field. */
    suspend fun upload(path: String, field: String, bytes: ByteArray, filename: String, contentType: String): JsonObject {
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart(field, filename, bytes.toRequestBody(mediaType(contentType)))
            .build()
        val response = refreshingToken { send(request(url(path), headers()).post(multipart).build()) }
        return decode(response)
    }

    /**
     * POST JSON and read the answer as newline-delimited JSON, one object per line.
     * Every error is an [Agent44Exception]: a network error when the request fails, the
     * connection drops mid-body, or nothing arrives for [streamIdleTimeoutMillis]. Lines that
     * aren't JSON objects are skipped.
     */
    fun postNdjson(path: String, body: Any? = null, query: Map<String, String?> = emptyMap()): Flow<JsonObject> {
        val encoded = toJsonElement(body ?: emptyMap<String, Any>()).toString()
        return flow {
            // An expired sign-in token refuses the request before any line: ask for a fresh one, then try once more.
            var retried = false
            while (true) {
                try {
                    streamOnce(path, encoded, query)
                    return@flow
                } catch (e: Agent44Exception) {
                    if (retried || !e.isTokenExpired || !freshToken()) throw e
                    retried = true
                }
            }
        }.flowOn(Dispatchers.IO)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<JsonObject>.streamOnce(
        path: String,
        encoded: String,
        query: Map<String, String?>,
    ) {
        run {
            val call = streamClient.newCall(
                request(url(path, query), headers(json = true) + ("Accept" to "application/x-ndjson"))
                    .post(encoded.toRequestBody(JSON))
                    .build(),
            )
            currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            val response: Response = try {
                call.execute()
            } catch (e: IOException) {
                throw Agent44Exception("Couldn't reach agent44", cause = e)
            }
            response.use {
                val headers = it.headers.toMultimap().mapKeys { (k, _) -> k.lowercase() }.mapValues { (_, v) -> v.first() }
                if (it.code >= 400) {
                    val bytes = try { it.body?.bytes() ?: ByteArray(0) } catch (e: IOException) { ByteArray(0) }
                    check(HttpResult(it.code, headers, bytes))
                }
                val source = it.body?.source() ?: return@use
                while (true) {
                    val line = try {
                        source.readUtf8Line()
                    } catch (e: IOException) {
                        throw Agent44Exception("Couldn't reach agent44", cause = e)
                    } ?: break
                    if (line.isBlank()) continue
                    val decoded = try { sdkJson.parseToJsonElement(line) } catch (_: Exception) { null }
                    if (decoded is JsonObject) emit(decoded)
                }
            }
        }
    }

    /** [run], and once more after a fresh sign-in token when agent44 says the stored one expired. */
    private suspend fun refreshingToken(refresh: Boolean = true, run: suspend () -> HttpResult): HttpResult {
        val response = run()
        if (!refresh || response.status != 401 || errorCode(response) != TOKEN_EXPIRED) return response
        return if (freshToken()) run() else response
    }

    private suspend fun freshToken(): Boolean = try {
        onTokenExpired?.invoke() ?: false
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        false
    }

    // ---------------------------------------------------------------------------------

    private suspend fun withRetries(build: () -> Request): HttpResult {
        var attempt = 0
        while (true) {
            try {
                val response = execute(build())
                val retryable = response.status == 429 || response.status >= 500
                if (!retryable || attempt >= maxRetries) return response
                delay(retryAfter(response) ?: backoff(attempt))
            } catch (e: IOException) {
                if (attempt >= maxRetries) throw Agent44Exception("Couldn't reach agent44", cause = e)
                delay(backoff(attempt))
            }
            attempt++
        }
    }

    private suspend fun send(request: Request): HttpResult = try {
        execute(request)
    } catch (e: IOException) {
        throw Agent44Exception("Couldn't reach agent44", cause = e)
    }

    /** Runs [request] on OkHttp's threads and reads the whole body there. */
    private suspend fun execute(request: Request): HttpResult = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val headers = it.headers.toMultimap().mapKeys { (k, _) -> k.lowercase() }.mapValues { (_, v) -> v.first() }
                        HttpResult(it.code, headers, it.body?.bytes() ?: ByteArray(0))
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    companion object {
        private const val MAX_CACHED = 100
        private const val TOKEN_EXPIRED = "identity_token_expired"

        private fun errorCode(response: HttpResult): String? = try {
            str((sdkJson.parseToJsonElement(String(response.body, Charsets.UTF_8)) as? JsonObject)?.get("code"))
        } catch (_: Exception) {
            null
        }
        private val JSON = "application/json".toMediaType()

        private fun retryAfter(response: HttpResult): Long? =
            response.headers["retry-after"]?.trim()?.toIntOrNull()?.coerceIn(1, 30)?.times(1000L)

        internal fun check(response: HttpResult) {
            if (response.status < 400) return
            var message = "Request failed (${response.status})"
            var body: JsonObject? = null
            val text = String(response.body, Charsets.UTF_8)
            try {
                body = sdkJson.parseToJsonElement(text) as? JsonObject
                str(body?.get("error"))?.let { message = it }
            } catch (_: Exception) {
                if (text.isNotBlank() && text.length < 300) message = text.trim()
            }
            throw Agent44Exception(message, statusCode = response.status, code = str(body?.get("code")), body = body)
        }

        /** A successful response's JSON object; anything else is "Unexpected response". */
        internal fun decode(response: HttpResult): JsonObject {
            check(response)
            if (response.body.isEmpty()) return JsonObject(emptyMap())
            val decoded: JsonElement = try {
                val decoder = Charsets.UTF_8.newDecoder()
                sdkJson.parseToJsonElement(decoder.decode(java.nio.ByteBuffer.wrap(response.body)).toString())
            } catch (_: Exception) {
                throw Agent44Exception("Unexpected response", statusCode = response.status)
            }
            return decoded as? JsonObject ?: throw Agent44Exception("Unexpected response", statusCode = response.status)
        }

        private fun mediaType(contentType: String) = try {
            contentType.toMediaType()
        } catch (_: IllegalArgumentException) {
            "application/octet-stream".toMediaType()
        }

    }
}
