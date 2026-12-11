package app.githubautopilot.core

import okhttp3.Call
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** What the network layer needs from its surroundings. Replaced by a fake in the tests. */
interface Env {
    fun log(line: String)
    fun now(): Long

    /** Must throw [CancelledException] if the user cancels while waiting. */
    fun sleep(ms: Long)
    fun checkCancelled()

    /** Short-lived status such as "waiting for the rate limit". */
    fun status(msg: Msg)
}

class ApiResponse(val code: Int, val body: String, val headers: Headers) {
    fun json(): JSONObject = JSONObject(body)
    fun jsonArray(): JSONArray = JSONArray(body)
    fun header(name: String): String? = headers[name]
}

/** A request body that streams a file and reports the bytes written. */
class StreamBody(
    private val type: MediaType,
    private val length: Long,
    private val open: () -> InputStream,
    private val onProgress: (Long) -> Unit,
) : RequestBody() {
    private var reported = 0L

    override fun contentType(): MediaType = type
    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        // OkHttp may write the body again after a broken connection.
        if (reported != 0L) {
            onProgress(-reported)
            reported = 0
        }
        open().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                sink.write(buffer, 0, n)
                reported += n
                onProgress(n.toLong())
            }
        }
    }
}

/** `{"encoding":"base64","content":"…"}` for the blob endpoint, produced without loading the file into memory. */
class Base64JsonBody(
    private val size: Long,
    private val open: () -> InputStream,
    private val onProgress: (Long) -> Unit,
) : RequestBody() {
    private val prefix = "{\"encoding\":\"base64\",\"content\":\"".toByteArray(Charsets.US_ASCII)
    private val suffix = "\"}".toByteArray(Charsets.US_ASCII)
    private var reported = 0L

    override fun contentType(): MediaType = GitHubApi.JSON
    override fun contentLength(): Long = prefix.size + ((size + 2) / 3) * 4 + suffix.size

    override fun writeTo(sink: BufferedSink) {
        if (reported != 0L) {
            onProgress(-reported)
            reported = 0
        }
        sink.write(prefix)
        val encoder = Base64.getEncoder()
        open().use { input ->
            // Multiples of three bytes so that only the very last block is padded.
            val buffer = ByteArray(3 * 16 * 1024)
            while (true) {
                var filled = 0
                while (filled < buffer.size) {
                    val n = input.read(buffer, filled, buffer.size - filled)
                    if (n < 0) break
                    filled += n
                }
                if (filled == 0) break
                sink.write(encoder.encode(if (filled == buffer.size) buffer else buffer.copyOf(filled)))
                reported += filled
                onProgress(filled.toLong())
                if (filled < buffer.size) break
            }
        }
        sink.write(suffix)
    }
}

/**
 * Thin client for the GitHub REST API: authentication, error mapping, the pause between
 * writes that GitHub recommends, waiting for rate limits and retrying after network errors.
 */
class GitHubApi(
    private val client: OkHttpClient,
    private val token: String,
    private val env: Env,
    private val apiBase: String = "https://api.github.com",
    private val writePauseMs: Long = 1000,
    private val userAgent: String = "Github-Autopilot-Android",
) {
    @Volatile
    private var currentCall: Call? = null
    private var lastWriteEnd = 0L

    /** Aborts the request that is running right now (called from another thread). */
    fun cancelCurrent() {
        currentCall?.cancel()
    }

    fun url(path: String): String = if (path.startsWith("http")) path else apiBase.trimEnd('/') + path

    fun get(path: String, allow: Set<Int> = emptySet()): ApiResponse = call("GET", path, null, allow)

    fun post(path: String, json: JSONObject, allow: Set<Int> = emptySet(), onRetry: () -> Unit = {}): ApiResponse =
        call("POST", path, json.toString().toRequestBody(JSON), allow, onRetry = onRetry)

    fun patch(path: String, json: JSONObject, allow: Set<Int> = emptySet()): ApiResponse =
        call("PATCH", path, json.toString().toRequestBody(JSON), allow)

    fun put(path: String, json: JSONObject, allow: Set<Int> = emptySet()): ApiResponse =
        call("PUT", path, json.toString().toRequestBody(JSON), allow)

    fun delete(path: String, allow: Set<Int> = emptySet()): ApiResponse = call("DELETE", path, null, allow)

    fun call(
        method: String,
        path: String,
        body: RequestBody?,
        allow: Set<Int> = emptySet(),
        retrySafe: Boolean = true,
        onRetry: () -> Unit = {},
    ): ApiResponse {
        val url = url(path)
        val shown = url.substringBefore('?').removePrefix(apiBase.trimEnd('/'))
        val mutating = method != "GET"
        var networkTries = 0
        var serverTries = 0
        var limitTries = 0
        while (true) {
            env.checkCancelled()
            if (mutating && writePauseMs > 0 && lastWriteEnd > 0) {
                val wait = writePauseMs - (env.now() - lastWriteEnd)
                if (wait > 0) env.sleep(wait)
            }
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .header("X-GitHub-Api-Version", API_VERSION)
                .header("User-Agent", userAgent)
                .method(method, body ?: if (method == "DELETE" || method == "GET") null else EMPTY)
                .build()

            val started = env.now()
            val response: ApiResponse
            try {
                val call = client.newCall(request)
                currentCall = call
                response = call.execute().use { ApiResponse(it.code, it.body?.string().orEmpty(), it.headers) }
            } catch (e: IOException) {
                currentCall = null
                if (mutating) lastWriteEnd = env.now()
                env.checkCancelled()
                networkTries++
                env.log("$method $shown -> network error (${e.javaClass.simpleName}: ${e.message}), try $networkTries")
                if (!retrySafe || networkTries > MAX_NETWORK_RETRIES) {
                    throw PipelineException(ErrCode.NETWORK, "${e.javaClass.simpleName}: ${e.message.orEmpty()}", e)
                }
                onRetry()
                env.status(Msg(MsgKey.RETRY, listOf(networkTries.toString(), MAX_NETWORK_RETRIES.toString())))
                env.sleep(BACKOFF_MS[(networkTries - 1).coerceAtMost(BACKOFF_MS.size - 1)])
                continue
            }
            currentCall = null
            if (mutating) lastWriteEnd = env.now()
            env.log(
                "$method $shown -> ${response.code} in ${env.now() - started} ms" +
                    " (limit left ${response.header("x-ratelimit-remaining") ?: "?"}, id ${response.header("x-github-request-id") ?: "?"})",
            )

            val code = response.code
            if (code in 200..299 || code in allow) return response

            val waitMs = rateLimitWaitMs(response)
            if (waitMs != null) {
                limitTries++
                env.log("rate limit: wait ${waitMs / 1000} s (try $limitTries) – ${response.body.take(300)}")
                if (limitTries > MAX_LIMIT_RETRIES || waitMs > MAX_LIMIT_WAIT_MS) {
                    throw PipelineException(ErrCode.RATE_LIMIT, describe(response))
                }
                onRetry()
                waitWithCountdown(waitMs)
                continue
            }

            if (code >= 500 && retrySafe && serverTries < MAX_SERVER_RETRIES) {
                serverTries++
                onRetry()
                env.status(Msg(MsgKey.RETRY, listOf(serverTries.toString(), MAX_SERVER_RETRIES.toString())))
                env.sleep(BACKOFF_MS[(serverTries - 1).coerceAtMost(BACKOFF_MS.size - 1)])
                continue
            }
            env.log("error body: ${response.body.take(600)}")
            throw error(response)
        }
    }

    private fun waitWithCountdown(totalMs: Long) {
        var left = totalMs
        while (left > 0) {
            env.status(Msg(MsgKey.WAIT_RATE_LIMIT, listOf(ProgressTracker.formatDuration(left))))
            val slice = minOf(left, 1000)
            env.sleep(slice)
            left -= slice
        }
    }

    /** Null if the response is not a rate-limit answer. */
    private fun rateLimitWaitMs(response: ApiResponse): Long? {
        if (response.code != 403 && response.code != 429) return null
        val retryAfter = response.header("retry-after")?.trim()?.toLongOrNull()
        if (retryAfter != null) return (retryAfter + 1) * 1000
        if (response.header("x-ratelimit-remaining")?.trim() == "0") {
            val reset = response.header("x-ratelimit-reset")?.trim()?.toLongOrNull()
            if (reset != null) return (reset * 1000 - System.currentTimeMillis()).coerceAtLeast(0) + 2000
            return 60_000
        }
        if (response.body.contains("rate limit", ignoreCase = true)) return 60_000
        return null
    }

    fun error(response: ApiResponse): PipelineException {
        val code = when (response.code) {
            401 -> ErrCode.TOKEN_INVALID
            403 -> ErrCode.NO_PERMISSION
            404 -> ErrCode.NOT_FOUND_OR_NO_ACCESS
            409 -> ErrCode.CONFLICT
            422 -> ErrCode.VALIDATION
            in 500..599 -> ErrCode.SERVER
            else -> ErrCode.UNKNOWN
        }
        return PipelineException(code, describe(response))
    }

    companion object {
        /** Latest supported version; requests without surprises until GitHub retires it. */
        const val API_VERSION = "2026-03-10"
        val JSON: MediaType = "application/json; charset=utf-8".toMediaType()
        private val EMPTY: RequestBody = ByteArray(0).toRequestBody(null)

        const val MAX_NETWORK_RETRIES = 4
        const val MAX_SERVER_RETRIES = 3
        const val MAX_LIMIT_RETRIES = 6
        const val MAX_LIMIT_WAIT_MS = 65L * 60 * 1000
        private val BACKOFF_MS = longArrayOf(2000, 5000, 10_000, 20_000)

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /** Percent-encodes one path segment; slashes stay if [keepSlash] is set. */
        fun encode(value: String, keepSlash: Boolean = false): String {
            val encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
            return if (keepSlash) encoded.replace("%2F", "/") else encoded
        }

        /** "HTTP 422: Validation Failed – name already exists on this account". */
        fun describe(response: ApiResponse): String {
            val sb = StringBuilder("HTTP ${response.code}")
            try {
                val json = JSONObject(response.body)
                val message = json.optString("message", "")
                if (message.isNotEmpty()) sb.append(": ").append(message)
                val errors = json.optJSONArray("errors")
                if (errors != null) {
                    val parts = ArrayList<String>()
                    for (i in 0 until errors.length()) {
                        val item = errors.opt(i)
                        if (item is JSONObject) {
                            val text = item.optString("message", "").ifEmpty {
                                listOf(item.optString("resource", ""), item.optString("field", ""), item.optString("code", ""))
                                    .filter { it.isNotEmpty() }.joinToString(" ")
                            }
                            if (text.isNotEmpty()) parts.add(text)
                        } else if (item != null) {
                            parts.add(item.toString())
                        }
                    }
                    if (parts.isNotEmpty()) sb.append(" – ").append(parts.joinToString("; "))
                }
            } catch (e: Exception) {
                val plain = response.body.trim().take(200)
                if (plain.isNotEmpty() && !plain.startsWith("<")) sb.append(": ").append(plain)
            }
            return sb.toString()
        }
    }
}
