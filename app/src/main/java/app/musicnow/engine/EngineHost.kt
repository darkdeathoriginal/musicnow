package app.musicnow.engine

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceResponse
import androidx.core.content.edit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What the engine's page can reach: HTTPS to YouTube's own hosts, track files inside [workDir],
 * and the saved sign-in. Methods marked [JavascriptInterface] run on a WebView thread.
 */
class EngineHost(
    context: Context,
    private val workDir: File,
    private val evaluate: (String) -> Unit,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady()
        fun onResolve(id: Int, json: String)
        fun onReject(id: Int, code: String, message: String)
        fun onEvent(id: Int, json: String)
    }

    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val calls = ConcurrentHashMap<Int, Call>()
    private val responses = ConcurrentHashMap<Int, Response>()
    private val sinks = ConcurrentHashMap<String, OutputStream>()

    val isSignedIn: Boolean get() = prefs.contains(KEY_CREDENTIALS)

    @JavascriptInterface
    fun ready() = listener.onReady()

    @JavascriptInterface
    fun resolve(id: Int, json: String) = listener.onResolve(id, json)

    @JavascriptInterface
    fun reject(id: Int, code: String, message: String) = listener.onReject(id, code, message)

    @JavascriptInterface
    fun event(id: Int, json: String) = listener.onEvent(id, json)

    // ---- network ----

    @JavascriptInterface
    fun request(id: Int, url: String, method: String, headersJson: String, bodyBase64: String?) {
        val target = url.toHttpUrlOrNull()
        if (target == null || !target.isHttps || ALLOWED_HOSTS.none { target.host == it || target.host.endsWith(".$it") }) {
            requestFailed(id, "blocked host")
            return
        }
        val request = try {
            val headers = JSONObject(headersJson)
            Request.Builder().url(target).apply {
                for (name in headers.keys()) {
                    val value = headers.getString(name)
                    // left out, OkHttp negotiates gzip and unpacks it itself
                    if (name.equals("accept-encoding", ignoreCase = true) && value != "identity") continue
                    header(name, value)
                }
                val body = bodyBase64?.let { Base64.decode(it, Base64.DEFAULT) }
                    ?: ByteArray(0).takeIf { method == "POST" }
                method(method, body?.toRequestBody())
            }.build()
        } catch (e: IllegalArgumentException) {
            requestFailed(id, e.message ?: "bad request")
            return
        }
        val call = http.newCall(request)
        calls[id] = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                calls.remove(id)
                requestFailed(id, e.message ?: e.javaClass.simpleName)
            }

            override fun onResponse(call: Call, response: Response) {
                responses[id] = response
                val headers = JSONObject()
                for (name in response.headers.names()) {
                    if (name.lowercase() !in HIDDEN_HEADERS) headers.put(name, response.header(name))
                }
                val head = JSONObject()
                    .put("status", response.code)
                    .put("url", response.request.url.toString())
                    .put("headers", headers)
                evaluate("MusicNow.onResponse($id, $head)")
            }
        })
    }

    @JavascriptInterface
    fun abortRequest(id: Int) {
        calls.remove(id)?.cancel()
        responses.remove(id)?.close()
    }

    private fun requestFailed(id: Int, message: String) =
        evaluate("MusicNow.onRequestFailed($id, ${JSONObject.quote(message)})")

    /** The body of an answered request, streamed into the page. */
    fun bridgeResponse(id: Int): WebResourceResponse? {
        val body = responses.remove(id)?.body ?: return null
        val stream = object : java.io.FilterInputStream(body.byteStream()) {
            override fun close() {
                calls.remove(id)
                super.close()
            }
        }
        return WebResourceResponse("application/octet-stream", null, 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
    }

    // ---- files ----

    @JavascriptInterface
    fun openFile(name: String) {
        sinks.put(name, workFile(name).outputStream())?.close()
    }

    @JavascriptInterface
    fun writeFile(name: String, base64: String) {
        val sink = sinks[name] ?: throw IOException("file is not open")
        sink.write(Base64.decode(base64, Base64.DEFAULT))
    }

    @JavascriptInterface
    fun closeFile(name: String) {
        sinks.remove(name)?.close()
    }

    @JavascriptInterface
    fun removeFile(name: String) {
        closeFile(name)
        workFile(name).delete()
    }

    private fun workFile(name: String): File {
        require(FILE_NAME.matches(name)) { "bad file name" }
        return File(workDir, name)
    }

    // ---- account ----

    @JavascriptInterface
    fun loadCredentials(): String? = prefs.getString(KEY_CREDENTIALS, null)

    @SuppressLint("ApplySharedPref")
    @JavascriptInterface
    fun saveCredentials(json: String?) = prefs.edit(commit = true) {
        if (json == null) remove(KEY_CREDENTIALS) else putString(KEY_CREDENTIALS, json)
    }

    /** Drops everything the page had open, for when its process is gone. */
    fun reset() {
        calls.values.forEach { it.cancel() }
        calls.clear()
        responses.values.forEach { it.close() }
        responses.clear()
        for (sink in sinks.values) runCatching { sink.close() }
        sinks.clear()
    }

    private companion object {
        const val KEY_CREDENTIALS = "tv_oauth"
        val FILE_NAME = Regex("""[\w-]{1,40}\.(m4a|mp4|webm)""")
        val HIDDEN_HEADERS = setOf("set-cookie", "content-encoding", "content-length")
        val ALLOWED_HOSTS = listOf(
            "youtube.com", "googlevideo.com", "googleapis.com",
        )
    }
}
