package app.musicnow.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.musicnow.BuildConfig
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Runs engine.js (see /engine) in a WebView that is never shown. */
class YoutubeEngine(private val context: Context, val workDir: File) {

    private class Pending(val continuation: CancellableContinuation<String>, val onEvent: ((JSONObject) -> Unit)?)

    private val main = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<Int, Pending>()
    private val nextCall = AtomicInteger()
    private var webView: WebView? = null
    private var ready = CompletableDeferred<Unit>()

    private val host = EngineHost(context, workDir, ::evaluate, object : EngineHost.Listener {
        override fun onReady() {
            ready.complete(Unit)
        }

        override fun onResolve(id: Int, json: String) {
            pending.remove(id)?.continuation?.resume(json)
        }

        override fun onReject(id: Int, code: String, message: String) {
            Log.w(TAG, "$code: $message")
            pending.remove(id)?.continuation?.resumeWithException(EngineException(EngineError.of(code), message))
        }

        override fun onEvent(id: Int, json: String) {
            pending[id]?.onEvent?.invoke(JSONObject(json))
        }
    })

    private val _signedIn = MutableStateFlow(host.isSignedIn)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    suspend fun search(query: String): List<Video> {
        val results = JSONArray(call("search", JSONArray().put(query), CALL_TIMEOUT_MS))
        return List(results.length()) { Video.fromJson(results.getJSONObject(it)) }
    }

    suspend fun info(videoId: String): VideoInfo =
        VideoInfo.fromJson(JSONObject(call("getInfo", JSONArray().put(videoId), CALL_TIMEOUT_MS)))

    /** Downloads the raw tracks into [workDir]; cancelling the coroutine stops the transfer. */
    suspend fun download(jobId: String, videoId: String, choice: Choice, onProgress: (Long, Long) -> Unit): Tracks {
        val request = JSONObject()
            .put("jobId", jobId)
            .put("videoId", videoId)
            .put("kind", choice.kind.id)
            .put("quality", choice.quality)
        val json = call(
            "download",
            JSONArray().put(request),
            timeoutMs = null,
            onEvent = { onProgress(it.optLong("received"), it.optLong("total")) },
            onCancel = { evaluate("MusicNow.call(0, 'cancel', ${JSONObject.quote(JSONArray().put(jobId).toString())})") },
        )
        return Tracks.fromJson(JSONObject(json), workDir)
    }

    /** Suspends until the person approves the code shown through [onCode]. */
    suspend fun signIn(onCode: (SignInCode) -> Unit) {
        call("login", JSONArray(), timeoutMs = null, onEvent = {
            onCode(SignInCode(url = it.getString("url"), code = it.getString("code")))
        })
        _signedIn.value = host.isSignedIn
    }

    suspend fun signOut() {
        call("logout", JSONArray(), CALL_TIMEOUT_MS)
        _signedIn.value = host.isSignedIn
    }

    private suspend fun call(
        method: String,
        args: JSONArray,
        timeoutMs: Long?,
        onEvent: ((JSONObject) -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
    ): String {
        withContext(Dispatchers.Main.immediate) { ensureStarted() }
        withTimeoutOrNull(START_TIMEOUT_MS) { ready.await() }
            ?: throw EngineException(EngineError.WEBVIEW, "the engine did not start")
        val run: suspend () -> String = {
            suspendCancellableCoroutine { continuation ->
                val id = nextCall.incrementAndGet()
                pending[id] = Pending(continuation, onEvent)
                continuation.invokeOnCancellation {
                    pending.remove(id)
                    onCancel?.invoke()
                }
                evaluate("MusicNow.call($id, ${JSONObject.quote(method)}, ${JSONObject.quote(args.toString())})")
            }
        }
        if (timeoutMs == null) return run()
        return withTimeoutOrNull(timeoutMs) { run() } ?: throw EngineException(EngineError.NETWORK, "$method timed out")
    }

    private fun evaluate(script: String) {
        main.post { webView?.evaluateJavascript(script, null) }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun ensureStarted() {
        if (webView != null) return
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        webView = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // downloads keep running while the app is in the background
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            addJavascriptInterface(host, "NativeHost")
            webViewClient = Client()
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    if (BuildConfig.DEBUG) Log.d(TAG, "js: ${message.message()} (${message.lineNumber()})")
                    return true
                }
            }
            loadUrl("$ORIGIN/")
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val url = request.url
            if ("${url.scheme}://${url.host}" == ORIGIN) {
                val path = url.path.orEmpty()
                when {
                    path == "/" -> return page(PAGE.byteInputStream(), "text/html")
                    path == "/engine.js" -> return page(context.assets.open("engine/engine.js"), "text/javascript")
                    path.startsWith("/bridge/") ->
                        path.removePrefix("/bridge/").toIntOrNull()?.let(host::bridgeResponse)?.let { return it }
                }
            }
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())
        }

        private fun page(stream: java.io.InputStream, mime: String) =
            WebResourceResponse(mime, "utf-8", 200, "OK", emptyMap(), stream)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "engine process gone, crashed=${detail.didCrash()}")
            view.destroy()
            webView = null
            ready = CompletableDeferred()
            host.reset()
            for (id in pending.keys) {
                pending.remove(id)?.continuation
                    ?.resumeWithException(EngineException(EngineError.INTERRUPTED, "engine process gone"))
            }
            return true
        }
    }

    private companion object {
        const val TAG = "YoutubeEngine"
        const val ORIGIN = "https://engine.musicnow.invalid"
        const val PAGE = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><script src=\"/engine.js\"></script></body></html>"
        const val START_TIMEOUT_MS = 20_000L
        const val CALL_TIMEOUT_MS = 60_000L
    }
}
